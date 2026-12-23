import com.tabernatracker.app.core.*
import com.tabernatracker.app.ocr.*
import java.io.File
import java.util.Random

/**
 * El Watpez con cartas reales. Como no se puede retocar la imagen, se retoca el dato: si la imagen pone 3 y «de verdad» son 4 de coste,
 * para la app es exactamente una carta a la que le han bajado el coste.
 */
fun main(args: Array<String>) {
    System.load(File("out/x64/libhsocr.so").absolutePath)
    val base = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    val reader = TextReader(File("assets/ocr/det.onnx").readBytes(), File("assets/ocr/rec.onnx").readBytes(), File("assets/ocr/dict.txt").readLines(), 2)
    val all = File("/home/claude/data/caras").list()!!.map { it.removeSuffix(".png") }.sorted(); val rnd = Random(args.getOrElse(0) { "5" }.toLong())
    val kinds = listOf("coste", "ataque", "salud", "tipo", "nombre", "ninguno"); val good = IntArray(6); val wrong = IntArray(6); val unsure = IntArray(6); val total = IntArray(6); val (W, H) = (args.getOrElse(1) { "2400" }.toInt()) to (args.getOrElse(2) { "1080" }.toInt())
    repeat(args.getOrElse(3) { "72" }.toInt()) { round ->
        val k = round % 6; var ids: List<String>; var bad: Int
        do { ids = all.shuffled(rnd).take(3); bad = rnd.nextInt(3); val c = base.byId(ids[bad])!! } while ((k == 1 && c.attack == 0) || (k == 3 && c.races.isEmpty()) || (k == 2 && c.health == 1))
        val c = base.byId(ids[bad])!!; total[k]++
        fun with(cost: Int = c.cost, attack: Int? = c.attack, health: Int? = c.health, races: Set<String> = c.races) = Card(c.dbfId, c.id, cost, c.type, c.rarity, c.classes, c.set, c.names, c.discovers, c.secret, c.variable, attack, health, races, c.school, c.mechanics, c.runes, c.text, c.textEn)
        // En «nombre», lo que se lee arriba es otra carta: a la app le llega el identificador de esa otra
        val swapped = base.cards.filter { it.type == CardType.MINION && it.set in PoolCalculator.STANDARD && it.dbfId != c.dbfId }.random(kotlin.random.Random(rnd.nextInt()))
        val fake = when (k) { 0 -> with(cost = c.cost + 1); 1 -> with(attack = c.attack!! - 1); 2 -> with(health = c.health!! - 1); 3 -> with(races = c.races.drop(1).toSet()); else -> c }
        val db = base.copy(base.cards.map { if (it.dbfId == c.dbfId) fake else it }, base.heroes, base.version)
        val finder = SuspectFinder(db, ids.mapIndexed { i, id -> listOf(if (k == 4 && i == bad) swapped.dbfId else base.byId(id)!!.dbfId) }, GameLanguage.ES_ES) { it.set in PoolCalculator.STANDARD }
        val w = (.42f + rnd.nextFloat() * .15f) * H; val gap = .88f + rnd.nextFloat() * .3f; val y = .48f + rnd.nextFloat() * .06f
        while (!finder.done && finder.frames < 4) { val im = Scene(W, H, rnd).draw(ids, w, gap, y); val px = IntArray(W * H); im.getRGB(0, 0, W, H, px, 0, W); val image = ArgbImage(px, W, H); val lines = reader.read(image)
            finder.add(CardFaces.read(reader, image, lines, ids.map { id -> val r = base.byId(id)!!; lines.maxByOrNull { CardNameIndex.similarity(normalizeForSearch(it.text), normalizeForSearch(r.names[0])) }!!.let { CardSpot(listOf(r.dbfId), it.centerX, it.centerY) } })) }
        val v = finder.verdict()
        if (k == 5) { if (v.index < 0) good[k]++ else { wrong[k]++; println("  falso: ${v.rows[v.index].name}: ${v.rows[v.index].clue} seguro=${v.sure}") } }
        else if (v.index == bad) { good[k]++; if (!v.sure) unsure[k]++; if (round < 6) println("  ${kinds[k]}: ${v.rows[bad].name} → ${v.rows[bad].clue} (seguro ${v.sure}, ${finder.frames} capturas)") } else { wrong[k]++; println("  MAL ${kinds[k]} en ${c.names[0]}: dice ${v.index} ${v.rows.map { it.clue }}") }
    }
    kinds.forEachIndexed { i, n -> println("$n: ${good[i]} de ${total[i]}${if (unsure[i] > 0) " (${unsure[i]} sin seguridad total)" else ""}") }
}
