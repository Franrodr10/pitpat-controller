package com.tabernatracker.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.tabernatracker.app.core.Card
import com.tabernatracker.app.core.GameLanguage

/** Una carta en grande al lado de la ventana flotante. Se cierra al tocarla, al tocar fuera o sola. */
class CardPeek(private val context: Context, private val windowType: Int, private val art: CardArt, private val renderer: OverlayRenderer) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density
    private var view: PeekView? = null
    private val expire = Runnable { close() }

    /** Lo que tapa en la pantalla, para no leerlo. */
    @Volatile
    var bounds: Rect? = null
        private set

    /** [beside]: la ventana flotante; la carta sale pegada a ella, hacia el centro. */
    fun show(card: Card, language: GameLanguage, beside: Rect) {
        close()
        val (screenWidth, screenHeight) = realDisplaySize(context)
        val height = minOf(screenHeight * 0.86f, 340 * density).toInt()
        val width = (height / RATIO).toInt()
        val gap = (6 * density).toInt()
        val left = if (beside.centerX() > screenWidth / 2) beside.left - gap - width else beside.right + gap
        val params = WindowManager.LayoutParams(
            width, height, windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = left.coerceIn(0, maxOf(0, screenWidth - width))
            y = (screenHeight - height) / 2
            title = "Taberna Tracker, carta"
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        val next = PeekView(context, card, language)
        try {
            windowManager.addView(next, params)
        } catch (e: RuntimeException) {
            Log.w(TAG, "No se puede mostrar la carta", e)
            return
        }
        view = next
        bounds = Rect(params.x, params.y, params.x + width, params.y + height)
        handler.postDelayed(expire, SHOWN_MILLIS)
    }

    fun refresh() {
        view?.invalidate()
    }

    fun close() {
        handler.removeCallbacks(expire)
        val current = view ?: return
        view = null
        bounds = null
        runCatching { windowManager.removeView(current) }
    }

    @SuppressLint("ViewConstructor")
    private inner class PeekView(context: Context, private val card: Card, private val language: GameLanguage) : View(context) {
        private val smooth = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val target = RectF()

        override fun onDraw(canvas: Canvas) {
            val image = art.card(card.id, language)
            if (image == null) {
                renderer.drawCard(canvas, width.toFloat(), height.toFloat(), card, language, loading = !art.failed(card.id, language))
                return
            }
            val scale = minOf(width.toFloat() / image.width, height.toFloat() / image.height)
            val w = image.width * scale
            val h = image.height * scale
            target.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
            canvas.drawBitmap(image, null, target, smooth)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_OUTSIDE) close()
            return true
        }
    }

    private companion object {
        /** Alto entre ancho de las imágenes de HearthstoneJSON. */
        const val RATIO = 1.512f
        const val SHOWN_MILLIS = 12_000L
    }
}
