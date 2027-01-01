package io.github.franrodr10.entrenos

import androidx.room.withTransaction
import io.github.franrodr10.comun.CopiaCifrada
import io.github.franrodr10.comun.Volcado
import io.github.franrodr10.entrenos.motor.Calculos
import io.github.franrodr10.entrenos.motor.Cambio
import io.github.franrodr10.entrenos.motor.Decision
import io.github.franrodr10.entrenos.motor.Estado
import io.github.franrodr10.entrenos.motor.Fase
import io.github.franrodr10.entrenos.motor.PlanDieta
import io.github.franrodr10.entrenos.motor.Regla
import io.github.franrodr10.entrenos.motor.Reglas
import io.github.franrodr10.entrenos.motor.Respuesta
import io.github.franrodr10.entrenos.motor.SEMANA_INICIAL
import io.github.franrodr10.entrenos.motor.SesionTipo
import io.github.franrodr10.entrenos.motor.Tipo
import io.github.franrodr10.entrenos.motor.Umbrales
import io.github.franrodr10.entrenos.motor.diasParaCompensar
import io.github.franrodr10.entrenos.motor.lunes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime

/** Los ajustes guardados, ya interpretados. [meta] es nula hasta que Fran completa el principio. */
data class Preferencias(
    val meta: Double? = null,
    val fase: Fase = Fase.BAJADA,
    val pasosExtra: Int = 0,
    val umbrales: Umbrales = Umbrales(),
    val avisoEntreno: Boolean = true,
    val avisoDiario: LocalTime? = null,
    val ultimaCopia: LocalDate? = null,
    val inicio: LocalDate? = null,
    val semanaRevisada: Boolean = false,
) {
    companion object {
        fun de(filas: List<FilaAjuste>): Preferencias {
            val v = filas.associate { it.clave to it.valor }
            val u = Umbrales()
            fun d(clave: String, normal: Double) = v["umbral.$clave"]?.toDoubleOrNull() ?: normal
            fun i(clave: String, normal: Int) = v["umbral.$clave"]?.toIntOrNull() ?: normal
            return Preferencias(
                meta = v["meta"]?.toDoubleOrNull(),
                fase = v["fase"]?.let(Fase::valueOf) ?: Fase.BAJADA,
                pasosExtra = v["pasosExtra"]?.toIntOrNull() ?: 0,
                umbrales = Umbrales(
                    d("estancado", u.estancado), d("rapido", u.rapido), d("margen", u.margen), i("sobrecarga", u.sobrecarga),
                    d("suenoCorto", u.suenoCorto), i("cansancio", u.cansancio), i("molestia", u.molestia), d("suenoBueno", u.suenoBueno),
                ),
                avisoEntreno = v["avisoEntreno"] != "no",
                avisoDiario = v["avisoDiario"]?.takeIf { it.isNotEmpty() }?.let(LocalTime::parse),
                ultimaCopia = v["ultimaCopia"]?.let(LocalDate::parse),
                inicio = v["inicio"]?.let(LocalDate::parse),
                semanaRevisada = v["semanaRevisada"] == "si",
            )
        }
    }
}

/** El plan de comida que vale un día: el último que empezó ese día o antes. */
fun List<FilaDieta>.vigente(dia: LocalDate): PlanDieta? = lastOrNull { it.desde <= dia.toString() }?.motor()

class Gestor(private val base: Base, private val reloj: () -> Clock, private val alCambiar: suspend () -> Unit) {
    val consultas = base.consultas()
    private val turno = Mutex()

    fun hoy(): LocalDate = LocalDate.now(reloj())
    suspend fun preferencias() = Preferencias.de(consultas.ajustes())
    private suspend fun poner(clave: String, valor: String) = consultas.guardar(FilaAjuste(clave, valor))

    /** Hace el cambio de una vez, revisa las propuestas y reprograma los avisos. */
    private suspend fun <T> cambiar(bloque: suspend () -> T): T = withContext(Dispatchers.IO) {
        turno.withLock {
            val r = base.withTransaction { bloque().also { revisar() } }
            alCambiar()
            r
        }
    }

    // Principio

    suspend fun empezar(peso: Double, meta: Double) = cambiar {
        val fase = PlanDieta.faseInicial(peso, meta)
        poner("meta", meta.toString()); poner("fase", fase.name); poner("inicio", hoy().toString())
        consultas.guardar((consultas.diario(hoy().toString()) ?: FilaDiario(hoy().toString())).copy(peso = peso))
        consultas.anadir(FilaDieta.de(PlanDieta.calcular(peso, meta, fase), hoy()))
        if (consultas.plantilla().isEmpty()) SEMANA_INICIAL.forEach { consultas.guardar(fila(it)) }
        asegurar(hoy().plusWeeks(SEMANAS))
    }

    suspend fun semanaRevisada() = cambiar { poner("semanaRevisada", "si") }

    private fun fila(s: SesionTipo) = FilaPlantilla(0, s.dia.value, s.hora.toString(), s.tipo.name, s.minutos, s.foco?.name)

    // Semana

    suspend fun alAbrir() { if (preferencias().meta != null) cambiar { asegurar(hoy().plusWeeks(SEMANAS)) } }

    suspend fun verSemana(lunes: LocalDate) { if (lunes > hoy().plusWeeks(SEMANAS - 1)) cambiar { asegurar(lunes) } }

    /** Crea las semanas que falten, sin rellenar nunca días ya pasados. */
    private suspend fun asegurar(hasta: LocalDate) {
        val hechas = consultas.semanas().map { it.lunes }.toSet()
        val plantilla = consultas.plantilla()
        var lunes = hoy().lunes()
        while (lunes <= hasta) {
            if (lunes.toString() !in hechas) {
                crear(lunes, plantilla)
                consultas.guardar(FilaSemana(lunes.toString()))
            }
            lunes = lunes.plusWeeks(1)
        }
    }

    private suspend fun crear(lunes: LocalDate, plantilla: List<FilaPlantilla>) = plantilla.forEach { p ->
        val fecha = lunes.plusDays(p.dia - 1L)
        if (fecha >= hoy()) consultas.guardar(FilaPlanificada(0, fecha.toString(), p.hora, p.tipo, p.minutos, p.foco))
    }

    private suspend fun tocar(fecha: String) = consultas.guardar(FilaSemana(LocalDate.parse(fecha).lunes().toString(), tocada = true))

    suspend fun guardarSesion(s: FilaPlanificada) = cambiar {
        consultas.planificada(s.id)?.let { tocar(it.fecha) }
        tocar(s.fecha)
        consultas.guardar(s.copy(avisada = false))
    }

    suspend fun quitarSesion(s: FilaPlanificada) = cambiar { tocar(s.fecha); consultas.borrarPlanificada(s.id) }

    /** La semana tipo cambia las semanas que vienen, salvo las que Fran haya tocado. Durante el principio, también esta. */
    suspend fun guardarPlantilla(p: FilaPlantilla, borrar: Boolean = false, tambienEsta: Boolean = false) = cambiar {
        if (borrar) consultas.borrarPlantilla(p.id) else consultas.guardar(p)
        val plantilla = consultas.plantilla()
        val estaSemana = hoy().lunes()
        consultas.semanas().filter { !it.tocada && (it.lunes > estaSemana.toString() || tambienEsta && it.lunes == estaSemana.toString()) }.forEach {
            val lunes = LocalDate.parse(it.lunes)
            consultas.vaciar(it.lunes, lunes.plusWeeks(1).toString())
            crear(lunes, plantilla)
        }
    }

    // Registro

    suspend fun registrar(h: FilaHecha, dolores: Map<String, Int>) = cambiar {
        val id = if (h.id == 0L) consultas.anadir(h) else { consultas.guardar(h); consultas.borrarDolores(h.id); h.id }
        consultas.anadir(dolores.map { (zona, n) -> FilaDolor(0, id, h.fecha, zona, n) })
        h.planificada?.let { p -> consultas.planificada(p)?.let { consultas.guardar(it.copy(hecha = true)) } }
    }

    suspend fun borrarRegistro(h: FilaHecha) = cambiar {
        consultas.borrarHecha(h.id); consultas.borrarDolores(h.id)
        h.planificada?.let { p -> consultas.planificada(p)?.let { consultas.guardar(it.copy(hecha = false, avisada = true)) } }
    }

    suspend fun apuntarDia(fecha: LocalDate, cambio: (FilaDiario) -> FilaDiario) = cambiar {
        val fila = cambio(consultas.diario(fecha.toString()) ?: FilaDiario(fecha.toString()))
        if (fila.vacio) consultas.borrarDiario(fila.fecha) else consultas.guardar(fila)
    }

    // Comida

    suspend fun cena(fecha: LocalDate): List<LocalDate> = cambiar {
        val entrenos = consultas.planificadas().map { it.fecha }.toSet() + consultas.hechas().map { it.fecha }
        val dias = diasParaCompensar(fecha, hoy()) { it.toString() in entrenos }
        consultas.guardar(FilaCena(fecha.toString(), dias.joinToString(",")))
        dias
    }

    suspend fun quitarCena(fecha: String) = cambiar { consultas.borrarCena(fecha) }

    suspend fun cambiarMeta(meta: Double) = cambiar {
        val diarios = consultas.diarios().map { it.motor() }
        val peso = Calculos.mediaPeso(diarios, hoy()) ?: diarios.firstOrNull { it.peso != null }?.peso ?: return@cambiar
        val fase = PlanDieta.faseInicial(peso, meta)
        poner("meta", meta.toString()); poner("fase", fase.name); poner("pasosExtra", "0")
        consultas.borrarDietasFuturas(hoy().toString())
        consultas.anadir(FilaDieta.de(PlanDieta.calcular(peso, meta, fase), hoy()))
    }

    suspend fun ponerUmbral(clave: String, valor: String) = cambiar { poner("umbral.$clave", valor) }
    suspend fun ponerAvisoEntreno(si: Boolean) = cambiar { poner("avisoEntreno", if (si) "si" else "no") }
    suspend fun ponerAvisoDiario(hora: LocalTime?) = cambiar { poner("avisoDiario", hora?.toString().orEmpty()) }

    // Propuestas

    private suspend fun estado(p: Preferencias): Estado? {
        val meta = p.meta ?: return null
        val plan = consultas.dietas().vigente(hoy()) ?: return null
        return Estado(
            hoy = hoy(), meta = meta, fase = p.fase, plan = plan,
            diasEntreno = consultas.plantilla().map { it.dia }.distinct().size,
            diarios = consultas.diarios().map { it.motor() }, hechas = consultas.hechas().map { it.motor() },
            planificadas = consultas.planificadas().map { it.motor() }, dolores = consultas.dolores().map { it.motor() },
            decisiones = consultas.propuestas().filter { it.respuesta != null }.map { Decision(Regla.valueOf(it.regla), Cambio.leer(it.cambio), LocalDate.parse(it.decidida!!), Respuesta.valueOf(it.respuesta!!)) },
            umbrales = p.umbrales,
        )
    }

    /** Deja pendientes solo las propuestas que siguen teniendo sentido con los datos de ahora. */
    private suspend fun revisar() {
        val ahora = Reglas.evaluar(estado(preferencias()) ?: return)
        val pendientes = consultas.propuestas().filter { it.respuesta == null }
        pendientes.filter { p -> ahora.none { it.regla.name == p.regla } }.forEach { consultas.borrarPropuesta(it.id) }
        ahora.forEach { n ->
            val previa = pendientes.firstOrNull { it.regla == n.regla.name }
            consultas.guardar(FilaPropuesta(previa?.id ?: 0, n.regla.name, n.texto, n.motivo, n.cambio.codificar(), previa?.creada ?: hoy().toString()))
        }
    }

    /** Lo único que cambia el plan o la semana: que Fran acepte. */
    suspend fun responder(p: FilaPropuesta, respuesta: Respuesta) = cambiar {
        consultas.guardar(p.copy(respuesta = respuesta.name, decidida = hoy().toString()))
        if (respuesta == Respuesta.ACEPTADA) aplicar(Cambio.leer(p.cambio))
    }

    private suspend fun aplicar(c: Cambio) {
        val plan = consultas.dietas().vigente(hoy())
        when (c) {
            is Cambio.Pasos -> poner("pasosExtra", c.mas.toString())
            is Cambio.Carbohidrato -> plan?.let { consultas.borrarDietasFuturas(hoy().toString()); consultas.anadir(FilaDieta.de(it.con(c.entreno, c.descanso), hoy())) }
            Cambio.Mantenimiento -> plan?.let {
                poner("fase", Fase.MANTENIMIENTO.name)
                consultas.anadir(FilaDieta.de(it.con(1, 1), hoy()))
                consultas.anadir(FilaDieta.de(it.con(2, 2), hoy().plusWeeks(1)))
            }
            is Cambio.Suavizar -> consultas.planificada(c.sesion)?.let { tocar(it.fecha); consultas.guardar(it.copy(suave = true)) }
            is Cambio.Quitar -> consultas.planificada(c.sesion)?.let { tocar(it.fecha); consultas.borrarPlanificada(it.id) }
            is Cambio.AnadirBjj -> { tocar(c.fecha.toString()); consultas.guardar(FilaPlanificada(0, c.fecha.toString(), Reglas.HORA_BJJ_TARDE.toString(), Tipo.BJJ.name, 60, null)) }
            is Cambio.Evitar, is Cambio.Consultar -> Unit
        }
    }

    // Copia

    suspend fun exportar(contrasena: String): ByteArray = withContext(Dispatchers.IO) {
        CopiaCifrada.cifrar(base.withTransaction { Volcado.leer(base.openHelper.writableDatabase, APP, Base.TABLAS) }, contrasena)
    }

    suspend fun copiaHecha() = cambiar { poner("ultimaCopia", hoy().toString()) }

    suspend fun restaurar(datos: ByteArray, contrasena: String) {
        val texto = withContext(Dispatchers.IO) { CopiaCifrada.descifrar(datos, contrasena) }
        cambiar { Volcado.escribir(base.openHelper.writableDatabase, APP, Base.TABLAS, texto); asegurar(hoy().plusWeeks(SEMANAS)) }
    }

    suspend fun borrarTodo() = withContext(Dispatchers.IO) { turno.withLock { base.clearAllTables() }; alCambiar() }

    private companion object {
        const val APP = "entrenos"
        const val SEMANAS = 2L
    }
}
