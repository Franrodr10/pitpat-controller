import com.tabernatracker.app.ocr.*
import java.io.File
import javax.imageio.ImageIO
import kotlin.random.Random

/** Mano cerrada, desplegada, mesa y carta robada en pantallas de varias formas. */
fun main(args: Array<String>) {
    System.load(File("out/x64/libhsocr.so").absolutePath)
    val pictures = HandSim.files.mapIndexed { i, f -> ArtFinder.learn(i, argb(ImageIO.read(f))) }
    val real = argb(ImageIO.read(File("/home/claude/data/real/movil_mano.jpg")))
    HandReader().look(real, pictures, 5, 1)!!.let { l -> println("real: mano ${l.hand.filter { it.sure }.map { HandSim.names[it.dbfId] }} mesa ${l.board.map { HandSim.names[it] }} robada ${l.popup.map { HandSim.names[it] }} abierta ${l.open}") }
    val many = args.getOrElse(0) { "12" }.toInt(); val k = args.getOrElse(1) { "1" }.toFloat()
    for ((W, H) in listOf(1280 to 720, 1600 to 720, 2000 to 900, 1890 to 810)) {
        val rnd = Random(W); val reader = HandReader(); var t = 0L; var frames = 0
        val good = IntArray(4); val all = IntArray(4); val extra = IntArray(4)
        fun count(k: Int, want: List<Int>, seen: List<Int>) { val a = want.groupingBy { it }.eachCount(); val b = seen.groupingBy { it }.eachCount(); all[k] += want.size; for ((i, n) in a) good[k] += minOf(n, b[i] ?: 0); for ((i, n) in b) extra[k] += maxOf(0, n - (a[i] ?: 0)) }
        repeat(many) { round ->
            val deck = pictures.indices.shuffled(rnd).take(22); val mine = pictures.filter { it.id in deck }
            val hand = List(rnd.nextInt(2, 9)) { deck.random(rnd) }; val table = deck.shuffled(rnd).take(rnd.nextInt(0, 6)); val sim = HandSim(W, H, rnd)
            for (mode in 0..2) { // 0 cerrada, 1 desplegada, 2 robando
                var im = sim.board(); val g = im.createGraphics(); g.color = java.awt.Color(196, 170, 120); g.fillRect((W / 2 - .7f * H).toInt(), (.2f * H).toInt(), (1.35f * H).toInt(), (.56f * H).toInt()); g.dispose()
                table.forEachIndexed { i, id -> sim.minion(im, id, (i - (table.size - 1) / 2f) * 0.21f, 0.61f) }
                val fresh = deck.first { it !in hand && it !in table }
                if (mode == 1) sim.open(im, hand, 0.30f * k) else sim.draw(im, hand)
                if (mode == 2) sim.big(im, fresh, 0.55f, 0.49f, 0.43f * k)
                val a = argb(sim.finish(im)); val s = System.nanoTime()
                val l = reader.look(a, mine, hand.size, round * 10_000L + mode * 3_000L)!!; t += System.nanoTime() - s; frames++
                if (round == 1 && args.size > 2) ImageIO.write(im, "png", File("/tmp/pant$mode.png"))
                if (round == 1 && args.size > 2) println(reader.describe())
                val h = l.hand.filter { it.sure }.map { it.dbfId }
                if (mode == 1) count(1, hand, if (l.open) h else emptyList()) else count(0, hand, if (l.open) emptyList() else h)
                if (mode == 0) count(2, table, l.board)
                if (mode == 2) count(3, listOf(fresh), l.popup) else count(3, emptyList(), l.popup)
            }
        }
        println("$W×$H: " + listOf("cerrada", "abierta", "mesa", "robada").mapIndexed { i, n -> "$n ${good[i]}/${all[i]} (+${extra[i]})" }.joinToString(", ") + "  ${t / frames / 1_000_000} ms   ${reader.describe()}")
    }
}
