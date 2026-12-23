package com.tabernatracker.app.core

/** Una de las cartas que pueden salir. [rate]: victorias al elegirla, si HSReplay lo publica. */
class OptionRow(
    val dbfId: Int, val id: String, val name: String, val cost: Int, val rarityColor: Long, val stats: String, val text: String, val chance: Double, val rate: Double?,
)

/** Un sorteo de la carta: «Invoca ×2», «Esbirro · coste 2», 132 opciones. [rows] puede venir recortado; [count] es el total. */
class FocusGroup(val title: String, val detail: String, val summary: String, val rows: List<OptionRow>, val count: Int, val uniform: Double?)

/**
 * La carta que se está mirando y lo que puede salir de ella. [pinned]: abierta a mano, no se cierra sola.
 * [cost]: el coste con el que se ha calculado, si depende de la partida y se puede cambiar.
 */
class FocusView(val dbfId: Int, val id: String, val name: String, val pinned: Boolean, val groups: List<FocusGroup>, val cost: Int?)

/** Pone en palabras los sorteos. */
class FocusBuilder(private val db: CardDatabase, private val calculator: PoolCalculator) {
    fun build(dbfId: Int, mine: HsClass, wild: Boolean, standard: Set<String>, deck: Map<Int, Int>, rates: Map<Int, ChoiceStat>?, language: GameLanguage, pinned: Boolean, limit: Int, costNow: Int? = null): FocusView? {
        val card = db.byDbfId(dbfId) ?: return null
        val groups = calculator.results(dbfId, mine, wild, standard, deck, costNow).map { group(it, rates, language, limit) }
        val pools = calculator.pools(dbfId)
        val cost = if (pools.any { it.filter.askCost }) costNow ?: PoolCalculator.ASKED_COST else if (card.variable) costNow ?: pools.firstNotNullOfOrNull { it.filter.cost }?.first else null
        // Con un coste a elegir, aunque de ese no haya ninguna, hay que poder cambiarlo
        return if (groups.isEmpty() && cost == null) null else FocusView(dbfId, card.id, card.name(language), pinned, groups, cost)
    }

    private fun group(result: PoolResult, rates: Map<Int, ChoiceStat>?, language: GameLanguage, limit: Int): FocusGroup {
        val pool = result.pool
        val byName = if (pool.action == PoolAction.DISCOVER) rates?.entries?.associate { db.name(it.key, GameLanguage.EN_US) to it.value.rate } else null
        val cards = result.cards.mapNotNull { option ->
            val c = db.byDbfId(option.dbfId) ?: return@mapNotNull null
            OptionRow(c.dbfId, c.id, c.name(language), c.cost, c.rarity.color, stats(c), c.text, option.chance, byName?.get(c.name(GameLanguage.EN_US)))
        }
        // En Descubrir todas salen igual: lo útil es ver primero las que más ganan
        val sorted = if (cards.any { it.rate != null }) cards.sortedWith(byKeys({ -(it.rate ?: 0.0) }, { it.cost }, { it.name })) else cards
        val chances = result.cards.map { it.chance }
        val same = chances.first().takeIf { first -> chances.all { Math.abs(it - first) < 1e-9 } }
        val title = pool.action.title + if (pool.times > 1) " ×${pool.times}" else ""
        return FocusGroup(title, describe(pool), summary(result), sorted.take(limit), cards.size, same)
    }

    private fun stats(c: Card): String = when {
        c.type == CardType.MINION || c.type == CardType.WEAPON -> "${c.attack ?: 0}/${c.health ?: 0}"
        c.type == CardType.LOCATION -> "${c.health ?: 0} usos"
        else -> ""
    }

    /** «De media 2,1/2,4. Con Provocar, 14 %». */
    private fun summary(result: PoolResult): String {
        val cards = result.cards.mapNotNull { db.byDbfId(it.dbfId) }
        if (cards.size < 5 || cards.any { it.type != CardType.MINION }) return ""
        val attack = cards.sumOf { it.attack ?: 0 }.toDouble() / cards.size
        val health = cards.sumOf { it.health ?: 0 }.toDouble() / cards.size
        val taunt = cards.count { "TAUNT" in it.mechanics }.toDouble() / cards.size
        val filter = result.pool.filter
        return "De media ${decimal(attack)}/${decimal(health)}" + if ("TAUNT" !in filter.mechanics && taunt > 0) ". Con Provocar, el ${percent(taunt)}" else ""
    }

    companion object {
        /** Filas que caben en la ventana del juego; el resto se ve en la app. */
        const val OVERLAY_ROWS = 150

        fun decimal(value: Double): String = String.format(java.util.Locale.ROOT, "%.1f", value).replace('.', ',').removeSuffix(",0")

        /** Con un decimal por debajo del 10 %, que es donde importa. */
        fun percent(value: Double): String {
            val p = value * 100
            // Con espacio duro: el % no se queda solo al partir la línea
            return if (p >= 9.95) "${Math.round(p)}\u00a0%" else if (p < 0.05) "<0,1\u00a0%" else "${decimal(p)}\u00a0%"
        }

        private val races = mapOf(
            "BEAST" to "bestia", "DEMON" to "demonio", "DRAGON" to "dragón", "ELEMENTAL" to "elemental", "MECHANICAL" to "robot", "MURLOC" to "múrloc", "NAGA" to "naga",
            "PIRATE" to "pirata", "TOTEM" to "tótem", "UNDEAD" to "no-muerto", "QUILBOAR" to "jabaespín", "DRAENEI" to "draenei", "OLDGOD" to "dios antiguo",
        )
        private val schools = mapOf("ARCANE" to "Arcano", "FIRE" to "Fuego", "FROST" to "Escarcha", "NATURE" to "Naturaleza", "HOLY" to "Sagrado", "SHADOW" to "Sombras", "FEL" to "vil")
        private val runes = mapOf('B' to "runa de Sangre", 'F' to "runa de Escarcha", 'U' to "runa Profana")
        private val mechanics = mapOf(
            "TAUNT" to "Provocar", "DEATHRATTLE" to "Último aliento", "BATTLECRY" to "Grito de batalla", "RUSH" to "Embestir", "STEALTH" to "Sigilo", "OUTCAST" to "Proscrito", "COMBO" to "Combo",
            "OVERLOAD" to "Sobrecarga", "CHOOSE_ONE" to "Elige una", "DIVINE_SHIELD" to "Escudo divino", "LIFESTEAL" to "Robo de vida", "WINDFURY" to "Viento furioso", "COLOSSAL" to "Colosal",
            "REBORN" to "Renacer", "QUICKDRAW" to "Robo rápido", "TRADEABLE" to "Comerciable", "SPELLPOWER" to "Daño con hechizos", "POISONOUS" to "Veneno", "CHARGE" to "Cargar", "CORRUPT" to "Corrupción",
            "FORGE" to "Forja", "FINALE" to "Desenlace", "INFUSE" to "Imbuir", "OVERHEAL" to "Sobrecuración", "SECRET" to "Secreto", "DISCOVER" to "Descubrir", "PREPARE" to "Preparar", "SHATTER" to "Destrozar",
            "KINDRED" to "Afinidad", "REWIND" to "Rebobinar", "IMBUE" to "Intensificar",
        )

        fun raceName(code: String): String = if (code == "ALL") "de todos los tipos" else races[code] ?: code.lowercase()

        private fun range(r: IntRange) = if (r.last >= 99) "${r.first} o más" else if (r.first == 0 && r.last > 0) "${r.last} o menos" else r.first.toString()

        /** «Esbirro · coste 2 · Provocar». */
        fun describe(pool: Pool): String {
            val f = pool.filter
            if (f.fixed.isNotEmpty()) return "Lista fija"
            val words = ArrayList<String>()
            words += when {
                f.suffix == " Mask" -> "máscara"
                f.suffix == " Aura" -> "aura"
                f.race != null -> races[f.race] ?: "esbirro"
                f.mechanics.singleOrNull() == "SECRET" -> "secreto"
                f.type == CardType.MINION -> "esbirro"
                f.type == CardType.SPELL -> "hechizo"
                f.type == CardType.WEAPON -> "arma"
                f.type == CardType.LOCATION -> "ubicación"
                else -> "carta"
            }
            if (f.rarity != null) words += when (f.rarity) {
                Rarity.LEGENDARY -> "legendaria"
                Rarity.EPIC -> "épica"
                Rarity.RARE -> "poco común"
                else -> "común"
            }
            f.cost?.let { words += "coste ${range(it)}" }
            f.attack?.let { words += "ataque ${range(it)}" }
            f.school?.let { words += schools[it] ?: it }
            f.rune?.let { words += runes.getValue(it) }
            if (f.mechanics.singleOrNull() != "SECRET" && f.mechanics.isNotEmpty()) words += f.mechanics.joinToString(" o ") { mechanics[it] ?: it }
            if (f.oddAttack) words += "ataque impar"
            if (f.severalRaces) words += "varios tipos"
            when (f.owner) {
                Owner.OTHER -> words += "de otra clase"
                Owner.MINE -> words += "de tu clase"
                Owner.NAMED -> f.named?.let { words += "de ${it.spanishName}" }
                Owner.MINE_OR_NEUTRAL -> words += "de tu clase o neutral"
                Owner.ANY -> if (pool.action == PoolAction.DISCOVER && !pool.fromDeck) words += "de cualquier clase"
            }
            if (f.past) words += "del pasado"
            if (pool.fromDeck) words += "de tu mazo"
            return words.joinToString(" · ").replaceFirstChar { it.uppercase() }
        }
    }
}
