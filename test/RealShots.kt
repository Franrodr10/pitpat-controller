import com.tabernatracker.app.core.*
import com.tabernatracker.app.ocr.*
import java.io.File
import javax.imageio.ImageIO

/** Lee capturas de verdad e imprime cada línea con su sitio. */
fun main(args: Array<String>) {
    System.load(File("out/x64/libhsocr.so").absolutePath)
    val reader = TextReader(File("assets/ocr/det.onnx").readBytes(), File("assets/ocr/rec.onnx").readBytes(), File("assets/ocr/dict.txt").readLines(), 2)
    for (f in args) {
        val im = ImageIO.read(File(f)); val w = im.width; val h = im.height
        val px = im.getRGB(0, 0, w, h, null, 0, w); val t = System.nanoTime(); val lines = reader.read(ArgbImage(px, w, h))
        println("== ${File(f).name} ${w}x$h ${(System.nanoTime() - t) / 1_000_000} ms"); lines.forEach { println("  %-28s x=%.3f y=%.3f h=%.3f".format(it.text, it.centerX, it.centerY, it.height)) }
    }
}
