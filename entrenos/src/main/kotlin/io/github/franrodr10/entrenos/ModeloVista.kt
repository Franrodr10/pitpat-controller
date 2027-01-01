package io.github.franrodr10.entrenos

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.franrodr10.comun.CopiaCifrada
import io.github.franrodr10.entrenos.motor.PlanDieta
import io.github.franrodr10.entrenos.motor.Respuesta
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.franrodr10.entrenos.motor.Andado
import io.github.franrodr10.entrenos.motor.Cambio
import io.github.franrodr10.entrenos.motor.Pasos
import io.github.franrodr10.entrenos.motor.hecho
import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime

/** Todo lo guardado. Es poco, así que cada pantalla coge de aquí lo suyo. */
data class Datos(
    val hoy: LocalDate,
    val plantilla: List<FilaPlantilla>, val planificadas: List<FilaPlanificada>, val hechas: List<FilaHecha>, val dolores: List<FilaDolor>,
    val diarios: List<FilaDiario>, val dietas: List<FilaDieta>, val cenas: List<FilaCena>, val propuestas: List<FilaPropuesta>, val pasos: List<FilaPaso>, val ajustes: Preferencias,
) {
    fun sesiones(dia: LocalDate) = planificadas.filter { it.fecha == dia.toString() }
    fun hechas(dia: LocalDate) = hechas.filter { it.fecha == dia.toString() }.sortedBy { it.hora }
    fun esEntreno(dia: LocalDate) = sesiones(dia).any { dia >= hoy || it.hecha } || hechas(dia).isNotEmpty()
    fun diario(dia: LocalDate) = diarios.firstOrNull { it.fecha == dia.toString() }
    fun plan(dia: LocalDate): PlanDieta? = dietas.vigente(dia)
    fun cenaQueCompensa(dia: LocalDate) = cenas.firstOrNull { dia in it.dias }
    val pendientes get() = propuestas.filter { it.respuesta == null }
    val andado = Andado(if (ajustes.usarPasos) pasos.associate { LocalDate.parse(it.fecha) to it.pasos } else emptyMap(), ajustes.pasosNormal.takeIf { ajustes.usarPasos }, ajustes.pasosExtra)
    /** Manos de carbohidrato que se suman hoy por haber andado por encima del objetivo. */
    val manosPorPasos: Int get() = andado.objetivo?.let { o -> andado.dias[hoy]?.let { n -> ultimoPeso?.let { Pasos.manosDeMas(n, o, it) } } } ?: 0
    val ultimoPeso get() = diarios.firstOrNull { it.peso != null }?.peso
}

data class Aviso(val titulo: String, val texto: String)

/** Un cambio recién hecho con un botón, para contarlo y poder deshacerlo. */
data class Hecho(val texto: String, val cuando: Long = System.nanoTime())

class ModeloVista(aplicacion: Application) : AndroidViewModel(aplicacion) {
    private val app = aplicacion as EntrenosApp
    val gestor = app.gestor
    private val c = gestor.consultas
    private val dia = MutableStateFlow(gestor.hoy())
    val aviso = MutableStateFlow<Aviso?>(null)
    val ocupado = MutableStateFlow(false)

    val hecho = MutableStateFlow<Hecho?>(null)

    /** Sesión que hay que registrar: la trae un aviso. */
    val registrar = MutableStateFlow<Long?>(null)

    @Suppress("UNCHECKED_CAST")
    val datos: StateFlow<Datos?> = combine(
        listOf<Flow<Any>>(dia, c.verPlantilla(), c.verPlanificadas(), c.verHechas(), c.verDolores(), c.verDiarios(), c.verDietas(), c.verCenas(), c.verPropuestas(), c.verPasos(), c.verAjustes()),
    ) { v ->
        Datos(
            v[0] as LocalDate, v[1] as List<FilaPlantilla>, v[2] as List<FilaPlanificada>, v[3] as List<FilaHecha>, v[4] as List<FilaDolor>,
            v[5] as List<FilaDiario>, v[6] as List<FilaDieta>, v[7] as List<FilaCena>, v[8] as List<FilaPropuesta>, v[9] as List<FilaPaso>, Preferencias.de(v[10] as List<FilaAjuste>),
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun hacer(tarea: suspend Gestor.() -> Unit) {
        viewModelScope.launch {
            try {
                gestor.tarea()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                aviso.value = Aviso("No ha salido bien", "No se ha guardado nada. Díselo a Leno: ${e.javaClass.simpleName}.")
            }
        }
    }

    fun alAbrir() { dia.value = gestor.hoy(); hacer { alAbrir(); leerPasos() } }

    private suspend fun Gestor.leerPasos() { if (preferencias().usarPasos) Podometro.leer(app, hoy(), if (preferencias().pasosNormal == null) Podometro.DIAS else 7)?.let { guardarPasos(it) } }

    /** Con el permiso recién dado, o para dejar de contarlos. */
    fun usarPasos(si: Boolean) = hacer { usarPasos(si); leerPasos() }

    fun responder(p: FilaPropuesta, r: Respuesta) = hacer { responder(p, r); if (r == Respuesta.ACEPTADA) hecho.value = Hecho(Cambio.leer(p.cambio).hecho) }
    fun arreglarPierna(id: Long, dia: LocalDate?) = hacer { arreglarPierna(id, dia); hecho.value = Hecho(if (dia == null) "Cambiado a torso." else "Pierna, ${diaConArticulo(dia)}.") }
    fun deshacer() = hacer { if (!deshacer()) aviso.value = Aviso("Ya no se puede deshacer", "Has cambiado algo más desde entonces. Puedes corregirlo a mano.") }
    fun dia(fecha: LocalDate, cambio: (FilaDiario) -> FilaDiario) = hacer { apuntarDia(fecha, cambio) }
    fun avisoDiario(hora: LocalTime?) = hacer { ponerAvisoDiario(hora) }

    fun cena(fecha: LocalDate) = hacer {
        val dias = cena(fecha)
        aviso.value = if (dias.isEmpty()) Aviso("Disfruta la cena", "No queda ningún día de descanso cerca, así que no hay nada que cambiar.")
        else Aviso("Disfruta la cena", "Una mano menos de carbohidrato ${dias.joinToString(" y ") { diaConArticulo(it) }}. El resto, igual.")
    }

    fun guardarCopia(uri: Uri, contrasena: String) = conArchivo("Copia guardada", "Guarda también la contraseña: sin ella no se puede recuperar.") {
        val datos = gestor.exportar(contrasena)
        withContext(Dispatchers.IO) { app.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(datos) } }
        gestor.copiaHecha()
    }

    fun restaurar(uri: Uri, contrasena: String) = conArchivo("Copia recuperada", "Ya están tus datos.") {
        val datos = withContext(Dispatchers.IO) { app.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }
        gestor.restaurar(datos, contrasena)
    }

    private fun conArchivo(titulo: String, texto: String, tarea: suspend () -> Unit) {
        if (ocupado.value) return
        ocupado.value = true
        viewModelScope.launch {
            aviso.value = try {
                tarea()
                Aviso(titulo, texto)
            } catch (e: CancellationException) {
                throw e
            } catch (e: CopiaCifrada.ContrasenaIncorrecta) {
                Aviso("No se puede abrir", e.message.orEmpty())
            } catch (e: IllegalArgumentException) {
                Aviso("No se puede abrir", e.message.orEmpty())
            } catch (_: IOException) {
                Aviso("No se puede usar ese archivo", "Elige otra carpeta y vuelve a probar. No se ha cambiado nada.")
            } catch (e: Exception) {
                Aviso("No ha salido bien", "No se ha cambiado nada (${e.javaClass.simpleName}).")
            } finally {
                ocupado.value = false
            }
        }
    }
}
