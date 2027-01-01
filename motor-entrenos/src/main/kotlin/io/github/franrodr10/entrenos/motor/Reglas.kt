package io.github.franrodr10.entrenos.motor

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import kotlin.math.abs

enum class Regla(val titulo: String, val explicacion: String, val dieta: Boolean = false) {
    MOLESTIA("Molestia repetida", "La misma zona duele en tres registros seguidos o cercanos."),
    DESCANSO("Mal descanso", "Tres noches cortas y mucho cansancio."),
    SOBRECARGA("Sobrecarga", "La semana pesa bastante más que tus cuatro anteriores. No predice lesiones: solo compara contigo."),
    BAJO_PESO("Peso por debajo de la meta", "La media está por debajo del mínimo.", dieta = true),
    RAPIDO("Bajas demasiado rápido", "Bajar muy deprisa se lleva músculo por delante.", dieta = true),
    META("Meta alcanzada", "Dos semanas dentro de tu franja: toca comer para mantenerse.", dieta = true),
    FRANJA("Fuera de tu franja", "En mantenimiento, dos semanas por encima o por debajo de la franja.", dieta = true),
    ESTANCADO("Peso estancado", "Tres semanas casi sin bajar y todavía por encima de la franja.", dieta = true),
    HUECO_BJJ("Hueco para BJJ", "Hay sitio en la semana y duermes bien. Solo se ofrece."),
}

/** Umbrales de partida. Todos se editan en Ajustes. */
data class Umbrales(
    val estancado: Double = 0.1,
    val rapido: Double = 0.5,
    val margen: Double = 1.0,
    val sobrecarga: Int = 30,
    val suenoCorto: Double = 6.5,
    val cansancio: Int = 7,
    val molestia: Int = 5,
    val suenoBueno: Double = 7.0,
)

/** Lo que cambia si Fran acepta. */
sealed interface Cambio {
    /** Pasos de más al día sobre los de ahora; negativo es andar menos. */
    data class Pasos(val mas: Int) : Cambio
    /** No tocar nada y volver a mirarlo en dos semanas. */
    data object Seguir : Cambio
    data class Carbohidrato(val entreno: Int, val descanso: Int) : Cambio
    /** Una mano más cada día ahora y otra dentro de una semana. */
    data object Mantenimiento : Cambio
    data class Suavizar(val sesion: Long) : Cambio
    data class Quitar(val sesion: Long) : Cambio
    data class Evitar(val zona: String) : Cambio
    data class Consultar(val zona: String) : Cambio
    data class AnadirBjj(val fecha: LocalDate) : Cambio

    /** Para guardarlo en la base de datos. */
    fun codificar(): String = when (this) {
        is Pasos -> "PASOS|$mas"
        Seguir -> "SEGUIR"
        is Carbohidrato -> "CARBO|$entreno|$descanso"
        Mantenimiento -> "MANTENIMIENTO"
        is Suavizar -> "SUAVIZAR|$sesion"
        is Quitar -> "QUITAR|$sesion"
        is Evitar -> "EVITAR|$zona"
        is Consultar -> "CONSULTAR|$zona"
        is AnadirBjj -> "BJJ|$fecha"
    }

    companion object {
        fun leer(texto: String): Cambio = texto.split("|").let { p ->
            when (p[0]) {
                "PASOS" -> Pasos(p[1].toInt())
                "SEGUIR" -> Seguir
                "CARBO" -> Carbohidrato(p[1].toInt(), p[2].toInt())
                "MANTENIMIENTO" -> Mantenimiento
                "SUAVIZAR" -> Suavizar(p[1].toLong())
                "QUITAR" -> Quitar(p[1].toLong())
                "EVITAR" -> Evitar(p[1])
                "CONSULTAR" -> Consultar(p[1])
                "BJJ" -> AnadirBjj(LocalDate.parse(p[1]))
                else -> throw IllegalArgumentException(texto)
            }
        }
    }
}

data class Propuesta(val regla: Regla, val texto: String, val motivo: String, val cambio: Cambio)

enum class Respuesta(val texto: String) { ACEPTADA("Aceptada"), RECHAZADA("Rechazada"), POSPUESTA("Pospuesta") }
data class Decision(val regla: Regla, val cambio: Cambio, val fecha: LocalDate, val respuesta: Respuesta)

data class Estado(
    val hoy: LocalDate,
    val meta: Double,
    val fase: Fase,
    val plan: PlanDieta,
    val diasEntreno: Int,
    val diarios: List<Diario> = emptyList(),
    val hechas: List<Hecha> = emptyList(),
    val planificadas: List<Planificada> = emptyList(),
    val dolores: List<Dolor> = emptyList(),
    val decisiones: List<Decision> = emptyList(),
    val umbrales: Umbrales = Umbrales(),
    val andado: Andado = Andado(),
)

/** Mira los datos y devuelve las propuestas que tocan hoy, de más a menos importante. No cambia nada por su cuenta. */
object Reglas {
    const val DIAS_CALLADA = 14L
    private const val DIAS_POSPUESTA = 2L
    private const val PESO_MINIMO_BAJO_META = 2.0
    /** De los últimos catorce días, cuántos a medias o libres hacen mirar primero ahí. */
    private const val DIAS_FUERA = 5

    fun evaluar(e: Estado): List<Propuesta> {
        val sesiones = listOfNotNull(molestia(e), descanso(e), sobrecarga(e)).distinctBy { it.cambio }
        val dieta = listOfNotNull(bajoPeso(e), rapido(e), meta(e), franja(e), estancado(e)).filter { puede(e, it.regla) }.take(1)
            .takeIf { dietaLibre(e) }.orEmpty()
        // No se ofrece más BJJ el mismo día en que se propone aflojar.
        val hueco = if (sesiones.isEmpty()) listOfNotNull(huecoBjj(e)) else emptyList()
        return (sesiones + dieta + hueco).filter { puede(e, it.regla) }
    }

    /** Rechazar una regla la calla dos semanas; posponerla, dos días. */
    private fun puede(e: Estado, regla: Regla): Boolean {
        val ultima = e.decisiones.filter { it.regla == regla }.maxByOrNull { it.fecha } ?: return true
        val dias = when (ultima.respuesta) { Respuesta.RECHAZADA -> DIAS_CALLADA; Respuesta.POSPUESTA -> DIAS_POSPUESTA; Respuesta.ACEPTADA -> return true }
        return e.hoy >= ultima.fecha.plusDays(dias)
    }

    /** Como mucho una propuesta de dieta decidida cada catorce días. */
    private fun dietaLibre(e: Estado) = e.decisiones.none { it.regla.dieta && it.respuesta != Respuesta.POSPUESTA && e.hoy < it.fecha.plusDays(DIAS_CALLADA) }

    private fun aceptadas(e: Estado, regla: Regla) = e.decisiones.filter { it.regla == regla && it.respuesta == Respuesta.ACEPTADA }

    /** Solo si no deja la media por debajo del mínimo. */
    private fun menosComida(e: Estado, entreno: Int, descanso: Int): Cambio? =
        Cambio.Carbohidrato(entreno, descanso).takeIf { e.plan.con(entreno, descanso).let { it.media(e.diasEntreno) >= it.mediaMinima && it.carboDescanso >= 2 } }

    /** Sin pasos que mirar, solo se propone una vez y a ciegas, al estancarse. */
    private fun puedeAndarMas(e: Estado, regla: Regla) = e.andado.objetivo?.let { it + Pasos.TRAMO <= Pasos.TOPE }
        ?: (regla == Regla.ESTANCADO && e.decisiones.none { it.cambio is Cambio.Pasos && it.respuesta != Respuesta.POSPUESTA })

    private fun textoPasos(e: Estado, mas: Int): String {
        val objetivo = e.andado.objetivo
        return if (objetivo == null) "Andar unos ${m(kotlin.math.abs(mas))} pasos ${if (mas > 0) "más" else "menos"} al día, sin tocar la comida."
        else "${if (mas > 0) "Subir" else "Bajar"} tu objetivo de ${m(objetivo)} a ${m(objetivo + mas)} pasos al día, sin tocar la comida."
    }

    /** Lo que de verdad ha andado la última semana, si se aleja de su objetivo. */
    private fun notaPasos(e: Estado): String {
        val real = Pasos.semana(e.andado.dias, e.hoy) ?: return ""
        return " Esta semana andas ${m(real)} pasos al día de media."
    }

    /** Hay que gastar más o comer menos: primero andar; si no se puede o ya se intentó, la comida. */
    private fun apretar(e: Estado, regla: Regla, motivo: String): Propuesta? {
        val objetivo = e.andado.objetivo; val real = Pasos.semana(e.andado.dias, e.hoy)
        val ultima = e.decisiones.filter { it.regla == regla && it.respuesta != Respuesta.POSPUESTA }.maxByOrNull { it.fecha }
        val noLlega = objetivo != null && real != null && e.andado.extra > 0 && real < objetivo - 1000
        // Subió el objetivo pero no lo anda: no tiene sentido subirlo más, ni quitar comida sin haberlo probado.
        if (noLlega && ultima?.cambio is Cambio.Pasos && ultima.respuesta == Respuesta.ACEPTADA)
            return Propuesta(regla, "Dos semanas más, llegando esta vez a ${m(objetivo!!)} pasos al día.", "$motivo Andas ${m(real!!)}, por debajo de tu objetivo.", Cambio.Seguir)
        val noQuiere = ultima?.cambio is Cambio.Pasos && ultima.respuesta == Respuesta.RECHAZADA
        if (!noLlega && !noQuiere && puedeAndarMas(e, regla)) return Propuesta(regla, textoPasos(e, Pasos.TRAMO), motivo + notaPasos(e), Cambio.Pasos(Pasos.TRAMO))
        return menosComida(e, 0, -1)?.let { Propuesta(regla, "Una mano menos de carbohidrato los días de descanso.", motivo + notaPasos(e), it) }
    }

    /** Al revés: si anda de más porque lo aceptó, se afloja por ahí; si no, se come más. */
    private fun aflojar(e: Estado, regla: Regla, motivo: String): Propuesta =
        if (e.andado.objetivo != null && e.andado.extra >= Pasos.TRAMO) Propuesta(regla, textoPasos(e, -Pasos.TRAMO), motivo + notaPasos(e), Cambio.Pasos(-Pasos.TRAMO))
        else Propuesta(regla, "Una mano más de carbohidrato los días de entreno.", motivo + notaPasos(e), Cambio.Carbohidrato(1, 0))

    private fun bajoPeso(e: Estado): Propuesta? {
        val media = Calculos.mediaPeso(e.diarios, e.hoy) ?: return null
        if (media >= e.meta - PESO_MINIMO_BAJO_META) return null
        return Propuesta(Regla.BAJO_PESO, "Comer una mano más de carbohidrato cada día.", "Tu media de 7 días es ${kg(media)}, más de ${n(PESO_MINIMO_BAJO_META, 0)} kg por debajo de tu meta.", Cambio.Carbohidrato(1, 1))
    }

    private fun rapido(e: Estado): Propuesta? {
        val bajada = Calculos.bajadaSemanal(e.diarios, e.hoy, 2) ?: return null
        if (bajada <= e.umbrales.rapido) return null
        return aflojar(e, Regla.RAPIDO, "En las dos últimas semanas has bajado ${n(bajada, 2)} kg por semana; el tope es ${n(e.umbrales.rapido, 2)}.")
    }

    private fun meta(e: Estado): Propuesta? {
        if (e.fase != Fase.BAJADA) return null
        val medias = listOf(0L, 7L).map { Calculos.mediaPeso(e.diarios, e.hoy.minusDays(it)) ?: return null }
        if (medias.any { abs(it - e.meta) > e.umbrales.margen }) return null
        return Propuesta(Regla.META, "Pasar a mantenimiento: una mano más de carbohidrato cada día esta semana y otra a partir de la siguiente.", "Tus dos últimas medias semanales son ${kg(medias[1])} y ${kg(medias[0])}: estás en tu meta.", Cambio.Mantenimiento)
    }

    private fun franja(e: Estado): Propuesta? {
        if (e.fase != Fase.MANTENIMIENTO) return null
        val medias = listOf(0L, 7L).map { Calculos.mediaPeso(e.diarios, e.hoy.minusDays(it)) ?: return null }
        val motivo = "Tus dos últimas medias semanales son ${kg(medias[1])} y ${kg(medias[0])}; tu franja va de ${n(e.meta - e.umbrales.margen, 0)} a ${n(e.meta + e.umbrales.margen, 0)} kg."
        return when {
            medias.all { it > e.meta + e.umbrales.margen } -> apretar(e, Regla.FRANJA, motivo)
            medias.all { it < e.meta - e.umbrales.margen } -> aflojar(e, Regla.FRANJA, motivo)
            else -> null
        }
    }

    private fun estancado(e: Estado): Propuesta? {
        if (e.fase != Fase.BAJADA) return null
        val media = Calculos.mediaPeso(e.diarios, e.hoy) ?: return null
        val bajada = Calculos.bajadaSemanal(e.diarios, e.hoy, 3) ?: return null
        if (bajada >= e.umbrales.estancado || media <= e.meta + e.umbrales.margen) return null
        val motivo = if (bajada < -0.05) "En tres semanas has subido ${n(-bajada, 2)} kg por semana. Tu media es ${kg(media)}."
            else if (bajada < 0.005) "En tres semanas no has bajado. Tu media es ${kg(media)}."
            else "En tres semanas has bajado ${n(maxOf(bajada, 0.0), 2)} kg por semana. Tu media es ${kg(media)}."
        // Si se ha salido del plan a menudo, lo primero es eso: no tiene sentido cambiar un plan que no se ha probado.
        val fuera = e.diarios.count { it.fueraDePlan && it.fecha > e.hoy.minusDays(14) && it.fecha <= e.hoy }
        val yaSeguido = e.decisiones.any { it.cambio == Cambio.Seguir && it.respuesta != Respuesta.POSPUESTA && it.fecha > e.hoy.minusDays(28) }
        if (fuera >= DIAS_FUERA && !yaSeguido) return Propuesta(Regla.ESTANCADO, "Seguir el plan dos semanas más, tal cual, antes de tocar nada.", "$motivo En las dos últimas has apuntado $fuera días a medias o libres: puede venir de ahí.", Cambio.Seguir)
        return apretar(e, Regla.ESTANCADO, motivo)
    }

    private fun sobrecarga(e: Estado): Propuesta? {
        val lunes = e.hoy.lunes()
        val habitual = Calculos.cargaHabitual(e.hechas, lunes)?.takeIf { it > 0 } ?: return null
        val tope = habitual * (100 + e.umbrales.sobrecarga) / 100
        val prevista = Calculos.cargaPrevista(e.hechas, e.planificadas, lunes, e.hoy)
        if (prevista <= tope) return null
        val motivo = "Esta semana sumaría ${m(prevista)} de carga; tu media de las cuatro anteriores es ${m(habitual)} (${(prevista - habitual) * 100 / habitual} % más)."
        val quedan = Calculos.pendientes(e.planificadas, lunes, e.hoy)
        val otras = quedan.filter { it.tipo != Tipo.BJJ }.sortedByDescending { Calculos.cargaEsperada(e.hechas, it) }
        // Primero aflojar lo que no es BJJ; si no basta, quitarlo. El BJJ, como mucho, se hace suave.
        otras.firstOrNull { !it.suave && prevista - Calculos.cargaEsperada(e.hechas, it) + Calculos.cargaEsperada(e.hechas, it.copy(suave = true)) <= tope }
            ?.let { return Propuesta(Regla.SOBRECARGA, "Hacer suave ${nombre(it)}.", motivo, Cambio.Suavizar(it.id)) }
        otras.firstOrNull()?.let { return Propuesta(Regla.SOBRECARGA, "Quitar ${nombre(it)} de esta semana.", motivo, Cambio.Quitar(it.id)) }
        return quedan.filter { it.tipo == Tipo.BJJ && !it.suave }.maxByOrNull { it.fecha }
            ?.let { Propuesta(Regla.SOBRECARGA, "Hacer suave ${nombre(it)}: técnica, sin rodar a tope.", motivo, Cambio.Suavizar(it.id)) }
    }

    private fun descanso(e: Estado): Propuesta? {
        val noches = e.diarios.filter { it.fecha > e.hoy.minusDays(4) && it.fecha <= e.hoy && it.sueno != null }.sortedBy { it.fecha }.takeLast(3)
        if (noches.size < 3) return null
        val media = noches.mapNotNull { it.sueno }.average()
        val cansancio = e.hechas.filter { it.fecha > e.hoy.minusDays(4) && it.fecha <= e.hoy }.maxByOrNull { it.fecha }?.cansancio ?: return null
        if (media >= e.umbrales.suenoCorto || cansancio < e.umbrales.cansancio) return null
        if (aceptadas(e, Regla.DESCANSO).any { it.fecha > e.hoy.minusDays(2) }) return null
        val sesion = e.planificadas.filter { !it.hecha && !it.suave && it.fecha >= e.hoy && it.fecha <= e.hoy.plusDays(1) }.minByOrNull { it.fecha.atTime(it.hora) } ?: return null
        val motivo = "Tus tres últimas noches dan ${n(media, 1)} h de media y marcaste $cansancio de cansancio en el último entreno."
        return if (sesion.tipo == Tipo.BJJ) Propuesta(Regla.DESCANSO, "Hacer suave ${nombre(sesion)}: técnica, sin rodar a tope.", motivo, Cambio.Suavizar(sesion.id))
        else Propuesta(Regla.DESCANSO, "Cambiar ${nombre(sesion)} por descanso.", motivo, Cambio.Quitar(sesion.id))
    }

    private fun molestia(e: Estado): Propuesta? {
        val fuertes = e.dolores.filter { it.intensidad >= e.umbrales.molestia && it.fecha > e.hoy.minusDays(28) && it.fecha <= e.hoy }.groupBy { it.zona }
            .mapValues { (_, d) -> d.distinctBy { it.fecha }.sortedBy { it.fecha } }.filterValues { it.size >= 3 && it.last().fecha > e.hoy.minusDays(7) }
        for ((zona, lista) in fuertes.entries.sortedByDescending { it.value.size }) {
            val largo = lista.last().fecha >= lista.first().fecha.plusDays(DIAS_CALLADA)
            val decidido = aceptadas(e, Regla.MOLESTIA).filter { it.fecha > e.hoy.minusDays(28) }
            val motivo = "${zona.replaceFirstChar { it.uppercase() }}: ${lista.size} registros de ${e.umbrales.molestia} o más desde el ${fecha(lista.first().fecha)}."
            if (largo) {
                if (decidido.none { it.cambio == Cambio.Consultar(zona) }) return Propuesta(Regla.MOLESTIA, "Lleva más de dos semanas: pide cita con un fisio o un médico. Mientras tanto, ${resumenCuidar(zona, e.planificadas, e.hoy).replaceFirstChar { it.lowercase() }}", motivo, Cambio.Consultar(zona))
            } else if (lista.filter { it.fecha > e.hoy.minusDays(14) }.size >= 3 && decidido.none { it.cambio == Cambio.Evitar(zona) && it.fecha > e.hoy.minusDays(14) }) {
                return Propuesta(Regla.MOLESTIA, resumenCuidar(zona, e.planificadas, e.hoy), motivo, Cambio.Evitar(zona))
            }
        }
        return null
    }

    val HORA_BJJ_TARDE: LocalTime = LocalTime.of(21, 0)

    private fun huecoBjj(e: Estado): Propuesta? {
        val lunes = e.hoy.lunes()
        if (e.decisiones.any { it.regla == Regla.HUECO_BJJ && it.fecha >= lunes && it.respuesta != Respuesta.POSPUESTA }) return null
        val habitual = Calculos.cargaHabitual(e.hechas, lunes)?.takeIf { it > 0 } ?: return null
        val noches = e.diarios.filter { it.fecha > e.hoy.minusDays(7) && it.fecha <= e.hoy }.mapNotNull { it.sueno }
        if (noches.size < 3 || noches.average() < e.umbrales.suenoBueno) return null
        val dia = listOf(lunes, lunes.with(DayOfWeek.WEDNESDAY)).firstOrNull { d -> d >= e.hoy && e.planificadas.none { it.fecha == d } && e.hechas.none { it.fecha == d } } ?: return null
        val nueva = Planificada(-1, dia, HORA_BJJ_TARDE, Tipo.BJJ, 60)
        val prevista = Calculos.cargaPrevista(e.hechas, e.planificadas + nueva, lunes, e.hoy)
        if (prevista > habitual * (100 + e.umbrales.sobrecarga) / 100) return null
        return Propuesta(Regla.HUECO_BJJ, "Añadir BJJ el ${DIAS[dia.dayOfWeek.value - 1]} de 21:00 a 22:00.", "Duermes ${n(noches.average(), 1)} h de media y con esa clase la semana sumaría ${m(prevista)} de carga, dentro de lo normal para ti (${m(habitual)}).", Cambio.AnadirBjj(dia))
    }

    private val DIAS = listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")
    private val MESES = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre")
    private fun fecha(d: LocalDate) = "${d.dayOfMonth} de ${MESES[d.monthValue - 1]}"
    private fun nombre(s: Planificada) = "el ${s.tipo.texto.let { if (s.tipo == Tipo.BJJ) it else it.lowercase() }} del ${DIAS[s.fecha.dayOfWeek.value - 1]}"
    private fun n(v: Double, decimales: Int) = String.format(Locale.forLanguageTag("es-ES"), "%.${decimales}f", v)
    private fun m(v: Int) = v.toString().reversed().chunked(3).joinToString(".").reversed()
    private fun kg(v: Double) = n(v, 1) + " kg"
}
