import com.tabernatracker.app.ocr.*
import java.io.File
import javax.imageio.ImageIO

fun main() {
    System.load(File("out/x64/libhsocr.so").absolutePath)
    val pictures = HandSim.files.mapIndexed { i, f -> ArtFinder.learn(i, argb(ImageIO.read(f))) }
    val real = argb(ImageIO.read(File("/home/claude/data/real/movil_mano.jpg")))
    for (cw in listOf(.26f, .28f, .30f, .32f, .34f, .36f)) {
        val t = System.nanoTime()
        val hits = ArtFinder.find(real, ArtArea(-.65f, .22f, .65f, .78f), cw, pictures, 0, 0, floatArrayOf(.9f, .8f, .7f, .55f))
        println("ancho $cw  ${(System.nanoTime() - t) / 1_000_000} ms: " + hits.joinToString { "${HandSim.names[it.id]} (%.2f, %.2f) %.2f/${it.bands}".format(it.x, it.y, it.score) })
    }
}
