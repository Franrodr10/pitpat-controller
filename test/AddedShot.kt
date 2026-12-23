import android.graphics.Canvas
import com.tabernatracker.app.*
import com.tabernatracker.app.core.*
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** La ventana antes y después de meter cartas en el mazo. */
fun main() {
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    var now = 1_800_000_000_000L
    val dir = File("out/addshot").apply { deleteRecursively() }
    val hub = Hub(dir, "http://localhost:1") { now }; hub.loadCards(db); hub.capture.active = true
    val list = listOf("GDB_117") + db.cards.filter { it.set in PoolCalculator.STANDARD && HsClass.DEMONHUNTER in it.classes }.distinctBy { it.names[0] }.take(12).map { it.id }
    val cards = list.mapIndexed { i, id -> db.byId(id)!!.dbfId to if (i == 0) 1 else 2 }.toMap()
    hub.importDecks("### Tripulación\n" + DeckCode.encode(DeckDefinition(listOf(HsClass.DEMONHUNTER.defaultHeroDbfId!!), GameFormat.STANDARD, cards)))
    hub.chooseDeck(hub.decks.single().id)
    fun l(t: String, x: Float, y: Float) = OcrLine(t, x - .05f, y - .02f, x + .05f, y + .02f)
    fun feed(vararg a: OcrLine, times: Int = 2) = repeat(times) { hub.onFrame(OcrFrame(now, a.toList(), 2.22f)); now += 500 }
    feed(l("Cazador de demonios", .75f, .72f), l("Mago", .25f, .72f))
    val hand = list.drop(1).take(3).map { l(db.byId(it)!!.names[0], .3f + list.indexOf(it) * .15f, .545f) }.toTypedArray()
    feed(l("Confirmar", .5f, .86f), *hand, times = 3); feed(*hand, times = 3); feed(l("Tu turno", .5f, .5f)); feed(l("FIN DE TURNO", .81f, .5f), times = 3)
    val out = BufferedImage(3 * 420, 1000, BufferedImage.TYPE_INT_RGB); val g = out.createGraphics(); g.color = Color(70, 60, 50); g.fillRect(0, 0, out.width, out.height)
    var x = 0
    fun shot(scroll: Float) { val w = 158 * 2.5f; val h = 380 * 2.5f; val im = BufferedImage(w.toInt(), h.toInt(), BufferedImage.TYPE_INT_ARGB); val r = OverlayRenderer(2.5f); r.showOdds = true
        r.draw(Canvas(im), w, h, hub.overlay(), Tab.DECK, scroll, .95f); val max = (r.contentHeight - r.bodyHeight).coerceAtLeast(0f); if (scroll > max) r.draw(Canvas(im), w, h, hub.overlay(), Tab.DECK, max, .95f); g.drawImage(im, x + 10, 20, null); x += 420 }
    shot(0f)
    hub.tracker.onGameEvent(GameEvent.FriendlyCardPlayed(listOf(db.byId("GDB_117")!!.dbfId)), db)
    hub.tracker.onGameEvent(GameEvent.FriendlyCardPlayed(listOf(db.byId("TOY_806")!!.dbfId)), db)
    shot(0f); shot(9999f)
    ImageIO.write(out, "png", File("out/added.png"))
}
