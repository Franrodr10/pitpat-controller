import com.tabernatracker.app.core.*
import org.json.*
import java.io.File
import java.io.StringWriter

/** Lo nuevo de la 1.2 contra el sitio de mentira: mazos al día, niveles, versiones nuevas, Descubrir, Arena, reloj, secretos y cartas nuevas. */
fun main(args: Array<String>) {
    Thread.setDefaultUncaughtExceptionHandler { _, e -> e.printStackTrace(); Runtime.getRuntime().halt(1) }
    val fx = File(args[0]); val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    // La base se escribe igual que se lee
    val w = StringWriter(); db.write(w); val copy = CardDatabase.read(w.toString().reader().buffered())
    check(copy.cards.size == db.cards.size && copy.heroes == db.heroes && copy.cards.indices.all { i -> val a = copy.cards[i]; val b = db.cards[i]; a.dbfId == b.dbfId && a.cost == b.cost && a.classes == b.classes && a.names.contentEquals(b.names) && a.rarity == b.rarity && a.discovers == b.discovers && a.secret == b.secret && a.set == b.set })
    println("base: ida y vuelta bien")
    val site = FakeSite(fx, db); val dir = File("out/crowddata"); dir.deleteRecursively(); var now = 1_800_000_000_000L
    fun hub() = Hub(dir, "http://localhost:8199", "http://localhost:8199") { now }.also { it.loadCards(db); it.retryPause = 5 }
    val h = hub(); val api = UiApi(h) { now }
    // 1. Mazos
    check(h.refreshMeta(false) == null) { "mazos" }; println("mazos: ${h.metaDecks().size}, ${h.metaDecks().count { it.archetype != null }} con nombre"); check(h.metaDecks().size == 31)
    val calls = site.calls.toList(); check(calls.none { "Region" in it } && calls.any { "CURRENT_PATCH" in it } && calls.any { "LAST_30_DAYS" in it })
    site.calls.clear(); h.refreshMeta(false); check(site.calls.isEmpty()) { "aún está al día" }
    now += 13 * 3_600_000L; h.refreshMeta(false); check(site.calls.any { "list_decks" in it }) { "medio día después se renueva solo" }
    site.down = true; now += 13 * 3_600_000L; println("sin servicio: ${h.refreshMeta(false)}"); check(h.metaDecks().size == 31) { "no pierde lo que había" }; site.down = false
    // 2. Cartas extra (E.T.C.): el código que se copia lleva las suyas
    val raw = JSONObject(site.decks).getJSONObject("series").getJSONObject("data"); var extras = 0
    for (k in raw.keys()) raw.getJSONArray(k).let { a -> for (i in 0 until a.length()) { val o = a.getJSONObject(i); val m = h.metaDecks().first { it.id == o.getString("deck_id") }
        check(HsReplayDeckId.of(m.cards, m.sideboards, db) == m.id) { "id ${m.id}" }; if (m.sideboards.isNotEmpty()) { extras++; val back = DeckCode.decodeOrNull(m.toDeck(GameFormat.STANDARD, 0).code())!!; check(back.sideboards.toSet() == m.sideboards.toSet() && back.cards == m.cards) } } }
    println("mazos con cartas extra: $extras, códigos bien"); check(extras >= 6)
    // 3. Niveles y enfrentamientos
    check(h.refreshReport(false) == null); val rep = h.community.report!!; val top = rep.archetypes.filter { it.id > 0 }.maxByOrNull { it.rate }!!
    println("arquetipos: ${rep.archetypes.size}; mejor ${top.name} ${Hub.percent(top.rate)}; en alza ${h.community.rising.size}"); check(rep.versus[top.id]!!.values.count { it.rate >= .5 } > rep.versus[top.id]!!.size * 9 / 10); check(rep.versus.values.all { r -> r.values.all { it.games >= 100 } })
    val tiers = api.handle("tiers", JSONObject())!!.getJSONArray("list"); check(tiers.length() > 20 && tiers.getJSONObject(0).getInt("id") == top.id); check(api.handle("archetype", JSONObject().put("id", top.id))!!.getJSONArray("versus").length() > 5)
    val up = api.handle("rising", JSONObject())!!.getJSONArray("decks"); check(up.length() == 30 || up.length() == h.community.rising.size); check(!api.handle("metaDeck", JSONObject().put("id", up.getJSONObject(0).getString("id")))!!.has("missing"))
    // 4. Versión más jugada de un mazo guardado
    val meta = h.metaDecks().filter { (it.archetypeId ?: 0) > 0 && it.sideboards.isEmpty() && it.cards.values.sum() == 30 }.groupBy { it.archetypeId }.values.map { l -> l.maxByOrNull { it.games }!! }.first { m -> h.metaDecks().filter { it.archetypeId == m.archetypeId }.maxByOrNull { it.games } === m }
    val old = meta.cards.toMutableMap(); val cut = old.entries.first { it.value == 2 }.key; old.remove(cut); val odd = db.cards.first { it.isNeutral && it.rarity == Rarity.RARE && it.dbfId !in meta.cards }.dbfId; old[odd] = 2
    val mine = h.importDecks("### El mío\n" + DeckCode.encode(DeckDefinition(listOf(meta.heroClass.defaultHeroDbfId!!), GameFormat.STANDARD, old))).single()
    val n = h.newerVersion(mine)!!; println("versión nueva: +${n.adds.map { db.name(it.key, GameLanguage.ES_ES) }} -${n.cuts.map { db.name(it.key, GameLanguage.ES_ES) }}"); check(n.adds == mapOf(cut to 2) && n.cuts == mapOf(odd to 2))
    check(h.updateDeck(mine.id) && h.deck(mine.id)!!.let { it.name == "El mío" && it.cards == meta.cards } && h.newerVersion(h.deck(mine.id)!!) == null)
    val stored = hub(); check(stored.metaDecks().size == 31 && stored.community.report != null && stored.deck(mine.id)!!.cards == meta.cards && stored.community.rising.isNotEmpty()); println("todo guardado en disco")
    // 5. Partida: mulligan sin mazo guardado, reloj, Descubrir, secretos y cruces
    fun l(t: String, x: Float, y: Float, s: Float = .03f) = OcrLine(t, x - .05f, y - s / 2, x + .05f, y + s / 2)
    fun name(id: Int) = db.name(id, GameLanguage.ES_ES)
    val studies = 97377; val dh = LinkedHashMap<Int, Int>(); dh[studies] = 2; db.cards.filter { it.classes == setOf(HsClass.DEMONHUNTER) && it.set == "CORE" && it.dbfId != studies && it.rarity != Rarity.LEGENDARY }.distinctBy { it.names[0] }.take(14).forEach { dh[it.dbfId] = 2 }
    val g = hub(); g.onNetwork = { it() }; val d = g.importDecks("### Caza\n" + DeckCode.encode(DeckDefinition(listOf(56550), GameFormat.STANDARD, dh))).single(); println("mazo de prueba: ${d.cardCount}")
    fun feed(vararg a: OcrLine, times: Int = 1) = repeat(times) { g.onFrame(OcrFrame(now, a.toList(), 2.22f)); now += 500 }
    val hand = listOf(studies) + dh.keys.filter { it != studies }.take(2); val row = hand.mapIndexed { i, id -> l(name(id), .3f + i * .2f, .54f) }.toTypedArray()
    feed(l("MAGO", .315f, .71f, .02f), l("CAZADOR DE DEMONIOS", .69f, .71f, .02f)); feed(l("Mano inicial", .5f, .125f), l("Confirmar", .5f, .87f), *row, times = 3); feed(*row, times = 3); feed(times = 2)
    feed(l("Tu turno", .5f, .5f, .06f)); feed(l("LISTO", .8f, .49f, .02f), times = 24); var o = g.overlay(); println("reloj: ${o.clock?.seconds} s, mío=${o.clock?.mine}; mazo ${o.deckName} ${o.left}/${o.total}"); check(o.clock!!.mine && o.clock!!.seconds in 11..13 && o.deckKnown)
    val table = JSONObject(site.choices).getJSONObject("series").getJSONObject("data").getJSONArray("ALL"); val opts = listOf(0, 2, 5).map { table.getJSONObject(it) }
    val pick = opts.mapIndexed { i, c -> l(name(c.getInt("dbf_id")), .3f + i * .2f, .45f) }.toTypedArray(); feed(l("Elige una", .5f, .15f), l("LISTO", .8f, .49f, .02f), *pick, times = 2)
    o = g.overlay(); println("${o.picksTitle}: " + o.picks.joinToString { "${it.name} ${it.rate?.let(Hub::percent)} (${it.detail})${if (it.best) " ◄" else ""}" } + " — ${o.picksNote}"); check(o.picks.size == 3 && o.picks.all { it.rate != null } && o.picks.count { it.best } == 1)
    feed(l("LISTO", .8f, .49f, .02f), times = 5); check(g.overlay().picks.isEmpty()) { "se quita al elegir" }
    feed(l("ESPERANDO", .8f, .49f, .02f), times = 10); o = g.overlay(); println("tiempos: tú ${o.clock!!.mySeconds}, rival ${o.clock!!.theirSeconds}"); check(!o.clock!!.mine && o.clock!!.mySeconds in 14..17 && o.clock!!.theirSeconds in 3..5)
    println("secretos de Mago: " + o.secrets.joinToString { "${it.name} ${it.share?.let(Hub::percent)}" }); check(o.secrets.isNotEmpty())
    val was = o.deck.first { it.count == 2 }.chance!!; g.update { it.copy(oddsDraws = 3) }; val three = g.overlay().deck.first { it.count == 2 }.chance!!; println("robarla: 1 robo ${Hub.percent(was)}, 3 robos ${Hub.percent(three)}"); check(three > was * 2.5 && three < was * 3)
    // 6. Cartas nuevas a mitad de partida: no la corta
    val left = g.overlay().left; g.refreshAll(freeNetwork = true); println("cartas: ${db.cards.size} → ${g.db.cards.size}, versión ${g.db.version}"); check(g.db.version == "270000" && g.db.byDbfId(999001)!!.let { it.discovers && it.classes == setOf(HsClass.MAGE, HsClass.PRIEST) && it.names[2] == "Earwigs of Tomorrow" } && g.db.byDbfId(97377)!!.cost == 9 && g.db.heroes[999002] == HsClass.ROGUE)
    feed(l("Tu turno", .5f, .5f, .06f)); check(g.inGame && g.overlay().left == left); feed(l("Victoria", .5f, .5f, .08f), times = 3); check(g.matches.single().result == MatchResult.WIN); println("partida guardada: ${g.matches.single().turns} turnos")
    check(Hub.newestCards({ File("assets/cards.tsv").bufferedReader() }, dir).version == "270000"); site.calls.clear(); g.refreshAll(true); check(site.calls.none { "v1/270000" in it }) { "no vuelve a bajar" }
    site.noRedirect = true; check(CardUpdate(File(dir, "x"), "http://localhost:8199").latestVersion() == 270000) { "por el índice" }
    // 7. Arena
    now += 200_000; val three3 = db.cards.takeLast(900).filter { it.isNeutral && it.rarity == Rarity.COMMON }.take(3); val cards3 = three3.mapIndexed { i, c -> l(c.names[0], .25f + i * .22f, .5f) }.toTypedArray()
    feed(l("Elige una carta para tu mazo:", .5f, .12f), *cards3, times = 3); o = g.overlay(); println("${o.picksTitle}: " + o.picks.joinToString { "${it.name} ${it.rate?.let(Hub::percent)} ${it.detail}" }); check(o.picks.size == 3 && o.picks.all { it.rate != null })
    feed(times = 3); check(g.overlay().picks.isEmpty()); val page = db.cards.take(8).mapIndexed { i, c -> l(c.names[0], .2f + i % 4 * .18f, if (i < 4) .35f else .7f) }.toTypedArray(); feed(*page, times = 3); check(g.overlay().picks.isEmpty()) { "la colección no es la Arena" }
    val ar = UiApi(g) { now }.handle("arena", JSONObject().put("query", three3[0].names[0].take(6)))!!; check(ar.getJSONArray("classes").length() == 11 && ar.getJSONArray("cards").length() >= 1 && ar.getJSONArray("groups").length() == 20)
    // 8. Mulligan sin tener el mazo guardado
    val none = File("out/crowddata2"); none.deleteRecursively(); val s = Hub(none, "http://localhost:8199", "http://localhost:8199") { now }; s.loadCards(db); s.retryPause = 5; s.onNetwork = { it() }; s.refreshMeta(true)
    val m = s.metaDecks().first { it.sideboards.isEmpty() }; site.guide = JSONObject(site.guide).also { q -> q.getJSONObject("ALL").getJSONArray("cards_by_dbf_id").let { a -> m.cards.keys.forEachIndexed { i, id -> if (i < a.length()) a.getJSONObject(i).put("dbf_id", id) } } }.toString()
    val mh = m.cards.keys.take(4).mapIndexed { i, id -> l(name(id), .27f + i * .155f, .54f) }.toTypedArray(); s.onFrame(OcrFrame(now, listOf(l(m.heroClass.spanishName.uppercase(), .69f, .71f, .02f), l("BRUJO", .315f, .71f, .02f)), 2.22f)); repeat(3) { now += 500; s.onFrame(OcrFrame(now, listOf(l("Mano inicial", .5f, .125f), l("Confirmar", .5f, .87f)) + mh, 2.22f)) }
    o = s.overlay(); println("sin mazo guardado: ${o.deckName}; " + o.mulligan.joinToString { "${it.name} ${it.keep?.let(Hub::percent)}" }); check(o.mulligan.size == 4 && o.mulligan.any { it.keep != null })
    site.server.stop(0); println("OK"); System.exit(0)
}
