import com.tabernatracker.app.ocr.*
import java.awt.*
import java.awt.geom.*
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.*
import javax.imageio.stream.MemoryCacheImageOutputStream
import kotlin.random.Random

fun argb(i: BufferedImage): ArgbImage = ArgbImage(i.getRGB(0, 0, i.width, i.height, null, 0, i.width), i.width, i.height)

/** Pinta la mano cerrada del móvil con cartas reales y las medidas tomadas de una captura de verdad. */
class HandSim(val w: Int, val h: Int, val rnd: Random) {
    companion object {
        val files = (File("/home/claude/data/caras").listFiles()!! + File("/home/claude/data/caras2").listFiles()!!).filter { it.name.endsWith(".png") }.sorted()
        val names = files.map { it.name.removeSuffix(".png") }
        val cards: List<BufferedImage> = files.map { cut(ImageIO.read(it)) }
        private val back = ImageIO.read(File("/home/claude/data/real/movil_mano.jpg"))
        /** Las imágenes guardadas llevan fondo gris: fuera de la carta, transparente. */
        private fun cut(i: BufferedImage): BufferedImage {
            val o = BufferedImage(i.width, i.height, BufferedImage.TYPE_INT_ARGB)
            val g = o.createGraphics()
            val body = Area(RoundRectangle2D.Float(48f, 100f, 410f, 585f, 30f, 30f))
            body.add(Area(Ellipse2D.Float(28f, 78f, 110f, 112f)))
            body.add(Area(Ellipse2D.Float(125f, 66f, 255f, 320f)))
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.clip = body
            g.drawImage(i, 0, 0, null)
            g.dispose()
            return o
        }
    }
    var spread = 0.52f
    var jpeg = 0.85f
    var scale = 1f

    fun board(): BufferedImage {
        val im = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = im.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        val bw = (h * 1464f / 823f).toInt()
        g.color = Color(40, 26, 18); g.fillRect(0, 0, w, h)
        g.drawImage(back, (w - bw) / 2, 0, bw, h, null)
        // Se borra la mano de la captura
        val x0 = (w / 2f + 0.26f * h).toInt()
        g.paint = GradientPaint(0f, .84f * h, Color(96, 100, 170), 0f, h.toFloat(), Color(60, 62, 120))
        g.fillRect(x0, (.855f * h).toInt(), (.56f * h).toInt(), (.15f * h).toInt())
        g.dispose()
        return im
    }

    fun angle(n: Int, i: Int): Float { if (n < 4) return 5f; val total = 36f + 2 * (n - 5); return 5f + total / 2 - total * i / (n - 1) }

    /** Dibuja [hand] (índices de carta); [glow]: borde verde de «se puede jugar». */
    fun draw(im: BufferedImage, hand: List<Int>, glow: Set<Int> = emptySet()): BufferedImage {
        val g = im.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val n = hand.size
        val step = minOf(0.098f, spread / n)
        hand.forEachIndexed { i, id ->
            val off = (i - (n - 1) / 2f) * step
            val x = w / 2f + (0.5475f + off) * h
            val y = (0.917f + 0.79f * off * off) * h
            val k = 0.168f * scale * h / 512f
            val at = AffineTransform()
            at.translate(x.toDouble(), y.toDouble()); at.rotate(-Math.toRadians(angle(n, i).toDouble())); at.scale(k.toDouble(), k.toDouble()); at.translate(-0.4475 * 512, -0.30 * 776)
            val old = g.transform
            g.transform(at)
            if (i in glow) { for (r in 3 downTo 1) { g.color = Color(60, 255, 60, 70); g.stroke = BasicStroke(12f * r); g.draw(RoundRectangle2D.Float(48f, 100f, 410f, 585f, 40f, 40f)) } }
            // Reducir de golpe con suavizado: primero a un tamaño intermedio
            g.drawImage(small(id), 0, 0, 512, 776, null)
            g.transform = old
        }
        g.dispose()
        return im
    }
    /** Una carta entera, sin girar: [x], [y] son el centro de la parte del dibujo que se mira, en altos de pantalla. */
    fun big(im: BufferedImage, id: Int, x: Float, y: Float, width: Float) {
        val g = im.createGraphics(); g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        val k = width * h / 512f
        g.translate((w / 2f + x * h - 0.4475f * 512 * k).toInt(), (y * h - 0.30f * 776 * k).toInt()); g.scale(k.toDouble(), k.toDouble())
        g.drawImage(cards[id], 0, 0, null); g.dispose()
    }
    /** La mano desplegada: cartas derechas en fila. */
    fun open(im: BufferedImage, hand: List<Int>, width: Float = 0.30f) {
        val gap = minOf(0.178f, 1.24f / hand.size)
        hand.forEachIndexed { i, id -> big(im, id, (i - (hand.size - 1) / 2f) * gap, 0.80f, width) }
    }
    /** Un esbirro en la mesa: el dibujo en su óvalo, con las cifras encima. */
    fun minion(im: BufferedImage, id: Int, x: Float, y: Float) {
        val g = im.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        val k = 0.285f * h / 512f; val ox = w / 2f + x * h - 0.4475f * 512 * k; val oy = y * h - 0.30f * 776 * k
        g.clip = Ellipse2D.Float(ox + 0.235f * 512 * k, oy + 0.10f * 776 * k, 0.51f * 512 * k, 0.40f * 776 * k)
        val old = g.transform; g.translate(ox.toDouble(), oy.toDouble()); g.scale(k.toDouble(), k.toDouble()); g.drawImage(cards[id], 0, 0, null); g.transform = old
        g.clip = null; g.color = Color(200, 170, 40); val r = 0.035f * h
        g.fill(Ellipse2D.Float(ox + 0.27f * 512 * k - r, oy + 0.43f * 776 * k - r, 2 * r, 2 * r)); g.color = Color(170, 20, 20); g.fill(Ellipse2D.Float(ox + 0.71f * 512 * k - r, oy + 0.43f * 776 * k - r, 2 * r, 2 * r)); g.dispose()
    }
    private val minis = HashMap<Int, BufferedImage>()
    private fun small(id: Int): BufferedImage = minis.getOrPut(id) {
        var s = cards[id]
        while (s.width * 0.5f > 0.168f * h * 1.05f) { val t = BufferedImage(s.width / 2, s.height / 2, BufferedImage.TYPE_INT_ARGB); val g = t.createGraphics(); g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); g.drawImage(s, 0, 0, t.width, t.height, null); g.dispose(); s = t }
        s
    }
    fun finish(im: BufferedImage): BufferedImage {
        val out = ByteArrayOutputStream(); val wr = ImageIO.getImageWritersByFormatName("jpg").next(); val p = wr.defaultWriteParam
        p.compressionMode = ImageWriteParam.MODE_EXPLICIT; p.compressionQuality = jpeg
        wr.output = MemoryCacheImageOutputStream(out); wr.write(null, IIOImage(im, null, null), p); wr.dispose()
        (wr.output as? MemoryCacheImageOutputStream)?.close()
        return ImageIO.read(ByteArrayInputStream(out.toByteArray()))
    }
}
