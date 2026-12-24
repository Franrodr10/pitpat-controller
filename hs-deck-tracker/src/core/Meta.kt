// Derivado en parte de "HS Deck Tracker for Android" (© stroexd y colaboradores, GPL-3.0). Modificado en diciembre de 2026.
package com.tabernatracker.app.core

import org.json.JSONArray
import org.json.JSONObject

/** Un mazo de los listados públicos de HSReplay.net. [winRate] va de 0 a 1. */
class MetaDeck(
    val id: String,
    val heroClass: HsClass,
    val cards: Map<Int, Int>,
    val sideboards: List<SideboardCard>,
    val archetype: String?,
    val winRate: Double?,
    val games: Int,
    /** Negativo o nulo: HSReplay no lo asigna a ningún arquetipo. */
    val archetypeId: Int? = null,
    /** Cuánto ha subido su popularidad, en puntos; solo en los mazos en alza. */
    val rise: Double? = null,
) {
    val displayName: String get() = archetype ?: "Mazo de ${heroClass.spanishName}"

    fun toDeck(format: GameFormat, now: Long): Deck =
        Deck(id = "meta-$id", name = displayName, heroClass = heroClass, format = format, cards = cards, sideboards = sideboards, updatedAt = now)

    fun toJson(): JSONObject {
        val list = JSONArray()
        for ((id, count) in cards) list.put(JSONArray().put(id).put(count))
        val side = JSONArray()
        for (s in sideboards) side.put(JSONArray().put(s.dbfId).put(s.count).put(s.ownerDbfId))
        return JSONObject().put("id", id).put("class", heroClass.name).put("cards", list).put("side", side).put("games", games)
            .also { o -> archetype?.let { o.put("name", it) } }
            .also { o -> winRate?.let { o.put("wr", it) } }
            .also { o -> archetypeId?.let { o.put("arch", it) } }
            .also { o -> rise?.let { o.put("rise", it) } }
    }

    companion object {
        fun fromJson(o: JSONObject): MetaDeck? {
            val cards = HsReplayParser.cardList(o.opt("cards")) ?: return null
            return MetaDeck(
                o.optString("id"), HsClass.fromString(o.optString("class")), cards, HsReplayParser.sideboards(o.opt("side")),
                o.optString("name").ifEmpty { null }, if (o.has("wr")) o.optDouble("wr") else null, o.optInt("games"),
                if (o.has("arch")) o.optInt("arch") else null, if (o.has("rise")) o.optDouble("rise") else null,
            )
        }
    }
}

object HsReplayParser {
    /** De sobra para adivinar el mazo del rival, y la app sigue arrancando al instante. */
    private const val MAX_DECKS = 1_200

    fun archetypes(json: String): Map<Int, String> {
        val trimmed = json.trim()
        val list = if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed).optJSONArray("results") ?: JSONArray()
        val result = HashMap<Int, String>()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val name = o.optString("name")
            if (o.has("id") && name.isNotEmpty() && !o.isNull("name")) result[o.optInt("id")] = name
        }
        return result
    }

    fun decks(json: String, archetypes: Map<Int, String>): List<MetaDeck> {
        val data = JSONObject(json).optJSONObject("series")?.optJSONObject("data") ?: return emptyList()
        val decks = ArrayList<MetaDeck>()
        for (key in data.keys()) {
            val heroClass = HsClass.fromString(key)
            val entries = data.optJSONArray(key) ?: continue
            for (i in 0 until entries.length()) {
                val o = entries.optJSONObject(i) ?: continue
                val cards = cardList(o.opt("deck_list")) ?: continue
                val rate = o.optDouble("win_rate", Double.NaN).let { if (it.isNaN()) null else if (it > 1.0) it / 100.0 else it }
                val archetype = if (o.isNull("archetype_id")) null else o.optInt("archetype_id")
                decks += MetaDeck(
                    // El listado de mazos en alza lo llama «shortid»
                    o.optString("deck_id").ifEmpty { o.optString("shortid") }, heroClass, cards, sideboards(o.opt("deck_sideboard")),
                    archetypes[archetype ?: 0], rate, o.optInt("total_games"), archetype, o.optDouble("popularity_delta", Double.NaN).takeUnless { it.isNaN() },
                )
            }
        }
        return decks.sortedByDescending { it.games }.take(MAX_DECKS)
    }

    /** HSReplay manda las listas como texto JSON dentro del JSON. */
    private fun array(value: Any?): JSONArray? = when (value) {
        is JSONArray -> value
        is String -> runCatching { JSONArray(value) }.getOrNull()
        else -> null
    }

    internal fun cardList(value: Any?): Map<Int, Int>? {
        val list = array(value) ?: return null
        val cards = LinkedHashMap<Int, Int>()
        for (i in 0 until list.length()) {
            val pair = list.optJSONArray(i) ?: continue
            val id = pair.optInt(0)
            if (id > 0) cards[id] = (cards[id] ?: 0) + pair.optInt(1, 1)
        }
        return cards.takeIf { it.isNotEmpty() }
    }

    /** HSReplay: [dueña, [carta, copias], …]. Guardado por la app: [carta, copias, dueña]. */
    internal fun sideboards(value: Any?): List<SideboardCard> {
        val list = array(value) ?: return emptyList()
        val result = ArrayList<SideboardCard>()
        for (i in 0 until list.length()) {
            val item = list.optJSONArray(i) ?: continue
            if (item.optJSONArray(1) != null) {
                for (j in 1 until item.length()) item.optJSONArray(j)?.let { result += SideboardCard(it.optInt(0), it.optInt(1, 1), item.optInt(0)) }
            } else if (item.length() == 3) {
                result += SideboardCard(item.optInt(0), item.optInt(1), item.optInt(2))
            }
        }
        return result
    }
}

class DeckPrediction(val deck: MetaDeck, val matched: Int, val seen: Int, val remaining: Map<Int, Int>)

object OpponentPredictor {
    fun predict(opponentClass: HsClass, seenCards: List<Int>, decks: List<MetaDeck>, limit: Int = 3): List<DeckPrediction> {
        if (seenCards.isEmpty()) return emptyList()
        val seen = seenCards.groupingBy { it }.eachCount()
        return decks.filter { opponentClass == HsClass.UNKNOWN || it.heroClass == opponentClass }
            .map { deck -> deck to seen.entries.sumOf { (id, count) -> minOf(deck.cards[id] ?: 0, count) } }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<MetaDeck, Int>> { it.second }.thenByDescending { it.first.games })
            .distinctBy { it.first.archetype ?: it.first.id }
            .take(limit)
            .map { (deck, matched) ->
                val remaining = LinkedHashMap(deck.cards)
                for ((id, count) in seen) {
                    val inDeck = deck.cards[id] ?: continue
                    if (inDeck > count) remaining[id] = inDeck - count else remaining.remove(id)
                }
                DeckPrediction(deck, matched, seenCards.size, remaining)
            }
    }
}
