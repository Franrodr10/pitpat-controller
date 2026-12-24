// Derivado en parte de "HS Deck Tracker for Android" (© stroexd y colaboradores, GPL-3.0). Modificado en diciembre de 2026.
package com.tabernatracker.app.core

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** UNKNOWN: la partida se jugó, pero no se llegó a leer cómo acabó. No cuenta en los porcentajes. */
enum class MatchResult(val spanishName: String) { WIN("Victoria"), LOSS("Derrota"), DRAW("Empate"), UNKNOWN("Sin resultado") }

enum class MatchSource { TRACKER, AUTO }

enum class TimelineType { DRAW, RETURN, EXTRA_DRAW, OPPONENT_PLAY }

data class TimelineEvent(val turn: Int, val type: TimelineType, val dbfId: Int? = null, val cardId: String? = null)

data class MatchRecord(
    val id: String = UUID.randomUUID().toString(),
    val timestamp: Long,
    val deckId: String? = null,
    val deckName: String = "",
    val playerClass: HsClass = HsClass.UNKNOWN,
    val opponentClass: HsClass = HsClass.UNKNOWN,
    val result: MatchResult,
    val format: GameFormat = GameFormat.STANDARD,
    val wentFirst: Boolean? = null,
    val turns: Int? = null,
    val durationSeconds: Int? = null,
    val opponentCards: List<Int> = emptyList(),
    val opponentArchetype: String? = null,
    val source: MatchSource = MatchSource.AUTO,
    val timeline: List<TimelineEvent> = emptyList(),
    val mulliganOffered: List<Int> = emptyList(),
    val mulliganKept: List<Int> = emptyList(),
    /** Deducido por la vida de los héroes, sin leer «Victoria» o «Derrota». */
    val guessed: Boolean = false,
) {
    /** Solo la tienen los paneles: la original no la guardó. */
    val isLocal: Boolean get() = id.startsWith(Hub.LOCAL)

    /** Cartas propias que pasaron por la mano, sin las devueltas en el mulligan. */
    fun drawnCards(): List<Int> {
        val result = ArrayList<Int>()
        for (event in timeline) {
            val id = event.dbfId ?: continue
            if (event.type == TimelineType.DRAW) result += id
            if (event.type == TimelineType.RETURN) {
                val index = result.lastIndexOf(id)
                if (index >= 0) result.removeAt(index)
            }
        }
        return result
    }

    fun toJson(): JSONObject {
        val o = JSONObject()
            .put("id", id).put("ts", timestamp).put("deckName", deckName).put("class", playerClass.name)
            .put("opp", opponentClass.name).put("result", result.name).put("format", format.name).put("source", source.name)
            .put("oppCards", opponentCards.toJsonArray())
            .put("offered", mulliganOffered.toJsonArray()).put("kept", mulliganKept.toJsonArray())
        deckId?.let { o.put("deckId", it) }
        wentFirst?.let { o.put("first", it) }
        turns?.let { o.put("turns", it) }
        durationSeconds?.let { o.put("secs", it) }
        opponentArchetype?.let { o.put("oppDeck", it) }
        if (guessed) o.put("guessed", true)
        val events = JSONArray()
        for (e in timeline) {
            val item = JSONObject().put("t", e.turn).put("k", e.type.name)
            e.dbfId?.let { item.put("d", it) }
            e.cardId?.let { item.put("c", it) }
            events.put(item)
        }
        return o.put("timeline", events)
    }

    companion object {
        fun fromJson(o: JSONObject): MatchRecord? {
            val result = MatchResult.values().firstOrNull { it.name == o.optString("result") } ?: return null
            return MatchRecord(
                id = o.optString("id").ifEmpty { UUID.randomUUID().toString() },
                timestamp = o.optLong("ts"),
                deckId = o.optString("deckId").ifEmpty { null },
                deckName = o.optString("deckName"),
                playerClass = HsClass.fromString(o.optString("class")),
                opponentClass = HsClass.fromString(o.optString("opp")),
                result = result,
                format = GameFormat.fromName(o.optString("format")),
                wentFirst = if (o.has("first")) o.optBoolean("first") else null,
                turns = if (o.has("turns")) o.optInt("turns") else null,
                durationSeconds = if (o.has("secs")) o.optInt("secs") else null,
                opponentCards = o.optJSONArray("oppCards")?.toInts().orEmpty(),
                opponentArchetype = o.optString("oppDeck").ifEmpty { null },
                source = MatchSource.values().firstOrNull { it.name == o.optString("source") } ?: MatchSource.AUTO,
                timeline = o.optJSONArray("timeline")?.mapObjects { e ->
                    val type = TimelineType.values().firstOrNull { it.name == e.optString("k") } ?: return@mapObjects null
                    TimelineEvent(e.optInt("t"), type, if (e.has("d")) e.optInt("d") else null, e.optString("c").ifEmpty { null })
                }.orEmpty(),
                mulliganOffered = o.optJSONArray("offered")?.toInts().orEmpty(),
                mulliganKept = o.optJSONArray("kept")?.toInts().orEmpty(),
                guessed = o.optBoolean("guessed"),
            )
        }
    }
}

object DrawOdds {
    fun nextDraw(deckSize: Int, copies: Int): Double = if (deckSize <= 0 || copies <= 0) 0.0 else copies.toDouble() / deckSize

    /** Probabilidad de ver al menos una copia en los próximos robos. */
    fun within(deckSize: Int, copies: Int, draws: Int): Double {
        if (deckSize <= 0 || copies <= 0 || draws <= 0) return 0.0
        if (draws > deckSize - copies) return 1.0
        var miss = 1.0
        for (i in 0 until draws) miss *= (deckSize - copies - i).toDouble() / (deckSize - i)
        return 1.0 - miss
    }
}

data class WinRate(val wins: Int = 0, val losses: Int = 0, val draws: Int = 0) {
    val games: Int get() = wins + losses + draws

    /** Nulo sin partidas decididas. */
    val rate: Double? get() = if (wins + losses == 0) null else wins.toDouble() / (wins + losses)

    operator fun plus(result: MatchResult): WinRate = when (result) {
        MatchResult.WIN -> copy(wins = wins + 1)
        MatchResult.LOSS -> copy(losses = losses + 1)
        MatchResult.DRAW -> copy(draws = draws + 1)
        MatchResult.UNKNOWN -> this
    }

    fun toJson(): JSONObject = JSONObject().put("w", wins).put("l", losses).put("d", draws).put("games", games)
        .also { o -> rate?.let { o.put("rate", it) } }
}

/** Rendimiento de una carta en las partidas propias con un mazo. */
class CardStat(val dbfId: Int) {
    var offered = 0
    var keptCount = 0
    var kept = WinRate()
    var tossed = WinRate()
    var drawn = WinRate()
}

object StatsCalculator {
    fun overall(matches: List<MatchRecord>): WinRate {
        var rate = WinRate()
        for (m in matches) rate += m.result
        return rate
    }

    fun <K> groupRates(matches: List<MatchRecord>, key: (MatchRecord) -> K?): List<Pair<K, WinRate>> {
        val groups = LinkedHashMap<K, WinRate>()
        for (m in matches) {
            val k = key(m) ?: continue
            groups[k] = (groups[k] ?: WinRate()) + m.result
        }
        return groups.entries.map { it.key to it.value }.filter { it.second.games > 0 }.sortedByDescending { it.second.games }
    }

    fun rolling(matches: List<MatchRecord>, window: Int = 10): List<Double> {
        val sorted = matches.filter { it.result == MatchResult.WIN || it.result == MatchResult.LOSS }.sortedBy { it.timestamp }
        return sorted.indices.map { i ->
            val slice = sorted.subList(maxOf(0, i - window + 1), i + 1)
            slice.count { it.result == MatchResult.WIN }.toDouble() / slice.size
        }
    }

    fun streak(matches: List<MatchRecord>): Pair<MatchResult, Int>? {
        val sorted = matches.filter { it.result == MatchResult.WIN || it.result == MatchResult.LOSS }.sortedByDescending { it.timestamp }
        val first = sorted.firstOrNull() ?: return null
        return first.result to sorted.takeWhile { it.result == first.result }.size
    }

    /**
     * Guía de mulligan con tus partidas: por carta, victorias al quedártela, al devolverla y al robarla.
     * Una carta ofrecida dos veces en la misma partida cuenta una sola vez.
     */
    fun cardStats(matches: List<MatchRecord>): Map<Int, CardStat> {
        val stats = HashMap<Int, CardStat>()
        fun stat(id: Int) = stats.getOrPut(id) { CardStat(id) }
        for (m in matches) {
            val kept = m.mulliganKept.toSet()
            for (id in m.mulliganOffered.toSet()) {
                val s = stat(id)
                s.offered++
                if (id in kept) {
                    s.keptCount++
                    s.kept += m.result
                } else {
                    s.tossed += m.result
                }
            }
            for (id in m.drawnCards().toSet()) stat(id).let { it.drawn += m.result }
        }
        return stats
    }
}

enum class Advice { KEEP, MAYBE, TOSS }

/** Consejo para una carta del mulligan; [games] = 0 significa que solo se ha usado la regla general por coste. */
class MulliganHint(val dbfId: Int, val advice: Advice, val keptRate: Double?, val games: Int)

object MulliganGuide {
    /** Partidas mínimas quedándotela para fiarse de tus números antes que del coste. */
    const val MIN_GAMES = 8

    fun hints(offer: List<Int>, deckMatches: List<MatchRecord>, db: CardDatabase, onTheCoin: Boolean): List<MulliganHint> {
        val stats = StatsCalculator.cardStats(deckMatches)
        val average = StatsCalculator.overall(deckMatches).rate
        return offer.map { id ->
            val stat = stats[id]
            val rate = stat?.kept?.rate
            val games = stat?.kept?.let { it.wins + it.losses } ?: 0
            if (rate != null && average != null && games >= MIN_GAMES) {
                val advice = when {
                    rate >= average + 0.02 -> Advice.KEEP
                    rate <= average - 0.05 -> Advice.TOSS
                    else -> Advice.MAYBE
                }
                MulliganHint(id, advice, rate, games)
            } else {
                MulliganHint(id, byCost(db.byDbfId(id)?.cost ?: 0, onTheCoin), rate, games)
            }
        }
    }

    /** Según cuántos se la quedan. */
    fun byCrowd(keep: Double): Advice = when {
        keep >= 0.60 -> Advice.KEEP
        keep >= 0.35 -> Advice.MAYBE
        else -> Advice.TOSS
    }

    /** Regla general: barato se queda, caro se va. Con moneda cabe un maná más. */
    fun byCost(cost: Int, onTheCoin: Boolean): Advice = when {
        cost <= (if (onTheCoin) 3 else 2) -> Advice.KEEP
        cost <= (if (onTheCoin) 4 else 3) -> Advice.MAYBE
        else -> Advice.TOSS
    }
}

object MatchExporter {
    fun toCsv(matches: List<MatchRecord>, db: CardDatabase, language: GameLanguage): String {
        val format = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT)
        val out = StringBuilder("fecha;resultado;mazo;clase;clase_rival;mazo_rival;formato;primero;turnos;segundos;cartas_rival\n")
        for (m in matches.sortedBy { it.timestamp }) {
            val fields = listOf(
                format.format(Date(m.timestamp)), m.result.spanishName, m.deckName, m.playerClass.spanishName, m.opponentClass.spanishName,
                m.opponentArchetype.orEmpty(), m.format.spanishName, m.wentFirst?.let { if (it) "sí" else "no" }.orEmpty(),
                m.turns?.toString().orEmpty(), m.durationSeconds?.toString().orEmpty(),
                m.opponentCards.joinToString(", ") { db.name(it, language) },
            )
            out.append(fields.joinToString(";") { escape(it) }).append('\n')
        }
        return out.toString()
    }

    private fun escape(value: String): String =
        if (value.any { it == ';' || it == '"' || it == '\n' }) "\"" + value.replace("\"", "\"\"") + "\"" else value
}
