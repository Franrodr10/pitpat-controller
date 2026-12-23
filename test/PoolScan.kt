import com.tabernatracker.app.core.*
import java.io.File

/** Repasa todas las cartas con azar: qué se entiende, qué no y qué opciones salen. */
fun main(args: Array<String>) {
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }; val calc = PoolCalculator(db)
    val std = args.getOrNull(0) != "wild"; val r = Regex("\\b(random|discover)\\b", RegexOption.IGNORE_CASE); var yes = 0; val no = ArrayList<String>(); val shown = ArrayList<String>()
    for (c in db.cards.filter { (!std || it.set in PoolCalculator.STANDARD) && ("todas" in args || r.containsMatchIn(it.textEn)) }.distinctBy { it.names[2] }) {
        val res = calc.results(c.dbfId, c.hsClass.takeIf { it.isPlayable } ?: HsClass.MAGE, !std, PoolCalculator.STANDARD, mapOf(c.dbfId to 2))
        if ("nuevas" in args && r.containsMatchIn(c.textEn)) continue; if (res.isEmpty()) no += "${c.names[2]} | ${c.textEn}" else { yes++; shown += "${c.names[2]} | ${c.textEn}\n      " + res.joinToString(" || ") { p -> "${p.pool.action} ×${p.pool.times} ${if (p.pool.fromDeck) "mazo" else ""} ${p.pool.filter} → ${p.cards.size}, ${"%.1f".format(p.cards[0].chance * 100)}%" } }
    }
    println("entendidas $yes, sin sorteo de cartas ${no.size}"); if ("si" in args) shown.forEach { println("+ $it") }; if ("no" in args) no.forEach { println("- $it") }
}
