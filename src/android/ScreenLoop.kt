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
import com.tabernatracker.app.ocr.CardPicture
import com.tabernatracker.app.ocr.HandReader
import com.tabernatracker.app.ocr.TextReader
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.min

/**
 * Captura, lee y pasa cada pantalla al seguimiento, a un ritmo que depende de la fase. En partida van dos lecturas por separado: los
 * dibujos de las cartas, que tardan milisegundos y se miran varias veces por segundo, y el texto, más lento, que va a su paso. Si la
 * pantalla no cambia se reutiliza la última lectura, y no captura nada con la pantalla apagada, en vertical o con Hearthstone fuera de
 * la vista.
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
    private val eyes = Executors.newSingleThreadExecutor()
    private val power = context.getSystemService(PowerManager::class.java)
    private val stopped = AtomicBoolean(false)
    private val diagnostics = Diagnostics(context)

    private var reader: TextReader? = null
    private var readerFailed = false
    private var captureStartedAt = 0L

    /** Una captura copiada: la usan a la vez las dos lecturas, así que no se reutiliza hasta que acaban ambas. */
    private class Frame {
        var pixels = IntArray(0)
        val users = AtomicInteger()
        lateinit var image: ArgbImage
        var time = 0L
        var covered: List<Rect> = emptyList()
    }
    private val frames = List(3) { Frame() }
    private val pictures = PictureStore(context)
    private val hand = HandReader()

    // Solo se tocan en el hilo de captura
    private var reading = false
    private var readStartedAt = 0L
    private var looking = false
    private var quick = false
    private var preloadedAt = 0L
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
            eyes.shutdown()
            hub.captureStopped()
            onStopped()
            thread.quitSafely()
        }
    }

    /** Cada cuánto se lee el texto. */
    private fun interval(): Long = pace(
        when (hub.phase) {
            // Al acabar solo hay un par de segundos para leer el resultado
            VisionGameTracker.Phase.PLAYING -> if (hub.watchingEnd) 150L else 500L
            VisionGameTracker.Phase.MULLIGAN -> 600L
            else -> if (hub.readingDeck) 400L else 1_200L
        },
    )

    private fun pace(base: Long): Long {
        var factor = 1.0
        if (power.isPowerSaveMode) factor *= 1.5
        if (Build.VERSION.SDK_INT >= 29 && power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) factor *= 2.0
        return (base * factor).toLong()
    }

    private fun maxReuse(): Long = if (hub.inGame) 1_500L else 4_000L

    private fun scheduleNext() {
        if (stopped.get()) return
        val every = if (quick) minOf(pace(QUICK_MS), interval()) else interval()
        val wait = (captureStartedAt + maxOf(every, source.pause) - SystemClock.elapsedRealtime()).coerceAtLeast(MIN_GAP_MS)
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
        val now = SystemClock.elapsedRealtime()
        val frame = frames.firstOrNull { it.users.get() == 0 }
        val ready = try {
            frame != null && copy(shot, frame)
        } catch (e: Exception) {
            Log.w(TAG, "Captura ilegible", e)
            false
        }
        if (frame == null || !ready || stopped.get()) return scheduleNext()
        val wanted = picturesNow(now)
        quick = hub.phase == VisionGameTracker.Phase.PLAYING && wanted.isNotEmpty()
        if (quick && !looking) look(frame, wanted)
        // Sin dibujos, el texto marca el ritmo: la siguiente captura se pide al acabar de leer
        if (!reading && (!quick || now - readStartedAt >= interval())) read(frame, now)
        if (quick || !reading) scheduleNext()
    }

    /** Los dibujos del mazo que ya están. En los menús se van preparando de vez en cuando los del mazo elegido. */
    private fun picturesNow(now: Long): List<CardPicture> {
        if (!hub.inGame && now - preloadedAt < PRELOAD_MS) return emptyList()
        preloadedAt = now
        val cards = hub.picturesWanted()
        val list = if (cards.isEmpty()) emptyList() else pictures.of(cards)
        hub.capture.picturesWanted = cards.size
        hub.capture.pictures = list.size
        return list
    }

    /** Mano, mesa y carta robada, por su dibujo. */
    private fun look(frame: Frame, wanted: List<CardPicture>) {
        looking = true
        frame.users.incrementAndGet()
        eyes.execute {
            try {
                val started = SystemClock.elapsedRealtime()
                val seen = hand.look(frame.image, wanted, hub.expectedInHand, frame.time)
                hub.capture.lookMillis = SystemClock.elapsedRealtime() - started
                if (seen != null) {
                    hub.capture.seen = hand.describe()
                    val notes = if (hub.settings.diagnostics) ArrayList<String>() else null
                    val events = hub.onArt(seen, notes)
                    if (notes != null && (notes.isNotEmpty() || events.isNotEmpty())) {
                        diagnostics.record(emptyList(), events, notes + "Dibujos: ${hub.capture.seen}", frame.image, frame.image.width.toFloat() / frame.image.height)
                    }
                }
            } catch (e: Throwable) {
                Log.w(TAG, "Fallo al buscar los dibujos", e)
            } finally {
                frame.users.decrementAndGet()
                handler.post { looking = false }
            }
        }
    }

    /** El texto de la pantalla. */
    private fun read(frame: Frame, now: Long) {
        val print = fingerprint(frame.image, frame.covered)
        val aspect = frame.image.width.toFloat() / frame.image.height
        val known = lastLines
        val before = lastPrint
        val reuse = known != null && before != null && now - lastReadAt < maxReuse() && isSimilar(print, before)
        reading = true
        readStartedAt = now
        frame.users.incrementAndGet()
        fun done(after: () -> Unit) {
            frame.users.decrementAndGet()
            handler.post {
                after()
                reading = false
                if (!quick) scheduleNext()
            }
        }
        worker.execute {
            // Con una carta en grande encima, el centro no es del juego
            if (!reuse && hub.watchingEnd && frame.covered.size < 2 && readEnd(frame, aspect)) {
                done {
                    lastLines = null
                    lastPrint = null
                }
                return@execute
            }
            val lines = if (reuse) known else read(frame)
            if (lines != null) {
                try {
                    val notes = if (hub.settings.diagnostics) ArrayList<String>() else null
                    val events = hub.onFrame(OcrFrame(frame.time, lines, aspect), notes)
                    hub.facesWanted()?.let { spots -> reader()?.let { hub.onFaces(CardFaces.read(it, frame.image, lines, spots)) } }
                    if (notes != null && !reuse) diagnostics.record(lines, events, notes, frame.image, aspect)
                } catch (e: Exception) {
                    Log.e(TAG, "Fallo al interpretar la pantalla", e)
                }
            }
            done {
                if (lines != null && !reuse) {
                    lastLines = lines
                    lastPrint = print
                    lastReadAt = now
                }
            }
        }
    }

    /** Copia la captura, con la ventana flotante en negro para que no se lea lo que pone ella. */
    private fun copy(shot: Capture, frame: Frame): Boolean {
        val width = shot.width
        val height = shot.height
        if (width < 2 || height < 2) return false
        if (frame.pixels.size < width * height) frame.pixels = IntArray(width * height)
        val pixels = frame.pixels
        shot.bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val (realWidth, realHeight) = realDisplaySize(context)
        frame.covered = mask().map { scaleMask(it, width, height, realWidth, realHeight) }
        for (r in frame.covered) {
            val left = r.left.coerceIn(0, width)
            val right = r.right.coerceIn(left, width)
            for (y in r.top.coerceIn(0, height) until r.bottom.coerceIn(0, height)) pixels.fill(-0x1000000, y * width + left, y * width + right)
        }
        frame.image = ArgbImage(pixels, width, height)
        frame.time = System.currentTimeMillis()
        return true
    }

    /** Un vistazo rápido al centro por si la partida ha acabado. */
    private fun readEnd(frame: Frame, aspect: Float): Boolean {
        val engine = reader() ?: return false
        return try {
            hub.onCenter(OcrFrame(frame.time, engine.readCenter(frame.image), aspect))
        } catch (e: Exception) {
            Log.w(TAG, "Vistazo fallido", e)
            false
        }
    }

    private fun read(frame: Frame): List<OcrLine>? {
        val engine = reader() ?: return null
        val started = SystemClock.elapsedRealtime()
        return try {
            // La ventana ya va en negro: solo sobra lo que caiga casi entero en ella. Un nombre al que le tapa el final aún se reconoce
            val lines = engine.read(frame.image) { box ->
                frame.covered.any { r ->
                    val w = minOf(r.right.toFloat(), box.right) - maxOf(r.left.toFloat(), box.left)
                    val h = minOf(r.bottom.toFloat(), box.bottom) - maxOf(r.top.toFloat(), box.top)
                    w > 0 && h > 0 && w * h > 0.4f * (box.right - box.left) * (box.bottom - box.top)
                }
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
    private fun fingerprint(shot: ArgbImage, covered: List<Rect>): IntArray {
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
                val p = shot.pixels[(top + cellHeight * sy / 3) * shot.stride + left + cellWidth * sx / 3]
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

        /** Entre dos miradas a los dibujos: la carta robada se enseña algo más de un segundo. */
        const val QUICK_MS = 280L
        const val PRELOAD_MS = 5_000L
        const val GRID_X = 48
        const val GRID_Y = 27
        const val CELL_THRESHOLD = 20
        const val MAX_CHANGED_CELLS = 6
    }
}
