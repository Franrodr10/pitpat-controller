package io.github.franrodr10.entrenos.motor

import java.time.LocalDate
import kotlin.math.roundToInt

/** Lo que se sabe de cuánto anda Fran. [dias] son los totales de cada día; el de hoy va a medias. */
data class Andado(val dias: Map<LocalDate, Int> = emptyMap(), /** Lo que andaba cuando se calculó el plan: la comida ya cuenta con ello. */ val normal: Int? = null, /** Lo aceptado de más o de menos sobre lo normal. */ val extra: Int = 0) {
    val objetivo: Int? get() = normal?.let { (it + extra).coerceAtLeast(0) }
}

object Pasos {
    const val TRAMO = 1500
    /** Por encima de esto no se propone andar más: se mira la comida. */
    const val TOPE = 11_000
    private const val DIAS_NORMAL = 28L
    private const val DIAS_MINIMOS = 7
    /** Gasto neto de mil pasos por kilo: unos 0,73 km a 0,5 kcal por kilo y kilómetro. */
    private const val KCAL_POR_KILO = 0.365
    private const val MANOS_TOPE = 2

    /** Media de los últimos 28 días completos. Nula con menos de siete con datos. */
    fun normal(dias: Map<LocalDate, Int>, hoy: LocalDate): Int? = media(dias, hoy, DIAS_NORMAL, DIAS_MINIMOS)

    /** Media de la última semana, sin contar hoy. */
    fun semana(dias: Map<LocalDate, Int>, hoy: LocalDate): Int? = media(dias, hoy, 7, 5)

    /** Un día a cero es un día sin móvil o sin datos, no un día quieto. */
    private fun media(dias: Map<LocalDate, Int>, hoy: LocalDate, cuantos: Long, minimos: Int): Int? =
        dias.filter { (d, n) -> d < hoy && d >= hoy.minusDays(cuantos) && n > 0 }.values.takeIf { it.size >= minimos }?.average()?.let { (it / 100).roundToInt() * 100 }

    fun kcal(pasos: Int, peso: Double): Int = (pasos / 1000.0 * peso * KCAL_POR_KILO).roundToInt()

    /**
     * Lo que da de más el día: solo suma, y en manos enteras, hasta dos. Lo aceptado para gastar más no se devuelve,
     * por eso se compara con el objetivo y no con lo normal. Un día de pocos pasos no quita comida.
     */
    fun manosDeMas(pasos: Int, objetivo: Int, peso: Double): Int =
        if (pasos <= objetivo) 0 else (kcal(pasos - objetivo, peso) / PlanDieta.KCAL_MANO).coerceAtMost(MANOS_TOPE)
}
