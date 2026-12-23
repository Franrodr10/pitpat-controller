import com.tabernatracker.app.ocr.*
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.random.Random

/** Para calibrar: notas de las cartas que están y de las que no, mirando cada banda por separado. */
fun main(args: Array<String>) {
    System.load(File("out/x64/libhsocr.so").absolutePath)
    val pictures = HandSim.files.mapIndexed { i, f -> ArtFinder.learn(i, argb(ImageIO.read(f))) }
    val area = ArtArea(0.24f, 0.84f, 0.92f, 1.03f); val rnd = Random(9)
    for (n in listOf(5, 7, 8, 9, 10)) for (band in 0 until 4) {
        val sim = HandSim(1600, 720, rnd); val good = ArrayList<Float>(); val bad = ArrayList<Float>()
        repeat(14) {
            val hand = pictures.indices.shuffled(rnd).take(n)
            val im = argb(sim.finish(sim.draw(sim.board(), hand, hand.indices.filter { rnd.nextBoolean() }.toSet())))
            val need = FloatArray(4) { if (it == band) 0.3f else 9f }
            for (p in pictures) { val s = ArtFinder.find(im, area, 0.168f, listOf(p), -33, 36, need).maxOfOrNull { it.score } ?: 0f; if (p.id in hand) good += s else bad += s }
        }
        good.sort(); bad.sortDescending()
        println("mano $n banda ${band + 1}: están: peor %.2f, 5%% %.2f, 20%% %.2f, media %.2f | no están: peores %.2f %.2f %.2f, 1%% %.2f".format(good[0], good[good.size / 20], good[good.size / 5], good.average(), bad[0], bad[1], bad[2], bad[bad.size / 100]))
    }
}
