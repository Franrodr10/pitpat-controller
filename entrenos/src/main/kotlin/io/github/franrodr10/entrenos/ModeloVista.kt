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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.franrodr10.entrenos.motor.Andado
import io.github.franrodr10.entrenos.motor.Cambio
import io.github.franrodr10.entrenos.motor.Catalogo
import io.github.franrodr10.entrenos.motor.DiaComida
import io.github.franrodr10.entrenos.motor.Momento
import io.github.franrodr10.entrenos.motor.Plato
import io.github.franrodr10.entrenos.motor.Pasos
import io.github.franrodr10.entrenos.motor.hecho
import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** Todo lo guardado. Es poco, así que cada pantalla coge de aquí lo suyo. */
data class Datos(
    val hoy: LocalDate,
    val plantilla: List<FilaPlantilla>, val planificadas: List<FilaPlanificada>, val hechas: List<FilaHecha>, val dolores: List<FilaDolor>,
    val diarios: List<FilaDiario>, val dietas: List<FilaDieta>, val cenas: List<FilaCena>, val propuestas: List<FilaPropuesta>, val pasos: List<FilaPaso>, val ajustes: Preferencias,
    val catalogo: Catalogo, val misAlimentos: List<FilaAlimento>, val misPlatos: List<FilaPlato>, val favoritos: Set<String>, val menus: List<FilaMenu>,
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
    /** El menú de un día, en orden. Falta la cena si se cena fuera. */
    fun menu(dia: LocalDate): Map<Momento, Plato> = menus.filter { it.fecha == dia.toString() }.associate { Momento.valueOf(it.momento) to it.motor(catalogo) }.toSortedMap()
    fun diaComida(dia: LocalDate): DiaComida? = plan(dia)?.let { diaComida(dia, hoy, it, planificadas, hechas, cenas) }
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

    /** El catálogo solo se rehace cuando Fran añade o cambia algo suyo. */
    private class Despensa(val catalogo: Catalogo, val alimentos: List<FilaAlimento>, val platos: List<FilaPlato>)
    private val despensa = combine(c.verAlimentos(), c.verPlatos()) { a, p -> Despensa(Catalogo.con(a.mapNotNull { it.motor() }) { base -> p.map { it.motor(base) } }, a, p) }.flowOn(Dispatchers.Default)

    @OptIn(ExperimentalCoroutinesApi::class)
    @Suppress("UNCHECKED_CAST")
    val datos: StateFlow<Datos?> = combine(
        listOf<Flow<Any>>(dia, c.verPlantilla(), c.verPlanificadas(), c.verHechas(), c.verDolores(), c.verDiarios(), c.verDietas(), c.verCenas(), c.verPropuestas(), c.verPasos(), c.verAjustes(), despensa, c.verFavoritos(), dia.flatMapLatest { c.verMenus(it.toString()) }),
    ) { v ->
        Datos(
            v[0] as LocalDate, v[1] as List<FilaPlantilla>, v[2] as List<FilaPlanificada>, v[3] as List<FilaHecha>, v[4] as List<FilaDolor>,
            v[5] as List<FilaDiario>, v[6] as List<FilaDieta>, v[7] as List<FilaCena>, v[8] as List<FilaPropuesta>, v[9] as List<FilaPaso>, Preferencias.de(v[10] as List<FilaAjuste>),
            (v[11] as Despensa).catalogo, (v[11] as Despensa).alimentos, (v[11] as Despensa).platos, (v[12] as List<FilaFavorito>).map { it.plato }.toSet(), v[13] as List<FilaMenu>,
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

    /** Lee desde el último día guardado, y al menos la última semana por si algo llegó tarde: así no queda ningún día sin contar. */
    private suspend fun Gestor.leerPasos(dias: Long? = null) {
        if (!preferencias().usarPasos) return
        val ultimo = ultimoDiaConPasos(); val atras = if (ultimo == null || preferencias().pasosNormal == null) Podometro.DIAS else (ChronoUnit.DAYS.between(ultimo, hoy()) + 1).coerceIn(7, Podometro.DIAS)
        Podometro.leer(app, hoy(), dias ?: atras)?.let { guardarPasos(it) }
    }

    /** Con la app abierta, los de hoy van subiendo solos. */
    fun refrescarPasos() { if (gestor.hoy() != dia.value) alAbrir() else hacer { leerPasos(1) } }

    /** Con el permiso recién dado, o para dejar de contarlos. */
    fun usarPasos(si: Boolean) = hacer { usarPasos(si); leerPasos() }

    fun responder(p: FilaPropuesta, r: Respuesta) = hacer { responder(p, r); if (r == Respuesta.ACEPTADA) hecho.value = Hecho(Cambio.leer(p.cambio).hecho) }
    fun ponerPlato(fecha: LocalDate, m: Momento, plato: String, texto: String) = hacer { cambiarComida(fecha, m, plato); hecho.value = Hecho(texto) }
    fun otroMenu(fecha: LocalDate) = hacer { otroMenu(fecha); hecho.value = Hecho("Menú nuevo.") }
    fun arreglarPierna(id: Long, dia: LocalDate?) = hacer { arreglarPierna(id, dia); hecho.value = Hecho(if (dia == null) "Cambiado a torso." else "Pierna, ${diaConArticulo(dia)}.") }
    fun borrarAlimento(a: FilaAlimento) = hacer { borrarAlimento(a).let { if (it.isNotEmpty()) aviso.value = Aviso("Lo llevan tus platos", "Quítalo antes de ${it.joinToString(", ")}.") } }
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
