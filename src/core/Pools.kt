package com.tabernatracker.app.core

/** Qué cartas entran en un sorteo. Lo que está vacío o nulo no limita. */
data class CardFilter(
    val type: CardType? = null,
    val cost: IntRange? = null,
    val rarity: Rarity? = null,
    val owner: Owner = Owner.ANY,
    val named: HsClass? = null,
    val race: String? = null,
    val school: String? = null,
    /** Vale con tener una. */
    val mechanics: Set<String> = emptySet(),
    val rune: Char? = null,
    /** El nombre en inglés acaba así («Bat Mask»). */
    val suffix: String? = null,
    /** Lista cerrada, por código de carta. */
    val fixed: List<String> = emptyList(),
    val attack: IntRange? = null,
    val severalRaces: Boolean = false,
    val oddAttack: Boolean = false,
    /** El coste solo se sabe al jugarla («del mismo coste», «tantos como cartas en tu mano»): lo elige el jugador. */
    val askCost: Boolean = false,
    /** «Del pasado»: solo cartas que ya no están en Estándar. */
    val past: Boolean = false,
) {
    fun fits(c: Card, mine: HsClass): Boolean = (type == null || c.type == type) && (cost == null || c.cost in cost) && (rarity == null || c.rarity == rarity) &&
        (race == null || race in c.races || "ALL" in c.races) && (school == null || c.school == school) &&
        (mechanics.isEmpty() || mechanics.any { it in c.mechanics || (it == "SECRET" && c.secret) }) && (rune == null || rune in c.runes) &&
        (suffix == null || c.name(GameLanguage.EN_US).endsWith(suffix)) &&
        (attack == null || (c.attack ?: -1) in attack) && (!oddAttack || (c.attack ?: 0) % 2 == 1) && (!severalRaces || c.races.size > 1 || "ALL" in c.races) && when (owner) {
            Owner.ANY -> true
            Owner.MINE_OR_NEUTRAL -> c.isNeutral || mine in c.classes
            Owner.MINE -> mine in c.classes
            Owner.OTHER -> !c.isNeutral && mine !in c.classes
            Owner.NAMED -> named in c.classes
        }
}

enum class Owner { ANY, MINE_OR_NEUTRAL, MINE, OTHER, NAMED }

enum class PoolAction(val title: String) {
    DISCOVER("Descubre"), SUMMON("Invoca"), GET("Consigues"), CAST("Lanza"), EQUIP("Equipa"), SHUFFLE("Baraja en el mazo"), DRAW("Robas"), BECOME("Se transforma en"), OTHER("Puede salir")
}

/** Un sorteo de una carta. [times]: cuántas salen. [fromDeck]: se sortea entre lo que queda en tu mazo. */
class Pool(val action: PoolAction, val times: Int, val filter: CardFilter, val fromDeck: Boolean)

/** [chance]: probabilidad de que salga (en Descubrir, de que te la ofrezcan). */
class PoolCard(val dbfId: Int, val chance: Double)

/** Un sorteo ya calculado para la partida en curso. */
class PoolResult(val pool: Pool, val cards: List<PoolCard>)

/**
 * Lee el texto en inglés de una carta y saca sus sorteos: «Summon a random 2-Cost minion with Taunt». Si una parte de la
 * frase no se entiende, o depende de algo que no se sabe (lo que murió, la mano del rival…), no se inventa nada.
 */
object PoolParser {
    private val classWords = mapOf(
        "death knight" to HsClass.DEATHKNIGHT, "demon hunter" to HsClass.DEMONHUNTER, "druid" to HsClass.DRUID, "hunter" to HsClass.HUNTER, "mage" to HsClass.MAGE,
        "paladin" to HsClass.PALADIN, "priest" to HsClass.PRIEST, "rogue" to HsClass.ROGUE, "shaman" to HsClass.SHAMAN, "warlock" to HsClass.WARLOCK, "warrior" to HsClass.WARRIOR,
    )
    private val races = mapOf(
        "beast" to "BEAST", "demon" to "DEMON", "dragon" to "DRAGON", "elemental" to "ELEMENTAL", "mech" to "MECHANICAL", "murloc" to "MURLOC", "naga" to "NAGA",
        "pirate" to "PIRATE", "old god" to "OLDGOD", "totem" to "TOTEM", "undead" to "UNDEAD", "quilboar" to "QUILBOAR", "draenei" to "DRAENEI",
    )
    private val schools = setOf("arcane", "fire", "frost", "nature", "holy", "shadow", "fel")
    private val mechanics = mapOf(
        "taunt" to "TAUNT", "deathrattle" to "DEATHRATTLE", "battlecry" to "BATTLECRY", "rush" to "RUSH", "stealth" to "STEALTH", "outcast" to "OUTCAST", "combo" to "COMBO",
        "overload" to "OVERLOAD", "choose one" to "CHOOSE_ONE", "divine shield" to "DIVINE_SHIELD", "lifesteal" to "LIFESTEAL", "windfury" to "WINDFURY", "colossal" to "COLOSSAL",
        "reborn" to "REBORN", "quickdraw" to "QUICKDRAW", "tradeable" to "TRADEABLE", "spell damage" to "SPELLPOWER", "poisonous" to "POISONOUS", "charge" to "CHARGE",
        "corrupt" to "CORRUPT", "corrupted" to "CORRUPT", "forge" to "FORGE", "finale" to "FINALE", "infuse" to "INFUSE", "overheal" to "OVERHEAL", "secret" to "SECRET",
        "discover" to "DISCOVER", "prepare" to "PREPARE", "shatter" to "SHATTER", "kindred" to "KINDRED", "rewind" to "REWIND", "imbue" to "IMBUE",
    )
    private val rarities = mapOf("legendary" to Rarity.LEGENDARY, "epic" to Rarity.EPIC, "rare" to Rarity.RARE, "common" to Rarity.COMMON)
    private val nouns: Map<String, CardType?> = mapOf(
        "minion" to CardType.MINION, "minions" to CardType.MINION, "spell" to CardType.SPELL, "spells" to CardType.SPELL, "weapon" to CardType.WEAPON, "weapons" to CardType.WEAPON,
        "location" to CardType.LOCATION, "locations" to CardType.LOCATION, "card" to null, "cards" to null,
    )
    private val runes = mapOf("blood" to 'B', "frost" to 'F', "unholy" to 'U')
    private val groups = mapOf(
        "beast companion" to CardFilter(fixed = listOf("NEW1_032", "NEW1_033", "NEW1_034")), "animal companion" to CardFilter(fixed = listOf("NEW1_032", "NEW1_033", "NEW1_034")),
        "dream card" to CardFilter(fixed = (1..5).map { "DREAM_0$it" }), "leyline" to CardFilter(fixed = listOf("MEND_500", "MEND_502", "MEND_504")),
        "dormant dreadseed" to CardFilter(fixed = listOf("EDR_840t", "EDR_840t1", "EDR_840t2")),
        "mask from another class" to CardFilter(type = CardType.SPELL, owner = Owner.OTHER, suffix = " Mask"),
        "paladin aura" to CardFilter(type = CardType.SPELL, owner = Owner.NAMED, named = HsClass.PALADIN, suffix = " Aura"),
    )
    private val kinds = races.keys.joinToString("|").let { Regex("(?<= |^)(?:$it)(?:, (?:$it))*,? and (?:$it)$") }
    private val numbers = mapOf("a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5)
    private val verbs = linkedMapOf(
        "summon" to PoolAction.SUMMON, "get" to PoolAction.GET, "add" to PoolAction.GET, "fill your hand with" to PoolAction.GET, "give both players" to PoolAction.GET, "fill your board with" to PoolAction.SUMMON, "fill your opponent's board with" to PoolAction.SUMMON, "look at" to PoolAction.OTHER,
        "cast" to PoolAction.CAST, "equip" to PoolAction.EQUIP, "shuffle" to PoolAction.SHUFFLE, "put" to PoolAction.OTHER,
        "become" to PoolAction.OTHER, "into" to PoolAction.OTHER, "play" to PoolAction.CAST,
        // Con estos el azar es a quién le toca, no qué carta sale
        "gain" to null, "transform" to null, "replace" to null, "deal" to null, "destroy" to null, "give" to null, "attack" to null, "attacks" to null, "discard" to null, "reduce" to null, "trigger" to null, "devour" to null,
        "restore" to null, "return" to null, "freeze" to null, "steal" to null, "set" to null, "copy" to null, "silence" to null, "damage" to null, "damages" to null, "draw" to null,
        "kill" to null, "heal" to null, "cost" to null, "force" to null, "remove" to null, "swap" to null, "worth" to null, "repeat" to null, "move" to null, "buff" to null,
    )

    private val sentence = Regex("(?<=[.;!?])\\s+|\"|(?<=\\w):\\s+")
    private val ruled = Regex("\\((\\d+)\\)")
    private val costs = Regex("^((?:\\d+, )*\\d+,? and \\d+)-cost (.*)$")
    private val dropped = listOf("into your deck", "into your opponent's deck", "to your hand", "into your hand", "to both players' hands", "for your opponent", "for both players", "with a dark gift", "with dark gifts", "and freeze it", "that is dormant for 2 turns")
    private val stops = Regex("[.;,:]|\\s(?:to|and|on|onto|into|for|after|this|at|but|it|instead|then|whenever|each|while|when|if|until|or your|or refresh|equal)\\s.*$")

    fun parse(card: Card): List<Pool> = parse(card.textEn, card.hsClass)

    @Synchronized
    fun parse(text: String, own: HsClass = HsClass.NEUTRAL): List<Pool> {
        val result = ArrayList<Pool>()
        var said = ""
        // Lo que pide una misión no es un sorteo; la recompensa, sí
        for (part in text.lowercase().replace(quest, "").split(sentence)) {
            val s = part.trim().replace('’', '\'').ifEmpty { null } ?: continue
            // «Transform it into a random Legendary one»: de qué se hablaba
            kind = Regex("\\b(?:minion|spell|card|weapon)s?\\b").findAll(said).lastOrNull()?.value
            said += " $s"
            Regex("^(.*?)\\bones?\\b").find(s)?.let { m -> Regex("\\b(?:minion|spell|card|weapon)s?\\b").findAll(m.groupValues[1]).lastOrNull()?.let { kind = it.value } }
            discover(s)?.let { result += it }
            result += random(s)
            plain(s, result)
            // «Transform your minions into ones that cost (1) more»: evolucionar
            if (evolve.containsMatchIn(s)) result += Pool(PoolAction.BECOME, 1, CardFilter(type = CardType.MINION, askCost = true), false)
            draw(s)?.let { result += it }
        }
        return result.distinctBy { listOf(it.action, it.filter, it.fromDeck) }
    }

    private var kind: String? = null
    private val quest = Regex("(?:repeatable )?quest(?:line)?: .*?reward: ")
    private val evolve = Regex("(?:transform|evolve)\\w* .*(?:minion|them|it).* into (?:a |an )?(?:random )?(?:one|ones|minion|minions) that costs? \\(?\\d\\)? (?:more|less)")
    private val plainVerb = Regex("(?:^|[,:]\\s|\\b(?:and|then|to|or|also)\\s)(summon|get|add|equip|cast|put)s? (an?|two|three|four|five|\\d) (?!.{0,12}random )")

    /** Las cartas más nuevas no dicen «random»: «Summon a 2-Cost Taunt minion». Hace falta algo que deje claro que no es una carta concreta. */
    private fun plain(s: String, result: ArrayList<Pool>) {
        for (m in plainVerb.findAll(s)) {
            val action = verbs[m.groupValues[1]] ?: continue
            val rest = s.substring(m.range.last + 1)
            // «Cast a Fire spell to revive…» lo lanza el jugador; «a Demon with stats equal to…» es una ficha
            if ((m.groupValues[1] == "cast" && " to " in rest) || "stats equal" in rest) continue
            // «…summon a 6-Cost instead»: lo mismo que antes, con otro coste
            Regex("^(\\d+)-cost(?: one)? instead").find(rest)?.let { again ->
                val n = again.groupValues[1].toInt()
                result.lastOrNull { it.action == action }?.let { result += Pool(action, numbers[m.groupValues[2]] ?: 1, it.filter.copy(cost = n..n), it.fromDeck) }
            }
            val phrases = phrase(rest, CardFilter()) ?: continue
            val times = numbers[m.groupValues[2]] ?: m.groupValues[2].toInt()
            for ((f, deck) in phrases) {
                if (!deck && f.cost == null && f.mechanics.isEmpty() && f.rarity == null && f.school == null && f.owner == Owner.ANY && !f.past && f.attack == null && f.fixed.isEmpty() && !f.askCost) continue
                result += Pool(action, times, if (action == PoolAction.SUMMON && f.type == null) f.copy(type = CardType.MINION) else f, deck)
            }
        }
    }

    private fun discover(s: String): List<Pool>? {
        val m = Regex("(?:^|\\W)discover (?:(any|an?|two|three|another|\\d) )?(.+)$").find(s) ?: return null
        val any = m.groupValues[1] == "any"
        val base = CardFilter(owner = if (any) Owner.ANY else Owner.MINE_OR_NEUTRAL)
        val noun = phrase(m.groupValues[2], base) ?: return null
        val times = numbers[m.groupValues[1]] ?: m.groupValues[1].toIntOrNull() ?: 1
        // «Quest: Discover 8 cards» es un objetivo, no un sorteo
        if (times > 3) return null
        return noun.map { (f, deck) -> Pool(PoolAction.DISCOVER, times, f, deck) }
    }

    private fun random(s: String): List<Pool> {
        val result = ArrayList<Pool>()
        var from = 0
        while (true) {
            val m = Regex("(?:(\\w+) )?(?:different |other )?random (.+)$").find(s, from) ?: break
            from = m.groups[2]!!.range.first
            var before = " " + s.substring(0, m.range.first + (if (m.groupValues[1].isNotEmpty()) m.groupValues[1].length else 0)) + " "
            // «Replace your hand with random…»: aquí lo que sale es lo segundo
            before = before.replace(Regex(" replace (.*) with "), " into ")
            val action = verbs.entries.map { (verb, act) -> before.lastIndexOf(" $verb").let { at -> Triple(at, verb.length, act) } }.filter { it.first >= 0 }
                .sortedWith(compareByDescending<Triple<Int, Int, PoolAction?>> { it.first }.thenByDescending { it.second }).firstOrNull()?.third ?: continue
            val phrases = phrase(m.groupValues[2], CardFilter()) ?: continue
            val copies = Regex("(two|three|\\d) (?:\\d+/\\d+ )?copies of $").find(before)?.groupValues?.get(1)
            val word = copies ?: m.groupValues[1]
            val times = numbers[word] ?: word.toIntOrNull() ?: 1
            for ((f, deck) in phrases) result += Pool(action, times, if (action == PoolAction.SUMMON && f.type == null) f.copy(type = CardType.MINION) else f, deck)
        }
        return result
    }

    /** «Draw a Beast»: también es un sorteo, entre lo que queda en el mazo. «Draw a card» no aporta nada. */
    private fun draw(s: String): List<Pool>? {
        val m = Regex("(?:^|\\W)draw (an?|two|three|\\d) (?:random )?(.+)$").find(s) ?: return null
        val phrases = phrase(m.groupValues[2], CardFilter()) ?: return null
        if (phrases.any { it.first == CardFilter() }) return null
        val times = numbers[m.groupValues[1]] ?: m.groupValues[1].toIntOrNull() ?: 1
        return phrases.map { (f, _) -> Pool(PoolAction.DRAW, times, f, true) }
    }

    /** «2-cost minion with taunt…» → filtro, y si sale del mazo. Nulo si queda algo sin entender. */
    private fun phrase(raw: String, start: CardFilter): List<Pair<CardFilter, Boolean>>? {
        var text = " $raw "
        for (d in dropped) text = text.replace(Regex(" ${Regex.escape(d)}(?! size)"), "")
        text = text.trim().trimEnd('.', '!', ';')
        groups.entries.firstOrNull { text == it.key || text == it.key + "s" || text.startsWith(it.key + " ") }?.let { return listOf(it.value to false) }
        // «Holy and Shadow spell»: dos sorteos
        Regex("^(\\w+) and (\\w+) (spells?)$").find(text)?.let { m ->
            val both = listOf(m.groupValues[1], m.groupValues[2])
            if (both.all { it in schools }) return both.map { start.copy(type = CardType.SPELL, school = it.uppercase()) to false }
        }
        // «3-Cost Beast, Dragon, Elemental, and Murloc»: uno de cada
        kinds.find(text)?.let { m ->
            val all = m.value.trim().split(Regex(",? and |, "))
            val head = text.substring(0, m.range.first)
            return all.flatMap { phrase(head + it, start) ?: return null }
        }
        costs.find(text)?.let { m ->
            val one = phrase(m.groupValues[2], start) ?: return null
            return Regex("\\d+").findAll(m.groupValues[1]).map { n -> n.value.toInt() }.toList().flatMap { n -> one.map { (f, deck) -> f.copy(cost = n..n) to deck } }
        }
        var f = start
        var rest = text
        var noun = false
        while (true) {
            val two = rest.split(' ').take(2).joinToString(" ").trimEnd(',', '.')
            val one = rest.substringBefore(' ').trimEnd(',', '.', ')', ';', '!')
            val word = if (two in classWords || two in mechanics || two in races) two else one
            val singular = word.removeSuffix("s")
            val next = when {
                word.endsWith("-cost") -> word.removeSuffix("-cost").toIntOrNull()?.let { f.copy(cost = it..it) } ?: return null
                word in rarities -> f.copy(rarity = rarities[word])
                word in classWords -> f.copy(owner = Owner.NAMED, named = classWords[word])
                word in nouns -> {
                    noun = true
                    f.copy(type = nouns[word] ?: f.type)
                }
                word == "secret" || word == "secrets" -> f.copy(type = CardType.SPELL, mechanics = f.mechanics + "SECRET")
                word in runes && rest.startsWith("$word rune ") -> f.copy(rune = runes[word])
                word == "rune" && f.rune != null -> f
                word in schools -> f.copy(school = word.uppercase())
                word in mechanics -> f.copy(mechanics = f.mechanics + mechanics.getValue(word))
                word == "or" && f.mechanics.isNotEmpty() -> f
                word in races || singular in races -> f.copy(race = races[word] ?: races[singular], type = CardType.MINION)
                word == "odd-attack" -> f.copy(oddAttack = true)
                (word == "one" || word == "ones") && f != start && kind != null -> {
                    noun = true
                    f.copy(type = nouns[kind] ?: f.type)
                }
                word == "different" || word == "new" || word == "temporary" -> f
                else -> null
            }
            if (next == null) break
            f = next
            rest = rest.drop(word.length).trimStart(',', ' ')
            if (noun) break
            if (rest.isEmpty()) break
        }
        // «A Dragon», «a Secret»: el tipo ya hace de nombre
        if (!noun && f.race == null && "SECRET" !in f.mechanics) return null
        var deck = false
        rest = rest.replace(ruled, "$1").trim()
        while (rest.isNotEmpty()) {
            val m = suffixes.firstNotNullOfOrNull { (r, use) -> r.find(rest)?.let { it to use } }
            if (m == null) {
                // Lo que sigue ya es otra cosa («… and give it Taunt»)
                if (stops.find(" $rest ")?.range?.first == 0) break
                return null
            }
            val (match, use) = m
            f = use(f, match) ?: return null
            if ("deck" in match.value) deck = true
            rest = rest.drop(match.value.length).trim()
        }
        return listOf(f to deck)
    }

    private fun range(n: Int, side: String): IntRange = if (side == "more") n..99 else if (side == "less") 0..n else n..n

    private val suffixes: List<Pair<Regex, (CardFilter, MatchResultText) -> CardFilter?>> = listOf(
        Regex("^(?:of|with) (?:the same|that|this minion's|that minion's|that spell's) cost") to { f, _ -> f.copy(askCost = true) },
        Regex("^(?:with cost equal to|that costs? that much|that costs? as much).*$") to { f, _ -> f.copy(askCost = true) },
        Regex("^that costs? (\\d+)(?: or (more|less))?") to { f, m -> f.copy(cost = range(m.groupValues[1].toInt(), m.groupValues[2])) },
        Regex("^with (\\d+)(?: or (more|less))? attack") to { f, m -> f.copy(attack = range(m.groupValues[1].toInt(), m.groupValues[2])) },
        Regex("^with multiple minion types") to { f, _ -> f.copy(severalRaces = true) },
        Regex("^with (divine shield|spell damage|choose one|taunt|deathrattle|battlecry|rush|stealth|lifesteal|windfury|reborn|overload|combo|outcast|poisonous)") to { f, m -> f.copy(mechanics = setOf(mechanics.getValue(m.groupValues[1]))) },
        Regex("^from (?:another|a different) class") to { f, _ -> f.copy(owner = Owner.OTHER) },
        Regex("^from other classes") to { f, _ -> f.copy(owner = Owner.OTHER) },
        Regex("^from any class") to { f, _ -> f.copy(owner = Owner.ANY) },
        Regex("^from your class") to { f, _ -> f.copy(owner = Owner.MINE) },
        Regex("^from the past") to { f, _ -> f.copy(past = true) },
        Regex("^(?:from|in) your deck") to { f, _ -> f.copy(owner = if (f.owner == Owner.MINE_OR_NEUTRAL) Owner.ANY else f.owner) },
    )
}

private typealias MatchResultText = kotlin.text.MatchResult

/** Calcula las opciones de cada sorteo y su probabilidad. */
class PoolCalculator(private val db: CardDatabase) {
    private val parsed = HashMap<Int, List<Pool>>()

    @Synchronized
    fun pools(dbfId: Int): List<Pool> = parsed.getOrPut(dbfId) { db.byDbfId(dbfId)?.let(PoolParser::parse).orEmpty() }

    /** [standard]: expansiones de Estándar ahora mismo. [deck]: lo que queda en el mazo propio, si se sabe. */
    fun results(dbfId: Int, mine: HsClass, wild: Boolean, standard: Set<String>, deck: Map<Int, Int>, costNow: Int? = null): List<PoolResult> {
        val source = db.byDbfId(dbfId) ?: return emptyList()
        val me = mine.takeIf { it.isPlayable } ?: source.hsClass
        return pools(dbfId).mapNotNull { base ->
            // El coste que se lee en la carta ahora, si es de las que van mejorando
            val cost = if (base.filter.askCost) costNow ?: ASKED_COST else costNow?.takeIf { source.variable && base.filter.cost != null }
            val pool = if (cost != null) Pool(base.action, base.times, base.filter.copy(cost = cost..cost), base.fromDeck) else base
            val cards = if (pool.fromDeck) fromDeck(pool, me, deck) else fromGame(pool, me, wild, standard, source)
            if (cards.isEmpty()) null else PoolResult(pool, cards.sortedWith(byKeys({ -it.chance }, { db.byDbfId(it.dbfId)?.cost ?: 0 }, { db.name(it.dbfId, GameLanguage.ES_ES) })))
        }
    }

    private fun fromGame(pool: Pool, me: HsClass, wild: Boolean, standard: Set<String>, source: Card): List<PoolCard> {
        if (pool.filter.fixed.isNotEmpty()) return pool.filter.fixed.mapNotNull { db.byId(it) }.let { list -> list.map { PoolCard(it.dbfId, 1.0 / list.size) } }
        val own = source.name(GameLanguage.EN_US)
        val options = LinkedHashMap<String, Card>()
        for (c in db.cards) {
            val allowed = if (pool.filter.past) c.set !in standard else wild || c.set in standard
            if (!allowed || banned(c, pool) || !pool.filter.fits(c, me)) continue
            val name = c.name(GameLanguage.EN_US)
            // Una carta no puede descubrirse a sí misma
            if (pool.action == PoolAction.DISCOVER && name == own) continue
            options[name] = c
        }
        val n = options.size
        if (n == 0) return emptyList()
        val chance = if (pool.action == PoolAction.DISCOVER) minOf(1.0, 3.0 / n) else 1 - Math.pow(1 - 1.0 / n, pool.times.toDouble())
        return options.values.map { PoolCard(it.dbfId, chance) }
    }

    private fun fromDeck(pool: Pool, me: HsClass, deck: Map<Int, Int>): List<PoolCard> {
        val left = deck.filter { (id, count) -> count > 0 && db.byDbfId(id)?.let { pool.filter.fits(it, me) } == true }
        val total = left.values.sum()
        if (total == 0) return emptyList()
        return left.map { (id, count) ->
            PoolCard(id, if (pool.action == PoolAction.DISCOVER) minOf(1.0, 3.0 / left.size) else DrawOdds.within(total, count, pool.times))
        }
    }

    /** Lo que el juego nunca saca al azar: misiones, titanes, Galakrond e Invocar, triple runa y unas pocas más. */
    private fun banned(c: Card, pool: Pool): Boolean = c.dbfId in never || "QUEST" in c.mechanics || "QUESTLINE" in c.mechanics || "TITAN" in c.mechanics || c.runes.length >= 3 ||
        (pool.action == PoolAction.SUMMON && c.dbfId in neverSummoned)

    companion object {
        /** Por dónde se empieza cuando el coste lo elige el jugador. */
        const val ASKED_COST = 3

        /** Estándar de diciembre de 2026, por si aún no se ha bajado el listado de HSReplay, que manda sobre esto. */
        val STANDARD = setOf("CORE", "EMERALD_DREAM", "THE_LOST_CITY", "TIME_TRAVEL", "CATACLYSM", "ESCAPEFROM_VIOLET_HOLD", "BE")

        // Listas de la wiki de Hearthstone (WikiBanPool)
        private val never = setOf(
            90606, 97532, 61503, 54871, 54874, 54888, 54890, 54967, 54969, 55000, 55002, 55094, 55097, 55166, 55210, 55245, 55246, 55248, 55250, 55251, 57329, 57413, 57416, 57419, 57427,
            41099, 41168, 41222, 41368, 41427, 41494, 41499, 41856, 41868, 53496, 53739, 53907, 53924, 53945, 54311, 54369, 54391, 54749, 64280, 64291, 64308, 64322, 64349, 64375, 64488,
            64637, 64678, 64900, 78345, 78355, 79480, 80644, 80645, 80708, 97495, 96909, 96710, 96903, 97642, 97103, 98061, 98344, 98285, 97702, 96671, 101033,
        )
        private val neverSummoned = setOf(46454, 58549, 71712, 71841, 71984, 72488, 72536, 72553, 72935, 73726, 74741, 74894, 75580, 75583, 87329)
    }
}
