import com.sun.net.httpserver.HttpServer
import com.tabernatracker.app.core.*
import org.json.*
import java.io.File
import java.net.InetSocketAddress

/** Guía de mulligan contra un HSReplay de mentira que contesta con respuestas reales guardadas. */
fun main(args: Array<String>) {
    Thread.setDefaultUncaughtExceptionHandler { _, e -> e.printStackTrace(); Runtime.getRuntime().halt(1) }
    val fx = File(args[0])
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    val rows = ArrayList<Pair<String, JSONObject>>()
    val data = JSONObject(File(fx, "deck_list.json").readText()).getJSONObject("series").getJSONObject("data")
    for (k in data.keys()) data.getJSONArray(k).let { a -> for (i in 0 until a.length()) rows += k to a.getJSONObject(i) }
    var good = 0
    for ((_, o) in rows) {
        val cards = JSONArray(o.getString("deck_list")).let { a -> (0 until a.length()).associate { a.getJSONArray(it).getInt(0) to a.getJSONArray(it).getInt(1) } }
        val side = ArrayList<SideboardCard>(); val raw = JSONArray(o.getString("deck_sideboard"))
        for (i in 0 until raw.length()) { val e = raw.getJSONArray(i); for (j in 1 until e.length()) e.getJSONArray(j).let { side += SideboardCard(it.getInt(0), it.getInt(1), e.getInt(0)) } }
        val id = HsReplayDeckId.of(cards, side, db)
        if (id == o.getString("deck_id")) good++ else println("distinto: ${o.getString("deck_id")} $id")
    }
    println("identificadores: $good de ${rows.size}"); check(good == rows.size)

    val calls = ArrayList<String>(); val mode = HashMap<String, String>(); var pending = 0
    var all = File(fx, "all_bronze_gold.json").readText()
    val server = HttpServer.create(InetSocketAddress(8199), 0)
    server.createContext("/") { x ->
        val q = x.requestURI.query.orEmpty(); calls += x.requestURI.toString()
        val id = Regex("shortid=([^&]+)").find(q)?.groupValues?.get(1)
        val (code, body) = when {
            x.requestURI.path.contains("list_decks") -> 200 to File(fx, "deck_list.json").readText()
            x.requestURI.path.contains("archetypes") -> 200 to "[{\"id\":556,\"name\":\"Rainbow Death Knight\"}]"
            else -> when (mode[id]) { "wait" -> if (pending++ < 2) 202 to "{\"msg\": \"Query is processing\"}" else 200 to all; "deny" -> 403 to "{}"; "arch" -> 200 to all.replace("\"query_score_scope\": \"deck\"", "\"query_score_scope\": \"archetype\""); "ok" -> 200 to all; else -> 404 to "{}" }
        }
        val out = body.toByteArray(); x.sendResponseHeaders(code, if (out.isEmpty()) -1 else out.size.toLong()); x.responseBody.use { if (out.isNotEmpty()) it.write(out) }
    }
    server.start()
    val dir = File("out/guidedata"); dir.deleteRecursively(); var now = 1_800_000_000_000L
    val hub = Hub(dir, "http://localhost:8199") { now }; hub.loadCards(db); hub.retryPause = 10
    check(hub.refreshMeta(true) == null); println("mazos meta: ${hub.metaDecks().size}")
    // La respuesta guardada es de un mazo que no está en el listado: se le ponen las cartas de otro
    val best = hub.metaDecks().first { it.sideboards.isEmpty() && it.cards.values.sum() == 30 }
    all = JSONObject(all).also { o -> o.getJSONObject("ALL").getJSONArray("cards_by_dbf_id").let { a -> best.cards.keys.forEachIndexed { i, id -> if (i < a.length()) a.getJSONObject(i).put("dbf_id", id) else a.put(JSONObject(a.getJSONObject(i % 5).toString()).put("dbf_id", id)) } } }.toString()
    fun deck(cards: Map<Int, Int>, name: String) = hub.importDecks("### $name\n" + DeckCode.encode(DeckDefinition(listOf(best.heroClass.defaultHeroDbfId!!), GameFormat.STANDARD, cards))).single()
    // 1. Lista exacta, con espera 202
    val exact = deck(best.cards, "Exacto"); mode[best.id] = "wait"
    check(hub.refreshGuide(exact, false) == null); var g = hub.guideFor(exact)!!
    println("exacto: ${hub.describe(g)}"); check(g.scope == GuideScope.DECK && g.sharedCards == null && pending == 3)
    calls.clear(); check(hub.refreshGuide(exact, false) == null && calls.isEmpty()) { "no debe volver a pedir" }
    // 2. Dos cartas distintas: HSReplay no la conoce y usa la parecida
    val swap = best.cards.toMutableMap(); val out = swap.entries.first { it.value == 2 }.key; swap.remove(out)
    swap[db.cards.first { it.isNeutral && it.rarity == Rarity.COMMON && it.dbfId !in best.cards }.dbfId] = 2; mode[best.id] = "ok"
    val near = deck(swap, "Parecido"); check(hub.refreshGuide(near, false) == null); g = hub.guideFor(near)!!
    println("parecido: ${hub.describe(g)}"); check(g.sharedCards == 28)
    // 3. Sin parecidos ni datos; no insiste
    val odd = deck(db.cards.filter { it.isNeutral }.take(15).associate { it.dbfId to 2 }, "Raro")
    check(hub.refreshGuide(odd, false) == Hub.NO_GUIDE); calls.clear(); hub.refreshGuide(odd, false); check(calls.isEmpty())
    // 4. Rechazo: conserva lo que había
    mode[best.id] = "deny"; now += 5L * 86_400_000; println("rechazo: " + hub.refreshGuide(exact, false)); check(hub.guideFor(exact) != null)
    // 5. Se guarda en disco
    val again = Hub(dir, "http://localhost:8199") { now }; again.loadCards(db); check(again.guideFor(again.decks.first { it.name == "Exacto" }) != null)
    // 6. Solo se pide lo público
    check(calls.filter { "mulligan" in it }.all { "BRONZE_THROUGH_GOLD" in it && "player_initiative=ALL" in it })
    // 7. Mulligan en la ventana
    val hand = best.cards.keys.toList().take(4)
    fun l(t: String, x: Float, y: Float) = OcrLine(t, x - .05f, y - .015f, x + .05f, y + .015f)
    val row = hand.mapIndexed { i, id -> l(db.name(id, GameLanguage.ES_ES), .27f + i * .155f, .54f) }
    repeat(3) { again.onFrame(OcrFrame(now, listOf(l("Mano inicial", .5f, .125f), l("Confirmar", .5f, .87f)) + row, 2.22f)); now += 500 }
    val o = again.overlay(); o.mulligan.forEach { println("${it.name}: ${it.keep} ${it.advice} · ${it.detail}") }; println(o.mulliganSource); check(o.mulligan.size == 4 && o.mulligan.all { it.keep != null })
    // 8. Paquete Fabuloso: el código corto se completa y se copia igual
    val brox = db.cards.first { it.id == "TIME_020" }.dbfId; val dh = db.cards.filter { it.classes == setOf(HsClass.DEMONHUNTER) && it.rarity == Rarity.COMMON }.map { it.dbfId }.distinct().take(14)
    val short = dh.dropLast(1).associateWith { 2 } + (dh.last() to 1) + (brox to 1); val fab = DeckCode.encode(DeckDefinition(listOf(56550), GameFormat.STANDARD, short))
    val f = again.importDecks(fab).single(); println("Broxigar: ${short.values.sum()} -> ${f.cardCount} cartas"); check(f.cardCount == 30 && f.code() == fab)
    server.stop(0); println("OK"); System.exit(0)
}
