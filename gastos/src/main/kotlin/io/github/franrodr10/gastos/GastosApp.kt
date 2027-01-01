package io.github.franrodr10.gastos

import android.app.Application
import io.github.franrodr10.gastos.motor.Transporte
import io.github.franrodr10.gastos.motor.TransporteHttp

class GastosApp : Application() {
    val ajustes by lazy { Ajustes(this) }
    val base by lazy { Base.abrir(this) }
    val gestor by lazy { Gestor(base, ajustes, Llavero(), { (transporteDePrueba ?: real).pedir(it) }) }
    private val real: Transporte = TransporteHttp()

    override fun onCreate() {
        super.onCreate()
        Avisos.crearCanal(this)
        TareaBanco.programar(this)
    }

    companion object {
        /** Solo lo usan las pruebas del emulador, para responder como lo haría el banco. */
        @Volatile var transporteDePrueba: Transporte? = null
    }
}
