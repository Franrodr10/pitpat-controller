import com.tabernatracker.app.core.*
import com.tabernatracker.app.ocr.*
import java.io.File
import java.util.Random

/** Cartas reales, a varios tamaños y resoluciones: cuántas cifras se leen bien. */
fun main() {
    System.load(File("out/x64/libhsocr.so").absolutePath)
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    val reader = TextReader(File("assets/ocr/det.onnx").readBytes(), File("assets/ocr/rec.onnx").readBytes(), File("assets/ocr/dict.txt").readLines(), 2)
    val all = File("/home/claude/data/caras").list()!!.map { it.removeSuffix(".png") }.sorted(); val rnd = Random(3)
    var ok = 0; var none = 0; var bad = 0; var ms = 0L; var n = 0
    for ((W, H) in listOf(2400 to 1080, 1600 to 720, 1920 to 1080)) for (rel in listOf(.42f, .5f, .56f)) { var o = 0; var u = 0; var b = 0
        for (k in 0 until 5) { val ids = all.shuffled(rnd).take(3); val w = rel * H; val im = Scene(W, H, rnd).draw(ids, w, .88f + rnd.nextFloat() * .3f, .48f + rnd.nextFloat() * .06f)
            val px = IntArray(W * H); im.getRGB(0, 0, W, H, px, 0, W); val image = ArgbImage(px, W, H); val lines = reader.read(image)
            val spots = ids.mapNotNull { id -> val c = db.byId(id)!!; lines.maxByOrNull { CardNameIndex.similarity(normalizeForSearch(it.text), normalizeForSearch(c.names[0])) }?.let { CardSpot(listOf(c.dbfId), it.centerX, it.centerY) } }
            val t = System.nanoTime(); val faces = CardFaces.read(reader, image, lines, spots); ms += (System.nanoTime() - t) / 1000000; n++
            faces.forEachIndexed { i, f -> val c = db.byId(ids[i])!!; for ((v, real, what) in listOf(Triple(f.cost, c.cost, "coste"), Triple(f.attack, c.attack!!, "ataque"), Triple(f.health, c.health!!, "salud"))) if (v == null) { u++ } else if (v.value == real) o++ else { b++; println("   ${c.names[0]} $what: leído ${v.value}, es $real") } } }
        println("${W}x$H carta $rel: bien $o, sin leer $u, mal $b"); ok += o; none += u; bad += b }
    println("TOTAL bien $ok, sin leer $none, mal $bad; ${ms / n} ms por elección")
}
