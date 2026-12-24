// Derivado en parte de "HS Deck Tracker for Android" (© stroexd y colaboradores, GPL-3.0). Modificado en diciembre de 2026.
package com.tabernatracker.app.core

import java.io.BufferedReader
import java.io.Writer
import java.text.Normalizer
import java.util.Locale

private val diacritics = Regex("\\p{InCombiningDiacriticalMarks}+")
private val nonAlnum = Regex("[^\\p{L}\\p{N}]+")

/** Minúsculas, sin tildes ni signos: «¡Señor Loteb!» → «senor loteb». */
fun normalizeForSearch(text: String): String {
    val decomposed = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
    return decomposed.replace(diacritics, "").replace(nonAlnum, " ").trim()
}

enum class HsClass(val defaultHeroDbfId: Int?, val spanishName: String, val color: Long) {
    DEATHKNIGHT(78065, "Caballero de la Muerte", 0xFFC41E3A),
    DEMONHUNTER(56550, "Cazador de demonios", 0xFFA330C9),
    DRUID(274, "Druida", 0xFFFF7C0A),
    HUNTER(31, "Cazador", 0xFFAAD372),
    MAGE(637, "Mago", 0xFF3FC7EB),
    PALADIN(671, "Paladín", 0xFFF48CBA),
    PRIEST(813, "Sacerdote", 0xFFE8E8E8),
    ROGUE(930, "Pícaro", 0xFFFFF468),
    SHAMAN(1066, "Chamán", 0xFF2F8FFF),
    WARLOCK(893, "Brujo", 0xFF8788EE),
    WARRIOR(7, "Guerrero", 0xFFC69B6D),
    NEUTRAL(null, "Neutral", 0xFF9E9E9E),
    UNKNOWN(null, "Sin identificar", 0xFF8A8A8A);

    val isPlayable: Boolean get() = defaultHeroDbfId != null

    companion object {
        val playable: List<HsClass> = values().filter { it.isPlayable }

        fun fromString(value: String?): HsClass {
            if (value.isNullOrBlank()) return UNKNOWN
            val normalized = value.trim().uppercase(Locale.ROOT).replace("_", "").replace(" ", "")
            return values().firstOrNull { it.name == normalized } ?: UNKNOWN
        }

        fun fromDefaultHeroDbfId(dbfId: Int): HsClass = playable.firstOrNull { it.defaultHeroDbfId == dbfId } ?: UNKNOWN
    }
}

enum class Rarity(val color: Long) {
    FREE(0xFF9E9E9E), COMMON(0xFFDADADA), RARE(0xFF3E8BFF), EPIC(0xFFB45CFF), LEGENDARY(0xFFFF9A2E)
}

enum class CardType { MINION, SPELL, WEAPON, HERO, LOCATION }

enum class GameFormat(val id: Int, val spanishName: String) {
    WILD(1, "Salvaje"), STANDARD(2, "Estándar"), CLASSIC(3, "Clásico"), TWIST(4, "Tergiversado");

    companion object {
        fun fromId(id: Int): GameFormat = values().firstOrNull { it.id == id } ?: WILD
        fun fromName(name: String?): GameFormat = values().firstOrNull { it.name == name } ?: STANDARD
    }
}

/** Idiomas del cliente de Hearthstone que la app sabe leer. */
enum class GameLanguage(val label: String) {
    ES_ES("Español (España)"), ES_MX("Español (Latinoamérica)"), EN_US("Inglés");

    /** Como lo llama HearthstoneJSON: «esES». */
    val folder: String get() = name.substring(0, 2).lowercase() + name.substring(3)

    companion object {
        fun fromName(name: String?): GameLanguage = values().firstOrNull { it.name == name } ?: ES_ES
    }
}

class Card(
    val dbfId: Int,
    val id: String,
    val cost: Int,
    val type: CardType,
    val rarity: Rarity,
    val classes: Set<HsClass>,
    val set: String,
    val names: Array<String>,
    /** Al jugarla se elige entre varias cartas (Descubrir, Dragar o Adaptar). */
    val discovers: Boolean = false,
    val secret: Boolean = false,
    /** El coste de lo que saca va cambiando durante la partida («coste 1. ¡Mejora con cada uso!»). */
    val variable: Boolean = false,
    val attack: Int? = null,
    val health: Int? = null,
    /** Tipos de esbirro, como los llama el juego por dentro (BEAST, DRAGON…). */
    val races: Set<String> = emptySet(),
    val school: String = "",
    /** Palabras clave: TAUNT, DEATHRATTLE… */
    val mechanics: Set<String> = emptySet(),
    val runes: String = "",
    val text: String = "",
    /** El texto en inglés es el que se interpreta para calcular qué puede salir. */
    val textEn: String = "",
) {
    /** Lo que cuesta crearla; las de Esencial y las gratuitas no cuestan nada. */
    val dust: Int get() = if (set == "CORE" || set == "EVENT") 0 else when (rarity) {
        Rarity.FREE -> 0
        Rarity.COMMON -> 40
        Rarity.RARE -> 100
        Rarity.EPIC -> 400
        Rarity.LEGENDARY -> 1600
    }

    fun name(language: GameLanguage): String = names[language.ordinal]

    val isNeutral: Boolean get() = HsClass.NEUTRAL in classes
    val hsClass: HsClass get() = classes.first()
    fun isAllowedIn(heroClass: HsClass): Boolean = isNeutral || heroClass in classes
}

class CardDatabase(
    val cards: List<Card>,
    val heroes: Map<Int, HsClass> = emptyMap(),
    val version: String = "",
    private val bundles: Map<Int, List<Int>> = emptyMap(),
    /** No se coleccionan ni se buscan al leer la pantalla; solo salen en sorteos. */
    private val tokens: List<Card> = emptyList(),
    /** Fichas que cada carta mete en un mazo («Baraja 3 asteroides en tu mazo»). */
    private val shuffles: Map<Int, List<Int>> = emptyMap(),
) {
    private val byDbf: Map<Int, Card> = HashMap<Int, Card>(cards.size * 2).apply { cards.forEach { put(it.dbfId, it) }; tokens.forEach { put(it.dbfId, it) } }
    private val tokenIds: Map<String, Card> = tokens.associateBy { it.id }
    private val idIndex: Map<String, Card> by lazy(LazyThreadSafetyMode.PUBLICATION) { cards.associateBy { it.id } }

    /** Por su código («NEW1_032»), se coleccione o no. */
    fun byId(id: String): Card? = tokenIds[id] ?: idIndex[id]

    val isEmpty: Boolean get() = cards.isEmpty()

    fun shuffledBy(dbfId: Int): List<Int> = shuffles[dbfId].orEmpty()

    /** Fichas que pueden acabar en un mazo: se robarán y se leerán como las demás cartas. */
    val shuffledTokens: Set<Int> by lazy(LazyThreadSafetyMode.PUBLICATION) { shuffles.values.flatten().toSet() }
    val knowsShuffles: Boolean get() = shuffles.isNotEmpty()

    fun byDbfId(dbfId: Int): Card? = byDbf[dbfId]

    fun copy(cards: List<Card>, heroes: Map<Int, HsClass>, version: String): CardDatabase = CardDatabase(cards, heroes, version, bundles, tokens, shuffles)

    /** Polvo para crear el mazo entero. Los acompañantes de una carta Fabulosa vienen con ella. */
    fun dust(deck: Map<Int, Int>): Int {
        val free = deck.keys.flatMapTo(HashSet()) { bundles[it].orEmpty() }
        return deck.entries.sumOf { (id, count) -> if (id in free) 0 else (byDbf[id]?.dust ?: 0) * count }
    }

    fun name(dbfId: Int, language: GameLanguage): String = byDbf[dbfId]?.name(language) ?: "Carta $dbfId"

    /**
     * Cartas que acompañan a una Fabulosa (Broxigar y las suyas) y que faltan en la lista. Ocupan hueco en el mazo,
     * pero hay códigos que solo traen la carta principal.
     */
    fun missingCompanions(deck: Map<Int, Int>): Set<Int> {
        val missing = deck.keys.flatMap { bundles[it].orEmpty() }.filterTo(LinkedHashSet()) { it !in deck }
        val total = deck.values.sum() + missing.size
        return if (missing.isNotEmpty() && (total == 30 || total == 40)) missing else emptySet()
    }

    /** El inglés se reconoce siempre: cuesta poco y cubre a quien juega en inglés. */
    fun nameIndex(language: GameLanguage): CardNameIndex {
        val names = ArrayList<Pair<Int, String>>(cards.size * 2)
        for (card in cards) {
            names += card.dbfId to card.name(language)
            if (language != GameLanguage.EN_US) names += card.dbfId to card.name(GameLanguage.EN_US)
        }
        // Solo cuentan si en esta partida puede haberlas: hay fichas que se llaman como una escuela de magia
        for (id in shuffledTokens) byDbf[id]?.let { card ->
            names += id to card.name(language)
            if (language != GameLanguage.EN_US) names += id to card.name(GameLanguage.EN_US)
        }
        return CardNameIndex(names, shuffledTokens - cards.mapTo(HashSet()) { it.dbfId })
    }

    /** El mismo formato que lee [read]. */
    fun write(out: Writer) {
        out.write("$version\n")
        for ((id, cls) in heroes) out.write("H\t$id\t${codeOf(cls)}\n")
        for ((id, list) in bundles) out.write("B\t$id\t${list.joinToString("\t")}\n")
        for ((id, list) in shuffles) out.write("S\t$id\t${list.joinToString("\t")}\n")
        for (c in cards + tokens) {
            val fields = listOf(
                if (c.id in tokenIds) "T" else "C", c.dbfId, c.id, c.cost, c.type.ordinal, c.rarity.ordinal, c.classes.map(::codeOf).joinToString(""), c.set,
                c.names[0], if (c.names[1] == c.names[0]) "" else c.names[1], c.names[2], (if (c.discovers) "D" else "") + (if (c.secret) "S" else "") + (if (c.variable) "V" else ""),
                c.attack ?: "", c.health ?: "", c.races.joinToString(","), c.school, c.mechanics.joinToString(","), c.runes, c.text, c.textEn,
            )
            out.write(fields.joinToString("\t") + "\n")
        }
    }

    companion object {
        val EMPTY = CardDatabase(emptyList())
        /** Las mismas combinaciones se repiten en miles de cartas: se comparte el conjunto. */
        private val shared = HashMap<String, Set<String>>()
        private fun codes(field: String?): Set<String> =
            if (field.isNullOrEmpty()) emptySet() else synchronized(shared) { shared.getOrPut(field) { field.split(',').toCollection(LinkedHashSet()) } }

        private fun codeOf(cls: HsClass): Char = classByCode.entries.first { it.value == cls }.key
        private val classByCode: Map<Char, HsClass> = mapOf(
            'K' to HsClass.DEATHKNIGHT, 'D' to HsClass.DEMONHUNTER, 'U' to HsClass.DRUID, 'H' to HsClass.HUNTER,
            'M' to HsClass.MAGE, 'P' to HsClass.PALADIN, 'S' to HsClass.PRIEST, 'R' to HsClass.ROGUE,
            'C' to HsClass.SHAMAN, 'B' to HsClass.WARLOCK, 'W' to HsClass.WARRIOR, 'N' to HsClass.NEUTRAL,
        )

        /**
         * Texto con tabuladores que genera tools/gencards.py. Primera línea: versión del juego. Después
         * «H dbfId clase» (aspectos de héroe) y «C dbfId id coste tipo rareza clases expansión es mx en».
         */
        fun read(reader: BufferedReader): CardDatabase {
            val cards = ArrayList<Card>(8000)
            val tokens = ArrayList<Card>()
            val heroes = HashMap<Int, HsClass>()
            val bundles = HashMap<Int, List<Int>>()
            val shuffles = HashMap<Int, List<Int>>()
            val version = reader.readLine().orEmpty()
            while (true) {
                val line = reader.readLine() ?: break
                val f = line.split('\t')
                if (f[0] == "H") {
                    heroes[f[1].toInt()] = classByCode[f[2][0]] ?: continue
                } else if (f[0] == "B") {
                    bundles[f[1].toInt()] = f.drop(2).map { it.toInt() }
                } else if (f[0] == "S") {
                    shuffles[f[1].toInt()] = f.drop(2).map { it.toInt() }
                } else if ((f[0] == "C" || f[0] == "T") && f.size >= 11) {
                    val classes = f[6].mapNotNullTo(LinkedHashSet()) { classByCode[it] }
                    if (classes.isEmpty()) classes += HsClass.NEUTRAL
                    (if (f[0] == "T") tokens else cards) += Card(
                        f[1].toInt(), f[2], f[3].toInt(), CardType.values()[f[4].toInt()], Rarity.values()[f[5].toInt()],
                        classes, f[7], arrayOf(f[8], f[9].ifEmpty { f[8] }, f[10]),
                        discovers = 'D' in f.getOrElse(11) { "" }, secret = 'S' in f.getOrElse(11) { "" }, variable = 'V' in f.getOrElse(11) { "" },
                        attack = f.getOrNull(12)?.toIntOrNull(), health = f.getOrNull(13)?.toIntOrNull(), races = codes(f.getOrNull(14)),
                        school = f.getOrElse(15) { "" }, mechanics = codes(f.getOrNull(16)), runes = f.getOrElse(17) { "" },
                        text = f.getOrElse(18) { "" }, textEn = f.getOrElse(19) { "" },
                    )
                }
            }
            return CardDatabase(cards, heroes, version, bundles, tokens, shuffles)
        }
    }
}
