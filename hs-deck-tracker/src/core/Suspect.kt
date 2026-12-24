package com.tabernatracker.app.core

/** Dónde está el nombre de una carta ampliada, en partes de la pantalla (0 a 1). */
class CardSpot(val ids: List<Int>, val x: Float, val y: Float)

/** Una cifra leída en la carta. [green]: el juego la pinta de verde. */
class FaceValue(val value: Int, val green: Boolean)

/** Lo que se lee en una carta ampliada. [placed]: se han encontrado sus cifras, así que las medidas son de fiar. */
class CardFace(val cost: FaceValue?, val attack: FaceValue?, val health: FaceValue?, val body: List<String>, val foot: List<String>, val placed: Boolean)

/** Lo que se sabe de una de las opciones. [clue]: en qué se nota que está cambiada. */
class SuspectRow(val dbfId: Int, val name: String, val cost: Int, val truth: String, val clue: String?)

/** [index]: la cambiada, o -1 si aún no está claro. [sure]: solo una lo parece y las demás se han leído bien. */
class SuspectVerdict(val rows: List<SuspectRow>, val index: Int, val sure: Boolean)

/**
 * El Watpez: de tres esbirros, uno viene cambiado en una sola cosa: cuesta 1 menos, tiene 1 más de ataque o de salud, un tipo que no
 * es suyo o el nombre de otro. Se compara lo que se lee en pantalla con los datos de verdad y se suman varias capturas.
 */
class SuspectFinder(private val db: CardDatabase, val options: List<List<Int>>, private val language: GameLanguage, private val legal: (Card) -> Boolean) {
    private class Seen {
        val cost = HashMap<Int, Int>()
        val attack = HashMap<Int, Int>()
        val health = HashMap<Int, Int>()
        val races = HashMap<String, Int>()
        val words = HashSet<String>()
        var green: String? = null
        var frames = 0
    }

    private val seen = options.map { Seen() }
    private val cards: List<Card?> = options.map { ids -> ids.mapNotNull { db.byDbfId(it) }.let { list -> list.lastOrNull(legal) ?: list.lastOrNull() } }
    var frames = 0
        private set

    /** Hay suficiente para decidir, o ya se ha mirado bastante. */
    val done: Boolean get() = frames >= MAX_FRAMES || (frames >= 2 && verdict().sure)

    fun add(faces: List<CardFace>) {
        if (faces.size != options.size) return
        frames++
        faces.forEachIndexed { i, face ->
            val s = seen[i]
            fun count(map: HashMap<Int, Int>, v: FaceValue?, what: String) {
                if (v == null) return
                map[v.value] = (map[v.value] ?: 0) + 1
                if (v.green) s.green = what
            }
            count(s.cost, face.cost, "coste")
            count(s.attack, face.attack, "ataque")
            count(s.health, face.health, "salud")
            if (face.placed) s.frames++
            for (code in face.foot.flatMap(::racesIn).toSet()) s.races[code] = (s.races[code] ?: 0) + 1
            face.body.forEach { s.words += words(it) }
        }
    }

    /** El valor más repetido; con empate no se decide. */
    private fun top(map: Map<Int, Int>): Int? {
        val best = map.entries.sortedByDescending { it.value }
        return if (best.isEmpty() || (best.size > 1 && best[0].value == best[1].value)) null else best[0].key
    }

    fun verdict(): SuspectVerdict {
        val clues = cards.mapIndexed { i, card -> if (card == null) null else clue(card, seen[i]) }
        val scored = clues.map { it?.second ?: 0 }
        val best = scored.maxOrNull() ?: 0
        val index = if (best > 0 && scored.count { it == best } == 1) scored.indexOf(best) else -1
        val others = cards.indices.filter { it != index }
        // Seguro solo si a las otras dos se les ha leído todo y no tienen nada raro
        val sure = index >= 0 && others.all { i -> scored[i] == 0 && cards[i] != null && complete(seen[i]) }
        val rows = cards.mapIndexed { i, card ->
            SuspectRow(card?.dbfId ?: options[i].firstOrNull() ?: 0, card?.name(language).orEmpty(), card?.cost ?: 0, card?.let(::truth).orEmpty(), if (i == index) clues[i]?.first else null)
        }
        return SuspectVerdict(rows, index, sure)
    }

    private fun complete(s: Seen) = top(s.cost) != null && top(s.attack) != null && top(s.health) != null

    /** «3 de coste · 2/4 · bestia», para comparar a ojo. */
    private fun truth(c: Card): String = listOf("${c.cost} de coste", "${c.attack ?: 0}/${c.health ?: 0}", if (c.races.isEmpty()) "sin tipo" else c.races.joinToString(" y ") { FocusBuilder.raceName(it) }).joinToString(" · ")

    /** En qué se nota y con cuánta fuerza: 3, justo uno de los cambios que hace el Watpez; 2, el texto es de otra; 1, algo no cuadra. */
    private fun clue(card: Card, s: Seen): Pair<String, Int>? {
        val cost = top(s.cost)
        val attack = top(s.attack)
        val health = top(s.health)
        val wrong = ArrayList<Pair<String, Int>>()
        if (cost != null && cost != card.cost) wrong += "Pone coste $cost y su coste es ${card.cost}" to if (cost == card.cost - 1) 3 else 1
        if (attack != null && attack != card.attack) wrong += "Pone $attack de ataque y tiene ${card.attack}" to if (attack == (card.attack ?: 0) + 1) 3 else 1
        if (health != null && health != card.health) wrong += "Pone $health de salud y tiene ${card.health}" to if (health == (card.health ?: 0) + 1) 3 else 1
        val extra = s.races.filter { it.value * 2 > s.frames.coerceAtMost(frames) }.keys.filter { it !in card.races && "ALL" !in card.races }
        if (extra.size == 1) wrong += "Pone que es ${FocusBuilder.raceName(extra[0])} y no lo es" to 3
        val other = foreignText(card, s)
        // El nombre de otra carta: no cuadra casi nada, o el texto no es el suyo
        if (other != null) return other to 4
        if (wrong.size >= 2) return "El nombre no es el suyo: no cuadra casi nada" to 3
        if (wrong.isEmpty() && s.green != null) return "Su ${s.green} sale en verde" to 2
        return wrong.firstOrNull()
    }

    /** El texto leído no se parece en nada al de la carta de ese nombre. */
    private fun foreignText(card: Card, s: Seen): String? {
        if (s.words.size < 3) return null
        val own = overlap(s.words, card)
        if (own >= 0.45) return null
        val real = db.cards.filter { it.type == CardType.MINION && legal(it) && it.name(GameLanguage.EN_US) != card.name(GameLanguage.EN_US) }.map { it to overlap(s.words, it) }.maxByOrNull { it.second } ?: return null
        return if (real.second >= 0.6 && real.second - own >= 0.35) "El texto es de ${real.first.name(language)}: le han cambiado el nombre" else null
    }

    /** Parecido entre las palabras leídas y el texto de una carta, en los dos sentidos. */
    private fun overlap(read: Set<String>, card: Card): Double {
        val text = words(if (language == GameLanguage.EN_US) card.textEn else card.text).toSet()
        if (text.isEmpty()) return 0.0
        val common = read.count { it in text }
        return 2.0 * common / (read.size + text.size)
    }

    companion object {
        const val WATFIN = 129959
        private const val MAX_FRAMES = 8

        private fun words(text: String): List<String> = normalizeForSearch(text).split(' ').filter { it.length >= 3 }

        private val names: List<Pair<String, String>> = listOf(
            "bestia" to "BEAST", "beast" to "BEAST", "demonio" to "DEMON", "demon" to "DEMON", "dragon" to "DRAGON", "elemental" to "ELEMENTAL", "robot" to "MECHANICAL", "meca" to "MECHANICAL", "mech" to "MECHANICAL",
            "murloc" to "MURLOC", "naga" to "NAGA", "pirata" to "PIRATE", "pirate" to "PIRATE", "totem" to "TOTEM", "no muerto" to "UNDEAD", "muerto viviente" to "UNDEAD", "undead" to "UNDEAD",
            "jabaespin" to "QUILBOAR", "quilboar" to "QUILBOAR", "draenei" to "DRAENEI", "todos" to "ALL", "todo" to "ALL", "all" to "ALL",
        )

        /** Los tipos que hay en una línea del pie de la carta. Tiene que ser solo eso: una palabra del texto no vale. */
        fun racesIn(line: String): List<String> {
            val text = normalizeForSearch(line)
            if (text.length !in 3..24) return emptyList()
            names.firstOrNull { (name, _) -> CardNameIndex.similarity(text, name) >= 0.8 }?.let { return listOf(it.second) }
            val parts = names.filter { (name, _) -> " $name " in " $text " }
            return if (parts.isNotEmpty() && text.length <= parts.sumOf { it.first.length } + 4) parts.map { it.second }.distinct() else emptyList()
        }
    }
}
