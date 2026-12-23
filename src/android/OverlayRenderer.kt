package com.tabernatracker.app

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.tabernatracker.app.core.Advice
import com.tabernatracker.app.core.Card
import com.tabernatracker.app.core.CardRow
import com.tabernatracker.app.core.CardType
import com.tabernatracker.app.core.FocusBuilder
import com.tabernatracker.app.core.FocusView
import com.tabernatracker.app.core.GameLanguage
import com.tabernatracker.app.core.OptionRow
import com.tabernatracker.app.core.Settings
import com.tabernatracker.app.core.HsClass
import com.tabernatracker.app.core.MatchResult
import com.tabernatracker.app.core.OverlayModel
import com.tabernatracker.app.core.SecretRow
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class Tab { DECK, OPPONENT, MENU }

/** Lo que hay debajo del dedo. */
sealed class Target {
    object Header : Target()
    object Collapse : Target()
    object Body : Target()
    class SelectTab(val tab: Tab) : Target()
    class DeckCard(val dbfId: Int) : Target()
    class OpponentCard(val index: Int, val dbfId: Int) : Target()
    class Action(val id: String) : Target()

    /** Una carta que se puede ver en grande. */
    class Card(val dbfId: Int) : Target()
    object CloseFocus : Target()
}

/**
 * Pinta la ventana flotante. Solo usa Canvas y Paint, así que las medidas y los toques se prueban fuera del móvil.
 * Todas las medidas van en dp y se multiplican por [unit].
 */
class OverlayRenderer(private val density: Float) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val rect = RectF()
    private val regular = Typeface.create("sans-serif", Typeface.NORMAL)
    private val bold = Typeface.create("sans-serif-medium", Typeface.BOLD)
    private val targets = ArrayList<Pair<RectF, Target>>()

    var scale = 1f
    var showOdds = true
    var oddsDraws = 1

    /** Pinta el dibujo de una carta en ese hueco. Devuelve false si aún no lo tiene. */
    var art: ((Canvas, String, RectF) -> Boolean)? = null
    private val unit: Float get() = density * scale

    /** Alto total del contenido de la pestaña, para el desplazamiento. */
    var contentHeight = 0f
        private set
    var bodyHeight = 0f
        private set

    fun targetAt(x: Float, y: Float): Target? = targets.lastOrNull { it.first.contains(x, y) }?.second

    val bubbleSize: Int get() = (BUBBLE * unit).roundToInt()

    private fun argb(alpha: Float, rgb: Long): Int = ((alpha * 255).roundToInt() shl 24) or (rgb and 0xFFFFFF).toInt()

    private fun box(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, color: Int, radius: Float = 0f) {
        fill.color = color
        rect.set(l, t, r, b)
        if (radius > 0) canvas.drawRoundRect(rect, radius, radius, fill) else canvas.drawRect(rect, fill)
    }

    private fun label(
        canvas: Canvas, value: String, x: Float, centerY: Float, size: Float, color: Int,
        strong: Boolean = false, align: Paint.Align = Paint.Align.LEFT, maxWidth: Float = Float.MAX_VALUE,
    ): Float {
        text.typeface = if (strong) bold else regular
        text.textSize = size * unit
        text.color = color
        text.textAlign = align
        val shown = ellipsize(value, maxWidth)
        canvas.drawText(shown, x, centerY - (text.ascent() + text.descent()) / 2, text)
        return text.measureText(shown)
    }

    /** Con decimal si es pequeña: de 30 a 38 cartas, un 3,3 % pasa a 2,6 % y redondeando no se notaría. */
    private fun odds(chance: Double): String {
        val tenths = (chance * 1000).roundToInt()
        return if (tenths >= 100 || tenths % 10 == 0) "${(chance * 100).roundToInt()}%" else "${tenths / 10},${tenths % 10}%"
    }

    private fun ellipsize(value: String, maxWidth: Float): String {
        if (maxWidth == Float.MAX_VALUE || text.measureText(value) <= maxWidth) return value
        var end = value.length
        while (end > 1 && text.measureText(value, 0, end) + text.measureText("…") > maxWidth) end--
        return value.substring(0, end).trimEnd() + "…"
    }

    fun drawBubble(canvas: Canvas, model: OverlayModel, alpha: Float) {
        targets.clear()
        val size = BUBBLE * unit
        box(canvas, 0f, 0f, size, size, argb(alpha, INK), size / 2)
        box(canvas, 2 * unit, 2 * unit, size - 2 * unit, size - 2 * unit, argb(alpha, PANEL), size / 2)
        val value = if (model.deckKnown) model.left.toString() else "TT"
        label(canvas, value, size / 2, size / 2, 15f, GOLD, strong = true, align = Paint.Align.CENTER)
        targets += RectF(0f, 0f, size, size) to Target.Collapse
    }

    fun draw(canvas: Canvas, width: Float, height: Float, model: OverlayModel, tab: Tab, scroll: Float, alpha: Float) {
        targets.clear()
        val u = unit
        val pad = 5 * u
        box(canvas, 0f, 0f, width, height, argb(alpha, PANEL), 7 * u)

        // Cabecera: se arrastra desde aquí
        val head = 32 * u
        box(canvas, 0f, 0f, width, head, argb(alpha, INK), 7 * u)
        box(canvas, 0f, head - 7 * u, width, head, argb(alpha, INK))
        targets += RectF(0f, 0f, width, head) to Target.Header
        val button = 28 * u
        label(canvas, model.deckName, pad, 10.5f * u, 10.5f, WHITE, strong = true, maxWidth = width - button - pad)
        val detail = when {
            model.warning != null -> model.warning.orEmpty()
            model.mulligan.isNotEmpty() -> "Mulligan"
            model.deckKnown && model.turn > 0 && model.inGame ->
                // Con cartas añadidas o destruidas, «31/30» no se entendería
                (if (model.added.isEmpty() && model.lost == 0 && model.left <= model.total) "${model.left}/${model.total}" else "${model.left} cartas") + " · T${model.turn}" + (model.clock?.let { " · ${time(it.seconds)}" } ?: order(model))
            model.clock != null && model.inGame -> "T${model.turn}" + model.clock?.let { " · ${time(it.seconds)}" }.orEmpty()
            else -> model.status
        }
        // La mecha se enciende a falta de unos 20 segundos de los 75
        val late = model.clock?.let { it.mine && it.seconds >= 50 } == true
        label(canvas, detail, pad, 23.5f * u, 9f, if (model.warning != null) RED else if (late) GOLD else MUTED, strong = late, maxWidth = width - button - pad)
        fill.color = MUTED
        canvas.drawRect(width - 20 * u, 15 * u, width - 9 * u, 17 * u, fill)
        targets += RectF(width - button, 0f, width, head) to Target.Collapse

        val focus = model.focus
        if (focus != null) {
            focus(canvas, width, height, head, pad, focus, scroll)
            return
        }

        // Pestañas
        val tabs = 24 * u
        val names = listOf(Tab.DECK to "Mazo", Tab.OPPONENT to "Rival", Tab.MENU to "•••")
        val widths = floatArrayOf(0.38f, 0.38f, 0.24f)
        var x = 0f
        names.forEachIndexed { i, (key, name) ->
            val w = width * widths[i]
            val selected = key == tab
            label(canvas, name, x + w / 2, head + tabs / 2, 10f, if (selected) GOLD else MUTED, strong = selected, align = Paint.Align.CENTER)
            if (selected) box(canvas, x + 4 * u, head + tabs - 2 * u, x + w - 4 * u, head + tabs, GOLD)
            targets += RectF(x, head, x + w, head + tabs) to Target.SelectTab(key)
            x += w
        }

        // Contenido desplazable
        val top = head + tabs + 2 * u
        bodyHeight = height - top - 4 * u
        targets += RectF(0f, top, width, height) to Target.Body
        canvas.save()
        canvas.clipRect(0f, top, width, top + bodyHeight)
        val body = Body(canvas, width, pad, top, top + bodyHeight, top - scroll)
        when {
            model.mulligan.isNotEmpty() && tab == Tab.DECK -> body.mulligan(model)
            tab == Tab.DECK -> body.deck(model)
            tab == Tab.OPPONENT -> body.opponent(model)
            else -> body.menu(model)
        }
        contentHeight = body.y + scroll - top
        canvas.restore()
        scrollBar(canvas, width, top, scroll)
    }

    private fun scrollBar(canvas: Canvas, width: Float, top: Float, scroll: Float) {
        val u = unit
        if (contentHeight > bodyHeight + 1) {
            val size = max(14 * u, bodyHeight * bodyHeight / contentHeight)
            val at = top + (bodyHeight - size) * (scroll / (contentHeight - bodyHeight)).coerceIn(0f, 1f)
            box(canvas, width - 2.5f * u, at, width - 1 * u, at + size, argb(0.5f, 0xFFFFFF), u)
        }
    }

    /** Lo que puede salir de una carta ocupa el sitio de las pestañas hasta que se cierra. */
    private fun focus(canvas: Canvas, width: Float, height: Float, head: Float, pad: Float, view: FocusView, scroll: Float) {
        val u = unit
        val bar = 28 * u
        val close = 30 * u
        label(canvas, view.name, pad, head + bar / 2, 11f, GOLD, strong = true, maxWidth = width - close - pad)
        fill.color = MUTED
        val cx = width - close / 2
        val cy = head + bar / 2
        fill.strokeWidth = 1.8f * u
        canvas.drawLine(cx - 4.5f * u, cy - 4.5f * u, cx + 4.5f * u, cy + 4.5f * u, fill)
        canvas.drawLine(cx - 4.5f * u, cy + 4.5f * u, cx + 4.5f * u, cy - 4.5f * u, fill)
        targets += RectF(0f, head, width - close, head + bar) to Target.Card(view.dbfId)
        targets += RectF(width - close, head, width, head + bar) to Target.CloseFocus
        val top = head + bar
        bodyHeight = height - top - 4 * u
        targets += RectF(0f, top, width, height) to Target.Body
        canvas.save()
        canvas.clipRect(0f, top, width, top + bodyHeight)
        val body = Body(canvas, width, pad, top, top + bodyHeight, top - scroll)
        body.focus(view)
        contentHeight = body.y + scroll - top
        canvas.restore()
        scrollBar(canvas, width, top, scroll)
    }

    /** Líneas del texto de cada carta: medirlas cuesta y la lista se repinta cada segundo. */
    private val wrapped = HashMap<Int, List<String>>()
    private var wrappedFor = 0f

    /** La carta escrita, mientras llega su imagen o si no hay conexión. */
    fun drawCard(canvas: Canvas, width: Float, height: Float, card: Card, language: GameLanguage, loading: Boolean) {
        val u = unit
        val pad = 14 * u
        box(canvas, 0f, 0f, width, height, argb(0.98f, PANEL), 12 * u)
        box(canvas, pad, pad, pad + 30 * u, pad + 30 * u, argb(1f, MANA), 6 * u)
        label(canvas, card.cost.toString(), pad + 15 * u, pad + 15 * u, 17f, WHITE, strong = true, align = Paint.Align.CENTER)
        label(canvas, card.name(language), pad + 38 * u, pad + 15 * u, 13f, WHITE, strong = true, maxWidth = width - 2 * pad - 38 * u)
        val body = Body(canvas, width, pad, 0f, height, pad + 46 * u)
        for (line in body.wrap(card.text, 12f, width - 2 * pad)) {
            label(canvas, line, pad, body.y, 12f, WHITE)
            body.y += 17 * u
        }
        if (card.type == CardType.MINION || card.type == CardType.WEAPON) {
            label(canvas, "${card.attack ?: 0}/${card.health ?: 0}", width - pad, height - pad - 8 * u, 18f, GOLD, strong = true, align = Paint.Align.RIGHT)
        }
        label(canvas, if (loading) "Bajando la imagen…" else "Sin conexión", pad, height - pad - 6 * u, 9f, MUTED)
    }

    private fun time(seconds: Int) = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

    private fun order(model: OverlayModel): String = when (model.wentFirst) {
        true -> " · 1.º"
        false -> " · 2.º"
        null -> ""
    }

    private inner class Body(
        val canvas: Canvas, val width: Float, val pad: Float, val top: Float, val bottom: Float, var y: Float,
    ) {
        val u = unit

        fun visible(height: Float) = y + height > top && y < bottom

        /** Los toques fuera de la zona visible no cuentan. */
        fun target(l: Float, t: Float, r: Float, b: Float, value: Target) {
            val from = max(t, top)
            val to = min(b, bottom)
            if (to > from) targets += RectF(l, from, r, to) to value
        }

        fun title(value: String, color: Int = MUTED) {
            if (visible(17 * u)) label(canvas, value, pad, y + 10 * u, 9f, color, strong = true, maxWidth = width - 2 * pad)
            y += 17 * u
        }

        fun note(value: String) {
            for (line in wrap(value, 9f, width - 2 * pad)) {
                if (visible(13 * u)) label(canvas, line, pad, y + 6.5f * u, 9f, MUTED)
                y += 13 * u
            }
            y += 3 * u
        }

        fun wrap(value: String, size: Float, maxWidth: Float): List<String> {
            text.typeface = regular
            text.textSize = size * unit
            val lines = ArrayList<String>()
            var line = ""
            for (word in value.split(' ')) {
                val next = if (line.isEmpty()) word else "$line $word"
                if (line.isNotEmpty() && text.measureText(next) > maxWidth) {
                    lines += line
                    line = word
                } else {
                    line = next
                }
            }
            if (line.isNotEmpty()) lines += line
            return lines
        }

        /** «− Coste 3 +», para las que dependen de lo que pase en la partida. */
        fun costPicker(cost: Int) = stepper("Coste $cost", "cost")

        /** «− texto +»: cada lado lanza la acción con «:-1» o «:1». */
        fun stepper(what: String, action: String) {
            val h = 26 * u
            if (visible(h)) {
                val side = 30 * u
                box(canvas, pad - 2 * u, y, width - pad + 2 * u, y + h - 3 * u, argb(0.95f, ROW), 4 * u)
                val middle = y + (h - 3 * u) / 2
                label(canvas, "−", pad + side / 2, middle, 15f, GOLD, strong = true, align = Paint.Align.CENTER)
                label(canvas, what, width / 2, middle, 10.5f, WHITE, strong = true, align = Paint.Align.CENTER)
                label(canvas, "+", width - pad - side / 2, middle, 15f, GOLD, strong = true, align = Paint.Align.CENTER)
                target(0f, y, width * 0.42f, y + h, Target.Action("$action:-1"))
                target(width * 0.58f, y, width, y + h, Target.Action("$action:1"))
            }
            y += h
        }

        fun focus(view: FocusView) {
            val cost = view.cost
            if (cost != null) {
                note("El coste depende de la partida:")
                costPicker(cost)
                if (view.groups.isEmpty()) note("No hay ninguna de ese coste.")
            }
            view.groups.forEachIndexed { i, g ->
                if (i > 0) y += 8 * u
                title(g.title, GOLD)
                y -= 3 * u
                note(g.detail)
                val each = g.uniform?.let { if (g.title.startsWith("Descubre")) "sale el ${FocusBuilder.percent(it)} de las veces" else "${FocusBuilder.percent(it)} cada una" }
                if (g.count == 1) note("Solo puede ser esta") else note(listOfNotNull("${g.count} opciones", each).joinToString(", ") + if (g.summary.isEmpty()) "" else ". ${g.summary}")
                for (row in g.rows) option(row)
                if (g.count > g.rows.size) note("Y ${g.count - g.rows.size} más. En la app están todas.")
            }
        }

        /** Dibujo, coste, nombre y probabilidad; debajo, lo que hace. */
        fun option(row: OptionRow) {
            if (wrappedFor != width * u) {
                wrapped.clear()
                wrappedFor = width * u
            }
            val lines = wrapped.getOrPut(row.dbfId) {
                val all = wrap(listOf(row.stats, row.text).filter { it.isNotEmpty() }.joinToString("  "), 8.5f, width - 2 * pad)
                if (all.size <= TEXT_LINES) all else all.take(TEXT_LINES - 1) + all.drop(TEXT_LINES - 1).joinToString(" ")
            }
            val strip = 22 * u
            val rate = row.rate?.let { "Gana el ${(it * 100).roundToInt()} % al elegirla" }
            val h = strip + (lines.size + if (rate != null) 1 else 0) * 11.5f * u + 6 * u
            if (visible(h)) {
                val left = pad - 2 * u
                val right = width - pad + 2 * u
                val bottom = y + strip - u
                box(canvas, left, y, right, bottom, argb(0.95f, ROW), 3 * u)
                art?.invoke(canvas, row.id, RectF(right - min((bottom - y) * 4.34f, right - left - 24 * u), y, right, bottom))
                box(canvas, left, y, left + 2.5f * u, bottom, row.rarityColor.toInt(), u)
                val middle = (y + bottom) / 2
                box(canvas, left + 4 * u, y + 2.5f * u, left + 20 * u, bottom - 2.5f * u, argb(1f, MANA), 3 * u)
                label(canvas, row.cost.toString(), left + 12 * u, middle, 10.5f, WHITE, strong = true, align = Paint.Align.CENTER)
                val chance = FocusBuilder.percent(row.chance)
                text.typeface = bold
                text.textSize = 9f * u
                val used = text.measureText(chance)
                box(canvas, right - used - 8 * u, y + 3 * u, right - 2 * u, bottom - 3 * u, argb(0.78f, INK), 3 * u)
                label(canvas, chance, right - 5 * u, middle, 9f, WHITE, strong = true, align = Paint.Align.RIGHT)
                val room = right - used - 11 * u - left - 24 * u
                // Una sombra mínima para que se lea encima del dibujo
                label(canvas, row.name, left + 24.6f * u, middle + 0.7f * u, 9.5f, argb(0.85f, INK), strong = true, maxWidth = room)
                label(canvas, row.name, left + 24 * u, middle, 9.5f, WHITE, strong = true, maxWidth = room)
                var at = y + strip + 6 * u
                if (rate != null) {
                    label(canvas, rate, pad, at, 8.5f, GREEN, strong = true)
                    at += 11.5f * u
                }
                for (line in lines) {
                    label(canvas, line, pad, at, 8.5f, MUTED, maxWidth = width - 2 * pad)
                    at += 11.5f * u
                }
                target(left, y, right, y + h, Target.Card(row.dbfId))
            }
            y += h
        }

        fun card(row: CardRow, target: Target?, odds: Boolean) {
            val h = 21 * u
            if (visible(h)) {
                val gone = row.count <= 0
                val dim = if (gone) 0.38f else 1f
                val left = pad - 2 * u
                val right = width - pad + 2 * u
                box(canvas, left, y, right, y + h - 1.5f * u, argb(0.95f * dim, ROW), 3 * u)
                box(canvas, left, y, left + 2.5f * u, y + h - 1.5f * u, argb(dim, row.rarityColor), u)
                val middle = y + (h - 1.5f * u) / 2
                box(canvas, left + 4 * u, y + 2 * u, left + 20 * u, y + h - 3.5f * u, argb(dim, MANA), 3 * u)
                label(canvas, if (row.dbfId == 0) "?" else row.cost.toString(), left + 12 * u, middle, 10.5f, argb(dim, 0xFFFFFF), strong = true, align = Paint.Align.CENTER)
                var end = right - 4 * u
                val chance = row.chance
                if (odds && !gone && chance != null) {
                    end -= label(canvas, odds(chance), end, middle, 8.5f, argb(0.75f, 0xFFFFFF), align = Paint.Align.RIGHT) + 4 * u
                }
                if (row.count > 1) end -= label(canvas, "×${row.count}", end, middle, 10f, GOLD, strong = true, align = Paint.Align.RIGHT) + 3 * u
                label(canvas, row.name, left + 24 * u, middle, 9.5f, argb(dim, 0xFFFFFF), maxWidth = end - left - 24 * u)
                if (target != null) target(left, y, right, y + h, target)
            }
            y += h
        }

        /** Opciones de Descubrir o de Arena, en el mismo orden que en la pantalla. */
        fun picks(model: OverlayModel) {
            title(model.picksTitle, GOLD)
            for (row in model.picks) {
                val lines = wrap(row.detail, 8.5f, width - 2 * pad - 8 * u).take(3).ifEmpty { listOf("") }
                val h = (25 + lines.size * 11) * u
                if (visible(h)) {
                    val left = pad - 2 * u
                    val right = width - pad + 2 * u
                    val color = if (row.best) GREEN else if (row.rate == null) MUTED else WHITE
                    box(canvas, left, y, right, y + h - 3 * u, argb(0.95f, ROW), 3 * u)
                    box(canvas, left, y, left + 3 * u, y + h - 3 * u, color, u)
                    val used = label(canvas, row.rate?.let { "${(it * 100).roundToInt()} %" } ?: row.mark ?: "–", right - 5 * u, y + 10 * u, if (row.mark != null) 10f else 12f, color, strong = true, align = Paint.Align.RIGHT)
                    label(canvas, row.name, left + 8 * u, y + 10 * u, 9.5f, WHITE, strong = true, maxWidth = right - left - used - 18 * u)
                    lines.forEachIndexed { i, line -> label(canvas, line, left + 8 * u, y + (23.5f + 11 * i) * u, 8.5f, if (row.mark != null && row.best) WHITE else MUTED, maxWidth = right - left - 12 * u) }
                    target(left, y, right, y + h, Target.Card(row.dbfId))
                }
                y += h
            }
            y += 2 * u
            if (model.picksNote.isNotEmpty()) note(model.picksNote)
        }

        /** «Robos 1 2 3 5»: en cuántos robos se calcula el % de cada carta. */
        fun oddsPicker() {
            val h = 19 * u
            if (visible(h)) {
                val used = label(canvas, "Robos", pad, y + h / 2, 8.5f, MUTED)
                val room = width - pad - (pad + used + 4 * u)
                val step = room / Settings.ODDS.size
                Settings.ODDS.forEachIndexed { i, n ->
                    val left = pad + used + 4 * u + i * step
                    val on = n == oddsDraws
                    if (on) box(canvas, left + u, y + 1.5f * u, left + step - u, y + h - 1.5f * u, argb(0.95f, ROW), 4 * u)
                    label(canvas, n.toString(), left + step / 2, y + h / 2, 9.5f, if (on) GOLD else MUTED, strong = on, align = Paint.Align.CENTER)
                    target(left, y, left + step, y + h, Target.Action("odds:$n"))
                }
            }
            y += h + u
        }

        /** Entre partidas: el marcador de hoy y cómo acabó la última, para ver que se ha contado. */
        fun score(model: OverlayModel) {
            val h = 46 * u
            val today = model.session
            if (visible(h)) {
                box(canvas, pad - 2 * u, y, width - pad + 2 * u, y + h - 3 * u, argb(0.95f, ROW), 4 * u)
                label(canvas, "Hoy", pad + 4 * u, y + 11 * u, 9f, MUTED)
                label(canvas, "${today.wins} – ${today.losses}", pad + 4 * u, y + 28 * u, 17f, WHITE, strong = true)
                today.rate?.let { label(canvas, "${(it * 100).roundToInt()} %", width - pad - 4 * u, y + 28 * u, 14f, GOLD, strong = true, align = Paint.Align.RIGHT) }
            }
            y += h
            model.last?.let { m ->
                val color = when (m.result) {
                    MatchResult.WIN -> GREEN
                    MatchResult.LOSS -> RED
                    else -> MUTED
                }
                title("Última: ${m.result.spanishName.lowercase()}", color)
                note(listOf(m.deckName, if (m.opponentClass.isPlayable) "contra ${m.opponentClass.spanishName}" else "").filter { it.isNotEmpty() }.joinToString(" "))
            }
        }

        fun deck(model: OverlayModel) {
            if (!model.inGame && model.picks.isEmpty()) {
                score(model)
                note("El resultado se lee solo al acabar cada partida.")
                return
            }
            if (model.picks.isNotEmpty()) picks(model)
            if (!model.inGame && model.picks.isNotEmpty()) return
            model.fatigue?.let { title(it, GOLD) }
            if (showOdds && model.deckKnown && model.inGame) oddsPicker()
            if (!model.deckKnown) {
                note(
                    "Aún no sé qué cartas lleva. Ábrelo en tu colección y lo leo, o copia su código y abre la app.",
                )
            }
            for (row in model.deck) card(row, Target.DeckCard(row.dbfId), showOdds)
            if (model.added.isNotEmpty()) {
                y += 3 * u
                title("Añadidas al mazo", GOLD)
                for (row in model.added) card(row, Target.DeckCard(row.dbfId), showOdds)
            }
            if (model.deckKnown && model.inGame) {
                y += 3 * u
                if (model.lost > 0) note(if (model.lost == 1) "Se ha destruido 1 sin saber cuál." else "Se han destruido ${model.lost} sin saber cuáles.")
                stepper("${model.left} en el mazo", "size")
            }
            if (model.extra.isNotEmpty()) {
                y += 3 * u
                title(if (model.deckKnown) "Fuera del mazo" else "Cartas vistas")
                for (row in model.extra) card(row, Target.Card(row.dbfId), false)
            }
        }

        fun mulligan(model: OverlayModel) {
            title(if (model.mulligan.any { it.keep != null }) "Cuántos se la quedan" else "¿Te la quedas?", GOLD)
            for (row in model.mulligan) {
                val h = 36 * u
                val color = when (row.advice) {
                    Advice.KEEP -> GREEN
                    Advice.MAYBE -> GOLD
                    Advice.TOSS -> RED
                }
                if (visible(h)) {
                    val left = pad - 2 * u
                    val right = width - pad + 2 * u
                    box(canvas, left, y, right, y + h - 3 * u, argb(0.95f, ROW), 3 * u)
                    box(canvas, left, y, left + 3 * u, y + h - 3 * u, color, u)
                    val keep = row.keep
                    val word = when {
                        keep != null -> "${(keep * 100).roundToInt()} %"
                        row.advice == Advice.KEEP -> "Sí"
                        row.advice == Advice.MAYBE -> "Duda"
                        else -> "No"
                    }
                    val used = label(canvas, word, right - 5 * u, y + 10 * u, if (keep != null) 12f else 10f, color, strong = true, align = Paint.Align.RIGHT)
                    label(canvas, row.name, left + 8 * u, y + 10 * u, 9.5f, WHITE, strong = true, maxWidth = right - left - used - 18 * u)
                    label(canvas, row.detail, left + 8 * u, y + 23.5f * u, 8.5f, MUTED, maxWidth = right - left - 12 * u)
                    target(left, y, right, y + h, Target.Card(row.dbfId))
                }
                y += h
            }
            y += 2 * u
            if (model.mulliganSource.isNotEmpty()) note(model.mulliganSource)
            else if (model.mulligan.all { it.detail.startsWith("por coste") }) note("Regla general por coste: aún no tengo datos de este mazo.")
        }

        fun opponent(model: OverlayModel) {
            val cls = model.opponentClass
            title(if (cls == HsClass.UNKNOWN) "Clase sin identificar" else cls.spanishName, argb(1f, cls.color))
            for (line in model.crowdMatchups) note("HSReplay: ganas el $line")
            model.matchup?.let { note("Tú: $it") }
            if (model.opponent.isEmpty()) note("Todavía no ha jugado cartas que haya podido leer.")
            for (row in model.opponent) card(row, Target.OpponentCard(row.index, row.dbfId), false)
            model.predictionName?.let { name ->
                y += 4 * u
                title("Puede ser: $name", GOLD)
                note(model.predictionDetail)
                for (row in model.predicted) card(row, Target.Card(row.dbfId), false)
            }
            if (model.secrets.isNotEmpty()) {
                y += 4 * u
                title("Secretos que puede llevar", GOLD)
                for (row in model.secrets) secret(row)
                note("El % es de cuántos mazos del meta de esa clase lo llevan.")
            }
            model.clock?.let {
                y += 2 * u
                note("Tiempo: tú ${time(it.mySeconds)}, rival ${time(it.theirSeconds)}")
            }
        }

        fun secret(row: SecretRow) {
            val h = 18 * u
            if (visible(h)) {
                val used = label(canvas, row.share?.let { if (it < 0.01) "<1 %" else "${(it * 100).roundToInt()} %" } ?: "", width - pad, y + h / 2, 9f, MUTED, align = Paint.Align.RIGHT)
                label(canvas, row.name, pad, y + h / 2, 9.5f, WHITE, maxWidth = width - 2 * pad - used - 5 * u)
            }
            y += h
        }

        fun menu(model: OverlayModel) {
            if (model.session.games > 0) title("Hoy: ${model.session.wins} – ${model.session.losses}", WHITE)
            action("Abrir la app", "app", WHITE)
            action("Cambiar mazo", "deck", WHITE)
            action("Cambiar de lado", "side", WHITE)
            action("Ocultar", "hide", MUTED)
            y += 4 * u
            title("Solo si algo falla")
            model.last?.let { action(if (it.result == MatchResult.WIN) "La última fue derrota" else "La última fue victoria", "fix", WHITE) }
            if (model.inGame) {
                action("Acabar: gané", "win", GREEN)
                action("Acabar: perdí", "loss", RED)
            }
            action("Empezar de cero", "new", MUTED)
            note("Toca cualquier carta para verla en grande; si tiene algo al azar, sale todo lo que puede tocar. ¿Se ha saltado una? Mantenla pulsada en Mazo para marcarla robada; con doble toque vuelve al mazo. Si alguna carta mete otras en tu mazo, se suman solas; si no cuadra, corrígelo con − y + al final de la lista. En Rival, mantener pulsado la quita. Si ocultas la ventana, vuelve al salir y entrar en Hearthstone.")
        }

        fun action(name: String, id: String, color: Int) {
            val h = 28 * u
            if (visible(h)) {
                box(canvas, pad - 2 * u, y, width - pad + 2 * u, y + h - 3 * u, argb(0.95f, ROW), 4 * u)
                label(canvas, name, width / 2, y + (h - 3 * u) / 2, 10f, color, strong = true, align = Paint.Align.CENTER, maxWidth = width - 4 * pad)
                target(0f, y, width, y + h, Target.Action(id))
            }
            y += h
        }
    }

    companion object {
        const val BUBBLE = 40f
        private const val TEXT_LINES = 3
        private const val PANEL = 0x17141DL
        private const val INK = 0x0C0A11L
        private const val ROW = 0x2A2533L
        private const val MANA = 0x2D6BC4L
        private const val WHITE = 0xFFF4EFE6.toInt()
        private const val MUTED = 0xFFA9A0B3.toInt()
        private const val GOLD = 0xFFF2C14E.toInt()
        private const val GREEN = 0xFF6FD08C.toInt()
        private const val RED = 0xFFFF7B72.toInt()
    }
}
