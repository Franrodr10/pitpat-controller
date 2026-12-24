package com.tabernatracker.app.core

/** Dónde caen las cartas que se añaden: barajadas, debajo del todo o encima. */
enum class DeckPlace { SHUFFLED, BOTTOM, TOP }

enum class DeckTrigger { PLAY, DEATH, START }

/** Lo que una carta le hace a un mazo. */
class DeckChange(
    val trigger: DeckTrigger,
    val kind: Kind,
    val count: Int = 0,
    val place: DeckPlace = DeckPlace.SHUFFLED,
    /** Qué cartas entran, si se sabe. */
    val cards: List<Int> = emptyList(),
    /** Al mazo de quien la juega y/o al del otro. */
    val mine: Boolean = true,
    val theirs: Boolean = false,
) {
    enum class Kind {
        /** Entran [count] cartas nuevas. */
        ADD,

        /** Vuelven al mazo [count] cartas de la mano; 0 son todas. */
        FROM_HAND,

        /** Se destruyen [count] cartas sin saber cuáles. */
        LOSE,

        /** Se destruye el mazo entero. */
        WIPE,

        /** Se destruyen las que cuestan [count] o menos. */
        LOSE_CHEAP,

        /** Se destruyen las que no estaban al empezar. */
        LOSE_ADDED,
    }
}

/**
 * Lee en el texto inglés de una carta cómo cambia el número de cartas del mazo. Solo devuelve lo que pasa seguro al jugarla, al morir
 * o al empezar la partida: lo que depende de una condición («si muere, baraja…») no se da por hecho.
 */
class DeckEffects(private val db: CardDatabase) {
    private val cache = HashMap<Int, List<DeckChange>>()

    fun of(dbfId: Int): List<DeckChange> = cache.getOrPut(dbfId) { db.byDbfId(dbfId)?.let(::parse).orEmpty() }

    private fun parse(card: Card): List<DeckChange> {
        val text = card.textEn
        if (!text.contains("deck", ignoreCase = true)) return emptyList()
        val result = ArrayList<DeckChange>()
        fun add(at: Int, make: (DeckTrigger) -> DeckChange?) {
            for (trigger in triggers(text, at)) make(trigger)?.let { result += it }
        }
        for (m in into.findAll(text)) {
            val what = m.groupValues[2].trim()
            val whose = m.groupValues[4].lowercase()
            val both = "each" in whose || "both" in whose
            val mine = both || whose == "your"
            val place = when (m.groupValues[3].lowercase()) {
                "bottom" -> DeckPlace.BOTTOM
                "top" -> DeckPlace.TOP
                else -> DeckPlace.SHUFFLED
            }
            val before = text.substring(0, m.range.first)
            add(m.range.first) { trigger -> change(card, trigger, what, before, place, mine, both || !mine) }
        }
        for (m in destroy.findAll(text)) add(m.range.first) { trigger ->
            val each = m.groupValues[3].lowercase() != "your"
            DeckChange(trigger, DeckChange.Kind.LOSE, number(m.groupValues[2]) ?: 1, mine = m.groupValues[3].lowercase() !in listOf("your opponent's", "the enemy"), theirs = each)
        }
        if (Regex("(^|[.:] )Destroy your deck\\.").containsMatchIn(text)) result += DeckChange(DeckTrigger.PLAY, DeckChange.Kind.WIPE)
        cheap.find(text)?.let { m -> add(m.range.first) { DeckChange(it, DeckChange.Kind.LOSE_CHEAP, (m.groupValues[1] + m.groupValues[2]).toInt(), theirs = m.groupValues[2].isEmpty()) } }
        if ("in both players' decks that didn't start there" in text) result += DeckChange(DeckTrigger.PLAY, DeckChange.Kind.LOSE_ADDED, theirs = true)
        return result
    }

    private fun change(card: Card, trigger: DeckTrigger, what: String, before: String, place: DeckPlace, mine: Boolean, theirs: Boolean): DeckChange? {
        val low = what.lowercase()
        fun hand(n: Int) = if (mine && !theirs) DeckChange(trigger, DeckChange.Kind.FROM_HAND, n, place) else null
        if (low.isEmpty()) return when {
            Regex("[Cc]hoose a card in your hand to $").containsMatchIn(before) -> hand(1)
            // «Descubre un hechizo para ponerlo encima de tu mazo»
            Regex("Discover an? [^.]* to $").containsMatchIn(before) -> DeckChange(trigger, DeckChange.Kind.ADD, 1, place, mine = mine, theirs = theirs)
            else -> null
        }
        if (low == "your hand") return hand(0)
        if ("in your hand" in low || "from your hand" in low) return hand(number(low) ?: 1)
        if (unclear.any { it in low }) return null
        val count = when {
            "each other class" in low -> 10
            else -> Regex("copies of (\\w+)").find(low)?.let { number(it.groupValues[1]) } ?: number(low) ?: when {
                // «Descubre 2 bestias. Ponlas al fondo de tu mazo»
                low.startsWith("them") -> number(before.trim().removeSuffix(".").substringAfterLast(". ")) ?: return null
                low.startsWith("the others") -> 2
                article.containsMatchIn(low) || low.startsWith("it") -> 1
                low.startsWith("copies") || low.startsWith("all") || low.startsWith("any") -> return null
                else -> 1
            }
        }
        val tokens = db.shuffledBy(card.dbfId)
        val name = card.name(GameLanguage.EN_US)
        val own = Regex("\\bthis\\b(?! game)").containsMatchIn(low) ||
            tokens.isEmpty() && (name.lowercase() in low || "of them" in low && name.dropLast(1) in before)
        val cards = if (own) listOf(card.dbfId) else tokens
        return DeckChange(trigger, DeckChange.Kind.ADD, count, place, cards, mine, theirs)
    }

    /** Cuándo pasa lo que se cuenta en [at]; vacío si depende de algo que no se puede ver. */
    private fun triggers(text: String, at: Int): List<DeckTrigger> {
        // Una condición solo manda dentro de su frase; una palabra clave, hasta la siguiente
        val sentence = text.lastIndexOf(". ", at).let { if (it < 0) 0 else it + 2 }
        if (condition.findAll(text.substring(0, at)).any { it.range.first >= sentence }) return emptyList()
        return when (val key = keyword.findAll(text.substring(0, at)).lastOrNull()?.groupValues?.get(1)?.lowercase()) {
            null, "battlecry", "fabled battlecry" -> listOf(DeckTrigger.PLAY)
            "battlecry and deathrattle" -> listOf(DeckTrigger.PLAY, DeckTrigger.DEATH)
            "deathrattle" -> listOf(DeckTrigger.DEATH)
            "start of game" -> listOf(DeckTrigger.START)
            else -> if (key.startsWith("battlecry")) listOf(DeckTrigger.PLAY) else emptyList()
        }
    }

    companion object {
        /** [card] puede ser una de las que metió [source]: «10 esbirros legendarios», «5 hechizos de Fuego»… */
        fun couldBe(source: Card?, card: Card): Boolean {
            val what = source?.textEn?.let { text -> into.findAll(text).joinToString(" ") { it.groupValues[2] } }?.lowercase() ?: return true
            return !("legendary" in what && card.rarity != Rarity.LEGENDARY) && !("minion" in what && card.type != CardType.MINION) && !("spell" in what && card.type != CardType.SPELL)
        }

        private const val DECKS = "(your|your opponent's|the opponent's|the enemy|their|an enemy|each player's|both players')"
        private val into = Regex(
            "\\b(shuffles?|put|add)\\b((?:(?!\\. |\\bshuffle\\b).)*?)\\s*\\b(?:(?:in)?to|on (?:the )?(bottom|top) of) (?:$DECKS) (?:deck|decks)",
            RegexOption.IGNORE_CASE,
        )
        private val destroy = Regex("destroy the (top|bottom) ?(\\w+)? ?cards? of $DECKS decks?", RegexOption.IGNORE_CASE)
        private val cheap = Regex("Destroy all cards that cost \\((\\d+)\\) or less in both players' decks|Destroy all cards in your deck that cost \\((\\d+)\\) or less")
        private val article = Regex("^(a|an|the|this|my|'|‘|one)\\b|^['‘]")
        private val condition = Regex("\\b(Whenever|After|If|When (?:it|this|you)|At the (?:end|start) of|Each turn|Each time|for each)\\b", RegexOption.IGNORE_CASE)
        private val keyword = Regex(
            "\\b(Battlecry and Deathrattle|Fabled Battlecry|Battlecry|Deathrattle|Start of Game|Choose One|Outcast|Combo|Corrupt|Spellburst|Frenzy|Finale|" +
                "Honorable Kill|Overheal|Overkill|Inspire|Quest|Questline|Reward|Quickdraw|Infused?|Kindred|Manathirst(?: \\(\\d+\\))?|Forged?|Aftermath)\\b ?(?:\\(\\d+\\))?[:-]",
            RegexOption.IGNORE_CASE,
        )
        /** Cantidades que no se pueden saber leyendo la carta. */
        private val unclear = listOf("all minions", "copy of your opponent's deck", "any spells", "the spells", "all the", "copy of your hand", "that many")
        private val numbers = mapOf("one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10)

        /** El primer número que cuenta cartas: ni costes («1-Cost»), ni ataque y salud («3/3»), ni «+2». */
        private fun number(text: String): Int? {
            for (word in text.lowercase().split(' ')) {
                numbers[word]?.let { return it }
                if (word.isNotEmpty() && word.all { it.isDigit() }) return word.toInt()
            }
            return null
        }
    }
}
