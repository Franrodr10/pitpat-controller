package com.tabernatracker.app.core

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.security.MessageDigest

/** Lo que hace la gente con una carta en un mazo, según HSReplay.net. Todo de 0 a 1, salvo los turnos. */
class CardMulligan(
    val dbfId: Int,
    /** Veces que se la quedan cuando se la ofrecen. */
    val keep: Double?,
    /** Victorias cuando acaba en la mano inicial. */
    val inHand: Double?,
    val drawn: Double?,
    val played: Double?,
    val turnPlayed: Double?,
)

/** De qué partidas salen los números: si el mazo tiene pocas, HSReplay responde con las de su arquetipo o su clase. */
enum class GuideScope { DECK, ARCHETYPE, CLASS }

/**
 * Guía de mulligan pública de un mazo: rangos de Bronce a Oro, contra todas las clases y saliendo primero o segundo.
 * Lo demás (otros rangos, clase rival, moneda) es de HSReplay Premium y no se pide.
 */
class MulliganData(
    val scope: GuideScope,
    val games: Int,
    val baseRate: Double?,
    val fetchedAt: Long,
    /** Nulo si es la lista exacta; si no, cuántas cartas comparte con el mazo consultado. */
    val sharedCards: Int?,
    val cards: Map<Int, CardMulligan>,
) {
    fun toJson(): JSONObject {
        val list = JSONArray()
        for (c in cards.values) {
            val o = JSONObject().put("d", c.dbfId)
            c.keep?.let { o.put("k", it) }
            c.inHand?.let { o.put("h", it) }
            c.drawn?.let { o.put("r", it) }
            c.played?.let { o.put("p", it) }
            c.turnPlayed?.let { o.put("t", it) }
            list.put(o)
        }
        return JSONObject().put("scope", scope.name).put("games", games).put("ts", fetchedAt).put("cards", list)
            .also { o -> baseRate?.let { o.put("base", it) } }
            .also { o -> sharedCards?.let { o.put("shared", it) } }
    }

    companion object {
        private fun JSONObject.number(key: String): Double? = optDouble(key, Double.NaN).takeUnless { it.isNaN() }
        private fun JSONObject.percent(key: String): Double? = number(key)?.let { it / 100.0 }

        fun fromJson(o: JSONObject): MulliganData? {
            val cards = o.optJSONArray("cards")?.mapObjects { c ->
                CardMulligan(c.optInt("d"), c.number("k"), c.number("h"), c.number("r"), c.number("p"), c.number("t"))
            }.orEmpty()
            if (cards.isEmpty()) return null
            return MulliganData(
                GuideScope.values().firstOrNull { it.name == o.optString("scope") } ?: GuideScope.DECK, o.optInt("games"), o.number("base"),
                o.optLong("ts"), if (o.has("shared")) o.optInt("shared") else null, cards.associateBy { it.dbfId },
            )
        }

        /** Respuesta de /api/v1/mulligan/. Nulo si no trae cartas. */
        fun parse(body: String, now: Long, sharedCards: Int?): MulliganData? {
            val all = JSONObject(body).optJSONObject("ALL") ?: return null
            val cards = all.optJSONArray("cards_by_dbf_id")?.mapObjects { c ->
                val id = c.optInt("dbf_id")
                if (id <= 0) null else CardMulligan(
                    id, c.percent("keep_percentage"), c.percent("opening_hand_winrate"), c.percent("winrate_when_drawn"),
                    c.percent("winrate_when_played"), c.number("avg_turn_played_on"),
                )
            }.orEmpty()
            if (cards.isEmpty()) return null
            val scope = when (all.optString("query_score_scope")) {
                "archetype" -> GuideScope.ARCHETYPE
                "class" -> GuideScope.CLASS
                else -> GuideScope.DECK
            }
            return MulliganData(scope, all.optInt("num_games"), all.percent("base_winrate"), now, sharedCards, cards.associateBy { it.dbfId })
        }
    }
}

/** Identificador de un mazo en HSReplay.net (el de /decks/…/), calculado a partir de sus cartas. */
object HsReplayDeckId {
    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"

    /** Nulo si alguna carta no está en la base. */
    fun of(cards: Map<Int, Int>, sideboards: List<SideboardCard>, db: CardDatabase): String? {
        val text = StringBuilder(join(cards.map { it.key to it.value }, db) ?: return null)
        for ((owner, list) in sideboards.groupBy { it.ownerDbfId }.toSortedMap()) {
            val ownerId = db.byDbfId(owner)?.id ?: return null
            text.append('/').append(ownerId).append(':').append(join(list.map { it.dbfId to it.count }, db) ?: return null)
        }
        val digest = MessageDigest.getInstance("MD5").digest(text.toString().toByteArray())
        var number = BigInteger(1, digest)
        val base = BigInteger.valueOf(ALPHABET.length.toLong())
        val result = StringBuilder()
        while (number.signum() > 0) {
            val parts = number.divideAndRemainder(base)
            result.append(ALPHABET[parts[1].toInt()])
            number = parts[0]
        }
        return result.toString()
    }

    /** HSReplay ordena los códigos con «_» por delante de letras y cifras. */
    private fun join(cards: List<Pair<Int, Int>>, db: CardDatabase): String? {
        val ids = ArrayList<String>()
        for ((dbfId, count) in cards) {
            val id = db.byDbfId(dbfId)?.id ?: return null
            repeat(count) { ids += id }
        }
        return ids.sortedBy { it.replace('_', ' ') }.joinToString(",")
    }
}
