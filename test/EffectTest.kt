import com.tabernatracker.app.core.*
import java.io.File
import kotlin.math.abs

fun main() {
    val db = File("assets/cards.tsv").bufferedReader().use { CardDatabase.read(it) }; val fx = DeckEffects(db); var bad = 0
    fun check(what: String, ok: Boolean) { println((if (ok) "bien  " else "MAL   ") + what); if (!ok) bad++ }
    fun id(s: String) = db.byId(s)!!.dbfId
    fun game(vararg cards: String): TrackerController { val list = cards.toList() + listOf("CORE_EX1_066", "CORE_CS2_029", "CORE_CS2_024", "CORE_CS2_023").filter { db.byId(it) != null }
        return TrackerController { 1L }.apply { effects = { fx.of(it) }; preselect(Deck(name = "x", heroClass = HsClass.MAGE, cards = list.associate { id(it) to 2 })); onGameEvent(GameEvent.GameStarted, db) } }
    fun TrackerController.play(s: String) = onGameEvent(GameEvent.FriendlyCardPlayed(listOf(id(s))), db)
    fun TrackerController.left() = state!!.remainingCount
    val n = game("GDB_445").left(); println("mazo de $n")
    game("GDB_445").apply { play("GDB_445"); check("5 asteroides: ${left()}", left() == n + 5); onGameEvent(GameEvent.FriendlyCardUnplayed(listOf(id("GDB_445"))), db); check("si se suelta la carta, vuelve a $n", left() == n)
        play("GDB_445"); onGameEvent(GameEvent.FriendlyCardSeen(listOf(id("GDB_430"))), db); check("un asteroide robado: ${left()}", left() == n + 4) }
    game("GDB_445").apply { onGameEvent(GameEvent.FriendlyCardSeen(listOf(id("GDB_430"))), db); play("GDB_445"); check("robado antes de confirmar la jugada: ${left()}", left() == n + 4) }
    game("JAIL_399").apply { val before = state!!.drawChance(id("JAIL_399"), 1); onGameEvent(GameEvent.FriendlyMinionDied(listOf(id("JAIL_399"))), db); check("al morir, 2 al fondo: ${left()}, sin cambiar el próximo robo", left() == n + 2 && state!!.drawChance(id("JAIL_399"), 1) == before && state!!.drawChance(id("JAIL_399t1"), 1) == 0.0) }
    game("WORK_014").apply { play("WORK_014"); check("una encima: la próxima es esa", left() == n + 1 && state!!.drawChance(null, 1) == 1.0 && state!!.drawChance(id("WORK_014"), 1) == 0.0 && abs(state!!.drawChance(id("WORK_014"), 2) - 2.0 / n) < 1e-9) }
    game("TLC_621").apply { val c = state!!.drawChance(id("TLC_621"), 1); onGameEvent(GameEvent.FriendlyMinionDied(listOf(id("TLC_621"))), db); check("destruye 3 al azar: ${left()}, mismo porcentaje", left() == n - 3 && state!!.drawChance(id("TLC_621"), 1) == c) }
    game("CATA_720").apply { play("CATA_720"); check("destruye las de coste 2 o menos: ${left()}", state!!.deckCards.keys.all { db.byDbfId(it)!!.cost > 2 || state!!.remainingOf(it) == 0 } && left() < n) }
    game("GDB_234").apply { onGameEvent(GameEvent.TurnChanged(1), db); check("al empezar la partida, 7 esporas: ${left()}", left() == n + 7); onGameEvent(GameEvent.TurnChanged(2), db); check("solo una vez", left() == n + 7) }
    game("GDB_445").apply { onGameEvent(GameEvent.OpponentCardSeen(listOf(id("TTN_850"))), db); check("el rival mete 3 pestes en mi mazo: ${left()}", left() == n + 3) }
    game("TOY_806").apply { play("TOY_806"); check("10 legendarios: ${left()}", left() == n + 10); val leg = db.cards.first { it.rarity == Rarity.LEGENDARY && it.type == CardType.MINION && it.dbfId !in state!!.deckCards }; onGameEvent(GameEvent.FriendlyCardSeen(listOf(leg.dbfId)), db); check("sale uno (${leg.names[0]}): ${left()}", left() == n + 9)
        val spell = db.cards.first { it.type == CardType.SPELL && it.dbfId !in state!!.deckCards }; onGameEvent(GameEvent.FriendlyCardSeen(listOf(spell.dbfId)), db); check("un hechizo ajeno no se resta", left() == n + 9) }
    game("JAIL_225").apply { play("JAIL_225"); check("«si muere, baraja…» no se da por hecho", left() == n) }
    println(if (bad == 0) "TODO BIEN" else "$bad MAL")
}
