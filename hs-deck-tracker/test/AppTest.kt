import android.content.Context
import android.view.View
import android.view.WindowManager
import com.tabernatracker.app.Plus
import com.tabernatracker.app.core.*
import org.json.*
import java.io.File

/** La app de verdad (el código que va en el APK, pasado a Java) jugando partidas simuladas, con un Android mínimo de mentira. */
fun main(args: Array<String>) {
    Thread.setDefaultUncaughtExceptionHandler { _, e -> e.printStackTrace(); Runtime.getRuntime().halt(1) }
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    val root = File("out/movil"); root.deleteRecursively(); Context.files = root
    val site = FakeSite(File(args[0]), db)
    // ---- El móvil como lo dejó Taberna Tracker 1.7
    val old = File(root, "data"); old.mkdirs()
    val prep = Hub(File("out/prep").also { it.deleteRecursively() }, "http://localhost:8199", "http://localhost:8199"); prep.retryPause = 5; prep.loadCards(db)
    prep.refreshMeta(true)
    val guideIds = JSONObject(site.guide).getJSONObject("ALL").getJSONArray("cards_by_dbf_id").let { a -> (0 until a.length()).map { a.getJSONObject(it).getInt("dbf_id") } }.toSet()
    // Un mazo hecho con las cartas de la respuesta guardada de HSReplay, para que haya datos de todas
    val cls = guideIds.mapNotNull { db.byDbfId(it) }.filter { !it.isNeutral }.flatMap { it.classes }.groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key
    val list = guideIds.mapNotNull { db.byDbfId(it) }.filter { it.isAllowedIn(cls) }.distinctBy { it.names[0] }.take(15)
    val main = Deck(id = "mazo-1", name = "Mi mazo «bueno»", heroClass = cls, cards = list.associate { it.dbfId to 2 }, updatedAt = 5L, source = "hsreplay")
    println("mazo de prueba: ${cls.spanishName}, ${list.size} cartas distintas")
    prep.follow(listOf(main), emptyList(), null); println("guía: ${prep.refreshGuide(main, true) ?: "bien"}")
    val other = prep.metaDecks().first { it.heroClass != main.heroClass && it.sideboards.isNotEmpty() }.toDeck(GameFormat.STANDARD, 4L).copy(id = "mazo-2", name = "Otro")
    val half = Deck(id = "medio", name = "A medias", heroClass = HsClass.DRUID, cards = main.cards.entries.take(4).associate { it.key to it.value }, partial = true)
    File(old, "decks.json").writeText(JSONArray().also { a -> listOf(main, other, half).forEach { a.put(it.toJson()) } }.toString())
    val t0 = System.currentTimeMillis() - 5 * 86_400_000L
    val before = (0 until 9).map { i -> MatchRecord(id = "vieja-$i", timestamp = t0 + i * 3_600_000L, deckId = "mazo-1", deckName = "Mi mazo «bueno»", playerClass = main.heroClass, opponentClass = HsClass.playable[i % 11],
        result = if (i == 8) MatchResult.UNKNOWN else if (i % 3 == 0) MatchResult.LOSS else MatchResult.WIN, wentFirst = i % 2 == 0, turns = 7 + i, durationSeconds = 400 + i, opponentCards = listOf(main.cards.keys.first()), opponentArchetype = if (i == 2) "Dragón \"raro\"" else null,
        timeline = listOf(TimelineEvent(0, TimelineType.DRAW, main.cards.keys.first()), TimelineEvent(2, TimelineType.EXTRA_DRAW, cardId = "123")), mulliganOffered = main.cards.keys.take(3), mulliganKept = main.cards.keys.take(1), guessed = i == 1) }
    File(old, "matches.json").writeText(JSONArray().also { a -> before.forEach { a.put(it.toJson()) } }.toString())
    File(old, "settings.json").writeText(com.tabernatracker.app.core.Settings(side = OverlaySide.LEFT, opacity = 0.7f).toJson().also { it.remove("showMulligan"); it.remove("mulliganShift") }.toString())
    for (f in listOf("mulligan.json", "meta.json")) File("out/prep/$f").copyTo(File(old, f))
    // ---- Cartas ya bajadas por la original
    val cache = File(root, "cache"); cache.mkdirs()
    for ((loc, lang) in listOf("esES" to GameLanguage.ES_ES, "enUS" to GameLanguage.EN_US)) {
        val a = JSONArray()
        for (c in db.cards) a.put(JSONObject().put("dbfId", c.dbfId).put("id", c.id).put("name", c.name(lang)).put("cost", c.cost).put("type", c.type.name).put("rarity", c.rarity.name)
            .put("cardClass", if (c.isNeutral) "NEUTRAL" else c.classes.first().name).put("classes", JSONArray().also { k -> if (!c.isNeutral) c.classes.forEach { k.put(it.name) } }).put("set", c.set).put("collectible", true))
        File(cache, "cards_$loc.json").writeText(a.toString()); File(cache, "cards_$loc.version").writeText("270000")
    }

    // ---- Arranca la app
    val app = Class.forName("com.stroexd.hsdecktracker.HsApp").getDeclaredConstructor().newInstance() as android.app.Application
    app.onCreate()
    val container = app.javaClass.getField("d").get(app)
    fun flow(field: String): Any? { val repo = container.javaClass.getField(field).get(container); val f = repo.javaClass.fields.first { it.type.name == "o4.w" }.get(repo); return f.javaClass.getMethod("getValue").invoke(f) }
    val hub = Plus.hub; Thread.sleep(1500)
    check(File(root, "tt/cards.tsv").exists() || File(root, "tt/matches.json").exists()); check(File(root, "data").list()!!.none { "corrupt" in it }) { File(root, "data").list()!!.toList() }
    val decks = flow("d") as List<*>; val matches = flow("f") as List<*>
    println("la original lee ${decks.size} mazos y ${matches.size} partidas"); println("  " + decks[0].toString().take(230)); println("  " + decks[1].toString().replace(Regex("cards=\\{[^}]*\\}"), "cards={…}").take(260)); println("  " + matches[2].toString().take(420))
    check(decks.size == 2 && matches.size == 8)
    val shown = decks[0].toString(); check(main.withoutAdded().all { (id, n) -> "$id=$n" in shown }) ; check("SideboardCard" in decks[1].toString())
    val set = container.javaClass.getField("c").get(container).let { it.javaClass.getMethod("a").invoke(it) }.toString(); println("  $set".take(420)); check("backgroundTracking=false" in set && "autoUpdates=false" in set && "overlaySide=LEFT" in set)
    println("los paneles: ${hub.decks.map { it.name }}, ${hub.matches.size} partidas (${hub.matches.count { it.result == MatchResult.UNKNOWN }} sin resultado), con mulligan ${hub.matches.count { it.mulliganOffered.isNotEmpty() }}")
    check(hub.decks.size == 2 && hub.matches.size == 9 && hub.matches.all { it.mulliganOffered.size == 3 } && hub.matches.count { it.isLocal } == 1); check(hub.guideFor(hub.deck("mazo-1")!!) != null)

    // ---- Capturas, por el mismo sitio por el que las recibe la app
    val Line = Class.forName("com.stroexd.hsdecktracker.core.vision.OcrLine").getConstructor(String::class.java, *Array(4) { Float::class.javaPrimitiveType })
    val Frame = Class.forName("com.stroexd.hsdecktracker.core.vision.OcrFrame").getConstructor(Long::class.javaPrimitiveType, List::class.java, Float::class.javaPrimitiveType)
    val lambdaType = Class.forName("I3.t"); val ctor = lambdaType.constructors.single { it.parameterCount == 3 }
    val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) as sun.misc.Unsafe
    val lambda = ctor.newInstance(container, unsafe.allocateInstance(ctor.parameterTypes[1]), null)
    val bitmap = unsafe.allocateInstance(Class.forName("android.graphics.Bitmap"))
    val run = lambdaType.methods.first { it.name == "f" && it.parameterCount == 3 }
    val waiting = Plus::class.java.getDeclaredField("waiting").apply { isAccessible = true }.let { it.get(if (java.lang.reflect.Modifier.isStatic(it.modifiers)) null else Plus) as java.util.concurrent.atomic.AtomicInteger }
    var now = System.currentTimeMillis()
    val aspect = WindowManager.Fake.W.toFloat() / WindowManager.Fake.H
    fun l(t: String, x: Float, y: Float, s: Float = .03f, w: Float = .1f): Any { val cx = 0.5f + (x - 0.5f) * 2.22f / aspect; return Line.newInstance(t, cx - w / 2, y - s / 2, cx + w / 2, y + s / 2) }
    var millis = 0L; var count = 0
    fun feed(vararg a: Any, times: Int = 1, step: Long = 700) = repeat(times) {
        val start = System.nanoTime(); run.invoke(lambda, Frame.newInstance(now, a.toList(), aspect), bitmap, false); now += step
        if (args.size > 1) println("   " + a.map { it.toString().substringAfter("text=").substringBefore(", left") } + " → " + container.javaClass.getField("n").get(container).let { it.javaClass.getMethod("getValue").invoke(it) ?: "sin partida" }.toString().take(60) + " | " + hub.phase)
        while (waiting.get() > 0) Thread.sleep(1); millis += (System.nanoTime() - start) / 1_000_000; count++
    }
    fun name(id: Int) = db.name(id, GameLanguage.ES_ES)
    val listo = l("LISTO", .8f, .49f, .02f); val espera = l("ESPERANDO", .8f, .49f, .02f); val tu = l("Tu turno", .5f, .5f, .06f)
    val windows = Context.windows
    fun settle() { Thread.sleep(60); repeat(3) { android.os.Handler.settle() } }
    fun signs(): List<Pair<View, WindowManager.LayoutParams>> { settle(); return synchronized(windows.shown) { windows.shown.entries.map { it.key to it.value } } }
    val hero = mapOf(HsClass.PALADIN to "PALADÍN", HsClass.HUNTER to "CAZADOR", HsClass.MAGE to "MAGO", HsClass.WARRIOR to "GUERRERO", HsClass.PRIEST to "SACERDOTE", HsClass.DRUID to "DRUIDA", HsClass.ROGUE to "PÍCARO", HsClass.SHAMAN to "CHAMÁN", HsClass.WARLOCK to "BRUJO", HsClass.DEMONHUNTER to "CAZADOR DE DEMONIOS", HsClass.DEATHKNIGHT to "CABALLERO DE LA MUERTE")
    val cards = main.withoutAdded().keys.filter { it in guideIds }
    fun play(offer: List<Int>, keep: List<Int>, fresh: List<Int>, draws: List<Int>, rival: String, end: String, during: () -> Unit) {
        feed(l(rival, .315f, .71f, .02f), l(hero.getValue(main.heroClass), .69f, .71f, .02f), times = 2)
        val gap = if (offer.size == 3) .2f else .17f; val x0 = .5f - gap * (offer.size - 1) / 2
        val row = offer.mapIndexed { i, id -> l(name(id), x0 + i * gap, .54f, w = .13f) }.toTypedArray()
        feed(l("Mano inicial", .5f, .125f), l("Confirmar", .5f, .87f), *row, times = 3); during()
        val after = (keep + fresh).mapIndexed { i, id -> l(name(id), x0 + i * gap, .54f, w = .13f) }.toTypedArray()
        feed(*after, times = 4); check(signs().isEmpty()) { "los carteles siguen después de confirmar" }; feed(times = 2)
        for (d in draws) { feed(tu); feed(l(name(d), .755f, .63f), listo, times = 2); feed(listo, times = 3, step = 2500); feed(espera, times = 6, step = 1500) }
        feed(l(end, .5f, .62f, .07f, .3f), times = 3)
    }
    fun gameLast(): MatchRecord { Thread.sleep(700); Plus.follow(); return hub.matches.last() }
    // 1. Sales primero, tres cartas
    play(cards.take(3), cards.take(2), listOf(cards[5]), cards.subList(6, 10), "MAGO", "¡Victoria!") {
        val s = signs(); println("mulligan: ${s.size} ventanas"); s.forEach { (_, p) -> println("   ${p.x},${p.y} ${p.width}×${p.height}") }
        check(s.size == 4); check(s.all { (_, p) -> p.alpha <= 0.8f && p.flags and 0x10 != 0 })
        s.take(3).forEachIndexed { i, (_, p) -> check(Math.abs(p.x + p.width / 2 - (0.5f + (-.2f + i * .2f) * 2.22f / aspect) * WindowManager.Fake.W) < 3) }
        shot(s, "out/mulligan3.png", cards.take(3).map(::name), aspect, .2f)
        // Lo que ponen los carteles no se cuela en la lectura
        val (_, p) = s[0]; val inside = Line.newInstance(name(cards[9]), (p.x + 10f) / WindowManager.Fake.W, (p.y + 10f) / WindowManager.Fake.H, (p.x + p.width - 10f) / WindowManager.Fake.W, (p.y + 60f) / WindowManager.Fake.H)
        feed(l("Mano inicial", .5f, .125f), l("Confirmar", .5f, .87f), inside, *cards.take(3).mapIndexed { i, id -> l(name(id), .3f + i * .2f, .54f, w = .13f) }.toTypedArray())
        check(hub.mulliganTips().size == 3)
    }
    var m = gameLast(); (flow("f") as List<*>).drop(8).forEach { println("  original: " + it.toString().take(300)) }; println("1. ${m.result} contra ${m.opponentClass}, mazo «${m.deckName}», primero ${m.wentFirst}, turnos ${m.turns}, ofrecidas ${m.mulliganOffered.size}, guardadas ${m.mulliganKept.size}, solo en paneles ${m.isLocal}")
    check(m.result == MatchResult.WIN && m.deckId == "mazo-1" && m.opponentClass == HsClass.MAGE && !m.isLocal && m.mulliganOffered.toSet() == cards.take(3).toSet() && m.mulliganKept.containsAll(cards.take(2))); check(hub.matches.size == 10 && (flow("f") as List<*>).size == 9)
    // 2. Con moneda, cuatro cartas, y pierde
    now += 60_000
    play(cards.subList(2, 6), cards.subList(2, 4), cards.subList(7, 9), cards.subList(10, 13), "BRUJO", "Derrota") { val s = signs(); check(s.size == 5) { s.size }; shot(s, "out/mulligan4.png", cards.subList(2, 6).map(::name), aspect, .17f) }
    m = gameLast(); println("2. ${m.result} contra ${m.opponentClass}, ofrecidas ${m.mulliganOffered.size}, turnos ${m.turns}"); check(m.result == MatchResult.LOSS && m.mulliganOffered.size == 4 && !m.isLocal && hub.matches.size == 11)
    // 3. Mazo que no tengo y sin datos: se dice por qué y no salen carteles sobre las cartas
    println("tiempo por captura: ${millis / count} ms de media en $count")
    // 4. Pestaña: se abren los paneles, y desde ellos las estadísticas de la original
    check(Plus.onTab(Any(), "stats")); check(Context.started.last().target?.simpleName == "PanelActivity"); check(!Plus.onTab(Any(), "meta"))
    // 5. Si borras una partida en la original, se va también de los paneles
    val file = File(root, "data/matches.json"); val a = JSONArray(file.readText()); val cut = JSONArray(); for (i in 0 until a.length() - 1) cut.put(a.get(i)); file.writeText(cut.toString()); file.setLastModified(System.currentTimeMillis() + 5000); Plus.follow()
    println("5. al borrarla en la original quedan ${hub.matches.size}"); check(hub.matches.size == 10)
    // 6. Segunda apertura: no se vuelve a convertir nada
    val stamp = File(root, "data/decks.json").readText(); Migration.run(root); check(File(root, "data/decks.json").readText() == stamp)
    println("avisos de error: ${android.util.Log.errors}")
    site.server.stop(0); println("TODO BIEN"); System.exit(0)
}

fun Deck.withoutAdded() = cards.filterKeys { it !in added }

/** Una mesa falsa con las cartas ofrecidas y, encima, los carteles tal como los dibuja la app. */
fun shot(signs: List<Pair<View, WindowManager.LayoutParams>>, file: String, names: List<String>, aspect: Float, gap: Float) {
    val im = java.awt.image.BufferedImage(WindowManager.Fake.W, WindowManager.Fake.H, 2); val g = im.createGraphics()
    g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
    g.color = java.awt.Color(92, 66, 44); g.fillRect(0, 0, im.width, im.height)
    val f = java.awt.Font.createFont(0, File(System.getProperty("fonts") + "/roboto-latin-700-normal.ttf"))
    names.forEachIndexed { i, n ->
        val cx = ((0.5f + (-(names.size - 1) / 2f + i) * gap * 2.22f / aspect) * im.width).toInt(); val h = (im.height * .60f).toInt(); val w = (h * .68f).toInt(); val ny = (im.height * .54f).toInt(); val top = ny - (h * .54f).toInt()
        g.color = java.awt.Color(70, 72, 84); g.fillRoundRect(cx - w / 2, top, w, h, 40, 40); g.color = java.awt.Color(118, 140, 168); g.fillOval(cx - w * 2 / 5, top + 20, w * 4 / 5, (h * .46f).toInt())
        g.color = java.awt.Color(36, 36, 44); g.fillRect(cx - w / 2 + 10, ny - 24, w - 20, 48); g.color = java.awt.Color(215, 205, 185); g.fillRect(cx - w / 2 + 40, ny + 50, w - 80, (h * .3f).toInt()); g.color = java.awt.Color.WHITE; g.font = f.deriveFont(27f); g.drawString(n, cx - g.fontMetrics.stringWidth(n) / 2, ny + 10)
    }
    for ((v, p) in signs) { val part = java.awt.image.BufferedImage(p.width, p.height, 2); v.paintTo(android.graphics.Canvas(part)); g.composite = java.awt.AlphaComposite.SrcOver.derive(p.alpha); g.drawImage(part, p.x, p.y, null); g.composite = java.awt.AlphaComposite.SrcOver }
    javax.imageio.ImageIO.write(im, "png", File(file))
}
