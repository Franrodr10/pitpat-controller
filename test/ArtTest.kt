import com.tabernatracker.app.ocr.*
import java.io.File
import javax.imageio.ImageIO
import kotlin.random.Random

/** Uso: [manos por tamaño] [ancho] [alto] [separación] [escala]. */
fun main(args: Array<String>) {
    System.load(File("out/x64/libhsocr.so").absolutePath)
    val pictures = HandSim.files.mapIndexed { i, f -> ArtFinder.learn(i, argb(ImageIO.read(f))) }
    val area = ArtArea(0.24f, 0.84f, 0.92f, 1.03f)
    val real = argb(ImageIO.read(File("/home/claude/data/real/movil_mano.jpg")))
    var t = System.nanoTime()
    println("captura real: " + ArtFinder.find(real, area, 0.168f, pictures, -33, 36).joinToString { "${HandSim.names[it.id]} %.2f/${it.bands}".format(it.score) } + " en ${(System.nanoTime() - t) / 1_000_000} ms")
    val many = args.getOrElse(0) { "20" }.toInt(); val W = args.getOrElse(1) { "1600" }.toInt(); val H = args.getOrElse(2) { "720" }.toInt()
    val rnd = Random(4)
    val sim = HandSim(W, H, rnd).apply { args.getOrNull(3)?.let { spread = it.toFloat() }; args.getOrNull(4)?.let { scale = it.toFloat() } }
    var spent = 0L; var runs = 0
    for (n in 1..10) {
        var there = 0; var got = 0; var wrong = 0; val low = ArrayList<Float>(); val miss = ArrayList<String>()
        repeat(many) {
            val deck = (pictures.indices).shuffled(rnd).take(20)
            // Alguna carta de la mano no es del mazo (creada, moneda…), y hay copias repetidas
            val hand = List(n) { if (rnd.nextInt(6) == 0) pictures.indices.random(rnd) else deck.random(rnd) }
            val im = argb(sim.finish(sim.draw(sim.board(), hand, hand.indices.filter { rnd.nextBoolean() }.toSet())))
            t = System.nanoTime()
            val hits = ArtFinder.find(im, area, 0.168f, pictures.filter { it.id in deck }, -33, 36)
            spent += System.nanoTime() - t; runs++
            val want = hand.filter { it in deck }.groupingBy { it }.eachCount(); val seen = hits.groupingBy { it.id }.eachCount()
            for ((id, c) in want) { there += c; got += minOf(c, seen[id] ?: 0); if ((seen[id] ?: 0) < c) miss += HandSim.names[id] }
            for ((id, c) in seen) wrong += maxOf(0, c - (want[id] ?: 0))
            hits.forEach { low += it.margin }
        }
        println("mano de $n: vistas $got/$there, de más $wrong, margen mínimo ${"%.3f".format(low.minOrNull() ?: 0f)}  ${miss.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(4)}")
    }
    println("${spent / runs / 1_000_000} ms por mano")
}
