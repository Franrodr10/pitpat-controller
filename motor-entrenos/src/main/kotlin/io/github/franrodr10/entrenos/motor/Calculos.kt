package io.github.franrodr10.entrenos.motor

import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

object Calculos {
    const val PESAJES_MINIMOS = 3

    /** Media de los siete días que acaban en [hasta]; nula si hay menos de tres pesajes. */
    fun mediaPeso(diarios: List<Diario>, hasta: LocalDate): Double? =
        diarios.filter { it.fecha > hasta.minusDays(7) && it.fecha <= hasta }.mapNotNull { it.peso }.takeIf { it.size >= PESAJES_MINIMOS }?.average()

    /** Kilos que baja por semana, mirando [semanas] atrás. Negativo si sube; nulo si faltan pesajes. */
    fun bajadaSemanal(diarios: List<Diario>, hoy: LocalDate, semanas: Int): Double? {
        val ahora = mediaPeso(diarios, hoy) ?: return null
        val antes = mediaPeso(diarios, hoy.minusWeeks(semanas.toLong())) ?: return null
        return (antes - ahora) / semanas
    }

    /** El gasto diario que explica la bajada real de las tres últimas semanas, si se ha comido lo previsto. */
    fun gastoReal(diarios: List<Diario>, hoy: LocalDate, mediaComida: Int): Int? =
        bajadaSemanal(diarios, hoy, 3)?.let { PlanDieta.redondear(mediaComida + it * 7700 / 7, 10) }

    fun cargaSemana(hechas: List<Hecha>, lunes: LocalDate): Int = hechas.filter { it.fecha >= lunes && it.fecha < lunes.plusWeeks(1) }.sumOf { it.carga }

    /** Media de las cuatro semanas anteriores; nula mientras no haya cuatro completas desde el primer entreno registrado. */
    fun cargaHabitual(hechas: List<Hecha>, lunes: LocalDate): Int? {
        val primera = hechas.minOfOrNull { it.fecha } ?: return null
        if (primera > lunes.minusWeeks(4).plusDays(6)) return null
        return (1L..4L).map { cargaSemana(hechas, lunes.minusWeeks(it)) }.average().roundToInt()
    }

    /** Lo que suele apretar en cada tipo: la media de sus cinco últimas sesiones. */
    fun intensidadEsperada(hechas: List<Hecha>, sesion: Planificada): Int =
        if (sesion.suave) SUAVE else hechas.filter { it.tipo == sesion.tipo }.sortedBy { it.fecha }.takeLast(5).map { it.intensidad }
            .takeIf { it.isNotEmpty() }?.average()?.roundToInt() ?: sesion.tipo.intensidadHabitual

    fun cargaEsperada(hechas: List<Hecha>, sesion: Planificada): Int = sesion.minutos * intensidadEsperada(hechas, sesion)

    /** Lo ya hecho esta semana más lo que queda por hacer desde [hoy]. */
    fun cargaPrevista(hechas: List<Hecha>, planificadas: List<Planificada>, lunes: LocalDate, hoy: LocalDate): Int =
        cargaSemana(hechas, lunes) + pendientes(planificadas, lunes, hoy).sumOf { cargaEsperada(hechas, it) }

    fun pendientes(planificadas: List<Planificada>, lunes: LocalDate, hoy: LocalDate): List<Planificada> =
        planificadas.filter { !it.hecha && it.fecha >= maxOf(lunes, hoy) && it.fecha < lunes.plusWeeks(1) }

    /** Pierna planificada justo antes de un día con BJJ. Si es suave, no estorba. */
    fun piernaAntesDeBjj(planificadas: List<Planificada>): List<Planificada> = planificadas.filter { p ->
        p.tipo == Tipo.GIMNASIO && p.foco == Foco.PIERNA && !p.hecha && !p.suave && planificadas.any { it.tipo == Tipo.BJJ && it.fecha == p.fecha.plusDays(1) }
    }

    val TARDE: LocalTime = LocalTime.of(20, 45)

    /** Horas de sueño tras un BJJ de noche y el resto de noches. Nulo hasta que hay dos noches de cada. */
    fun suenoTrasBjjTarde(hechas: List<Hecha>, diarios: List<Diario>): Pair<Double, Double>? {
        val tarde = hechas.filter { it.tipo == Tipo.BJJ && it.hora != null && it.hora >= TARDE }.map { it.fecha.plusDays(1) }.toSet()
        val (tras, resto) = diarios.filter { it.sueno != null }.partition { it.fecha in tarde }
        if (tras.size < 2 || resto.size < 2) return null
        return tras.mapNotNull { it.sueno }.average() to resto.mapNotNull { it.sueno }.average()
    }

    const val SUAVE = 4
}
