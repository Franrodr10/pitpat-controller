import com.tabernatracker.app.ocr.*
import javax.imageio.ImageIO
fun main() {
    val f = ArtFinder::class.java.getDeclaredMethod("detail", FloatArray::class.java, Int::class.java).apply { isAccessible = true }
    HandSim.files.mapIndexed { i, x -> val p = ArtFinder.learn(i, argb(ImageIO.read(x))); val s = CardPicture::class.java.getDeclaredField("small").apply { isAccessible = true }.get(p)
        HandSim.names[i] to (0..3).map { f.invoke(ArtFinder, s, it) as Float } }.sortedBy { it.second[0] }.forEach { println("%-14s %s".format(it.first, it.second.joinToString { v -> "%.2f".format(v) })) }
}
