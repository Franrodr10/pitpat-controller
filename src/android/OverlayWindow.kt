// Derivado en parte de "HS Deck Tracker for Android" (© stroexd y colaboradores, GPL-3.0). Modificado en diciembre de 2026.
package com.tabernatracker.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.RoundedCorner
import android.view.View
import android.view.WindowManager
import com.tabernatracker.app.core.MatchResult
import com.tabernatracker.app.core.OverlayLayout
import com.tabernatracker.app.core.OverlayModel
import com.tabernatracker.app.core.OverlaySide
import com.tabernatracker.app.core.ScreenBox
import kotlin.math.abs

/**
 * La ventana flotante, en el hueco que deja el tablero a izquierda o derecha. La usan el servicio de accesibilidad
 * y el de compartir pantalla. Solo se toca desde el hilo principal, salvo [covered].
 */
class OverlayWindow(private val context: Context, windowType: Int, private val onHide: () -> Unit) {
    private val app = context.app
    private val hub = app.hub
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val displayManager = context.getSystemService(DisplayManager::class.java)
    private val density = context.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val renderer = OverlayRenderer(density)
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val art = CardArt(context) {
        view?.invalidate()
        peek.refresh()
    }
    private val peek: CardPeek = CardPeek(context, windowType, art, renderer)
    private var view: PanelView? = null
    private var collapsed = false
    private var side = hub.settings.side
    private val listener: () -> Unit = { refresh() }
    private val expire = Runnable { refresh() }

    @Volatile
    private var bounds: Rect? = null

    /** Lo que tapa en la pantalla, para que la lectura lo ignore. */
    val covered: List<Rect> get() = listOfNotNull(bounds, peek.bounds)

    init {
        renderer.art = { canvas, id, box ->
            val image = art.tile(id)
            if (image != null) canvas.drawBitmap(image, null, box, smooth)
            image != null
        }
    }

    private val params = WindowManager.LayoutParams(
        1, 1, windowType,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        title = "Taberna Tracker"
        if (Build.VERSION.SDK_INT >= 30) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= 28) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private val rotation = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(displayId: Int) = place()
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
    }

    fun show() {
        val current = view
        if (current != null) {
            current.visibility = View.VISIBLE
            refresh()
            place()
            updateBounds()
            return
        }
        val panel = PanelView(context)
        view = panel
        refresh()
        place()
        try {
            windowManager.addView(panel, params)
        } catch (e: RuntimeException) {
            // Permiso retirado o ventana no admitida por el fabricante: el seguimiento sigue sin ventana
            Log.e(TAG, "No se puede mostrar la ventana flotante", e)
            view = null
            hub.capture.error = "Android no deja mostrar la ventana flotante"
            return
        }
        displayManager.registerDisplayListener(rotation, handler)
        app.listen(listener)
        updateBounds()
    }

    fun hide() {
        peek.close()
        view?.visibility = View.GONE
        bounds = null
    }

    fun destroy() {
        val current = view ?: return
        view = null
        bounds = null
        peek.close()
        handler.removeCallbacks(expire)
        app.unlisten(listener)
        displayManager.unregisterDisplayListener(rotation)
        runCatching { windowManager.removeView(current) }
    }

    private fun refresh() {
        val panel = view ?: return
        val settings = hub.settings
        if (settings.side != side || settings.scale != renderer.scale) {
            side = settings.side
            renderer.scale = settings.scale
            place()
        }
        renderer.showOdds = settings.showOdds
        renderer.oddsDraws = settings.oddsDraws
        panel.alphaLevel = settings.opacity
        val before = panel.model.picks.isEmpty()
        panel.model = hub.overlay()
        if (before && panel.model.picks.isNotEmpty()) panel.showPicks()
        panel.invalidate()
        // El reloj del turno va por segundos; los avisos («Victoria guardada») caducan solos
        handler.removeCallbacks(expire)
        handler.postDelayed(expire, if ((panel.model.clock != null || panel.model.focus != null) && !collapsed && panel.visibility == View.VISIBLE) 1_000 else 6_500)
    }

    private fun px(dp: Float): Int = (dp * density).toInt()

    private fun place() {
        val panel = view ?: return
        val (width, height) = realDisplaySize(context)
        val (corner, cutouts) = screenEdges()
        val scale = hub.settings.scale
        val box = OverlayLayout.sidePanel(
            width, height, side, minWidth = px(116f * scale), maxWidth = px(190f * scale), gap = px(4f), cornerRadius = corner / 2, cutouts = cutouts,
        )
        val bubble = renderer.bubbleSize
        val w = if (collapsed) bubble else box.width
        val h = if (collapsed) bubble else box.height.coerceAtLeast(px(120f))
        val x = if (collapsed && side == OverlaySide.RIGHT) box.right - bubble else box.left
        if (x == params.x && box.top == params.y && w == params.width && h == params.height) return
        params.x = x
        params.y = box.top
        params.width = w
        params.height = h
        if (panel.isAttachedToWindow) windowManager.updateViewLayout(panel, params)
        updateBounds()
    }

    private fun screenEdges(): Pair<Int, List<ScreenBox>> {
        if (Build.VERSION.SDK_INT < 30) return 0 to emptyList()
        val insets = windowManager.maximumWindowMetrics.windowInsets
        val cutouts = insets.displayCutout?.boundingRects.orEmpty().map { ScreenBox(it.left, it.top, it.right, it.bottom) }
        var corner = 0
        if (Build.VERSION.SDK_INT >= 31) {
            for (position in intArrayOf(
                RoundedCorner.POSITION_TOP_LEFT, RoundedCorner.POSITION_TOP_RIGHT,
                RoundedCorner.POSITION_BOTTOM_LEFT, RoundedCorner.POSITION_BOTTOM_RIGHT,
            )) corner = maxOf(corner, insets.getRoundedCorner(position)?.radius ?: 0)
        }
        return corner to cutouts
    }

    private fun updateBounds() {
        val visible = view?.visibility == View.VISIBLE
        bounds = if (visible) Rect(params.x, params.y, params.x + params.width, params.y + params.height) else null
    }

    private fun moveBy(dx: Float, dy: Float) {
        val panel = view ?: return
        params.x += dx.toInt()
        params.y += dy.toInt()
        windowManager.updateViewLayout(panel, params)
        updateBounds()
    }

    private fun snap() {
        val nearest = OverlayLayout.nearestSide(params.x + params.width / 2, realDisplaySize(context).first)
        side = nearest
        place()
        hub.update { it.copy(side = nearest) }
    }

    /** Una carta sin nada al azar se ve en grande; con azar, sale lo que puede tocar. */
    private fun look(dbfId: Int, rival: Boolean = false) {
        if (!hub.openFocus(dbfId, rival)) showCard(dbfId)
    }

    private fun showCard(dbfId: Int) {
        val card = hub.db.byDbfId(dbfId) ?: return
        // Mientras se miran opciones, la lista no se cierra sola
        hub.keepFocus()
        peek.show(card, hub.settings.language, bounds ?: return)
    }

    private fun setCollapsed(value: Boolean) {
        collapsed = value
        place()
        refresh()
        view?.invalidate()
    }

    private fun act(id: String) {
        if (id.startsWith("odds:")) {
            hub.update { it.copy(oddsDraws = id.substring(5).toInt()) }
            return
        }
        if (id.startsWith("cost:")) {
            hub.stepFocusCost(id.substring(5).toInt())
            return
        }
        if (id.startsWith("size:")) {
            hub.adjustDeck(id.substring(5).toInt())
            return
        }
        when (id) {
            "win" -> hub.manualFinish(MatchResult.WIN)
            "loss" -> hub.manualFinish(MatchResult.LOSS)
            "fix" -> hub.fixLast()
            "new" -> hub.newGame()
            "deck" -> hub.cycleDeck()
            "side" -> hub.update { it.copy(side = if (it.side == OverlaySide.LEFT) OverlaySide.RIGHT else OverlaySide.LEFT) }
            "app" -> context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "hide" -> {
                hide()
                onHide()
            }
        }
    }

    @SuppressLint("ViewConstructor")
    private inner class PanelView(context: Context) : View(context) {
        var model: OverlayModel = hub.overlay()
        var alphaLevel = 0.92f
        private var tab = Tab.DECK
        private val scrolls = FloatArray(Tab.values().size + 1)
        private var focused = 0
        private val page: Int get() = if (model.focus != null) scrolls.size - 1 else tab.ordinal
        private var dragging = false
        private var pressed: Target? = null
        private var lastX = 0f
        private var lastY = 0f

        private val gestures = GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    when (val target = pressed) {
                        is Target.Collapse -> setCollapsed(!collapsed)
                        is Target.SelectTab -> tab = target.tab
                        is Target.Card -> showCard(target.dbfId)
                        is Target.OpponentCard -> look(target.dbfId, rival = true)
                        is Target.CloseFocus -> hub.closeFocus()
                        is Target.Action -> {
                            act(target.id)
                            if (target.id == "deck" || target.id == "new") tab = Tab.DECK
                        }
                        else -> return false
                    }
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    invalidate()
                    return true
                }

                // En el mazo hay que esperar por si es un doble toque, que devuelve la carta
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    val target = (pressed as? Target.DeckCard)?.takeIf { it.dbfId != 0 } ?: return false
                    look(target.dbfId)
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    val target = pressed as? Target.DeckCard ?: return false
                    hub.markReturned(target.dbfId)
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    return true
                }

                override fun onLongPress(e: MotionEvent) {
                    if (dragging) return
                    when (val target = pressed) {
                        is Target.DeckCard -> hub.markDrawn(target.dbfId)
                        is Target.OpponentCard -> hub.removeOpponentCard(target.index)
                        else -> return
                    }
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }

                override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                    if (dragging || pressed is Target.Header || pressed is Target.Collapse) return false
                    val limit = (renderer.contentHeight - renderer.bodyHeight).coerceAtLeast(0f)
                    if (model.focus != null) hub.keepFocus()
                    scrolls[page] = (scrolls[page] + distanceY).coerceIn(0f, limit)
                    invalidate()
                    return true
                }
            },
        )

        /** Hay que elegir una carta: se enseña sin tener que buscarlo. */
        fun showPicks() {
            tab = Tab.DECK
            scrolls[Tab.DECK.ordinal] = 0f
        }

        override fun onDraw(canvas: Canvas) {
            if (collapsed) {
                renderer.drawBubble(canvas, model, alphaLevel)
                return
            }
            val focus = model.focus?.dbfId ?: 0
            if (focus != focused) {
                focused = focus
                scrolls[scrolls.size - 1] = 0f
            }
            renderer.draw(canvas, width.toFloat(), height.toFloat(), model, tab, scrolls[page], alphaLevel)
            // La lista ha menguado: se recoloca y se pinta otra vez
            val limit = (renderer.contentHeight - renderer.bodyHeight).coerceAtLeast(0f)
            if (scrolls[page] > limit) {
                scrolls[page] = limit
                postInvalidateOnAnimation()
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressed = renderer.targetAt(event.x, event.y)
                    dragging = false
                    lastX = event.rawX
                    lastY = event.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - lastX
                    val dy = event.rawY - lastY
                    val movable = pressed is Target.Header || pressed is Target.Collapse
                    if (movable && !dragging && (abs(dx) > SLOP * density || abs(dy) > SLOP * density)) dragging = true
                    if (dragging) {
                        moveBy(dx, dy)
                        lastX = event.rawX
                        lastY = event.rawY
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                    dragging = false
                    pressed = null
                    // Se cancela el gesto para que soltar no cuente como un toque
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    gestures.onTouchEvent(cancel)
                    cancel.recycle()
                    snap()
                    return true
                }
            }
            gestures.onTouchEvent(event)
            return true
        }
    }

    private companion object {
        const val SLOP = 8f
    }
}
