// Derivado de "HS Deck Tracker for Android" (© stroexd y colaboradores, GPL-3.0). Modificado en diciembre de 2026.
package com.tabernatracker.app.core


import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class OcrLine(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val centerX: Float get() = (left + right) / 2
    val centerY: Float get() = (top + bottom) / 2
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/** Card names stand alone on their banner; a line right below other text belongs to a card text. */
internal fun OcrLine.continuesText(lines: List<OcrLine>): Boolean {
    val h = max(height, 0.01f)
    return lines.any { other ->
        other !== this &&
            other.bottom <= top + 0.5f * h &&
            other.bottom >= top - 1.2f * h &&
            min(other.right, right) > max(other.left, left) &&
            other.text.count { it.isLetter() } >= 3
    }
}

/** El lector a veces parte un nombre curvo en dos: se vuelve a unir si así sale una carta casi exacta. */
internal fun joinSplitNames(lines: List<OcrLine>, index: CardNameIndex, preferred: Set<Int>): List<OcrLine> {
    val result = lines.sortedBy { it.left }.toMutableList()
    var i = 0
    while (i < result.size) {
        val a = result[i]
        val j = (i + 1 until result.size).firstOrNull { k ->
            val b = result[k]
            val h = max(a.height, b.height)
            abs(a.centerY - b.centerY) <= 0.6f * h && b.left - a.right in (-0.5f * h)..(0.8f * h) &&
                (index.match(a.text + " " + b.text, preferred)?.score ?: 0.0) >= 0.9
        }
        if (j == null) {
            i++
            continue
        }
        val b = result.removeAt(j)
        result[i] = OcrLine(a.text + " " + b.text, a.left, min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom))
    }
    return result
}

data class OcrFrame(
    val timestamp: Long,
    val lines: List<OcrLine>,
    val aspect: Float = 0f,
)

data class NameMatch(val key: String, val dbfIds: List<Int>, val score: Double)

/**
 * Busca cartas por nombre tolerando fallos de lectura. Compara sin espacios, porque el lector se los come a menudo
 * («Déjà vu» → «Dejavu», «Agente del IV:7» → «AgentedelV:7»).
 */
class CardNameIndex(
    names: List<Pair<Int, String>>,
    /** Fichas: su nombre solo vale si se espera verlas en esta partida. */
    val tokens: Set<Int> = emptySet(),
) {
    private val byKey: Map<String, List<Int>> = names
        .mapNotNull { (id, name) -> compact(normalizeForSearch(name)).takeIf { it.length >= MIN_LENGTH }?.let { it to id } }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, ids) -> ids.distinct().sortedDescending() }

    private val byFirstChar: Map<Char, List<String>> = byKey.keys.groupBy { it.first() }

    private val keysById: Map<Int, List<String>> by lazy(LazyThreadSafetyMode.NONE) {
        val result = HashMap<Int, MutableList<String>>()
        for ((key, ids) in byKey) for (id in ids) result.getOrPut(id) { ArrayList(2) } += key
        result
    }

    /** Las mismas líneas se repiten captura tras captura: se recuerda la última respuesta de cada una. */
    private val cache = HashMap<String, NameMatch?>()
    private var cachePreferred: Set<Int> = emptySet()

    val size: Int get() = byKey.size

    /** Todas las impresiones de la misma carta, como las devuelve [match] al leer su nombre. */
    fun sameCard(dbfId: Int): List<Int> = keysById[dbfId]?.firstOrNull()?.let { byKey[it] } ?: listOf(dbfId)

    fun match(raw: String, preferred: Set<Int> = emptySet()): NameMatch? {
        val full = normalizeForSearch(raw)
        val key = compact(full)
        if (key.length < MIN_LENGTH || key.length > MAX_LENGTH) return null
        if (cache.size > 2_000 || preferred != cachePreferred) {
            cache.clear()
            cachePreferred = preferred
        }
        if (full in cache) return cache[full]
        // El coste o el ataque a veces se pegan al nombre: «4 Mathias Shaw»
        val withoutDigits = compact(normalize(raw)).takeIf { it != key && it.length >= MIN_LENGTH }
        return (
            byKey[key]?.let { NameMatch(key, it, 1.0) }
                ?: withoutDigits?.let { matchKey(it, preferred) }
                ?: matchKey(key, preferred)
                ?: matchWithoutMark(key, preferred)
                ?: matchAnyStart(key, preferred)
            ).also { cache[full] = it }
    }

    /** «¡A moquearlos!» suele leerse «iA moquearlos»: el signo de apertura pasa por letra. */
    private fun matchWithoutMark(key: String, preferred: Set<Int>): NameMatch? {
        if (key[0] !in "ijl1") return null
        val rest = key.substring(1)
        return if (rest.length >= MIN_LENGTH) matchKey(rest, preferred) else null
    }

    /** Primera letra mal leída: solo se perdona en cartas que cabe esperar en esta partida. */
    private fun matchAnyStart(key: String, preferred: Set<Int>): NameMatch? {
        if (key.length < 6) return null
        var best: String? = null
        var bestScore = 0.0
        for (id in preferred) for (candidate in keysById[id].orEmpty()) {
            // En los nombres cortos solo se perdona esa letra: «Fillar» es Pillar
            if (key.length < 8 && (candidate.length != key.length || !candidate.endsWith(key.substring(1)))) continue
            if (abs(candidate.length - key.length) > key.length / 5) continue
            val score = similarity(key, candidate)
            if (score > bestScore) {
                bestScore = score
                best = candidate
            }
        }
        return best?.takeIf { bestScore >= 0.8 }?.let { NameMatch(it, idsFor(it, preferred), bestScore) }
    }

    private fun matchKey(key: String, preferred: Set<Int>): NameMatch? {
        byKey[key]?.let { return NameMatch(key, it, 1.0) }
        if (key.length < FUZZY_MIN_LENGTH) return null
        val candidates = byFirstChar[key.first()] ?: return null
        prefixMatch(key, candidates, preferred)?.let { return it }
        val maxDistance = max(2, key.length / 5)
        var best: String? = null
        var bestScore = 0.0
        var bestPreferred: String? = null
        var bestPreferredScore = 0.0
        for (candidate in candidates) {
            if (abs(candidate.length - key.length) > maxDistance) continue
            val score = similarity(key, candidate)
            if (score > bestScore) {
                bestScore = score
                best = candidate
            }
            if (preferred.isNotEmpty() && score > bestPreferredScore && isPreferred(candidate, preferred)) {
                bestPreferredScore = score
                bestPreferred = candidate
            }
        }
        // Otra carta que encaja claramente mejor gana a una esperada
        val preferredThreshold = if (key.length >= 8) 0.75 else 0.8
        if (bestPreferred != null && bestPreferredScore >= preferredThreshold && bestScore - bestPreferredScore < 0.1) {
            return NameMatch(bestPreferred, idsFor(bestPreferred, preferred), bestPreferredScore)
        }
        val threshold = if (key.length >= 10) 0.8 else 0.85
        return if (best != null && bestScore >= threshold) NameMatch(best, byKey.getValue(best), bestScore) else null
    }

    private fun prefixMatch(key: String, candidates: List<String>, preferred: Set<Int>): NameMatch? {
        if (key.length < PREFIX_MIN_LENGTH) return null
        val prefixed = candidates.filter { it.length > key.length && it.startsWith(key) }
        if (prefixed.isEmpty()) return null
        val pick = prefixed.singleOrNull() ?: prefixed.filter { isPreferred(it, preferred) }.singleOrNull() ?: return null
        if (key.length * 10 < pick.length * 6) return null
        return NameMatch(pick, idsFor(pick, preferred), key.length.toDouble() / pick.length)
    }

    private fun isPreferred(key: String, preferred: Set<Int>): Boolean =
        preferred.isNotEmpty() && byKey.getValue(key).any { it in preferred }

    private fun idsFor(key: String, preferred: Set<Int>): List<Int> =
        byKey.getValue(key).sortedByDescending { it in preferred }

    companion object {
        const val MIN_LENGTH = 4
        const val MAX_LENGTH = 45
        const val FUZZY_MIN_LENGTH = 6
        const val PREFIX_MIN_LENGTH = 8
        private val edgeDigits = Regex("^\\d+\\s+|\\s+\\d+$")

        fun normalize(text: String): String = normalizeForSearch(text).replace(edgeDigits, "").trim()

        private fun compact(normalized: String): String = normalized.replace(" ", "")

        fun similarity(a: String, b: String): Double {
            val longest = max(a.length, b.length)
            if (longest == 0) return 1.0
            return 1.0 - levenshtein(a, b).toDouble() / longest
        }

        private fun levenshtein(a: String, b: String): Int {
            var previous = IntArray(b.length + 1) { it }
            var current = IntArray(b.length + 1)
            for (i in 1..a.length) {
                current[0] = i
                for (j in 1..b.length) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    current[j] = minOf(current[j - 1] + 1, previous[j] + 1, previous[j - 1] + cost)
                }
                val tmp = previous
                previous = current
                current = tmp
            }
            return previous[b.length]
        }
    }
}
