// Derivado de "HS Deck Tracker for Android" (© stroexd y colaboradores, GPL-3.0). Modificado en diciembre de 2026.
package com.tabernatracker.app.ocr

import com.tabernatracker.app.core.OcrLine
import com.tabernatracker.app.core.byKeys
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** ONNX Runtime a través de jni/hsocr.c. */
object NativeOcr {
    external fun create(detection: ByteArray, recognition: ByteArray, threads: Int): Long
    external fun destroy(handle: Long)
    external fun lastError(): String
    external fun detect(handle: Long, pixels: IntArray, width: Int, height: Int, stride: Int, targetWidth: Int, targetHeight: Int): FloatArray?
    external fun recognize(
        handle: Long, pixels: IntArray, width: Int, height: Int, stride: Int,
        quads: FloatArray, resized: IntArray, count: Int, lineWidth: Int, allowed: ByteArray,
    ): FloatArray?
    external fun findArt(
        pixels: IntArray, width: Int, height: Int, stride: Int, left: Float, top: Float, step: Float, areaWidth: Int, areaHeight: Int,
        packs: Array<IntArray>, arts: Array<FloatArray>, spans: IntArray, firstAngle: Int, lastAngle: Int, needed: FloatArray, slack: Float,
    ): FloatArray?
}

/** Captura de pantalla en píxeles ARGB. */
class ArgbImage(val pixels: IntArray, val width: Int, val height: Int, val stride: Int = width)

/** A text line as a rotated rectangle: corners clockwise from the top left, in image pixels. */
class TextBox(val xs: FloatArray, val ys: FloatArray, val score: Float) {
    val left: Float get() = xs.min()
    val top: Float get() = ys.min()
    val right: Float get() = xs.max()
    val bottom: Float get() = ys.max()
    val width: Float get() = max(hypot(xs[1] - xs[0], ys[1] - ys[0]), hypot(xs[2] - xs[3], ys[2] - ys[3]))
    val height: Float get() = max(hypot(xs[3] - xs[0], ys[3] - ys[0]), hypot(xs[2] - xs[1], ys[2] - ys[1]))

    fun scaled(sx: Float, sy: Float) = TextBox(FloatArray(4) { xs[it] * sx }, FloatArray(4) { ys[it] * sy }, score)
}

/**
 * Lee las líneas de texto de una captura con PP-OCRv5 (PaddleOCR). El modelo de lectura conoce varios alfabetos;
 * aquí solo se le permite responder con letras latinas, cifras y signos, que es lo que hay en un cliente en español o inglés.
 */
class TextReader(detectionModel: ByteArray, recognitionModel: ByteArray, private val characters: List<String>, threads: Int) {
    private val allowed = ByteArray(characters.size + 2)
    /** Solo cifras, para los números de las cartas. */
    private val digits = ByteArray(characters.size + 2)
    private var handle: Long

    init {
        allowed[0] = 1 // vacío de CTC
        allowed[characters.size + 1] = 1 // espacio
        characters.forEachIndexed { i, c -> if (c.length == 1 && c[0] in ALLOWED) allowed[i + 1] = 1 }
        digits[0] = 1
        characters.forEachIndexed { i, c -> if (c.length == 1 && c[0] in '0'..'9') digits[i + 1] = 1 }
        handle = NativeOcr.create(detectionModel, recognitionModel, threads)
        check(handle != 0L) { NativeOcr.lastError() }
    }

    /** Líneas en coordenadas de 0 a 1; [skip] descarta cajas (en píxeles) antes de leerlas. */
    fun read(image: ArgbImage, maxSide: Int = DETECTION_MAX_SIDE, skip: (TextBox) -> Boolean = { false }): List<OcrLine> {
        val boxes = detect(image, maxSide).filterNot(skip)
        val texts = recognize(image, boxes)
        val w = image.width.toFloat()
        val h = image.height.toFloat()
        val lines = ArrayList<OcrLine>(boxes.size)
        for (i in boxes.indices) {
            val (text, confidence) = texts[i] ?: continue
            if (text.isBlank() || confidence < MIN_CONFIDENCE) continue
            val box = boxes[i]
            lines += OcrLine(
                text.trim(),
                (box.left / w).coerceIn(0f, 1f), (box.top / h).coerceIn(0f, 1f),
                (box.right / w).coerceIn(0f, 1f), (box.bottom / h).coerceIn(0f, 1f),
            )
        }
        return lines
    }

    /**
     * Solo el centro de la pantalla y a menos resolución: tarda una fracción y basta para letras grandes («¡Victoria!»).
     * Las líneas salen en coordenadas de la pantalla entera.
     */
    fun readCenter(image: ArgbImage): List<OcrLine> {
        val x0 = (image.width * CENTER_LEFT).toInt()
        val y0 = (image.height * CENTER_TOP).toInt()
        val w = image.width - 2 * x0
        val h = (image.height * (CENTER_BOTTOM - CENTER_TOP)).toInt()
        val crop = IntArray(w * h)
        for (y in 0 until h) System.arraycopy(image.pixels, (y0 + y) * image.stride + x0, crop, y * w, w)
        // Las letras del resultado miden más del 3 % del alto; lo demás ni se lee
        return read(ArgbImage(crop, w, h), CENTER_MAX_SIDE) { it.height < image.height * 0.03f }.map {
            OcrLine(
                it.text, (x0 + it.left * w) / image.width, (y0 + it.top * h) / image.height,
                (x0 + it.right * w) / image.width, (y0 + it.bottom * h) / image.height,
            )
        }
    }

    fun detect(image: ArgbImage, maxSide: Int = DETECTION_MAX_SIDE): List<TextBox> {
        val scale = min(1f, maxSide.toFloat() / max(image.width, image.height))
        val w = max(32, (image.width * scale / 32).roundToInt() * 32)
        val h = max(32, (image.height * scale / 32).roundToInt() * 32)
        val map = NativeOcr.detect(handle, image.pixels, image.width, image.height, image.stride, w, h) ?: error(NativeOcr.lastError())
        return TextDetection.boxes(map, w, h).map { it.scaled(image.width.toFloat() / w, image.height.toFloat() / h) }
    }

    /** Lee cifras en recortes que ya se sabe dónde están. */
    fun readDigits(image: ArgbImage, boxes: List<TextBox>): Array<Pair<String, Float>?> = recognize(image, boxes, digits)

    private fun recognize(image: ArgbImage, boxes: List<TextBox>, allowed: ByteArray = this.allowed): Array<Pair<String, Float>?> {
        val result = arrayOfNulls<Pair<String, Float>>(boxes.size)
        val ratios = FloatArray(boxes.size) { (boxes[it].width / max(boxes[it].height, 1f)).coerceIn(0.1f, MAX_RATIO) }
        val order = boxes.indices.sortedBy { ratios[it] }
        for (batch in order.chunked(BATCH_SIZE)) {
            val width = (HEIGHT * max(MIN_WIDTH / HEIGHT, batch.maxOf { ratios[it] })).toInt()
            val quads = FloatArray(batch.size * 8)
            val resized = IntArray(batch.size)
            batch.forEachIndexed { n, index ->
                val box = boxes[index]
                for (k in 0 until 4) {
                    quads[n * 8 + k * 2] = box.xs[k]
                    quads[n * 8 + k * 2 + 1] = box.ys[k]
                }
                resized[n] = min(width, ceil(HEIGHT * ratios[index]).toInt())
            }
            val output = NativeOcr.recognize(
                handle, image.pixels, image.width, image.height, image.stride, quads, resized, batch.size, width, allowed,
            ) ?: error(NativeOcr.lastError())
            val steps = output[0].toInt()
            batch.forEachIndexed { n, index -> result[index] = decode(output, 1 + n * steps * 2, steps) }
        }
        return result
    }

    /** CTC voraz: 0 es el vacío, luego los caracteres y al final el espacio. */
    private fun decode(output: FloatArray, offset: Int, steps: Int): Pair<String, Float> {
        val text = StringBuilder()
        var sum = 0f
        var count = 0
        var previous = -1
        for (t in 0 until steps) {
            val best = output[offset + 2 * t].toInt()
            if (best != 0 && best != previous) {
                text.append(characters.getOrNull(best - 1) ?: " ")
                sum += output[offset + 2 * t + 1]
                count++
            }
            previous = best
        }
        return text.toString() to if (count == 0) 0f else sum / count
    }

    fun close() {
        if (handle != 0L) NativeOcr.destroy(handle)
        handle = 0
    }

    private companion object {
        const val DETECTION_MAX_SIDE = 1280
        const val CENTER_MAX_SIDE = 640
        const val CENTER_LEFT = 0.22f
        const val CENTER_TOP = 0.2f
        const val CENTER_BOTTOM = 0.92f
        const val HEIGHT = 48f
        const val MIN_WIDTH = 320f
        const val MAX_RATIO = 25f
        const val BATCH_SIZE = 6
        const val MIN_CONFIDENCE = 0.5f
        val ALLOWED: Set<Char> = (('A'..'Z') + ('a'..'z') + ('0'..'9') + " .,:;'’!¡?¿-()/+%&\"ÁÉÍÓÚÜÑáéíóúüñÀÈÌÒÙàèìòùÂÊÎÔÛâêîôûÄËÏÖäëïöÇçßÅåØøÆæ".toList()).toSet()
    }
}

/** DB post-processing: text regions of the probability map as rotated rectangles, grown by the unclip ratio. */
object TextDetection {
    private const val THRESHOLD = 0.3f
    private const val BOX_THRESHOLD = 0.6f
    private const val UNCLIP_RATIO = 1.5f
    private const val MIN_SIZE = 3f
    private const val MAX_CANDIDATES = 1000

    fun boxes(map: FloatArray, width: Int, height: Int): List<TextBox> {
        val labels = IntArray(width * height)
        val rowMin = IntArray(height)
        val rowMax = IntArray(height)
        val stack = IntArray(width * height)
        val result = ArrayList<TextBox>()
        var label = 0
        for (start in map.indices) {
            if (map[start] <= THRESHOLD || labels[start] != 0) continue
            if (++label > MAX_CANDIDATES) break
            // Row-major scanning reaches every region at its top row first
            val top = start / width
            var bottom = top - 1
            var size = 0
            stack[size++] = start
            labels[start] = label
            var pixels = 0
            var sum = 0f
            while (size > 0) {
                val p = stack[--size]
                val x = p % width
                val y = p / width
                while (bottom < y) {
                    bottom++
                    rowMin[bottom] = Int.MAX_VALUE
                    rowMax[bottom] = -1
                }
                rowMin[y] = min(rowMin[y], x)
                rowMax[y] = max(rowMax[y], x)
                pixels++
                sum += map[p]
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny < 0 || ny >= height) continue
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx < 0 || nx >= width) continue
                        val q = ny * width + nx
                        if (labels[q] == 0 && map[q] > THRESHOLD) {
                            labels[q] = label
                            stack[size++] = q
                        }
                    }
                }
            }
            if (pixels < 4) continue
            val points = ArrayList<Point>()
            for (r in top..bottom) {
                if (rowMax[r] < 0) continue
                points += Point(rowMin[r].toFloat(), r.toFloat())
                if (rowMax[r] != rowMin[r]) points += Point(rowMax[r].toFloat(), r.toFloat())
            }
            // Scored over the region itself rather than its rectangle (PaddleOCR's "slow" mode): card names are curved
            val score = sum / pixels
            if (score < BOX_THRESHOLD) continue
            val rect = minAreaRect(convexHull(points)) ?: continue
            if (min(rect.halfAlong, rect.halfAcross) * 2 < MIN_SIZE) continue
            val along = rect.halfAlong * 2
            val across = rect.halfAcross * 2
            val distance = along * across * UNCLIP_RATIO / (2 * (along + across))
            val grown = rect.copy(halfAlong = rect.halfAlong + distance, halfAcross = rect.halfAcross + distance)
            if (min(grown.halfAlong, grown.halfAcross) * 2 < MIN_SIZE + 2) continue
            result += grown.toBox(score)
        }
        return result
    }

    data class Point(val x: Float, val y: Float)

    /** [ax], [ay] point along the text (rightwards), the across axis points down. */
    data class Rect(val cx: Float, val cy: Float, val ax: Float, val ay: Float, val halfAlong: Float, val halfAcross: Float) {
        fun toBox(score: Float): TextBox {
            val bx = -ay
            val by = ax
            val xs = floatArrayOf(-1f, 1f, 1f, -1f)
            val ys = floatArrayOf(-1f, -1f, 1f, 1f)
            return TextBox(
                FloatArray(4) { cx + xs[it] * halfAlong * ax + ys[it] * halfAcross * bx },
                FloatArray(4) { cy + xs[it] * halfAlong * ay + ys[it] * halfAcross * by },
                score,
            )
        }
    }

    fun convexHull(points: List<Point>): List<Point> {
        val sorted = points.distinct().sortedWith(byKeys({ it.x }, { it.y }))
        if (sorted.size < 3) return sorted
        fun cross(o: Point, a: Point, b: Point) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        val hull = ArrayList<Point>()
        for (pass in 0..1) {
            val start = hull.size
            for (p in if (pass == 0) sorted else sorted.asReversed()) {
                while (hull.size >= start + 2 && cross(hull[hull.size - 2], hull[hull.size - 1], p) <= 0) hull.removeAt(hull.size - 1)
                hull += p
            }
            hull.removeAt(hull.size - 1)
        }
        return hull
    }

    /** Smallest rectangle around a convex hull; its long side is taken as the text direction only if it isn't steep. */
    fun minAreaRect(hull: List<Point>): Rect? {
        if (hull.isEmpty()) return null
        if (hull.size == 1) return Rect(hull[0].x, hull[0].y, 1f, 0f, 0f, 0f)
        var best: Rect? = null
        var bestArea = Float.MAX_VALUE
        for (i in hull.indices) {
            val a = hull[i]
            val b = hull[(i + 1) % hull.size]
            val length = hypot(b.x - a.x, b.y - a.y)
            if (length == 0f) continue
            val ex = (b.x - a.x) / length
            val ey = (b.y - a.y) / length
            var minU = Float.MAX_VALUE
            var maxU = -Float.MAX_VALUE
            var minV = Float.MAX_VALUE
            var maxV = -Float.MAX_VALUE
            for (p in hull) {
                val u = p.x * ex + p.y * ey
                val v = -p.x * ey + p.y * ex
                minU = min(minU, u)
                maxU = max(maxU, u)
                minV = min(minV, v)
                maxV = max(maxV, v)
            }
            val area = (maxU - minU) * (maxV - minV)
            if (area < bestArea - 1e-3f) {
                bestArea = area
                val mu = (minU + maxU) / 2
                val mv = (minV + maxV) / 2
                best = Rect(mu * ex - mv * ey, mu * ey + mv * ex, ex, ey, (maxU - minU) / 2, (maxV - minV) / 2)
            }
        }
        return best?.let(::upright)
    }

    /** Hearthstone's text runs horizontally: the axis closer to horizontal becomes the text direction. */
    private fun upright(rect: Rect): Rect {
        var r = rect
        if (abs(r.ay) > abs(r.ax)) r = Rect(r.cx, r.cy, -r.ay, r.ax, r.halfAcross, r.halfAlong)
        if (r.ax < 0) r = r.copy(ax = -r.ax, ay = -r.ay)
        val norm = sqrt(r.ax * r.ax + r.ay * r.ay)
        return r.copy(ax = r.ax / norm, ay = r.ay / norm)
    }
}
