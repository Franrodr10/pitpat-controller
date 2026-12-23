import com.tabernatracker.app.core.*
import com.tabernatracker.app.ocr.*
import org.json.*
import java.io.File
import javax.imageio.ImageIO

/** 1.3: resultados sin tocar nada, mazos que se guardan solos y filtros del panel. */
fun main(args: Array<String>) {
    Thread.setDefaultUncaughtExceptionHandler { _, e -> e.printStackTrace(); Runtime.getRuntime().halt(1) }
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    val site = FakeSite(File(args[0]), db); val dir = File("out/autodata"); dir.deleteRecursively(); var now = 1_800_000_000_000L
    val h = Hub(dir, "http://localhost:8199", "http://localhost:8199") { now }; h.loadCards(db); h.retryPause = 5; h.onNetwork = { it() }; h.capture.active = true
    fun l(t: String, x: Float, y: Float, s: Float = .03f, w: Float = .1f) = OcrLine(t, x - w / 2, y - s / 2, x + w / 2, y + s / 2)
    fun name(id: Int) = db.name(id, GameLanguage.ES_ES)
    fun feed(vararg a: OcrLine, times: Int = 1, step: Long = 700) = repeat(times) { h.onFrame(OcrFrame(now, a.toList(), 2.22f)); now += step }
    val listo = l("LISTO", .8f, .49f, .02f); val espera = l("ESPERANDO", .8f, .49f, .02f); val tu = l("Tu turno", .5f, .5f, .06f)
    fun picker(deck: String) = feed(l("Jugar en estándar", .3f, .03f, .04f), l(deck, .79f, .68f), l("Jugar en", .79f, .82f, .05f), l("estándar", .79f, .88f, .05f), times = 2)
    val pool = db.cards.filter { it.classes == setOf(HsClass.HUNTER) && it.set in setOf("CORE", "TIME_TRAVEL", "THE_LOST_CITY", "EMERALD_DREAM") && it.rarity != Rarity.LEGENDARY }.distinctBy { it.names[0] }
    fun play(hand: List<Int>, draws: List<Int>, rival: String = "MAGO", me: String = "CAZADOR", life: Pair<String, String>? = null, end: () -> Unit) {
        feed(l(rival, .315f, .71f, .02f), l(me, .69f, .71f, .02f)); val row = hand.mapIndexed { i, id -> l(name(id), .3f + i * .2f, .54f) }.toTypedArray()
        feed(l("Mano inicial", .5f, .125f), l("Confirmar", .5f, .87f), *row, times = 2); feed(*row, times = 3); feed(times = 2)
        val v = arrayOf(l("30", .545f, .8f), l("30", .545f, .2f))
        for ((i, d) in draws.withIndex()) { feed(tu, *v); feed(l(name(d), .755f, .63f), listo, *(if (i == 0) v else emptyArray()), times = 2); feed(listo, times = 4, step = 2500); feed(espera, times = 6, step = 1500) }
        life?.let { feed(l(it.first, .545f, .8f), l(it.second, .545f, .2f)) }
        end()
    }
    val c = pool.map { it.dbfId }
    // 1. Una sola captura de «¡Victoria!», y por el vistazo rápido
    picker("Caza mayor"); check(h.overlay().deckName == "Caza mayor") { h.overlay().deckName }
    play(c.take(3), c.subList(3, 7)) { feed(times = 1); check(h.watchingEnd); check(h.onCenter(OcrFrame(now, listOf(l("iVictoria!", .5f, .62f, .07f, .3f)), 2.22f))) }
    check(h.matches.single().let { it.result == MatchResult.WIN && it.deckName == "Caza mayor" && !it.guessed }); val d1 = h.decks.single(); println("1. ${h.overlay().status} · mazo «${d1.name}» a medias con ${d1.cardCount} cartas"); check(d1.partial && d1.cardCount == 7)
    // 2. Derrota en una sola lectura completa; el mazo se va completando
    now += 60_000; picker("Caza mayor"); play(c.subList(5, 8), c.subList(8, 12), rival = "BRUJO") { feed(l("¡Derrota!", .5f, .62f, .07f, .3f)) }
    check(h.matches.size == 2 && h.matches.last().result == MatchResult.LOSS && h.decks.single().cardCount == 12 && h.matches.all { it.deckId == d1.id }); println("2. ${h.overlay().status} · ahora ${h.decks.single().cardCount} cartas")
    // 3. Se toca tan rápido que no se lee: al ver el menú se cierra sin mezclarse con la siguiente
    now += 60_000; play(c.take(3), c.subList(3, 6)) { feed(l("Buscando oponente", .5f, .3f), times = 2) }
    check(h.matches.size == 3 && h.matches.last().result == MatchResult.UNKNOWN && !h.inGame); val before = h.overlay().session; check(before.wins == 1 && before.losses == 1); println("3. ${h.overlay().status}; marcador ${before.wins}–${before.losses}")
    // 4. Igual, pero directamente a otra partida; y esta se deduce por la vida
    play(c.take(3), c.subList(3, 6)) { }; play(c.take(3), c.subList(3, 5), rival = "PÍCARO", life = "12" to "-2") { feed(l("Mi colección", .5f, .95f), times = 2) }
    h.matches.drop(3).forEach { println("   ${it.result} ${it.opponentClass} t${it.turns} ${it.guessed}") }
    check(h.matches.size == 5 && h.matches[3].result == MatchResult.UNKNOWN && h.matches[3].turns!! <= 4 && h.matches[4].result == MatchResult.WIN && h.matches[4].guessed && h.matches[4].opponentClass == HsClass.ROGUE); println("4. deducida: ${h.matches[4].result}, turnos ${h.matches[4].turns}")
    // 5. El rival se rinde nada más empezar: también cuenta
    now += 60_000; picker("Caza mayor"); feed(l("DRUIDA", .315f, .71f, .02f), l("CAZADOR", .69f, .71f, .02f)); feed(l("Mano inicial", .5f, .125f), l("Confirmar", .5f, .87f), l(name(c[0]), .3f, .54f), l(name(c[1]), .5f, .54f), times = 2); feed(l("¡Victoria!", .5f, .62f, .07f, .3f)); check(h.matches.size == 6 && h.matches.last().result == MatchResult.WIN); println("5. rendición al principio: contada")
    // 6. El código pegado completa el mazo y conserva su historial
    val full = LinkedHashMap<Int, Int>(); c.take(15).forEach { full[it] = 2 }; h.importDecks("### Caza mayor\n" + DeckCode.encode(DeckDefinition(listOf(31), GameFormat.STANDARD, full))); check(h.decks.single().let { it.id == d1.id && !it.partial && it.cardCount == 30 }); println("6. completado con el código; ${h.deckMatches(d1.id).size} partidas conservadas")
    // 7. Leer un mazo en la colección, en dos trozos de lista
    val w = db.cards.filter { it.classes == setOf(HsClass.WARLOCK) && it.set == "CORE" }.distinctBy { it.names[0] }.map { it.dbfId }.filter { db.byDbfId(it)!!.rarity != Rarity.LEGENDARY }.take(15); check(w.size == 15)
    fun tray(ids: List<Int>) = arrayOf(l("Brujo de fuego", .86f, .06f, .03f, .14f), l("30/30", .84f, .95f)) + ids.flatMapIndexed { i, id -> listOf(OcrLine(name(id), .79f, .13f + i * .07f, .79f + .008f * name(id).length, .16f + i * .07f), l("2", .955f, .145f + i * .07f, .025f, .01f)) } + l("Coste", .1f, .3f)
    now += 30_000; feed(*tray(w.take(9)), times = 2); println("7. ${h.overlay().deckName}: ${h.overlay().status}"); check(h.readingDeck); feed(*tray(w.drop(7)), times = 2); check(h.decks.size == 2 && h.decks[1].let { it.name == "Brujo de fuego" && it.heroClass == HsClass.WARLOCK && it.cardCount == 30 && !it.partial }) { h.decks.map { it.name to it.cardCount } }; println("   ${h.overlay().status}: ${h.decks[1].name}"); feed(*tray(w.take(9)), times = 3); feed(times = 5); check(h.decks.size == 2)
    // 8. Mazo del meta sin guardar: se guarda con el nombre que le has puesto
    h.refreshMeta(true); val m = h.metaDecks().filter { it.sideboards.isEmpty() && it.heroClass == HsClass.PALADIN }.maxByOrNull { it.games }!!; val mc = m.cards.keys.toList()
    picker("Pala"); play(mc.take(3), mc.subList(3, 8), me = "PALADÍN") { feed(l("¡Victoria!", .5f, .62f, .07f, .3f)) }; val saved = h.decks.last(); println("8. «${saved.name}» ${saved.cardCount} cartas, fuente ${saved.source}"); check(saved.name == "Pala" && saved.source == "hsreplay" && saved.cardCount == 30 && h.matches.last().deckId == saved.id)
    // 9. Corregir con un toque
    h.fixLast(); check(h.matches.last().result == MatchResult.LOSS); h.fixLast()
    // 10. Panel: filtros cruzados
    val api = UiApi(h) { now }
    fun stats(vararg f: Pair<String, Any>) = api.handle("stats", JSONObject().also { o -> f.forEach { (k, v) -> o.put(k, v) } })!!
    fun games(o: JSONObject) = o.getJSONObject("overall").getInt("games")
    val all = stats(); println("10. todo ${games(all)}, sin resultado ${all.getInt("unknown")}, deducidas ${all.getInt("guessed")}; héroes ${all.getJSONArray("heroes").length()}"); check(games(all) == 5 && all.getInt("unknown") == 2 && all.getInt("guessed") == 1)
    check(games(stats("hero" to "PALADIN")) == 1 && games(stats("rival" to "WARLOCK")) == 1 && games(stats("deckId" to d1.id)) == 4 && games(stats("deckId" to d1.id, "rival" to "WARLOCK", "days" to 1)) == 1 && games(stats("from" to now + 1000)) == 0 && games(stats("days" to 1)) == 5)
    now += 3 * 86_400_000L; check(games(stats("days" to 1)) == 0 && games(stats("days" to 7)) == 5); check(api.handle("matches", JSONObject().put("hero", "PALADIN"))!!.getInt("total") == 1)
    val again = Hub(dir, "http://localhost:8199", "http://localhost:8199") { now }; again.loadCards(db); check(again.decks.size == 3 && again.matches.size == 7 && again.matches.count { it.guessed } == 1)
    // 11. Con capturas de verdad: el nombre del mazo junto al botón de jugar
    if (args.size > 1) { System.load(File("out/x64/libhsocr.so").absolutePath); val reader = TextReader(File("assets/ocr/det.onnx").readBytes(), File("assets/ocr/rec.onnx").readBytes(), File("assets/ocr/dict.txt").readLines(), 2)
        for ((file, want) in listOf("pixel_ranked_standard.png" to "hemet", "z3_ranked_wild.jpg" to "Wild Token")) { val im = ImageIO.read(File(args[1], file)); val px = im.getRGB(0, 0, im.width, im.height, null, 0, im.width); val lines = reader.read(ArgbImage(px, im.width, im.height)); val menu = MenuWatcher(); val index = db.nameIndex(GameLanguage.EN_US); repeat(2) { menu.onFrame(OcrFrame(now, lines, im.width.toFloat() / im.height), index, emptySet()) }; println("11. $file → ${menu.pickedName}"); check(menu.pickedName == want) } }
    site.server.stop(0); println("OK"); System.exit(0)
}
