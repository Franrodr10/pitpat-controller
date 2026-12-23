// Derivado en parte de "HS Deck Tracker for Android" (© stroexd y colaboradores, GPL-3.0). Modificado en diciembre de 2026.
package com.tabernatracker.app.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Deck(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val heroClass: HsClass,
    val format: GameFormat = GameFormat.STANDARD,
    val cards: Map<Int, Int> = emptyMap(),
    val sideboards: List<SideboardCard> = emptyList(),
    val heroDbfId: Int? = null,
    val updatedAt: Long = 0,
    /** Acompañantes que ha añadido la app: no van en el código que se copia. */
    val added: Set<Int> = emptySet(),
    /** Lista a medias: solo lleva las cartas que se han visto jugar. */
    val partial: Boolean = false,
    /** De dónde sale la lista: vacío si la pegaste tú, «juego» si se leyó en la colección, «hsreplay» o «visto». */
    val source: String = "",
) {
    val cardCount: Int get() = cards.values.sum()

    /** Código para pegar en Hearthstone, tal como llegó. */
    fun code(): String = DeckCode.encode(
        DeckDefinition(listOf(heroDbfId ?: heroClass.defaultHeroDbfId ?: 7), format, cards.filterKeys { it !in added }, sideboards),
    )

    fun withCompanions(db: CardDatabase): Deck {
        val missing = db.missingCompanions(cards)
        return if (missing.isEmpty()) this else copy(cards = cards + missing.associateWith { 1 }, added = added + missing)
    }

    /** Mismas cartas, aunque cambien nombre o aspecto de héroe. */
    fun sameList(other: Deck): Boolean = cards == other.cards && heroClass == other.heroClass

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("class", heroClass.name).put("code", code()).put("updated", updatedAt)
        .also { o -> if (partial) o.put("partial", true) }.also { o -> if (source.isNotEmpty()) o.put("source", source) }

    companion object {
        fun fromDefinition(definition: DeckDefinition, name: String?, db: CardDatabase, now: Long): Deck {
            val heroClass = detectClass(definition, db)
            return Deck(
                name = name?.trim()?.takeIf { it.isNotEmpty() } ?: "Mazo de ${heroClass.spanishName}",
                heroClass = heroClass,
                format = definition.format,
                cards = definition.cards,
                sideboards = definition.sideboards,
                heroDbfId = definition.heroes.firstOrNull(),
                updatedAt = now,
            ).withCompanions(db)
        }

        fun fromJson(o: JSONObject): Deck? {
            val definition = DeckCode.decodeOrNull(o.optString("code")) ?: return null
            return Deck(
                id = o.optString("id").ifEmpty { UUID.randomUUID().toString() },
                name = o.optString("name"),
                heroClass = HsClass.fromString(o.optString("class")),
                format = definition.format,
                cards = definition.cards,
                sideboards = definition.sideboards,
                heroDbfId = definition.heroes.firstOrNull(),
                updatedAt = o.optLong("updated"),
                partial = o.optBoolean("partial"),
                source = o.optString("source"),
            )
        }

        fun detectClass(definition: DeckDefinition, db: CardDatabase): HsClass {
            for (hero in definition.heroes) {
                HsClass.fromDefaultHeroDbfId(hero).takeIf { it.isPlayable }?.let { return it }
                db.heroes[hero]?.takeIf { it.isPlayable }?.let { return it }
            }
            val votes = HashMap<HsClass, Int>()
            for ((id, count) in definition.cards) {
                val card = db.byDbfId(id) ?: continue
                if (card.isNeutral) continue
                for (cls in card.classes) votes[cls] = (votes[cls] ?: 0) + count
            }
            return votes.entries.maxByOrNull { it.value }?.key ?: HsClass.UNKNOWN
        }
    }
}

class ParsedDeck(val name: String?, val definition: DeckDefinition)

/** Encuentra códigos de mazo en cualquier texto, con el nombre («### Mi mazo») que copia Hearthstone. */
object DeckTextParser {
    private val codeRegex = Regex("AAE[A-Za-z0-9+/]{6,}={0,2}")
    private val nameRegex = Regex("^\\s*###\\s*(.+?)\\s*$")

    fun parseAll(text: String): List<ParsedDeck> {
        val result = ArrayList<ParsedDeck>()
        var pendingName: String? = null
        for (line in text.split('\n')) {
            val name = nameRegex.find(line)
            if (name != null) {
                pendingName = name.groupValues[1]
                continue
            }
            if (line.trimStart().startsWith("#")) continue
            for (match in codeRegex.findAll(line)) {
                val definition = DeckCode.decodeOrNull(match.value) ?: continue
                if (definition.cards.isEmpty()) continue
                result += ParsedDeck(pendingName, definition)
                pendingName = null
            }
        }
        return result
    }
}

internal fun <T : Any> JSONArray.mapObjects(transform: (JSONObject) -> T?): List<T> {
    val result = ArrayList<T>(length())
    for (i in 0 until length()) optJSONObject(i)?.let(transform)?.let { result += it }
    return result
}

internal fun JSONArray.toInts(): List<Int> = List(length()) { optInt(it) }
internal fun Collection<Int>.toJsonArray(): JSONArray = JSONArray().also { array -> forEach { array.put(it) } }
