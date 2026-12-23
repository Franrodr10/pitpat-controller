import com.tabernatracker.app.core.*
import java.io.File
fun main(args: Array<String>) {
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    val fx = DeckEffects(db); var n = 0
    for (c in db.cards.sortedByDescending { it.dbfId }) {
        val l = fx.of(c.dbfId)
        val related = Regex("(shuffle|put|add)\\b[^.]*\\bdeck|destroy[^.]*deck", RegexOption.IGNORE_CASE).containsMatchIn(c.textEn)
        if (l.isEmpty() && !related) continue
        if (l.isEmpty()) { if (args.isNotEmpty()) println("  ----  ${c.id} ${c.names[2]} | ${c.textEn.take(150)}"); continue }
        n++
        println("${c.id} ${c.names[2]} | ${c.textEn.take(110)} => " + l.joinToString { "${it.trigger} ${it.kind} ${it.count} ${it.place}${if (it.mine) " mío" else ""}${if (it.theirs) " suyo" else ""} ${it.cards.map { id -> db.byDbfId(id)?.names?.get(2) }}" })
    }
    println("$n cartas")
}
