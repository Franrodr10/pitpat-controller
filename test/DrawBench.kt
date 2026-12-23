import com.tabernatracker.app.core.*
import java.io.File
import kotlin.random.Random

/**
 * Partidas enteras con verdad conocida: cuántos robos se cuentan, cuántos se escapan y cuántos sobran.
 * Uso: partidas [texto|dibujos] [ms por lectura] [semilla] [detalle]
 */
class Bench(val db: CardDatabase, val index: CardNameIndex, val rnd: Random, val art: Boolean, val ocrMillis: Long, val log: Boolean, val shuffle: Boolean = false) {
    val fx = DeckEffects(db)
    val fleeting = db.shuffledTokens.filter { "When Drawn" in db.byDbfId(it)!!.textEn }.toSet()
    var totalOff = 0; var totalChecks = 0; var totalBad = 0
    class Copy(val id: Int)
    val pool = db.cards.filter { it.type == CardType.MINION && it.cost <= 7 && it.set in PoolCalculator.STANDARD && it.names[0].length in 6..24 }.distinctBy { it.names[0] }
    val spells = db.cards.filter { it.type == CardType.SPELL && it.cost <= 6 && it.set in PoolCalculator.STANDARD && it.names[0].length in 6..24 }.distinctBy { it.names[0] }
    val cards: Map<Int, Int>
    val deck = ArrayList<Int>()
    val hand = ArrayList<Int>()
    val table = ArrayList<Int>()
    val foreign = pool.shuffled(rnd).take(12).map { it.dbfId }
    var now = 1_000_000L
    var mine: Boolean? = null
    var banner = false
    var popup: Int? = null
    var left: Int? = null
    var open = false
    var dragged: Int? = null
    var inspected: Int? = null
    var header: String? = null
    var row: List<Int> = emptyList()
    var classes = false
    var confirm = false
    val left0 = HashMap<Int, Int>()
    val tracker = if (!art) VisionGameTracker(index, contextProvider = { cards.keys }) else VisionGameTracker(index, contextProvider = { cards.keys + cards.keys.flatMap { db.shuffledBy(it) } }, fleeting = fleeting,
        returnsHand = { id -> fx.of(id).firstOrNull { it.trigger == DeckTrigger.PLAY && it.kind == DeckChange.Kind.FROM_HAND }?.count })
    val searched: Set<Int> get() = cards.keys + controller.state?.added.orEmpty().mapNotNull { it.dbfId }
    val controller: TrackerController
    var nextOcr = 0L
    var pendingAt = 0L
    var pending: OcrFrame? = null
    var nextLook = 0L
    val blurred = HashMap<String, Set<Int>>()
    val notes = ArrayList<String>()
    val events = ArrayList<String>()

    init {
        val special = if (shuffle) listOf("GDB_117", "GDB_435", "TLC_826", "TIME_026", "GDB_445", "JAIL_386", "VAC_933", "CORE_SW_439", "TLC_518", "EDR_260", "CATA_721", "TLC_621", "WW_398", "TOY_806").shuffled(rnd).take(4).mapNotNull { db.byId(it) } else emptyList()
        val mix = (special + pool.shuffled(rnd).take(11 - special.size) + spells.shuffled(rnd).take(6)).map { it.dbfId }.distinct()
        cards = mix.mapIndexed { i, id -> id to if (i % 17 < 13) 2 else 1 }.toMap()
        for ((id, n) in cards) repeat(n) { deck += id }
        deck.shuffle(rnd)
        controller = TrackerController { now }
        controller.deckCandidates = { emptyList() }
        if (art) controller.effects = { fx.of(it) }
        controller.preselect(Deck(name = "prueba", heroClass = HsClass.MAGE, cards = cards))
        if (log) tracker.decisionLog = { notes += "%.1f · $it".format((now - 1_000_000) / 1000.0) }
    }

    fun name(id: Int) = db.byDbfId(id)!!.names[0]
    private fun line(text: String, x: Float, y: Float, w: Float = 0.09f, h: Float = 0.05f) = OcrLine(text, x - w / 2, y - h / 2, x + w / 2, y + h / 2)

    /** Con fallos de lectura de vez en cuando. */
    private fun read(id: Int, room: Float = 1f): String? {
        if (rnd.nextInt(100) < 6) return null
        var t = name(id)
        if (room < 1f) t = t.take(maxOf(2, (t.length * room).toInt()))
        if (rnd.nextInt(100) < 12) { val i = rnd.nextInt(t.length); t = t.substring(0, i) + "e" + t.substring(i + 1) }
        return t
    }

    fun screen(): OcrFrame {
        val l = ArrayList<OcrLine>()
        if (classes) { l += line("Mago", .75f, .72f); l += line("Pícaro", .25f, .72f) }
        if (confirm) l += line("Confirmar", .5f, .86f)
        header?.let { l += line(it, .5f, .15f, .3f) }
        row.forEachIndexed { i, id -> read(id)?.let { l += line(it, .5f + (i - (row.size - 1) / 2f) * .19f, .545f) } }
        mine?.let { if (row.isEmpty()) l += line(if (it) "FIN DE TURNO" else "TURNO RIVAL", .81f, .5f, .07f, .03f) }
        if (banner) l += line("Tu turno", .5f, .5f, .25f, .1f)
        popup?.let { id -> read(id)?.let { l += line(it, .755f, .635f) } }
        left?.let { id -> read(id)?.let { l += line(it, .265f, .535f) } }
        inspected?.let { id -> read(id)?.let { l += line(it, .7f, .62f) } }
        if (open) {
            val n = hand.size
            val gap = minOf(.08f, .56f / n)
            hand.forEachIndexed { i, id -> if (id != dragged) read(id, if (i == n - 1) 1f else minOf(1f, gap / .075f))?.let { l += line(it, .5f + (i - (n - 1) / 2f) * gap, .9f, minOf(.06f, gap)) } }
        }
        return OcrFrame(now, l, 2.22f)
    }

    fun look() {
        if (!art) return
        val seen = ArrayList<ArtSeen>()
        val shown = hand.filter { it != dragged || hand.count { h -> h == it } > 1 }
        // Con 9 o 10 cartas hay dibujos que no se reconocen, siempre los mismos mientras la mano no cambie
        val state = shown.joinToString()
        val hidden = blurred.getOrPut(state) { shown.indices.filter { rnd.nextInt(1000) < when (shown.size) { in 0..7 -> 2; 8 -> 15; 9 -> 50; else -> 130 } }.toSet() }
        val known = searched
        shown.forEachIndexed { i, id -> if (id in known && row.isEmpty()) { if (i !in hidden) seen += ArtSeen(id, true) else if (rnd.nextInt(3) > 0) seen += ArtSeen(id, false) } }
        val pop = popup?.takeIf { it in known && rnd.nextInt(100) < 80 }
        note(tracker.onArt(ArtLook(now, known, if (rnd.nextInt(100) < 3) emptyList() else seen, if (open || row.isNotEmpty()) emptyList() else table.filter { it in known && rnd.nextInt(100) < 95 }, listOfNotNull(pop), open)))
    }

    private fun note(list: List<GameEvent>) {
        for (e in list) { if (log) notes += "%.1f > $e".format((now - 1_000_000) / 1000.0); if (e is GameEvent.GameEnded) continue; controller.onGameEvent(e, db) }
    }

    fun pass(ms: Long) {
        val end = now + ms
        while (now < end) {
            pending?.let { if (now >= pendingAt) { note(tracker.onFrame(it)); pending = null; nextOcr = maxOf(now + 50, nextOcr) } }
            if (pending == null && now >= nextOcr) { pending = screen(); pendingAt = now + ocrMillis; nextOcr = now + 500 }
            if (now >= nextLook) { look(); nextLook = now + 300 }
            now += 50
        }
    }

    private fun fact(text: String) { if (log) notes += "%.1f ###  $text".format((now - 1_000_000) / 1000.0) }

    fun draw(gap: Long = 900) {
        if (deck.isEmpty()) return
        val id = deck.removeAt(0)
        fact("roba ${name(id)} ($id)")
        val reach = open; open = false
        popup = id
        pass(rnd.nextLong(900, 1400))
        popup = null
        if (id in fleeting) { fact("se lanza sola"); open = reach; pass(300); draw(gap); return }
        if (hand.size >= 10) fact("se quema") else hand += id
        pass(gap / 3)
        open = reach
    }

    fun play() {
        if (hand.isEmpty()) return
        open = true
        pass(rnd.nextLong(500, 2500))
        if (rnd.nextInt(4) == 0) { inspected = hand.random(rnd); pass(rnd.nextLong(600, 2500)); inspected = null }
        val id = hand.random(rnd)
        if (rnd.nextInt(4) == 0) { // La coge, duda y la suelta
            open = false; dragged = id; fact("coge y suelta ${name(id)}"); pass(rnd.nextLong(400, 4500)); dragged = null; pass(400)
            return
        }
        open = false
        hand -= id
        fact("juega ${name(id)}")
        val card = db.byDbfId(id)!!
        effect(id, DeckTrigger.PLAY)
        if (card.type == CardType.MINION) { if (table.size < 7) table += id }
        pass(rnd.nextLong(700, 2500))
        if (card.type == CardType.SPELL && rnd.nextInt(2) == 0) repeat(rnd.nextInt(1, 4)) { draw(rnd.nextLong(100, 900)) }
        if (rnd.nextInt(14) == 0) { // Descubre una carta
            val options = (pool.shuffled(rnd).take(2).map { it.dbfId } + cards.keys.random(rnd)).shuffled(rnd)
            header = "Elige una"; row = options; pass(rnd.nextLong(2000, 5000)); header = null; row = emptyList()
            val pick = options.random(rnd); popup = pick; pass(900); popup = null
            if (hand.size < 10) hand += pick
            if (pick in cards) created += pick
            fact("descubre ${name(pick)}")
        }
        if (rnd.nextInt(10) == 0 && hand.size < 10) { hand += foreign.random(rnd); pass(300) }
        if (rnd.nextInt(16) == 0 && table.size < 7) { // Invoca del mazo
            deck.firstOrNull { db.byDbfId(it)!!.type == CardType.MINION }?.let { deck -= it; table += it; fact("invoca del mazo ${name(it)} ($it)") }
        }
        if (rnd.nextInt(6) == 0 && table.isNotEmpty()) { inspected = table.random(rnd); pass(rnd.nextLong(500, 1800)); inspected = null }
    }
    val created = ArrayList<Int>()

    /** Lo que de verdad le pasa al mazo. */
    private fun effect(id: Int, trigger: DeckTrigger) {
        if (!shuffle) return
        for (e in fx.of(id)) if (e.trigger == trigger && e.mine) when (e.kind) {
            DeckChange.Kind.ADD -> repeat(e.count) { i -> val c = if (e.cards.isEmpty()) foreign.random(rnd) else e.cards[i % e.cards.size]; if (e.place == DeckPlace.BOTTOM) deck += c else deck.add(rnd.nextInt(deck.size + 1), c) }
            DeckChange.Kind.LOSE -> repeat(minOf(e.count, deck.size)) { deck.removeAt(0) }
            DeckChange.Kind.FROM_HAND -> { val n = if (e.count == 0) hand.size else minOf(e.count, hand.size); pass(800); repeat(n) { val c = hand.removeAt(rnd.nextInt(hand.size)); deck.add(rnd.nextInt(deck.size + 1), c) }; if (e.count == 0) { pass(500); repeat(n) { draw(300) } } }
            else -> Unit
        }
        if (fx.of(id).any { it.trigger == trigger }) fact("cambia el mazo: ${name(id)} → quedan ${deck.size}")
    }

    private fun checkTotal() { val d = controller.state!!.remainingCount - deck.size; totalChecks++; if (d != 0) { totalBad++; totalOff += kotlin.math.abs(d) }; fact("total: de verdad ${deck.size}, la app ${controller.state!!.remainingCount}") }

    fun run(): Triple<Int, Int, Int> {
        // Versus y mulligan
        classes = true; pass(3000); classes = false
        val first = rnd.nextBoolean()
        val offered = ArrayList<Int>(); repeat(if (first) 3 else 4) { offered += deck.removeAt(0) }
        row = offered.toList(); confirm = true; pass(rnd.nextLong(4000, 9000)); confirm = false
        val kept = offered.map { if (rnd.nextInt(2) == 0) it else null }
        val final = kept.mapIndexed { i, k -> k ?: deck.removeAt(0).also { deck.add(rnd.nextInt(deck.size + 1), offered[i]) } }
        row = final; pass(rnd.nextLong(1500, 2600)); row = emptyList()
        hand += final
        fact("mano ${final.map { "${name(it)} ($it)" }}")
        mine = !first; pass(600)
        if (!first) { mine = false; rival() }
        repeat(rnd.nextInt(6, 11)) {
            // Tu turno: rótulo y robo; el botón cambia un poco después
            banner = true; pass(rnd.nextLong(300, 900)); banner = false
            draw()
            mine = true
            pass(rnd.nextLong(500, 2000))
            repeat(rnd.nextInt(1, 4)) { play() }
            pass(rnd.nextLong(300, 2500))
            pass(2500); checkTotal()
            mine = false
            rival()
        }
        pass(3000)
        val state = controller.state!!
        val truth = cards.mapValues { (id, _) -> deck.count { it == id } }
        var missed = 0; var extra = 0; var drawn = 0
        for ((id, n) in cards) {
            val d = n - truth.getValue(id); drawn += d
            val diff = state.remainingOf(id) - truth.getValue(id)
            if (diff > 0) missed += diff else extra -= diff
            if (diff != 0) events += "${name(id)} ($id): en el mazo ${truth[id]}, la app dice ${state.remainingOf(id)}"
        }
        return Triple(drawn, missed, extra)
    }

    private fun rival() {
        pass(rnd.nextLong(1500, 4000))
        repeat(rnd.nextInt(0, 3)) { left = foreign.random(rnd); pass(1800); left = null; pass(rnd.nextLong(200, 1500)) }
        if (rnd.nextInt(8) == 0) draw()
        if (table.isNotEmpty() && rnd.nextInt(4) == 0) { val dead = table.removeAt(rnd.nextInt(table.size)); fact("muere ${name(dead)}"); effect(dead, DeckTrigger.DEATH); pass(500) }
        if (table.isNotEmpty() && rnd.nextInt(9) == 0 && hand.size < 10) { val id = table.removeAt(rnd.nextInt(table.size)); fact("vuelve a la mano ${name(id)}"); pass(700); hand += id }
        if (rnd.nextInt(6) == 0 && table.isNotEmpty()) { inspected = table.random(rnd); pass(1000); inspected = null }
        if (hand.isNotEmpty() && rnd.nextInt(3) == 0) { open = true; pass(rnd.nextLong(800, 3000)); open = false }
        pass(500)
    }
}

fun main(args: Array<String>) {
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    val index = db.nameIndex(GameLanguage.ES_ES)
    val games = args[0].toInt(); val art = args[1] == "dibujos"; val ms = args.getOrElse(2) { "700" }.toLong(); val seed = args.getOrElse(3) { "1" }.toInt(); val detail = args.any { it == "x" }; var checks = 0; var bad = 0; var off = 0
    var drawn = 0; var missed = 0; var extra = 0; var perfect = 0
    for (g in 0 until games) {
        val b = Bench(db, index, Random(seed * 1000 + g), art, ms, detail, args.any { it == "baraja" })
        val (d, m, e) = b.run()
        drawn += d; missed += m; extra += e; checks += b.totalChecks; bad += b.totalBad; off += b.totalOff
        if (m + e == 0) perfect++ else if (detail) { println("== partida $g"); b.notes.forEach(::println); b.events.forEach { println("   MAL $it") } }
    }
    println("${args[1]} ${ms} ms: robos $drawn, sin contar $missed (${"%.1f".format(100.0 * missed / drawn)} %), de más $extra (${"%.1f".format(100.0 * extra / drawn)} %), partidas perfectas $perfect/$games; total del mazo clavado al acabar el turno ${checks - bad}/$checks (media de error ${"%.2f".format(off.toDouble() / checks)})")
}
