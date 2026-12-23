package com.tabernatracker.app.ocr

import com.tabernatracker.app.core.ArtLook
import com.tabernatracker.app.core.ArtSeen
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Mira la mano, la mesa propia y la carta recién robada buscando los dibujos del mazo. Las medidas salen de capturas reales; por si en
 * otro móvil o en otra versión del juego cambia algo el tamaño, cada zona prueba varios hasta acertar y se queda con el bueno.
 */
class HandReader {
    /** Una zona de la pantalla donde las cartas salen siempre al mismo tamaño. */
    private class Zone(val area: ArtArea, val width: Float, val from: Int, val to: Int, val needed: FloatArray, val factors: FloatArray) {
        var factor = 0
        var locked = false
        var misses = 0
        var print: IntArray? = null
        var hits: List<ArtHit> = emptyList()
        var at = 0L

        fun reset() {
            print = null
            hits = emptyList()
        }
    }

    private val closed = Zone(ArtArea(0.16f, 0.83f, 1.06f, 1.03f), 0.168f, -33, 36, WEAK_HAND, floatArrayOf(1f, 0.9f, 1.11f))
    private val open = Zone(ArtArea(-0.78f, 0.60f, 0.78f, 1.0f), 0.30f, -9, 9, WEAK_HAND, floatArrayOf(1f, 0.86f, 1.16f, 1.34f))
    private val board = Zone(ArtArea(-0.74f, 0.49f, 0.74f, 0.73f), 0.285f, 0, 0, WHOLE, floatArrayOf(1f, 0.9f, 1.11f))
    private val popup = Zone(ArtArea(0.16f, 0.12f, 1.08f, 0.86f), 0.43f, 0, 0, WHOLE, floatArrayOf(1f, 0.84f, 1.19f))
    private var searched: Set<Int> = emptySet()

    /** [expected]: cuántas cartas del mazo debería haber en la mano; si no se ve ninguna, se mira si está desplegada. */
    fun look(image: ArgbImage, pictures: List<CardPicture>, expected: Int, now: Long): ArtLook? {
        val ids = pictures.mapTo(HashSet()) { it.id }
        if (ids.isEmpty()) return null
        if (ids != searched) {
            searched = ids
            for (zone in listOf(closed, open, board, popup)) zone.reset()
        }
        val small = scan(closed, image, pictures, now, expected > 0)
        val sure = small.count { sure(it, small, closed) }
        val spread = if (sure < max(1, min(expected, 2))) scan(open, image, pictures, now, expected > 1) else emptyList()
        val isOpen = spread.count { sure(it, spread, open) } > sure
        val hand = if (isOpen) spread else small
        val table = scan(board, image, pictures, now, false)
        val drawn = scan(popup, image, pictures, now, false).filter { hit ->
            // La mesa también cae en esa zona: un esbirro se ve más pequeño y en su fila
            table.none { abs(it.x - hit.x) < 0.1f && abs(it.y - hit.y) < 0.12f }
        }
        return ArtLook(
            now, ids, hand.map { ArtSeen(it.id, sure(it, hand, if (isOpen) open else closed)) }, if (isOpen) emptyList() else table.filter { it.margin >= MARGIN }.map { it.id },
            drawn.filter { it.margin >= MARGIN }.map { it.id }.distinct(), isOpen, table.map { it.id },
        )
    }

    /** Una carta de la que solo se reconoce la tira izquierda tiene que tener otra encima; si no la hay, se le exige más. */
    private fun sure(hit: ArtHit, all: List<ArtHit>, zone: Zone): Boolean {
        if (hit.margin < MARGIN) return false
        if (hit.bands > 2 || hit.margin >= MARGIN + ALONE) return true
        val reach = zone.width * zone.factors[zone.factor] * 0.62f
        return all.any { it !== hit && it.x - hit.x > 0.01f && it.x - hit.x < reach }
    }

    /** Cuántas cartas cuadran en la mano a cada tamaño: para el diagnóstico. */
    fun describe(): String = listOf("mano" to closed, "abierta" to open, "mesa" to board, "robada" to popup).joinToString(" · ") { (name, z) ->
        "$name ${z.hits.size}" + if (z.locked) " (×%.2f)".format(java.util.Locale.ROOT, z.factors[z.factor]) else ""
    }

    private fun scan(zone: Zone, image: ArgbImage, pictures: List<CardPicture>, now: Long, expected: Boolean): List<ArtHit> {
        val print = fingerprint(image, zone.area)
        val before = zone.print
        // Si en esa zona no ha cambiado nada, vale lo de antes
        if (before != null && now - zone.at < REUSE_MILLIS && same(before, print)) return zone.hits
        var hits = find(zone, image, pictures, zone.factor)
        if (!zone.locked) {
            for (f in zone.factors.indices) {
                if (f == zone.factor || (hits.isEmpty() && !expected && f > 1)) continue
                val other = find(zone, image, pictures, f)
                if (quality(other) > quality(hits)) {
                    hits = other
                    zone.factor = f
                }
            }
            if (hits.count { it.margin >= CLEAR }.let { it >= 2 || (it == 1 && zone === popup) }) zone.locked = true
        }
        zone.misses = if (expected && hits.isEmpty()) zone.misses + 1 else 0
        if (zone.misses > MANY_MISSES) {
            zone.locked = false
            zone.misses = 0
        }
        zone.print = print
        zone.hits = hits
        zone.at = now
        return hits
    }

    private fun quality(hits: List<ArtHit>): Float = hits.sumOf { (it.margin - MARGIN).coerceAtLeast(0f).toDouble() }.toFloat() + hits.count { it.margin >= MARGIN } * 0.05f

    private fun find(zone: Zone, image: ArgbImage, pictures: List<CardPicture>, factor: Int): List<ArtHit> {
        val half = image.width / 2f / image.height
        val area = ArtArea(zone.area.left.coerceAtLeast(-half), zone.area.top, zone.area.right.coerceAtMost(half), zone.area.bottom)
        return ArtFinder.find(image, area, zone.width * zone.factors[factor], pictures, zone.from, zone.to, zone.needed)
    }

    private fun fingerprint(image: ArgbImage, area: ArtArea): IntArray {
        val h = image.height
        val left = (image.width / 2 + area.left * h).toInt()
        val top = (area.top * h).toInt()
        val w = ((area.right - area.left) * h / GRID_X)
        val v = ((area.bottom - area.top) * h / GRID_Y)
        val out = IntArray(GRID_X * GRID_Y)
        for (gy in 0 until GRID_Y) for (gx in 0 until GRID_X) {
            var sum = 0
            for (sy in 0..2) for (sx in 0..2) {
                val x = (left + (gx + (sx + 0.5f) / 3) * w).toInt().coerceIn(0, image.width - 1)
                val y = (top + (gy + (sy + 0.5f) / 3) * v).toInt().coerceIn(0, h - 1)
                val p = image.pixels[y * image.stride + x]
                sum += (((p shr 16) and 255) * 54 + ((p shr 8) and 255) * 183 + (p and 255) * 19) shr 8
            }
            out[gy * GRID_X + gx] = sum / 9
        }
        return out
    }

    private fun same(a: IntArray, b: IntArray): Boolean {
        var changed = 0
        for (i in a.indices) if (abs(a[i] - b[i]) > 12 && ++changed > 2) return false
        return true
    }

    private companion object {
        /** Lo que se exige, rebajado en [MARGIN]: lo que no llega sale como «se parece», y evita dar por jugada una carta medio tapada. */
        const val MARGIN = 0.12f
        val WEAK_HAND = FloatArray(ArtFinder.NEEDED.size) { ArtFinder.NEEDED[it] - MARGIN }

        /** En la mesa y al robarla se ve el dibujo entero: solo cuenta la última banda. */
        val WHOLE = floatArrayOf(9f, 9f, 9f, 0.74f - MARGIN)
        const val CLEAR = MARGIN + 0.08f
        const val ALONE = 0.06f
        const val REUSE_MILLIS = 2_500L
        const val MANY_MISSES = 25
        const val GRID_X = 40
        const val GRID_Y = 10
    }
}
