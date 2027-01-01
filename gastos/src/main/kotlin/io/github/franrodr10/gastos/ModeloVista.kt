package io.github.franrodr10.gastos

import android.app.Application
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.franrodr10.gastos.motor.ArchivoNoValido
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

data class Datos(val hoy: LocalDate, val movimientos: List<FilaMovimiento>, val avisos: List<FilaAviso>, val listados: List<FilaListado>) {
    val cubierto: LocalDate? get() = listados.maxOfOrNull { it.hasta }?.let(LocalDate::parse)
}

data class Mensaje(val titulo: String, val texto: String)

class ModeloVista(aplicacion: Application) : AndroidViewModel(aplicacion) {
    private val app = aplicacion as GastosApp
    private val gestor = app.gestor
    private val dia = MutableStateFlow(LocalDate.now(GastosApp.reloj))
    val lector = MutableStateFlow(EstadoLector(Salud.BIEN))
    val mensaje = MutableStateFlow<Mensaje?>(null)
    val ocupado = MutableStateFlow<String?>(null)
    val previsto = MutableStateFlow<Previsto?>(null)
    val informe = MutableStateFlow<String?>(null)
    val bloqueo = MutableStateFlow(app.ajustes.bloqueo)

    val datos: StateFlow<Datos?> = app.base.consultas().run { combine(dia, verMovimientos(), verAvisos(), verListados()) { h, m, a, l -> Datos(h, m, a, l) } }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val observador = app.lector.alLlegar(::ponerAlDia)
    override fun onCleared() = app.contentResolver.unregisterContentObserver(observador)

    fun ponerAlDia() {
        dia.value = LocalDate.now(GastosApp.reloj)
        viewModelScope.launch {
            try {
                gestor.sincronizar()
                lector.value = withContext(Dispatchers.IO) { app.lector.estado() }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { mensaje.value = Mensaje("No se han podido recoger los avisos", "Siguen guardados en el lector. Díselo a Leno: ${e.javaClass.simpleName}.") }
        }
    }

    private fun trabajar(que: String, tarea: suspend () -> Unit) {
        if (ocupado.value != null) return
        ocupado.value = que
        viewModelScope.launch {
            try { tarea() } catch (e: CancellationException) { throw e } catch (e: ArchivoNoValido) {
                mensaje.value = Mensaje("Ese archivo no sirve", e.message.orEmpty())
            } catch (e: Exception) {
                mensaje.value = Mensaje("No ha salido bien", "No se ha cambiado nada. Díselo a Leno: ${e.javaClass.simpleName}.")
            } finally { ocupado.value = null }
        }
    }

    fun elegir(uri: Uri) = trabajar("Leyendo el listado") {
        val datos = withContext(Dispatchers.IO) { app.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }
        gestor.sincronizar()
        previsto.value = gestor.preparar(datos)
    }

    fun guardar() { previsto.value?.let { p -> trabajar("Guardando") { gestor.guardar(p); previsto.value = null } } }
    fun descartar() { previsto.value = null }

    fun prepararInforme() { viewModelScope.launch { informe.value = gestor.informe(BuildConfig.VERSION_NAME, "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}") } }
    fun cambiarBloqueo(si: Boolean) { app.ajustes.bloqueo = si; bloqueo.value = si }
    fun borrarTodo() = trabajar("Borrando") { gestor.borrarTodo(); previsto.value = null; informe.value = null }
}
