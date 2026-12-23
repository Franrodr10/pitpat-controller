// Derivado de "HS Deck Tracker for Android" (© stroexd y colaboradores, GPL-3.0). Modificado en diciembre de 2026.
package com.tabernatracker.app.core



/** The running game, shared by the in-app tracker and the overlay. */
class TrackerController(private val clock: () -> Long = System::currentTimeMillis) {
    var state: TrackerState? = null
        private set

    private var selectedDeck: Deck? = null

    /** Decks the tracker may recognize, in priority order. */
    var deckCandidates: () -> List<Deck> = { emptyList() }

    var preferredOpponentIds: () -> Set<Int> = { emptySet() }

    private class SeenCard(val turn: Int, val candidates: List<Int>, val returned: Boolean)

    /** Qué le hace cada carta al mazo, según su texto. */
    var effects: (Int) -> List<DeckChange> = { emptyList() }

    /** Cómo estaba el mazo antes del último cambio, por si la carta al final no se juega. */
    private class Before(val source: Int, val turn: Int, val draws: Int, val remaining: Map<Int, Int>, val added: List<AddedCards>, val lost: Int)
    private val before = ArrayDeque<Before>()
    private var startDone = false

    private val seenCards = mutableListOf<SeenCard>()
    private var detectedPlayerClass: HsClass? = null

    fun start(deck: Deck) {
        selectedDeck = deck
        state = TrackerState.start(deck, clock())
    }

    /** Mazo para las próximas partidas; null vuelve al reconocimiento automático. */
    fun preselect(deck: Deck?) {
        selectedDeck = deck
    }

    /**
     * Cartas del mazo propio vistas en esta partida, con el máximo de copias a la vez. Sin las de otras clases, que
     * salen de efectos y no del mazo.
     */
    fun ownCards(db: CardDatabase): Map<Int, Int> {
        val cls = state?.playerClass ?: return emptyMap()
        val net = LinkedHashMap<Int, Int>()
        val most = LinkedHashMap<Int, Int>()
        for (seen in seenCards) {
            val card = seen.candidates.firstNotNullOfOrNull { id -> db.byDbfId(id)?.takeIf { it.isAllowedIn(cls) } } ?: continue
            net[card.dbfId] = ((net[card.dbfId] ?: 0) + if (seen.returned) -1 else 1).coerceAtLeast(0)
            most[card.dbfId] = maxOf(most[card.dbfId] ?: 1, net.getValue(card.dbfId)).coerceAtMost(if (card.rarity == Rarity.LEGENDARY) 1 else 2)
        }
        return most
    }

    fun stop() {
        selectedDeck = null
        state = null
    }

    fun update(transform: (TrackerState) -> TrackerState) {
        state = state?.let(transform)
    }

    fun newGame() = update { it.resetForNewGame(clock()) }

    fun finishGame(result: MatchResult, opponentArchetype: String? = null): MatchRecord? {
        val current = state ?: return null
        val record = current.toMatchRecord(result, clock(), opponentArchetype = opponentArchetype)
        state = current.resetForNewGame(clock())
        return record
    }

    fun onGameEvent(event: GameEvent, db: CardDatabase): MatchRecord? {
        when (event) {
            GameEvent.GameStarted -> {
                seenCards.clear()
                before.clear()
                startDone = false
                detectedPlayerClass = null
                val now = clock()
                val base = selectedDeck?.let { TrackerState.start(it, now) } ?: TrackerState.empty(now)
                state = base.copy(autoTracked = true)
            }
            is GameEvent.ClassDetected -> onClassDetected(event)
            is GameEvent.FriendlyCardSeen -> onFriendlyCardSeen(event.dbfIds, event.fromDeck, db)
            is GameEvent.FriendlyCardMulliganed -> onFriendlyCardMulliganed(event.dbfIds, db)
            is GameEvent.MulliganDone -> onMulliganDone(event, db)
            is GameEvent.OpponentCardSeen -> onOpponentCardSeen(event.dbfIds, db)
            is GameEvent.TurnChanged -> {
                update { it.copy(turn = ((event.turn + 1) / 2).coerceAtLeast(1)) }
                startEffects(db)
            }
            is GameEvent.FriendlyCardPlayed -> changeDeck(event.dbfIds, DeckTrigger.PLAY, db)
            is GameEvent.FriendlyCardUnplayed -> undoChange(event.dbfIds)
            is GameEvent.FriendlyMinionDied -> changeDeck(event.dbfIds, DeckTrigger.DEATH, db)
            is GameEvent.FriendlyCardShuffledBack -> shuffleBack(event.dbfIds, db)
            is GameEvent.TurnOrderDetected -> update { it.withWentFirst(event.friendlyWentFirst) }
            is GameEvent.GameEnded -> return finishGame(event.result)
        }
        return null
    }

    private fun onClassDetected(event: GameEvent.ClassDetected) {
        if (!event.hsClass.isPlayable) return
        if (!event.friendly) {
            update { it.withOpponentClass(event.hsClass) }
            return
        }
        detectedPlayerClass = event.hsClass
        val current = state ?: return
        if (current.deckCards.isNotEmpty() && current.playerClass.isPlayable && current.playerClass != event.hsClass) {
            // The last used deck belongs to another class: recognize again
            selectedDeck = null
            state = TrackerState.empty(current.startedAt).copy(
                autoTracked = current.autoTracked,
                playerClass = event.hsClass,
                opponentClass = current.opponentClass,
                wentFirst = current.wentFirst,
            )
        } else if (current.deckCards.isEmpty() || current.playerClass == HsClass.UNKNOWN) {
            state = current.copy(playerClass = event.hsClass)
        }
    }

    private fun onOpponentCardSeen(dbfIds: List<Int>, db: CardDatabase) {
        val current = state ?: return
        // Cards the opponent's class can't play are misreadings
        val allowed = if (current.opponentClass.isPlayable) {
            dbfIds.filter { id -> db.byDbfId(id)?.isAllowedIn(current.opponentClass) ?: true }
        } else {
            dbfIds
        }
        if (allowed.isEmpty()) return
        val preferred = preferredOpponentIds()
        val id = allowed.firstOrNull { it in preferred } ?: allowed.first()
        update { state ->
            val updated = state.addOpponentCard(id)
            if (state.opponentClass == HsClass.UNKNOWN) updated.withOpponentClass(inferOpponentClass(updated, db)) else updated
        }
        // Lo que el rival mete (o destruye) en el mazo propio
        for (change in effects(id)) if (change.trigger == DeckTrigger.PLAY && change.theirs) apply(change, id, db)
    }

    /** Se ha jugado (o ha muerto) una carta propia: si su texto cambia el mazo, se cambia. */
    private fun changeDeck(candidates: List<Int>, trigger: DeckTrigger, db: CardDatabase) {
        val current = state ?: return
        val id = candidates.firstOrNull { it in current.deckCards } ?: candidates.firstOrNull() ?: return
        val changes = effects(id).filter { it.trigger == trigger && it.mine }
        if (changes.isEmpty()) return
        before.addLast(Before(id, current.turn, current.drawHistory.size, current.remaining, current.added, current.lost))
        if (before.size > 8) before.removeFirst()
        changes.forEach { apply(it, id, db) }
    }

    private fun apply(change: DeckChange, source: Int, db: CardDatabase) {
        when (change.kind) {
            DeckChange.Kind.ADD -> update { state ->
                when {
                    change.cards.isEmpty() -> state.addToDeck(AddedCards(null, change.count, change.place, source))
                    // Una de cada («los 8 tripulantes»), o varias iguales; si hay más clases que cartas, no se sabe cuáles tocan
                    change.cards.size == change.count -> change.cards.fold(state) { s, id -> s.addToDeck(AddedCards(id, 1, change.place, source)) }
                    change.cards.size == 1 -> state.addToDeck(AddedCards(change.cards[0], change.count, change.place, source))
                    else -> state.addToDeck(AddedCards(null, change.count, change.place, source))
                }
            }
            // Lo cuenta quien mira la mano, que es quien sabe cuáles eran
            DeckChange.Kind.FROM_HAND -> Unit
            DeckChange.Kind.LOSE -> update { it.loseFromDeck(change.count) }
            DeckChange.Kind.WIPE -> update { it.wipeDeck() }
            DeckChange.Kind.LOSE_CHEAP -> update { state -> state.loseWhere { id -> (db.byDbfId(id)?.cost ?: 99) <= change.count } }
            DeckChange.Kind.LOSE_ADDED -> update { it.copy(added = emptyList()) }
        }
    }

    /** La carta se soltó sin jugarla: el mazo vuelve a como estaba. */
    private fun undoChange(candidates: List<Int>) {
        val current = state ?: return
        val last = before.lastOrNull()?.takeIf { it.source in candidates && it.turn == current.turn } ?: return
        before.removeLast()
        update { if (it.drawHistory.size == last.draws) it.copy(remaining = last.remaining, added = last.added, lost = last.lost) else it.copy(added = it.added.filter { a -> a.source != last.source }) }
    }

    /** «Al empezar la partida»: con el mazo ya reconocido. */
    private fun startEffects(db: CardDatabase) {
        val current = state ?: return
        if (startDone || current.deckCards.isEmpty()) return
        startDone = true
        for (id in current.deckCards.keys) for (change in effects(id)) if (change.trigger == DeckTrigger.START && change.mine) apply(change, id, db)
    }

    private fun shuffleBack(candidates: List<Int>, db: CardDatabase) {
        val current = state ?: return
        val own = candidates.firstOrNull { current.remainingOf(it) < (current.deckCards[it] ?: 0) }
        if (own != null) seenCards += SeenCard(current.turn, candidates, returned = true)
        update { if (own != null) it.returnToDeck(own) else it.addToDeck(AddedCards(candidates.firstOrNull { id -> db.byDbfId(id) != null }, 1)) }
    }

    private fun inferOpponentClass(state: TrackerState, db: CardDatabase): HsClass =
        state.opponentCards
            .mapNotNull { id -> db.byDbfId(id)?.hsClass?.takeIf { it.isPlayable } }
            .groupingBy { it }
            .eachCount()
            .filterValues { it >= 2 }
            .maxByOrNull { it.value }
            ?.key ?: HsClass.UNKNOWN

    private fun onFriendlyCardSeen(candidates: List<Int>, fromDeck: Boolean, db: CardDatabase) {
        val current = state ?: return
        if (candidates.isEmpty()) return
        if (!fromDeck) {
            update { it.addExtraDraw(candidates.first().toString()) }
            return
        }
        seenCards += SeenCard(current.turn, candidates, returned = false)
        if (identifyDeck(current, db)) return
        update { state -> drawSeen(state, candidates, db) }
    }

    private fun onFriendlyCardMulliganed(candidates: List<Int>, db: CardDatabase) {
        val current = state ?: return
        if (candidates.isEmpty()) return
        seenCards += SeenCard(current.turn, candidates, returned = true)
        if (identifyDeck(current, db)) return
        update { state -> returnSeen(state, candidates, db) }
    }

    private fun onMulliganDone(event: GameEvent.MulliganDone, db: CardDatabase) {
        update { it.copy(mulliganOffered = resolve(it, event.offered, db), mulliganKept = resolve(it, event.kept, db)) }
    }

    /** La impresión que lleva el mazo, o la primera que se pueda jugar. */
    private fun resolve(state: TrackerState, cards: List<List<Int>>, db: CardDatabase): List<Int> =
        cards.mapNotNull { ids -> ids.firstOrNull { it in state.deckCards } ?: ids.firstOrNull { db.byDbfId(it) != null } }

    /** Recognizes the deck while none is known or the chosen one obviously doesn't match. */
    private fun identifyDeck(current: TrackerState, db: CardDatabase): Boolean {
        val seen = seenCards.map { it.candidates }
        val deckKnown = current.deckCards.isNotEmpty()
        val mismatch = deckKnown && seen.size >= 3 &&
            DeckIdentifier.score(Deck(name = "", heroClass = current.playerClass, cards = current.deckCards), seen).matched * 2 < seen.size
        if (deckKnown && !mismatch) return false
        val cls = detectedPlayerClass
        val candidates = deckCandidates().filter { cls == null || it.heroClass == cls }
        val identified = DeckIdentifier.identify(seen, candidates) ?: return false
        if (identified.cards == current.deckCards) return false
        if (mismatch) selectedDeck = null
        state = rebuildWithDeck(current, identified, db)
        return true
    }

    private fun drawSeen(state: TrackerState, candidates: List<Int>, db: CardDatabase): TrackerState {
        val id = candidates.firstOrNull { state.remainingOf(it) > 0 }
        // Con copias añadidas encima del mazo, son las primeras en salir
        if (id != null && state.addedOf(id, DeckPlace.TOP) == 0) return state.draw(id)
        candidates.firstOrNull { state.addedOf(it) > 0 }?.let { return state.takeAdded(it) }
        val card = db.byDbfId(candidates.first())
        // Una carta de otra lista que llega del mazo: es una de las que entraron sin saber cuáles eran
        if (candidates.none { it in state.deckCards }) {
            if (card != null && state.added.any { it.dbfId == null && (it.source == null || DeckEffects.couldBe(db.byDbfId(it.source), card)) }) return state.takeAdded(null).addExtraDraw(card.dbfId.toString())
            candidates.firstOrNull { it in db.shuffledTokens }?.let { token ->
                if (state.deckCards.keys.any { token in db.shuffledBy(it) }) return state.copy(early = state.early + (token to (state.early[token] ?: 0) + 1))
            }
        }
        val withExtra = state.addExtraDraw(candidates.first().toString())
        val cls = card?.hsClass
        return if (state.playerClass == HsClass.UNKNOWN && cls != null && cls.isPlayable) withExtra.copy(playerClass = cls) else withExtra
    }

    private fun returnSeen(state: TrackerState, candidates: List<Int>, db: CardDatabase): TrackerState {
        val id = candidates.firstOrNull { state.remainingOf(it) < (state.deckCards[it] ?: 0) }
        if (id != null) return state.returnToDeck(id)
        return state.removeLastExtraDraw(cardIds(candidates, db))
    }

    private fun cardIds(candidates: List<Int>, db: CardDatabase): Set<String> =
        candidates.mapTo(HashSet()) { it.toString() }

    /** Applies [deck] to the running game and replays the cards seen so far. */
    private fun rebuildWithDeck(current: TrackerState, deck: Deck, db: CardDatabase): TrackerState {
        val seenIds = seenCards.flatMap { cardIds(it.candidates, db) }.toSet()
        var state = TrackerState.start(deck, current.startedAt).copy(
            autoTracked = current.autoTracked,
            opponentClass = current.opponentClass,
            opponentCards = current.opponentCards,
            wentFirst = current.wentFirst,
            extraDraws = current.extraDraws.filter { it !in seenIds },
            timeline = current.timeline.filter { it.type == TimelineType.OPPONENT_PLAY },
            added = current.added,
            lost = current.lost,
            early = current.early,
        )
        for (seen in seenCards) {
            state = state.copy(turn = seen.turn)
            state = if (seen.returned) returnSeen(state, seen.candidates, db) else drawSeen(state, seen.candidates, db)
        }
        return state.copy(
            turn = current.turn,
            mulliganOffered = relink(current.mulliganOffered, deck, db),
            mulliganKept = relink(current.mulliganKept, deck, db),
        )
    }

    /** Pasa cada carta a la impresión que usa el mazo (p. ej. Esencial en vez de Legado). */
    private fun relink(ids: List<Int>, deck: Deck, db: CardDatabase): List<Int> = ids.map { id ->
        val name = db.byDbfId(id)?.name(GameLanguage.EN_US)
        if (id in deck.cards || name == null) id else deck.cards.keys.firstOrNull { db.byDbfId(it)?.name(GameLanguage.EN_US) == name } ?: id
    }

    fun selectDeckForCurrentGame(deck: Deck, db: CardDatabase) {
        selectedDeck = deck
        val current = state
        state = if (current == null) TrackerState.start(deck, clock()) else rebuildWithDeck(current, deck, db)
    }
}
