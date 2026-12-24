package com.tabernatracker.app

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.tabernatracker.app.core.Hub
import com.tabernatracker.app.core.MulliganTip
import kotlin.math.max
import kotlin.math.roundToInt

/** Sobre cada carta ofrecida, cuánta gente se la queda y cuánto gana con ella. No se puede tocar: los toques llegan al juego. */
class MulliganWindow(private val context: Application) {
    private val manager = context.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density
    private val tips = ArrayList<Sign>()
    private var note: Sign? = null

    /** Lo que tapan ahora mismo los carteles, de 0 a 1 en la pantalla. */
    @Volatile
    var boxes: List<RectF> = emptyList()
        private set

    private class Sign(val view: SignView, val params: WindowManager.LayoutParams)

    /** Si dejan de llegar capturas (se ha parado de compartir, se ha salido del juego…), se quitan. */
    private val expire = Runnable { show(emptyList(), "", 0f) }

    /** En el hilo principal. */
    fun refresh() {
        val hub = Plus.hubOrNull ?: return
        main.removeCallbacks(expire)
        val list = hub.mulliganTips()
        val text = if (hub.phase == com.tabernatracker.app.core.VisionGameTracker.Phase.MULLIGAN) hub.mulliganNote() else ""
        show(list, text, hub.settings.mulliganShift)
        if (list.isNotEmpty() || text.isNotEmpty()) main.postDelayed(expire, STALE_MS)
    }

    private fun show(list: List<MulliganTip>, text: String, shift: Float) {
        if ((list.isNotEmpty() || text.isNotEmpty()) && !Settings.canDrawOverlays(context)) return
        val screen = screenSize()
        // En vertical no se está viendo la partida
        if (screen.x <= screen.y) return clear()
        val covered = ArrayList<RectF>()
        list.forEachIndexed { i, tip ->
            val lines = listOfNotNull(
                Line("Se la quedan", 9.5f, SOFT, false).takeIf { tip.keep != null },
                tip.keep?.let { Line(Hub.percent(it), 24f, if (it >= 0.6) GOOD else if (it >= 0.35) GOLD else BAD, true) },
                tip.win?.let { Line("gana ${Hub.percent(it)}", 12.5f, INK, false) },
                tip.mine?.let { Line(it, 12.5f, INK, false) },
            )
            val sign = tips.getOrNull(i) ?: Sign(SignView(context), params()).also { tips += it }
            place(sign, lines, tip.x, tip.y - LIFT + shift, screen, covered)
        }
        while (tips.size > list.size) remove(tips.removeAt(tips.size - 1))
        if (text.isEmpty()) {
            note?.let(::remove)
            note = null
        } else {
            val sign = note ?: Sign(SignView(context), params()).also { note = it }
            place(sign, listOf(Line(text, 11f, INK, false)), 0.5f, 0.035f, screen, covered)
        }
        boxes = covered
    }

    private fun place(sign: Sign, lines: List<Line>, x: Float, y: Float, screen: Point, covered: MutableList<RectF>) {
        sign.view.set(lines)
        val w = sign.view.wantedWidth
        val h = sign.view.wantedHeight
        val left = (x * screen.x - w / 2f).roundToInt().coerceIn(0, max(0, screen.x - w))
        val top = (y * screen.y - h / 2f).roundToInt().coerceIn(0, max(0, screen.y - h))
        covered += RectF((left - 6f) / screen.x, (top - 6f) / screen.y, (left + w + 6f) / screen.x, (top + h + 6f) / screen.y)
        val p = sign.params
        val same = p.x == left && p.y == top && p.width == w && p.height == h
        p.x = left
        p.y = top
        p.width = w
        p.height = h
        try {
            if (!sign.view.shown) {
                manager.addView(sign.view, p)
                sign.view.shown = true
            } else if (!same) {
                manager.updateViewLayout(sign.view, p)
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "No se puede poner el cartel", e)
        }
    }

    private fun clear() {
        tips.forEach(::remove)
        tips.clear()
        note?.let(::remove)
        note = null
        boxes = emptyList()
    }

    private fun remove(sign: Sign) {
        if (!sign.view.shown) return
        sign.view.shown = false
        try {
            manager.removeView(sign.view)
        } catch (e: RuntimeException) {
            Log.w(TAG, "El cartel ya no estaba", e)
        }
    }

    private fun params() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        // Desde Android 12, una ventana más opaca que esto no deja pasar los toques al juego
        alpha = 0.79f
        if (Build.VERSION.SDK_INT >= 30) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= 28) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun screenSize(): Point {
        val size = Point()
        if (Build.VERSION.SDK_INT >= 30) {
            val bounds = manager.maximumWindowMetrics.bounds
            size.set(bounds.width(), bounds.height())
        } else {
            @Suppress("DEPRECATION")
            manager.defaultDisplay.getRealSize(size)
        }
        return size
    }

    private data class Line(val text: String, val sp: Float, val color: Int, val bold: Boolean)

    @SuppressLint("ViewConstructor")
    private inner class SignView(context: Context) : View(context) {
        var shown = false
        private var lines: List<Line> = emptyList()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BACK }
        private val normal = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        private val strong = Typeface.create("sans-serif", Typeface.BOLD)

        fun set(next: List<Line>) {
            if (next == lines) return
            lines = next
            invalidate()
        }

        private fun use(line: Line) {
            paint.textSize = line.sp * density
            paint.color = line.color
            paint.typeface = if (line.bold) strong else normal
        }

        val wantedWidth: Int
            get() = ((lines.maxOfOrNull { use(it); paint.measureText(it.text) } ?: 0f) + 20 * density).roundToInt()
        val wantedHeight: Int
            get() = (lines.sumOf { (it.sp * LEADING * density).toDouble() } + 10 * density).roundToInt()

        override fun onDraw(canvas: Canvas) {
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 9 * density, 9 * density, back)
            var y = 5 * density
            for (line in lines) {
                use(line)
                val box = line.sp * LEADING * density
                canvas.drawText(line.text, width / 2f, y + box / 2 - (paint.ascent() + paint.descent()) / 2, paint)
                y += box
            }
        }
    }

    private companion object {
        /** El nombre cae a media carta; el cartel va encima del dibujo, que está justo por arriba. */
        const val LIFT = 0.165f
        const val STALE_MS = 5_000L
        const val LEADING = 1.2f
        const val BACK = 0xFF14111A.toInt()
        const val INK = 0xFFF4EFE6.toInt()
        const val SOFT = 0xFFCFC7D8.toInt()
        const val GOLD = 0xFFF2C14E.toInt()
        const val GOOD = 0xFF6FD08C.toInt()
        const val BAD = 0xFFFF7B72.toInt()
    }
}
