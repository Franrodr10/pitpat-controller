// Derivado en parte de "HS Deck Tracker for Android" (© stroexd y colaboradores, GPL-3.0). Modificado en diciembre de 2026.
package com.tabernatracker.app.core

/**
 * Textos de la interfaz de Hearthstone, ya normalizados (minúsculas, sin tildes ni signos). Salen de los archivos
 * GAMEPLAY.txt y GLOBAL.txt del propio juego: en español el botón de turno pone «LISTO» y «ESPERANDO».
 */
object UiKeywords {
    val confirm = setOf("confirmar", "confirm")
    val mulligan = setOf(
        "mano inicial", "quieres cambiar alguna carta", "conserva o reemplaza tus cartas",
        "starting hand", "keep or replace cards",
    )
    val coin = setOf("la moneda", "the coin")
    val extraCard = setOf("tienes una carta mas", "obtienes una carta adicional", "you get an extra card")
    val goesFirst = setOf("tu juegas primero", "empiezas tu", "you go first")

    private val choice = setOf("elige una", "elige una opcion", "choose one", "discover", "descubre", "elige una carta")
    private val choicePrefixes = listOf("elige una opcion para", "elige una para", "eleccion para", "choose for")

    private val victory = setOf("victoria", "has ganado", "victory")
    private val defeat = setOf("derrota", "has perdido", "defeat")
    private val tie = setOf("empate", "tie")

    private val yourTurn = listOf("tuturno", "yourturn")
    private val ownTurn = listOf("listo", "endturn")
    private val enemyTurn = listOf("esperando", "enemyturn")

    /** Trozos que sobreviven a lecturas incompletas del botón. */
    private val enemyFragments = listOf("esperan", "sperand", "perando", "enemy", "nemyt", "emyturn")
    private val ownFragments = listOf("listo", "endturn")

    private val classNames: Map<String, HsClass> = mapOf(
        "caballero de la muerte" to HsClass.DEATHKNIGHT, "death knight" to HsClass.DEATHKNIGHT,
        "cazador de demonios" to HsClass.DEMONHUNTER, "cazadora de demonios" to HsClass.DEMONHUNTER, "demon hunter" to HsClass.DEMONHUNTER,
        "druida" to HsClass.DRUID, "druid" to HsClass.DRUID,
        "cazador" to HsClass.HUNTER, "cazadora" to HsClass.HUNTER, "hunter" to HsClass.HUNTER,
        "mago" to HsClass.MAGE, "maga" to HsClass.MAGE, "mage" to HsClass.MAGE,
        "paladin" to HsClass.PALADIN,
        "sacerdote" to HsClass.PRIEST, "sacerdotisa" to HsClass.PRIEST, "priest" to HsClass.PRIEST,
        "picaro" to HsClass.ROGUE, "picara" to HsClass.ROGUE, "rogue" to HsClass.ROGUE,
        "chaman" to HsClass.SHAMAN, "shaman" to HsClass.SHAMAN,
        "brujo" to HsClass.WARLOCK, "bruja" to HsClass.WARLOCK, "warlock" to HsClass.WARLOCK,
        "guerrero" to HsClass.WARRIOR, "guerrera" to HsClass.WARRIOR, "warrior" to HsClass.WARRIOR,
    )

    /** El lector se come espacios a menudo («Eligeuna»): se compara siempre sin ellos. */
    private fun tight(text: String) = text.replace(" ", "")

    fun matches(normalized: String, keywords: Set<String>): Boolean {
        val text = tight(normalized)
        return keywords.any { keyword ->
            val key = tight(keyword)
            text == key || (key.length >= 7 && key in text) || (key.length >= 9 && CardNameIndex.similarity(text, key) >= 0.85)
        }
    }

    fun isCoin(normalized: String): Boolean = tight(normalized).let { text -> coin.any { tight(it) == text } }

    private val draft = listOf("carta para tu mazo", "grupo legendario para tu mazo", "card for your deck", "legendary group for your deck")

    /** Cabecera de la elección de cartas en la Arena. */
    fun isDraft(normalized: String): Boolean = tight(normalized).let { text -> draft.any { tight(it) in text || CardNameIndex.similarity(text, tight(it)) >= 0.8 } }

    fun isChoice(normalized: String): Boolean =
        tight(normalized).let { text -> choice.any { tight(it) == text } || choicePrefixes.any { text.startsWith(tight(it)) } }

    /** Botón de turno: true = turno propio, false = del rival, null = ilegible. */
    fun turnButton(normalized: String): Boolean? {
        val compact = normalized.replace(" ", "")
        if (compact.length < 4 || compact.length > 20) return null
        if (enemyFragments.any { it in compact }) return false
        if (ownFragments.any { it in compact }) return true
        val own = ownTurn.maxOf { CardNameIndex.similarity(compact, it) }
        val enemy = enemyTurn.maxOf { CardNameIndex.similarity(compact, it) }
        return when {
            enemy >= 0.7 && enemy > own -> false
            own >= 0.6 && own > enemy -> true
            else -> null
        }
    }

    fun isYourTurnBanner(normalized: String): Boolean {
        val compact = normalized.replace(" ", "")
        if (compact.length < 5 || compact.length > 16) return false
        return yourTurn.any { CardNameIndex.similarity(compact, it) >= 0.7 }
    }

    fun result(normalized: String): MatchResult? = when {
        tight(normalized).let { t -> victory.any { tight(it) == t } } || (normalized.length >= 7 && CardNameIndex.similarity(normalized, "victoria") >= 0.85) -> MatchResult.WIN
        tight(normalized).let { t -> defeat.any { tight(it) == t } } || (normalized.length >= 6 && CardNameIndex.similarity(normalized, "derrota") >= 0.85) -> MatchResult.LOSS
        normalized in tie -> MatchResult.DRAW
        else -> null
    }

    /** Clase en la placa del héroe; admite pequeños fallos de lectura. */
    fun heroClass(normalized: String): HsClass? {
        classNames[normalized]?.let { return it }
        if (normalized.length < 5) return null
        classNames.entries.firstOrNull { (name, _) ->
            name.length >= 5 && normalized.startsWith(name) && normalized.length <= name.length + 2
        }?.let { return it.value }
        return classNames.entries
            .filter { it.key.length >= 6 }
            .maxByOrNull { CardNameIndex.similarity(normalized, it.key) }
            ?.takeIf { CardNameIndex.similarity(normalized, it.key) >= 0.85 }
            ?.value
    }
}
