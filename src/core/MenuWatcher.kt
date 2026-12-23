package com.tabernatracker.app.core

import kotlin.math.abs

/** Lista leída en el editor de mazos del juego. [total] es lo que dice el contador («30/30»). */
class DeckRead(val name: String?, val cards: Map<List<Int>, Int>, val total: Int, val size: Int) {
    val count: Int get() = cards.values.sum()
    val complete: Boolean get() = total == size && count == total
}

/**
 * Mira los menús del juego, fuera de las partidas, para que los mazos se guarden solos:
 * - al elegir mazo, el juego pone su nombre justo encima del botón «Jugar»;
 * - al abrir un mazo en la colección, sus cartas salen en una columna, con el contador «30/30» debajo.
 * Todo necesita dos lecturas iguales.
 */
class MenuWatcher {
    /** Nombre del último mazo elegido para jugar, y cuándo se vio. */
    var pickedName: String? = null
        private set
    var pickedAt = 0L
        private set

    /** Mazo que se está leyendo en la colección. */
    var reading: DeckRead? = null
        private set

    private var lastName: String? = null
    private var lastRead: Map<List<Int>, Int> = emptyMap()
    private val cards = LinkedHashMap<List<Int>, Int>()
    private var trayName: String? = null
    private var missing = 0

    /** Devuelve si ha cambiado algo que se vea. */
    fun onFrame(frame: OcrFrame, index: CardNameIndex, likely: Set<Int>): Boolean {
        val before = pickedName
        val name = pickerName(frame.lines)
        if (name != null) {
            if (name == lastName) {
                pickedName = name
                pickedAt = frame.timestamp
            }
        }
        lastName = name
        return readTray(frame.lines, index, likely) || before != pickedName
    }

    fun reset() {
        lastName = null
        clearTray()
    }

    private fun pickerName(lines: List<OcrLine>): String? {
        val button = lines.filter { it.centerY >= 0.7f && it.centerX >= 0.55f && UiKeywords.isPlayButton(it.text) }.minByOrNull { it.centerY } ?: return null
        return lines.filter { line ->
            button.centerY - line.centerY in 0.05f..0.26f && abs(line.centerX - button.centerX) <= 0.07f && isName(line.text)
        }.maxByOrNull { it.centerY }?.text?.trim()
    }

    /** Ni contadores («494/500»), ni niveles, ni victorias. */
    private fun isName(text: String): Boolean {
        val plain = normalizeForSearch(text)
        return plain.count { it.isLetter() } >= 2 && !counter.containsMatchIn(text) && !plain.startsWith("victorias") && !plain.startsWith("wins") &&
            !UiKeywords.isPlayButton(text) && !UiKeywords.isMenu(plain)
    }

    private fun readTray(lines: List<OcrLine>, index: CardNameIndex, likely: Set<Int>): Boolean {
        val label = lines.firstNotNullOfOrNull { l -> counter.matchEntire(l.text.trim())?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() } }
            ?.takeIf { (n, size) -> (size == 30 || size == 40) && n <= size }
        val tiles = if (label == null) emptyList() else column(lines, index, likely)
        if (label == null || tiles.size < MIN_TILES) {
            if (reading == null || ++missing < 4) return false
            clearTray()
            return true
        }
        missing = 0
        val top = tiles.minByOrNull { it.first.centerY }!!.first
        val name = lines.filter { l -> top.centerY - l.centerY in 0.03f..0.2f && l.right > top.left && l.left < top.right + 0.1f && isName(l.text) && index.match(l.text, likely) == null }
            .maxByOrNull { it.centerY }?.text?.trim()
        val read = LinkedHashMap<List<Int>, Int>()
        for ((line, ids) in tiles) read[ids] = copies(line, lines)
        val stable = read == lastRead
        lastRead = read
        if (!stable) return false
        // Otro mazo: no comparte cartas con lo que se llevaba leído
        if (cards.isNotEmpty() && read.keys.none { it in cards }) clearTray()
        val before = cards.toMap()
        for ((ids, count) in read) cards[ids] = maxOf(cards[ids] ?: 0, count)
        if (name != null) trayName = name
        val same = before == cards && reading?.total == label.first
        reading = DeckRead(trayName, LinkedHashMap(cards), label.first, label.second)
        return !same
    }

    /** La columna con más nombres de carta alineados por la izquierda. */
    private fun column(lines: List<OcrLine>, index: CardNameIndex, likely: Set<Int>): List<Pair<OcrLine, List<Int>>> {
        val found = lines.filter { !it.text.trimEnd().endsWith('.') }.mapNotNull { l -> index.match(l.text, likely)?.let { l to it.dbfIds } }
        return found.map { a -> found.filter { abs(it.first.left - a.first.left) <= 0.025f } }.maxByOrNull { it.size }.orEmpty()
    }

    /** El «2» va a la derecha del nombre, suelto o pegado; sin número es una copia. */
    private fun copies(name: OcrLine, lines: List<OcrLine>): Int {
        if (Regex("[\\p{L}!?.]\\s*2$").containsMatchIn(name.text.trim())) return 2
        val beside = lines.any { it.text.trim() == "2" && abs(it.centerY - name.centerY) <= 0.6f * name.height && it.left - name.right in -0.01f..0.22f }
        return if (beside) 2 else 1
    }

    private fun clearTray() {
        cards.clear()
        lastRead = emptyMap()
        trayName = null
        reading = null
        missing = 0
    }

    private companion object {
        const val MIN_TILES = 4
        val counter = Regex("(\\d{1,3})\\s?/\\s?(\\d{2,3})")
    }
}
