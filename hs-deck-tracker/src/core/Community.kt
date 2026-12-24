package com.tabernatracker.app.core

import org.json.JSONArray
import org.json.JSONObject

/** Número de clase que usa Hearthstone por dentro; en HSReplay, -4 es «otros mazos de Mago». */
internal fun classByNumber(number: Int): HsClass = when (number) {
    1 -> HsClass.DEATHKNIGHT
    2 -> HsClass.DRUID
    3 -> HsClass.HUNTER
    4 -> HsClass.MAGE
    5 -> HsClass.PALADIN
    6 -> HsClass.PRIEST
    7 -> HsClass.ROGUE
    8 -> HsClass.SHAMAN
    9 -> HsClass.WARLOCK
    10 -> HsClass.WARRIOR
    14 -> HsClass.DEMONHUNTER
    else -> HsClass.UNKNOWN
}

private fun JSONObject.number(key: String): Double? = optDouble(key, Double.NaN).takeUnless { it.isNaN() }

/** [share] y [rate], de 0 a 1. */
class ArchetypeStat(val id: Int, val heroClass: HsClass, val name: String, val games: Int, val share: Double, val rate: Double)

class Versus(val rate: Double, val games: Int)

/** Qué se juega en Estándar, cuánto gana y cómo le va contra cada rival. Bronce a Oro, últimos 7 días. */
class MetaReport(val archetypes: List<ArchetypeStat>, val versus: Map<Int, Map<Int, Versus>>, val fetchedAt: Long) {
    private val byId = archetypes.associateBy { it.id }
    fun archetype(id: Int): ArchetypeStat? = byId[id]

    fun toJson(): JSONObject {
        val list = JSONArray()
        for (a in archetypes) list.put(JSONArray().put(a.id).put(a.heroClass.name).put(a.name).put(a.games).put(a.share).put(a.rate))
        val rows = JSONObject()
        for ((mine, row) in versus) {
            val cells = JSONArray()
            for ((theirs, v) in row) cells.put(JSONArray().put(theirs).put(v.rate).put(v.games))
            rows.put(mine.toString(), cells)
        }
        return JSONObject().put("ts", fetchedAt).put("arch", list).put("versus", rows)
    }

    companion object {
        /** Con menos partidas, un cruce es casi azar. */
        const val MIN_GAMES = 100

        fun fromJson(o: JSONObject): MetaReport? {
            val list = o.optJSONArray("arch") ?: return null
            val archetypes = (0 until list.length()).map { i ->
                val a = list.getJSONArray(i)
                ArchetypeStat(a.getInt(0), HsClass.fromString(a.getString(1)), a.getString(2), a.getInt(3), a.getDouble(4), a.getDouble(5))
            }
            val versus = HashMap<Int, Map<Int, Versus>>()
            val rows = o.optJSONObject("versus") ?: JSONObject()
            for (key in rows.keys()) {
                val cells = rows.getJSONArray(key)
                versus[key.toInt()] = (0 until cells.length()).associate { i ->
                    cells.getJSONArray(i).let { it.getInt(0) to Versus(it.getDouble(1), it.getInt(2)) }
                }
            }
            return MetaReport(archetypes, versus, o.optLong("ts"))
        }

        fun parse(popularity: String, matchups: String?, names: Map<Int, String>, now: Long): MetaReport? {
            val data = JSONObject(popularity).optJSONObject("series")?.optJSONObject("data") ?: return null
            val archetypes = ArrayList<ArchetypeStat>()
            for (key in data.keys()) {
                val cls = HsClass.fromString(key)
                if (!cls.isPlayable) continue
                data.optJSONArray(key)?.mapObjects { it }.orEmpty().forEach { o ->
                    val id = o.optInt("archetype_id")
                    val rate = o.number("win_rate") ?: return@forEach
                    val name = if (id < 0) "Otros de ${cls.spanishName}" else names[id] ?: return@forEach
                    archetypes += ArchetypeStat(id, cls, name, o.optInt("total_games"), (o.number("pct_of_total") ?: 0.0) / 100, rate / 100)
                }
            }
            if (archetypes.isEmpty()) return null
            val versus = HashMap<Int, Map<Int, Versus>>()
            val rows = matchups?.let { JSONObject(it).optJSONObject("series")?.optJSONObject("data") } ?: JSONObject()
            for (key in rows.keys()) {
                val row = rows.optJSONObject(key) ?: continue
                val cells = HashMap<Int, Versus>()
                for (other in row.keys()) {
                    val cell = row.optJSONObject(other) ?: continue
                    val games = cell.optInt("total_games")
                    val rate = cell.number("win_rate") ?: continue
                    if (games >= MIN_GAMES) cells[other.toIntOrNull() ?: continue] = Versus(rate / 100, games)
                }
                if (cells.isNotEmpty()) versus[key.toIntOrNull() ?: continue] = cells
            }
            return MetaReport(archetypes.sortedByDescending { it.games }, versus, now)
        }
    }
}

/** Una opción de Descubrir: [picked], veces que la eligen cuando sale; [rate], victorias al elegirla. */
class ChoiceStat(val picked: Double, val rate: Double)

class ArenaCard(val rate: Double, val drawn: Double?, val played: Double?, val share: Double?, val games: Int)
class ArenaClass(val heroClass: HsClass, val rate: Double, val drafts: Int, val picked: Double, val sevenPlus: Double)
class ArenaGroup(val key: Int, val cards: List<Int>, val rate: Double)

class ArenaData(val cards: Map<Int, ArenaCard>, val classes: List<ArenaClass>, val groups: List<ArenaGroup>, val fetchedAt: Long) {
    fun toJson(): JSONObject {
        val a = JSONArray()
        for ((id, c) in cards) a.put(JSONArray().put(id).put(c.rate).put(c.drawn ?: -1.0).put(c.played ?: -1.0).put(c.share ?: -1.0).put(c.games))
        val b = JSONArray()
        for (c in classes) b.put(JSONArray().put(c.heroClass.name).put(c.rate).put(c.drafts).put(c.picked).put(c.sevenPlus))
        val g = JSONArray()
        for (x in groups) g.put(JSONArray().put(x.key).put(x.rate).put(x.cards.toJsonArray()))
        return JSONObject().put("ts", fetchedAt).put("cards", a).put("classes", b).put("groups", g)
    }

    companion object {
        private fun JSONArray.arrays(): List<JSONArray> = (0 until length()).mapNotNull { optJSONArray(it) }
        private fun JSONArray.known(i: Int): Double? = getDouble(i).takeIf { it >= 0 }

        fun fromJson(o: JSONObject): ArenaData? = ArenaData(
            o.optJSONArray("cards")?.arrays().orEmpty().associate { it.getInt(0) to ArenaCard(it.getDouble(1), it.known(2), it.known(3), it.known(4), it.getInt(5)) },
            o.optJSONArray("classes")?.arrays().orEmpty().map { ArenaClass(HsClass.fromString(it.getString(0)), it.getDouble(1), it.getInt(2), it.getDouble(3), it.getDouble(4)) },
            o.optJSONArray("groups")?.arrays().orEmpty().map { ArenaGroup(it.getInt(0), it.getJSONArray(2).toInts(), it.getDouble(1)) },
            o.optLong("ts"),
        ).takeIf { it.cards.isNotEmpty() }

        fun parse(cards: String, classes: String?, groups: String?, byId: Map<String, Card>, now: Long): ArenaData? {
            val rows = JSONObject(cards).optJSONObject("data")?.optJSONArray("ALL") ?: return null
            val result = LinkedHashMap<Int, ArenaCard>()
            rows.mapObjects { it }.forEach { o ->
                val card = byId[o.optString("card_id")] ?: return@forEach
                val rate = o.number("win_rate") ?: return@forEach
                result[card.dbfId] = ArenaCard(
                    rate / 100, o.number("drawn_win_rate")?.let { it / 100 }, o.number("played_win_rate")?.let { it / 100 },
                    o.number("popularity")?.let { it / 100 }, o.optInt("num_games"),
                )
            }
            if (result.isEmpty()) return null
            val classList = classes?.let { JSONObject(it).optJSONArray("data") }?.mapObjects { o ->
                val cls = classByNumber(o.optInt("deck_class"))
                val rate = o.number("win_rate")
                if (!cls.isPlayable || rate == null) null
                else ArenaClass(cls, rate / 100, o.optInt("num_drafts"), (o.number("pick_rate") ?: 0.0) / 100, (o.number("pct_7_plus") ?: 0.0) / 100)
            }.orEmpty()
            val groupList = groups?.let { JSONObject(it).optJSONObject("data")?.optJSONArray("ALL") }?.mapObjects { o ->
                val key = byId[o.optString("package_key_card_id")]
                val rate = o.number("win_rate")
                val list = o.optJSONArray("package_card_ids")
                if (key == null || rate == null) null
                else ArenaGroup(key.dbfId, (0 until (list?.length() ?: 0)).mapNotNull { byId[list!!.optString(it)]?.dbfId }, rate / 100)
            }.orEmpty()
            return ArenaData(result, classList.sortedByDescending { it.rate }, groupList.sortedByDescending { it.rate }, now)
        }
    }
}

/**
 * Estadísticas de la comunidad que HSReplay.net enseña sin cuenta. Descarga siempre desde el hilo de red (uno solo);
 * los datos se publican enteros, así que se pueden leer desde cualquier otro.
 */
class Community(private val store: Store, private val base: String, private val clock: () -> Long) {
    @Volatile var report: MetaReport? = null
        private set
    @Volatile var rising: List<MetaDeck> = emptyList()
        private set
    @Volatile var arena: ArenaData? = null
        private set
    @Volatile private var choices: Map<String, Pair<Long, Map<Int, ChoiceStat>>> = emptyMap()
    @Volatile private var byClass: Map<String, Pair<Long, Map<HsClass, Double>>> = emptyMap()
    @Volatile private var risingAt = 0L

    /** Espera entre intentos mientras HSReplay calcula. */
    var retryPause = 2_500L

    init {
        store.read("report.json")?.let { text ->
            val o = JSONObject(text)
            report = MetaReport.fromJson(o)
            rising = o.optJSONArray("rising")?.mapObjects(MetaDeck::fromJson).orEmpty()
            risingAt = o.optLong("risingTs")
        }
        store.read("arena.json")?.let { arena = ArenaData.fromJson(JSONObject(it)) }
        store.read("choices.json")?.let { text ->
            val o = JSONObject(text)
            choices = o.keys().asSequence().toList().associateWith { key ->
                val v = o.getJSONObject(key)
                val list = v.getJSONArray("c")
                v.optLong("ts") to (0 until list.length()).associate { i -> list.getJSONArray(i).let { it.getInt(0) to ChoiceStat(it.getDouble(1), it.getDouble(2)) } }
            }
        }
        store.read("classes.json")?.let { text ->
            val o = JSONObject(text)
            byClass = o.keys().asSequence().toList().associateWith { key ->
                val v = o.getJSONObject(key)
                val r = v.getJSONObject("r")
                v.optLong("ts") to r.keys().asSequence().toList().associate { HsClass.fromString(it) to r.getDouble(it) }
            }
        }
    }

    private fun type(format: GameFormat) = if (format == GameFormat.WILD) "RANKED_WILD" else "RANKED_STANDARD"
    private fun query(name: String, format: GameFormat, extra: String) =
        "$base/analytics/query/$name/?GameType=${type(format)}&LeagueRankRange=BRONZE_THROUGH_GOLD$extra"

    private fun fresh(at: Long, max: Long) = clock() - at < max

    // ---------- Arquetipos, enfrentamientos y mazos en alza (solo Estándar es público) ----------

    /** Bloquean. Devuelven un mensaje de error o null. */
    fun refreshReport(names: Map<Int, String>, force: Boolean): String? {
        if (!force && fresh(report?.fetchedAt ?: 0L, DAY / 2)) return null
        return try {
            // Sin «Region»: con él, HSReplay lo trata como consulta de pago
            val popularity = Http.getReady(query("archetype_popularity_distribution_stats_v2", GameFormat.STANDARD, "&TimeRange=LAST_7_DAYS"), retryPause)
            val matchups = Http.getReady(query("head_to_head_archetype_matchups_v2", GameFormat.STANDARD, "&TimeRange=LAST_7_DAYS"), retryPause)
            val next = popularity?.let { MetaReport.parse(it, matchups, names, clock()) } ?: return "HSReplay no ha devuelto datos. Prueba más tarde."
            report = next
            runCatching {
                Http.getReady("$base/analytics/query/trending_decks_by_popularity/", retryPause)?.let { body ->
                    rising = HsReplayParser.decks(body, names)
                    risingAt = clock()
                }
            }
            store.write("report.json", next.toJson().put("rising", JSONArray().also { a -> rising.forEach { a.put(it.toJson()) } }).put("risingTs", risingAt).toString())
            null
        } catch (e: Exception) {
            Http.explain(e)
        }
    }

    // ---------- Arena ----------

    fun refreshArena(db: CardDatabase, force: Boolean): String? {
        if (!force && fresh(arena?.fetchedAt ?: 0L, DAY)) return null
        return try {
            val cards = Http.getReady("$base/api/v1/arena/card_stats/free/", retryPause)
            val classes = runCatching { Http.getReady("$base/api/v1/arena/classes_stats/", retryPause) }.getOrNull()
            val groups = runCatching { Http.getReady("$base/api/v1/arena/card_packages/free/", retryPause) }.getOrNull()
            val next = cards?.let { ArenaData.parse(it, classes, groups, db.cards.associateBy { c -> c.id }, clock()) } ?: return "HSReplay no ha devuelto datos de Arena."
            arena = next
            store.write("arena.json", next.toJson().toString())
            null
        } catch (e: Exception) {
            Http.explain(e)
        }
    }

    // ---------- Descubrir ----------

    private fun key(id: Any, format: GameFormat) = "$id-${if (format == GameFormat.WILD) "W" else "S"}"

    /** Qué se elige al descubrir con esa carta. Nulo si no se ha pedido; vacío si HSReplay no tiene datos. */
    fun choices(dbfId: Int, format: GameFormat): Map<Int, ChoiceStat>? = choices[key(dbfId, format)]?.second

    /** Devuelve si ha llegado algo nuevo. */
    fun refreshChoices(ids: Collection<Int>, format: GameFormat): Boolean {
        var changed = false
        for (id in ids) {
            val key = key(id, format)
            if (fresh(choices[key]?.first ?: 0L, 5 * DAY)) continue
            val rows = try {
                Http.getReady(query("single_card_choices_by_winrate_v2", format, "&card_id=$id"), retryPause, attempts = 3)
                    ?.let { JSONObject(it).optJSONObject("series")?.optJSONObject("data")?.optJSONArray("ALL") }
            } catch (e: HttpError) {
                if (e.code == 429) break
                null
            } catch (e: Exception) {
                break
            }
            val table = rows?.mapObjects { it }.orEmpty().mapNotNull { o ->
                val rate = o.number("win_rate")
                val option = o.optInt("dbf_id")
                if (option <= 0 || rate == null) null else option to ChoiceStat((o.number("popularity") ?: 0.0) / 100, rate / 100)
            }.toMap()
            choices = (choices + (key to (clock() to table))).entries.sortedByDescending { it.value.first }.take(120).associate { it.key to it.value }
            changed = true
        }
        if (changed) {
            val o = JSONObject()
            for ((key, value) in choices) {
                val list = JSONArray()
                for ((id, c) in value.second) list.put(JSONArray().put(id).put(c.picked).put(c.rate))
                o.put(key, JSONObject().put("ts", value.first).put("c", list))
            }
            store.write("choices.json", o.toString())
        }
        return changed
    }

    // ---------- Un mazo contra cada clase ----------

    /** [deckId]: el identificador del mazo en HSReplay. */
    fun byClass(deckId: String, format: GameFormat): Map<HsClass, Double> = byClass[key(deckId, format)]?.second.orEmpty()

    fun refreshByClass(deckId: String, format: GameFormat): Boolean {
        val key = key(deckId, format)
        if (fresh(byClass[key]?.first ?: 0L, 2 * DAY)) return false
        val rates = HashMap<HsClass, Double>()
        try {
            val body = Http.getReady(query("single_deck_base_winrate_by_opponent_class_v2", format, "&TimeRange=LAST_30_DAYS&deck_id=$deckId"), retryPause, attempts = 3)
            val data = body?.let { JSONObject(it).optJSONObject("series")?.optJSONObject("data") } ?: JSONObject()
            for (name in data.keys()) {
                val cls = HsClass.fromString(name)
                val rate = data.optJSONArray(name)?.optJSONObject(0)?.number("winrate")
                if (cls.isPlayable && rate != null) rates[cls] = rate / 100
            }
        } catch (e: HttpError) {
            if (e.code == 429) return false
        } catch (e: Exception) {
            return false
        }
        byClass = (byClass + (key to (clock() to rates))).entries.sortedByDescending { it.value.first }.take(80).associate { it.key to it.value }
        val o = JSONObject()
        for ((k, value) in byClass) o.put(k, JSONObject().put("ts", value.first).put("r", JSONObject().also { r -> value.second.forEach { (cls, rate) -> r.put(cls.name, rate) } }))
        store.write("classes.json", o.toString())
        return true
    }

    companion object {
        const val DAY = 86_400_000L
    }
}
