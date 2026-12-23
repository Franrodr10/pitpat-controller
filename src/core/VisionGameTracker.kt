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
    private val popupRepeatMillis: Long = 4_000,
    private val idleTimeoutMillis: Long = 4 * 60_000,
    private val minGameMillis: Long = 90_000,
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
        val popupLastSeen = HashMap<String, Long>()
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
            val match = index.match(line.text, preferred) ?: continue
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
            counts.forEach { (key, count) -> game.initialHand.merge(key, count, ::maxOf) }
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
            onPlayingFrame(f, now, events)
        }
    }

    private fun expand(hand: Map<String, Int>): List<List<Int>> =
        hand.flatMap { (key, count) -> ids[key]?.let { card -> List(count) { card } }.orEmpty() }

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
    }

    /**
     * Counts copies received per card: more copies visible in the hand than counted means a draw was
     * missed; an enlarged card on the right is a draw unless the card is already in hand (then it's
     * just being inspected).
     */
    private fun handleOwnCards(f: FrameInfo, now: Long, events: MutableList<GameEvent>) {
        val hand = f.cards.filter { ScreenRegions.isHand(it.line) }
        val handCounts = hand.groupingBy { it.key }.eachCount()
        for ((key, count) in handCounts) {
            val known = inHand(key)
            if (count > known) {
                log { "Hand: ×$count (known $known) ${hand.filter { it.key == key }.joinToString { describe(it) }}" }
                emitDraw(key, count - known, fromDeck = true, events)
            }
            game.handMisses.remove(key)
        }
        detectPlayedCards(hand, handCounts, now)
        if (game.turnState == false || f.choice) return
        for (card in f.cards) {
            if (!ScreenRegions.isDrawPopup(card.line)) continue
            val last = game.popupLastSeen.put(card.key, now)
            if (last != null && now - last < popupRepeatMillis) continue
            if (inHand(card.key) > 0) continue
            val chosen = game.lastChoice[card.key]?.let { now - it < CHOICE_MEMORY_MILLIS } == true
            log { "Drawn${if (chosen) " (picked)" else ""}: ${describe(card)}" }
            emitDraw(card.key, 1, fromDeck = !chosen, events)
            game.flewAt[card.key] = now
        }
    }

    /** Conservative on purpose: wrongly "played" cards would be counted twice later. */
    private fun detectPlayedCards(hand: List<CardLine>, handCounts: Map<String, Int>, now: Long) {
        val rowSize = hand.count { ScreenRegions.isHandZoomRow(it.line) }
        val expected = game.drawn.keys.sumOf { inHand(it) }
        if (rowSize < 3 || rowSize < expected - 1) return
        for (key in game.drawn.keys.toList()) {
            val known = inHand(key)
            val count = handCounts[key] ?: 0
            if (known <= count) continue
            val (misses, since) = game.handMisses[key] ?: (0 to now)
            if (misses + 1 >= HAND_MISSES_FOR_PLAYED && now - since >= PLAYED_MIN_MILLIS) {
                log { "Played: $key (missing from hand row)" }
                game.played[key] = (game.played[key] ?: 0) + known - count
                game.handMisses.remove(key)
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

        fun replay(index: CardNameIndex, frames: List<OcrFrame>): List<GameEvent> {
            val tracker = VisionGameTracker(index)
            return frames.flatMap { tracker.onFrame(it) }
        }
    }
}
