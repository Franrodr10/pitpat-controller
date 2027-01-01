package io.github.franrodr10.entrenos.motor

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

enum class Tipo(val texto: String, val minutos: Int, val intensidadHabitual: Int) {
    BJJ("BJJ", 90, 7), BOXEO("Boxeo", 60, 7), GIMNASIO("Gimnasio", 60, 6)
}

enum class Foco(val texto: String) { TORSO("Torso"), PIERNA("Pierna"), COMPLETO("Completo") }

/** Una sesión de la semana tipo. */
data class SesionTipo(val dia: DayOfWeek, val hora: LocalTime, val tipo: Tipo, val minutos: Int = tipo.minutos, val foco: Foco? = null)

data class Planificada(
    val id: Long, val fecha: LocalDate, val hora: LocalTime, val tipo: Tipo, val minutos: Int, val foco: Foco? = null,
    /** Aceptada como sesión suave: técnica, sin apretar. */
    val suave: Boolean = false,
    val hecha: Boolean = false,
)

data class Hecha(val fecha: LocalDate, val tipo: Tipo, val minutos: Int, val intensidad: Int, val cansancio: Int, val hora: LocalTime? = null) {
    val carga: Int get() = minutos * intensidad
}

/** El registro de un día. [sueno] son las horas de la noche anterior; [fueraDePlan], si comió a medias o libre. */
data class Diario(val fecha: LocalDate, val peso: Double? = null, val sueno: Double? = null, val energia: Int? = null, val agujetas: Int? = null, val fueraDePlan: Boolean = false)

data class Dolor(val fecha: LocalDate, val zona: String, val intensidad: Int)

enum class Fase(val texto: String) { BAJADA("Bajada"), MANTENIMIENTO("Mantenimiento") }

fun LocalDate.lunes(): LocalDate = with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

/** Una semana de ejemplo para empezar; se cambia entera en la app. */
val SEMANA_INICIAL = listOf(
    SesionTipo(DayOfWeek.MONDAY, LocalTime.of(18, 30), Tipo.GIMNASIO, foco = Foco.TORSO),
    SesionTipo(DayOfWeek.MONDAY, LocalTime.of(19, 45), Tipo.BOXEO),
    SesionTipo(DayOfWeek.TUESDAY, LocalTime.of(19, 30), Tipo.BJJ),
    SesionTipo(DayOfWeek.THURSDAY, LocalTime.of(19, 30), Tipo.BJJ),
    SesionTipo(DayOfWeek.SATURDAY, LocalTime.of(11, 0), Tipo.GIMNASIO, foco = Foco.PIERNA),
)
