import com.tabernatracker.app.ocr.*
import java.io.*
import java.nio.*
import javax.imageio.ImageIO
/** Vuelca una llamada a findArt para repetirla con el binario de ARM. */
fun main() {
    System.load(File("out/x64/libhsocr.so").absolutePath)
    val keep = listOf("GVG_105", "GVG_096", "EX1_082", "GVG_001", "GVG_004", "CATA_726")
    val pics = keep.mapIndexed { i, n -> ArtFinder.learn(i, argb(ImageIO.read(HandSim.files[HandSim.names.indexOf(n)]))) }
    fun <T> get(o: Any, n: String): T { val f = o.javaClass.getDeclaredField(n); f.isAccessible = true; @Suppress("UNCHECKED_CAST") return f.get(o) as T }
    fun ints(n: String, a: IntArray) = File("/tmp/arm/$n").writeBytes(ByteBuffer.allocate(a.size * 4).order(ByteOrder.LITTLE_ENDIAN).also { it.asIntBuffer().put(a) }.array())
    fun floats(n: String, a: FloatArray) = File("/tmp/arm/$n").writeBytes(ByteBuffer.allocate(a.size * 4).order(ByteOrder.LITTLE_ENDIAN).also { it.asFloatBuffer().put(a) }.array())
    val im = argb(ImageIO.read(File("/home/claude/data/real/movil_mano.jpg"))); ints("pixels", im.pixels)
    val spans = get<IntArray>(ArtFinder, "spans"); ints("spans", spans)
    val large = pics.map { get<IntArray>(it, "large") }; val small = pics.map { get<FloatArray>(it, "small") }
    large.forEachIndexed { i, a -> ints("large$i", a) }; small.forEachIndexed { i, a -> floats("small$i", a) }
    val h = im.height.toFloat(); val step = 0.168f * h / 56f; val left = im.width / 2f + .24f * h; val top = .84f * h; val rw = (.68f * h / step).toInt(); val rh = (.19f * h / step).toInt()
    val out = NativeOcr.findArt(im.pixels, im.width, im.height, im.width, left, top, step, rw, rh, large.toTypedArray(), small.toTypedArray(), spans, 2, 25, ArtFinder.NEEDED, .25f)!!
    File("/tmp/arm/args").writeText("${im.width} ${im.height} $left $top $step $rw $rh ${pics.size} ${ArtFinder.NEEDED.joinToString(" ")}\n" + out.toList().chunked(8).joinToString("\n") { it.joinToString(" ") })
}
