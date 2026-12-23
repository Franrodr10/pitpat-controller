import com.tabernatracker.app.core.*
import com.tabernatracker.app.ocr.*
import java.io.File
import java.util.Random

/** Con imágenes simuladas y el lector real: al mantener pulsada una carta con azar sale su lista, y con una normal no. */
fun main(args: Array<String>) {
    Thread.setDefaultUncaughtExceptionHandler { _, e -> e.printStackTrace(); Runtime.getRuntime().halt(1) }
    System.load(File("out/x64/libhsocr.so").absolutePath)
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    val reader = TextReader(File("assets/ocr/det.onnx").readBytes(), File("assets/ocr/rec.onnx").readBytes(), File("assets/ocr/dict.txt").readLines(), 2)
    val rnd = Random(5); val sim = Sim(args[0], 5); val aspect = W.toFloat() / H
    val calc = PoolCalculator(db); val std = db.cards.filter { it.set in PoolCalculator.STANDARD && it.classes == setOf(HsClass.DRUID) || it.set in PoolCalculator.STANDARD && it.isNeutral }.distinctBy { it.names[0] }
    val random = std.filter { c -> calc.results(c.dbfId, HsClass.DRUID, false, PoolCalculator.STANDARD, emptyMap()).isNotEmpty() }.shuffled(rnd).take(40)
    val plain = std.filter { calc.pools(it.dbfId).isEmpty() }.shuffled(rnd)
    var now = 1_800_000_000_000L; var hits = 0; var first = 0; var wrong = 0; var false_ = 0
    // El texto de la carta, partido en líneas como en el juego
    fun body(c: Card, x: Float, y: Float): List<T> { val lines = ArrayList<String>(); var l = ""; for (w in c.text.split(' ')) { if ((l + w).length > 22) { lines += l.trim(); l = "" }; l += "$w " }; lines += l.trim(); return lines.filter { it.isNotEmpty() }.take(4).mapIndexed { i, t -> T(t, x, y + .06f + i * .034f, .026f) } }
    for ((n, held) in random.withIndex()) {
        val dir = File("out/holddata"); dir.deleteRecursively(); val hub = Hub(dir, "http://localhost:1") { now }; hub.loadCards(db)
        fun feed(vararg t: T) { val im = sim.frame(t.toList()); val px = IntArray(W * H); im.getRGB(0, 0, W, H, px, 0, W); hub.onFrame(OcrFrame(now, reader.read(ArgbImage(px, W, H)), aspect)); now += 500 }
        fun fast(vararg l: OcrLine, times: Int = 1) = repeat(times) { hub.onFrame(OcrFrame(now, l.toList(), aspect)); now += 500 }
        fun l(t: String, x: Float, y: Float, h: Float = .03f) = OcrLine(t, x - .05f, y - h / 2, x + .05f, y + h / 2)
        val turn = l("LISTO", .8f, .49f, .02f); val other = plain.drop(n * 4).take(3)
        fast(l("MAGO", .315f, .71f, .02f), l("DRUIDA", .69f, .71f, .02f)); val row = (listOf(held) + other).mapIndexed { i, c -> l(c.names[0], .27f + .15f * i, .54f) }.toTypedArray()
        fast(l("Mano inicial", .5f, .125f), l("Confirmar", .5f, .87f), *row, times = 3); fast(*row, times = 3); fast(times = 2); fast(l("Tu turno", .5f, .5f, .06f)); fast(turn, times = 7)
        val x = .3f + rnd.nextFloat() * .4f; val y = .5f + rnd.nextFloat() * .16f
        val hand = other.mapIndexed { i, c -> T(c.names[0], .33f + .16f * i, .9f, .026f, .3f) }.toTypedArray(); val button = T("LISTO", .8f, .49f, .022f)
        fun hold(c: Card) = feed(T(c.names[0], x, y, .034f, .25f), *body(c, x, y).toTypedArray(), *hand, button)
        // Primero, una sin azar
        hold(other[0]); hold(other[0]); if (hub.overlay().focus != null) { false_++; println("  salta con ${other[0].names[0]}") }
        hold(held); val one = hub.overlay().focus?.dbfId; if (one == null) hold(held)
        val got = hub.overlay().focus?.dbfId
        if (db.name(got ?: 0, GameLanguage.ES_ES) == held.names[0]) { hits++; if (one != null) first++ } else { if (got != null) wrong++; println("  ${held.names[0]} → ${got?.let { db.name(it, GameLanguage.ES_ES) }} leído: ${hub.capture.lines} ${hub.phase}") }
    }
    println("detectadas $hits de ${random.size} ($first a la primera captura), equivocadas $wrong, sin venir a cuento $false_")
}
