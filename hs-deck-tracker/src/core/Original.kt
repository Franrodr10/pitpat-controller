package com.tabernatracker.app.core

import org.json.JSONArray
import org.json.JSONObject

/** Los archivos de datos de HS Deck Tracker for Android (kotlinx.serialization), leídos y escritos con org.json. */
object Original {
    fun decks(list: List<Deck>): String {
        val out = JSONArray()
        for (d in list) {
            if (d.partial) continue
            val cards = JSONObject()
            d.cards.filterKeys { it !in d.added }.forEach { (id, count) -> cards.put(id.toString(), count) }
            val boards = JSONArray()
            d.sideboards.forEach { boards.put(JSONObject().put("dbfId", it.dbfId).put("count", it.count).put("ownerDbfId", it.ownerDbfId)) }
            val o = JSONObject().put("id", d.id).put("name", d.name).put("heroClass", d.heroClass.name).put("format", d.format.name)
                .put("cards", cards).put("sideboards", boards).put("source", "USER").put("notes", "")
                .put("createdAt", d.updatedAt).put("updatedAt", d.updatedAt).put("favorite", false)
            d.heroDbfId?.let { o.put("heroDbfId", it) }
            out.put(o)
        }
        return out.toString()
    }

    fun readDecks(text: String): List<Deck> = JSONArray(text).mapObjects { o ->
        val cards = LinkedHashMap<Int, Int>()
        o.optJSONObject("cards")?.let { c -> for (key in c.keys()) key.toIntOrNull()?.let { cards[it] = c.optInt(key) } }
        Deck(
            id = o.optString("id"), name = o.optString("name"), heroClass = HsClass.fromString(o.optString("heroClass")),
            format = GameFormat.fromName(o.optString("format")), cards = cards,
            sideboards = o.optJSONArray("sideboards")?.mapObjects { s -> SideboardCard(s.optInt("dbfId"), s.optInt("count"), s.optInt("ownerDbfId")) }.orEmpty(),
            heroDbfId = if (o.has("heroDbfId")) o.optInt("heroDbfId") else null, updatedAt = o.optLong("updatedAt"),
        )
    }

    /** Las que se quedaron sin resultado no tienen sitio allí: siguen en los paneles. */
    fun matches(list: List<MatchRecord>): String {
        val out = JSONArray()
        for (m in list) {
            if (m.result == MatchResult.UNKNOWN) continue
            val events = JSONArray()
            for (e in m.timeline) {
                val item = JSONObject().put("t", e.turn).put("k", e.type.name)
                e.dbfId?.let { item.put("d", it) }
                e.cardId?.let { item.put("c", it) }
                events.put(item)
            }
            val o = JSONObject().put("id", m.id).put("timestamp", m.timestamp).put("deckName", m.deckName)
                .put("playerClass", m.playerClass.name).put("opponentClass", m.opponentClass.name).put("result", m.result.name).put("format", m.format.name)
                .put("opponentCards", m.opponentCards.toJsonArray()).put("source", if (m.source == MatchSource.AUTO) "LOG" else "TRACKER").put("notes", "").put("timeline", events)
            m.deckId?.let { o.put("deckId", it) }
            m.wentFirst?.let { o.put("wentFirst", it) }
            m.turns?.let { o.put("turns", it) }
            m.durationSeconds?.let { o.put("durationSeconds", it) }
            m.opponentArchetype?.let { o.put("opponentArchetype", it) }
            out.put(o)
        }
        return out.toString()
    }

    fun readMatches(text: String): List<MatchRecord> = JSONArray(text).mapObjects { o ->
        val result = MatchResult.values().firstOrNull { it.name == o.optString("result") } ?: return@mapObjects null
        MatchRecord(
            id = o.optString("id"), timestamp = o.optLong("timestamp"), deckId = o.optString("deckId").ifEmpty { null }, deckName = o.optString("deckName"),
            playerClass = HsClass.fromString(o.optString("playerClass")), opponentClass = HsClass.fromString(o.optString("opponentClass")),
            result = result, format = GameFormat.fromName(o.optString("format")), wentFirst = if (o.has("wentFirst")) o.optBoolean("wentFirst") else null,
            turns = if (o.has("turns")) o.optInt("turns") else null, durationSeconds = if (o.has("durationSeconds")) o.optInt("durationSeconds") else null,
            opponentCards = o.optJSONArray("opponentCards")?.toInts().orEmpty(), opponentArchetype = o.optString("opponentArchetype").ifEmpty { null },
            source = if (o.optString("source") == "LOG") MatchSource.AUTO else MatchSource.TRACKER,
            timeline = o.optJSONArray("timeline")?.mapObjects { e ->
                val type = TimelineType.values().firstOrNull { it.name == e.optString("k") } ?: return@mapObjects null
                TimelineEvent(e.optInt("t"), type, if (e.has("d")) e.optInt("d") else null, e.optString("c").ifEmpty { null })
            }.orEmpty(),
        )
    }

    /** Ajustes con los que arranca: sin accesibilidad ni autoactualización, que en esta versión no están. */
    fun settings(mine: Settings?): String {
        val o = JSONObject().put("backgroundTracking", false).put("autoUpdates", false)
        if (mine != null) {
            o.put("detectedGameLocale", mine.language.folder).put("overlaySide", mine.side.name).put("overlayOpacity", mine.opacity.toDouble()).put("overlayShowOdds", mine.showOdds)
        }
        return o.toString()
    }

    /** Idioma del Hearthstone que ha detectado. */
    fun language(settings: String): GameLanguage? {
        val o = JSONObject(settings)
        val chosen = o.optString("language", "auto").takeIf { it != "auto" } ?: o.optString("detectedGameLocale")
        if (chosen.isEmpty()) return null
        return GameLanguage.values().firstOrNull { it.folder == chosen } ?: GameLanguage.EN_US
    }
}
