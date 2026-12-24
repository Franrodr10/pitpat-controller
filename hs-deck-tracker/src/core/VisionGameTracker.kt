// Derivado de "HS Deck Tracker for Android" (© stroexd y colaboradores, GPL-3.0). Modificado en diciembre de 2026.
package com.tabernatracker.app.core


import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Normalized landscape coordinates measured on a 20:9 phone. x is first converted to that aspect
 * ratio ([boardX]): Hearthstone keeps the board height fixed and centers it horizontally.
 */
object ScreenRegions {
    const val REFERENCE_ASPECT = 2.22f

    fun boardX(x: Float, aspect: Float): Float = if (aspect <= 0f) x else 0.5f + (x - 0.5f) * aspect / REFERENCE_ASPECT

    fun fromBoardX(x: Float, aspect: Float): Float = if (aspect <= 0f) x else 0.5f + (x - 0.5f) * REFERENCE_ASPECT / aspect

    fun toBoard(line: OcrLine, aspect: Float): OcrLine =
        if (aspect <= 0f) line else line.copy(left = boardX(line.left, aspect), right = boardX(line.right, aspect))

    fun isHand(l: OcrLine): Boolean = l.centerY >= 0.84f

    /** The enlarged hand row shown while the player touches the hand. */
    fun isHandZoomRow(l: OcrLine): Boolean = l.centerY in 0.84f..0.95f && l.centerX in 0.15f..0.85f

    fun isDrawPopup(l: OcrLine): Boolean = l.centerX >= 0.62f && l.centerY in 0.55f..0.75f

    fun isOpponentPopup(l: OcrLine): Boolean = l.centerX in 0.1f..0.48f && l.centerY in 0.15f..0.82f

    fun isMulliganCard(l: OcrLine): Boolean = l.centerX in 0.1f..0.97f && l.centerY in 0.25f..0.84f

    /** The three enlarged cards of an Arena or Duels draft. Starting values pending a real capture. */
    fun isDraftCard(l: OcrLine): Boolean = l.centerX in 0.12f..0.88f && l.centerY in 0.2f..0.85f

    fun isTurnButton(l: OcrLine): Boolean = l.centerX in 0.72f..0.9f && l.centerY in 0.42f..0.58f && l.height <= 0.05f

    fun isBanner(l: OcrLine): Boolean = l.centerX in 0.35f..0.65f && l.centerY in 0.38f..0.62f

    fun isPlayerLabel(l: OcrLine): Boolean = l.centerY >= 0.6f

    fun isHeader(l: OcrLine): Boolean = l.centerY < 0.25f && l.centerX in 0.3f..0.7f

    /** An opponent's card flies in from the center before it settles on the left. */
    fun isOpponentCardEntering(l: OcrLine): Boolean = l.centerX >= 0.33f

    fun isTopBar(l: OcrLine): Boolean = l.centerY < 0.08f

    fun isResult(l: OcrLine): Boolean = l.centerX in 0.25f..0.75f && l.centerY in 0.2f..0.92f && l.height >= 0.028f
}

/** Una carta reconocida por su dibujo. Sin [sure], se parece pero no lo bastante: sirve para no darla por ida. */
class ArtSeen(val dbfId: Int, val sure: Boolean)

/**
 * Lo que se ve sin leer texto: qué cartas del mazo asoman en la mano, están en la mesa propia o se enseñan ampliadas al robarlas.
 * Solo dice algo de las cartas [searched]; las demás, aunque estén, no salen.
 */
class ArtLook(
    val timestamp: Long,
    val searched: Set<Int>,
    val hand: List<ArtSeen>,
    val board: List<Int> = emptyList(),
    val popup: List<Int> = emptyList(),
    /** La mano está desplegada y tapa parte de la mesa. */
    val open: Boolean = false,
    /** Los de la mesa más los que se parecen sin llegar: medio tapados por una animación, no muertos. */
    val boardMaybe: List<Int> = board,
)

/**
 * Turns OCR frames of the Hearthstone screen into [GameEvent]s: game start (versus screen or
 * mulligan), classes (name plates, left = opponent), starting hand, drawn cards (enlarged on the
 * right or visible in the hand row), opponent plays (enlarged on the left during their turn),
 * turns (turn button) and the result.
 *
 * Only whole lines that stand alone count as card names, so names inside card texts
 * ("Herald Sinestra") or speech bubbles are ignored.
 */
class VisionGameTracker(
    private val index: CardNameIndex,
    private val contextProvider: () -> Set<Int> = { emptySet() },
    private val opponentRepeatMillis: Long = 2_500,
    private val popupGapMillis: Long = 1_600,
    private val idleTimeoutMillis: Long = 4 * 60_000,
    private val minGameMillis: Long = 90_000,
    /** Cartas que se lanzan o invocan solas al robarlas: se enseñan, pero nunca llegan a la mano. */
    private val fleeting: Set<Int> = emptySet(),
    /** Cuántas cartas de la mano devuelve al mazo esta al jugarla (0, todas), o nulo si ninguna. */
    private val returnsHand: (Int) -> Int? = { null },
) {
    enum class Phase { IDLE, MULLIGAN, PLAYING, ENDED }

    var phase: Phase = Phase.IDLE
        private set

    var lastRecognized: List<String> = emptyList()
        private set

    /** Cartas entre las que elige el jugador ahora mismo (Descubrir), de izquierda a derecha. */
    var choice: List<List<Int>> = emptyList()
        private set
    private var choiceSeenAt = 0L

    /** Dónde están sus nombres en la última captura, si se han leído todos. */
    var choiceSpots: List<CardSpot> = emptyList()
        private set
    private var aspect = 0f

    /** Carta que el jugador tiene ampliada ahora mismo porque la mantiene pulsada. */
    var inspected: List<Int> = emptyList()
        private set
    private var inspectKey: String? = null
    private var inspectFrames = 0

    /** Cartas que debería haber en la mano según lo contado. */
    val expectedInHand: Int get() = if (phase == Phase.PLAYING) game.drawn.keys.sumOf { inHand(it).coerceAtLeast(0) } else 0

    /** De quién es el turno; nulo si aún no se ha leído. */
    val ownTurn: Boolean? get() = game.turnState

    var decisionLog: ((String) -> Unit)? = null

    private fun log(message: () -> String) {
        decisionLog?.invoke(message())
    }

    private fun describe(card: CardLine): String =
        "${card.name} \"${card.line.text}\" @%.2f/%.2f".format(java.util.Locale.ROOT, card.line.centerX, card.line.centerY)

    /** [strong]: leída sin dudas, o una carta que cabe esperar en esta partida. */
    private class CardLine(val key: String, val name: String, val line: OcrLine, val strong: Boolean)

    private class FrameInfo(
        val mulliganSignal: Boolean,
        val turn: Boolean?,
        val yourTurnBanner: Boolean,
        val result: MatchResult?,
        val coin: Boolean,
        val goesFirst: Boolean,
        val choice: Boolean,
        /** Con el rótulo de «Elige una», no solo por ver varias cartas en fila. */
        val choiceHeader: Boolean,
        val friendlyClass: HsClass?,
        val opponentClass: HsClass?,
        val cards: List<CardLine>,
        /** Leído entero y en grande: basta con verlo una vez. */
        val resultSure: Boolean,
        val menu: Boolean,
        val numbers: List<Pair<Int, OcrLine>>,
    ) {
        val isGameIntro: Boolean
            get() = (friendlyClass != null && opponentClass != null) ||
                (mulliganSignal && (friendlyClass != null || opponentClass != null))
    }

    private val ids = HashMap<String, List<Int>>()
    private var lastActivity = 0L
    private var endedAt = 0L
    private val buttonHistory = ArrayDeque<Boolean>()

    private class Game(val startedAt: Long) {
        var friendlyClass: HsClass? = null
        var opponentClass: HsClass? = null

        val initialHand = HashMap<String, Int>()
        val keptHand = HashMap<String, Int>()
        val sightings = HashMap<String, Int>()
        val strong = HashSet<String>()
        var mulliganSignalSeen = false
        var mulliganConfirmed = false
        var framesWithoutSignal = 0
        var framesWithoutRow = 0
        var keptFrames = 0
        var lastMulliganSignal = startedAt

        var turnState: Boolean? = null
        var pendingTurn: Boolean? = null
        var ownTurnHoldUntil = 0L
        var turnCounter = 0
        var turnOrderKnown = false
        var coinSeen = false
        var firstSeen = false

        /** Copies received per card, and how many of them left the hand. */
        val drawn = HashMap<String, Int>()
        val played = HashMap<String, Int>()
        val handMisses = HashMap<String, Pair<Int, Long>>()

        /** La carta que se enseña ampliada a la derecha: cuándo se empezó a ver, cuándo se vio por última vez y si ya se ha contado. */
        val popups = HashMap<String, Popup>()

        // Lo que dicen los dibujos
        /** Capturas en las que se ha reconocido cada carta en la mano. */
        val artSeen = HashMap<String, Int>()
        val rising = HashMap<String, Pair<Int, Int>>()
        val missing = HashMap<String, Pair<Int, Long>>()
        /** Cuándo se dio por salida de la mano, y en qué turno. */
        val leftAt = HashMap<String, Pair<Long, Int>>()
        val board = HashMap<String, BoardCount>()
        /** Marcadas a mano en la ventana: si luego se ven, ya están contadas. */
        val credit = HashMap<String, Long>()
        /** Contadas al verlas ampliadas y aún no vistas en la mano: capturas sin verlas. */
        val unseen = HashMap<String, Pair<Int, Long>>()
        /** Dadas por quemadas, y las que se sabe que su dibujo no sirve. */
        val dismissed = HashSet<String>()
        val blind = HashSet<String>()
        /** Con la mano llena, una copia de más que se enseña y no llega se ha quemado. */
        val burning = HashMap<String, Long>()
        var openingLooks = 0
        var openingSince = 0L
        val openingMost = HashMap<String, Int>()
        var openingChecked = false
        var lastLook = 0L
        var shuffleBack = 0
        /** Dadas por devueltas al mazo al faltar de la mano. */
        val sentBack = HashSet<String>()
        var shuffleBackUntil = 0L
        /** Cuándo se vio llegar ampliada, recién robada. */
        val flewAt = HashMap<String, Long>()
        var turnAt = 0L
        val lastChoice = HashMap<String, Long>()

        val opponentLastSeen = HashMap<String, Long>()
        val opponentSettled = HashMap<String, Boolean>()

        var resultStreak = 0
        var lastResult: MatchResult? = null

        /** Empezó por la pantalla de versus o el mulligan, no a medias. */
        var fromStart = false
        var goneFrames = 0
        var framesWithoutButton = 0
        val mine = HeroHealth()
        val theirs = HeroHealth()
    }

    private class Popup(var since: Long, var last: Long) {
        var sightings = 1
        var counted = false
    }

    /** Copias de una carta en la mesa propia y cuándo cambió su número. */
    private class BoardCount {
        var count = 0
        var looks = 0
        var since = 0L
        var last = 0L
        var roseAt = 0L
        var fellAt = 0L
        var pending = 0
        var pendingLooks = 0
        /** Han dejado la mesa y falta confirmar que no han vuelto a la mano. */
        var dead = 0
        /** Esta tanda ya se ha descontado del mazo. */
        var counted = false
    }

    /** Vida de un héroe. El sitio del número se aprende al principio, cuando los dos tienen 30 o más. */
    private class HeroHealth {
        var x = -1f
        var y = -1f
        var value: Int? = null
        fun read(numbers: List<Pair<Int, OcrLine>>, learning: Boolean, zone: ClosedFloatingPointRange<Float>) {
            if (x < 0) {
                if (!learning) return
                val first = numbers.firstOrNull { (n, l) -> n in 28..40 && l.centerY in zone && l.centerX in 0.45f..0.62f } ?: return
                x = first.second.centerX
                y = first.second.centerY
            }
            numbers.firstOrNull { (_, l) -> abs(l.centerX - x) <= 0.02f && abs(l.centerY - y) <= 0.03f }?.let { value = it.first }
        }
    }

    private var game = Game(0)
    private var buttonAt = 0L
    private var playingSince = 0L

    fun onFrame(frame: OcrFrame): List<GameEvent> {
        aspect = frame.aspect
        choiceSpots = emptyList()
        val f = classify(frame)
        val now = frame.timestamp
        val events = mutableListOf<GameEvent>()
        buttonHistory.addLast(f.turn != null)
        if (buttonHistory.size > BUTTON_WINDOW) buttonHistory.removeFirst()

        if (phase == Phase.PLAYING || phase == Phase.MULLIGAN) {
            if (onResult(f.result, f.resultSure, now, events)) return events
        }
        if (phase == Phase.PLAYING && missedEnd(f, now)) {
            // Se tocó la pantalla antes de poder leer el resultado: la partida se cierra igual y no se mezcla con la siguiente
            close(null, now, events)
            endedAt = now - RESTART_COOLDOWN_MILLIS
        }

        when (phase) {
            Phase.IDLE, Phase.ENDED -> {
                val sinceEnd = now - endedAt
                when {
                    f.result != null || (phase == Phase.ENDED && sinceEnd < RESTART_COOLDOWN_MILLIS) -> Unit
                    f.isGameIntro || (f.mulliganSignal && mulliganCards(f).size >= 2) -> {
                        startGame(events, now)
                        game.fromStart = true
                        introFrame?.let { if (now - introAt < 15_000) updateClasses(it, events) }
                        introFrame = null
                        phase = Phase.MULLIGAN
                        onMulliganFrame(f, now, events)
                    }
                    (phase == Phase.IDLE || sinceEnd > MID_GAME_AFTER_END_MILLIS) &&
                        buttonHistory.count { it } >= MID_GAME_FRAMES -> {
                        startGame(events, now)
                        phase = Phase.PLAYING
                        game.turnOrderKnown = true
                        onPlayingFrame(f, now, events)
                    }
                }
            }
            Phase.MULLIGAN -> onMulliganFrame(f, now, events)
            Phase.PLAYING -> onPlayingFrame(f, now, events)
        }
        return events
    }

    /** Clases vistas en la pantalla de versus mientras aún se cerraba la partida anterior. */
    private var introFrame: FrameInfo? = null
    private var introAt = 0L

    /** Vale la pena mirar solo el centro, que es más rápido: la partida puede estar acabando. */
    val watchingEnd: Boolean get() = phase == Phase.PLAYING && game.framesWithoutButton >= 1

    /** Lectura rápida del centro de la pantalla: solo busca el resultado. */
    fun onCenter(frame: OcrFrame): List<GameEvent> {
        val events = mutableListOf<GameEvent>()
        if (phase != Phase.PLAYING) return events
        for (line in frame.lines.map { ScreenRegions.toBoard(it, frame.aspect) }) {
            if (!ScreenRegions.isResult(line)) continue
            val normalized = CardNameIndex.normalize(line.text)
            val result = UiKeywords.result(normalized) ?: continue
            onResult(result, isSure(normalized, line), frame.timestamp, events)
            break
        }
        return events
    }

    /** Entero y grande, o casi entero y enorme («¡Derrotal»). Quien llama ya sabe que es un resultado. */
    private fun isSure(normalized: String, line: OcrLine) = line.height >= 0.05f || (line.height >= 0.035f && UiKeywords.isExactResult(normalized))

    private fun onResult(result: MatchResult?, sure: Boolean, now: Long, events: MutableList<GameEvent>): Boolean {
        if (result == null) {
            game.resultStreak = 0
            game.lastResult = null
            return false
        }
        game.resultStreak = if (result == game.lastResult) game.resultStreak + 1 else 1
        game.lastResult = result
        if (!sure && game.resultStreak < 2) return false
        log { "Resultado: $result (${if (sure) "claro" else "dos lecturas"})" }
        close(result, now, events)
        return true
    }

    /** [result] nulo: no se ha leído. Solo se deduce si se vio a un héroe quedarse sin vida. */
    private fun close(result: MatchResult?, now: Long, events: MutableList<GameEvent>) {
        // Una «partida» de unos segundos que empezó a medias es una lectura equivocada
        val real = game.turnCounter >= 2 || now - game.startedAt >= minGameMillis
        if (result != null) {
            if (real || game.fromStart) events += GameEvent.GameEnded(result)
        } else if (real) {
            val mine = game.mine.value ?: 1
            val theirs = game.theirs.value ?: 1
            val guess = if (theirs <= 0 && mine > 0) MatchResult.WIN else if (mine <= 0 && theirs > 0) MatchResult.LOSS else MatchResult.UNKNOWN
            log { "Fin sin leer el resultado: vida $mine contra $theirs → $guess" }
            events += GameEvent.GameEnded(guess, sure = false)
        }
        phase = Phase.ENDED
        endedAt = now
        choice = emptyList()
        inspected = emptyList()
    }

    /** Ya se ve un menú o la partida siguiente, dos capturas seguidas. */
    private fun missedEnd(f: FrameInfo, now: Long): Boolean {
        val old = game.turnCounter >= 2 || now - game.startedAt > 45_000
        if (f.isGameIntro) {
            introFrame = f
            introAt = now
        }
        val next = old && (f.isGameIntro || (f.mulliganSignal && mulliganCards(f).size >= 2))
        game.goneFrames = if (f.turn == null && (f.menu || next)) game.goneFrames + 1 else 0
        return game.goneFrames >= 2
    }

    private fun classify(frame: OcrFrame): FrameInfo {
        val lines = frame.lines.map { ScreenRegions.toBoard(it, frame.aspect) }
        var mulliganSignal = false
        var turn: Boolean? = null
        var banner = false
        var result: MatchResult? = null
        var resultSure = false
        var menu = false
        val numbers = ArrayList<Pair<Int, OcrLine>>()
        var coin = false
        var goesFirst = false
        var choiceHeader = false
        var friendly: HsClass? = null
        var opponent: HsClass? = null
        val cards = mutableListOf<CardLine>()
        val labels = mutableListOf<OcrLine>()
        val buttons = mutableListOf<OcrLine>()
        val nameCandidates = mutableListOf<OcrLine>()
        for (line in lines) {
            line.text.trim().replace('–', '-').toIntOrNull()?.let { if (it in -99..199) numbers += it to line }
            val normalized = CardNameIndex.normalize(line.text)
            if (normalized.none { it.isLetter() }) continue
            if (UiKeywords.isMenu(normalized)) {
                menu = true
                continue
            }
            if (UiKeywords.isWinStreak(normalized)) {
                result = MatchResult.WIN
                resultSure = true
                continue
            }
            if (UiKeywords.matches(normalized, UiKeywords.confirm) || UiKeywords.matches(normalized, UiKeywords.mulligan)) {
                mulliganSignal = true
                continue
            }
            if (ScreenRegions.isHeader(line) && UiKeywords.isChoice(normalized)) {
                choiceHeader = true
                continue
            }
            if (ScreenRegions.isTurnButton(line)) {
                val state = UiKeywords.turnButton(normalized)
                if (state != null) {
                    turn = state
                    buttons += line
                    continue
                }
            }
            if (ScreenRegions.isBanner(line) && UiKeywords.isYourTurnBanner(normalized)) {
                banner = true
                continue
            }
            if (ScreenRegions.isResult(line)) {
                val r = UiKeywords.result(normalized)
                if (r != null) {
                    result = r
                    resultSure = isSure(normalized, line)
                    continue
                }
            }
            if (UiKeywords.matches(normalized, UiKeywords.goesFirst)) {
                goesFirst = true
                continue
            }
            if (UiKeywords.isCoin(normalized) || UiKeywords.matches(normalized, UiKeywords.extraCard)) {
                // The opponent's coin is shown on the left
                if (line.centerX >= 0.5f || ScreenRegions.isHand(line)) coin = true
                continue
            }
            if (ScreenRegions.isPlayerLabel(line)) {
                val cls = UiKeywords.heroClass(normalized)
                if (cls != null) {
                    if (line.centerX < 0.5f) opponent = cls else friendly = cls
                    labels += line
                    continue
                }
            }
            // Sentences (card texts, speech bubbles) end with a period, card names never do
            if (ScreenRegions.isTopBar(line) || line.text.trimEnd().endsWith('.')) continue
            nameCandidates += line
        }
        val preferred by lazy(LazyThreadSafetyMode.NONE) { contextProvider() }
        // El botón de turno puede quedar justo encima de la última carta a elegir: no es texto de carta
        val texts = lines.filter { it !in buttons }
        for (line in joinSplitNames(nameCandidates, index, preferred)) {
            if (line.continuesText(texts)) continue
            // Hero name above the class on the versus screen ("Broxigar" is also a card)
            if (labels.any { isDirectlyAbove(line, it) }) continue
            val match = index.match(line.text, preferred)?.takeIf { m -> m.dbfIds.any { it !in index.tokens || it in preferred } } ?: continue
            val key = match.dbfIds.minOrNull()?.toString() ?: continue
            ids[key] = match.dbfIds
            cards += CardLine(key, match.key, line, match.score >= 0.9 || match.dbfIds.any { it in preferred })
        }
        lastRecognized = cards.map { it.name }
        val outsideHand = cards.filter { !ScreenRegions.isHand(it.line) }
        return FrameInfo(
            mulliganSignal = mulliganSignal,
            turn = if (banner) true else turn,
            yourTurnBanner = banner,
            result = result,
            coin = coin,
            goesFirst = goesFirst,
            choice = choiceHeader || isCardRow(outsideHand),
            choiceHeader = choiceHeader,
            friendlyClass = friendly,
            opponentClass = opponent,
            cards = cards,
            resultSure = resultSure,
            menu = menu,
            numbers = numbers,
        )
    }

    private fun isDirectlyAbove(line: OcrLine, below: OcrLine): Boolean =
        below.top - line.bottom in -0.01f..(1.5f * max(line.height, below.height)) &&
            min(line.right, below.right) > max(line.left, below.left)

    /** Several enlarged cards side by side: a choice (Discover) or the mulligan. */
    private fun isCardRow(cards: List<CardLine>): Boolean {
        for (i in cards.indices) {
            for (j in i + 1 until cards.size) {
                val a = cards[i].line
                val b = cards[j].line
                if (abs(a.centerY - b.centerY) <= 0.04f && abs(a.centerX - b.centerX) >= 0.12f) return true
            }
        }
        return false
    }

    private fun mulliganCards(f: FrameInfo): List<CardLine> =
        f.cards.filter { !ScreenRegions.isHand(it.line) && ScreenRegions.isMulliganCard(it.line) }

    private fun startGame(events: MutableList<GameEvent>, now: Long) {
        events += GameEvent.GameStarted
        game = Game(now)
        spots = emptyList()
        choice = emptyList()
        inspected = emptyList()
        lastActivity = now
    }

    private fun updateClasses(f: FrameInfo, events: MutableList<GameEvent>) {
        f.opponentClass?.takeIf { it != game.opponentClass }?.let {
            game.opponentClass = it
            events += GameEvent.ClassDetected(friendly = false, hsClass = it)
        }
        f.friendlyClass?.takeIf { it != game.friendlyClass }?.let {
            game.friendlyClass = it
            events += GameEvent.ClassDetected(friendly = true, hsClass = it)
        }
    }

    private fun onMulliganFrame(f: FrameInfo, now: Long, events: MutableList<GameEvent>) {
        updateClasses(f, events)
        if (f.coin) game.coinSeen = true
        if (f.goesFirst && !f.coin) game.firstSeen = true
        f.turn?.let { game.turnState = it }
        val counts = mulliganCards(f).groupingBy { it.key }.eachCount()
        mulliganCards(f).forEach { if (it.strong) game.strong += it.key }
        counts.keys.forEach { game.sightings[it] = (game.sightings[it] ?: 0) + 1 }

        if (f.mulliganSignal) {
            game.mulliganSignalSeen = true
            game.lastMulliganSignal = now
            game.framesWithoutSignal = 0
        } else {
            game.framesWithoutSignal++
        }
        // Once "Confirm" is gone, the row only holds kept and replacement cards
        if (game.mulliganSignalSeen && game.framesWithoutSignal >= 2) game.mulliganConfirmed = true

        if (!game.mulliganConfirmed) {
            // Sin «Confirmar» a la vista pueden ser ya las nuevas: esas no se ofrecieron
            if (f.mulliganSignal || !game.mulliganSignalSeen) placeSpots(f, aspect)
            if (f.mulliganSignal || !game.mulliganSignalSeen) counts.forEach { (key, count) -> game.initialHand.merge(key, count, ::maxOf) }
        } else if (counts.isNotEmpty()) {
            counts.forEach { (key, count) -> game.keptHand.merge(key, count, ::maxOf) }
            game.keptFrames++
        }
        game.framesWithoutRow = if (counts.isEmpty()) game.framesWithoutRow + 1 else 0
        if (counts.isNotEmpty() || f.mulliganSignal) lastActivity = now

        val done = f.yourTurnBanner ||
            (game.mulliganConfirmed && game.framesWithoutRow >= 2) ||
            (game.mulliganConfirmed && now - game.lastMulliganSignal > MULLIGAN_TIMEOUT_MILLIS) ||
            (!game.mulliganSignalSeen && now - game.startedAt > MULLIGAN_TIMEOUT_MILLIS)
        if (done) {
            finishMulligan(events)
            phase = Phase.PLAYING
            playingSince = now
            onPlayingFrame(f, now, events)
        }
    }

    private fun expand(hand: Map<String, Int>): List<List<Int>> =
        hand.flatMap { (key, count) -> ids[key]?.let { card -> List(count) { card } }.orEmpty() }

    /** Una carta ofrecida y dónde está su nombre, de 0 a 1 en la pantalla de verdad. */
    class Spot(val ids: List<Int>, val x: Float, val y: Float, internal val seenAt: Int)

    private var spots: List<Spot> = emptyList()
    private var mulliganFrame = 0

    /** Dónde está cada carta del mulligan, de izquierda a derecha. */
    val mulliganSpots: List<Spot> get() = if (mulliganOffer.isEmpty()) emptyList() else spots

    private fun placeSpots(f: FrameInfo, aspect: Float) {
        mulliganFrame++
        val next = spots.filter { mulliganFrame - it.seenAt < SPOT_FRAMES }.toMutableList()
        for (card in mulliganCards(f)) {
            val x = if (aspect <= 0f) card.line.centerX else 0.5f + (card.line.centerX - 0.5f) * ScreenRegions.REFERENCE_ASPECT / aspect
            next.removeAll { abs(it.x - x) < SPOT_WIDTH }
            next += Spot(ids[card.key] ?: continue, x, card.line.centerY, mulliganFrame)
        }
        spots = next.sortedWith(byKeys({ it.x })).take(6)
    }

    /** Cartas que se ven ahora mismo en el mulligan, antes de confirmar. */
    val mulliganOffer: List<List<Int>>
        get() = if (phase == Phase.MULLIGAN && !game.mulliganConfirmed) expand(game.initialHand) else emptyList()

    private fun finishMulligan(events: MutableList<GameEvent>) {
        // Una lectura dudosa que solo salió en una captura no es una carta
        val doubtful = game.sightings.filter { (key, count) -> count < 2 && key !in game.strong }.keys
        game.initialHand.keys.removeAll(doubtful)
        game.keptHand.keys.removeAll(doubtful)
        log { "Mulligan: dealt ${game.initialHand}, kept ${game.keptHand} (${game.keptFrames} frames)" }
        // Replaced cards still count for deck recognition, then go back into the deck
        val keptReliable = game.keptFrames >= 2 && game.keptHand.isNotEmpty()
        val final = if (keptReliable) game.keptHand else HashMap(game.initialHand).apply { game.keptHand.forEach { (k, c) -> merge(k, c, ::maxOf) } }
        for ((key, count) in game.initialHand) {
            val candidates = ids[key] ?: continue
            repeat(count) { events += GameEvent.FriendlyCardSeen(candidates) }
            game.drawn[key] = count
        }
        for ((key, count) in game.initialHand) {
            val back = count - (final[key] ?: 0)
            if (back <= 0) continue
            val candidates = ids[key] ?: continue
            repeat(back) { events += GameEvent.FriendlyCardMulliganed(candidates) }
            game.drawn[key] = count - back
        }
        for ((key, count) in final) {
            val extra = count - (game.initialHand[key] ?: 0)
            if (extra <= 0) continue
            val candidates = ids[key] ?: continue
            repeat(extra) { events += GameEvent.FriendlyCardSeen(candidates) }
            game.drawn[key] = count
        }
        val offered = expand(game.initialHand)
        if (offered.isNotEmpty()) events += GameEvent.MulliganDone(offered, expand(final))
        if ((game.coinSeen || game.firstSeen) && !game.turnOrderKnown) {
            game.turnOrderKnown = true
            events += GameEvent.TurnOrderDetected(friendlyWentFirst = !game.coinSeen)
        }
    }

    private fun onPlayingFrame(f: FrameInfo, now: Long, events: MutableList<GameEvent>) {
        game.framesWithoutButton = if (f.turn == null) game.framesWithoutButton + 1 else 0
        val learning = game.turnCounter <= 4
        game.mine.read(f.numbers, learning, 0.66f..0.95f)
        game.theirs.read(f.numbers, learning, 0.05f..0.36f)
        if (game.turnCounter <= 2) updateClasses(f, events)
        if (f.coin && !game.turnOrderKnown) {
            game.turnOrderKnown = true
            events += GameEvent.TurnOrderDetected(friendlyWentFirst = false)
        }
        if (f.turn != null) buttonAt = now
        f.turn?.let { handleTurn(it, f.yourTurnBanner, now, events) }
        readChoice(f, now)
        if (f.choice) f.cards.forEach { if (!ScreenRegions.isHand(it.line)) game.lastChoice[it.key] = now }
        handleOwnCards(f, now, events)
        readInspected(f, now)
        handleOpponent(f, now, events)
        if (f.turn != null || f.cards.isNotEmpty()) lastActivity = now
        if (now - lastActivity > idleTimeoutMillis) {
            close(null, now, events)
            phase = Phase.IDLE
        }
    }

    private fun readChoice(f: FrameInfo, now: Long) {
        val row = if (f.choice) optionRow(f.cards.filter { !ScreenRegions.isHand(it.line) }) else emptyList()
        if (row.size >= 2) {
            val seen = row.mapNotNull { ids[it.key] }
            // Si en una captura se escapa un nombre, vale la fila completa de antes
            if (!(seen.size < choice.size && choice.containsAll(seen))) choice = seen
            choiceSeenAt = now
            if (row.size == choice.size) choiceSpots = row.map { CardSpot(ids[it.key].orEmpty(), ScreenRegions.fromBoardX(it.line.centerX, aspect), it.line.centerY) }
        } else if (choice.isNotEmpty() && now - choiceSeenAt > CHOICE_GONE_MILLIS) {
            choice = emptyList()
        }
    }

    /**
     * Una carta ampliada fuera de la fila de la mano que no acaba de llegar ni es del rival: el jugador la mantiene pulsada.
     * Al lado pueden salir cartas relacionadas; manda la que está en la mano.
     */
    private fun readInspected(f: FrameInfo, now: Long) {
        val card = if (f.choiceHeader || f.mulliganSignal) null else {
            val big = f.cards.filter {
                !ScreenRegions.isHand(it.line) && now - (game.flewAt[it.key] ?: 0L) > ARRIVAL_MILLIS &&
                    !(ScreenRegions.isDrawPopup(it.line) && now - game.turnAt < ARRIVAL_MILLIS)
            }
            val lookingAtHand = f.cards.count { ScreenRegions.isHandZoomRow(it.line) } >= 2
            val held = big.filter { inHand(it.key) > 0 && (game.turnState != false || lookingAtHand || !ScreenRegions.isOpponentPopup(it.line)) }
            // En la mesa también vale, pero solo en el turno propio: en el del rival es lo que está jugando
            held.singleOrNull() ?: big.singleOrNull()?.takeIf { held.isEmpty() && game.turnState == true && !f.choice }
        }
        inspectFrames = if (card != null && card.key == inspectKey) inspectFrames + 1 else 1
        inspectKey = card?.key
        val sure = card != null && (inspectFrames >= 2 || (card.strong && inHand(card.key) > 0))
        inspected = if (sure) ids[card!!.key].orEmpty() else emptyList()
    }

    /** Los nombres que están a la misma altura, de izquierda a derecha. */
    private fun optionRow(cards: List<CardLine>): List<CardLine> =
        cards.map { a -> cards.filter { abs(it.line.centerY - a.line.centerY) <= 0.04f } }.maxByOrNull { it.size }.orEmpty().sortedBy { it.line.centerX }

    /**
     * A turn change needs two equal readings. After the "Your Turn" banner the button still shows
     * the opponent's turn for a moment, which is ignored.
     */
    private fun handleTurn(own: Boolean, banner: Boolean, now: Long, events: MutableList<GameEvent>) {
        if (banner) game.ownTurnHoldUntil = now + BANNER_HOLD_MILLIS
        if (!own && now < game.ownTurnHoldUntil && game.turnState == true) return
        if (own == game.turnState && game.turnCounter > 0) {
            game.pendingTurn = null
            return
        }
        if (!banner && game.pendingTurn != own) {
            game.pendingTurn = own
            return
        }
        game.pendingTurn = null
        if (game.turnCounter == 0) {
            game.turnCounter = 1
            if (!game.turnOrderKnown) {
                game.turnOrderKnown = true
                events += GameEvent.TurnOrderDetected(friendlyWentFirst = own)
            }
        } else {
            game.turnCounter++
        }
        game.turnState = own
        game.turnAt = now
        events += GameEvent.TurnChanged(game.turnCounter)
    }

    private fun inHand(key: String): Int = (game.drawn[key] ?: 0) - (game.played[key] ?: 0)

    private fun emitDraw(key: String, count: Int, fromDeck: Boolean, events: MutableList<GameEvent>) {
        val candidates = ids[key] ?: return
        repeat(count) { events += GameEvent.FriendlyCardSeen(candidates, fromDeck) }
        game.drawn[key] = (game.drawn[key] ?: 0) + count
        if (candidates.any { it in fleeting }) game.played[key] = game.drawn.getValue(key)
    }

    /**
     * Counts copies received per card: more copies visible in the hand than counted means a draw was missed; an enlarged card on
     * the right is a draw unless the card is already in hand (then it's just being inspected).
     */
    private fun handleOwnCards(f: FrameInfo, now: Long, events: MutableList<GameEvent>) {
        val hand = f.cards.filter { ScreenRegions.isHand(it.line) }
        val handCounts = hand.groupingBy { it.key }.eachCount()
        for ((key, count) in handCounts) {
            val known = inHand(key)
            // Esta captura puede ser de antes de que la carta saliera de la mano: leer tarda más que mirar los dibujos
            val left = game.leftAt[key]
            if (count > known && (left == null || now > left.first)) {
                log { "Hand: ×$count (known $known) ${hand.filter { it.key == key }.joinToString { describe(it) }}" }
                arrive(key, count - known, now, events)
            }
            game.handMisses.remove(key)
        }
        detectPlayedCards(hand, handCounts, now, events)
        val lookingAtHand = hand.count { ScreenRegions.isHandZoomRow(it.line) } >= 2
        val row = if (f.choice) optionRow(f.cards.filter { !ScreenRegions.isHand(it.line) }) else emptyList()
        for (card in f.cards) {
            if (!ScreenRegions.isDrawPopup(card.line) || card in row || f.choiceHeader) continue
            ownPopup(card.key, now, lookingAtHand, events) { describe(card) }
        }
        // El turno propio empieza antes de que el botón cambie: lo robado mientras tanto cuenta en cuanto cambia
        if (game.turnState != false) {
            for ((key, popup) in game.popups) {
                if (!popup.counted && now - popup.last <= PENDING_POPUP_MILLIS && inHand(key) == 0) ownPopup(key, popup.last, lookingAtHand, events, again = false) { "pendiente" }
            }
        }
    }

    /** Hay una carta ampliada en el sitio donde el juego enseña lo que robas. */
    private fun ownPopup(key: String, now: Long, lookingAtHand: Boolean, events: MutableList<GameEvent>, again: Boolean = true, what: () -> String) {
        val before = game.popups[key]
        val popup = if (before == null || now - before.last > popupGapMillis) Popup(now, now).also { game.popups[key] = it } else before
        if (again && popup === before) popup.sightings++
        popup.last = max(popup.last, now)
        if (popup.counted) return
        if (ids[key].orEmpty().any { it in fleeting }) {
            popup.counted = true
            log { "Se lanza al robarla: ${what()}" }
            emitDraw(key, 1, fromDeck = true, events)
            return
        }
        val chosen = game.lastChoice[key]?.let { now - it < CHOICE_MEMORY_MILLIS } == true
        if (inHand(key) > 0) {
            // Ya se tiene una igual: o la está mirando, o es la segunda copia. Si su dibujo se reconoce, lo dirá la mano;
            // si no, solo se cuenta lo que llega solo al empezar el turno
            val turnDraw = !lookingAtHand && popup.since - game.turnAt in -TURN_LEAD_MILLIS..TURN_DRAW_MILLIS && game.turnState == true
            if (artWorks(key) || !turnDraw || popup.sightings < 2 || chosen) return
        } else if (game.turnState == false) {
            // En el turno del rival también se roba, pero puede ser un esbirro propio que se está mirando
            if (popup.sightings < 2 || lookingAtHand || (game.drawn[key] ?: 0) > 0 || artWorks(key)) return
        } else if ((game.drawn[key] ?: 0) > 0 && artWorks(key)) {
            return
        }
        popup.counted = true
        log { "Drawn${if (chosen) " (picked)" else ""}: ${what()}" }
        emitDraw(key, 1, fromDeck = !chosen, events)
        game.flewAt[key] = now
        if (inHand(key) == 1 && key !in game.artSeen) game.unseen[key] = 0 to now
    }

    /** En esta partida se ha reconocido el dibujo de esta carta en la mano: de ella manda lo que se ve ahí. */
    private fun artWorks(key: String): Boolean = (game.artSeen[key] ?: 0) >= 2

    /** Hay [count] copias más en la mano que las que se contaban. */
    private fun arrive(key: String, count: Int, now: Long, events: MutableList<GameEvent>) {
        repeat(count) {
            val credit = game.credit[key]
            val left = game.leftAt[key]
            val shown = game.popups[key]?.since ?: 0L
            val board = game.board[key]
            // Un esbirro propio que acaba de irse de la mesa, o una carta que se había cogido para jugarla y se ha soltado
            val bounced = board != null && now - board.fellAt < BOUNCE_MILLIS && shown < board.fellAt - RETURN_SLACK_MILLIS
            val dropped = left != null && left.second == game.turnCounter && now - left.first < RETURN_MILLIS && shown < left.first &&
                (board == null || board.roseAt < left.first - RETURN_SLACK_MILLIS)
            // Elegida después de que saliera la otra copia; si se ofrecía antes, no tiene que ver
            val chosen = game.lastChoice[key]?.let { now - it < CHOICE_MEMORY_MILLIS && (left == null || it > left.first) } == true
            when {
                game.dismissed.remove(key) -> {
                    // Se dio por quemada y estaba en la mano: su dibujo no se reconoce (otra versión de la carta)
                    game.played[key] = game.played.getValue(key) - 1
                    game.blind += key
                }
                credit != null -> {
                    game.credit.remove(key)
                    if (now - credit < CREDIT_MILLIS) game.drawn[key] = (game.drawn[key] ?: 0) + 1 else emitDraw(key, 1, !chosen, events)
                }
                (game.played[key] ?: 0) > 0 && !chosen && (bounced || dropped) -> {
                    log { "Vuelve a la mano: $key" }
                    game.played[key] = game.played.getValue(key) - 1
                    val same = ids[key].orEmpty()
                    if (bounced) board!!.dead = 0 else events += if (game.sentBack.remove(key)) GameEvent.FriendlyCardSeen(same) else GameEvent.FriendlyCardUnplayed(same)
                }
                else -> emitDraw(key, 1, !chosen, events)
            }
            game.leftAt.remove(key)
        }
        game.flewAt[key] = now
        game.popups[key]?.counted = true
    }

    /** El jugador ha marcado la carta a mano en la ventana. */
    fun markedByHand(dbfId: Int) {
        val key = keyOf(dbfId) ?: return
        game.credit[key] = lastActivity
    }

    private fun keyOf(dbfId: Int): String? = keys.getOrPut(dbfId) {
        val same = index.sameCard(dbfId)
        same.minOrNull()?.toString()?.also { if (it !in ids) ids[it] = same }.orEmpty()
    }.ifEmpty { null }
    private val keys = HashMap<Int, String>()

    /**
     * Lo que dicen los dibujos, que se miran más a menudo que el texto. La mano se ve siempre, aunque esté cerrada: una copia más
     * de las que se contaban es un robo, y una que falta mientras las demás siguen ahí ya no está en la mano.
     */
    fun onArt(look: ArtLook): List<GameEvent> {
        if (phase != Phase.PLAYING || look.searched.isEmpty()) return emptyList()
        val events = mutableListOf<GameEvent>()
        val now = look.timestamp
        if (now - game.lastLook > LOOK_GAP_MILLIS) {
            game.missing.clear()
            game.rising.clear()
        }
        game.lastLook = now
        for (key in look.popup.mapNotNull(::keyOf).toSet()) ownPopup(key, now, false, events) { "dibujo de $key" }
        val sure = look.hand.filter { it.sure }.mapNotNull { keyOf(it.dbfId) }.groupingBy { it }.eachCount()
        val any = look.hand.mapNotNull { keyOf(it.dbfId) }.groupingBy { it }.eachCount()
        for ((key, count) in sure) {
            game.artSeen[key] = (game.artSeen[key] ?: 0) + 1
            val known = inHand(key)
            if (count <= known) {
                game.rising.remove(key)
                continue
            }
            val streak = (game.rising[key]?.takeIf { it.first == count }?.second ?: 0) + 1
            if (streak >= LOOKS_TO_ARRIVE) {
                log { "En la mano por el dibujo: $key ×$count (se contaban $known)" }
                arrive(key, count - known, now, events)
                game.rising.remove(key)
            } else {
                game.rising[key] = count to streak
            }
        }
        game.rising.keys.retainAll(sure.keys)
        val searched = look.searched.mapNotNull(::keyOf).toSet()
        // Al empezar no se ha podido jugar nada: lo que falta es que no llegó a estar
        when {
            // La carta que se enseña al robarla puede tapar parte de la mano
            look.popup.isNotEmpty() -> Unit
            openingPending(now) -> checkOpeningHand(any, searched, now, events)
            else -> checkGone(any, searched, now, events)
        }
        checkBurnt(look, sure, any, now, events)
        // Un esbirro solo se da por muerto si se está viendo la mesa: ni con la mano desplegada ni eligiendo carta
        val clear = !look.open && choice.isEmpty() && (sure.isNotEmpty() || game.drawn.keys.all { inHand(it) == 0 || !artWorks(it) })
        checkBoard(look.board.mapNotNull(::keyOf).groupingBy { it }.eachCount(), look.boardMaybe.mapNotNull(::keyOf).groupingBy { it }.eachCount(), any, clear, now, events)
        return events
    }

    /** Las que se enseñan al robarlas y no llegan a la mano: quemadas por tenerla llena, o lanzadas solas. */
    private fun checkBurnt(look: ArtLook, sure: Map<String, Int>, any: Map<String, Int>, now: Long, events: MutableList<GameEvent>) {
        for (key in sure.keys) game.unseen.remove(key)
        val visible = !look.open && look.popup.isEmpty() && sure.size >= 2
        for ((key, entry) in game.unseen.toList()) {
            if (!visible || key in game.blind || (any[key] ?: 0) > 0) continue
            val (looks, since) = entry
            game.unseen[key] = looks + 1 to since
            if (looks + 1 < UNSEEN_LOOKS || now - since < UNSEEN_MILLIS) continue
            game.unseen.remove(key)
            if (inHand(key) <= 0) continue
            log { "No ha llegado a la mano: $key" }
            game.played[key] = (game.played[key] ?: 0) + 1
            game.dismissed += key
        }
        // Con diez cartas en la mano no cabe otra: la segunda copia se enseña y se destruye
        if (!look.open && look.hand.size >= FULL_HAND) for (key in look.popup.mapNotNull(::keyOf)) {
            if (inHand(key) > 0 && (game.board[key]?.count ?: 0) == 0 && game.popups[key]?.let { !it.counted && it.sightings >= 2 } == true) game.burning.putIfAbsent(key, now)
        }
        for ((key, at) in game.burning.toList()) {
            if (now - at < BURN_MILLIS) continue
            game.burning.remove(key)
            if (game.popups[key]?.counted != false || inHand(key) <= 0) continue
            log { "Quemada con la mano llena: $key" }
            game.popups.getValue(key).counted = true
            emitDraw(key, 1, fromDeck = true, events)
            game.played[key] = (game.played[key] ?: 0) + 1
        }
    }

    /** Cartas que se contaban en la mano y ya no se ven en ella. */
    private fun checkGone(any: Map<String, Int>, searched: Set<String>, now: Long, events: MutableList<GameEvent>) {
        // Primero las que devuelven la mano al mazo: las demás que falten se han ido con ellas
        val mine = game.drawn.keys.filter { inHand(it) > 0 && it in searched && artWorks(it) }
            .sortedBy { key -> if (ids[key].orEmpty().any { returnsHand(it) != null }) 0 else 1 }
        for (key in mine) {
            val known = inHand(key)
            if (known <= 0) continue
            val count = any[key] ?: 0
            if (count >= known) {
                game.missing.remove(key)
                continue
            }
            val others = mine.filter { it != key }
            // Si desaparecen todas a la vez, no se han jugado: la mano está abierta o tapada
            val visible = count > 0 || others.any { (any[it] ?: 0) > 0 }
            val alone = others.isEmpty() && now - buttonAt < ALONE_MILLIS
            if (!visible && !alone) {
                game.missing.remove(key)
                continue
            }
            val (looks, since) = game.missing[key] ?: (0 to now)
            game.missing[key] = looks + 1 to since
            val own = game.turnState != false || since <= game.turnAt + TURN_LEAD_MILLIS
            val patience = if (visible && own) GONE_MILLIS else GONE_SLOW_MILLIS
            if (looks + 1 < LOOKS_TO_GO || now - since < patience) continue
            log { "Ya no está en la mano: $key (${known - count})" }
            leave(key, known - count, since, now, events)
        }
    }

    /** [count] copias han salido de la mano desde [since]: se han jugado, o han vuelto al mazo por el efecto de otra carta. */
    private fun leave(key: String, count: Int, since: Long, now: Long, events: MutableList<GameEvent>) {
        game.played[key] = (game.played[key] ?: 0) + count
        game.leftAt[key] = since to game.turnCounter
        game.missing.remove(key)
        game.handMisses.remove(key)
        val candidates = ids[key] ?: return
        var all = false
        repeat(count) {
            if (all) {
                events += GameEvent.FriendlyCardShuffledBack(candidates)
            } else if (game.shuffleBack > 0 && now < game.shuffleBackUntil && (game.board[key]?.roseAt ?: 0L) < since - RETURN_SLACK_MILLIS) {
                game.shuffleBack--
                game.sentBack += key
                events += GameEvent.FriendlyCardShuffledBack(candidates)
            } else {
                game.sentBack -= key
                events += GameEvent.FriendlyCardPlayed(candidates)
                candidates.firstNotNullOfOrNull(returnsHand)?.let {
                    handShuffled(it, now, events)
                    all = it == 0
                }
            }
        }
    }

    /** La carta que se acaba de jugar devuelve al mazo [count] cartas de la mano; con 0, todas. */
    private fun handShuffled(count: Int, now: Long, events: MutableList<GameEvent>) {
        if (count > 0) {
            game.shuffleBack = count
            game.shuffleBackUntil = now + SHUFFLE_BACK_MILLIS
            return
        }
        for (key in game.drawn.keys.toList()) {
            val held = inHand(key)
            if (held <= 0) continue
            game.played[key] = game.played.getOrElse(key) { 0 } + held
            game.missing.remove(key)
            ids[key]?.let { candidates -> repeat(held) { events += GameEvent.FriendlyCardShuffledBack(candidates) } }
        }
    }

    private fun openingPending(now: Long): Boolean =
        !game.openingChecked && game.fromStart && game.initialHand.isNotEmpty() && now - playingSince < OPENING_LIMIT_MILLIS

    /** Nada más acabar el mulligan se ve qué cartas hay de verdad: si una que se creía conservada no está, volvió al mazo. */
    private fun checkOpeningHand(any: Map<String, Int>, searched: Set<String>, now: Long, events: MutableList<GameEvent>) {
        if (any.keys.count { inHand(it) > 0 } < 2) return
        if (game.openingLooks++ == 0) game.openingSince = now
        for ((key, count) in any) game.openingMost.merge(key, count, ::maxOf)
        if (game.openingLooks < OPENING_LOOKS || now - game.openingSince < OPENING_MILLIS) return
        game.openingChecked = true
        for (key in game.initialHand.keys.toList()) {
            if (key !in searched) continue
            // Lo que se leyó ya confirmado el mulligan vale, salvo que el dibujo de esa carta se reconozca bien
            val seen = game.openingMost[key] ?: 0
            val back = inHand(key) - if (artWorks(key)) seen else max(seen, game.keptHand[key] ?: 0)
            val candidates = ids[key] ?: continue
            if (back <= 0) continue
            log { "No está en la mano inicial: $key ×$back vuelve al mazo" }
            repeat(back) { events += GameEvent.FriendlyCardMulliganed(candidates) }
            game.drawn[key] = game.drawn.getValue(key) - back
        }
    }

    /** Un esbirro del mazo que está en la mesa propia sin haber pasado por la mano ha salido directamente del mazo. */
    private fun checkBoard(counts: Map<String, Int>, maybe: Map<String, Int>, hand: Map<String, Int>, clear: Boolean, now: Long, events: MutableList<GameEvent>) {
        for (key in counts.keys + game.board.keys.toList()) {
            val board = game.board.getOrPut(key) { BoardCount() }
            val seen = (counts[key] ?: 0).let { if (clear) max(it, min(maybe[key] ?: 0, board.count)) else max(it, board.count) }
            if (board.dead > 0 && clear && now - board.fellAt >= DEAD_MILLIS) {
                ids[key]?.let { candidates -> repeat(board.dead) { events += GameEvent.FriendlyMinionDied(candidates) } }
                board.dead = 0
            }
            if (seen == board.count) {
                board.pendingLooks = 0
                if (seen > 0) {
                    board.last = now
                    board.looks++
                }
            } else {
                board.pendingLooks = if (board.pending == seen) board.pendingLooks + 1 else 1
                board.pending = seen
                if (board.pendingLooks < 2) continue
                if (seen > board.count) {
                    board.roseAt = now
                    // Se acaba de ver caer y ya está otra vez: no había muerto
                    board.dead = (board.dead - (seen - board.count)).coerceAtLeast(0)
                    // Está en la mesa y falta en la mano: jugada, sin más comprobaciones
                    val gone = inHand(key) - (hand[key] ?: 0)
                    if (gone > 0 && artWorks(key) && clear) leave(key, min(gone, seen - board.count), now, now, events)
                } else {
                    board.fellAt = now
                    board.dead += board.count - seen
                }
                if (board.count == 0) {
                    board.counted = false
                    board.looks = 0
                    board.since = now
                }
                board.count = seen
                board.pendingLooks = 0
            }
            if (board.count == 0 || board.looks < BOARD_LOOKS || now - board.since < BOARD_MILLIS) continue
            // Si se robó una y sigue en la mano, la de la mesa es otra; si ya se jugó, puede ser ella misma
            val drawn = game.drawn[key] ?: 0
            val another = drawn == 1 && board.count == 1 && !board.counted && (game.played[key] ?: 0) == 0 && (hand[key] ?: 0) == 1 && game.missing[key] == null
            if ((drawn > 0 && !another) || game.lastChoice[key]?.let { now - it < 10_000 } == true) continue
            board.counted = true
            log { "En la mesa sin haberse contado: $key" }
            if (game.credit.remove(key) == null) emitDraw(key, 1, fromDeck = true, events) else game.drawn[key] = drawn + 1
            game.played[key] = (game.played[key] ?: 0) + 1
        }
    }

    /** Conservative on purpose: wrongly "played" cards would be counted twice later. */
    private fun detectPlayedCards(hand: List<CardLine>, handCounts: Map<String, Int>, now: Long, events: MutableList<GameEvent>) {
        val rowSize = hand.count { ScreenRegions.isHandZoomRow(it.line) }
        val expected = game.drawn.keys.sumOf { inHand(it) }
        if (rowSize < 3 || rowSize < expected - 1) return
        for (key in game.drawn.keys.toList()) {
            val known = inHand(key)
            val count = handCounts[key] ?: 0
            if (known <= count || artWorks(key)) continue
            val (misses, since) = game.handMisses[key] ?: (0 to now)
            if (misses + 1 >= HAND_MISSES_FOR_PLAYED && now - since >= PLAYED_MIN_MILLIS) {
                log { "Played: $key (missing from hand row)" }
                leave(key, known - count, since, now, events)
            } else {
                game.handMisses[key] = misses + 1 to since
            }
        }
    }

    private fun handleOpponent(f: FrameInfo, now: Long, events: MutableList<GameEvent>) {
        if (game.turnState != false || f.choice) return
        // While the player inspects the hand, related cards may pop up on the left: only trust cards flying in
        val inspectingHand = f.cards.count { ScreenRegions.isHandZoomRow(it.line) } >= 2
        for (card in f.cards) {
            if (!ScreenRegions.isOpponentPopup(card.line)) continue
            val entering = ScreenRegions.isOpponentCardEntering(card.line)
            if (inspectingHand && !entering) continue
            val last = game.opponentLastSeen.put(card.key, now)
            val wasSettled = game.opponentSettled.put(card.key, !entering) == true
            // The same card flying in again is a second copy
            if (last == null || now - last > opponentRepeatMillis || (entering && wasSettled)) {
                log { "Opponent: ${describe(card)}" }
                ids[card.key]?.let { events += GameEvent.OpponentCardSeen(it) }
            }
        }
    }

    companion object {
        private const val BUTTON_WINDOW = 8

        /** Capturas que aguanta el sitio de una carta sin volver a leer su nombre (al marcarla para cambiar se tapa). */
        private const val SPOT_FRAMES = 12
        private const val SPOT_WIDTH = 0.07f
        private const val MID_GAME_FRAMES = 6
        private const val HAND_MISSES_FOR_PLAYED = 4
        private const val PLAYED_MIN_MILLIS = 2_000L
        private const val RESTART_COOLDOWN_MILLIS = 15_000L
        private const val MID_GAME_AFTER_END_MILLIS = 120_000L
        private const val MULLIGAN_TIMEOUT_MILLIS = 60_000L
        private const val CHOICE_MEMORY_MILLIS = 6_000L
        private const val ARRIVAL_MILLIS = 3_000L
        private const val CHOICE_GONE_MILLIS = 1_200L
        private const val BANNER_HOLD_MILLIS = 3_000L

        /** La carta se enseña un poco antes de que el botón diga que el turno es tuyo. */
        private const val TURN_LEAD_MILLIS = 3_000L
        private const val TURN_DRAW_MILLIS = 3_500L
        private const val PENDING_POPUP_MILLIS = 3_500L
        private const val RETURN_MILLIS = 25_000L
        private const val RETURN_SLACK_MILLIS = 1_500L
        private const val BOUNCE_MILLIS = 5_000L
        private const val CREDIT_MILLIS = 60_000L
        private const val LOOK_GAP_MILLIS = 3_000L
        private const val LOOKS_TO_ARRIVE = 2
        private const val LOOKS_TO_GO = 4
        private const val GONE_MILLIS = 1_500L
        private const val GONE_SLOW_MILLIS = 5_000L
        private const val ALONE_MILLIS = 3_000L
        private const val OPENING_LOOKS = 6
        private const val OPENING_MILLIS = 2_500L
        private const val OPENING_LIMIT_MILLIS = 40_000L
        private const val SHUFFLE_BACK_MILLIS = 12_000L
        private const val DEAD_MILLIS = 2_500L
        private const val UNSEEN_LOOKS = 12
        private const val UNSEEN_MILLIS = 6_000L
        private const val FULL_HAND = 9
        private const val BURN_MILLIS = 3_000L
        private const val BOARD_LOOKS = 5
        private const val BOARD_MILLIS = 1_500L

        fun replay(index: CardNameIndex, frames: List<OcrFrame>): List<GameEvent> {
            val tracker = VisionGameTracker(index)
            return frames.flatMap { tracker.onFrame(it) }
        }
    }
}
