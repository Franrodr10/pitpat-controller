import com.sun.net.httpserver.HttpServer
import com.tabernatracker.app.core.*
import org.json.*
import java.io.File
import java.net.InetSocketAddress

/** Sirve la interfaz real con los datos de la prueba, sustituyendo solo lo que hace Android. */
fun main(args: Array<String>) {
    val now = 1_800_000_000_000L
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    val live = args[1] == "1"
    val site = if (live) FakeSite(File(args[4]), db) else null
    val hub = Hub(File(args[0]), "http://localhost:8199", "http://localhost:8199") { now }; hub.loadCards(db); hub.retryPause = 5
    if (site != null) { hub.refreshMeta(true); hub.refreshReport(true); hub.decks.forEach { hub.refreshMatchups(it) }
        // Una versión vieja de un mazo del meta, para ver el aviso
        val m = hub.metaDecks().filter { d -> (d.archetypeId ?: 0) > 0 && d.sideboards.isEmpty() && d.cards.values.sum() == 30 && hub.metaDecks().filter { it.archetypeId == d.archetypeId }.maxByOrNull { it.games } === d }.first()
        val c = m.cards.toMutableMap(); repeat(2) { i -> val k = c.entries.first { it.value == 2 }.key; c.remove(k); c[db.cards.filter { it.isNeutral && it.rarity == Rarity.RARE && it.dbfId !in m.cards }[i].dbfId] = 2 }
        if (hub.decks.none { it.name == "Mi mazo de siempre" }) hub.importDecks("### Mi mazo de siempre\n" + DeckCode.encode(DeckDefinition(listOf(m.heroClass.defaultHeroDbfId!!), GameFormat.STANDARD, c))) 
        hub.refreshAll(false)
        // Un mazo a medias y partidas con otro héroe, sin resultado y deducidas
        val r = java.util.Random(8); val extra = JSONArray(); val hunter = db.cards.filter { it.classes == setOf(HsClass.HUNTER) && it.set == "CORE" }.distinctBy { it.names[0] }.take(9)
        val part = Deck(id = "medias", name = "Caza mayor", heroClass = HsClass.HUNTER, cards = hunter.associate { it.dbfId to 2 }, updatedAt = now, partial = true, source = "visto")
        repeat(17) { i -> extra.put(MatchRecord(id = "x$i", timestamp = now - i * 9_000_000L, deckId = "medias", deckName = "Caza mayor", playerClass = HsClass.HUNTER, opponentClass = HsClass.playable[r.nextInt(11)], result = if (i == 2) MatchResult.UNKNOWN else if (r.nextInt(10) < 6) MatchResult.WIN else MatchResult.LOSS, guessed = i == 4, wentFirst = i % 2 == 0, turns = 8, durationSeconds = 500).toJson()) }
        hub.restore(JSONObject().put("app", "taberna-tracker").put("decks", JSONArray().put(part.toJson())).put("matches", extra).toString()) }
    val api = UiApi(hub) { now }
    var accessibility = args[1] == "1"
    // La edición de compartir pantalla, con los permisos que se van dando
    val share: HashMap<String, Boolean>? = if (args.getOrNull(5) == "compartir") hashMapOf("auto" to false, "usage" to false, "overlay" to false) else null
    hub.capture.lines = listOf("Tu turno", "LISTO", "Seguir los pasos"); hub.capture.frames = if (accessibility) 412 else 0; hub.capture.readMillis = 380
    if (!accessibility) hub.capture.lines = emptyList()
    val s = HttpServer.create(InetSocketAddress(args[2].toInt()), 0)
    s.createContext("/") { x ->
        val path = x.requestURI.path
        val out: ByteArray = if (path.startsWith("/call/")) {
            val m = path.removePrefix("/call/"); val a = JSONObject(x.requestBody.bufferedReader().readText())
            (api.handle(m, a) ?: when (m) {
                "device" -> JSONObject().put("accessibility", accessibility).put("canUseAccessibility", share == null).put("auto", share?.get("auto") == true).put("usage", share?.get("usage") == true).put("asksAlways", true).put("awake", false).put("restricted", true).put("overlay", share?.get("overlay") == true).put("hearthstone", true).put("diagnosticsSize", 2400000).put("version", "1.7")
                "autoOn" -> { share!!["auto"] = true; JSONObject().put("ok", true) }
                "autoOff" -> { share!!["auto"] = false; JSONObject().put("ok", true) }
                "openUsage" -> { share!!["usage"] = true; JSONObject().put("ok", true) }
                "openOverlay" -> { share!!["overlay"] = true; JSONObject().put("ok", true) }
                "loadGuide" -> { val d = hub.deck(a.optString("id")) ?: hub.metaDeck(a.optString("id")); JSONObject().put("ok", true).put("guideError", d?.let { hub.refreshGuide(it, a.optBoolean("force")).also { _ -> hub.refreshMatchups(d) } } ?: "") }
                "refreshMeta" -> JSONObject().put("event", "meta").put("problem", hub.refreshMeta(true) ?: hub.refreshReport(true) ?: "")
                "loadArena" -> JSONObject().put("event", "arena").put("problem", hub.community.refreshArena(hub.db, true) ?: "")
                "updateCards" -> JSONObject().put("event", "cards").put("problem", hub.updateCards() ?: "")
                "paste" -> JSONObject().put("text", args.getOrElse(3) { "" })
                else -> JSONObject().put("ok", true)
            }).toString().toByteArray()
        } else File("assets/ui/index.html").readText().replace("\"use strict\";", "\"use strict\";window.Native={call(m,a){const x=new XMLHttpRequest();x.open('POST','/call/'+m,false);x.send(a);if(m==='loadGuide'){const e=JSON.parse(x.responseText).guideError;setTimeout(()=>onNative('guide',{id:JSON.parse(a).id,...(e?{error:e}:{})}),400)}const r=JSON.parse(x.responseText);if(r.event)setTimeout(()=>onNative(r.event,r.problem?{error:r.problem}:{}),300);return x.responseText}};").toByteArray()
        x.responseHeaders.add("Content-Type", if (path.startsWith("/call/")) "application/json; charset=utf-8" else "text/html; charset=utf-8")
        x.sendResponseHeaders(200, out.size.toLong()); x.responseBody.use { it.write(out) }
    }
    s.start(); println("listo")
}
