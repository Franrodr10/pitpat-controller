import com.tabernatracker.app.core.*
import com.tabernatracker.app.ocr.*
import java.io.File
import javax.imageio.ImageIO
import kotlin.random.Random

/** Una partida con imágenes: se roba a Dirdra, se juega, entran 8 cartas en el mazo y los porcentajes cambian; luego sale un tripulante. */
fun main() {
    System.load(File("out/x64/libhsocr.so").absolutePath)
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    val dir = File("out/mazo").apply { deleteRecursively(); mkdirs() }
    var now = 1_000_000L
    val hub = Hub(dir, "http://127.0.0.1:9", "http://127.0.0.1:9") { now }
    hub.loadCards(db)
    val all = HandSim.names
    fun ix(id: String) = all.indexOf(id)
    val deckIds = listOf("GDB_117") + all.filter { it !in listOf("GDB_117", "GDB_471t2") && db.byId(it) != null && !it.startsWith("GVG") }.take(14)
    val counts = deckIds.mapIndexed { i, id -> db.byId(id)!!.dbfId to if (i == 0) 1 else 2 }.toMap()
    hub.importDecks(DeckCode.encode(DeckDefinition(listOf(HsClass.DEMONHUNTER.defaultHeroDbfId!!), GameFormat.STANDARD, counts)))
    val deck = hub.decks.single(); hub.chooseDeck(deck.id)
    println("mazo de ${deck.cards.values.sum()} cartas")
    val pictures = HashMap<Int, CardPicture>()
    fun pics() = hub.picturesWanted().mapNotNull { c -> if (ix(c.id) < 0) null else pictures.getOrPut(c.dbfId) { ArtFinder.learn(c.dbfId, argb(ImageIO.read(HandSim.files[ix(c.id)]))) } }
    val reader = HandReader(); val sim = HandSim(1600, 720, Random(3))
    fun line(t: String, x: Float, y: Float, w: Float = .09f, h: Float = .05f) = OcrLine(t, x - w / 2, y - h / 2, x + w / 2, y + h / 2)
    fun text(vararg l: OcrLine, times: Int = 2) = repeat(times) { now += 500; hub.onFrame(OcrFrame(now, l.toList(), 2.22f)) }
    var hand = deckIds.drop(1).take(3).toMutableList(); val table = ArrayList<String>()
    fun see(ms: Int, popup: String? = null) { repeat(ms / 300) { now += 300
        val im = sim.board(); val g = im.createGraphics(); g.color = java.awt.Color(196, 170, 120); g.fillRect(296, 144, 972, 403); g.dispose()
        table.forEachIndexed { i, id -> sim.minion(im, ix(id), (i - (table.size - 1) / 2f) * .21f, .61f) }
        sim.draw(im, hand.map { ix(it) }); popup?.let { sim.big(im, ix(it), .55f, .49f, .43f) }
        reader.look(argb(sim.finish(im)), pics(), hub.expectedInHand, now)?.let { hub.onArt(it) } } }
    var bad = 0
    fun check(what: String, ok: Boolean) { println((if (ok) "bien  " else "MAL   ") + what); if (!ok) bad++ }
    fun show(t: String) { val m = hub.overlay(); println("$t: quedan ${m.left} (${m.deck.sumOf { it.count }} de la lista + ${m.added.sumOf { it.count }})  " + (m.deck.filter { it.count > 0 }.takeLast(2) + m.added.take(2)).joinToString { "${it.name} ×${it.count} %.1f%%".format(100 * (it.chance ?: 0.0)) }) }
    fun total() = hub.overlay().let { m -> m.left to (m.deck + m.added).sumOf { it.chance ?: 0.0 } }

    text(line("Cazador de demonios", .75f, .72f), line("Mago", .25f, .72f))
    val names = hand.map { db.byId(it)!!.names[0] }
    text(line("Confirmar", .5f, .86f), *names.mapIndexed { i, n -> line(n, .3f + i * .2f, .545f) }.toTypedArray(), times = 3)
    text(*names.mapIndexed { i, n -> line(n, .3f + i * .2f, .545f) }.toTypedArray(), times = 3)
    text(line("Tu turno", .5f, .5f, .25f, .1f), times = 1); text(line("FIN DE TURNO", .81f, .5f, .07f, .03f))
    see(3000); show("al empezar"); check("se descuentan las 3 de la mano inicial", hub.overlay().left == counts.values.sum() - 3)
    val start = hub.overlay().left
    see(900, popup = "GDB_117"); hand += "GDB_117"; see(1500)
    show("robada Dirdra"); check("se descuenta", hub.overlay().left == start - 1)
    val before = hub.overlay().deck.first { it.count == 2 }
    hand.remove("GDB_117"); table += "GDB_117"; see(2400)
    show("jugada Dirdra"); val after = hub.overlay().deck.first { it.dbfId == before.dbfId }
    check("entran 8: ${start - 1} → ${hub.overlay().left}", hub.overlay().left == start + 7)
    check("${before.name}: %.1f %% → %.1f %%".format(100 * before.chance!!, 100 * after.chance!!), kotlin.math.abs(after.chance!! - 2.0 / (start + 7)) < 1e-9)
    check("los porcentajes suman 100", kotlin.math.abs(total().second - 1) < 1e-9)
    see(900, popup = "GDB_471t2"); hand += "GDB_471t2"; see(1500)
    show("robado un tripulante"); check("se resta de los añadidos: quedan ${hub.overlay().added.sumOf { it.count }}", hub.overlay().left == start + 6 && hub.overlay().added.sumOf { it.count } == 7)
    hub.adjustDeck(1); hub.adjustDeck(1); check("ajuste a mano +2", hub.overlay().left == start + 8); hub.adjustDeck(-1); hub.adjustDeck(-1); hub.adjustDeck(-1)
    check("y −3", hub.overlay().left == start + 5)
    println(if (bad == 0) "TODO BIEN" else "$bad MAL")
}
