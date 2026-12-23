import com.tabernatracker.app.core.*
import com.tabernatracker.app.ocr.*
import java.awt.*
import java.awt.image.BufferedImage
import java.io.File
import java.util.Random
import javax.imageio.ImageIO

/** Tres cartas reales en pantalla, como al Descubrir. [w]: ancho de la imagen de la carta; [gap]: separación entre centros, en anchos. */
class Scene(val w: Int, val h: Int, val rnd: Random) {
    val dir = File("/home/claude/data/caras")
    fun draw(ids: List<String>, cardW: Float, gap: Float, y: Float): BufferedImage {
        val im = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB); val g = im.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.paint = GradientPaint(0f, 0f, Color(52, 36, 24), w.toFloat(), h.toFloat(), Color(90, 66, 40)); g.fillRect(0, 0, w, h)
        repeat(90) { g.color = Color(40 + rnd.nextInt(90), 30 + rnd.nextInt(70), 20 + rnd.nextInt(60), 90); val s = 20 + rnd.nextInt(160); g.fillOval(rnd.nextInt(w), rnd.nextInt(h), s, s / 2 + 8) }
        val s = cardW / 512f
        ids.forEachIndexed { i, id ->
            val c = ImageIO.read(File(dir, "$id.png")).getSubimage(18, 40, 476, 658)
            val cx = w / 2f + (i - (ids.size - 1) / 2f) * gap * cardW; val x = cx + (18 - 256) * s; val top = y * h + (40 - 388) * s
            g.clip = java.awt.geom.RoundRectangle2D.Float(x, top, 476 * s, 658 * s, 60 * s, 60 * s); g.drawImage(c, x.toInt(), top.toInt(), (476 * s).toInt(), (658 * s).toInt(), null); g.clip = null
        }
        g.dispose(); return im
    }
}
fun main(a: Array<String>) {
    System.load(File("out/x64/libhsocr.so").absolutePath)
    val reader = TextReader(File("assets/ocr/det.onnx").readBytes(), File("assets/ocr/rec.onnx").readBytes(), File("assets/ocr/dict.txt").readLines(), 2)
    val (W, H) = 2400 to 1080; val sc = Scene(W, H, Random(1)); val im = sc.draw(a.drop(1), a[0].toFloat(), .95f, .5f)
    ImageIO.write(BufferedImage(W, H, BufferedImage.TYPE_INT_RGB).also { it.createGraphics().drawImage(im, 0, 0, null) }, "png", File("out/scene.png"))
    val px = IntArray(W * H); im.getRGB(0, 0, W, H, px, 0, W); val t = System.nanoTime(); val l = reader.read(ArgbImage(px, W, H)); println("${(System.nanoTime() - t) / 1000000} ms"); l.sortedBy { it.centerX }.forEach { println("%-40s %.3f %.3f h %.3f".format(it.text, it.centerX, it.centerY, it.height)) }
}
