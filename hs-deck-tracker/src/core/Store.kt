package com.tabernatracker.app.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Archivos de datos de la app. Nunca deja uno a medias, y aparta los dañados en vez de borrarlos. */
class Store(val dir: File, private val clock: () -> Long, private val onError: (String) -> Unit) {
    init {
        dir.mkdirs()
    }

    fun read(name: String): String? {
        val file = File(dir, name)
        if (!file.exists()) return null
        return try {
            val text = file.readText()
            if (text.trimStart().startsWith("[")) JSONArray(text) else JSONObject(text)
            text
        } catch (e: Exception) {
            file.renameTo(File(dir, "$name.danado-${clock()}"))
            null
        }
    }

    fun write(name: String, text: String) {
        val tmp = File(dir, "$name.tmp")
        val target = File(dir, name)
        try {
            tmp.writeText(text)
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.renameTo(target)
            }
        } catch (e: IOException) {
            onError("No se pudo guardar: ${e.message}")
        }
    }
}

class HttpError(val code: Int) : IOException("HTTP $code")

/** [url] es la dirección final, después de las redirecciones. */
class HttpReply(val code: Int, val body: String, val url: String, val modified: String)

object Http {
    fun get(url: String, headOnly: Boolean = false): HttpReply {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            if (headOnly) connection.requestMethod = "HEAD"
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("User-Agent", "TabernaTracker/1.2 (Android)")
            connection.setRequestProperty("Accept", "application/json")
            val code = connection.responseCode
            if (code >= 400) throw HttpError(code)
            val body = if (headOnly) "" else connection.inputStream.bufferedReader().use { it.readText() }
            return HttpReply(code, body, connection.url.toString(), connection.getHeaderField("Last-Modified").orEmpty())
        } finally {
            connection.disconnect()
        }
    }

    /** 202: HSReplay todavía está calculando la consulta. Devuelve null si no termina o no hay datos (204). */
    fun getReady(url: String, pause: Long, attempts: Int = 5): String? {
        for (attempt in 1..attempts) {
            val reply = get(url)
            if (reply.code == 200 && reply.body.isNotBlank()) return reply.body
            if (reply.code != 202) return null
            Thread.sleep(pause * attempt)
        }
        return null
    }

    fun explain(e: Exception): String = when (e) {
        is HttpError -> if (e.code == 403 || e.code == 401 || e.code == 429) "HSReplay ha rechazado la consulta (${e.code}). Prueba más tarde." else "HSReplay responde con error ${e.code}."
        is IOException -> "Sin conexión con HSReplay."
        else -> "No se ha entendido la respuesta de HSReplay."
    }
}
