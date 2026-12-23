import com.tabernatracker.app.core.*
import com.tabernatracker.app.ocr.*
import java.io.File

/** El vistazo rápido al centro, sobre pantallas de final simuladas: aciertos, falsos positivos y tiempo. */
fun main(args: Array<String>) {
    System.load(File("out/x64/libhsocr.so").absolutePath)
    val reader = TextReader(File("assets/ocr/det.onnx").readBytes(), File("assets/ocr/rec.onnx").readBytes(), File("assets/ocr/dict.txt").readLines(), 2)
    val index = CardNameIndex(emptyList()); var ok = 0; var n = 0; var ms = 0L; var wrong = 0
    fun look(sim: Sim, vararg t: T): MatchResult? {
        val im = sim.frame(t.toList()); val px = im.getRGB(0, 0, W, H, null, 0, W); val t0 = System.nanoTime(); val lines = reader.readCenter(ArgbImage(px, W, H)); ms += (System.nanoTime() - t0) / 1_000_000; n++
        for (l in lines.map { ScreenRegions.toBoard(it, W.toFloat() / H) }) if (ScreenRegions.isResult(l) && l.height >= .035f) { val k = CardNameIndex.normalize(l.text); if (UiKeywords.isExactResult(k)) return UiKeywords.result(k) }
        return null
    }
    val fonts = listOf("patua-one-latin-400-normal", "bree-serif-latin-400-normal", "grenze-latin-700-normal"); var seed = 1L
    for (f in fonts) for ((word, want) in listOf("¡Victoria!" to MatchResult.WIN, "¡Derrota!" to MatchResult.LOSS)) for (h in listOf(.06f, .085f, .11f)) for (curve in listOf(-.25f, 0f, .25f)) {
        val got = look(Sim("/home/claude/ocrtest/fonts/$f.ttf", seed++), T(word, .5f, .55f + (seed % 4) * .06f, h, curve), T("Valeera", .5f, .3f, .04f), T("Toca la pantalla para continuar", .5f, .93f, .03f))
        if (got == want) ok++ else { if (got != null) wrong++; println("falla: $f $word h=$h curva=$curve → $got") }
    }
    println("finales leídos a la primera: $ok de $n; al revés: $wrong; ${ms / n} ms por vistazo")
    val before = n; var falseHits = 0; ms = 0
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    for (i in 0 until 30) { val c = db.cards[(i * 211) % db.cards.size].names[0]; if (look(Sim("/home/claude/ocrtest/fonts/${fonts[i % 3]}.ttf", seed++), T(c, .5f, .5f, .05f, -.25f), T(db.cards[(i * 97) % db.cards.size].names[0], .4f, .7f, .045f)) != null) falseHits++ }
    println("sin final en pantalla: $falseHits falsos de ${n - before}; ${ms / (n - before)} ms"); System.exit(0)
}
