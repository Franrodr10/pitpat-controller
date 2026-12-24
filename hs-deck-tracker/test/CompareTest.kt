import android.content.Context
import com.tabernatracker.app.core.*
import org.json.*
import java.io.File

/** La misma partida en español con la app original y con la modificada: qué ve cada una. */
fun main(args: Array<String>) {
    Thread.setDefaultUncaughtExceptionHandler { _, e -> e.printStackTrace(); Runtime.getRuntime().halt(1) }
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    val root = File("out/comparar"); root.deleteRecursively(); Context.files = root
    val pool = db.cards.filter { it.classes == setOf(HsClass.HUNTER) && it.set in setOf("CORE", "TIME_TRAVEL", "THE_LOST_CITY", "EMERALD_DREAM") && it.rarity != Rarity.LEGENDARY }.distinctBy { it.names[0] }.map { it.dbfId }.take(15)
    val theirs = db.cards.filter { it.classes == setOf(HsClass.MAGE) && it.set == "CORE" }.distinctBy { it.names[0] }.map { it.dbfId }.take(8)
    File(root, "data").mkdirs(); File(root, "data/decks.json").writeText(Original.decks(listOf(Deck(id = "d", name = "Caza", heroClass = HsClass.HUNTER, cards = pool.associateWith { 2 }, updatedAt = 1)))); File(root, "data/settings.json").writeText(Original.settings(null))
    val cache = File(root, "cache"); cache.mkdirs()
    for ((loc, lang) in listOf("esES" to GameLanguage.ES_ES, "enUS" to GameLanguage.EN_US)) { val a = JSONArray(); for (c in db.cards) a.put(JSONObject().put("dbfId", c.dbfId).put("id", c.id).put("name", c.name(lang)).put("cost", c.cost).put("type", c.type.name).put("rarity", c.rarity.name).put("cardClass", if (c.isNeutral) "NEUTRAL" else c.classes.first().name).put("set", c.set).put("collectible", true)); File(cache, "cards_$loc.json").writeText(a.toString()); File(cache, "cards_$loc.version").writeText("1") }
    val app = Class.forName("com.stroexd.hsdecktracker.HsApp").getDeclaredConstructor().newInstance() as android.app.Application
    try { app.onCreate() } catch (e: NullPointerException) { /* sin JobScheduler */ }
    val container = app.javaClass.getField("d").get(app); Thread.sleep(2500)
    val Line = Class.forName("com.stroexd.hsdecktracker.core.vision.OcrLine").getConstructor(String::class.java, *Array(4) { Float::class.javaPrimitiveType })
    val Frame = Class.forName("com.stroexd.hsdecktracker.core.vision.OcrFrame").getConstructor(Long::class.javaPrimitiveType, List::class.java, Float::class.javaPrimitiveType)
    val type = Class.forName("I3.t"); val ctor = type.constructors.single { it.parameterCount == 3 }
    val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) as sun.misc.Unsafe
    val lambda = ctor.newInstance(container, unsafe.allocateInstance(ctor.parameterTypes[1]), null); val run = type.methods.first { it.name == "f" && it.parameterCount == 3 }
    val bitmap = unsafe.allocateInstance(Class.forName("android.graphics.Bitmap")); var now = System.currentTimeMillis()
    fun l(t: String, x: Float, y: Float, s: Float = .03f, w: Float = .1f): Any = Line.newInstance(t, x - w / 2, y - s / 2, x + w / 2, y + s / 2)
    fun feed(vararg a: Any, times: Int = 1, step: Long = 900) = repeat(times) { run.invoke(lambda, Frame.newInstance(now, a.toList(), 2.22f), bitmap, false); now += step }
    fun name(id: Int) = db.name(id, GameLanguage.ES_ES)
    for ((game, words) in listOf(Triple("CAZADORA", "MAGA", "¡Victoria!"), Triple("CAZADOR", "MAGO", "iVictoria!")).withIndex()) {
        now += 300_000
        feed(l(words.second, .315f, .71f, .02f), l(words.first, .69f, .71f, .02f), times = 2)
        val row = pool.take(3).mapIndexed { i, id -> l(name(id), .3f + i * .2f, .54f) }.toTypedArray()
        feed(l("Mano inicial", .5f, .125f), l("Confirmar", .5f, .87f), *row, times = 3); feed(*row, times = 4); feed(times = 3)
        for (t in 0 until 6) {
            feed(l("Tu turno", .5f, .5f, .06f)); feed(l(name(pool[3 + t]), .755f, .63f), l("LISTO", .8f, .49f, .02f), times = 2); feed(l("LISTO", .8f, .49f, .02f), times = 10)
            feed(l("ESPERANDO", .8f, .49f, .02f), times = 3); feed(l("ESPERANDO", .8f, .49f, .02f), l(name(theirs[t]), .2f, .5f), times = 3); feed(l("ESPERANDO", .8f, .49f, .02f), times = 8)
        }
        feed(l(words.third, .5f, .62f, .07f, .3f), times = 4); Thread.sleep(500)
        val saved = File(root, "data/matches.json").takeIf { it.exists() }?.let { Original.readMatches(it.readText()) }.orEmpty()
        if (saved.size <= game) println("${words.toList()}: no ha guardado la partida")
        else saved[game].let { m -> println("${words.toList()}: ${m.result} contra ${m.opponentClass}, turnos ${m.turns}, cartas del rival ${m.opponentCards.size} de 6, robos ${m.drawnCards().size} de 9, primero ${m.wentFirst}") }
    }
    System.exit(0)
}
