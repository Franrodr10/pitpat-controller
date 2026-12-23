package com.tabernatracker.app.ocr

import com.tabernatracker.app.core.CardFace
import com.tabernatracker.app.core.CardSpot
import com.tabernatracker.app.core.FaceValue
import com.tabernatracker.app.core.OcrLine
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Lee coste, ataque y salud de cartas ampliadas. El detector de texto no ve esas cifras sueltas y enormes, así que se buscan por
 * su forma (blancas o verdes, de cierto tamaño y en su sitio respecto al nombre) y se leen recortadas.
 */
object CardFaces {
    /** Sitio de cada cifra respecto al centro del nombre, en anchos de carta (medido en las imágenes del juego). */
    private class Slot(val dx: Float, val dy: Float)
    private val slots = listOf(Slot(-0.334f, -0.527f), Slot(-0.318f, 0.453f), Slot(0.340f, 0.463f))

    /** Alto de las cifras, en anchos de carta. */
    private const val DIGIT = 0.137f

    private class Glyph(val left: Int, val top: Int, val right: Int, val bottom: Int, val green: Boolean) {
        val cx get() = (left + right) / 2f
        val cy get() = (top + bottom) / 2f
        val height get() = bottom - top + 1
    }

    /** [spots]: el nombre de cada carta, de izquierda a derecha. [lines]: lo que ya se leyó en la misma captura. */
    fun read(reader: TextReader, image: ArgbImage, lines: List<OcrLine>, spots: List<CardSpot>): List<CardFace> {
        val xs = spots.map { it.x * image.width }
        val ys = spots.map { it.y * image.height }
        val step = (1 until xs.size).map { xs[it] - xs[it - 1] }.minOrNull() ?: (image.height * 0.4f)
        val found = xs.indices.map { i -> glyphs(image, xs[i], ys[i], step) }
        val width = cardWidth(found, xs, ys) ?: return spots.map { text(it, lines, image, step * 0.95f, null) }
        val boxes = ArrayList<TextBox>()
        val places = ArrayList<Triple<Int, Int, Glyph>>()
        for (i in xs.indices) slots.forEachIndexed { s, slot ->
            val x = xs[i] + slot.dx * width
            val y = ys[i] + slot.dy * width
            val glyph = found[i].filter { it.height in (DIGIT * width * 0.75f).toInt()..(DIGIT * width * 1.3f).toInt() }.minByOrNull { hypot(it.cx - x, it.cy - y) }
            if (glyph != null && hypot(glyph.cx - x, glyph.cy - y) < 0.09f * width) {
                val pad = glyph.height * 0.28f
                val l = max(0f, glyph.left - pad * 1.5f)
                val r = min(image.width - 1f, glyph.right + pad * 1.5f)
                val t = max(0f, glyph.top - pad)
                val b = min(image.height - 1f, glyph.bottom + pad)
                boxes += TextBox(floatArrayOf(l, r, r, l), floatArrayOf(t, t, b, b), 1f)
                places += Triple(i, s, glyph)
            }
        }
        val texts = reader.readDigits(image, boxes)
        val values = Array(xs.size) { arrayOfNulls<FaceValue>(3) }
        places.forEachIndexed { n, (i, s, glyph) ->
            val (text, score) = texts[n] ?: return@forEachIndexed
            val number = text.trim().toIntOrNull() ?: return@forEachIndexed
            if (score >= 0.5f && number in 0..99) values[i][s] = FaceValue(number, glyph.green)
        }
        return spots.mapIndexed { i, spot -> text(spot, lines, image, width, values[i]) }
    }

    /** Lo escrito debajo del nombre: la caja de texto y, al pie, el tipo de esbirro. */
    private fun text(spot: CardSpot, lines: List<OcrLine>, image: ArgbImage, width: Float, values: Array<FaceValue?>?): CardFace {
        val body = ArrayList<OcrLine>()
        val foot = ArrayList<OcrLine>()
        for (line in lines) {
            val dx = (line.centerX - spot.x) * image.width / width
            val dy = (line.centerY - spot.y) * image.height / width
            if (abs(dx) > 0.3f) continue
            if (dy in 0.08f..0.52f) body += line
            if (dy in 0.40f..0.54f && abs(dx) < 0.12f) foot += line
        }
        return CardFace(values?.get(0), values?.get(1), values?.get(2), body.sortedBy { it.centerY }.map { it.text }, foot.map { it.text }, values != null)
    }

    /** Cada cifra propone un ancho de carta según dónde está y lo que mide; vale el que más se repite. */
    private fun cardWidth(found: List<List<Glyph>>, xs: List<Float>, ys: List<Float>): Float? {
        val votes = ArrayList<Float>()
        found.forEachIndexed { i, glyphs ->
            for (g in glyphs) for (s in slots) {
                val byX = (g.cx - xs[i]) / s.dx
                val byY = (g.cy - ys[i]) / s.dy
                val bySize = g.height / DIGIT
                if (byX <= 0 || byY <= 0 || byX / byY !in 0.78f..1.28f || bySize / byY !in 0.75f..1.3f) continue
                votes += (byX + byY) / 2
            }
        }
        val best = votes.maxByOrNull { v -> votes.count { abs(it - v) < v * 0.06f } } ?: return null
        val near = votes.filter { abs(it - best) < best * 0.06f }
        return if (near.size < 2) null else near.average().toFloat()
    }

    /** Manchas blancas (o verdes, si el juego resalta un valor cambiado) alrededor de una carta. */
    private fun glyphs(image: ArgbImage, x: Float, y: Float, step: Float): List<Glyph> {
        val left = max(0, (x - step * 0.62f).toInt())
        val right = min(image.width - 1, (x + step * 0.62f).toInt())
        val top = max(0, (y - step * 0.85f).toInt())
        val bottom = min(image.height - 1, (y + step * 0.8f).toInt())
        val w = right - left + 1
        val h = bottom - top + 1
        if (w < 20 || h < 20) return emptyList()
        // 1 blanco, 2 verde
        val mask = ByteArray(w * h)
        for (row in 0 until h) {
            var p = (top + row) * image.stride + left
            for (col in 0 until w) {
                val c = image.pixels[p++]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                if (min(r, min(g, b)) >= WHITE) mask[row * w + col] = 1 else if (g >= 200 && r <= 120 && b <= 120) mask[row * w + col] = 2
            }
        }
        val low = step * DIGIT * 0.45f
        val high = step * DIGIT * 1.6f
        val stack = IntArray(w * h)
        val parts = ArrayList<Glyph>()
        for (start in mask.indices) {
            val kind = mask[start]
            if (kind.toInt() == 0) continue
            var size = 0
            stack[size++] = start
            mask[start] = 0
            var l = w; var r = 0; var t = h; var b = 0; var count = 0
            while (size > 0) {
                val p = stack[--size]
                val px = p % w
                val py = p / w
                count++
                if (px < l) l = px
                if (px > r) r = px
                if (py < t) t = py
                if (py > b) b = py
                if (px > 0 && mask[p - 1] == kind) { mask[p - 1] = 0; stack[size++] = p - 1 }
                if (px < w - 1 && mask[p + 1] == kind) { mask[p + 1] = 0; stack[size++] = p + 1 }
                if (py > 0 && mask[p - w] == kind) { mask[p - w] = 0; stack[size++] = p - w }
                if (py < h - 1 && mask[p + w] == kind) { mask[p + w] = 0; stack[size++] = p + w }
            }
            val gh = b - t + 1
            val gw = r - l + 1
            if (gh < low || gh > high || gw > gh * 1.2f || count < gw * gh * 0.2f) continue
            parts += Glyph(left + l, top + t, left + r, top + b, kind.toInt() == 2)
        }
        // Dos cifras seguidas son un solo número
        parts.sortBy { it.left }
        val result = ArrayList<Glyph>()
        for (g in parts) {
            val last = result.lastOrNull { abs(it.cy - g.cy) < g.height * 0.2f && abs(it.height - g.height) < g.height * 0.25f && g.left - it.right in -2..(g.height * 0.65f).toInt() && it.right - it.left < it.height * 1.2f }
            if (last != null) {
                result.remove(last)
                result += Glyph(last.left, min(last.top, g.top), g.right, max(last.bottom, g.bottom), last.green)
            } else {
                result += g
            }
        }
        return result
    }

    private const val WHITE = 232
}
