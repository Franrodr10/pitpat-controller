package com.tabernatracker.app.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.IOException

data class Settings(
    val language: GameLanguage = GameLanguage.ES_ES,
    val side: OverlaySide = OverlaySide.RIGHT,
    val opacity: Float = 0.92f,
    val scale: Float = 1f,
    val showOdds: Boolean = true,
    val hideDrawn: Boolean = false,
    /** Nulo: reconocer el mazo por las cartas de la mano inicial. */
    val activeDeckId: String? = null,
    val format: GameFormat = GameFormat.STANDARD,
    val diagnostics: Boolean = false,
    /** El % de cada carta: verla en los próximos robos (1, 2, 3 o 5). */
    val oddsDraws: Int = 1,
    /** Poner al día mazos, guías y cartas una vez al día, sin abrir la app. */
    val autoUpdate: Boolean = true,
    /** Guardar solos los mazos con los que se juega. */
    val autoDecks: Boolean = true,
    /** Al mantener pulsada una carta con azar, enseñar qué puede salir. */
    val showPools: Boolean = true,
    /** Enseñar sobre cada carta del mulligan cuánta gente se la queda. */
    val showMulligan: Boolean = true,
    /** Cuánto se sube o se baja ese dato, en partes de la altura de la pantalla. */
    val mulliganShift: Float = 0f,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("language", language.name).put("side", side.name).put("opacity", opacity.toDouble()).put("scale", scale.toDouble())
        .put("showOdds", showOdds).put("hideDrawn", hideDrawn).put("format", format.name).put("diagnostics", diagnostics)
        .put("oddsDraws", oddsDraws).put("autoUpdate", autoUpdate).put("autoDecks", autoDecks).put("showPools", showPools)
        .put("showMulligan", showMulligan).put("mulliganShift", mulliganShift.toDouble())
        .also { o -> activeDeckId?.let { o.put("activeDeckId", it) } }

    companion object {
        val ODDS = listOf(1, 2, 3, 5)

        fun fromJson(o: JSONObject): Settings = Settings(
            language = GameLanguage.fromName(o.optString("language")),
            side = if (o.optString("side") == "LEFT") OverlaySide.LEFT else OverlaySide.RIGHT,
            opacity = o.optDouble("opacity", 0.92).toFloat().coerceIn(0.4f, 1f),
            scale = o.optDouble("scale", 1.0).toFloat().coerceIn(0.8f, 1.4f),
            showOdds = o.optBoolean("showOdds", true),
            hideDrawn = o.optBoolean("hideDrawn", false),
            activeDeckId = o.optString("activeDeckId").ifEmpty { null },
            format = if (o.optString("format") == "WILD") GameFormat.WILD else GameFormat.STANDARD,
            diagnostics = o.optBoolean("diagnostics", false),
            oddsDraws = o.optInt("oddsDraws", 1).takeIf { it in ODDS } ?: 1,
            autoUpdate = o.optBoolean("autoUpdate", true),
            autoDecks = o.optBoolean("autoDecks", true),
            showPools = o.optBoolean("showPools", true),
            showMulligan = o.optBoolean("showMulligan", true),
            mulliganShift = o.optDouble("mulliganShift", 0.0).toFloat().coerceIn(-0.3f, 0.3f),
        )
    }
}

/** Una línea de la ventana flotante. [index] es la posición en la lista de cartas del rival. */
class CardRow(
    val dbfId: Int,
    val name: String,
    val cost: Int,
    val rarityColor: Long,
    val count: Int,
    val chance: Double? = null,
    val index: Int = -1,
)

/** El dato que va sobre una carta ofrecida. [x] e [y]: dónde está su nombre, de 0 a 1 en la pantalla. [win]: victorias al tenerla en la mano inicial. */
class MulliganTip(val dbfId: Int, val x: Float, val y: Float, val keep: Double?, val win: Double?, val mine: String?)

/** [keep]: parte de los jugadores que se la queda; nulo si no hay datos de HSReplay. */
class MulliganRow(val dbfId: Int, val name: String, val cost: Int, val advice: Advice, val detail: String, val keep: Double?)

/** Una carta entre las que elegir (Descubrir o Arena). [rate]: victorias al elegirla, si se sabe. [mark]: lo que se pone en su lugar. */
class PickRow(val dbfId: Int, val name: String, val cost: Int, val rate: Double?, val detail: String, val best: Boolean, val mark: String? = null)

/** [share]: parte de los mazos del meta de su clase que lo llevan. */
class SecretRow(val name: String, val cost: Int, val share: Double?)

/** Segundos de este turno y totales de cada jugador. [mine] es de quién es el turno. */
class TurnClock(val seconds: Int, val mine: Boolean, val mySeconds: Int, val theirSeconds: Int)

/** Una lista más jugada que la guardada: qué entra y qué sale. */
class NewerDeck(val deck: MetaDeck, val adds: Map<Int, Int>, val cuts: Map<Int, Int>)

/** Todo lo que pinta la ventana flotante, ya calculado. */
class OverlayModel(
    val inGame: Boolean,
    val status: String,
    val deckName: String,
    val deckKnown: Boolean,
    val turn: Int,
    val left: Int,
    val total: Int,
    val wentFirst: Boolean?,
    val opponentClass: HsClass,
    val deck: List<CardRow>,
    val extra: List<CardRow>,
    val opponent: List<CardRow>,
    val predictionName: String?,
    val predictionDetail: String,
    val predicted: List<CardRow>,
    val matchup: String?,
    val mulligan: List<MulliganRow>,
    val mulliganSource: String,
    /** Marcador de hoy. */
    val session: WinRate,
    /** Cómo acabó la última partida, para verlo y poder corregirlo. */
    val last: MatchRecord?,
    val warning: String?,
    val clock: TurnClock?,
    val picks: List<PickRow>,
    val picksTitle: String,
    val picksNote: String,
    /** Cómo le va a este mazo contra esta clase y contra el mazo que parece llevar el rival, según HSReplay. */
    val crowdMatchups: List<String>,
    val secrets: List<SecretRow>,
    val fatigue: String?,
    /** Qué puede salir de la carta que se está mirando. */
    val focus: FocusView? = null,
    /** Lo que ha entrado en el mazo durante la partida. Las que no se sabe cuáles son llevan dbfId 0. */
    val added: List<CardRow> = emptyList(),
    /** Cartas del mazo destruidas sin saber cuáles. */
    val lost: Int = 0,
)

class CaptureStatus {
    @Volatile var active = false
    @Volatile var frames = 0
    @Volatile var lastFrameAt = 0L
    @Volatile var readMillis = 0L
    @Volatile var error: String? = null
    @Volatile var lines: List<String> = emptyList()

    /** Dibujos del mazo preparados y los que hacen falta. */
    @Volatile var pictures = 0
    @Volatile var picturesWanted = 0

    /** Lo que se reconoce ahora mismo por los dibujos y lo que se tarda. */
    @Volatile var seen = ""
    @Volatile var lookMillis = 0L
}

/**
 * Une el reconocimiento, la partida en curso, los mazos y el historial. No depende de Android: se prueba en el ordenador.
 * Todo el estado se toca con el candado de la instancia.
 */
class Hub(
    private val dir: File,
    private val hsReplay: String = "https://hsreplay.net",
    cardsUrl: String = "https://api.hearthstonejson.com",
    private val clock: () -> Long = System::currentTimeMillis,
) {
    var db: CardDatabase = CardDatabase.EMPTY
        private set
    var settings = Settings()
        private set
    var decks: List<Deck> = emptyList()
        private set
    var matches: List<MatchRecord> = emptyList()
        private set
    /** Lo que ha visto este lector: el mulligan de cada partida y las que la original no llegó a guardar. */
    private var seen: List<MatchRecord> = emptyList()
    private var theirs: List<MatchRecord> = emptyList()

    var meta: Map<GameFormat, List<MetaDeck>> = emptyMap()
        private set
    private var metaTimes: Map<GameFormat, Long> = emptyMap()

    /** Cuándo se bajó el listado que se está viendo. */
    val metaFetchedAt: Long get() = metaTimes[settings.format] ?: 0L
    private var archetypeNames: Map<Int, String> = emptyMap()

    /** Guías de mulligan de HSReplay, por la clave de [guideKey]. */
    private var guides: Map<String, MulliganData> = emptyMap()
    private val guideMisses = HashMap<String, Long>()
    private val guideAsked = HashSet<String>()

    /** Trabajo de red que hace falta ya (una guía a mitad del mulligan, qué elegir al descubrir…): va fuera de este hilo. */
    @Volatile var onNetwork: (() -> Unit) -> Unit = {}

    val capture = CaptureStatus()
    val tracker = TrackerController(clock)
    private var vision: VisionGameTracker? = null
    private var effects = DeckEffects(db)
    /** Fichas que se lanzan o se invocan solas al robarlas. */
    private var fleeting: Set<Int> = emptySet()
    private var index: CardNameIndex? = null
    private var indexLanguage: GameLanguage? = null
    private var staleIndex = false
    private var noticeUntil = 0L
    private var notice: String? = null

    private val store = Store(dir, clock) { say(it) }
    val community = Community(store, hsReplay, clock)
    private val cardUpdate = CardUpdate(File(dir, CARDS_FILE), cardsUrl)

    /** Versión de cartas publicada, si es más nueva que la que tiene la app. */
    @Volatile var newerCards: Int? = null
        private set
    @Volatile private var cardsCheckedAt = 0L

    private val arenaWatcher = ArenaWatcher()
    private val menu = MenuWatcher()

    /** Nombre del mazo elegido en el juego para la partida en curso. */
    private var playedName: String? = null
    private var turnStartedAt = 0L
    private var myMillis = 0L
    private var theirMillis = 0L

    /** Espera entre intentos mientras HSReplay calcula (respuesta 202). */
    var retryPause = 2_500L
        set(value) {
            field = value
            community.retryPause = value
        }

    /** Se llama desde cualquier hilo después de cada cambio visible. */
    @Volatile var onChange: () -> Unit = {}

    init {
        readFile("settings.json")?.let { settings = Settings.fromJson(JSONObject(it)) }
        readFile("decks.json")?.let { decks = JSONArray(it).mapObjects(Deck::fromJson) }
        readFile("matches.json")?.let { seen = JSONArray(it).mapObjects(MatchRecord::fromJson) }
        merge()
        readFile("meta.json")?.let(::readMeta)
        readFile("mulligan.json")?.let(::readGuides)
        tracker.deckCandidates = { decks.filter { !it.partial }.sortedByDescending { it.updatedAt } + metaDecks().map { it.toDeck(settings.format, 0) } }
        tracker.effects = { effects.of(it) }
        tracker.preferredOpponentIds = { metaDecks(gameFormat()).flatMapTo(HashSet()) { it.cards.keys } }
        settings.activeDeckId?.let { id -> deck(id)?.let { tracker.preselect(it) } }
    }

    // ---------- Archivos ----------

    private fun readFile(name: String): String? = store.read(name)
    private fun writeFile(name: String, text: String) = store.write(name, text)

    private fun saveDecks() = writeFile("decks.json", JSONArray().also { a -> decks.forEach { a.put(it.toJson()) } }.toString())
    private fun saveMatches() = writeFile("matches.json", JSONArray().also { a -> seen.forEach { a.put(it.toJson()) } }.toString())

    // ---------- Lo que guarda HS Deck Tracker ----------

    /** Mazos, partidas e idioma de la app original, que son los que valen. */
    @Synchronized
    fun follow(theirDecks: List<Deck>, theirMatches: List<MatchRecord>, language: GameLanguage?) {
        decks = theirDecks.map { it.withCompanions(db) }
        theirs = theirMatches
        if (language != null && language != settings.language) {
            settings = settings.copy(language = language)
            writeFile("settings.json", settings.toJson().toString())
        }
        merge()
        changed()
    }

    private fun merge() {
        val known = theirs.mapTo(HashSet()) { it.id }
        val free = seen.filter { it.id !in known }.toMutableList()
        val linked = HashMap<String, MatchRecord>()
        for (m in theirs) {
            val same = seen.firstOrNull { it.id == m.id } ?: free.filter { it.isLocal && isSameGame(it, m) }.minByOrNull { Math.abs(it.timestamp - m.timestamp) } ?: continue
            free.remove(same)
            linked[m.id] = same
        }
        if (linked.any { (id, own) -> own.id != id }) {
            // A partir de aquí van unidas: si la borras en la original, desaparece también de los paneles
            val renamed = linked.entries.filter { it.value.id != it.key }.associate { it.value.id to it.key }
            seen = seen.map { m -> renamed[m.id]?.let { m.copy(id = it) } ?: m }
            saveMatches()
        }
        matches = (theirs.map { m ->
            val own = linked[m.id] ?: return@map m
            m.copy(mulliganOffered = own.mulliganOffered, mulliganKept = own.mulliganKept)
        } + free.filter { it.isLocal }).sortedBy { it.timestamp }
    }

    private fun isSameGame(own: MatchRecord, other: MatchRecord): Boolean = Math.abs(own.timestamp - other.timestamp) <= SAME_GAME &&
        (own.opponentClass == other.opponentClass || !own.opponentClass.isPlayable || !other.opponentClass.isPlayable)

    private fun readMeta(text: String) {
        val root = JSONObject(text)
        metaTimes = listOf(GameFormat.STANDARD, GameFormat.WILD).associateWith { root.optLong("ts_${it.name}", root.optLong("ts")) }
        meta = listOf(GameFormat.STANDARD, GameFormat.WILD).mapNotNull { format ->
            root.optJSONArray(format.name)?.let { format to it.mapObjects(MetaDeck::fromJson) }
        }.toMap()
    }

    // ---------- Ajustes, mazos e historial ----------

    @Synchronized
    fun loadCards(database: CardDatabase) {
        db = database
        pools = PoolCalculator(database)
        effects = DeckEffects(database)
        fleeting = database.shuffledTokens.filterTo(HashSet()) { id -> database.byDbfId(id)?.textEn?.let { "Cast When Drawn" in it || "Casts When Drawn" in it || "Summoned When Drawn" in it } == true }
        setsOf = null
        cachedFocus = null
        // A mitad de partida se sigue con las cartas de antes: cambiarlas la cortaría
        if (inGame) staleIndex = true else index = null
        // Los códigos guardados no llevan los acompañantes de las cartas Fabulosas
        decks = decks.map { it.withCompanions(database) }
        settings.activeDeckId?.let { id -> if (tracker.state == null) deck(id)?.let { tracker.preselect(it) } }
        changed()
    }

    @Synchronized
    fun update(transform: (Settings) -> Settings) {
        val next = transform(settings)
        if (next == settings) return
        settings = next
        writeFile("settings.json", next.toJson().toString())
        changed()
    }

    @Synchronized
    fun deck(id: String?): Deck? = decks.firstOrNull { it.id == id }

    /** Devuelve los mazos nuevos; los que ya estaban guardados no se duplican. */
    @Synchronized
    fun importDecks(text: String): List<Deck> {
        val now = clock()
        val added = ArrayList<Deck>()
        for (parsed in DeckTextParser.parseAll(text)) {
            val deck = Deck.fromDefinition(parsed.definition, parsed.name, db, now + added.size)
            if ((decks + added).any { !it.partial && it.sameList(deck) }) continue
            // Si es un mazo que ya se iba completando solo, se queda con su historial
            val started = decks.firstOrNull { it.partial && it.heroClass == deck.heroClass && (parsed.name?.let { n -> byName(n, deck.heroClass)?.id == it.id } == true || covers(deck.cards, it.cards)) }
            if (started != null) {
                decks = decks.filterNot { it.id == started.id }
                added += deck.copy(id = started.id, name = parsed.name?.trim()?.ifEmpty { null } ?: started.name)
            } else {
                added += deck
            }
        }
        if (added.isNotEmpty()) {
            decks = decks + added
            saveDecks()
            changed()
        }
        return added
    }

    @Synchronized
    fun saveMetaDeck(id: String): Deck? {
        val source = anyMetaDeck(id) ?: return null
        val deck = source.toDeck(formatOf(id), clock()).copy(id = java.util.UUID.randomUUID().toString())
        decks.firstOrNull { it.sameList(deck) }?.let { return it }
        decks = decks + deck
        saveDecks()
        changed()
        return deck
    }

    @Synchronized
    fun renameDeck(id: String, name: String) {
        val clean = name.trim().take(60)
        if (clean.isEmpty()) return
        decks = decks.map { if (it.id == id) it.copy(name = clean) else it }
        saveDecks()
        changed()
    }

    @Synchronized
    fun deleteDeck(id: String) {
        decks = decks.filterNot { it.id == id }
        saveDecks()
        if (settings.activeDeckId == id) chooseDeck(null)
        changed()
    }

    /** Fija un mazo, o vuelve al reconocimiento automático con null. Si hay partida, se aplica ya. */
    @Synchronized
    fun chooseDeck(id: String?) {
        val deck = deck(id)?.takeIf { !it.partial }
        settings = settings.copy(activeDeckId = deck?.id)
        writeFile("settings.json", settings.toJson().toString())
        if (deck != null) {
            if (tracker.state != null) tracker.selectDeckForCurrentGame(deck, db) else tracker.preselect(deck)
        } else {
            tracker.preselect(null)
        }
        changed()
    }

    @Synchronized
    fun deleteMatch(id: String) {
        seen = seen.filterNot { it.id == id }
        saveMatches()
        merge()
        changed()
    }

    @Synchronized
    fun setMatchResult(id: String, result: MatchResult) {
        seen = seen.map { if (it.id == id) it.copy(result = result, guessed = false) else it }
        saveMatches()
        merge()
        changed()
    }


    // ---------- Partida en curso ----------

    /** Siempre desde el hilo de lectura. */
    @Synchronized
    fun onFrame(frame: OcrFrame, notes: MutableList<String>? = null): List<GameEvent> {
        if (db.isEmpty) return emptyList()
        val running = inGame
        if (index == null || ((staleIndex || indexLanguage != settings.language) && !running)) {
            index = db.nameIndex(settings.language)
            staleIndex = false
            indexLanguage = settings.language
            vision = null
        }
        val reader = vision ?: VisionGameTracker(
            index!!, contextProvider = ::likelyCards, fleeting = fleeting,
            returnsHand = { id -> effects.of(id).firstOrNull { it.trigger == DeckTrigger.PLAY && it.kind == DeckChange.Kind.FROM_HAND }?.count },
        ).also { vision = it }
        reader.decisionLog = notes?.let { list -> { note: String -> list.add(note); Unit } }
        val offerBefore = reader.mulliganOffer
        val phaseBefore = reader.phase
        val choiceBefore = reader.choice
        val events = reader.onFrame(frame)
        for (event in events) {
            if (event is GameEvent.GameStarted) {
                playedName = menu.pickedName?.takeIf { clock() - menu.pickedAt < PICKED_MAX_AGE }
                if (settings.activeDeckId == null) tracker.preselect(playedName?.let { byName(it, null) }?.takeIf { !it.partial })
                turnStartedAt = 0
                myMillis = 0
                theirMillis = 0
                focusId = null
                suspect = null
                watfinHeld = false
            }
            if (event is GameEvent.TurnChanged) countTurn(reader.ownTurn != true)
            if (event is GameEvent.GameEnded) finish(event.result, event.sure) else tracker.onGameEvent(event, db)
        }
        followFinger(reader, frame)
        followChoice(reader)
        val inMenu = !inGame && readMenu(frame)
        val drafting = if (inGame) arenaWatcher.reset() else arenaWatcher.onFrame(frame, index!!, community.arena?.cards?.keys.orEmpty())
        if (drafting && arenaWatcher.pick != null) onNetwork { if (community.refreshArena(db, force = false) == null) changed() }
        capture.frames++
        capture.lastFrameAt = clock()
        if (reader.mulliganOffer != offerBefore) {
            mulliganDeck(tracker.state)?.let { if (guideFor(it) == null && guideAsked.add(it.id)) onNetwork { refreshGuide(it, force = false) } }
        }
        if (events.any { it is GameEvent.MulliganDone || it is GameEvent.FriendlyCardSeen }) askForGame()
        if (inMenu || drafting || reader.choice != choiceBefore || events.isNotEmpty() || reader.phase != phaseBefore || reader.mulliganOffer != offerBefore) changed()
        return events
    }

    /** Cierra la cuenta del turno que acaba. [mineEnded]: era del jugador. */
    private fun countTurn(mineEnded: Boolean) {
        val now = clock()
        if (turnStartedAt > 0) {
            if (mineEnded) myMillis += now - turnStartedAt else theirMillis += now - turnStartedAt
        }
        turnStartedAt = now
    }

    private fun turnClock(): TurnClock? {
        val mine = vision?.ownTurn
        if (phase != VisionGameTracker.Phase.PLAYING || turnStartedAt == 0L || mine == null) return null
        val current = clock() - turnStartedAt
        return TurnClock(
            (current / 1000).toInt(), mine, ((myMillis + if (mine) current else 0) / 1000).toInt(), ((theirMillis + if (mine) 0 else current) / 1000).toInt(),
        )
    }

    private val asked = HashSet<String>()

    /** Lo que hará falta en esta partida: qué se elige con cada carta que descubre y cómo le va al mazo contra cada clase. */
    private fun askForGame() {
        val state = tracker.state ?: return
        val format = gameFormat()
        val ids = discoverSources(state).filter { community.choices(it, format) == null && asked.add("$it-$format") }
        if (ids.isNotEmpty()) onNetwork { if (community.refreshChoices(ids, format)) changed() }
        val list = currentDeck(state)?.let(::metaTwin)?.id ?: return
        if (asked.add("$list-$format")) onNetwork { if (community.refreshByClass(list, format)) changed() }
    }

    // ---------- El sospechoso del Watpez ----------

    private var suspect: SuspectFinder? = null

    /** Se ha visto ampliado en la mano. */
    private var watfinHeld = false

    /** Ha pasado por la mano: lo que se está eligiendo puede ser suyo. */
    private fun watfinDrawn(state: TrackerState): Boolean =
        watfinHeld || WATFIN in state.drawHistory || WATFIN.toString() in state.extraDraws || (state.deckCards[WATFIN] ?: 0) > state.remainingOf(WATFIN)

    private fun followChoice(reader: VisionGameTracker) {
        val options = reader.choice
        if (WATFIN in reader.inspected) watfinHeld = true
        if (options.size != 3) {
            if (options.isEmpty()) suspect = null
            return
        }
        if (suspect?.options == options) return
        val state = tracker.state
        val minions = options.all { ids -> ids.any { db.byDbfId(it)?.type == CardType.MINION } }
        val mine = state != null && (watfinDrawn(state) || WATFIN in state.deckCards)
        val wild = gameFormat() == GameFormat.WILD
        val sets = standardSets()
        suspect = if (minions && mine) SuspectFinder(db, options, settings.language) { it.type == CardType.MINION && (wild || it.set in sets) } else null
    }

    /** Cartas en pantalla cuyas cifras hacen falta; nulo si ninguna. */
    @Synchronized
    fun facesWanted(): List<CardSpot>? = if (suspect?.done == false) vision?.choiceSpots?.takeIf { it.size == 3 } else null

    @Synchronized
    fun onFaces(faces: List<CardFace>) {
        suspect?.add(faces) ?: return
        changed()
    }

    private fun suspectPicks(state: TrackerState): Picks? {
        val finder = suspect ?: return null
        val verdict = finder.verdict()
        val drawn = watfinDrawn(state)
        // Sin haberlo visto en la mano, solo si está clarísimo
        if (!drawn && !verdict.sure) return null
        val rows = verdict.rows.mapIndexed { i, r ->
            val here = i == verdict.index
            PickRow(r.dbfId, r.name, r.cost, null, r.clue ?: "De verdad: ${r.truth}", here, if (here) (if (verdict.sure) "¡Esta!" else "¿Esta?") else "")
        }
        val note = when {
            verdict.sure -> "Elige esa y el Watpez gana +1/+1."
            verdict.index >= 0 -> "Es la que no cuadra, pero no he podido leer bien las otras. Compruébalo con sus datos."
            finder.frames >= 3 -> "No veo cuál es. Busca la carta que no coincida con sus datos."
            else -> "Mirando las tres cartas…"
        }
        return Picks("Watpez: la sospechosa", note, rows)
    }

    // ---------- Qué puede salir ----------

    private var pools = PoolCalculator(db)
    private var focusId: Int? = null
    private var focusRival = false
    private var focusPinned = false
    private var focusUntil = 0L
    private var wasChoosing = false

    /** Coste elegido a mano o leído en la carta, para las que dependen de la partida. */
    private var focusCost: Int? = null

    /** La carta que se mantiene pulsada en el juego se queda en la ventana unos segundos después de soltarla. */
    private fun followFinger(reader: VisionGameTracker, frame: OcrFrame) {
        // Al empezar a elegir se aparta, aunque se hubiera abierto a mano: lo que importa son las opciones
        val choosing = reader.choice.size >= 2
        if (choosing && !wasChoosing) focusId = null
        wasChoosing = choosing
        if (!settings.showPools) return
        val own = tracker.state?.deckCards?.keys.orEmpty()
        val held = reader.inspected.let { ids -> ids.firstOrNull { it in own } ?: ids.firstOrNull { db.byDbfId(it) != null } } ?: return
        if (held == focusId) {
            if (!focusPinned) costRead(held, frame)?.let { if (it != focusCost) { focusCost = it; changed() } }
            focusUntil = clock() + FOCUS_MILLIS
            return
        }
        if (pools.pools(held).isEmpty()) return
        focusId = held
        focusCost = costRead(held, frame)
        focusRival = false
        focusPinned = false
        focusUntil = clock() + FOCUS_MILLIS
        askChoices(held)
        changed()
    }

    /** «Invoca un esbirro de coste 3», leído en la carta ampliada: en las que mejoran, el número de verdad es ese. */
    private fun costRead(id: Int, frame: OcrFrame): Int? {
        if (db.byDbfId(id)?.variable != true) return null
        val text = frame.lines.filter { !ScreenRegions.isHand(it) }.sortedBy { it.centerY }.joinToString(" ") { it.text.lowercase() }
        val m = Regex("coste\\s*(?:de\\s*)?\\(?(\\d{1,2})|\\(?(\\d{1,2})\\)?\\s*-?\\s*cost").find(text) ?: return null
        return m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.toInt()?.takeIf { it in 0..12 }
    }

    /** Sube o baja el coste con el que se calcula. */
    @Synchronized
    fun stepFocusCost(by: Int) {
        val now = focusView()?.cost ?: return
        focusCost = (now + by).coerceIn(0, 12)
        focusPinned = true
        changed()
    }

    private fun askChoices(id: Int) {
        val format = gameFormat()
        if (db.byDbfId(id)?.discovers == true && community.choices(id, format) == null && asked.add("$id-$format")) onNetwork { if (community.refreshChoices(listOf(id), format)) changed() }
    }

    /** Abre a mano lo que puede salir de una carta. Devuelve false si no tiene nada al azar. */
    @Synchronized
    fun openFocus(dbfId: Int, rival: Boolean = false): Boolean {
        if (pools.pools(dbfId).isEmpty()) return false
        focusId = dbfId
        focusCost = null
        focusRival = rival
        focusPinned = true
        if (focusView() == null) {
            focusId = null
            return false
        }
        askChoices(dbfId)
        changed()
        return true
    }

    /** Al tocar la lista deja de cerrarse sola. */
    @Synchronized
    fun keepFocus() {
        focusPinned = true
    }

    @Synchronized
    fun closeFocus() {
        focusId = null
        changed()
    }

    private class CachedFocus(val key: List<Any?>, val view: FocusView?)
    private var cachedFocus: CachedFocus? = null

    private fun focusView(): FocusView? {
        val id = focusId ?: return null
        if (!focusPinned && clock() >= focusUntil) {
            focusId = null
            return null
        }
        val state = tracker.state
        val cls = (if (focusRival) state?.opponentClass else state?.playerClass) ?: HsClass.UNKNOWN
        val format = gameFormat()
        val rates = if (focusRival) null else community.choices(id, format)
        val left = if (state == null || focusRival) emptyMap() else state.deckCards.keys.associateWith { state.remainingOf(it) }
        // La ventana se repinta cada segundo: solo se recalcula si cambia algo
        val key = listOf(id, cls, format, rates?.size, left, settings.language, focusPinned, focusCost, db.version)
        cachedFocus?.let { if (it.key == key) return it.view }
        val view = poolsOf(id, cls, format, left, rates, focusPinned, FocusBuilder.OVERLAY_ROWS, focusCost)
        cachedFocus = CachedFocus(key, view)
        return view
    }

    /** Qué puede salir de una carta jugada por [cls] en ese formato. */
    fun poolsOf(id: Int, cls: HsClass, format: GameFormat, deck: Map<Int, Int>, rates: Map<Int, ChoiceStat>?, pinned: Boolean = true, limit: Int = Int.MAX_VALUE, costNow: Int? = null): FocusView? =
        FocusBuilder(db, pools).build(id, cls, format == GameFormat.WILD, standardSets(), deck, rates, settings.language, pinned, limit, costNow)

    fun hasPools(id: Int): Boolean = pools.pools(id).isNotEmpty()
    fun poolsDependOnClass(id: Int): Boolean = pools.pools(id).any { !it.fromDeck && (it.filter.owner == Owner.MINE_OR_NEUTRAL || it.filter.owner == Owner.MINE || it.filter.owner == Owner.OTHER) }

    /** Que se pueda jugar en el formato elegido en Ajustes. */
    fun isLegal(card: Card): Boolean = settings.format == GameFormat.WILD || card.set in standardSets()

    private var setsOf: List<MetaDeck>? = null
    private var sets: Set<String> = PoolCalculator.STANDARD

    /**
     * Las expansiones de Estándar cambian cada año: valen las que de verdad se ven en sus mazos. Las cartas con versión en el
     * conjunto Esencial no cuentan, porque en los mazos salen a veces con la impresión antigua.
     */
    private fun standardSets(): Set<String> {
        val decks = meta[GameFormat.STANDARD].orEmpty()
        if (setsOf !== decks) {
            val core = db.cards.filter { it.set == "CORE" }.mapTo(HashSet()) { it.name(GameLanguage.EN_US) }
            val seen = decks.flatMapTo(HashSet()) { it.cards.keys }.mapNotNull { db.byDbfId(it) }.filter { it.name(GameLanguage.EN_US) !in core }
                .groupingBy { it.set }.eachCount().filterValues { it >= 5 }.keys
            val real = if (seen.size in 4..11) seen + "CORE" else PoolCalculator.STANDARD
            // Hasta la rotación solo pueden entrar expansiones, no salir
            sets = if (clock() < NEXT_ROTATION) real + PoolCalculator.STANDARD else real
            setsOf = decks
        }
        return sets
    }

    /** Lo que se lee ahora mismo como opciones de Descubrir. */
    val choiceOnScreen: List<List<Int>> get() = vision?.choice.orEmpty()

    val phase: VisionGameTracker.Phase get() = vision?.phase ?: VisionGameTracker.Phase.IDLE
    val inGame: Boolean get() = phase == VisionGameTracker.Phase.MULLIGAN || phase == VisionGameTracker.Phase.PLAYING

    @Synchronized
    fun captureStopped() {
        capture.active = false
        vision = null
        changed()
    }

    private fun likelyCards(): Set<Int> {
        val result = HashSet<Int>()
        tracker.state?.deckCards?.keys?.let { result.addAll(it) }
        // Las fichas que pueden estar ya en el mazo
        tracker.state?.let { state ->
            state.added.forEach { entry -> entry.dbfId?.let(result::add) }
            (state.deckCards.keys + state.opponentCards).forEach { result.addAll(db.shuffledBy(it)) }
        }
        decks.forEach { result.addAll(it.cards.keys) }
        metaDecks().forEach { result.addAll(it.cards.keys) }
        return result
    }

    /**
     * Cartas cuyo dibujo hay que tener preparado: las del mazo con el que se juega (y lo que se le haya añadido), o las de todos los
     * guardados de esa clase mientras no se sepa cuál es.
     */
    @Synchronized
    fun picturesWanted(): List<Card> {
        val state = tracker.state?.takeIf { inGame }
        val ids = LinkedHashSet<Int>()
        if (state != null && state.deckCards.isNotEmpty()) {
            ids += state.deckCards.keys
            state.added.forEach { entry -> entry.dbfId?.let(ids::add) }
            // Las creadas durante la partida también están en la mano
            ids += state.extraDraws.takeLast(12).mapNotNull { it.toIntOrNull() }
        } else {
            val chosen = if (inGame) null else deck(settings.activeDeckId) ?: menu.pickedName?.let { byName(it, null) }
            val cls = state?.playerClass?.takeIf { it.isPlayable }
            val candidates = if (chosen != null) listOf(chosen) else if (!inGame) emptyList() else decks.filter { !it.partial && (cls == null || it.heroClass == cls) }.sortedByDescending { it.updatedAt }
            for (d in candidates) if (ids.size + d.cards.size <= MAX_PICTURES) ids += d.cards.keys
        }
        return ids.mapNotNull { db.byDbfId(it) }
    }

    val expectedInHand: Int get() = vision?.expectedInHand ?: 0

    /** Lo que dicen los dibujos, varias veces por segundo. */
    @Synchronized
    fun onArt(look: ArtLook, notes: MutableList<String>? = null): List<GameEvent> {
        val reader = vision ?: return emptyList()
        reader.decisionLog = notes?.let { list -> { note: String -> list.add(note); Unit } }
        val events = reader.onArt(look)
        for (event in events) if (event !is GameEvent.GameEnded) tracker.onGameEvent(event, db)
        if (events.any { it is GameEvent.FriendlyCardSeen }) askForGame()
        if (events.isNotEmpty()) changed()
        return events
    }

    /** Lectura rápida del centro de la pantalla cuando la partida puede estar acabando. Devuelve si ha acabado. */
    @Synchronized
    fun onCenter(frame: OcrFrame): Boolean {
        val events = vision?.onCenter(frame).orEmpty()
        for (event in events) if (event is GameEvent.GameEnded) finish(event.result, event.sure)
        return events.isNotEmpty()
    }

    val watchingEnd: Boolean get() = vision?.watchingEnd == true

    /** En los menús hay que ir ligero solo mientras se lee un mazo. */
    val readingDeck: Boolean get() = menu.reading?.let { !it.complete } == true

    @Synchronized
    fun finish(result: MatchResult, sure: Boolean = true) {
        val state = tracker.state ?: return
        val archetype = predict(state).firstOrNull()?.takeIf { it.matched >= 2 }?.deck?.archetype
        val deck = if (settings.autoDecks) settleDeck(state) else null
        val played = tracker.finishGame(result, archetype) ?: return
        val record = played.copy(id = LOCAL + played.id, guessed = !sure && result != MatchResult.UNKNOWN, deckId = deck?.id ?: played.deckId, deckName = deck?.name ?: played.deckName.ifEmpty { playedName.orEmpty() })
        seen = seen + record
        saveMatches()
        merge()
        playedName = null
        focusId = null
        if (settings.activeDeckId == null) tracker.preselect(null)
        val today = today()
        say(if (result == MatchResult.UNKNOWN) "Partida guardada sin resultado" else "${result.spanishName} guardada · hoy ${today.wins}–${today.losses}")
        changed()
    }

    @Synchronized
    fun manualFinish(result: MatchResult) {
        finish(result)
        vision = null
    }

    /** Le da la vuelta al resultado de la última partida. */
    @Synchronized
    fun fixLast() {
        val last = matches.maxByOrNull { it.timestamp } ?: return
        setMatchResult(last.id, if (last.result == MatchResult.WIN) MatchResult.LOSS else MatchResult.WIN)
        say("Corregida: fue ${if (last.result == MatchResult.WIN) "derrota" else "victoria"}")
    }

    fun today(): WinRate {
        val from = startOfDay(clock())
        return StatsCalculator.overall(matches.filter { it.timestamp >= from })
    }

    // ---------- Mazos que se guardan solos ----------

    private fun readMenu(frame: OcrFrame): Boolean {
        val changed = menu.onFrame(frame, index!!, likelyCards())
        val read = menu.reading
        if (settings.autoDecks && read != null && read.complete && read !== savedRead) {
            savedRead = read
            saveRead(read)
        }
        return changed
    }

    private var savedRead: DeckRead? = null

    private fun byName(name: String, cls: HsClass?): Deck? {
        val wanted = normalizeForSearch(name).replace(" ", "")
        return decks.filter { cls == null || !cls.isPlayable || it.heroClass == cls }.map { it to CardNameIndex.similarity(normalizeForSearch(it.name).replace(" ", ""), wanted) }
            .filter { it.second >= 0.85 }.maxByOrNull { it.second }?.first
    }

    private fun autoName(deck: Deck) = deck.name == "Mazo de ${deck.heroClass.spanishName}"

    private fun replace(deck: Deck): Deck {
        decks = decks.map { if (it.id == deck.id) deck else it }
        saveDecks()
        return deck
    }

    private fun add(deck: Deck): Deck {
        decks = decks + deck
        saveDecks()
        return deck
    }

    /** Una lista leída entera en la colección del juego. */
    private fun saveRead(read: DeckRead) {
        val known = read.cards.entries.map { (ids, count) -> ids.mapNotNull { db.byDbfId(it) } to count }.filter { it.first.isNotEmpty() }
        val votes = HashMap<HsClass, Int>()
        for ((options, count) in known) if (options.none { it.isNeutral }) for (cls in options.first().classes) votes[cls] = (votes[cls] ?: 0) + count
        val cls = votes.maxByOrNull { it.value }?.key ?: return
        val cards = known.associate { (options, count) -> (options.firstOrNull { it.isAllowedIn(cls) } ?: options.first()).dbfId to count }
        if (cards.values.sum() != read.size) return
        val fresh = Deck(name = read.name ?: "Mazo de ${cls.spanishName}", heroClass = cls, format = settings.format, cards = cards, updatedAt = clock(), source = "juego")
        val same = decks.firstOrNull { sameNames(it.cards, cards) }
        val mine = same ?: read.name?.let { byName(it, cls) } ?: decks.firstOrNull { it.partial && it.heroClass == cls && covers(cards, it.cards) }
        val saved = when {
            mine == null -> add(fresh)
            same != null && !mine.partial && !(autoName(mine) && read.name != null) -> return
            else -> replace(mine.copy(name = if (autoName(mine) && read.name != null) read.name else mine.name, cards = if (same != null) mine.cards else cards, sideboards = if (same != null) mine.sideboards else emptyList(), partial = false, source = "juego", added = emptySet(), updatedAt = clock()))
        }
        say("Mazo guardado: ${saved.name}")
    }

    /** Las mismas cartas, aunque sean de otra impresión. */
    private fun sameNames(a: Map<Int, Int>, b: Map<Int, Int>): Boolean = byCardName(a) == byCardName(b)
    private fun byCardName(cards: Map<Int, Int>): Map<String, Int> {
        val result = HashMap<String, Int>()
        for ((id, count) in cards) db.name(id, GameLanguage.EN_US).let { result[it] = (result[it] ?: 0) + count }
        return result
    }

    /** [full] lleva al menos nueve de cada diez cartas de [part]. */
    private fun covers(full: Map<Int, Int>, part: Map<Int, Int>): Boolean {
        val all = byCardName(full)
        val seen = byCardName(part)
        return seen.isNotEmpty() && seen.entries.sumOf { (name, count) -> minOf(count, all[name] ?: 0) } * 10 >= seen.values.sum() * 9
    }

    /**
     * En qué mazo se apunta la partida que acaba. Si no estaba guardado, se guarda: con la lista de HSReplay si se ha
     * reconocido, o con las cartas vistas, que se van completando partida a partida.
     */
    private fun settleDeck(state: TrackerState): Deck? {
        val name = playedName
        deck(state.deckId)?.let { known ->
            return if (name != null && autoName(known) && byName(name, known.heroClass) == null) replace(known.copy(name = name)) else known
        }
        val cls = state.playerClass
        if (!cls.isPlayable) return null
        val mine = name?.let { byName(it, cls) }
        if (mine != null && !mine.partial) return mine
        val list = currentDeck(state)
        if (list != null) {
            // Reconocido por el listado del meta. Sin nombre leído, hace falta haber visto bastantes cartas
            if (name == null && state.drawHistory.size < 6) return null
            decks.firstOrNull { !it.partial && it.sameList(list) }?.let { return it }
            val source = metaDecks(state.format).firstOrNull { "meta-${it.id}" == state.deckId }
            val deck = list.copy(id = mine?.id ?: java.util.UUID.randomUUID().toString(), name = name ?: list.name, sideboards = source?.sideboards.orEmpty(), updatedAt = clock(), source = "hsreplay")
            return if (mine != null) replace(deck) else add(deck)
        }
        if (name == null) return null
        val seen = tracker.ownCards(db)
        if (seen.isEmpty()) return mine
        if (mine == null) {
            if (seen.size < 3) return null
            return add(Deck(name = name, heroClass = cls, format = settings.format, cards = seen, updatedAt = clock(), partial = true, source = "visto"))
        }
        val all = LinkedHashMap(mine.cards)
        for ((id, count) in seen) all[id] = maxOf(all[id] ?: 0, count)
        val total = all.values.sum()
        // Más cartas de las que caben: el mazo ha cambiado y se empieza de nuevo con las de hoy
        return replace(mine.copy(cards = if (total > 30) seen else all, partial = total != 30, updatedAt = clock()))
    }


    /** Siguiente mazo de la misma clase para la partida en curso; no cambia el modo automático. */
    @Synchronized
    fun cycleDeck() {
        val state = tracker.state
        val cls = state?.playerClass?.takeIf { it.isPlayable }
        val options = decks.filter { !it.partial }.sortedByDescending { it.updatedAt }.filter { cls == null || it.heroClass == cls }.ifEmpty { decks }
        if (options.isEmpty()) {
            say("No tienes mazos guardados")
        } else {
            val next = options[(options.indexOfFirst { it.id == state?.deckId } + 1) % options.size]
            tracker.selectDeckForCurrentGame(next, db)
        }
        changed()
    }

    @Synchronized
    fun newGame() {
        if (settings.activeDeckId == null) tracker.preselect(null)
        tracker.newGame()
        vision = null
        changed()
    }

    @Synchronized
    fun markDrawn(dbfId: Int) {
        vision?.markedByHand(dbfId)
        tracker.update { if (it.remainingOf(dbfId) > 0) it.draw(dbfId) else it.takeAdded(dbfId.takeIf { id -> id != 0 }) }
        changed()
    }

    /** Corrige a mano cuántas cartas hay en el mazo: entran o salen de las que no se sabe cuáles son. */
    @Synchronized
    fun adjustDeck(by: Int) {
        tracker.update { state ->
            when {
                by > 0 && state.lost > 0 -> state.copy(lost = state.lost - 1)
                by > 0 -> state.addToDeck(AddedCards(null, by))
                state.addedOf(null) > 0 -> state.takeAdded(null)
                else -> state.loseFromDeck(-by)
            }
        }
        changed()
    }

    @Synchronized
    fun markReturned(dbfId: Int) {
        tracker.update { it.returnToDeck(dbfId) }
        changed()
    }

    @Synchronized
    fun removeOpponentCard(position: Int) {
        tracker.update { it.removeOpponentCardAt(position) }
        changed()
    }

    private fun say(text: String) {
        notice = text
        noticeUntil = clock() + 6_000
    }

    private fun changed() = onChange()

    // ---------- Lo que se ve encima del juego ----------

    /** El formato de la partida en curso es el del mazo con el que se juega; si no se sabe, el de Ajustes. */
    private fun gameFormat(): GameFormat =
        tracker.state?.takeIf { it.deckCards.isNotEmpty() }?.format?.takeIf { it == GameFormat.WILD || it == GameFormat.STANDARD } ?: settings.format

    /** El listado del formato elegido en Ajustes: el que se ve en la app. */
    fun metaDecks(format: GameFormat = settings.format): List<MetaDeck> = meta[format].orEmpty()

    private class Prediction(val cards: List<Int>, val cls: HsClass, val decks: List<MetaDeck>, val result: List<DeckPrediction>)
    private var lastPrediction: Prediction? = null

    private fun predict(state: TrackerState): List<DeckPrediction> {
        if (!state.opponentClass.isPlayable) return emptyList()
        val decks = metaDecks(gameFormat())
        // La ventana se repinta cada segundo: solo se recalcula si algo ha cambiado
        lastPrediction?.let { if (it.cards == state.opponentCards && it.cls == state.opponentClass && it.decks === decks) return it.result }
        val result = OpponentPredictor.predict(state.opponentClass, state.opponentCards, decks)
        lastPrediction = Prediction(state.opponentCards, state.opponentClass, decks, result)
        return result
    }

    // ---------- Un mazo frente al meta ----------

    /** El mazo del listado con las mismas cartas o, si no hay, el que más se parece (dos tercios o más). */
    fun metaTwin(deck: Deck): MetaDeck? {
        val decks = meta[deck.format].orEmpty().filter { it.heroClass == deck.heroClass }
        decks.firstOrNull { it.cards == deck.cards }?.let { return it }
        return decks.map { it to common(it.cards, deck.cards) }.filter { it.second * 3 >= deck.cardCount * 2 }
            .sortedWith(compareByDescending<Pair<MetaDeck, Int>> { it.second }.thenByDescending { it.first.games }).firstOrNull()?.first
    }

    private fun common(a: Map<Int, Int>, b: Map<Int, Int>): Int = a.entries.sumOf { (id, count) -> minOf(count, b[id] ?: 0) }

    /** La lista de su arquetipo que más se juega ahora, si no es la guardada. */
    @Synchronized
    fun newerVersion(deck: Deck): NewerDeck? {
        if (deck.partial) {
            // La lista más jugada que lleva casi todo lo visto
            if (deck.cardCount < 6) return null
            val full = meta[deck.format].orEmpty().filter { it.heroClass == deck.heroClass && covers(it.cards, deck.cards) }
                .sortedWith(compareByDescending<MetaDeck> { common(it.cards, deck.cards) }.thenByDescending { it.games }).firstOrNull() ?: return null
            return NewerDeck(full, full.cards.mapValues { (id, count) -> count - (deck.cards[id] ?: 0) }.filterValues { it > 0 }, deck.cards.filterKeys { it !in full.cards })
        }
        val twin = metaTwin(deck) ?: return null
        val archetype = twin.archetypeId?.takeIf { it > 0 } ?: return null
        val best = meta[deck.format].orEmpty().filter { it.archetypeId == archetype && it.heroClass == deck.heroClass }.maxByOrNull { it.games } ?: return null
        if (best.cards == deck.cards) return null
        val adds = best.cards.mapValues { (id, count) -> count - (deck.cards[id] ?: 0) }.filterValues { it > 0 }
        val cuts = deck.cards.mapValues { (id, count) -> count - (best.cards[id] ?: 0) }.filterValues { it > 0 }
        return if (adds.isEmpty() && cuts.isEmpty()) null else NewerDeck(best, adds, cuts)
    }

    /** Cambia las cartas por las de [newerVersion]; el nombre, el historial y los datos del mazo se conservan. */
    @Synchronized
    fun updateDeck(id: String): Boolean {
        val deck = deck(id) ?: return false
        val next = newerVersion(deck) ?: return false
        decks = decks.map { if (it.id == id) it.copy(cards = next.deck.cards, sideboards = next.deck.sideboards, added = emptySet(), partial = false, source = "hsreplay", updatedAt = clock()) else it }
        saveDecks()
        if (settings.activeDeckId == id && !inGame) tracker.preselect(deck(id))
        changed()
        return true
    }

    private fun currentDeck(state: TrackerState): Deck? =
        state.deckCards.takeIf { it.isNotEmpty() }?.let { Deck(id = state.deckId.orEmpty(), name = state.deckName, heroClass = state.playerClass, format = state.format, cards = it) }

    private var twinOf: Map<Int, Int>? = null
    private var twinIn: List<MetaDeck>? = null
    private var twin: MetaDeck? = null

    /** [metaTwin] del mazo de la partida, sin repetir la búsqueda cada vez que se repinta la ventana. */
    private fun currentTwin(state: TrackerState): MetaDeck? {
        val decks = meta[state.format]
        if (twinOf !== state.deckCards || twinIn !== decks) {
            twin = currentDeck(state)?.let(::metaTwin)
            twinOf = state.deckCards
            twinIn = decks
        }
        return twin
    }

    private fun crowdMatchups(state: TrackerState, rival: MetaDeck?): List<String> {
        val twin = currentTwin(state) ?: return emptyList()
        val lines = ArrayList<String>()
        if (state.opponentClass.isPlayable) {
            community.byClass(twin.id, state.format)[state.opponentClass]?.let { lines += "${percent(it)} contra ${state.opponentClass.spanishName}" }
        }
        val versus = community.report?.versus?.get(twin.archetypeId ?: 0)?.get(rival?.archetypeId ?: 0)
        if (state.format == GameFormat.STANDARD && versus != null && rival != null) lines += "${percent(versus.rate)} contra ${rival.displayName}"
        return lines
    }

    /** Secretos que puede llevar la clase del rival en este formato, los más vistos en los mazos del meta primero. */
    private fun secrets(state: TrackerState): List<SecretRow> {
        val cls = state.opponentClass
        if (!cls.isPlayable) return emptyList()
        val format = gameFormat()
        val decks = metaDecks(format)
        if (decks.isEmpty()) return emptyList()
        lastSecrets?.let { if (it.cls == cls && it.decks === decks) return it.rows }
        val ofClass = decks.filter { it.heroClass == cls }
        val games = ofClass.sumOf { it.games.toLong() }
        val legal = if (format == GameFormat.WILD) null else standardSets()
        val rows = db.cards.filter { it.secret && cls in it.classes && (legal == null || it.set in legal) }.groupBy { it.name(GameLanguage.EN_US) }.values.map { same ->
            val ids = same.mapTo(HashSet()) { it.dbfId }
            val with = ofClass.filter { d -> d.cards.keys.any { it in ids } }.sumOf { it.games.toLong() }
            SecretRow(same.last().name(settings.language), same.last().cost, if (games == 0L) null else with.toDouble() / games)
        }.filter { format == GameFormat.STANDARD || (it.share ?: 0.0) >= 0.01 }.sortedByDescending { it.share ?: 0.0 }.take(8)
        lastSecrets = Secrets(cls, decks, rows)
        return rows
    }

    private class Secrets(val cls: HsClass, val decks: List<MetaDeck>, val rows: List<SecretRow>)
    private var lastSecrets: Secrets? = null

    /** Cartas propias que hacen elegir, de la última que llegó a la primera. */
    private fun discoverSources(state: TrackerState): List<Int> {
        val seen = (state.extraDraws.mapNotNull { it.toIntOrNull() }.reversed() + state.drawHistory.reversed() + state.deckCards.keys).distinct()
        return seen.filter { db.byDbfId(it)?.discovers == true }
    }

    private class Picks(val title: String, val note: String, val rows: List<PickRow>)

    /** Opciones de Descubrir en pantalla, con los datos de la carta que más encaja con ellas. */
    private fun discoverPicks(state: TrackerState): Picks? {
        val options = vision?.choice.orEmpty()
        if (options.size < 2) return null
        val format = gameFormat()
        var source = 0
        var found: List<ChoiceStat?> = emptyList()
        for (id in discoverSources(state)) {
            val table = community.choices(id, format) ?: continue
            val stats = options.map { ids -> ids.firstNotNullOfOrNull { table[it] } }
            if (stats.count { it != null } > found.count { it != null }) {
                source = id
                found = stats
            }
        }
        if (found.all { it == null }) return null
        return Picks("Qué elegir", "HSReplay, al jugar ${db.name(source, settings.language)}", pickRows(options, found.map { it?.rate }) { i -> found[i]?.let { "la eligen el ${percent(it.picked)}" } ?: "sin datos" })
    }

    private fun arenaPicks(): Picks? {
        val pick = arenaWatcher.pick ?: return null
        val data = community.arena ?: return Picks("Arena", "Pidiendo los datos a HSReplay…", pickRows(pick.cards, pick.cards.map { null }) { "" })
        if (pick.group) {
            val groups = pick.cards.map { ids -> data.groups.firstOrNull { it.key in ids } }
            if (groups.any { it != null }) return Picks("Qué grupo elegir", "HSReplay, Arena", pickRows(pick.cards, groups.map { it?.rate }) { i -> if (groups[i] == null) "sin datos" else "victorias con el grupo" })
        }
        val cards = pick.cards.map { ids -> ids.mapNotNull { data.cards[it] }.maxByOrNull { it.games } }
        return Picks("Qué elegir en la Arena", "HSReplay, victorias de los mazos que la llevan", pickRows(pick.cards, cards.map { it?.rate }) { i ->
            cards[i]?.let { c -> c.played?.let { "al jugarla ${percent(it)}" }.orEmpty() } ?: "sin datos"
        })
    }

    private fun pickRows(options: List<List<Int>>, rates: List<Double?>, detail: (Int) -> String): List<PickRow> {
        val top = rates.filterNotNull().maxOrNull()
        return options.mapIndexed { i, ids ->
            val id = ids.first()
            PickRow(id, db.name(id, settings.language), db.byDbfId(id)?.cost ?: 0, rates[i], detail(i), rates[i] != null && rates[i] == top)
        }
    }

    private fun row(dbfId: Int, count: Int, chance: Double? = null, position: Int = -1): CardRow {
        val card = db.byDbfId(dbfId)
        return CardRow(dbfId, db.name(dbfId, settings.language), card?.cost ?: 0, (card?.rarity ?: Rarity.FREE).color, count, chance, position)
    }

    private fun addedRow(id: Int?, list: List<AddedCards>, state: TrackerState): CardRow {
        val count = list.sumOf { it.count }
        val chance = state.drawChance(id, settings.oddsDraws)
        if (id != null) return row(id, count, chance)
        val source = list.mapNotNull { it.source }.distinct().singleOrNull()
        return CardRow(0, source?.let { "De ${db.name(it, settings.language)}" } ?: "Añadidas", 0, 0xFF9AA4B2, count, chance)
    }

    private fun rows(cards: Map<Int, Int>): List<CardRow> =
        cards.map { (id, count) -> row(id, count) }.sortedWith(byKeys({ it.cost }, { it.name }))

    fun deckMatches(deckId: String?): List<MatchRecord> = if (deckId == null) emptyList() else matches.filter { it.deckId == deckId }

    @Synchronized
    fun overlay(): OverlayModel {
        val state = tracker.state
        val now = clock()
        val mine = deckMatches(state?.deckId)
        val session = today()
        val prediction = state?.let(::predict)?.firstOrNull()
        val guess = mulliganDeck(state)
        val known = state != null && state.deckCards.isNotEmpty()
        val deckRows = if (state == null) emptyList() else state.deckCards.keys
            .map { id -> row(id, state.remainingOf(id) + state.addedOf(id), state.drawChance(id, settings.oddsDraws)) }
            .filter { it.count > 0 || !settings.hideDrawn }
            .sortedWith(byKeys({ it.cost }, { it.name }))
        val addedRows = state?.added.orEmpty().filter { it.dbfId == null || it.dbfId !in state!!.deckCards }.groupBy { it.dbfId }
            .map { (id, list) -> addedRow(id, list, state!!) }.sortedWith(byKeys({ if (it.dbfId == 0) 99 else it.cost }, { it.name }))
        val extra = state?.extraDraws.orEmpty().mapNotNull { id -> id.toIntOrNull() }.groupingBy { it }.eachCount()
        val opponent = state?.opponentCards.orEmpty()
        val opponentRows = opponent.distinct()
            .map { id -> row(id, opponent.count { it == id }, position = opponent.lastIndexOf(id)) }
            .sortedWith(byKeys({ it.cost }, { it.name }))
        val picks = if (inGame) state?.let { s -> suspectPicks(s) ?: discoverPicks(s) } else arenaPicks()
        val versus = state?.opponentClass?.takeIf { it.isPlayable }?.let { cls -> StatsCalculator.overall(mine.filter { it.opponentClass == cls }) }
        return OverlayModel(
            inGame = inGame,
            status = notice?.takeIf { now < noticeUntil } ?: statusText(),
            deckName = if (inGame) state?.deckName?.ifEmpty { null } ?: guess?.name ?: playedName ?: "Reconociendo mazo…"
            else menu.reading?.let { it.name ?: "Leyendo mazo" } ?: menu.pickedName ?: deck(settings.activeDeckId)?.name ?: "Taberna Tracker",
            deckKnown = known,
            turn = state?.turn ?: 0,
            left = state?.remainingCount ?: 0,
            total = state?.initialCount ?: 0,
            wentFirst = state?.wentFirst,
            opponentClass = state?.opponentClass ?: HsClass.UNKNOWN,
            deck = deckRows,
            added = addedRows,
            lost = state?.lost ?: 0,
            extra = rows(extra),
            opponent = opponentRows,
            predictionName = prediction?.takeIf { it.matched >= 2 }?.deck?.displayName,
            predictionDetail = prediction?.let { "${it.matched} de ${it.seen} cartas coinciden" }.orEmpty(),
            predicted = prediction?.takeIf { it.matched >= 2 }?.let { rows(it.remaining) }.orEmpty(),
            matchup = versus?.rate?.let { "${percent(it)} vs ${state.opponentClass.spanishName} (${versus.games})" },
            mulligan = mulliganRows(guess),
            mulliganSource = guess?.let(::guideFor)?.let(::describe).orEmpty(),
            session = session,
            last = matches.maxByOrNull { it.timestamp },
            warning = capture.error,
            clock = turnClock(),
            picks = picks?.rows.orEmpty(),
            picksTitle = picks?.title.orEmpty(),
            picksNote = picks?.note.orEmpty(),
            crowdMatchups = state?.let { crowdMatchups(it, prediction?.takeIf { p -> p.matched >= 2 }?.deck) }.orEmpty(),
            secrets = state?.let(::secrets).orEmpty(),
            fatigue = if (!known || !inGame) null else when (state.remainingCount) {
                0 -> "Mazo vacío: cada robo hace más daño"
                in 1..5 -> if (state.remainingCount == 1) "Fatiga tras el próximo robo" else "Fatiga en ${state.remainingCount} robos"
                else -> null
            },
            focus = focusView(),
        )
    }

    /** El mazo se confirma al cerrar el mulligan; mientras tanto vale el que mejor encaje con lo ofrecido. */
    private fun mulliganDeck(state: TrackerState?): Deck? {
        val offer = vision?.mulliganOffer.orEmpty()
        if (offer.isEmpty()) return null
        val cls = state?.playerClass?.takeIf { it.isPlayable }
        deck(state?.deckId)?.let { return it }
        DeckIdentifier.identify(offer, decks.filter { !it.partial }.sortedByDescending { it.updatedAt }.filter { cls == null || it.heroClass == cls })?.let { return it }
        // Sin mazo guardado: el más jugado del meta con todas las cartas ofrecidas
        if (cls == null || offer.size < 3) return null
        return metaDecks().filter { it.heroClass == cls && offer.all { ids -> ids.any { id -> id in it.cards } } }.maxByOrNull { it.games }?.toDeck(settings.format, 0)
    }

    private fun mulliganRows(deck: Deck?): List<MulliganRow> {
        val offer = vision?.mulliganOffer.orEmpty()
        if (offer.isEmpty()) return emptyList()
        val mine = deckMatches(deck?.id)
        val deckIds = deck?.cards?.keys ?: emptySet()
        val ids = offer.mapNotNull { list -> list.firstOrNull { it in deckIds } ?: list.firstOrNull { db.byDbfId(it) != null } }
        val guide = deck?.let(::guideFor)
        // Con cuatro cartas o más sales segundo, con moneda
        return MulliganGuide.hints(ids, mine, db, onTheCoin = ids.size >= 4).map { hint ->
            val card = row(hint.dbfId, 1)
            val own = hint.keptRate?.let { "tú ${percent(it)} (${hint.games})" }
            val crowd = guide?.let { cardGuide(it, hint.dbfId) }
            val keep = crowd?.keep
            if (keep == null) {
                val detail = if (hint.games >= MulliganGuide.MIN_GAMES) "${own} al quedártela" else listOfNotNull("por coste", own).joinToString(" · ")
                MulliganRow(card.dbfId, card.name, card.cost, hint.advice, detail, null)
            } else {
                val detail = listOfNotNull(crowd.inHand?.let { "gana ${percent(it)}" }, own).joinToString(" · ")
                MulliganRow(card.dbfId, card.name, card.cost, MulliganGuide.byCrowd(keep), detail, keep)
            }
        }
    }

    /** Una por carta ofrecida, con su sitio en la pantalla. Sin datos de nadie no sale nada. */
    @Synchronized
    fun mulliganTips(): List<MulliganTip> {
        val reader = vision ?: return emptyList()
        if (!settings.showMulligan || reader.mulliganOffer.isEmpty()) return emptyList()
        val deck = mulliganDeck(tracker.state)
        val deckIds = deck?.cards?.keys ?: emptySet()
        val guide = deck?.let(::guideFor)
        val mine = deckMatches(deck?.id)
        val spots = reader.mulliganSpots
        return spots.mapNotNull { spot ->
            val id = spot.ids.firstOrNull { it in deckIds } ?: spot.ids.firstOrNull { db.byDbfId(it) != null } ?: return@mapNotNull null
            val crowd = guide?.let { cardGuide(it, id) }
            val own = MulliganGuide.hints(listOf(id), mine, db, onTheCoin = spots.size >= 4).firstOrNull()?.takeIf { it.games >= MulliganGuide.MIN_GAMES }
            if (crowd?.keep == null && own?.keptRate == null) return@mapNotNull null
            MulliganTip(id, spot.x, spot.y, crowd?.keep, crowd?.inHand, own?.keptRate?.let { "tú ${percent(it)}" })
        }
    }

    /** De dónde salen los datos del mulligan, o por qué no hay. Vacío si no toca enseñar nada. */
    @Synchronized
    fun mulliganNote(): String {
        val reader = vision ?: return ""
        if (!settings.showMulligan || reader.mulliganOffer.size < 3) return ""
        val deck = mulliganDeck(tracker.state) ?: return "No reconozco el mazo por estas cartas"
        guideFor(deck)?.let { return "${deck.name} · ${describe(it)}" }
        return if ((guideMisses[guideKey(deck)] ?: 0L) > 0L) "HSReplay no tiene datos de ${deck.name}" else "Pidiendo a HSReplay los datos de ${deck.name}…"
    }

    private fun statusText(): String = when (phase) {
        VisionGameTracker.Phase.MULLIGAN -> "Mulligan"
        VisionGameTracker.Phase.PLAYING -> "En partida"
        VisionGameTracker.Phase.ENDED -> idleText()
        VisionGameTracker.Phase.IDLE -> idleText()
    }

    private fun idleText(): String {
        val read = menu.reading
        if (read != null) return if (read.complete) "Mazo guardado" else "${read.count} de ${read.size} leídas: desliza la lista"
        if (!capture.active) return "Sin captura"
        val today = today()
        return if (today.wins + today.losses == 0) "Esperando partida" else "Hoy ${today.wins}–${today.losses}"
    }

    // ---------- Mazos meta (listado público de HSReplay.net) ----------

    /** El de Ajustes y los de los mazos guardados. */
    private fun neededFormats(): List<GameFormat> = synchronized(this) {
        (listOf(settings.format) + decks.map { it.format }).distinct().filter { it == GameFormat.STANDARD || it == GameFormat.WILD }
    }

    /** Bloquea: llamar fuera del hilo principal. Devuelve un mensaje de error o null. */
    fun refreshMeta(force: Boolean): String? {
        val formats = neededFormats().filter { force || clock() - (metaTimes[it] ?: 0L) >= META_MAX_AGE || meta[it].isNullOrEmpty() }
        if (formats.isEmpty()) return null
        return try {
            val names = runCatching { HsReplayParser.archetypes(Http.get("$hsReplay/api/v1/archetypes/").body) }.getOrDefault(emptyMap())
            if (names.isNotEmpty()) archetypeNames = names
            var problem: String? = null
            for (format in formats) {
                val found = fetchDecks(format, archetypeNames)
                if (found.isEmpty()) {
                    if (format == settings.format) problem = "HSReplay no ha devuelto mazos. Prueba más tarde."
                    continue
                }
                synchronized(this) {
                    meta = meta + (format to found)
                    metaTimes = metaTimes + (format to clock())
                    val root = JSONObject()
                    for ((key, list) in meta) root.put("ts_${key.name}", metaTimes[key] ?: 0L).put(key.name, JSONArray().also { a -> list.forEach { a.put(it.toJson()) } })
                    writeFile("meta.json", root.toString())
                }
                changed()
            }
            problem
        } catch (e: Exception) {
            Http.explain(e)
        }
    }

    /** Los del parche actual; si acaba de salir y aún hay pocos, los de los últimos 30 días. */
    private fun fetchDecks(format: GameFormat, names: Map<Int, String>): List<MetaDeck> {
        val type = if (format == GameFormat.WILD) "RANKED_WILD" else "RANKED_STANDARD"
        // Sin «Region»: con él, HSReplay lo trata como consulta de pago y la rechaza
        val url = "$hsReplay/analytics/query/list_decks_by_win_rate_v2/?GameType=$type&LeagueRankRange=BRONZE_THROUGH_GOLD&TimeRange="
        val recent = try {
            Http.getReady(url + "CURRENT_PATCH", retryPause, attempts = 3)?.let { HsReplayParser.decks(it, names) }.orEmpty()
        } catch (e: HttpError) {
            emptyList()
        }
        if (recent.size >= MIN_PATCH_DECKS) return recent
        val month = Http.getReady(url + "LAST_30_DAYS", retryPause)?.let { HsReplayParser.decks(it, names) }.orEmpty()
        return if (month.size > recent.size) month else recent
    }

    /** Cómo le va a un mazo contra cada clase. Bloquea. */
    fun refreshMatchups(deck: Deck) {
        val twin = metaTwin(deck) ?: return
        if (community.refreshByClass(twin.id, deck.format)) changed()
    }

    /** Arquetipos, enfrentamientos y mazos en alza. */
    fun refreshReport(force: Boolean): String? {
        if (archetypeNames.isEmpty()) {
            archetypeNames = runCatching { HsReplayParser.archetypes(Http.get("$hsReplay/api/v1/archetypes/").body) }.getOrDefault(emptyMap())
        }
        return community.refreshReport(archetypeNames, force).also { changed() }
    }

    /**
     * Pone todo al día si ha pasado su tiempo: mazos del meta, arquetipos, guías y cruces de los mazos que se usan y cartas nuevas.
     * Bloquea. [freeNetwork]: con wifi, también baja las cartas nuevas (unos 3 MB).
     */
    fun refreshAll(freeNetwork: Boolean) {
        refreshMeta(force = false)
        refreshReport(force = false)
        refreshGuides()
        for (deck in recentDecks().take(4)) {
            metaTwin(deck)?.let { community.refreshByClass(it.id, deck.format) }
            community.refreshChoices(deck.cards.keys.filter { db.byDbfId(it)?.discovers == true }, deck.format)
        }
        checkCards(freeNetwork)
        changed()
    }

    // ---------- Cartas nuevas ----------

    private fun checkCards(download: Boolean) {
        if (db.isEmpty || clock() - cardsCheckedAt < Community.DAY / 2) return
        try {
            val latest = cardUpdate.latestVersion()
            cardsCheckedAt = clock()
            newerCards = latest?.takeIf { it > (db.version.toIntOrNull() ?: 0) }
            if (newerCards != null && download) updateCards()
        } catch (e: IOException) {
            // Sin conexión: se vuelve a mirar en la próxima puesta al día
        }
    }

    /** Bloquea. Devuelve un mensaje de error o null. */
    fun updateCards(): String? = try {
        val next = cardUpdate.download(db)
        newerCards = null
        if (next != null) loadCards(next)
        null
    } catch (e: IOException) {
        "No se han podido bajar las cartas nuevas."
    } catch (e: Exception) {
        "No se han entendido las cartas nuevas."
    }

    // ---------- Guía de mulligan (la parte pública de HSReplay.net) ----------

    private fun readGuides(text: String) {
        val root = JSONObject(text)
        val result = HashMap<String, MulliganData>()
        for (key in root.keys()) root.optJSONObject(key)?.let(MulliganData::fromJson)?.let { result[key] = it }
        guides = result
    }

    /** Depende solo de la lista: cambiar el nombre no pierde los datos y cambiar una carta los renueva. */
    private fun guideKey(deck: Deck): String =
        HsReplayDeckId.of(deck.cards, deck.sideboards, db) ?: "local-${deck.cards.toSortedMap().hashCode()}"

    @Synchronized
    fun guideFor(deck: Deck): MulliganData? = if (db.isEmpty) null else guides[guideKey(deck)]

    /** Del listado del meta o de los que están en alza. */
    fun anyMetaDeck(id: String): MetaDeck? = metaDecks().firstOrNull { it.id == id } ?: community.rising.firstOrNull { it.id == id }

    fun metaDeck(id: String): Deck? = anyMetaDeck(id)?.toDeck(formatOf(id), 0)

    /** Los mazos en alza solo son de Estándar. */
    private fun formatOf(id: String): GameFormat = if (metaDecks().any { it.id == id }) settings.format else GameFormat.STANDARD

    /** La carta puede venir con otra impresión (Esencial o Legado). */
    fun cardGuide(guide: MulliganData, dbfId: Int): CardMulligan? = guide.cards[dbfId] ?: db.byDbfId(dbfId)?.let { card ->
        val name = card.name(GameLanguage.EN_US)
        guide.cards.values.firstOrNull { db.byDbfId(it.dbfId)?.name(GameLanguage.EN_US) == name }
    }

    fun describe(guide: MulliganData): String {
        val source = when {
            guide.scope == GuideScope.ARCHETYPE -> "arquetipo"
            guide.scope == GuideScope.CLASS -> "toda la clase"
            guide.sharedCards != null -> "mazo parecido (${guide.sharedCards} iguales)"
            else -> "este mazo exacto"
        }
        return "HSReplay, $source, ${"%,d".format(java.util.Locale.GERMANY, guide.games)} partidas"
    }

    /** Mazos del listado que se parecen a este, del más parecido al que menos. */
    private fun similarDecks(deck: Deck): List<Pair<MetaDeck, Int>> {
        val needed = deck.cardCount * 8 / 10
        return meta[deck.format].orEmpty().filter { it.heroClass == deck.heroClass }
            .map { other -> other to other.cards.entries.sumOf { (id, count) -> minOf(count, deck.cards[id] ?: 0) } }
            .filter { it.second in needed until deck.cardCount }
            .sortedWith(compareByDescending<Pair<MetaDeck, Int>> { it.second }.thenByDescending { it.first.games })
    }

    /**
     * Pide la guía de un mazo. Bloquea: llamar fuera del hilo principal. Devuelve un mensaje de error o null.
     * Primero la lista exacta; si HSReplay no la conoce o responde con números de otro ámbito, la más parecida.
     */
    fun refreshGuide(deck: Deck, force: Boolean): String? {
        val now = clock()
        if (deck.partial) return "Faltan cartas para saber qué mazo es."
        val key = synchronized(this) {
            if (db.isEmpty) return "Las cartas aún se están cargando."
            val key = guideKey(deck)
            val known = guides[key]
            if (!force && known != null && now - known.fetchedAt < GUIDE_MAX_AGE) return null
            if (!force && now - (guideMisses[key] ?: 0L) < GUIDE_RETRY) return known?.let { null } ?: NO_GUIDE
            key
        }
        if (deck.format != GameFormat.STANDARD && deck.format != GameFormat.WILD) return "HSReplay solo tiene Estándar y Salvaje."
        return try {
            var best = if (key.startsWith("local-")) null else fetchGuide(key, deck.format, null)
            if (best == null || best.scope != GuideScope.DECK) {
                if (meta[deck.format].isNullOrEmpty()) refreshMeta(force = false)
                for ((other, shared) in similarDecks(deck).take(2)) {
                    val near = fetchGuide(other.id, deck.format, shared) ?: continue
                    if (near.scope == GuideScope.DECK || best == null) best = near
                    if (near.scope == GuideScope.DECK) break
                }
            }
            synchronized(this) {
                if (best == null) {
                    guideMisses[key] = now
                } else {
                    // Se guardan las 60 últimas: de sobra para los mazos de cualquiera
                    guides = (guides + (key to best)).entries.sortedByDescending { it.value.fetchedAt }.take(60).associate { it.key to it.value }
                    guideMisses.remove(key)
                    writeFile("mulligan.json", JSONObject().also { o -> guides.forEach { (k, v) -> o.put(k, v.toJson()) } }.toString())
                }
            }
            changed()
            if (best == null) NO_GUIDE else null
        } catch (e: Exception) {
            Http.explain(e)
        }
    }

    private fun fetchGuide(deckId: String, format: GameFormat, shared: Int?): MulliganData? {
        val type = if (format == GameFormat.WILD) "RANKED_WILD" else "RANKED_STANDARD"
        val url = "$hsReplay/api/v1/mulligan/?shortid=$deckId&game_type_filter=$type" +
            "&league_rank_range=BRONZE_THROUGH_GOLD&player_initiative=ALL&time_range=LAST_30_DAYS"
        for (attempt in 1..4) {
            val reply = try {
                Http.get(url)
            } catch (e: HttpError) {
                // Mazo que nadie ha jugado con el tracker de HSReplay
                if (e.code == 404 || e.code == 400) return null else throw e
            }
            if (reply.code == 200 && reply.body.isNotBlank()) return MulliganData.parse(reply.body, clock(), shared)
            if (reply.code != 202) return null
            Thread.sleep(retryPause * attempt)
        }
        return null
    }

    private fun recentDecks(): List<Deck> = synchronized(this) {
        decks.filter { !it.partial }.sortedByDescending { d -> maxOf(d.updatedAt, deckMatches(d.id).maxOfOrNull { it.timestamp } ?: 0L) }
            .sortedByDescending { it.id == settings.activeDeckId }.take(10)
    }

    /** Pone al día las guías de los mazos que más se usan. Bloquea. */
    fun refreshGuides() {
        for (deck in recentDecks()) {
            val error = refreshGuide(deck, force = false)
            if (error != null && error != NO_GUIDE) return
        }
    }

    companion object {
        const val LOCAL = "tt-"

        /** La original y este lector ven el final con unos segundos de diferencia. */
        const val SAME_GAME = 4 * 60_000L

        /** La base más nueva de las dos: la que trae la app o la que se descargó. */
        fun newestCards(bundled: () -> BufferedReader, dir: File): CardDatabase {
            val file = File(dir, CARDS_FILE)
            fun version(reader: BufferedReader) = reader.use { it.readLine() }.orEmpty().trim().toIntOrNull() ?: 0
            if (file.exists() && version(file.bufferedReader()) > version(bundled())) {
                val own = runCatching { file.bufferedReader().use { CardDatabase.read(it) } }.getOrNull()
                // Las que bajó una versión anterior no llevan los textos (1.3) o qué baraja cada una (1.6), que hacen falta
                if (own != null && own.cards.size > 5_000 && own.cards.any { it.textEn.isNotEmpty() } && own.knowsShuffles) return own
            }
            return bundled().use { CardDatabase.read(it) }
        }

        /** HSReplay renueva el listado cada día. */
        private const val META_MAX_AGE = 12L * 60 * 60 * 1000
        private const val MIN_PATCH_DECKS = 150
        /** 1 de marzo de 2027: la rotación de Estándar es cada primavera. */
        private const val NEXT_ROTATION = 1_803_859_200_000L
        private const val WATFIN = SuspectFinder.WATFIN
        private const val FOCUS_MILLIS = 7_000L
        private const val PICKED_MAX_AGE = 15L * 60 * 1000

        fun startOfDay(time: Long): Long = java.util.Calendar.getInstance().apply {
            timeInMillis = time
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        const val CARDS_FILE = "cards.tsv"
        private const val MAX_PICTURES = 70
        private const val GUIDE_MAX_AGE = 3L * 24 * 60 * 60 * 1000
        private const val GUIDE_RETRY = 6L * 60 * 60 * 1000
        const val NO_GUIDE = "HSReplay no tiene partidas suficientes de este mazo."

        fun percent(value: Double): String = "${Math.round(value * 100)} %"
    }
}
