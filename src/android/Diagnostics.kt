package com.tabernatracker.app

import android.content.Context
import android.graphics.Bitmap
import com.tabernatracker.app.core.GameEvent
import com.tabernatracker.app.core.OcrLine
import com.tabernatracker.app.ocr.ArgbImage
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Registro opcional de lo que se lee, para arreglar fallos: texto con posiciones y alguna captura reducida.
 * Se queda en el móvil hasta que lo exportas o lo borras.
 */
class Diagnostics(private val context: Context) {
    private val dir = folder(context)
    private val time = SimpleDateFormat("HHmmss_SSS", Locale.ROOT)
    private var lastShot = 0L

    fun record(lines: List<OcrLine>, events: List<GameEvent>, notes: List<String>, shot: ArgbImage, aspect: Float) {
        dir.mkdirs()
        val now = System.currentTimeMillis()
        val stamp = time.format(Date(now))
        val log = File(dir, "lecturas.txt")
        if (log.length() > MAX_LOG) log.renameTo(File(dir, "lecturas-anterior.txt"))
        val entry = StringBuilder("== $stamp ${"%.3f".format(Locale.ROOT, aspect)}\n")
        for (l in lines) entry.append("%.3f %.3f %.3f %.3f %s\n".format(Locale.ROOT, l.left, l.top, l.right, l.bottom, l.text))
        notes.forEach { entry.append("  · ").append(it).append('\n') }
        events.forEach { entry.append("  > ").append(it).append('\n') }
        log.appendText(entry.toString())
        if (events.isEmpty() && now - lastShot < SHOT_EVERY) return
        lastShot = now
        val shots = dir.listFiles { file -> file.name.endsWith(".jpg") }.orEmpty().sortedBy { it.lastModified() }
        if (shots.size >= MAX_SHOTS) shots.take(shots.size - MAX_SHOTS + 1).forEach { it.delete() }
        val whole = Bitmap.createBitmap(shot.pixels, 0, shot.stride, shot.width, shot.height, Bitmap.Config.ARGB_8888)
        val small = Bitmap.createScaledBitmap(whole, 1000, 1000 * whole.height / whole.width, true)
        File(dir, "$stamp.jpg").outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 60, it) }
        small.recycle()
        if (small !== whole) whole.recycle()
    }

    companion object {
        private const val MAX_LOG = 3_000_000L
        private const val MAX_SHOTS = 120
        private const val SHOT_EVERY = 20_000L

        fun folder(context: Context) = File(context.filesDir, "diagnostico")

        fun size(context: Context): Long = folder(context).listFiles().orEmpty().sumOf { it.length() }

        fun clear(context: Context) = folder(context).listFiles().orEmpty().forEach { it.delete() }

        fun export(context: Context, target: OutputStream) = ZipOutputStream(target).use { zip ->
            for (file in folder(context).listFiles().orEmpty()) {
                zip.putNextEntry(ZipEntry(file.name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }
}
