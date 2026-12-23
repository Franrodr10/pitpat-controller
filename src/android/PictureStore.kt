package com.tabernatracker.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.tabernatracker.app.core.Card
import com.tabernatracker.app.core.GameLanguage
import com.tabernatracker.app.core.HttpError
import com.tabernatracker.app.ocr.ArgbImage
import com.tabernatracker.app.ocr.ArtFinder
import com.tabernatracker.app.ocr.CardPicture
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Los dibujos de las cartas del mazo, preparados para buscarlos en la pantalla. Las imágenes son las de HearthstoneJSON: se bajan una
 * vez (unos 100 KB por carta) y se quedan en la caché. Una carta sin dibujo se sigue leyendo por su nombre.
 */
class PictureStore(context: Context) {
    private val dir = File(context.cacheDir, "cartas").apply { mkdirs() }
    private val workers = ThreadPoolExecutor(2, 2, 20, TimeUnit.SECONDS, LinkedBlockingQueue()).apply { allowCoreThreadTimeOut(true) }
    private val ready = ConcurrentHashMap<Int, CardPicture>()
    private val busy = ConcurrentHashMap.newKeySet<Int>()
    private val failed = ConcurrentHashMap<Int, Long>()

    /** Los que ya están de [cards]; los demás se piden y saldrán en otra llamada. */
    fun of(cards: List<Card>): List<CardPicture> {
        val wanted = cards.mapTo(HashSet()) { it.dbfId }
        if (ready.size > KEEP) ready.keys.retainAll(wanted)
        for (card in cards) {
            if (ready.containsKey(card.dbfId) || System.currentTimeMillis() - (failed[card.dbfId] ?: 0L) < RETRY_MILLIS || !busy.add(card.dbfId)) continue
            workers.execute {
                try {
                    val picture = image(card.id)?.let { learn(card.dbfId, it) }
                    if (picture != null) ready[card.dbfId] = picture else failed[card.dbfId] = System.currentTimeMillis()
                } catch (e: Throwable) {
                    Log.w(TAG, "Sin dibujo de ${card.id}", e)
                    failed[card.dbfId] = System.currentTimeMillis()
                } finally {
                    busy.remove(card.dbfId)
                }
            }
        }
        return cards.mapNotNull { ready[it.dbfId] }.distinctBy { it.id }
    }

    private fun learn(dbfId: Int, image: Bitmap): CardPicture {
        val pixels = IntArray(image.width * image.height)
        image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
        val picture = ArtFinder.learn(dbfId, ArgbImage(pixels, image.width, image.height))
        image.recycle()
        return picture
    }

    private fun image(id: String): Bitmap? {
        // La que ya se haya bajado para verla en grande también vale
        val files = listOf(File(dir, "$id-mano")) + GameLanguage.values().map { File(dir, "$id-${it.name}") }
        for (file in files) {
            if (!file.exists()) continue
            decode(file.readBytes())?.let {
                file.setLastModified(System.currentTimeMillis())
                return it
            }
            file.delete()
        }
        for (language in listOf("esES", "enUS")) {
            val bytes = try {
                CardArt.download("${CardArt.HOST}/render/latest/$language/256x/$id.png")
            } catch (e: HttpError) {
                continue
            }
            val image = decode(bytes) ?: continue
            val tmp = File(dir, "$id-mano.${Thread.currentThread().id}.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(files[0])) tmp.delete()
            return image
        }
        return null
    }

    /** Solo cartas enteras: el sitio del dibujo se mide sobre sus proporciones. */
    private fun decode(bytes: ByteArray): Bitmap? {
        val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val ratio = image.height.toFloat() / image.width
        return if (image.width >= 200 && ratio > 1.45f && ratio < 1.58f) image else null
    }

    private companion object {
        const val KEEP = 90
        const val RETRY_MILLIS = 3 * 60_000L
    }
}
