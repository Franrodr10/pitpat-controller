package com.tabernatracker.app.ocr

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** El dibujo de una carta, preparado con todos los giros con los que puede verse. */
class CardPicture(
    val id: Int, internal val large: IntArray, internal val small: FloatArray,
    /** Qué bandas bastan para reconocerla: una tira que es casi un degradado se parece a cualquier cosa. */
    internal val trusted: BooleanArray,
)

/**
 * Una carta encontrada por su dibujo. [x] e [y] son el centro de la parte del dibujo que se mira, en altos de pantalla ([x] desde
 * el centro de la pantalla); [bands] dice cuánto del dibujo hizo falta (1: solo la tira izquierda; 4: casi entero) y [margin],
 * cuánto pasa de lo exigido.
 */
data class ArtHit(val id: Int, val x: Float, val y: Float, val angle: Int, val score: Float, val bands: Int, val margin: Float)

/** Zona de la pantalla en altos de pantalla; la x se cuenta desde el centro, que es como Hearthstone coloca el tablero. */
data class ArtArea(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * Reconoce cartas por su dibujo, sin leer nada: sirve con la mano cerrada, donde el nombre no se ve o es diminuto. La cuenta
 * pesada está en jni/hsocr.c; aquí se preparan las plantillas y se reparten los sitios.
 */
object ArtFinder {
    private const val SIDE = 36
    private const val BANDS = 4
    private const val ROW = BANDS + 1

    /** Dos tamaños: con el pequeño se busca por toda la zona y con el grande se confirma. */
    private const val HALF = SIDE / 2
    private val SIDES = intArrayOf(SIDE, HALF)
    private const val SMALL = HALF * HALF * 4 + BANDS * 8

    /** Ancho de la imagen de la carta dentro de la plantilla, en puntos. */
    private const val CARD = 56f
    private const val STEP_DEGREES = 3
    private const val MAX_DEGREES = 39
    private const val ANGLES = 2 * MAX_DEGREES / STEP_DEGREES + 1

    // Sitio del dibujo en la imagen de la carta (512 × 776): la elipse de los esbirros cabe también en hechizos y armas
    private const val ART_X = 0.49f
    private const val ART_Y = 0.30f * 776f / 512f
    private const val ART_RX = 0.215f
    private const val ART_RY = 0.17f * 776f / 512f

    /** Hasta dónde llega cada banda. En una mano llena solo asoma la primera. */
    private val CUTS = floatArrayOf(0.36f, 0.42f, 0.50f, 0.62f)
    private const val CENTER_X = 0.4475f

    /** Dónde empieza y acaba cada banda en cada fila, por tamaño y giro. */
    private val spans = IntArray(SIDES.sumOf { ANGLES * it * ROW }).also { out ->
        var at = 0
        for (side in SIDES) for (a in 0 until ANGLES) {
            val (c, s) = turn(a)
            for (y in 0 until side) {
                var first = -1
                val ends = IntArray(BANDS)
                for (x in 0 until side) {
                    val (u, v) = toCard(x, y, side, c, s)
                    val dx = (u - ART_X) / ART_RX
                    val dy = (v - ART_Y) / ART_RY
                    if (dx * dx + dy * dy > 1f || u >= CUTS[BANDS - 1]) continue
                    if (first < 0) {
                        first = x
                        ends.fill(x)
                    }
                    for (k in 0 until BANDS) if (u < CUTS[k]) ends[k] = x + 1
                }
                if (first >= 0) {
                    out[at] = first
                    for (k in 0 until BANDS) out[at + k + 1] = max(ends[k], out[at + k])
                }
                at += ROW
            }
        }
    }

    private fun turn(angle: Int): Pair<Float, Float> {
        val r = Math.toRadians((angle * STEP_DEGREES - MAX_DEGREES).toDouble())
        return cos(r).toFloat() to sin(r).toFloat()
    }

    /** De un punto de la plantilla a la carta sin girar, en anchos de carta. El giro es positivo hacia la izquierda, como en la mano. */
    private fun toCard(x: Int, y: Int, side: Int, c: Float, s: Float): Pair<Float, Float> {
        val point = CARD * side / SIDE
        val dx = (x + 0.5f - side / 2f) / point
        val dy = (y + 0.5f - side / 2f) / point
        return (CENTER_X + dx * c - dy * s) to (ART_Y + dx * s + dy * c)
    }

    /** [image]: la carta entera, con las proporciones de HearthstoneJSON (512 × 776 o 256 × 388). */
    fun learn(id: Int, image: ArgbImage): CardPicture {
        val large = IntArray(ANGLES * SIDE * SIDE)
        val small = FloatArray(ANGLES * SMALL)
        val w = image.width.toFloat()
        var at = 0
        for (side in SIDES) {
            // Un punto de la plantilla cubre varios de la imagen: se promedian
            val point = CARD * side / SIDE
            val n = Math.round(w / point).coerceIn(1, 6)
            for (a in 0 until ANGLES) {
                val (c, s) = turn(a)
                for (y in 0 until side) {
                    var band = 0
                    for (x in spans[at] until spans[at + BANDS]) {
                        while (x >= spans[at + band + 1]) band++
                        val (u, v) = toCard(x, y, side, c, s)
                        var r = 0
                        var g = 0
                        var b = 0
                        for (j in 0 until n) for (i in 0 until n) {
                            val ox = ((i + 0.5f) / n - 0.5f) / point
                            val oy = ((j + 0.5f) / n - 0.5f) / point
                            val sx = ((u + ox * c - oy * s) * w).toInt().coerceIn(0, image.width - 1)
                            val sy = ((v + ox * s + oy * c) * w).toInt().coerceIn(0, image.height - 1)
                            val p = image.pixels[sy * image.stride + sx]
                            r += (p shr 16) and 255
                            g += (p shr 8) and 255
                            b += p and 255
                        }
                        val k = n * n
                        if (side == SIDE) {
                            large[(a * SIDE + y) * SIDE + x] = ((r / k) shl 16) or ((g / k) shl 8) or (b / k)
                        } else {
                            val to = a * SMALL + (y * HALF + x) * 4
                            val stats = a * SMALL + HALF * HALF * 4 + band * 8
                            small[to] = b.toFloat() / k
                            small[to + 1] = g.toFloat() / k
                            small[to + 2] = r.toFloat() / k
                            for (q in 0 until 3) {
                                small[stats + q] += small[to + q]
                                small[stats + 4 + q] += small[to + q] * small[to + q]
                            }
                        }
                    }
                    at += ROW
                }
            }
        }
        return CardPicture(id, large, small, BooleanArray(BANDS) { detail(small, it) >= MIN_DETAIL[it] })
    }

    /** Parte del dibujo (de 0 a 1), hasta la banda [last], que no se explica con un degradado suave. */
    private fun detail(small: FloatArray, last: Int): Float {
        val a = MAX_DEGREES / STEP_DEGREES
        val base = a * SMALL
        val first = ANGLES * SIDE * ROW + a * HALF * ROW
        var total = 0.0
        var rest = 0.0
        for (channel in 0 until 3) {
            // Mínimos cuadrados con 1, x, y, x², xy, y²
            val m = Array(TERMS) { DoubleArray(TERMS + 1) }
            var sum = 0.0
            var square = 0.0
            var n = 0
            fun each(action: (DoubleArray, Double) -> Unit) {
                for (y in 0 until HALF) for (x in spans[first + y * ROW] until spans[first + y * ROW + last + 1]) {
                    val u = x / 9.0 - 1
                    val v = y / 9.0 - 1
                    action(doubleArrayOf(1.0, u, v, u * u, u * v, v * v), small[base + (y * HALF + x) * 4 + channel].toDouble())
                }
            }
            each { t, value ->
                for (i in 0 until TERMS) {
                    for (j in 0 until TERMS) m[i][j] += t[i] * t[j]
                    m[i][TERMS] += t[i] * value
                }
                sum += value
                square += value * value
                n++
            }
            for (i in 0 until TERMS) {
                m[i][i] += 1e-6
                for (k in 0 until TERMS) if (k != i) {
                    val f = m[k][i] / m[i][i]
                    for (j in i..TERMS) m[k][j] -= f * m[i][j]
                }
            }
            total += square - sum * sum / n
            each { t, value ->
                var guess = 0.0
                for (i in 0 until TERMS) guess += t[i] * m[i][TERMS] / m[i][i]
                rest += (value - guess) * (value - guess)
            }
        }
        return (rest / max(total, 1.0)).toFloat()
    }

    /**
     * Busca [pictures] en [area], donde una carta mide [cardWidth] altos de pantalla (la imagen entera, con sus márgenes) y puede
     * estar girada entre [from] y [to] grados. Cada sitio se lo queda la carta que más se parece.
     */
    fun find(
        image: ArgbImage, area: ArtArea, cardWidth: Float, pictures: List<CardPicture>,
        from: Int = 0, to: Int = 0, needed: FloatArray = NEEDED,
    ): List<ArtHit> {
        if (pictures.isEmpty()) return emptyList()
        val h = image.height.toFloat()
        val step = cardWidth * h / CARD
        val left = image.width / 2f + area.left * h
        val top = area.top * h
        val w = ((area.right - area.left) * h / step).toInt()
        val height = ((area.bottom - area.top) * h / step).toInt()
        if (w < SIDE || height < SIDE) return emptyList()
        val first = ((from + MAX_DEGREES) / STEP_DEGREES).coerceIn(0, ANGLES - 1)
        val last = ((to + MAX_DEGREES) / STEP_DEGREES).coerceIn(first, ANGLES - 1)
        val out = NativeOcr.findArt(
            image.pixels, image.width, image.height, image.stride, left, top, step, w, height,
            Array(pictures.size) { pictures[it].large }, Array(pictures.size) { pictures[it].small }, spans, first, last, needed, SLACK,
        ) ?: return emptyList()
        val hits = ArrayList<ArtHit>()
        for (i in 0 until out.size / OUT) {
            val o = i * OUT
            val trusted = pictures[out[o].toInt()].trusted
            var band = -1
            for (k in 0 until BANDS) if (trusted[k] || k == BANDS - 1) if (band < 0 || out[o + 4 + k] - needed[k] >= out[o + 4 + band] - needed[band]) band = k
            if (out[o + 4 + band] < needed[band]) continue
            hits += ArtHit(
                pictures[out[o].toInt()].id,
                area.left + (out[o + 2] + SIDE / 2f) * step / h, area.top + (out[o + 3] + SIDE / 2f) * step / h,
                out[o + 1].toInt() * STEP_DEGREES - MAX_DEGREES, out[o + 4 + band], band + 1, out[o + 4 + band] - needed[band],
            )
        }
        // Dos cartas no pueden estar en el mismo sitio
        val near = cardWidth * SAME_PLACE
        val kept = ArrayList<ArtHit>()
        for (hit in hits.sortedByDescending { it.margin }) if (kept.none { hypot(it.x - hit.x, it.y - hit.y) < near }) kept += hit
        return kept.sortedBy { it.x }
    }

    /** Nota mínima según cuántas bandas se miran: cuanto menos se ve, más se exige. */
    val NEEDED = floatArrayOf(0.88f, 0.80f, 0.74f, 0.70f)
    private const val SLACK = 0.25f
    private const val TERMS = 6
    private val MIN_DETAIL = floatArrayOf(0.40f, 0.36f, 0.30f, 0f)
    private const val OUT = 4 + BANDS
    private const val SAME_PLACE = 0.2f
}
