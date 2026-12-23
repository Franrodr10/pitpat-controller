package com.tabernatracker.app.core

import org.json.JSONArray
import java.io.File
import java.util.Locale

/**
 * Pone al día la base de cartas sin reinstalar, con los datos públicos de HearthstoneJSON.com. Las cartas nuevas de cada
 * expansión y los cambios de coste entran encima de lo que ya hay; no se borra ninguna.
 */
class CardUpdate(private val file: File, private val base: String) {
    /** Número de versión publicado, o null si no se puede saber. No descarga las cartas. */
    fun latestVersion(): Int? {
        // «latest» redirige a la carpeta de la última versión; si no lo dijera, se busca en el índice
        runCatching { version(Http.get(url("latest", "esES"), headOnly = true).url) }.getOrNull()?.let { return it }
        return Regex("/v1/(\\d{5,8})/|href=\"(\\d{5,8})/").findAll(Http.get("$base/v1/").body)
            .mapNotNull { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.toIntOrNull() }.maxOrNull()
    }

    private fun url(folder: String, locale: String) = "$base/v1/$folder/$locale/cards.collectible.json"
    private fun version(url: String): Int? = Regex("/v1/(\\d+)/").find(url)?.groupValues?.get(1)?.toIntOrNull()

    /** Bloquea y baja unos 3 MB. Devuelve la base nueva, ya guardada, o null si no hay nada nuevo. */
    fun download(current: CardDatabase): CardDatabase? {
        val version = latestVersion() ?: return null
        if (version <= (current.version.toIntOrNull() ?: 0)) return null
        val folder = version.toString()
        val mexican = names(Http.get(url(folder, "esMX")).body)
        val english = names(Http.get(url(folder, "enUS")).body)
        val next = merge(current, Http.get(url(folder, "esES")).body, mexican, english, folder)
        val tmp = File(file.path + ".tmp")
        tmp.bufferedWriter().use { next.write(it) }
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
        return next
    }

    companion object {
        private val types = mapOf("MINION" to CardType.MINION, "SPELL" to CardType.SPELL, "WEAPON" to CardType.WEAPON, "HERO" to CardType.HERO, "LOCATION" to CardType.LOCATION)
        private val skippedSets = setOf("VANILLA", "PLACEHOLDER_202204")

        private fun names(json: String): Map<Int, String> {
            val list = JSONArray(json)
            val result = HashMap<Int, String>(list.length() * 2)
            for (i in 0 until list.length()) list.optJSONObject(i)?.let { result[it.optInt("dbfId")] = it.optString("name") }
            return result
        }

        private fun clean(name: String) = name.replace('\t', ' ').replace('\n', ' ').trim()

        fun merge(current: CardDatabase, spanish: String, mexican: Map<Int, String>, english: Map<Int, String>, version: String): CardDatabase {
            val cards = LinkedHashMap<Int, Card>()
            current.cards.forEach { cards[it.dbfId] = it }
            val heroes = HashMap(current.heroes)
            val list = JSONArray(spanish)
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                val id = o.optInt("dbfId")
                val name = clean(o.optString("name"))
                val type = types[o.optString("type")] ?: continue
                val set = o.optString("set")
                if (id <= 0 || name.isEmpty() || set in skippedSets) continue
                val several = o.optJSONArray("classes")
                val classes = LinkedHashSet<HsClass>()
                if (several != null) for (k in 0 until several.length()) classes += HsClass.fromString(several.optString(k))
                if (classes.isEmpty()) classes += HsClass.fromString(o.optString("cardClass"))
                classes.remove(HsClass.UNKNOWN)
                if (set == "HERO_SKINS") {
                    classes.firstOrNull { it.isPlayable }?.let { heroes[id] = it }
                    continue
                }
                if (classes.isEmpty()) classes += HsClass.NEUTRAL
                val mechanics = o.optJSONArray("mechanics")?.let { m -> (0 until m.length()).map { m.optString(it) } }.orEmpty()
                val rarity = Rarity.values().firstOrNull { it.name == o.optString("rarity").uppercase(Locale.ROOT) } ?: Rarity.FREE
                cards[id] = Card(
                    id, o.optString("id"), o.optInt("cost"), type, rarity, classes, set,
                    arrayOf(name, clean(mexican[id].orEmpty()).ifEmpty { name }, clean(english[id].orEmpty()).ifEmpty { name }),
                    discovers = mechanics.any { it == "DISCOVER" || it == "DREDGE" || it == "ADAPT" }, secret = "SECRET" in mechanics,
                )
            }
            return current.copy(cards.values.sortedBy { it.dbfId }, heroes, version)
        }
    }
}
