import com.tabernatracker.app.core.*
import com.tabernatracker.app.ocr.*
import java.awt.*
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.File
import java.util.Random
import javax.imageio.ImageIO

val W = (System.getenv("SW") ?: "2400").toInt(); val H = (System.getenv("SH") ?: "1080").toInt()
class T(val text: String, val x: Float, val y: Float, val h: Float, val curve: Float = 0f, val boxed: Boolean = false)

/** Pantallas simuladas de una partida en español, con las posiciones medidas en un móvil 20:9. */
class Sim(val fontFile: String, seed: Long) {
    val rnd = Random(seed)
    val base = Font.createFont(Font.TRUETYPE_FONT, File(fontFile))
    fun frame(texts: List<T>): BufferedImage {
        val im = BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB)
        val g = im.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.paint = GradientPaint(0f, 0f, Color(92, 66, 40), W.toFloat(), H.toFloat(), Color(150, 112, 70)); g.fillRect(0, 0, W, H)
        repeat(140) { g.color = Color(60 + rnd.nextInt(150), 50 + rnd.nextInt(110), 30 + rnd.nextInt(90), 90); val s = 20 + rnd.nextInt(160); g.fillOval(rnd.nextInt(W), rnd.nextInt(H), s, s / 2 + 8) }
        for (t in texts) {
            val px = t.h * H
            val font = base.deriveFont(px * 0.86f)
            val fm = g.getFontMetrics(font)
            val total = fm.stringWidth(t.text)
            var x = t.x * W - total / 2f
            val cy = t.y * H + fm.ascent * 0.36f
            if (t.boxed) { g.color = Color(70, 60, 58); g.fillRoundRect((x - 14).toInt(), (t.y * H - px * 0.8f).toInt(), total + 28, (px * 1.6f).toInt(), 20, 20) }
            for (c in t.text) {
                val w = fm.charWidth(c)
                val u = (x + w / 2f - t.x * W) / (total / 2f + 1)
                val old = g.transform
                g.translate((x + w / 2f).toDouble(), (cy + t.curve * px * (u * u - 0.5f)).toDouble()); g.rotate(Math.atan2((2 * t.curve * px * u).toDouble(), (total / 2f + 1).toDouble()))
                val shape = font.createGlyphVector(g.fontRenderContext, c.toString()).getOutline(-w / 2f, 0f)
                g.color = Color.BLACK; g.stroke = BasicStroke(px * 0.16f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(shape)
                g.color = Color(255, 252, 240); g.fill(shape)
                g.transform = old; x += w
            }
        }
        g.dispose(); return im
    }
}

fun main(args: Array<String>) {
    Thread.setDefaultUncaughtExceptionHandler { _, e -> e.printStackTrace(); Runtime.getRuntime().halt(1) }
    System.load(File("out/x64/libhsocr.so").absolutePath)
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    val dir = File("out/simdata"); dir.deleteRecursively()
    var now = 1_800_000_000_000L
    val site = FakeSite(File("/home/claude/gh/koloda/tests/fixtures"), db)
    val hub = Hub(dir, "http://localhost:8199", "http://localhost:8199") { now }; hub.retryPause = 5; hub.onNetwork = { it() }
    hub.loadCards(db); hub.community.refreshArena(db, true)
    val reader = TextReader(File("assets/ocr/det.onnx").readBytes(), File("assets/ocr/rec.onnx").readBytes(), File("assets/ocr/dict.txt").readLines(), 2)
    // Mazo real construido con cartas vigentes de Pícaro
    val std = setOf("CORE", "EMERALD_DREAM", "THE_LOST_CITY", "TIME_TRAVEL", "CATACLYSM", "ESCAPEFROM_VIOLET_HOLD", "BE")
    val pool = db.cards.filter { it.set in std && it.classes == setOf(HsClass.ROGUE) }.distinctBy { it.names[0] }
    val r = Random(args.getOrElse(1) { "3" }.toLong())
    val picks = pool.shuffled(r).take(16)
    val cards = LinkedHashMap<Int, Int>()
    for (c in picks) if (cards.values.sum() < 30) cards[c.dbfId] = if (c.rarity == Rarity.LEGENDARY) 1 else 2
    val code = DeckCode.encode(DeckDefinition(listOf(930), GameFormat.STANDARD, cards))
    println("importados: " + hub.importDecks("### Pícaro de prueba\n# comentario\n$code\n").map { it.name + " " + it.cardCount })
    check(hub.importDecks(code).isEmpty())
    val names = picks.map { it.names[0] }
    val opp = db.cards.filter { it.set in std && it.classes == setOf(HsClass.PRIEST) }.distinctBy { it.names[0] }.shuffled(r).take(5).map { it.names[0] }
    println("mazo: $names\nrival: $opp")
    val sim = Sim(args.getOrElse(0) { "/home/claude/ocrtest/fonts/patua-one-latin-400-normal.ttf" }, 5)
    var n = 0; var ms = 0L
    File("out/frames").mkdirs()
    val log = ArrayList<String>()
    fun feed(vararg t: T, times: Int = 1, step: Long = 500) {
        repeat(times) {
            val im = sim.frame(t.toList())
            if (n < 400) ImageIO.write(im, "png", File("out/frames/%03d.png".format(n)))
            val px = im.getRGB(0, 0, W, H, null, 0, W)
            val t0 = System.nanoTime()
            val lines = reader.read(ArgbImage(px, W, H))
            ms += (System.nanoTime() - t0) / 1_000_000
            val notes = ArrayList<String>()
            val ev = hub.onFrame(OcrFrame(now, lines, W.toFloat() / H), notes)
            if (System.getenv("V") != null) println("%03d %s %s".format(n, lines.map { it.text }, if (ev.isEmpty()) "" else "=> $ev"))
            n++; now += step
        }
    }
    fun rowCard(name: String, x: Float) = arrayOf(T(name, x, .545f, .036f, -.25f), T("Grito de batalla: Descubre", x, .635f, .022f), T("una carta de otra clase.", x, .663f, .022f))
    fun drawn(name: String) = T(name, .755f, .635f, .042f, -.25f)
    fun entering(name: String) = T(name, .385f, .485f, .036f, -.25f)
    fun shown(name: String) = T(name, .265f, .535f, .03f, -.25f)
    val listo = T("LISTO", .8f, .49f, .022f, 0f, true); val esperando = T("ESPERANDO", .8f, .49f, .019f, 0f, true)
    val tuTurno = T("Tu turno", .49f, .5f, .06f)
    feed(T("Jugar", .5f, .4f, .04f), T("Colección", .5f, .6f, .04f), times = 2)
    feed(T("Valeera", .315f, .675f, .03f), T("SACERDOTE", .315f, .71f, .021f), T("Maiev", .695f, .675f, .03f), T("PÍCARO", .69f, .71f, .021f), times = 2)
    val h = names.take(3)
    val head = arrayOf(T("Mano inicial", .495f, .125f, .045f), T("¿Quieres cambiar alguna carta?", .495f, .18f, .026f), T("Confirmar", .495f, .875f, .032f, 0f, true), T("Tú juegas primero", .495f, .3f, .03f))
    feed(*head, *rowCard(h[0], .3f), *rowCard(h[1], .5f), *rowCard(h[2], .7f), times = 3)
    hub.overlay().let { o -> println("MULLIGAN: " + o.mulligan.map { "${it.name}(${it.cost}) ${it.advice} ${it.detail}" }); check(o.mulligan.size == 3) { "mulligan" } }
    // Se devuelve la segunda y llega names[5]
    feed(*rowCard(h[0], .3f), *rowCard(h[2], .7f), times = 1)
    feed(*rowCard(h[0], .3f), *rowCard(names[5], .5f), *rowCard(h[2], .7f), times = 3)
    feed(T("x", .7f, .96f, .02f), times = 2)
    feed(tuTurno); feed(drawn(names[6]), times = 1); feed(drawn(names[6]), listo, times = 2); feed(listo, times = 2)
    feed(esperando, times = 2)
    feed(entering(opp[0]), esperando); feed(shown(opp[0]), esperando, times = 3); feed(esperando, times = 4)
    feed(entering(opp[1]), esperando); feed(shown(opp[1]), esperando, times = 2); feed(esperando, times = 1)
    feed(tuTurno); feed(drawn(names[7]), listo, times = 2); feed(listo, times = 2)
    // Descubrir: la carta elegida no sale del mazo
    feed(T("Elige una", .495f, .125f, .04f), *rowCard(names[8], .27f), *rowCard(opp[2], .495f), *rowCard(names[9], .725f), listo, times = 2)
    println("DESCUBRIR: " + hub.choiceOnScreen.map { db.name(it.first(), GameLanguage.ES_ES) }); check(hub.choiceOnScreen.map { ids -> ids.any { db.name(it, GameLanguage.ES_ES) in listOf(names[8], opp[2], names[9]) } } == listOf(true, true, true))
    feed(drawn(opp[2]), listo, times = 2); feed(listo, times = 2)
    repeat(3) { i ->
        feed(esperando, times = 2); feed(shown(opp[3 + i % 2]), esperando, times = 2); feed(esperando, times = 2, step = 3000)
        feed(tuTurno); feed(drawn(names[9 + i]), listo, times = 2); feed(listo, times = 2, step = 9000)
    }
    val o = hub.overlay(); val s = hub.tracker.state!!
    println("\nMAZO ${o.deckName} ${o.left}/${o.total} turno ${o.turn} primero=${o.wentFirst} rival=${o.opponentClass}")
    println("robadas: " + s.drawHistory.map { db.name(it, GameLanguage.ES_ES) }); println("extra: " + o.extra.map { it.name }); println("rival: " + o.opponent.map { "${it.name}x${it.count}" })
    val expected = listOf(h[0], h[2], names[5], names[6], names[7], names[9], names[10], names[11]).sorted()
    check(s.drawHistory.map { db.name(it, GameLanguage.ES_ES) }.sorted() == expected) { "robos: esperado $expected" }
    check(o.deckName == "Pícaro de prueba" && o.opponentClass == HsClass.PRIEST && o.wentFirst == true)
    check(o.extra.map { it.name } == listOf(opp[2])) { "extra" }
    check(s.opponentCards.map { db.name(it, GameLanguage.ES_ES) } == listOf(opp[0], opp[1], opp[3], opp[4], opp[3])) { "rival" }
    check(s.turn == 5) { "turno ${s.turn}" }
    now += 60_000
    feed(T("x", .7f, .96f, .02f)); check(hub.watchingEnd)
    feed(T("¡Victoria!", .515f, .65f, .05f), times = 1)
    val m = hub.matches.single()
    println("GUARDADA: ${m.result} ${m.deckName} vs ${m.opponentClass} turnos=${m.turns} ofrecidas=${m.mulliganOffered.size} quedadas=${m.mulliganKept.map { db.name(it, GameLanguage.ES_ES) }}")
    check(m.result == MatchResult.WIN && m.mulliganOffered.size == 3 && m.mulliganKept.size == 3)
    // Arena: tres cartas grandes, con cabecera y sin ella; la colección no cuenta
    now += 200_000
    val ar = db.cards.takeLast(900).filter { it.isNeutral && it.rarity != Rarity.LEGENDARY }.shuffled(r).take(6).map { it.names[0] }
    feed(T("Elige una carta para tu mazo:", .5f, .12f, .04f), *rowCard(ar[0], .27f), *rowCard(ar[1], .47f), *rowCard(ar[2], .67f), times = 2)
    println("ARENA: " + hub.overlay().picks.map { "${it.name} ${it.rate}" }); check(hub.overlay().picks.map { it.name } == ar.take(3) && hub.overlay().picks.all { it.rate != null }) { "arena ${ar.take(3)}" }
    feed(*rowCard(ar[3], .27f), *rowCard(ar[4], .47f), *rowCard(ar[5], .67f), times = 2); check(hub.overlay().picks.map { it.name } == ar.drop(3)) { "arena sin cabecera ${ar.drop(3)}" }
    feed(T("Colección", .5f, .05f, .04f), *(0 until 8).map { T(db.cards[3000 + it * 7].names[0], .2f + it % 4 * .19f, if (it < 4) .42f else .82f, .03f, -.25f) }.toTypedArray(), times = 3); check(hub.overlay().picks.isEmpty()) { "colección" }
    // Persistencia
    val again = Hub(dir, "http://localhost:8199") { now }
    check(again.matches.single().toJson().toString() == m.toJson().toString()) { "historial" }
    check(again.decks.single().cards == cards)
    site.server.stop(0)
    println("OK · ${ms / n} ms por captura de media en este ordenador")
    System.exit(0)
}
