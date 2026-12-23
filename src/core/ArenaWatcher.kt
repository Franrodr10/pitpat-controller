// Derivado de "HS Deck Tracker for Android" (© stroexd y colaboradores, GPL-3.0). Modificado en diciembre de 2026.
package com.tabernatracker.app.core

import kotlin.math.abs

/** Tres cartas a elegir en la Arena, de izquierda a derecha. [group]: son grupos legendarios. */
class ArenaPick(val cards: List<List<Int>>, val group: Boolean)

/**
 * Encuentra las tres cartas grandes de la elección de Arena, fuera de partida. Hacen falta dos lecturas iguales para
 * darla por buena y dos sin ella para quitarla. El juego lo anuncia arriba («Elige una carta para tu mazo»); si no se ha leído
 * ese texto, solo vale una pantalla con tres nombres y poco más, para no confundirla con la colección.
 */
class ArenaWatcher {
    var pick: ArenaPick? = null
        private set
    private var previous: List<List<Int>>? = null
    private var missing = 0

    /** [likely]: cartas que hay en la Arena de ahora. Devuelve si ha cambiado algo. */
    fun onFrame(frame: OcrFrame, index: CardNameIndex, likely: Set<Int>): Boolean {
        val read = read(frame, index, likely)
        val stable = read != null && read.cards == previous
        previous = read?.cards
        if (read != null) {
            missing = 0
            if (!stable || pick?.cards == read.cards) return false
            pick = read
            return true
        }
        if (pick == null || ++missing < 2) return false
        pick = null
        return true
    }

    fun reset(): Boolean {
        val had = pick != null
        pick = null
        previous = null
        missing = 0
        return had
    }

    private fun read(frame: OcrFrame, index: CardNameIndex, likely: Set<Int>): ArenaPick? {
        val lines = frame.lines.map { ScreenRegions.toBoard(it, frame.aspect) }
        var header = false
        var group = false
        val found = ArrayList<Pair<OcrLine, List<Int>>>()
        val names = ArrayList<OcrLine>()
        for (line in lines) {
            val text = CardNameIndex.normalize(line.text)
            if (UiKeywords.isDraft(text)) {
                header = true
                if ("legend" in text) group = true
                continue
            }
            if (ScreenRegions.isTopBar(line) || line.text.trimEnd().endsWith('.') || line.continuesText(lines)) continue
            if (ScreenRegions.isDraftCard(line)) names += line
        }
        for (line in joinSplitNames(names, index, likely)) index.match(line.text, likely)?.let { found += line to it.dbfIds }
        if (!header && found.size > MAX_NAMES) return null
        // La fila de tres nombres separados y a la misma altura
        val row = found.map { a -> spaced(found.filter { abs(it.first.centerY - a.first.centerY) <= 0.045f }) }.firstOrNull { it.size == 3 } ?: return null
        return ArenaPick(row.map { it.second }, group)
    }

    private fun spaced(cards: List<Pair<OcrLine, List<Int>>>): List<Pair<OcrLine, List<Int>>> {
        val sorted = cards.sortedBy { it.first.centerX }
        val apart = (1 until sorted.size).all { sorted[it].first.centerX - sorted[it - 1].first.centerX >= 0.12f }
        return if (apart) sorted else emptyList()
    }

    private companion object {
        const val MAX_NAMES = 5
    }
}
