package com.tabernatracker.app.core

import org.json.JSONArray
import org.json.JSONObject

/** Lo que la pantalla de la app (HTML) pide y ordena. Entra y sale JSON; no depende de Android. */
class UiApi(private val hub: Hub, private val clock: () -> Long = System::currentTimeMillis) {
    private val language: GameLanguage get() = hub.settings.language

    /** Devuelve null si la orden no es de aquí. */
    fun handle(method: String, args: JSONObject): JSONObject? = when (method) {
        "live" -> live()
        "decks" -> decks()
        "deck" -> deck(args.optString("id"))
        "meta" -> meta(args.optString("class"), args.optString("sort"))
        "tiers" -> tiers()
        "archetype" -> archetype(args.optInt("id"))
        "rising" -> rising()
        "arena" -> arena(args.optString("query"), args.optString("class"))
        "card" -> card(args)
        "findCards" -> findCards(args.optString("query"))
        "updateDeck" -> JSONObject().put("ok", hub.updateDeck(args.optString("id")))
        "metaDeck" -> metaDeck(args.optString("id"))
        "stats" -> stats(args)
        "matches" -> matches(args)
        "match" -> match(args.optString("id"))
        "settings" -> hub.settings.toJson().put("cardsVersion", hub.db.version).put("cards", hub.db.cards.size)
            .also { o -> hub.newerCards?.let { o.put("newerCards", it) } }
        "set" -> set(args)
        "importDecks" -> importDecks(args.optString("text"))
        "renameDeck" -> ok { hub.renameDeck(args.optString("id"), args.optString("name")) }
        "deleteDeck" -> ok { hub.deleteDeck(args.optString("id")) }
        "chooseDeck" -> ok { hub.chooseDeck(args.optString("id").ifEmpty { null }) }
        "saveMetaDeck" -> hub.saveMetaDeck(args.optString("id"))?.let { JSONObject().put("ok", true).put("id", it.id).put("name", it.name) }
            ?: JSONObject().put("ok", false)
        "deleteMatch" -> ok { hub.deleteMatch(args.optString("id")) }
        "setMatchResult" -> ok {
            MatchResult.values().firstOrNull { it.name == args.optString("result") }?.let { hub.setMatchResult(args.optString("id"), it) }
        }
        else -> null
    }

    private inline fun ok(action: () -> Unit): JSONObject {
        action()
        return JSONObject().put("ok", true)
    }

    private fun classJson(cls: HsClass): JSONObject =
        JSONObject().put("id", cls.name).put("name", cls.spanishName).put("color", "#%06X".format(cls.color and 0xFFFFFF))

    private fun cardJson(dbfId: Int, count: Int): JSONObject {
        val card = hub.db.byDbfId(dbfId)
        return JSONObject().put("dbf", dbfId).put("name", hub.db.name(dbfId, language)).put("cost", card?.cost ?: 0).put("count", count)
            .put("rarity", "#%06X".format((card?.rarity ?: Rarity.FREE).color and 0xFFFFFF))
    }

    // ---------- Fichas de cartas ----------

    private fun optionJson(c: Card): JSONObject = cardJson(c.dbfId, 1).put("id", c.id).put("text", c.text)

    /** Una carta y todo lo que puede salir de ella. La clase es la del mazo desde el que se abre, la suya o la que se elija. */
    private fun card(args: JSONObject): JSONObject {
        val card = hub.db.byDbfId(args.optInt("dbf")) ?: return JSONObject().put("missing", true)
        val deck = hub.deck(args.optString("deckId")) ?: hub.metaDeck(args.optString("metaId"))
        val chosen = HsClass.values().firstOrNull { it.name == args.optString("class") && it.isPlayable }
        val cls = chosen ?: deck?.heroClass ?: card.classes.firstOrNull { it.isPlayable } ?: HsClass.playable.first()
        val format = deck?.format ?: hub.settings.format
        val limit = args.optInt("limit", 60)
        val view = hub.poolsOf(card.dbfId, cls, format, deck?.cards.orEmpty(), hub.community.choices(card.dbfId, format), limit = limit, costNow = if (args.has("cost")) args.optInt("cost").coerceIn(0, 12) else null)
        val groups = JSONArray()
        for (g in view?.groups.orEmpty()) {
            val rows = JSONArray()
            for (r in g.rows) {
                val row = JSONObject().put("dbf", r.dbfId).put("id", r.id).put("name", r.name).put("cost", r.cost).put("rarity", "#%06X".format(r.rarityColor and 0xFFFFFF))
                    .put("stats", r.stats).put("text", r.text).put("chance", FocusBuilder.percent(r.chance))
                r.rate?.let { row.put("rate", it) }
                rows.put(row)
            }
            groups.put(JSONObject().put("title", g.title).put("detail", g.detail).put("summary", g.summary).put("count", g.count).put("rows", rows)
                .also { o -> g.uniform?.let { o.put("each", FocusBuilder.percent(it)) } })
        }
        // El grupo depende de la clase solo en las neutrales que descubren o que miran «tu clase»
        val asks = deck == null && card.isNeutral && hub.poolsDependOnClass(card.dbfId)
        return optionJson(card).put("groups", groups).put("folder", language.folder).put("format", format.spanishName).put("random", hub.hasPools(card.dbfId)).put("class", classJson(cls))
            .also { o -> view?.cost?.let { o.put("cost", it) } }
            .also { o -> if (asks) o.put("classes", JSONArray().also { a -> HsClass.playable.forEach { a.put(classJson(it)) } }) }
    }

    private fun findCards(query: String): JSONObject {
        // Sin espacios ni apóstrofos: «nzoth» encuentra «N'Zoth»
        fun tight(text: String) = normalizeForSearch(text).replace(" ", "")
        val words = tight(query)
        val list = JSONArray()
        if (words.length < 2) return JSONObject().put("cards", list).put("total", 0)
        val found = hub.db.cards.filter { hub.isLegal(it) && words in tight(it.name(language)) }.distinctBy { it.name(GameLanguage.EN_US) }
            .sortedWith(byKeys({ if (tight(it.name(language)).startsWith(words)) 0 else 1 }, { it.name(language) }))
        found.take(40).forEach { list.put(optionJson(it).put("random", hub.hasPools(it.dbfId))) }
        return JSONObject().put("cards", list).put("total", found.size).put("format", hub.settings.format.spanishName)
    }

    private fun cardList(cards: Map<Int, Int>): JSONArray {
        val result = JSONArray()
        cards.entries.sortedWith(byKeys({ hub.db.byDbfId(it.key)?.cost ?: 0 }, { hub.db.name(it.key, language) }))
            .forEach { result.put(cardJson(it.key, it.value)) }
        return result
    }

    private fun curve(cards: Map<Int, Int>): JSONArray {
        val curve = IntArray(8)
        for ((id, count) in cards) curve[(hub.db.byDbfId(id)?.cost ?: 0).coerceIn(0, 7)] += count
        return JSONArray().also { a -> curve.forEach { a.put(it) } }
    }

    private fun live(): JSONObject {
        val model = hub.overlay()
        val capture = hub.capture
        val lines = JSONArray()
        capture.lines.take(14).forEach { lines.put(it) }
        return JSONObject().put("capturing", capture.active).put("frames", capture.frames).put("readMillis", capture.readMillis)
            .put("pictures", capture.pictures).put("picturesWanted", capture.picturesWanted).put("lookMillis", capture.lookMillis)
            .put("lastFrameAgo", if (capture.lastFrameAt == 0L) -1 else clock() - capture.lastFrameAt)
            .put("inGame", model.inGame).put("status", model.status).put("deck", model.deckName).put("turn", model.turn)
            .put("left", model.left).put("total", model.total).put("opponent", classJson(model.opponentClass)).put("lines", lines)
            .put("today", model.session.toJson()).also { o -> model.last?.let { o.put("last", matchSummary(it)) } }
            .also { o -> capture.error?.let { o.put("error", it) } }
    }

    /** Guía de HSReplay de un mazo, con las cartas que mejor van en la mano inicial primero. */
    private fun guideJson(deck: Deck): JSONObject? {
        val guide = hub.guideFor(deck) ?: return null
        val rows = deck.cards.keys.mapNotNull { id -> hub.cardGuide(guide, id)?.let { id to it } }.sortedByDescending { it.second.inHand ?: 0.0 }
        if (rows.isEmpty()) return null
        val list = JSONArray()
        for ((id, c) in rows) {
            val row = JSONObject().put("name", hub.db.name(id, language))
            c.keep?.let { row.put("keep", it) }
            c.inHand?.let { row.put("hand", it) }
            c.drawn?.let { row.put("drawn", it) }
            c.played?.let { row.put("played", it) }
            list.put(row)
        }
        return JSONObject().put("cards", list).put("source", hub.describe(guide)).put("ts", guide.fetchedAt).put("missing", deck.cards.size - rows.size)
            .put("stale", clock() - guide.fetchedAt > 3L * 86_400_000).also { o -> guide.baseRate?.let { o.put("base", it) } }
    }

    private fun deckSummary(deck: Deck): JSONObject {
        val played = hub.deckMatches(deck.id)
        return JSONObject().put("id", deck.id).put("name", deck.name).put("class", classJson(deck.heroClass)).put("format", deck.format.spanishName)
            .put("partial", deck.partial).put("source", deck.source).put("count", deck.cardCount).put("newer", hub.newerVersion(deck) != null).put("rate", StatsCalculator.overall(played).toJson())
            .put("last", played.maxOfOrNull { it.timestamp } ?: 0L).put("active", hub.settings.activeDeckId == deck.id)
    }

    private fun decks(): JSONObject {
        val list = JSONArray()
        hub.decks.sortedByDescending { d -> maxOf(d.updatedAt, hub.deckMatches(d.id).maxOfOrNull { it.timestamp } ?: 0L) }
            .forEach { list.put(deckSummary(it)) }
        return JSONObject().put("decks", list).put("auto", hub.settings.activeDeckId == null)
    }

    private fun deck(id: String): JSONObject {
        val deck = hub.deck(id) ?: return JSONObject().put("missing", true)
        val played = hub.deckMatches(id)
        val stats = StatsCalculator.cardStats(played)
        val rows = JSONArray()
        deck.cards.entries.sortedWith(byKeys({ hub.db.byDbfId(it.key)?.cost ?: 0 }, { hub.db.name(it.key, language) })).forEach { (dbf, count) ->
            val row = cardJson(dbf, count)
            stats[dbf]?.let { s ->
                row.put("offered", s.offered).put("keptCount", s.keptCount)
                    .put("kept", s.kept.toJson()).put("tossed", s.tossed.toJson()).put("drawn", s.drawn.toJson())
            }
            rows.put(row)
        }
        return deckSummary(deck).put("cards", rows).put("curve", curve(deck.cards)).put("code", deck.code())
            .put("matchups", rates(StatsCalculator.groupRates(played) { it.opponentClass }) { classJson(it) })
            .put("first", StatsCalculator.overall(played.filter { it.wentFirst == true }).toJson())
            .put("second", StatsCalculator.overall(played.filter { it.wentFirst == false }).toJson())
            .put("dust", hub.db.dust(deck.cards)).put("crowd", crowd(deck))
            .also { o -> guideJson(deck)?.let { o.put("guide", it) } }
            .also { o -> hub.newerVersion(deck)?.let { n -> o.put("update", metaSummary(n.deck).put("adds", cardList(n.adds)).put("cuts", cardList(n.cuts))) } }
    }

    /** Victorias del mazo en HSReplay contra cada clase, de mejor a peor. */
    private fun crowd(deck: Deck): JSONArray {
        val result = JSONArray()
        val twin = hub.metaTwin(deck) ?: return result
        hub.community.byClass(twin.id, deck.format).entries.sortedByDescending { it.value }.forEach { (cls, rate) -> result.put(classJson(cls).put("wr", rate)) }
        return result
    }

    private fun <K> rates(rates: List<Pair<K, WinRate>>, describe: (K) -> JSONObject): JSONArray {
        val result = JSONArray()
        for ((key, rate) in rates) result.put(describe(key).put("rate", rate.toJson()))
        return result
    }

    private fun meta(classId: String, sort: String): JSONObject {
        val cls = HsClass.values().firstOrNull { it.name == classId }
        val list = JSONArray()
        val all = hub.metaDecks()
        // Con pocas partidas, un 70 % no dice nada
        val pool = if (sort == "wr") all.filter { it.games >= 200 }.ifEmpty { all }.sortedByDescending { it.winRate ?: 0.0 } else all
        val shown = if (cls != null) pool.filter { it.heroClass == cls }.take(40)
        else pool.distinctBy { it.archetype ?: it.id }.take(60)
        for (deck in shown) list.put(metaSummary(deck))
        return JSONObject().put("decks", list).put("total", all.size).put("fetchedAt", hub.metaFetchedAt).put("format", hub.settings.format.spanishName)
            .put("wild", hub.settings.format == GameFormat.WILD)
            .put("classes", JSONArray().also { a -> HsClass.playable.forEach { a.put(classJson(it)) } })
    }

    /** Arquetipos de más a menos victorias. En Salvaje HSReplay no los publica: se calculan con el listado de mazos. */
    private fun tiers(): JSONObject {
        val list = JSONArray()
        val report = hub.community.report
        val wild = hub.settings.format == GameFormat.WILD
        if (wild) {
            val decks = hub.metaDecks().filter { (it.archetypeId ?: 0) > 0 && it.archetype != null && it.winRate != null }
            val total = decks.sumOf { it.games.toLong() }.coerceAtLeast(1)
            decks.groupBy { it.archetypeId }.values.map { same ->
                val games = same.sumOf { it.games.toLong() }
                Triple(same.first(), games, same.sumOf { (it.winRate ?: 0.0) * it.games } / games.coerceAtLeast(1))
            }.filter { it.second >= 200 }.sortedByDescending { it.third }.forEach { (deck, games, rate) ->
                list.put(JSONObject().put("id", deck.archetypeId).put("name", deck.archetype).put("class", classJson(deck.heroClass)).put("wr", rate).put("share", games.toDouble() / total).put("games", games))
            }
        } else {
            report?.archetypes.orEmpty().filter { it.id > 0 && it.share >= 0.003 }.sortedByDescending { it.rate }.forEach { list.put(archetypeJson(it)) }
        }
        return JSONObject().put("list", list).put("wild", wild).put("fetchedAt", if (wild) hub.metaFetchedAt else report?.fetchedAt ?: 0L).put("format", hub.settings.format.spanishName)
    }

    private fun archetypeJson(a: ArchetypeStat): JSONObject =
        JSONObject().put("id", a.id).put("name", a.name).put("class", classJson(a.heroClass)).put("wr", a.rate).put("share", a.share).put("games", a.games)

    private fun archetype(id: Int): JSONObject {
        val report = hub.community.report
        val stat = report?.archetype(id)?.takeIf { hub.settings.format == GameFormat.STANDARD }
        val decks = hub.metaDecks().filter { it.archetypeId == id }.sortedByDescending { it.games }
        if (stat == null && decks.isEmpty()) return JSONObject().put("missing", true)
        val o = stat?.let(::archetypeJson) ?: JSONObject().put("id", id).put("name", decks.first().displayName).put("class", classJson(decks.first().heroClass))
        val versus = JSONArray()
        // Los rivales que de verdad salen: los 20 más jugados, de mejor a peor
        if (stat != null) report.versus[id].orEmpty().mapNotNull { (other, v) -> report.archetype(other)?.let { it to v } }.filter { it.first.id > 0 && it.first.id != id }
            .sortedByDescending { it.first.share }.take(20).sortedByDescending { it.second.rate }
            .forEach { (rival, v) -> versus.put(JSONObject().put("name", rival.name).put("class", classJson(rival.heroClass)).put("wr", v.rate).put("games", v.games)) }
        return o.put("versus", versus).put("decks", JSONArray().also { a -> decks.take(12).forEach { a.put(metaSummary(it)) } })
    }

    private fun rising(): JSONObject = JSONObject().put("decks", JSONArray().also { a -> hub.community.rising.sortedByDescending { it.rise ?: 0.0 }.take(30).forEach { a.put(metaSummary(it)) } })
        .put("fetchedAt", hub.community.report?.fetchedAt ?: 0L)

    /** Arena: clases y grupos legendarios y, si se busca o se elige clase, cartas. */
    private fun arena(query: String, classId: String): JSONObject {
        val data = hub.community.arena ?: return JSONObject().put("missing", true)
        val result = JSONObject().put("fetchedAt", data.fetchedAt).put("stale", clock() - data.fetchedAt > Community.DAY)
        result.put("classes", JSONArray().also { a -> data.classes.forEach { a.put(classJson(it.heroClass).put("wr", it.rate).put("picked", it.picked).put("seven", it.sevenPlus)) } })
        result.put("groups", JSONArray().also { a ->
            data.groups.take(20).forEach { g -> a.put(JSONObject().put("name", hub.db.name(g.key, language)).put("with", g.cards.joinToString(", ") { hub.db.name(it, language) }).put("wr", g.rate)) }
        })
        val words = normalizeForSearch(query)
        val cls = HsClass.values().firstOrNull { it.name == classId }
        val cards = data.cards.entries.filter { (id, c) ->
            val card = hub.db.byDbfId(id)
            card != null && c.games >= 300 && (cls == null || cls in card.classes) && (words.isEmpty() || words in normalizeForSearch(card.name(language)))
        }.sortedByDescending { it.value.rate }
        return result.put("total", cards.size).put("cards", JSONArray().also { a ->
            cards.take(40).forEach { (id, c) -> a.put(cardJson(id, 1).put("wr", c.rate).also { o -> c.drawn?.let { o.put("drawn", it) } }.also { o -> c.played?.let { o.put("played", it) } }) }
        })
    }

    private fun metaSummary(deck: MetaDeck): JSONObject =
        JSONObject().put("id", deck.id).put("name", deck.displayName).put("class", classJson(deck.heroClass)).put("games", deck.games)
            .put("dust", hub.db.dust(deck.cards)).also { o -> deck.winRate?.let { o.put("wr", it) } }.also { o -> deck.rise?.let { o.put("rise", it) } }

    private fun metaDeck(id: String): JSONObject {
        val deck = hub.anyMetaDeck(id) ?: return JSONObject().put("missing", true)
        val list = hub.metaDeck(id) ?: return JSONObject().put("missing", true)
        return metaSummary(deck).put("cards", cardList(deck.cards)).put("curve", curve(deck.cards))
            .put("code", list.code()).put("crowd", crowd(list))
            .also { o -> deck.archetypeId?.takeIf { it > 0 }?.let { o.put("archetype", it) } }
            .also { o -> guideJson(list)?.let { o.put("guide", it) } }
    }

    /** Filtros del panel. [from] y [to], en milisegundos, mandan sobre los días. */
    private class Filter(args: JSONObject, now: Long) {
        val to = args.optLong("to", 0L).takeIf { it > 0 } ?: Long.MAX_VALUE
        val from = args.optLong("from", 0L).takeIf { it > 0 } ?: args.optInt("days", 0).let { days ->
            // «Hoy» es desde medianoche; «7 días», desde la medianoche de hace seis
            if (days > 0) Hub.startOfDay(now - (days - 1) * DAY) else 0L
        }
        val deck: String = args.optString("deckId")
        val hero: String = args.optString("hero")
        val rival: String = args.optString("rival")
        val turn: String = args.optString("turn")

        fun fits(m: MatchRecord) = (deck.isEmpty() || (m.deckId ?: m.deckName) == deck) && (hero.isEmpty() || m.playerClass.name == hero) &&
            (rival.isEmpty() || m.opponentClass.name == rival) && (turn.isEmpty() || (m.wentFirst != null && m.wentFirst == (turn == "first")))
    }

    private fun filtered(args: JSONObject): List<MatchRecord> {
        val f = Filter(args, clock())
        return hub.matches.filter { it.timestamp >= f.from && it.timestamp < f.to && f.fits(it) }
    }

    private fun stats(args: JSONObject): JSONObject {
        val f = Filter(args, clock())
        val matches = filtered(args)
        val rolling = JSONArray()
        StatsCalculator.rolling(matches).takeLast(60).forEach { rolling.put(it) }
        val turns = matches.mapNotNull { it.turns }
        val seconds = matches.mapNotNull { it.durationSeconds }
        val names = hub.matches.sortedBy { it.timestamp }.associate { (it.deckId ?: it.deckName) to it }
        fun deckRow(key: String): JSONObject {
            val sample = names.getValue(key)
            return JSONObject().put("key", key).put("id", hub.deck(sample.deckId)?.id.orEmpty()).put("name", sample.deckName.ifEmpty { "Sin mazo" }).put("class", classJson(sample.playerClass))
        }
        val days = JSONArray()
        matches.filter { it.result == MatchResult.WIN || it.result == MatchResult.LOSS }.groupBy { Hub.startOfDay(it.timestamp) }.toSortedMap().entries.toList().takeLast(14).forEach { (day, list) ->
            days.put(JSONObject().put("day", day).put("w", list.count { it.result == MatchResult.WIN }).put("l", list.count { it.result == MatchResult.LOSS }))
        }
        return JSONObject().put("overall", StatsCalculator.overall(matches).toJson())
            .put("first", StatsCalculator.overall(matches.filter { it.wentFirst == true }).toJson())
            .put("second", StatsCalculator.overall(matches.filter { it.wentFirst == false }).toJson())
            .put("classes", rates(StatsCalculator.groupRates(matches) { it.opponentClass }) { classJson(it) })
            .put("heroes", rates(StatsCalculator.groupRates(matches) { it.playerClass }) { classJson(it) })
            .put("decks", rates(StatsCalculator.groupRates(matches) { it.deckId ?: it.deckName }, ::deckRow))
            .put("archetypes", rates(StatsCalculator.groupRates(matches) { it.opponentArchetype }.take(12)) { JSONObject().put("name", it) })
            .put("rolling", rolling).put("days", days)
            .put("unknown", matches.count { it.result == MatchResult.UNKNOWN }).put("guessed", matches.count { it.guessed }).put("ever", hub.matches.size)
            .put("options", JSONObject()
                .put("decks", JSONArray().also { a -> hub.matches.groupBy { it.deckId ?: it.deckName }.entries.sortedByDescending { it.value.size }.forEach { a.put(deckRow(it.key)) } })
                .put("heroes", JSONArray().also { a -> hub.matches.map { it.playerClass }.distinct().sortedBy { it.ordinal }.forEach { a.put(classJson(it)) } })
                .put("rivals", JSONArray().also { a -> hub.matches.map { it.opponentClass }.distinct().sortedBy { it.ordinal }.forEach { a.put(classJson(it)) } }))
            .also { o ->
                StatsCalculator.streak(matches)?.let { (result, length) -> o.put("streak", length).put("streakWin", result == MatchResult.WIN) }
                if (turns.isNotEmpty()) o.put("turns", turns.average())
                if (seconds.isNotEmpty()) o.put("minutes", seconds.average() / 60)
                // El mismo tiempo, justo antes, con los mismos filtros
                if (f.from > 0) {
                    val end = minOf(f.to, clock())
                    val before = StatsCalculator.overall(hub.matches.filter { it.timestamp in (2 * f.from - end) until f.from && f.fits(it) })
                    if (before.wins + before.losses >= 5) o.put("before", before.toJson())
                }
            }
    }

    private fun matchSummary(m: MatchRecord): JSONObject = JSONObject().put("id", m.id).put("ts", m.timestamp).put("result", m.result.name)
        .put("resultName", m.result.spanishName).put("deck", m.deckName.ifEmpty { "Mazo sin identificar" }).put("class", classJson(m.playerClass))
        .put("guessed", m.guessed).put("local", m.isLocal).put("opponent", classJson(m.opponentClass)).put("archetype", m.opponentArchetype.orEmpty())
        .also { o ->
            m.turns?.let { o.put("turns", it) }
            m.durationSeconds?.let { o.put("minutes", Math.round(it / 60f)) }
            m.wentFirst?.let { o.put("first", it) }
        }

    private fun matches(args: JSONObject): JSONObject {
        val result = args.optString("result")
        val all = filtered(args).filter { result.isEmpty() || it.result.name == result }.sortedByDescending { it.timestamp }
        val offset = args.optInt("offset")
        val list = JSONArray()
        all.drop(offset).take(40).forEach { list.put(matchSummary(it)) }
        return JSONObject().put("matches", list).put("total", all.size)
    }

    private fun match(id: String): JSONObject {
        val m = hub.matches.firstOrNull { it.id == id } ?: return JSONObject().put("missing", true)
        val turns = JSONArray()
        for ((turn, events) in m.timeline.groupBy { it.turn }.toSortedMap()) {
            fun names(type: TimelineType): JSONArray {
                val result = JSONArray()
                events.filter { it.type == type }.forEach { e -> (e.dbfId ?: e.cardId?.toIntOrNull())?.let { result.put(hub.db.name(it, language)) } }
                return result
            }
            turns.put(
                JSONObject().put("turn", turn).put("drawn", names(TimelineType.DRAW)).put("returned", names(TimelineType.RETURN))
                    .put("extra", names(TimelineType.EXTRA_DRAW)).put("opponent", names(TimelineType.OPPONENT_PLAY)),
            )
        }
        val kept = m.mulliganKept.toMutableList()
        val mulligan = JSONArray()
        m.mulliganOffered.forEach { mulligan.put(JSONObject().put("name", hub.db.name(it, language)).put("kept", kept.remove(it))) }
        return matchSummary(m).put("timeline", turns).put("mulligan", mulligan)
            .put("opponentCards", cardList(m.opponentCards.groupingBy { it }.eachCount()))
    }

    private fun importDecks(text: String): JSONObject {
        val found = DeckTextParser.parseAll(text).size
        val added = hub.importDecks(text)
        val names = JSONArray()
        added.forEach { names.put(it.name) }
        return JSONObject().put("found", found).put("added", names).also { o -> added.singleOrNull()?.let { o.put("id", it.id) } }
    }

    private fun set(args: JSONObject): JSONObject {
        val patch = hub.settings.toJson()
        for (key in listOf("language", "side", "opacity", "scale", "showOdds", "hideDrawn", "format", "diagnostics", "oddsDraws", "autoUpdate", "showPools", "showMulligan", "mulliganShift")) {
            if (args.has(key)) patch.put(key, args.get(key))
        }
        hub.update { Settings.fromJson(patch) }
        return hub.settings.toJson().put("ok", true)
    }

    private companion object {
        const val DAY = 86_400_000L
    }
}
