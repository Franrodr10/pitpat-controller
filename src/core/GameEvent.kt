// Derivado de "HS Deck Tracker for Android" (© stroexd y colaboradores, GPL-3.0). Modificado en diciembre de 2026.
package com.tabernatracker.app.core



object DeckIdentifier {
    data class Score(val deck: Deck, val matched: Int, val unmatched: Int)

    fun score(deck: Deck, seen: List<List<Int>>): Score {
        val remaining = deck.cards.toMutableMap()
        var matched = 0
        var unmatched = 0
        for (candidates in seen) {
            val id = candidates.firstOrNull { (remaining[it] ?: 0) > 0 }
            if (id != null) {
                remaining[id] = remaining.getValue(id) - 1
                matched++
            } else {
                unmatched++
            }
        }
        return Score(deck, matched, unmatched)
    }

    fun identify(seen: List<List<Int>>, candidates: List<Deck>, minMatches: Int = 2): Deck? {
        if (seen.size < minMatches) return null
        val best = candidates
            .map { score(it, seen) }
            .filter { it.matched >= minMatches && it.matched * 10 >= seen.size * 6 }
            .sortedWith(compareByDescending<Score> { it.matched }.thenBy { it.unmatched })
            .firstOrNull()
        return best?.deck
    }
}



/** What the screen recognition observed. Cards are candidate dbfIds (e.g. Core and Legacy printing). */
sealed interface GameEvent {
    data object GameStarted : GameEvent
    data class ClassDetected(val friendly: Boolean, val hsClass: HsClass) : GameEvent

    /** [fromDeck] is false for cards that surely didn't come from the deck (e.g. picked from a Discover). */
    data class FriendlyCardSeen(val dbfIds: List<Int>, val fromDeck: Boolean = true) : GameEvent
    data class FriendlyCardMulliganed(val dbfIds: List<Int>) : GameEvent

    /** Fin del mulligan: lo que se ofreció y lo que quedó en la mano (candidatos por carta). */
    data class MulliganDone(val offered: List<List<Int>>, val kept: List<List<Int>>) : GameEvent
    /** Una carta propia ha salido de la mano para jugarse… */
    data class FriendlyCardPlayed(val dbfIds: List<Int>) : GameEvent
    /** …o no: se ha soltado y ha vuelto. */
    data class FriendlyCardUnplayed(val dbfIds: List<Int>) : GameEvent
    /** Una carta de la mano ha vuelto al mazo por el efecto de otra. */
    data class FriendlyCardShuffledBack(val dbfIds: List<Int>) : GameEvent
    /** Un esbirro propio ha dejado la mesa y no ha vuelto a la mano. */
    data class FriendlyMinionDied(val dbfIds: List<Int>) : GameEvent
    data class OpponentCardSeen(val dbfIds: List<Int>) : GameEvent

    /** Counts the turns of both players. */
    data class TurnChanged(val turn: Int) : GameEvent
    data class TurnOrderDetected(val friendlyWentFirst: Boolean) : GameEvent
    /** [sure] es false si no se llegó a leer el resultado y se ha deducido (o es UNKNOWN). */
    data class GameEnded(val result: MatchResult, val sure: Boolean = true) : GameEvent
}
