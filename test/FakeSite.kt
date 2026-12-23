import com.sun.net.httpserver.HttpServer
import com.tabernatracker.app.core.*
import org.json.*
import java.io.File
import java.net.InetSocketAddress

/** HSReplay y HearthstoneJSON de mentira, con el formato que contestan los de verdad (comprobado el 23-12-2026). Los números son inventados. */
class FakeSite(fx: File, val db: CardDatabase, port: Int = 8199) {
    val calls = java.util.Collections.synchronizedList(ArrayList<String>())
    var decks = File(fx, "hsreplay_mulligan/deck_list.json").readText()
    var guide = File(fx, "hsreplay_mulligan/all_bronze_gold.json").readText()
    val choices = File(fx, "hsreplay_card_choices/illidari_studies_legend.json").readText()
    var down = false; var noRedirect = false
    val names = LinkedHashMap<Int, Pair<HsClass, String>>()
    private val r = java.util.Random(5)
    val rate = HashMap<Int, Double>()
    val newCard = JSONObject("""{"id":"NEW_001","dbfId":999001,"name":"Tejeretes del mañana","cost":4,"type":"MINION","rarity":"EPIC","set":"NUEVA","cardClass":"MAGE","classes":["MAGE","PRIEST"],"mechanics":["DISCOVER"],"collectible":true}""")
    val server: HttpServer

    init {
        val data = JSONObject(decks).getJSONObject("series").getJSONObject("data")
        val style = listOf("Dragon", "Rainbow", "Quest", "Control", "Aggro", "Imbue", "Egg", "Spell")
        for (k in data.keys()) { val a = data.getJSONArray(k); for (i in 0 until a.length()) { val id = a.getJSONObject(i).getInt("archetype_id"); if (id > 0) names[id] = HsClass.fromString(k) to "${style[id % 8]} ${k.lowercase().replaceFirstChar { it.uppercase() }}" } }
        var extra = 2000; for (cls in HsClass.playable) repeat(3) { names[++extra] = cls to "${style[extra % 8]} ${cls.name.lowercase().replaceFirstChar { it.uppercase() }}" }
        names.keys.forEach { rate[it] = 43 + r.nextDouble() * 15 }
        server = HttpServer.create(InetSocketAddress(port), 0); server.executor = java.util.concurrent.Executors.newFixedThreadPool(4)
        server.createContext("/") { x ->
            calls += x.requestURI.toString(); val path = x.requestURI.path; val q = x.requestURI.query.orEmpty()
            var location: String? = null
            val (code, body) = when {
                down -> 500 to "{}"
                "Region=" in q || "LEGEND" in q || "DIAMOND" in q -> 403 to "{}"
                "TimeRange=LAST_7_DAYS" in q && "list_decks" in path -> 403 to "{}"
                "RANKED_WILD" in q && ("archetype" in path) -> 403 to "{}"
                path == "/v1/" -> 200 to "<a href=\"260263/\">260263/</a> <a href=\"270000/\">270000/</a>"
                "/v1/latest/" in path && noRedirect -> 200 to "[]"
                "/v1/latest/" in path -> { location = path.replace("latest", "270000"); 302 to "" }
                "/v1/270000/" in path -> 200 to cards(path)
                path.endsWith("/archetypes/") -> 200 to JSONArray().also { a -> names.forEach { (id, v) -> a.put(JSONObject().put("id", id).put("name", v.second)) } }.toString()
                "list_decks" in path -> 200 to decks
                "popularity_distribution" in path -> 200 to popularity()
                "head_to_head" in path -> 200 to matchups()
                "trending" in path -> 200 to trending()
                "single_card_choices" in path -> if ("card_id=97377" in q) 200 to choices else 204 to ""
                "by_opponent_class" in path -> 200 to JSONObject().put("series", JSONObject().put("data", JSONObject().also { o -> HsClass.playable.forEach { o.put(it.name, JSONArray().put(JSONObject().put("player_class", it.name).put("winrate", 44.0 + it.ordinal))) }; o.put("NEUTRAL", JSONArray()) })).toString()
                "arena/card_stats/free" in path -> 200 to arenaCards()
                "arena/classes_stats" in path -> 200 to JSONObject().put("data", JSONArray().also { a -> for (n in listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 14)) a.put(JSONObject().put("deck_class", n).put("win_rate", 44.0 + n).put("num_drafts", 1000).put("pick_rate", 30.0).put("pct_7_plus", 5.0 + n / 2.0)) }).toString()
                "arena/card_packages/free" in path -> 200 to groups()
                "/api/v1/mulligan" in path -> 200 to guide
                else -> 404 to "{}"
            }
            location?.let { x.responseHeaders.add("Location", it) }
            val out = body.toByteArray(); val head = x.requestMethod == "HEAD"
            x.sendResponseHeaders(code, if (out.isEmpty() || head) -1 else out.size.toLong()); x.responseBody.use { if (out.isNotEmpty() && !head) it.write(out) }
        }
        server.start()
    }

    private fun wrap(data: JSONObject) = JSONObject().put("render_as", "table").put("series", JSONObject().put("metadata", JSONObject()).put("data", data)).put("as_of", "2026-12-23T07:03:31Z").toString()
    private fun popularity() = wrap(JSONObject().also { o -> names.entries.groupBy { it.value.first }.forEach { (cls, l) -> o.put(cls.name, JSONArray().also { a -> l.forEach { a.put(JSONObject().put("archetype_id", it.key).put("total_games", 900 + it.key * 7 % 30000).put("pct_of_class", 20.0).put("pct_of_total", 0.4 + it.key % 7).put("win_rate", rate[it.key])) }; a.put(JSONObject().put("archetype_id", -4).put("total_games", 500).put("pct_of_class", 5).put("pct_of_total", 1.1).put("win_rate", 38.0)) }) } })
    private fun matchups() = wrap(JSONObject().also { o -> names.keys.forEach { a -> o.put("$a", JSONObject().also { row -> names.keys.forEach { b -> row.put("$b", JSONObject().put("total_games", if (b % 9 == 0) 12 else 640).put("win_rate", (50 + (rate[a]!! - rate[b]!!)).coerceIn(5.0, 95.0))) } }) } })
    private fun trending(): String { val d = JSONObject(decks).getJSONObject("series").getJSONObject("data"); return wrap(JSONObject().also { o -> d.keys().asSequence().toList().forEach { k -> o.put(k, JSONArray().also { a -> d.getJSONArray(k).let { l -> for (i in 0 until minOf(3, l.length())) { val c = JSONObject(l.getJSONObject(i).toString()); c.put("shortid", c.remove("deck_id")); c.put("popularity_delta", .2 + i); a.put(c) } } }) } }) }
    private fun arenaCards() = JSONObject().put("data", JSONObject().put("ALL", JSONArray().also { a -> db.cards.takeLast(900).forEachIndexed { i, c -> a.put(JSONObject().put("card_id", c.id).put("popularity", 2.5).put("avg_copies_in_deck", 1.0).put("win_rate", 42.0 + i % 170 / 10.0).put("drawn_win_rate", 43.1).put("played_win_rate", 52.4).put("num_games", 2000 + i)) } })).toString()
    private fun groups(): String { val l = db.cards.takeLast(900).filter { it.rarity == Rarity.LEGENDARY }.take(24); return JSONObject().put("data", JSONObject().put("ALL", JSONArray().also { a -> l.forEachIndexed { i, c -> a.put(JSONObject().put("package_key_card_id", c.id).put("package_card_ids", JSONArray().put(db.cards[6000 + i].id).put(db.cards[6100 + i].id)).put("win_rate", if (i == 3) JSONObject.NULL else 48.0 + i % 10)) } })).toString() }
    private fun cards(path: String): String { val lang = if ("esES" in path) 0 else if ("esMX" in path) 1 else 2; val old = db.cards.first { it.id == "CORE_YOP_001" }
        return JSONArray().put(JSONObject(newCard.toString()).put("name", if (lang == 2) "Earwigs of Tomorrow" else newCard.getString("name"))).put(JSONObject().put("id", old.id).put("dbfId", old.dbfId).put("name", old.names[lang]).put("cost", 9).put("type", "SPELL").put("rarity", "COMMON").put("set", "CORE").put("cardClass", "DEMONHUNTER").put("mechanics", JSONArray().put("DISCOVER"))).put(JSONObject().put("id", "HERO_99").put("dbfId", 999002).put("name", "Aspecto").put("type", "HERO").put("set", "HERO_SKINS").put("cardClass", "ROGUE").put("rarity", "EPIC")).toString() }
}

object FakeSiteMain { @JvmStatic fun main(args: Array<String>) { val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }; FakeSite(File(args[0]), db); println("sitio listo") } }
