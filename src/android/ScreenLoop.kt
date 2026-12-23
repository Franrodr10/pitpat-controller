// Derivado de "HS Deck Tracker for Android" (© stroexd y colaboradores, GPL-3.0). Modificado en diciembre de 2026.
package com.tabernatracker.app

import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.tabernatracker.app.core.OcrFrame
import com.tabernatracker.app.core.OcrLine
import com.tabernatracker.app.core.VisionGameTracker
import com.tabernatracker.app.ocr.ArgbImage
import com.tabernatracker.app.ocr.CardFaces
import com.tabernatracker.app.ocr.TextReader
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.min

/**
 * Captura, lee y pasa cada pantalla al seguimiento, a un ritmo que depende de la fase. Si la pantalla no cambia se reutiliza
 * la última lectura, y no captura nada con la pantalla apagada, en vertical o con Hearthstone fuera de la vista.
 */
class ScreenLoop(
    private val context: Context,
    private val source: FrameSource,
    private val isActive: () -> Boolean,
    private val mask: () -> List<Rect>,
    private val onStopped: () -> Unit,
) {
    private val hub = context.app.hub
    private val thread = HandlerThread("captura").apply { start() }
    private val handler = Handler(thread.looper)
    private val worker = Executors.newSingleThreadExecutor()
    private val power = context.getSystemService(PowerManager::class.java)
    private val stopped = AtomicBoolean(false)
    private val diagnostics = Diagnostics(context)

    private var reader: TextReader? = null
    private var readerFailed = false
    private var pixels = IntArray(0)
    private var captureStartedAt = 0L
    private var lastPrint: IntArray? = null
    private var lastLines: List<OcrLine>? = null
    private var lastReadAt = 0L
    private val captureTask = Runnable { capture() }

    fun start() {
        hub.capture.error = null
        hub.capture.active = true
        handler.post {
            val started = runCatching { source.start(handler) { stop() } }.onFailure { Log.e(TAG, "No arranca la captura", it) }.isSuccess
            if (started) capture() else stop()
        }
        context.app.sync()
    }

    fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        handler.post {
            handler.removeCallbacks(captureTask)
            runCatching { source.stop() }
            worker.execute { runCatching { reader?.close() } }
            worker.shutdown()
            hub.captureStopped()
            onStopped()
            thread.quitSafely()
        }
    }

    private fun interval(): Long {
        val base = when (hub.phase) {
            // Al acabar solo hay un par de segundos para leer el resultado
            VisionGameTracker.Phase.PLAYING -> if (hub.watchingEnd) 150L else 500L
            VisionGameTracker.Phase.MULLIGAN -> 600L
            else -> if (hub.readingDeck) 400L else 1_200L
        }
        var factor = 1.0
        if (power.isPowerSaveMode) factor *= 1.5
        if (Build.VERSION.SDK_INT >= 29 && power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) factor *= 2.0
        return (base * factor).toLong()
    }

    private fun maxReuse(): Long = if (hub.inGame) 1_500L else 4_000L

    private fun scheduleNext() {
        if (stopped.get()) return
        val wait = (captureStartedAt + interval() - SystemClock.elapsedRealtime()).coerceAtLeast(MIN_GAP_MS)
        handler.removeCallbacks(captureTask)
        handler.postDelayed(captureTask, wait)
    }

    private fun capture() {
        if (stopped.get()) return
        captureStartedAt = SystemClock.elapsedRealtime()
        val (width, height) = realDisplaySize(context)
        if (!power.isInteractive || width < height || !isActive()) {
            handler.postDelayed(captureTask, INACTIVE_CHECK_MS)
            return
        }
        try {
            source.capture { shot -> if (shot == null || stopped.get()) scheduleNext() else process(shot) }
        } catch (e: Exception) {
            Log.w(TAG, "Captura fallida", e)
            scheduleNext()
        }
    }

    private fun process(shot: Capture) {
        hub.capture.active = true
        val (realWidth, realHeight) = realDisplaySize(context)
        val covered = mask().map { scaleMask(it, shot.width, shot.height, realWidth, realHeight) }
        val print = try {
            fingerprint(shot, covered)
        } catch (e: Exception) {
            scheduleNext()
            return
        }
        val now = SystemClock.elapsedRealtime()
        val aspect = shot.width.toFloat() / shot.height
        val known = lastLines
        val before = lastPrint
        val reuse = known != null && before != null && now - lastReadAt < maxReuse() && isSimilar(print, before)
        if (stopped.get()) return
        worker.execute {
            // Con una carta en grande encima, el centro no es del juego
            if (!reuse && hub.watchingEnd && covered.size < 2 && readEnd(shot, aspect)) {
                handler.post {
                    lastLines = null
                    lastPrint = null
                    scheduleNext()
                }
                return@execute
            }
            val lines = if (reuse) known else read(shot, covered)
            if (lines != null) {
                try {
                    val notes = if (hub.settings.diagnostics) ArrayList<String>() else null
                    val events = hub.onFrame(OcrFrame(System.currentTimeMillis(), lines, aspect), notes)
                    hub.facesWanted()?.let { spots -> reader()?.let { hub.onFaces(CardFaces.read(it, image(shot), lines, spots)) } }
                    if (notes != null && !reuse) diagnostics.record(lines, events, notes, shot, aspect)
                } catch (e: Exception) {
                    Log.e(TAG, "Fallo al interpretar la pantalla", e)
                }
            }
            handler.post {
                if (lines != null && !reuse) {
                    lastLines = lines
                    lastPrint = print
                    lastReadAt = now
                }
                scheduleNext()
            }
        }
    }

    private fun image(shot: Capture): ArgbImage {
        val width = shot.width
        val height = shot.height
        if (pixels.size < width * height) pixels = IntArray(width * height)
        shot.bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        return ArgbImage(pixels, width, height)
    }

    /** Un vistazo rápido al centro por si la partida ha acabado. */
    private fun readEnd(shot: Capture, aspect: Float): Boolean {
        val engine = reader() ?: return false
        return try {
            hub.onCenter(OcrFrame(System.currentTimeMillis(), engine.readCenter(image(shot)), aspect))
        } catch (e: Exception) {
            Log.w(TAG, "Vistazo fallido", e)
            false
        }
    }

    private fun read(shot: Capture, covered: List<Rect>): List<OcrLine>? {
        val engine = reader() ?: return null
        val started = SystemClock.elapsedRealtime()
        return try {
            val lines = engine.read(image(shot)) { box ->
                covered.any { it.intersects(box.left.toInt(), box.top.toInt(), box.right.toInt(), box.bottom.toInt()) }
            }
            hub.capture.readMillis = SystemClock.elapsedRealtime() - started
            hub.capture.lines = lines.map { it.text }
            lines
        } catch (e: Exception) {
            Log.w(TAG, "Lectura fallida", e)
            null
        }
    }

    /** Se carga con la primera captura, ya en el hilo de lectura. */
    private fun reader(): TextReader? {
        if (reader == null && !readerFailed) {
            try {
                System.loadLibrary("onnxruntime")
                System.loadLibrary("hsocr")
                val assets = context.assets
                fun bytes(name: String) = assets.open("ocr/$name").use { it.readBytes() }
                val characters = assets.open("ocr/dict.txt").bufferedReader().use { it.readLines() }
                val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
                reader = TextReader(bytes("det.onnx"), bytes("rec.onnx"), characters, threads)
            } catch (e: Throwable) {
                // UnsatisfiedLinkError incluido: sin lector no hay seguimiento, pero la app tiene que poder decirlo
                Log.e(TAG, "No carga el lector de texto", e)
                readerFailed = true
                hub.capture.error = "No carga el lector: ${e.message ?: e.javaClass.simpleName}".take(120)
            }
        }
        return reader
    }

    /** Brillo de una rejilla gruesa sin la ventana flotante: basta para notar si algo ha cambiado. */
    private fun fingerprint(shot: Capture, covered: List<Rect>): IntArray {
        val cellWidth = shot.width / GRID_X
        val cellHeight = shot.height / GRID_Y
        val result = IntArray(GRID_X * GRID_Y)
        for (gy in 0 until GRID_Y) for (gx in 0 until GRID_X) {
            val left = gx * cellWidth
            val top = gy * cellHeight
            if (covered.any { it.intersects(left, top, left + cellWidth, top + cellHeight) }) {
                result[gy * GRID_X + gx] = -1
                continue
            }
            var sum = 0
            for (sy in 1..2) for (sx in 1..2) {
                val p = shot.bitmap.getPixel(left + cellWidth * sx / 3, top + cellHeight * sy / 3)
                sum += (((p shr 16) and 0xFF) * 54 + ((p shr 8) and 0xFF) * 183 + (p and 0xFF) * 19) shr 8
            }
            result[gy * GRID_X + gx] = sum / 4
        }
        return result
    }

    private fun isSimilar(a: IntArray, b: IntArray): Boolean {
        if (a.size != b.size) return false
        var changed = 0
        for (i in a.indices) {
            if (a[i] < 0 || b[i] < 0) continue
            if (abs(a[i] - b[i]) > CELL_THRESHOLD && ++changed > MAX_CHANGED_CELLS) return false
        }
        return true
    }

    private fun scaleMask(rect: Rect, width: Int, height: Int, realWidth: Int, realHeight: Int): Rect {
        val sx = width.toFloat() / realWidth
        val sy = height.toFloat() / realHeight
        return Rect(
            (rect.left * sx).toInt() - MASK_MARGIN, (rect.top * sy).toInt() - MASK_MARGIN,
            min(width, (rect.right * sx).toInt() + MASK_MARGIN), min(height, (rect.bottom * sy).toInt() + MASK_MARGIN),
        )
    }

    private companion object {
        const val MASK_MARGIN = 8
        const val MIN_GAP_MS = 50L
        const val INACTIVE_CHECK_MS = 3_000L
        const val GRID_X = 48
        const val GRID_Y = 27
        const val CELL_THRESHOLD = 20
        const val MAX_CHANGED_CELLS = 6
    }
}
