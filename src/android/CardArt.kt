package com.tabernatracker.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import com.tabernatracker.app.core.GameLanguage
import com.tabernatracker.app.core.HttpError
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Imágenes de las cartas (HearthstoneJSON, de HearthSim). Se bajan solo las que se ven y se quedan en la caché del móvil.
 * Se pide desde el hilo principal; [onReady] avisa en ese mismo hilo cuando llega alguna.
 */
class CardArt(context: Context, private val onReady: () -> Unit) {
    private val dir = File(context.cacheDir, "cartas").apply { mkdirs() }
    private val main = Handler(Looper.getMainLooper())

    // Lo último pedido va primero: al desplazar la lista, interesa lo que se está viendo
    private val queue = object : LinkedBlockingDeque<Runnable>() {
        override fun offer(e: Runnable): Boolean = offerFirst(e)
    }
    private val workers = ThreadPoolExecutor(3, 3, 20, TimeUnit.SECONDS, queue).apply { allowCoreThreadTimeOut(true) }
    private val memory = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val busy = HashSet<String>()
    private val failed = HashMap<String, Long>()

    init {
        workers.execute { trim() }
    }

    /** La franja con el dibujo, ya difuminada por la izquierda. */
    fun tile(id: String): Bitmap? = get("$id-t", listOf("$HOST/tiles/$id.webp", "$HOST/tiles/$id.png"), ::fade)

    /** La carta entera, en el idioma del juego. */
    fun card(id: String, language: GameLanguage): Bitmap? = get(
        "$id-${language.name}",
        listOf("$HOST/render/latest/${language.folder}/512x/$id.png", "$HOST/render/latest/${language.folder}/256x/$id.png", "$HOST/render/latest/enUS/512x/$id.png").distinct(),
    ) { it }

    fun failed(id: String, language: GameLanguage): Boolean = "$id-${language.name}" in failed

    private fun get(key: String, urls: List<String>, prepare: (Bitmap) -> Bitmap): Bitmap? {
        memory.get(key)?.let { return it }
        if (key in busy || System.currentTimeMillis() - (failed[key] ?: 0L) < RETRY_MILLIS) return null
        busy += key
        workers.execute {
            val image = runCatching { load(key, urls)?.let(prepare) }.getOrNull()
            main.post {
                busy -= key
                if (image != null) {
                    failed -= key
                    memory.put(key, image)
                } else {
                    failed[key] = System.currentTimeMillis()
                }
                onReady()
            }
        }
        return null
    }

    private fun load(key: String, urls: List<String>): Bitmap? {
        val file = File(dir, key)
        if (file.exists()) {
            BitmapFactory.decodeFile(file.path)?.let {
                file.setLastModified(System.currentTimeMillis())
                return it
            }
            file.delete()
        }
        for (url in urls) {
            val bytes = try {
                download(url)
            } catch (e: HttpError) {
                continue
            }
            val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
            val tmp = File(dir, "$key.${Thread.currentThread().id}.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(file)) tmp.delete()
            return image
        }
        return null
    }

    private fun fade(source: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawBitmap(source, 0f, 0f, null)
        val w = source.width.toFloat()
        val mask = Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(w * 0.12f, 0f, w * 0.75f, 0f, 0x00000000, 0xE0000000.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w, source.height.toFloat(), mask)
        source.recycle()
        return result
    }

    /** Que la caché no crezca sin fin: se borran las que hace más que no se ven. */
    private fun trim() {
        val files = dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }
        var total = 0L
        for (file in files) {
            total += file.length()
            if (total > MAX_CACHE || file.name.endsWith(".tmp")) file.delete()
        }
    }

    companion object {
        fun download(url: String): ByteArray {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 8_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("User-Agent", "TabernaTracker (Android)")
                val code = connection.responseCode
                if (code != 200) throw HttpError(code)
                val bytes = connection.inputStream.use { it.readBytes() }
                if (bytes.size > MAX_BYTES) throw IOException("Imagen demasiado grande")
                return bytes
            } finally {
                connection.disconnect()
            }
        }

        const val HOST = "https://art.hearthstonejson.com/v1"
        private const val RETRY_MILLIS = 60_000L
        private const val MAX_BYTES = 3 * 1024 * 1024
        private const val MAX_CACHE = 80L * 1024 * 1024
    }
}
