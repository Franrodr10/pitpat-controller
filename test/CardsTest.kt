import com.tabernatracker.app.core.*
import org.json.*
import java.io.File

/** Cartas nuevas de HearthstoneJSON: que entren con todo lo que hace falta para calcular sorteos, y que se guarden y se lean igual. */
fun main() {
    var bad = 0; fun check(what: String, ok: Boolean) { println((if (ok) "bien  " else "MAL   ") + what); if (!ok) bad++ }
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    val es = JSONArray(); val names = HashMap<Int, String>(); val texts = HashMap<Int, String>()
    es.put(JSONObject("""{"dbfId":999001,"id":"ZZZ_001","name":"Invocador nuevo","cost":3,"type":"MINION","rarity":"RARE","cardClass":"NEUTRAL","set":"CATACLYSM","attack":2,"health":4,"races":["PIRATE","BEAST"],"mechanics":["BATTLECRY"],"text":"[x]<b>Grito de batalla:</b>\nInvoca a un esbirro\naleatorio de coste\u00a02."}"""))
    names[999001] = "New Summoner"; texts[999001] = "[x]<b>Battlecry:</b> Summon\na random 2-Cost_minion."
    es.put(JSONObject("""{"dbfId":999002,"id":"ZZZ_002","name":"Dos de coste","cost":2,"type":"MINION","rarity":"COMMON","cardClass":"DEATHKNIGHT","set":"CATACLYSM","attack":2,"health":3,"race":"UNDEAD","mechanics":["TAUNT"],"text":"<b>Provocar</b>","runeCost":{"blood":1,"frost":0,"unholy":2}}"""))
    names[999002] = "Two Cost"; texts[999002] = "<b>Taunt</b>"
    es.put(JSONObject("""{"dbfId":999003,"id":"ZZZ_003","name":"Arma","cost":2,"type":"WEAPON","rarity":"COMMON","cardClass":"WARRIOR","set":"CATACLYSM","attack":3,"durability":2}""")); names[999003] = "Weapon"
    val next = CardUpdate.merge(db, es.toString(), emptyMap(), names, texts, "300000")
    val before = PoolCalculator(db).results(db.cards.last { it.names[2] == "Maze Guide" }.dbfId, HsClass.MAGE, false, PoolCalculator.STANDARD, emptyMap())[0].cards.size
    fun verify(d: CardDatabase, when_: String) {
        val c = d.byDbfId(999001)!!; val two = d.byDbfId(999002)!!
        check("$when_: ataque, vida, tipos y texto", c.attack == 2 && c.health == 4 && c.races == setOf("PIRATE", "BEAST") && c.text == "Grito de batalla: Invoca a un esbirro aleatorio de coste 2." && c.textEn == "Battlecry: Summon a random 2-Cost minion.")
        check("$when_: runas y durabilidad", two.runes == "BUU" && d.byDbfId(999003)!!.health == 2)
        val r = PoolCalculator(d).results(999001, HsClass.MAGE, false, PoolCalculator.STANDARD, emptyMap())
        // La de tres runas no puede salir al azar
        check("$when_: su sorteo se calcula (${r.firstOrNull()?.cards?.size} de $before)", r.size == 1 && r[0].cards.size == before && r[0].cards.none { it.dbfId == 999002 })
        check("$when_: Compañero animal sigue", d.token("NEW1_032")?.names?.get(0) == "Misha")
        check("$when_: ${d.cards.size} cartas", d.cards.size == db.cards.size + 3)
    }
    verify(next, "al bajarlas")
    val dir = File("out/cardsdir"); dir.deleteRecursively(); dir.mkdirs(); val f = File(dir, Hub.CARDS_FILE)
    f.bufferedWriter().use { next.write(it) }
    val bundled = { File("assets/cards.tsv").bufferedReader() }
    val again = Hub.newestCards(bundled, dir); check("se usa la bajada", again.version == "300000"); verify(again, "al abrir la app")
    // Lo que guardó la 1.3: solo once columnas
    f.writeText(f.readLines().joinToString("\n") { it.split('\t').take(12).joinToString("\t") })
    check("un archivo de la 1.3 se descarta", Hub.newestCards(bundled, dir).version == db.version)
    println(if (bad == 0) "TODO BIEN" else "$bad FALLOS"); if (bad > 0) System.exit(1)
}
