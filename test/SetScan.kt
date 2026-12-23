import com.tabernatracker.app.core.*
import java.io.File
fun main(a: Array<String>) { val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }; val m = org.json.JSONObject(File(a[0]).readText())
    val decks = (0 until m.getJSONArray("STANDARD").length()).mapNotNull { MetaDeck.fromJson(m.getJSONArray("STANDARD").getJSONObject(it)) }
    val core = db.cards.filter { it.set == "CORE" }.map { it.names[2] }.toSet(); val games = decks.sumOf { it.games.toLong() }
    val all = decks.flatMap { it.cards.keys }.toSet().mapNotNull { db.byDbfId(it) }
    println("${decks.size} mazos, $games partidas"); for ((s, l) in all.groupBy { it.set }.entries.sortedByDescending { it.value.size }) println("$s: ${l.size} cartas de ${db.cards.count { it.set == s }}, sin versión en CORE ${l.count { it.names[2] !in core }}, partidas ${decks.filter { d -> l.any { it.names[2] !in core && it.dbfId in d.cards } }.sumOf { it.games.toLong() } * 100 / games} %, ej ${l.filter { it.names[2] !in core }.take(3).map { it.names[2] }}") }
