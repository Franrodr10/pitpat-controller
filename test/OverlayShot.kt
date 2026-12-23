import android.graphics.Canvas
import com.tabernatracker.app.*
import com.tabernatracker.app.core.*
import java.awt.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Pinta la ventana flotante en sus distintos estados con el mismo código que usa el móvil. */
fun main() {
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }
    val dir = File("out/shotdata"); dir.deleteRecursively()
    var now = 1_800_000_000_000L
    val hub = Hub(dir, "http://localhost:8199") { now }
    hub.loadCards(db)
    val std = setOf("CORE", "EMERALD_DREAM", "THE_LOST_CITY", "TIME_TRAVEL", "CATACLYSM", "ESCAPEFROM_VIOLET_HOLD", "BE")
    fun pick(cls: HsClass, n: Int) = db.cards.filter { it.set in std && it.classes == setOf(cls) }.distinctBy { it.names[0] }.shuffled(java.util.Random(9)).take(n)
    val mine = pick(HsClass.ROGUE, 17); val theirs = pick(HsClass.PRIEST, 16)
    val cards = LinkedHashMap<Int, Int>(); for (c in mine) cards[c.dbfId] = if (c.rarity == Rarity.LEGENDARY) 1 else 2
    val deck = hub.importDecks("### Pícaro de cascabeles\n" + DeckCode.encode(DeckDefinition(listOf(930), GameFormat.STANDARD, cards))).single()
    // Historial inventado solo para esta prueba
    val r = java.util.Random(4)
    val root = org.json.JSONObject().put("app", "taberna-tracker").put("decks", org.json.JSONArray())
    val ms = org.json.JSONArray()
    repeat(46) { i -> val off = mine.shuffled(r).take(3).map { it.dbfId }
        ms.put(MatchRecord(timestamp = now - (46 - i) * 5_000_000L, deckId = deck.id, deckName = deck.name, playerClass = HsClass.ROGUE, opponentClass = HsClass.playable[r.nextInt(11)], result = if (r.nextInt(100) < 56) MatchResult.WIN else MatchResult.LOSS, wentFirst = r.nextBoolean(), turns = 5 + r.nextInt(6), durationSeconds = 300 + r.nextInt(500), mulliganOffered = off, mulliganKept = off.filter { r.nextInt(3) > 0 }, opponentArchetype = if (r.nextBoolean()) "Control Priest" else null, opponentCards = theirs.shuffled(r).take(5).map { it.dbfId }, timeline = off.map { TimelineEvent(1, TimelineType.DRAW, it) } + theirs.take(3).mapIndexed { k, c -> TimelineEvent(k + 1, TimelineType.OPPONENT_PLAY, c.dbfId) }).toJson()) }
    hub.restore(root.put("matches", ms).toString())
    val meta = org.json.JSONObject().put("series", org.json.JSONObject().put("data", org.json.JSONObject().put("PRIEST", org.json.JSONArray().put(org.json.JSONObject().put("deck_id", "abc").put("deck_list", theirs.joinToString(",", "[", "]") { "[${it.dbfId},2]" }).put("archetype_id", 5).put("win_rate", 53.2).put("total_games", 1200)))))
    val metaDecks = HsReplayParser.decks(meta.toString(), mapOf(5 to "Control Priest"))
    val f = File(dir, "meta.json"); f.writeText(org.json.JSONObject().put("ts", now).put("STANDARD", org.json.JSONArray().put(metaDecks[0].toJson())).toString())
    val gk = HsReplayDeckId.of(deck.cards, emptyList(), db)!!; val rg = java.util.Random(12)
    val gd = MulliganData(GuideScope.DECK, 41856, .56, now, null, deck.cards.keys.associateWith { val c = db.byDbfId(it)!!.cost; val k = (1.0 - c * .2 + rg.nextDouble() * .25).coerceIn(.06, .98); CardMulligan(it, k, .48 + k * .12, .52 + rg.nextDouble() * .05, .5 + rg.nextDouble() * .08, 4.0) })
    File(dir, "mulligan.json").writeText(org.json.JSONObject().put(gk, gd.toJson()).toString())
    val live = Hub(dir, "http://localhost:8199") { now }; live.loadCards(db); live.capture.active = true
    fun l(t: String, x: Float, y: Float, h: Float = .03f) = OcrLine(t, x - .05f, y - h / 2, x + .05f, y + h / 2)
    fun feed(vararg a: OcrLine, times: Int = 1) = repeat(times) { live.onFrame(OcrFrame(now, a.toList(), 2.22f)); now += 500 }
    feed(l("SACERDOTE", .315f, .71f, .02f), l("PÍCARO", .69f, .71f, .02f))
    val row = arrayOf(l(mine[0].names[0], .27f, .54f), l(mine[3].names[0], .42f, .54f), l(mine[5].names[0], .57f, .54f), l(mine[7].names[0], .74f, .54f))
    feed(l("Mano inicial", .5f, .125f), l("Confirmar", .5f, .87f), *row, times = 3)
    val shots = ArrayList<BufferedImage>()
    val d = 2.75f
    fun shot(tab: Tab, scroll: Float = 0f, w: Float = 150f, bubble: Boolean = false, scale: Float = 1f, model: OverlayModel = live.overlay()) {
        val W = (w * d).toInt(); val H = (360 * d).toInt()
        val im = BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB); val c = Canvas(im)
        val re = OverlayRenderer(d); re.scale = scale
        if (bubble) re.drawBubble(c, model, .92f) else { re.draw(c, W.toFloat(), H.toFloat(), model, tab, scroll, .92f); println("$tab contenido=${re.contentHeight.toInt()} hueco=${re.bodyHeight.toInt()} cabecera=${re.targetAt(20f, 20f)} cuerpo=${re.targetAt(100f, 60 * d + 40)}") }
        shots += im
    }
    shot(Tab.DECK)
    feed(*row, times = 3); feed(times = 2); feed(l("Tu turno", .5f, .5f, .06f)); feed(l(mine[8].names[0], .755f, .63f), l("LISTO", .8f, .49f, .02f), times = 2)
    feed(l("ESPERANDO", .8f, .49f, .02f), times = 2)
    for (c in theirs.take(4)) feed(l(c.names[0], .265f, .53f), l("ESPERANDO", .8f, .49f, .02f), times = 2)
    println("jugadas: " + theirs.take(4).map { it.names[0] } + " leidas: " + live.tracker.state!!.opponentCards.map { db.name(it, GameLanguage.ES_ES) })
    feed(l("Tu turno", .5f, .5f, .06f)); 
    shot(Tab.DECK); shot(Tab.OPPONENT); shot(Tab.MENU); shot(Tab.DECK, w = 110f, scale = .9f); shot(Tab.DECK, bubble = true)
    // Descubrir, Arena, cruces y secretos: mismos textos que saca la app, con números de prueba
    fun with(o: OverlayModel, picks: List<PickRow> = o.picks, title: String = o.picksTitle, note: String = o.picksNote, crowd: List<String> = o.crowdMatchups, secrets: List<SecretRow> = o.secrets, clock: TurnClock? = o.clock, fatigue: String? = null, inGame: Boolean = o.inGame) =
        OverlayModel(inGame, o.status, o.deckName, o.deckKnown, o.turn, o.left, o.total, o.wentFirst, o.opponentClass, o.deck, o.extra, o.opponent, o.predictionName, o.predictionDetail, o.predicted, o.matchup, o.mulligan, o.mulliganSource, o.session, o.last, o.warning, clock, picks, title, note, crowd, secrets, fatigue)
    val pk = listOf(PickRow(1, "Haz ocular", 3, .44, "la eligen el 34 %", false), PickRow(2, "Visión espectral", 2, .47, "la eligen el 43 %", false), PickRow(3, "Manifestaciones cósmicas", 4, .50, "la eligen el 32 %", true))
    shot(Tab.DECK, model = with(live.overlay(), pk, "Qué elegir", "HSReplay, al jugar Estudios Illidari", clock = TurnClock(57, true, 201, 245)))
    shot(Tab.OPPONENT, scroll = 330f, model = with(live.overlay(), crowd = listOf("57 % contra Sacerdote", "54 % contra Control Priest"), secrets = listOf(SecretRow("Bloque de hielo", 3, .39), SecretRow("Contrahechizo", 3, .12), SecretRow("Llamas del Infinito", 2, .004))))
    shot(Tab.OPPONENT, model = with(live.overlay(), crowd = listOf("57 % contra Sacerdote", "54 % contra Control Priest")))
    shot(Tab.DECK, w = 116f, model = with(live.overlay(), pk.map { PickRow(it.dbfId, it.name, it.cost, it.rate, "robada 43 % · jugada 52 %", it.best) }, "Qué elegir en la Arena", "HSReplay, victorias de los mazos que la llevan", inGame = false, clock = null))
    feed(l("¡Victoria!", .5f, .6f, .07f)); shot(Tab.DECK); shot(Tab.MENU); shot(Tab.DECK, w = 116f)
    val total = shots.sumOf { it.width + 30 } + 30
    val out = BufferedImage(total, shots[0].height + 60, BufferedImage.TYPE_INT_RGB); val g = out.createGraphics()
    g.paint = GradientPaint(0f, 0f, Color(92, 66, 40), total.toFloat(), 900f, Color(150, 112, 70)); g.fillRect(0, 0, total, out.height)
    var x = 30; for (s in shots) { g.drawImage(s, x, 30, null); x += s.width + 30 }
    ImageIO.write(out, "png", File("out/overlay.png"))
}
