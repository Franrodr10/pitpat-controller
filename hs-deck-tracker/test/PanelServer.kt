import com.sun.net.httpserver.HttpServer
import com.tabernatracker.app.core.*
import org.json.*
import java.io.File
import java.net.InetSocketAddress

/** Sirve los paneles de verdad con datos de prueba, sustituyendo solo lo que hace Android. args: vacío o lleno, puerto, respuestas guardadas. */
fun main(args: Array<String>) {
    val now = 1_800_000_000_000L
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    val full = args[0] == "lleno"
    val site = if (full) FakeSite(File(args[2]), db) else null
    val hub = Hub(File("out/panel-${args[0]}").also { it.deleteRecursively() }, "http://localhost:8199", "http://localhost:8199") { now }; hub.retryPause = 5; hub.loadCards(db)
    var decks = emptyList<Deck>(); var matches = emptyList<MatchRecord>()
    if (site != null) {
        hub.refreshMeta(true); hub.refreshReport(true)
        val m = hub.metaDecks().filter { d -> (d.archetypeId ?: 0) > 0 && d.sideboards.isEmpty() && d.cards.values.sum() == 30 && hub.metaDecks().filter { it.archetypeId == d.archetypeId }.maxByOrNull { it.games } === d }.first()
        val c = m.cards.toMutableMap(); repeat(2) { i -> val k = c.entries.first { it.value == 2 }.key; c.remove(k); c[db.cards.filter { it.isNeutral && it.rarity == Rarity.RARE && it.dbfId !in m.cards }[i].dbfId] = 2 }
        val other = hub.metaDecks().first { it.heroClass != m.heroClass && it.sideboards.isEmpty() }
        decks = listOf(Deck(id = "a b/ñ", name = "Mi mazo de siempre", heroClass = m.heroClass, cards = c, updatedAt = now - 9), other.toDeck(GameFormat.STANDARD, now - 5).copy(id = "dos", name = "Otro mazo con un nombre bastante largo"))
        val r = java.util.Random(8)
        matches = (0 until 46).map { i -> val d = decks[if (i % 3 == 0) 1 else 0]; val ids = d.cards.keys.toList()
            MatchRecord(id = if (i == 3) "tt-x3" else "m$i", timestamp = now - i * 11_000_000L, deckId = d.id, deckName = d.name, playerClass = d.heroClass, opponentClass = HsClass.playable[r.nextInt(11)], opponentArchetype = if (i % 4 == 0) "Dragon Mage" else null,
                result = if (i == 3) MatchResult.UNKNOWN else if (r.nextInt(10) < 6) MatchResult.WIN else MatchResult.LOSS, wentFirst = i % 2 == 0, turns = 6 + r.nextInt(6), durationSeconds = 300 + r.nextInt(500),
                opponentCards = ids.take(4), timeline = listOf(TimelineEvent(0, TimelineType.DRAW, ids[0]), TimelineEvent(1, TimelineType.DRAW, ids[1]), TimelineEvent(1, TimelineType.OPPONENT_PLAY, ids[2])), mulliganOffered = ids.shuffled(r).take(3), mulliganKept = ids.take(2)) }
        // Lo mismo que en el móvil: las de la original por un lado y lo que ha visto el lector por otro
        File("out/panel-lleno/matches.json").writeText(JSONArray().also { a -> matches.forEach { a.put(it.toJson()) } }.toString())
    }
    val live = if (full) Hub(File("out/panel-lleno"), "http://localhost:8199", "http://localhost:8199") { now }.also { it.retryPause = 5; it.loadCards(db) } else hub
    live.follow(Original.readDecks(Original.decks(decks)), Original.readMatches(Original.matches(matches)), GameLanguage.ES_ES)
    if (full) { live.refreshMeta(true); live.refreshReport(true) }
    val api = UiApi(live) { now }
    val phone = hashMapOf("auto" to false, "usage" to false, "overlay" to full)
    val calls = java.util.Collections.synchronizedList(ArrayList<String>())
    val s = HttpServer.create(InetSocketAddress(args[1].toInt()), 0)
    s.createContext("/") { x ->
        val path = x.requestURI.path
        val out: ByteArray = if (path == "/calls") calls.joinToString("\n").toByteArray() else if (path.startsWith("/call/")) {
            val m = path.removePrefix("/call/"); val body = x.requestBody.bufferedReader().readText(); val a = JSONObject(body)
            (api.handle(m, a) ?: when (m) {
                "device" -> JSONObject().put("restricted", true).put("overlay", phone["overlay"]).put("auto", phone["auto"]).put("usage", phone["usage"]).put("asksAlways", true).put("awake", false).put("version", "2.0")
                "autoOn", "autoOff" -> { phone["auto"] = m == "autoOn"; JSONObject().put("ok", true) }
                "openUsage" -> { phone["usage"] = true; JSONObject().put("ok", true) }
                "openOverlay" -> { phone["overlay"] = true; JSONObject().put("ok", true) }
                "loadGuide" -> { val d = live.deck(a.optString("id")) ?: live.metaDeck(a.optString("id")); JSONObject().put("ok", true).put("guideError", d?.let { live.refreshGuide(it, a.optBoolean("force")).also { _ -> live.refreshMatchups(d) } } ?: "") }
                "refreshMeta" -> JSONObject().put("event", "meta").put("problem", live.refreshMeta(true) ?: live.refreshReport(true) ?: "")
                "loadArena" -> JSONObject().put("event", "arena").put("problem", live.community.refreshArena(live.db, true) ?: "")
                else -> { calls += "$m $body"; JSONObject().put("ok", true) }
            }).toString().toByteArray()
        } else File("assets/ui/paneles.html").readText().replace("\"use strict\";", "\"use strict\";window.Native={call(m,a){const x=new XMLHttpRequest();x.open('POST','/call/'+m,false);x.send(a);if(m==='loadGuide'){const e=JSON.parse(x.responseText).guideError;setTimeout(()=>onNative('guide',{id:JSON.parse(a).id,...(e?{error:e}:{})}),400)}const r=JSON.parse(x.responseText);if(r.event)setTimeout(()=>onNative(r.event,r.problem?{error:r.problem}:{}),300);return x.responseText}};").toByteArray()
        x.responseHeaders.add("Content-Type", if (path.startsWith("/call/")) "application/json; charset=utf-8" else "text/html; charset=utf-8")
        x.sendResponseHeaders(200, out.size.toLong()); x.responseBody.use { it.write(out) }
    }
    s.start(); println("listo")
}
