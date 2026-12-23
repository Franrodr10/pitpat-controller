import com.tabernatracker.app.core.*
import com.tabernatracker.app.core.AutoStart.Step

/** Cuándo se abre y se cierra sola, con las secuencias de pantallas que da Android. */
fun main() {
    val hs = "com.blizzard.wtcg.hearthstone"; val me = "com.tabernatracker.app"; val ui = "com.android.systemui"; var bad = 0; var now = 1_800_000_000_000L
    fun up(a: String, s: String = "Main") = AppEvent(a, s, true)
    fun down(a: String, s: String = "Main") = AppEvent(a, s, false)
    fun check(what: String, got: Any, want: Any) { val ok = got == want; println((if (ok) "bien  " else "MAL   ") + what + if (ok) "" else ": $got en vez de $want"); if (!ok) bad++ }
    fun new() = AutoStart(hs, setOf(me, ui, "android", "teclado"))
    var a = new()
    fun step(sharing: Boolean, vararg e: AppEvent, wait: Long = 1500): Step { now += wait; return a.onEvents(e.toList(), now, sharing) }
    check("escritorio: nada", step(false, up("launcher")), Step.NONE)
    check("se abre Hearthstone: a preguntar", step(false, down("launcher"), up(hs, "Portada")), Step.START)
    check("cambia de portada a juego: nada", step(false, up(hs, "Juego"), down(hs, "Portada")), Step.NONE); check("sigue delante", a.inFront, true)
    check("sale el aviso de Android: nada", step(false, up(me, "Ask"), up(ui, "Permiso")), Step.NONE)
    check("acepta y vuelve al juego: nada", step(true, down(ui, "Permiso"), up(hs, "Juego")), Step.NONE)
    check("teclado y barra: nada", step(true, up("teclado"), up(ui)), Step.NONE)
    check("contesta un wasap: en pausa", step(true, up("whatsapp"), down(hs, "Juego")), Step.PAUSE)
    check("a los 5 min sigue en pausa", step(true, wait = 5 * 60_000), Step.NONE)
    check("vuelve: sigue sin preguntar", step(true, up(hs, "Juego")), Step.RESUME)
    check("ir y volver muy rápido: nada", step(true, up("launcher"), up(hs, "Juego")), Step.NONE)
    check("sale al escritorio", step(true, up("launcher")), Step.PAUSE); check("9 min: nada", step(true, wait = 9 * 60_000), Step.NONE); check("10 min: se cierra", step(true, wait = 61_000), Step.END); check("y solo una vez", step(false), Step.NONE)
    check("lo abre por la noche: a preguntar", step(false, up(hs, "Juego"), wait = 5 * 3600_000), Step.START)
    now += 60_000; check("bloquea el móvil jugando", a.onScreenOff(now, true), Step.PAUSE); check("al desbloquear, Android ya cortó: pregunta", step(false, down(hs, "Juego"), up(hs, "Juego"), wait = 20_000), Step.START)
    now += 60_000; a.onScreenOff(now, true); check("al desbloquear con la captura viva: sigue", step(true, up(hs, "Juego"), wait = 20_000), Step.RESUME)
    a = new(); step(false, up(hs)); a.onDeclined(); check("dice que no: no insiste", step(false, up(ui), up(hs)), Step.NONE)
    step(false, up("whatsapp")); check("ni al volver al minuto", step(false, up(hs), wait = 60_000), Step.NONE); step(false, up("launcher")); check("otra partida a la hora: sí", step(false, up(hs), wait = 3600_000), Step.START)
    a = new(); step(false, up("launcher")); check("compartir a mano antes de abrir el juego: no lo corta", step(true, up(me)), Step.NONE); check("ni a los dos segundos", step(true), Step.NONE); check("abre el juego", step(true, up(hs)), Step.RESUME)
    check("para a mano a mitad: no vuelve a preguntar", step(false), Step.NONE); check("ni con la partida en marcha", step(false, up(ui), up(hs)), Step.NONE)
    a = new(); check("arranca con el juego ya abierto", step(false, up("launcher"), up(hs), up(me), wait = 0), Step.START)
    a = new(); check("arranca con el juego ya cerrado", step(false, up(hs), up("launcher"), down(hs), up(me), wait = 0), Step.NONE)
    println(if (bad == 0) "TODO BIEN" else "$bad FALLOS"); if (bad > 0) System.exit(1)
}
