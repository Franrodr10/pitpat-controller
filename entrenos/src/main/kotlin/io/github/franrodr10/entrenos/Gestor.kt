package io.github.franrodr10.entrenos

import androidx.room.withTransaction
import io.github.franrodr10.comun.CopiaCifrada
import io.github.franrodr10.comun.Volcado
import io.github.franrodr10.entrenos.motor.Andado
import io.github.franrodr10.entrenos.motor.Calculos
import io.github.franrodr10.entrenos.motor.Cambio
import io.github.franrodr10.entrenos.motor.Catalogo
import io.github.franrodr10.entrenos.motor.Cuenta
import io.github.franrodr10.entrenos.motor.Decision
import io.github.franrodr10.entrenos.motor.DiaComida
import io.github.franrodr10.entrenos.motor.Estado
import io.github.franrodr10.entrenos.motor.Fase
import io.github.franrodr10.entrenos.motor.Foco
import io.github.franrodr10.entrenos.motor.Menu
import io.github.franrodr10.entrenos.motor.Momento
import io.github.franrodr10.entrenos.motor.Pasos
import io.github.franrodr10.entrenos.motor.PlanDieta
import io.github.franrodr10.entrenos.motor.Plato
import io.github.franrodr10.entrenos.motor.Regla
import io.github.franrodr10.entrenos.motor.Reglas
import io.github.franrodr10.entrenos.motor.Respuesta
import io.github.franrodr10.entrenos.motor.SEMANA_INICIAL
import io.github.franrodr10.entrenos.motor.SesionTipo
import io.github.franrodr10.entrenos.motor.Tipo
import io.github.franrodr10.entrenos.motor.Umbrales
import io.github.franrodr10.entrenos.motor.cuidar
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
    /** Lo que andaba cuando se calculó el plan. Nulo hasta tener una semana de datos. */
    val pasosNormal: Int? = null,
    val usarPasos: Boolean = false,
    /** Si ya se le ha ofrecido contar los pasos y ha dicho que no. */
    val pasosNo: Boolean = false,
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
                pasosNormal = v["pasosNormal"]?.toIntOrNull(),
                usarPasos = v["usarPasos"] == "si",
                pasosNo = v["usarPasos"] == "no",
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

/** Lo que toca comer un día, sin lo que se suma al andar. Es lo mismo que ve la pantalla y con lo que se hace el menú. */
fun diaComida(fecha: LocalDate, hoy: LocalDate, plan: PlanDieta, planificadas: List<FilaPlanificada>, hechas: List<FilaHecha>, cenas: List<FilaCena>): DiaComida {
    val dia = fecha.toString()
    val suyas = planificadas.filter { it.fecha == dia && (fecha >= hoy || it.hecha) }; val otras = hechas.filter { it.fecha == dia }
    val entreno = suyas.isNotEmpty() || otras.isNotEmpty()
    val base = if (entreno) plan.entreno else plan.descanso
    val manos = if (cenas.any { fecha in it.dias }) base.copy(carbohidrato = (base.carbohidrato - 1).coerceAtLeast(2)) else base
    val primera = (suyas.map { it.hora } + otras.mapNotNull { it.hora }).minOrNull()?.let(LocalTime::parse)
    return DiaComida(manos, if (entreno) DiaComida.previa(primera ?: LocalTime.of(19, 0)) else null, cenas.any { it.fecha == dia })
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
            val r = base.withTransaction { bloque().also { revisar(); ponerMenus() } }
            cuenta++
            alCambiar()
            r
        }
    }

    // Deshacer

    private var cuenta = 0L
    /** Cómo estaba todo antes del último cambio hecho con un botón, y cuántos cambios iban. */
    private var antes: Pair<Long, String>? = null

    /** Un cambio que se puede deshacer mientras no se toque nada más. */
    private suspend fun cambiarConVuelta(bloque: suspend () -> Unit) {
        var foto = ""
        cambiar { foto = Volcado.leer(base.openHelper.writableDatabase, APP, Base.TABLAS); bloque() }
        antes = cuenta to foto
    }

    /** Falso si ya ha cambiado algo más y no se puede volver atrás sin perderlo. */
    suspend fun deshacer(): Boolean {
        val (marca, foto) = antes ?: return false
        antes = null
        if (marca != cuenta) return false
        cambiar { Volcado.escribir(base.openHelper.writableDatabase, APP, Base.TABLAS, foto) }
        return true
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

    /** La pierna de la víspera de BJJ: se pasa a otro día o, si [dia] es nulo, se queda en torso. */
    suspend fun arreglarPierna(id: Long, dia: LocalDate?) = cambiarConVuelta {
        consultas.planificada(id)?.let { tocar(it.fecha); consultas.guardar(if (dia == null) it.copy(foco = Foco.TORSO.name) else it.copy(fecha = dia.toString(), avisada = false)) }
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

    // Menú

    private suspend fun catalogo(): Catalogo { val platos = consultas.platos(); return Catalogo.con(consultas.alimentos().mapNotNull { it.motor() }) { c -> platos.map { it.motor(c) } } }

    private fun fila(fecha: LocalDate, m: Momento, p: Plato, elegido: Boolean, dia: DiaComida) = FilaMenu(fecha.toString(), m.name, p.id, p.nombre, Catalogo.escribirIngredientes(p.ingredientes), elegido, dia.firma)

    private suspend fun diaComida(fecha: LocalDate): DiaComida? = consultas.dietas().vigente(fecha)?.let { diaComida(fecha, hoy(), it, consultas.planificadas(), consultas.hechas(), consultas.cenas()) }

    /**
     * Deja listo el menú de hoy y de los seis días que vienen. Lo que ya está puesto no se toca, salvo que haya cambiado lo que toca ese día:
     * entonces se ajustan las cantidades de los mismos platos, y solo si no hay manera se cambia alguno de los que no ha elegido Fran.
     */
    private suspend fun ponerMenus() {
        val hoy = hoy(); val dietas = consultas.dietas(); if (dietas.vigente(hoy) == null) return
        val planificadas = consultas.planificadas(); val hechas = consultas.hechas(); val cenas = consultas.cenas()
        val filas = consultas.menus(hoy.minusDays(REPETIR).toString()).groupBy { LocalDate.parse(it.fecha) }
        val faltan = (0L until DIAS_MENU).map(hoy::plusDays).mapNotNull { f ->
            val dia = diaComida(f, hoy, dietas.vigente(f) ?: return@mapNotNull null, planificadas, hechas, cenas)
            (f to dia).takeIf { filas[f].orEmpty().let { x -> x.size != dia.momentos.size || x.any { it.firma != dia.firma } } }
        }
        if (faltan.isEmpty()) return
        val c = catalogo(); val favoritos = consultas.favoritos().map { it.plato }.toSet()
        val historia = filas.mapValues { (_, x) -> x.associate { Momento.valueOf(it.momento) to it.motor(c) } }.toMutableMap()
        for ((f, dia) in faltan) {
            val suyas = filas[f].orEmpty().filter { Momento.valueOf(it.momento) in dia.momentos }; val elegidos = suyas.filter { it.elegido }.map { Momento.valueOf(it.momento) }.toSet()
            val platos = suyas.associate { x -> Momento.valueOf(x.momento) to (c.plato(x.plato) ?: x.motor(c)) }.filterValues { it.ingredientes.isNotEmpty() }
            val mismos = platos.takeIf { it.keys == dia.momentos.toSet() }?.let { Menu.cuadrar(dia, it) }?.takeIf { Menu.desvio(it.values.fold(Cuenta()) { a, p -> a + p.cuenta }, Menu.reparto(dia).values.fold(Cuenta(), Cuenta::plus)) <= VALE }
            val menu = mismos ?: Menu.proponer(dia, f, c, favoritos, Menu.Historia(historia - f), platos.filterKeys { it in elegidos })
            historia[f] = menu
            consultas.borrarMenu(f.toString()); consultas.guardarMenu(menu.map { (m, p) -> fila(f, m, p, m in elegidos, dia) })
        }
        consultas.borrarMenusViejos(hoy.minusDays(60).toString())
    }

    /** Cambia una comida por otro plato, con las cantidades que dejan el día cuadrado. Las demás no se mueven. */
    suspend fun cambiarComida(fecha: LocalDate, momento: Momento, plato: String) = cambiarConVuelta {
        val c = catalogo(); val nuevo = c.plato(plato) ?: return@cambiarConVuelta; val dia = diaComida(fecha) ?: return@cambiarConVuelta
        val actual = consultas.menus(fecha.toString()).filter { it.fecha == fecha.toString() }.associate { Momento.valueOf(it.momento) to it.motor(c) }
        consultas.guardarMenu(listOf(fila(fecha, momento, Menu.cambiar(dia, actual, momento, nuevo), true, dia)))
    }

    /** Otros platos para ese día, distintos de los que hay. */
    suspend fun otroMenu(fecha: LocalDate) = cambiarConVuelta {
        val c = catalogo(); val dia = diaComida(fecha) ?: return@cambiarConVuelta
        val filas = consultas.menus(hoy().minusDays(REPETIR).toString()).groupBy { LocalDate.parse(it.fecha) }
        val historia = (filas - fecha).mapValues { (_, x) -> x.associate { Momento.valueOf(it.momento) to it.motor(c) } }
        val menu = Menu.proponer(dia, fecha, c, consultas.favoritos().map { it.plato }.toSet(), Menu.Historia(historia), vuelta = (1..100_000).random(), evitar = filas[fecha].orEmpty().map { it.plato }.toSet())
        consultas.borrarMenu(fecha.toString()); consultas.guardarMenu(menu.map { (m, p) -> fila(fecha, m, p, false, dia) })
    }

    suspend fun favorito(plato: String, si: Boolean) = cambiar { if (si) consultas.guardar(FilaFavorito(plato)) else consultas.borrarFavorito(plato) }
    suspend fun guardarPlato(p: FilaPlato) = cambiar { consultas.guardar(p); Unit }
    suspend fun borrarPlato(p: FilaPlato) = cambiar { consultas.borrarPlato(p.id); consultas.borrarFavorito(p.clave) }
    suspend fun guardarAlimento(a: FilaAlimento) = cambiar { consultas.guardar(a) }

    /** Devuelve los platos de Fran que lo llevan; si hay alguno, no se borra. */
    suspend fun borrarAlimento(a: FilaAlimento): List<String> = cambiar {
        consultas.platos().filter { p -> p.ingredientes.split(",").any { it.substringBefore(":") == a.clave } }.map { it.nombre }.also { if (it.isEmpty()) consultas.borrarAlimento(a.id) }
    }

    suspend fun cambiarMeta(meta: Double) = cambiar {
        val diarios = consultas.diarios().map { it.motor() }
        val peso = Calculos.mediaPeso(diarios, hoy()) ?: diarios.firstOrNull { it.peso != null }?.peso ?: return@cambiar
        val fase = PlanDieta.faseInicial(peso, meta)
        poner("meta", meta.toString()); poner("fase", fase.name); poner("pasosExtra", "0")
        // El plan nuevo ya cuenta con lo que anda ahora.
        Pasos.normal(andado(), hoy())?.let { poner("pasosNormal", it.toString()) }
        consultas.borrarDietasFuturas(hoy().toString())
        consultas.anadir(FilaDieta.de(PlanDieta.calcular(peso, meta, fase), hoy()))
    }

    suspend fun ponerUmbral(clave: String, valor: String) = cambiar { poner("umbral.$clave", valor) }
    suspend fun ponerAvisoEntreno(si: Boolean) = cambiar { poner("avisoEntreno", if (si) "si" else "no") }
    suspend fun ponerAvisoDiario(hora: LocalTime?) = cambiar { poner("avisoDiario", hora?.toString().orEmpty()) }

    // Pasos

    private suspend fun andado(): Map<LocalDate, Int> = consultas.pasos().associate { LocalDate.parse(it.fecha) to it.pasos }

    /** Guarda lo que ha leído y, la primera vez que hay una semana entera, lo toma como lo normal. */
    suspend fun guardarPasos(nuevos: Map<LocalDate, Podometro.Lectura>) {
        val tenia = consultas.pasos().associateBy { it.fecha }; val distintos = nuevos.map { (d, l) -> FilaPaso(d.toString(), l.pasos, l.fuente) }.filter { tenia[it.fecha] != it }
        if (!preferencias().usarPasos || distintos.isEmpty() && preferencias().pasosNormal != null) return
        cambiar {
            consultas.guardarPasos(distintos)
            if (preferencias().pasosNormal == null) Pasos.normal(andado(), hoy())?.let { poner("pasosNormal", it.toString()) }
        }
    }

    suspend fun usarPasos(si: Boolean) = cambiar {
        poner("usarPasos", if (si) "si" else "no")
        if (!si) { consultas.borrarPasos(); consultas.borrarAjuste("pasosNormal") }
    }

    /** El último día con pasos guardados: desde ahí se vuelve a leer, para que no quede ninguno en blanco. */
    suspend fun ultimoDiaConPasos(): LocalDate? = consultas.pasos().firstOrNull()?.let { LocalDate.parse(it.fecha) }

    suspend fun ponerObjetivoPasos(n: Int) = cambiar { preferencias().pasosNormal?.let { poner("pasosExtra", (n - it).toString()) } }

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
            umbrales = p.umbrales, andado = Andado(if (p.usarPasos) andado() else emptyMap(), p.pasosNormal.takeIf { p.usarPasos }, p.pasosExtra),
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
    suspend fun responder(p: FilaPropuesta, respuesta: Respuesta) = cambiarConVuelta {
        consultas.guardar(p.copy(respuesta = respuesta.name, decidida = hoy().toString()))
        if (respuesta == Respuesta.ACEPTADA) aplicar(Cambio.leer(p.cambio))
    }

    private suspend fun aplicar(c: Cambio) {
        val plan = consultas.dietas().vigente(hoy())
        when (c) {
            is Cambio.Pasos -> poner("pasosExtra", (preferencias().pasosExtra + c.mas).toString())
            Cambio.Seguir -> Unit
            is Cambio.Carbohidrato -> plan?.let { consultas.borrarDietasFuturas(hoy().toString()); consultas.anadir(FilaDieta.de(it.con(c.entreno, c.descanso), hoy())) }
            Cambio.Mantenimiento -> plan?.let {
                poner("fase", Fase.MANTENIMIENTO.name)
                consultas.anadir(FilaDieta.de(it.con(1, 1), hoy()))
                consultas.anadir(FilaDieta.de(it.con(2, 2), hoy().plusWeeks(1)))
            }
            is Cambio.Suavizar -> consultas.planificada(c.sesion)?.let { tocar(it.fecha); consultas.guardar(it.copy(suave = true)) }
            is Cambio.Quitar -> consultas.planificada(c.sesion)?.let { tocar(it.fecha); consultas.borrarPlanificada(it.id) }
            is Cambio.AnadirBjj -> { tocar(c.fecha.toString()); consultas.guardar(FilaPlanificada(0, c.fecha.toString(), Reglas.HORA_BJJ_TARDE.toString(), Tipo.BJJ.name, 60, null)) }
            is Cambio.Evitar -> cuidarZona(c.zona)
            is Cambio.Consultar -> cuidarZona(c.zona)
        }
    }

    private suspend fun cuidarZona(zona: String) = cuidar(zona, consultas.planificadas().map { it.motor() }, hoy()).forEach { (s, queda) ->
        consultas.planificada(s.id)?.let { fila ->
            tocar(fila.fecha)
            if (queda == null) consultas.borrarPlanificada(fila.id) else consultas.guardar(fila.copy(foco = queda.foco?.name, suave = queda.suave))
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
        const val DIAS_MENU = 7L
        /** Los días que se miran atrás para no repetir plato. */
        const val REPETIR = 6L
        /** Lo que puede bailar un día entero sin cambiar de platos: algo más de media porción. */
        const val VALE = 0.7
    }
}
