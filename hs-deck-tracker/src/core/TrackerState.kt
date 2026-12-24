// Derivado de "HS Deck Tracker for Android" (© stroexd y colaboradores, GPL-3.0). Modificado en diciembre de 2026.
package com.tabernatracker.app.core



/** Cartas que no estaban en la lista y han entrado en el mazo. Sin [dbfId], no se sabe cuáles son. */
data class AddedCards(val dbfId: Int?, val count: Int, val place: DeckPlace = DeckPlace.SHUFFLED, val source: Int? = null)

data class TrackerState(
    val deckId: String?,
    val deckName: String,
    val playerClass: HsClass,
    val format: GameFormat,
    val deckCards: Map<Int, Int>,
    val remaining: Map<Int, Int>,
    val drawHistory: List<Int> = emptyList(),
    val extraDraws: List<String> = emptyList(),
    val opponentClass: HsClass = HsClass.UNKNOWN,
    val opponentCards: List<Int> = emptyList(),
    val turn: Int = 1,
    val wentFirst: Boolean? = null,
    val startedAt: Long,
    val autoTracked: Boolean = false,
    val timeline: List<TimelineEvent> = emptyList(),
    val mulliganOffered: List<Int> = emptyList(),
    val mulliganKept: List<Int> = emptyList(),
    /** Lo que han metido en el mazo las cartas jugadas y todavía no se ha robado. */
    val added: List<AddedCards> = emptyList(),
    /** Cartas del mazo destruidas sin saber cuáles. */
    val lost: Int = 0,
    /** Fichas robadas antes de confirmar que se jugó la carta que las mete. */
    val early: Map<Int, Int> = emptyMap(),
) {
    val initialCount: Int get() = deckCards.values.sum()

    /** Las que quedan de la lista. */
    val listCount: Int get() = remaining.values.sum()
    val addedCount: Int get() = added.sumOf { it.count }

    /** Las que quedan de verdad en el mazo, con las añadidas y sin las destruidas. */
    val remainingCount: Int get() = (listCount + addedCount - lost).coerceAtLeast(0)
    val drawnCount: Int get() = initialCount - listCount

    fun remainingOf(dbfId: Int): Int = remaining[dbfId] ?: 0

    fun addedOf(dbfId: Int?, place: DeckPlace? = null): Int = added.sumOf { if (it.dbfId == dbfId && (place == null || it.place == place)) it.count else 0 }

    /**
     * Probabilidad de robar alguna copia en los próximos [draws] robos con lo que hay ahora en el mazo. Primero salen las que
     * están encima, luego las mezcladas y al final las de debajo. Las destruidas no la cambian: no se sabe cuáles eran.
     */
    fun drawChance(dbfId: Int?, draws: Int): Double {
        var left = draws
        val top = added.filter { it.place == DeckPlace.TOP }.sumOf { it.count }
        if (top > 0) {
            if (addedOf(dbfId, DeckPlace.TOP) > 0) return DrawOdds.within(top, addedOf(dbfId, DeckPlace.TOP), left)
            left -= top
            if (left <= 0) return 0.0
        }
        val mixed = listCount + added.filter { it.place == DeckPlace.SHUFFLED }.sumOf { it.count }
        val copies = (if (dbfId == null) 0 else remainingOf(dbfId)) + addedOf(dbfId, DeckPlace.SHUFFLED)
        if (copies > 0) return DrawOdds.within(mixed, copies, left)
        val under = addedOf(dbfId, DeckPlace.BOTTOM)
        left -= (mixed - lost).coerceAtLeast(0)
        return if (under == 0 || left <= 0) 0.0 else DrawOdds.within(added.filter { it.place == DeckPlace.BOTTOM }.sumOf { it.count }, under, left)
    }

    fun nextDrawChance(dbfId: Int): Double = drawChance(dbfId, 1)

    fun addToDeck(cards: AddedCards): TrackerState {
        if (cards.count <= 0) return this
        val ahead = cards.dbfId?.let { early[it] } ?: 0
        if (ahead > 0) return copy(early = early - cards.dbfId!!).addToDeck(cards.copy(count = cards.count - ahead))
        val same = added.indexOfFirst { it.dbfId == cards.dbfId && it.place == cards.place && it.source == cards.source }
        return copy(added = if (same < 0) added + cards else added.toMutableList().apply { this[same] = this[same].copy(count = this[same].count + cards.count) })
    }

    /** Se ha robado (o quitado a mano) una de las añadidas. */
    fun takeAdded(dbfId: Int?): TrackerState {
        val index = added.indexOfFirst { it.dbfId == dbfId && it.place == DeckPlace.TOP }.takeIf { it >= 0 }
            ?: added.indexOfFirst { it.dbfId == dbfId && it.place == DeckPlace.SHUFFLED }.takeIf { it >= 0 } ?: added.indexOfFirst { it.dbfId == dbfId }
        if (index < 0) return this
        val left = added[index].count - 1
        return copy(added = added.toMutableList().apply { if (left > 0) this[index] = this[index].copy(count = left) else removeAt(index) })
    }

    fun loseFromDeck(count: Int): TrackerState = copy(lost = (lost + count).coerceAtMost(listCount + addedCount))

    fun wipeDeck(): TrackerState = copy(remaining = remaining.mapValues { 0 }, added = emptyList(), lost = 0)

    /** Se destruyen las que cumplen [gone]. */
    fun loseWhere(gone: (Int) -> Boolean): TrackerState =
        copy(remaining = remaining.mapValues { (id, n) -> if (gone(id)) 0 else n }, added = added.filterNot { it.dbfId != null && gone(it.dbfId) })

    private fun event(type: TimelineType, dbfId: Int? = null, cardId: String? = null) =
        TimelineEvent(turn, type, dbfId, cardId)

    fun draw(dbfId: Int): TrackerState {
        val left = remainingOf(dbfId)
        if (left <= 0) return this
        return copy(
            remaining = remaining + (dbfId to left - 1),
            drawHistory = drawHistory + dbfId,
            timeline = timeline + event(TimelineType.DRAW, dbfId),
        )
    }

    fun undoLastDraw(): TrackerState {
        val last = drawHistory.lastOrNull() ?: return this
        val index = timeline.indexOfLast { it.type == TimelineType.DRAW && it.dbfId == last }
        return copy(
            remaining = remaining + (last to remainingOf(last) + 1),
            drawHistory = drawHistory.dropLast(1),
            timeline = if (index >= 0) timeline.toMutableList().apply { removeAt(index) } else timeline,
        )
    }

    fun returnToDeck(dbfId: Int): TrackerState {
        val original = deckCards[dbfId] ?: return this
        val left = remainingOf(dbfId)
        if (left >= original) return this
        val index = drawHistory.lastIndexOf(dbfId)
        val history = if (index >= 0) drawHistory.toMutableList().apply { removeAt(index) } else drawHistory
        return copy(
            remaining = remaining + (dbfId to left + 1),
            drawHistory = history,
            timeline = timeline + event(TimelineType.RETURN, dbfId),
        )
    }

    fun addExtraDraw(cardId: String): TrackerState =
        copy(extraDraws = extraDraws + cardId, timeline = timeline + event(TimelineType.EXTRA_DRAW, cardId = cardId))

    fun removeLastExtraDraw(cardIds: Collection<String>): TrackerState {
        val index = extraDraws.indexOfLast { it in cardIds }
        if (index < 0) return this
        val timelineIndex = timeline.indexOfLast { it.type == TimelineType.EXTRA_DRAW && it.cardId == extraDraws[index] }
        return copy(
            extraDraws = extraDraws.toMutableList().apply { removeAt(index) },
            timeline = if (timelineIndex >= 0) timeline.toMutableList().apply { removeAt(timelineIndex) } else timeline,
        )
    }

    fun addOpponentCard(dbfId: Int): TrackerState =
        copy(opponentCards = opponentCards + dbfId, timeline = timeline + event(TimelineType.OPPONENT_PLAY, dbfId))

    fun removeOpponentCardAt(index: Int): TrackerState {
        if (index !in opponentCards.indices) return this
        var seen = -1
        val eventIndex = timeline.indexOfFirst { it.type == TimelineType.OPPONENT_PLAY && ++seen == index }
        return copy(
            opponentCards = opponentCards.toMutableList().apply { removeAt(index) },
            timeline = if (eventIndex >= 0) timeline.toMutableList().apply { removeAt(eventIndex) } else timeline,
        )
    }

    fun withOpponentClass(cls: HsClass): TrackerState = copy(opponentClass = cls)

    fun nextTurn(): TrackerState = copy(turn = turn + 1)

    fun previousTurn(): TrackerState = copy(turn = (turn - 1).coerceAtLeast(1))

    fun withWentFirst(first: Boolean?): TrackerState = copy(wentFirst = first)

    fun resetForNewGame(now: Long): TrackerState = copy(
        remaining = deckCards,
        drawHistory = emptyList(),
        extraDraws = emptyList(),
        opponentClass = HsClass.UNKNOWN,
        opponentCards = emptyList(),
        turn = 1,
        wentFirst = null,
        startedAt = now,
        timeline = emptyList(),
        mulliganOffered = emptyList(),
        mulliganKept = emptyList(),
        added = emptyList(),
        lost = 0,
        early = emptyMap(),
    )

    fun toMatchRecord(
        result: MatchResult,
        now: Long,
        source: MatchSource = if (autoTracked) MatchSource.AUTO else MatchSource.TRACKER,
        opponentArchetype: String? = null,
    ): MatchRecord = MatchRecord(
        timestamp = now,
        deckId = deckId,
        deckName = deckName,
        playerClass = playerClass,
        opponentClass = opponentClass,
        result = result,
        format = format,
        wentFirst = wentFirst,
        turns = turn,
        durationSeconds = ((now - startedAt) / 1000).toInt().takeIf { it > 0 },
        opponentCards = opponentCards,
        opponentArchetype = opponentArchetype,
        source = source,
        timeline = timeline,
        mulliganOffered = mulliganOffered,
        mulliganKept = mulliganKept,
    )

    companion object {
        fun start(deck: Deck, now: Long): TrackerState = TrackerState(
            deckId = deck.id,
            deckName = deck.name,
            playerClass = deck.heroClass,
            format = deck.format,
            deckCards = deck.cards,
            remaining = deck.cards,
            startedAt = now,
        )

        fun empty(now: Long): TrackerState = TrackerState(
            deckId = null,
            deckName = "",
            playerClass = HsClass.UNKNOWN,
            format = GameFormat.STANDARD,
            deckCards = emptyMap(),
            remaining = emptyMap(),
            startedAt = now,
        )
    }
}
