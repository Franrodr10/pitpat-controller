package com.tabernatracker.app.core

/** Una pantalla que aparece ([shown]) o deja de verse. [screen] distingue las varias que puede tener una misma app. */
class AppEvent(val app: String, val screen: String, val shown: Boolean)

/**
 * Decide qué hacer cuando Hearthstone se abre, se deja un momento o se cierra. No sabe nada de Android, para poder probarlo aparte.
 * [passing]: lo que sale encima del juego sin que se haya cerrado (la barra del sistema, el teclado, los avisos de permiso).
 */
class AutoStart(private val game: String, private val passing: Set<String>) {
    enum class Step { NONE, START, RESUME, PAUSE, END }

    var inFront = false
        private set
    private var screen = ""
    private var leftAt = 0L
    private var declined = false

    /** Solo se cierra lo que se dejó en pausa aquí: si se ha empezado a mano antes de abrir el juego, se respeta. */
    private var paused = false

    /** [sharing]: si ya se está leyendo la pantalla. */
    fun onEvents(events: List<AppEvent>, now: Long, sharing: Boolean): Step {
        var front = inFront
        for (e in events) {
            when {
                e.shown && e.app == game -> {
                    front = true
                    screen = e.screen
                }
                e.shown && e.app !in passing -> front = false
                // Al arrancar, el juego cambia de su portada a la pantalla de verdad: solo cuenta que se vaya la última
                !e.shown && e.app == game && e.screen == screen -> front = false
            }
        }
        return move(front, now, sharing)
    }

    /** Pantalla apagada: Android corta la captura en los móviles recientes, así que al volver se empieza de nuevo si hace falta. */
    fun onScreenOff(now: Long, sharing: Boolean): Step = move(false, now, sharing)

    /** Ha dicho que no: no se insiste hasta que deje el juego un rato. */
    fun onDeclined() {
        declined = true
    }

    private fun move(front: Boolean, now: Long, sharing: Boolean): Step {
        if (!sharing) paused = false
        if (front == inFront) {
            if (front || !paused || now - leftAt < KEEP_MILLIS) return Step.NONE
            paused = false
            return Step.END
        }
        inFront = front
        if (!front) {
            leftAt = now
            paused = sharing
            return if (sharing) Step.PAUSE else Step.NONE
        }
        paused = false
        if (now - leftAt >= FORGET_MILLIS) declined = false
        return if (sharing) Step.RESUME else if (declined) Step.NONE else Step.START
    }

    companion object {
        /** Contestar un mensaje no obliga a dar permiso otra vez. */
        const val KEEP_MILLIS = 10 * 60_000L
        const val FORGET_MILLIS = 5 * 60_000L
    }
}
