// Derivado de "HS Deck Tracker for Android" (© stroexd y colaboradores, GPL-3.0). Modificado en diciembre de 2026.
package com.tabernatracker.app

import android.accessibilityservice.AccessibilityService
import android.annotation.TargetApi
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import java.util.concurrent.Executor
import kotlin.math.max
import kotlin.math.min

/** Una captura; [width] puede ser menor que el mapa de bits si las filas llevan relleno. */
class Capture(val bitmap: Bitmap, val width: Int, val height: Int)

/** De dónde salen las capturas. Todo ocurre en el hilo del [ScreenLoop]. */
interface FrameSource {
    fun start(handler: Handler, onStopped: () -> Unit)

    /** Entrega una captura, o null si ahora no hay. Nunca se solapan dos peticiones. */
    fun capture(onCapture: (Capture?) -> Unit)
    fun stop()

    /** Milisegundos que hay que dejar entre capturas. */
    val pause: Long get() = 0
}

const val MAX_CAPTURE_WIDTH = 2000

@Suppress("DEPRECATION")
fun realDisplaySize(context: Context): Pair<Int, Int> {
    val windowManager = context.getSystemService(WindowManager::class.java)
    if (Build.VERSION.SDK_INT >= 30) {
        val bounds = windowManager.maximumWindowMetrics.bounds
        return bounds.width() to bounds.height()
    }
    val metrics = DisplayMetrics()
    windowManager.defaultDisplay.getRealMetrics(metrics)
    return metrics.widthPixels to metrics.heightPixels
}

/**
 * Compartir pantalla. La pantalla virtual solo se conecta mientras se toma una captura, en vez de dibujar 60 por segundo;
 * donde reconectar no entrega imágenes, se queda conectada.
 */
class ProjectionSource(private val context: Context, private val projection: MediaProjection) : FrameSource {
    private lateinit var handler: Handler
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var pending: ((Capture?) -> Unit)? = null
    private var detachBetweenFrames = true
    private var reattachWorks = false
    private var reattached = false
    private var timeouts = 0
    private var bitmap: Bitmap? = null
    private val timeout = Runnable { onTimeout() }

    override fun start(handler: Handler, onStopped: () -> Unit) {
        this.handler = handler
        projection.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() = onStopped()
            },
            handler,
        )
        val (realWidth, realHeight) = realDisplaySize(context)
        val longSide = max(realWidth, realHeight)
        val scale = min(1f, MAX_CAPTURE_WIDTH.toFloat() / longSide)
        val width = ((longSide * scale).toInt() / 2) * 2
        val height = ((min(realWidth, realHeight) * scale).toInt() / 2) * 2
        val imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader.setOnImageAvailableListener({ onImageAvailable(it) }, handler)
        reader = imageReader
        display = projection.createVirtualDisplay(
            "taberna-tracker", width, height, context.resources.displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, imageReader.surface, null, handler,
        )
    }

    override fun capture(onCapture: (Capture?) -> Unit) {
        val imageReader = reader ?: return onCapture(null)
        pending = onCapture
        if (detachBetweenFrames) {
            runCatching { imageReader.acquireLatestImage()?.close() }
            display?.surface = imageReader.surface
            reattached = true
        }
        handler.postDelayed(timeout, FRAME_TIMEOUT_MS)
    }

    override fun stop() {
        handler.removeCallbacks(timeout)
        pending = null
        runCatching { display?.release() }
        runCatching { reader?.close() }
        display = null
        reader = null
        bitmap = null
        runCatching { projection.stop() }
    }

    private fun onTimeout() {
        val callback = pending ?: return
        timeouts++
        if (detachBetweenFrames && !reattachWorks && timeouts >= MAX_TIMEOUTS) {
            detachBetweenFrames = false
            display?.surface = reader?.surface
            handler.postDelayed(timeout, FRAME_TIMEOUT_MS)
            return
        }
        pending = null
        if (detachBetweenFrames) display?.surface = null
        callback(null)
    }

    private fun onImageAvailable(imageReader: ImageReader) {
        val image = try {
            imageReader.acquireLatestImage()
        } catch (e: IllegalStateException) {
            null
        } ?: return
        val callback = pending
        if (callback == null) {
            image.close()
            return
        }
        pending = null
        handler.removeCallbacks(timeout)
        timeouts = 0
        if (reattached) reattachWorks = true
        if (detachBetweenFrames) display?.surface = null
        val capture = try {
            Capture(copyToBitmap(image), image.width, image.height)
        } catch (e: Exception) {
            null
        } finally {
            image.close()
        }
        callback(capture)
    }

    private fun copyToBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val bitmapWidth = plane.rowStride / plane.pixelStride
        val current = bitmap?.takeIf { it.width == bitmapWidth && it.height == image.height && !it.isRecycled }
        val target = current ?: Bitmap.createBitmap(bitmapWidth, image.height, Bitmap.Config.ARGB_8888).also { bitmap = it }
        plane.buffer.rewind()
        target.copyPixelsFromBuffer(plane.buffer)
        return target
    }

    private companion object {
        const val FRAME_TIMEOUT_MS = 700L
        const val MAX_TIMEOUTS = 3
    }
}

/** Capturas del servicio de accesibilidad: sin aviso de compartir pantalla en cada sesión (Android 11 o posterior). */
@TargetApi(30)
class AccessibilitySource(private val service: AccessibilityService) : FrameSource {
    private lateinit var handler: Handler
    private var last: Bitmap? = null

    /** El sistema rechaza las que van más seguidas. */
    override val pause: Long get() = if (Build.VERSION.SDK_INT >= 31) 350 else 1_000

    override fun start(handler: Handler, onStopped: () -> Unit) {
        this.handler = handler
    }

    override fun capture(onCapture: (Capture?) -> Unit) {
        service.takeScreenshot(
            Display.DEFAULT_DISPLAY,
            Executor { command -> handler.post(command) },
            object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    val buffer = result.hardwareBuffer
                    val copy = try {
                        Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)?.let { hardware ->
                            hardware.copy(Bitmap.Config.ARGB_8888, false).also { hardware.recycle() }
                        }
                    } catch (e: Exception) {
                        null
                    } finally {
                        buffer.close()
                    }
                    val sized = copy?.let(::limitSize)
                    // La captura anterior ya no se usa: no se solapan
                    last?.recycle()
                    last = sized
                    onCapture(sized?.let { Capture(it, it.width, it.height) })
                }

                override fun onFailure(errorCode: Int) = onCapture(null)
            },
        )
    }

    private fun limitSize(source: Bitmap): Bitmap {
        if (source.width <= MAX_CAPTURE_WIDTH + 400) return source
        val height = (source.height.toLong() * MAX_CAPTURE_WIDTH / source.width).toInt()
        return Bitmap.createScaledBitmap(source, MAX_CAPTURE_WIDTH, height, true).also { if (it !== source) source.recycle() }
    }

    override fun stop() {
        last = null
    }
}
