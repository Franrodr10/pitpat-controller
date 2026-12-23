import com.tabernatracker.app.core.*
import com.tabernatracker.app.ocr.*
import java.awt.*
import java.io.File
import java.util.Random

/** Partida entera hasta el Descubrir del Watpez, con el mismo recorrido que en el móvil: captura, lectura, cifras y ventana. */
fun main(args: Array<String>) {
    Thread.setDefaultUncaughtExceptionHandler { _, e -> e.printStackTrace(); Runtime.getRuntime().halt(1) }
    System.load(File("out/x64/libhsocr.so").absolutePath)
    val base = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    val reader = TextReader(File("assets/ocr/det.onnx").readBytes(), File("assets/ocr/rec.onnx").readBytes(), File("assets/ocr/dict.txt").readLines(), 2)
    val all = File("/home/claude/data/caras").list()!!.map { it.removeSuffix(".png") }.sorted(); val rnd = Random(args.getOrElse(1) { "11" }.toLong()); val (W, H) = 2400 to 1080; val aspect = W.toFloat() / H
    val header = Font.createFont(Font.TRUETYPE_FONT, File(args[0])).deriveFont(52f)
    var good = 0; var bad = 0; var quiet = 0; val n = 20
    repeat(n) { round ->
        var now = 1_800_000_000_000L; val ids = all.shuffled(rnd).take(3); val k = rnd.nextInt(3); val c = base.byId(ids[k])!!; val normal = round % 5 == 4; val noWatfin = round % 10 == 9
        val fake = Card(c.dbfId, c.id, c.cost + if (normal || noWatfin) 0 else 1, c.type, c.rarity, c.classes, c.set, c.names, c.discovers, c.secret, c.variable, c.attack, c.health, c.races, c.school, c.mechanics, c.runes, c.text, c.textEn)
        val db = base.copy(base.cards.map { if (it.dbfId == c.dbfId) fake else it }, base.heroes, base.version)
        val hub = Hub(File("out/watdata").also { it.deleteRecursively() }, "http://localhost:1") { now }; hub.loadCards(db)
        fun l(t: String, x: Float, y: Float, h: Float = .03f) = OcrLine(t, x - .05f, y - h / 2, x + .05f, y + h / 2)
        fun fast(vararg a: OcrLine, times: Int = 1) = repeat(times) { hub.onFrame(OcrFrame(now, a.toList(), aspect)); now += 500 }
        val first = if (noWatfin) "Arquera elfa" else "Watpez"
        fast(l("MAGO", .315f, .71f, .02f), l("PALADÍN", .69f, .71f, .02f)); val row = listOf(first, "Mercader de cristales", "Trilero zorrero").mapIndexed { i, t -> l(t, .27f + .15f * i, .54f) }.toTypedArray()
        fast(l("Mano inicial", .5f, .125f), l("Confirmar", .5f, .87f), *row, times = 3); fast(*row, times = 3); fast(times = 2); fast(l("Tu turno", .5f, .5f, .06f)); fast(l("LISTO", .8f, .49f, .02f), times = 6)
        val w = (.44f + rnd.nextFloat() * .12f) * H; val gap = .9f + rnd.nextFloat() * .25f
        var frames = 0; while (frames < 4 && hub.overlay().picks.none { it.best }) { frames++
            val im = Scene(W, H, rnd).draw(ids, w, gap, .5f); val g = im.createGraphics(); g.font = header; g.color = Color.BLACK; g.drawString("Elige una carta", W / 2 - 172, 152); g.color = Color.WHITE; g.drawString("Elige una carta", W / 2 - 175, 149)
            val px = IntArray(W * H); im.getRGB(0, 0, W, H, px, 0, W); val image = ArgbImage(px, W, H); val lines = reader.read(image); hub.onFrame(OcrFrame(now, lines, aspect)); now += 700
            hub.facesWanted()?.let { hub.onFaces(CardFaces.read(reader, image, lines, it)) } }
        val o = hub.overlay(); val best = o.picks.indexOfFirst { it.best }
        if (normal || noWatfin) { if (best < 0) quiet++ else { bad++; println("  de más: ${o.picks.map { it.detail }}") } } else if (best == k && o.picks[k].mark == "¡Esta!") good++ else { bad++; println("  MAL en ${c.names[0]}: ${o.picks.map { it.name + ": " + it.detail + " " + it.mark }} ${o.picksNote}") }
        if (round == 0 || normal && round < 5) println("  ${o.picksTitle} | ${o.picks.map { "${it.name}: ${it.detail} ${it.mark}" }} | ${o.picksNote} ($frames capturas)")
    }
    println("Watpez en partida: $good acertadas, $quiet sin nada que señalar, $bad mal, de $n"); if (bad > 0) System.exit(1)
}
