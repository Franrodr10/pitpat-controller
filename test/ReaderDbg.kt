import com.tabernatracker.app.ocr.*
import java.io.File
import javax.imageio.ImageIO
fun main() {
    System.load(File("out/x64/libhsocr.so").absolutePath)
    val pictures = HandSim.files.mapIndexed { i, f -> ArtFinder.learn(i, argb(ImageIO.read(f))) }
    for (m in 0..2) {
        val im = argb(ImageIO.read(File("/tmp/pant$m.png")))
        println("== modo $m")
        println(" cerrada: " + ArtFinder.find(im, ArtArea(0.16f, 0.83f, 1.06f, 1.03f), 0.168f, pictures, -33, 36).joinToString { "${HandSim.names[it.id]}@%.2f,%.2f a${it.angle} %.2f/${it.bands}".format(it.x, it.y, it.score) })
        println(" abierta: " + ArtFinder.find(im, ArtArea(-0.78f, 0.60f, 0.78f, 1.0f), 0.30f, pictures, -9, 9).joinToString { "${HandSim.names[it.id]}@%.2f,%.2f a${it.angle} %.2f/${it.bands}".format(it.x, it.y, it.score) })
    }
}
/** Falsos en la mano cerrada con mesas y manos al azar: qué carta, dónde y con qué nota. */
object FalseScan { @JvmStatic fun main(a: Array<String>) {
    System.load(File("out/x64/libhsocr.so").absolutePath)
    val pictures = HandSim.files.mapIndexed { i, f -> ArtFinder.learn(i, argb(ImageIO.read(f))) }
    val rnd = kotlin.random.Random(77); val sim = HandSim(1600, 720, rnd)
    repeat(60) { val hand = List(rnd.nextInt(1, 10)) { pictures.indices.random(rnd) }; val open = rnd.nextInt(3) == 0
        val im = sim.board(); if (open) sim.open(im, hand) else sim.draw(im, hand); val px = argb(sim.finish(im))
        val hits = if (open) ArtFinder.find(px, ArtArea(-0.78f, 0.60f, 0.78f, 1.0f), 0.30f, pictures, -9, 9) else ArtFinder.find(px, ArtArea(0.16f, 0.83f, 1.06f, 1.03f), 0.168f, pictures, -33, 36)
        val left = hand.toMutableList(); hits.sortedByDescending { it.margin }.forEach { if (!left.remove(it.id)) println("${if (open) "abierta" else "cerrada"} mano ${hand.size}: ${HandSim.names[it.id]} @%.2f,%.2f a${it.angle} %.2f/${it.bands} +%.3f".format(it.x, it.y, it.score, it.margin)) }
    } } }
