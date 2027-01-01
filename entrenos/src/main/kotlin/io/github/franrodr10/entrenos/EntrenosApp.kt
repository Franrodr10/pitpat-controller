package io.github.franrodr10.entrenos

import android.app.Application
import java.time.Clock

class EntrenosApp : Application() {
    val base by lazy { Base.abrir(this) }
    val gestor by lazy { Gestor(base, { reloj }) { Recordatorio.programar(this) } }

    override fun onCreate() {
        super.onCreate()
        Recordatorio.crearCanal(this)
    }

    companion object {
        /** Las pruebas del emulador fijan aquí un día concreto. */
        @Volatile var reloj: Clock = Clock.systemDefaultZone()
    }
}
