import android.graphics.Canvas
import com.tabernatracker.app.*
import com.tabernatracker.app.core.*
import java.awt.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Mantener pulsada una carta con azar: que se detecte, que no salte con lo que no debe y cómo se ve. */
fun main() {
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    val dir = File("out/focusdata"); dir.deleteRecursively()
    var now = 1_800_000_000_000L; var bad = 0
    fun check(what: String, ok: Boolean) { println((if (ok) "bien  " else "MAL   ") + what); if (!ok) bad++ }
    val hub = Hub(dir, "http://localhost:1") { now }; hub.loadCards(db); hub.capture.active = true
    fun en(n: String) = db.cards.last { it.names[2] == n && it.set in PoolCalculator.STANDARD }
    val maze = en("Maze Guide"); val raven = en("Raven Idol"); val companion = db.cards.last { it.names[2] == "Animal Companion" }
    val vanilla = db.cards.first { it.set in PoolCalculator.STANDARD && it.classes == setOf(HsClass.HUNTER) && PoolParser.parse(it).isEmpty() }
    val fill = db.cards.filter { it.set in PoolCalculator.STANDARD && it.classes == setOf(HsClass.HUNTER) && it.rarity != Rarity.LEGENDARY && it != vanilla && PoolParser.parse(it).isEmpty() }.distinctBy { it.names[2] }.take(11)
    val cards = LinkedHashMap<Int, Int>(); for (c in listOf(maze, companion, vanilla, en("Tracking")) + fill) cards[c.dbfId] = 2
    hub.importDecks("### Bestias\n" + DeckCode.encode(DeckDefinition(listOf(31), GameFormat.STANDARD, cards)))
    fun l(t: String, x: Float, y: Float, h: Float = .03f) = OcrLine(t, x - .05f, y - h / 2, x + .05f, y + h / 2)
    fun feed(vararg a: OcrLine, times: Int = 1) = repeat(times) { hub.onFrame(OcrFrame(now, a.toList(), 2.22f)); now += 500 }
    fun n(c: Card) = c.names[0]
    feed(l("MAGO", .315f, .71f, .02f), l("CAZADOR", .69f, .71f, .02f))
    val hand = listOf(maze, companion, vanilla)
    val row = hand.mapIndexed { i, c -> l(n(c), .27f + .18f * i, .54f) }.toTypedArray()
    feed(l("Mano inicial", .5f, .125f), l("Confirmar", .5f, .87f), *row, times = 3)
    check("en el mulligan no salta", hub.overlay().focus == null)
    feed(*row, times = 3); feed(times = 2); feed(l("Tu turno", .5f, .5f, .06f)); val turn = l("LISTO", .8f, .49f, .02f)
    feed(turn, times = 8)
    check("sin pulsar nada no hay lista", hub.overlay().focus == null)
    // Robar una carta con azar no abre la lista
    feed(l(n(en("Tracking")), .755f, .63f), turn, times = 3)
    check("al robar no salta", hub.overlay().focus == null)
    feed(turn, times = 8)
    val inHand = hand.mapIndexed { i, c -> l(n(c), .35f + .1f * i, .9f) }.toTypedArray()
    feed(*inHand, turn, times = 2)
    check("con la mano abierta tampoco", hub.overlay().focus == null)
    feed(l(n(maze), .42f, .6f), *inHand.drop(1).toTypedArray(), turn)
    val f = hub.overlay().focus
    check("al mantener pulsada ${n(maze)} salen sus opciones", f?.dbfId == maze.dbfId && f.groups.single().count > 50)
    println("      ${f?.groups?.map { "${it.title}: ${it.detail}, ${it.count}, ${FocusBuilder.percent(it.uniform ?: 0.0)}. ${it.summary}" }}")
    check("las opciones cuestan 2 y son esbirros", f!!.groups[0].rows.all { it.cost == 2 && db.byDbfId(it.dbfId)!!.type == CardType.MINION })
    check("las probabilidades suman 1", Math.abs(f.groups[0].count * f.groups[0].uniform!! - 1) < 1e-6)
    feed(l(n(vanilla), .5f, .6f), turn, times = 3)
    check("una carta sin azar no la quita ni la cambia", hub.overlay().focus?.dbfId == maze.dbfId)
    feed(l(n(companion), .5f, .6f), l("Huffer", .7f, .6f), l("Provocar", .7f, .4f), turn, times = 1)
    val c = hub.overlay().focus
    check("Compañero animal: tres opciones del 33 %", c?.dbfId?.let { db.byDbfId(it)?.names?.get(2) } == "Animal Companion" && c.groups[0].count == 3 && FocusBuilder.percent(c.groups[0].uniform!!) == "33\u00a0%")
    println("      " + c?.groups?.get(0)?.rows?.map { "${it.name} ${it.stats} ${it.text}" })
    feed(turn, times = 10); check("a los 5 s sigue", hub.overlay().focus != null)
    feed(turn, times = 6); check("a los 8 s se va sola", hub.overlay().focus == null)
    // Turno del rival: lo que juega él no abre nada
    feed(l("ESPERANDO", .8f, .49f, .02f), times = 3)
    feed(l(n(raven), .265f, .53f), l("ESPERANDO", .8f, .49f, .02f), times = 3)
    check("lo que juega el rival no salta solo", hub.overlay().focus == null)
    check("pero al tocarlo en Rival, sí", hub.openFocus(raven.dbfId, rival = true) && hub.overlay().focus!!.pinned && hub.overlay().focus!!.groups.size == 2)
    now += 60_000; check("abierta a mano no se cierra", hub.overlay().focus != null)
    hub.closeFocus(); check("se cierra con la ✕", hub.overlay().focus == null)
    check("Rastreo: entre lo que queda en el mazo", hub.openFocus(en("Tracking").dbfId) && hub.overlay().focus!!.groups[0].let { g -> g.rows.all { it.dbfId in cards } && g.count in 10..15 })
    check("una carta normal no abre lista", !hub.openFocus(vanilla.dbfId))
    // Elegir en pantalla manda sobre la lista
    hub.closeFocus(); feed(l("Tu turno", .5f, .5f, .06f)); feed(turn, times = 7); feed(l(n(maze), .42f, .6f), turn)
    check("vuelve a salir", hub.overlay().focus != null)
    feed(l("Elige una", .5f, .15f), l(n(fill[0]), .3f, .54f), l(n(fill[1]), .5f, .54f), l(n(fill[2]), .7f, .54f), turn, times = 2)
    check("al elegir entre tres cartas se aparta", hub.overlay().focus == null)
    // El dibujo
    val d = 2.75f; val shots = ArrayList<BufferedImage>()
    fun art(re: OverlayRenderer) { re.art = { cv, id, r -> val rnd = java.util.Random(id.hashCode().toLong()); for (i in 0 until 24) { val p = android.graphics.Paint(0); p.color = ((i * 9) shl 24) or Color.HSBtoRGB(rnd.nextInt(1000) / 9000f + (id.hashCode() and 255) / 255f, .6f, .55f + .02f * (i % 7)).and(0xFFFFFF); val w = (r.right - r.left) / 24f; cv.drawRect(r.left + i * w, r.top, r.left + (i + 1) * w + 1, r.bottom, p) }; true } }
    fun shot(w: Float, scale: Float = 1f, scroll: Float = 0f) { val W = (w * d).toInt(); val H = (360 * d).toInt(); val im = BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB); val re = OverlayRenderer(d); re.scale = scale; art(re); val t = System.nanoTime()
        re.draw(Canvas(im), W.toFloat(), H.toFloat(), hub.overlay(), Tab.DECK, scroll, .92f); val a = System.nanoTime(); re.draw(Canvas(im), W.toFloat(), H.toFloat(), hub.overlay(), Tab.DECK, scroll, .92f); println("      pintar: ${(a - t) / 1_000_000} ms, luego ${(System.nanoTime() - a) / 1_000_000} ms; alto ${re.contentHeight.toInt()}")
        check("tocar una opción la abre", (0 until H step 9).any { re.targetAt(W / 3f, it.toFloat()) is Target.Card } && re.targetAt(W - 20f, 46 * d * scale) is Target.CloseFocus); shots += im }
    hub.openFocus(maze.dbfId); shot(150f); shot(116f, .9f, 300f); hub.openFocus(companion.dbfId); shot(150f); hub.openFocus(en("Tracking").dbfId); shot(150f)
    val chef = db.cards.first { it.names[0] == "Chef rencorosa" }; check("Chef rencorosa: coste 2 y coste 6, con Provocar", hub.openFocus(chef.dbfId) && hub.overlay().focus!!.groups.let { g -> g.size == 2 && g[0].rows.all { it.cost == 2 && "TAUNT" in db.byDbfId(it.dbfId)!!.mechanics } && g[1].rows.all { it.cost == 6 && "TAUNT" in db.byDbfId(it.dbfId)!!.mechanics } }); shot(150f)
    println("      " + hub.overlay().focus!!.groups.map { "${it.title}: ${it.detail}: ${it.count}, ${FocusBuilder.percent(it.uniform!!)}" })
    val star = db.cards.last { it.names[2] == "Astromancer" }; check("Astromante: se elige el coste", hub.openFocus(star.dbfId) && hub.overlay().focus!!.cost == 3); hub.stepFocusCost(1); hub.stepFocusCost(1); check("con + pasa a 5", hub.overlay().focus!!.groups[0].rows.all { it.cost == 5 }); shot(150f)
    val leyline = db.byId("MEND_502")!!; hub.closeFocus(); feed(l("Tu turno", .5f, .5f, .06f)); feed(turn, times = 8); val held = arrayOf(l(leyline.names[0], .5f, .6f), l("Invoca un esbirro aleatorio de", .5f, .68f), l("coste 8.", .5f, .71f)); feed(*held, turn, times = 9)
    check("una carta que mejora: se lee el coste de ahora (${hub.overlay().focus?.cost})", hub.overlay().focus?.cost == 8); hub.closeFocus()
    val wat = listOf(PickRow(chef.dbfId, "Chef rencorosa", 3, null, "Pone que cuesta 2 y cuesta 3", true, "¡Esta!"), PickRow(1, "Trilero zorrero", 2, null, "De verdad: 2 de coste · 3/2 · sin tipo", false, ""), PickRow(2, "Estegodón Espinazo Helado", 4, null, "De verdad: 4 de coste · 3/4 · bestia y elemental", false, ""))
    fun pick(w: Float) { val o = hub.overlay(); val m = OverlayModel(true, o.status, o.deckName, o.deckKnown, o.turn, o.left, o.total, o.wentFirst, o.opponentClass, o.deck, o.extra, o.opponent, null, "", emptyList(), null, emptyList(), "", o.session, null, null, o.clock, wat, "Watpez: la sospechosa", "Elige esa y el Watpez gana +1/+1.", emptyList(), emptyList(), null, null); val W = (w * d).toInt(); val H = (360 * d).toInt(); val im = BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB); OverlayRenderer(d).draw(Canvas(im), W.toFloat(), H.toFloat(), m, Tab.DECK, 0f, .92f); shots += im }
    pick(150f); pick(116f)
    val im = BufferedImage(310 * 4 / 3, 470 * 4 / 3, BufferedImage.TYPE_INT_ARGB).also { OverlayRenderer(d * .75f).drawCard(Canvas(it), it.width.toFloat(), it.height.toFloat(), maze, GameLanguage.ES_ES, true) }; shots += im
    val total = shots.sumOf { it.width + 30 } + 30; val out = BufferedImage(total, shots[0].height + 60, BufferedImage.TYPE_INT_RGB); val g = out.createGraphics()
    g.paint = GradientPaint(0f, 0f, Color(92, 66, 40), total.toFloat(), 900f, Color(150, 112, 70)); g.fillRect(0, 0, total, out.height); var x = 30; for (s in shots) { g.drawImage(s, x, 30, null); x += s.width + 30 }
    ImageIO.write(out, "png", File("out/focus.png")); println(if (bad == 0) "TODO BIEN" else "$bad FALLOS"); if (bad > 0) System.exit(1)
}
