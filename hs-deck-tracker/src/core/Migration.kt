package com.tabernatracker.app.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Taberna Tracker 1.x guardaba sus datos donde los guarda HS Deck Tracker, con otro formato. La primera vez se apartan en [MINE] y se
 * escriben los mazos y las partidas como los espera la original, antes de que los lea.
 */
object Migration {
    /** Carpeta de la app original. */
    const val THEIRS = "data"

    /** Carpeta de lo añadido. */
    const val MINE = "tt"
    private const val NEXT = "data.nueva"

    fun run(files: File) {
        val mine = File(files, MINE)
        val theirs = File(files, THEIRS)
        val next = File(files, NEXT)
        // Se quedó a medias justo entre los dos cambios de nombre
        if (mine.exists() && !theirs.exists() && File(next, READY).exists()) next.renameTo(theirs)
        if (mine.exists()) {
            next.deleteRecursively()
            return
        }
        if (!isTaberna(theirs)) {
            mine.mkdirs()
            val settings = File(theirs, "settings.json")
            if (!settings.exists()) {
                theirs.mkdirs()
                settings.writeText(Original.settings(null))
            }
            return
        }
        next.deleteRecursively()
        next.mkdirs()
        fun <T> read(name: String, parse: (JSONObject) -> T?): List<T> =
            File(theirs, name).takeIf { it.exists() }?.let { f -> runCatching { JSONArray(f.readText()).mapObjects(parse) }.getOrNull() }.orEmpty()
        val decks = read("decks.json", Deck::fromJson)
        val matches = read("matches.json", MatchRecord::fromJson).map { if (it.result == MatchResult.UNKNOWN) it.copy(id = Hub.LOCAL + it.id) else it }
        val settings = File(theirs, "settings.json").takeIf { it.exists() }?.let { f -> runCatching { Settings.fromJson(JSONObject(f.readText())) }.getOrNull() }
        File(next, "decks.json").writeText(Original.decks(decks))
        File(next, "matches.json").writeText(Original.matches(matches))
        File(next, "settings.json").writeText(Original.settings(settings))
        File(next, READY).writeText("1")
        File(theirs, "matches.json").writeText(JSONArray().also { a -> matches.forEach { a.put(it.toJson()) } }.toString())
        check(theirs.renameTo(mine)) { "No se han podido apartar los datos" }
        check(next.renameTo(theirs)) { "No se han podido colocar los datos" }
    }

    private const val READY = "listo"

    /** Por lo que solo escribe una de las dos. */
    private fun isTaberna(dir: File): Boolean {
        if (!dir.exists()) return false
        val settings = File(dir, "settings.json").takeIf { it.exists() }?.let { runCatching { JSONObject(it.readText()) }.getOrNull() }
        if (settings != null) return !settings.has("autoUpdates")
        val decks = File(dir, "decks.json").takeIf { it.exists() }?.let { runCatching { JSONArray(it.readText()) }.getOrNull() }
        decks?.optJSONObject(0)?.let { return !it.has("heroClass") }
        val matches = File(dir, "matches.json").takeIf { it.exists() }?.let { runCatching { JSONArray(it.readText()) }.getOrNull() }
        matches?.optJSONObject(0)?.let { return !it.has("timestamp") }
        return listOf("meta.json", "mulligan.json", "cards.tsv").any { File(dir, it).exists() }
    }
}
