package io.github.franrodr10.entrenos.motor

import java.time.LocalDate
import kotlin.math.roundToInt

/** Lo que toca comer un día, en manos: palmas de proteína, manos ahuecadas de carbohidrato, pulgares de grasa y puños de verdura. */
data class Manos(val proteina: Int, val carbohidrato: Int, val grasa: Int, val verdura: Int)

/**
 * El plan de comida. Se calcula con el peso y la meta, y lo único que se mueve después son los carbohidratos:
 * una mano son unas 175 kcal. La proteína no se toca, porque es la que protege el músculo.
 */
data class PlanDieta(
    val gasto: Int,
    val proteinaGramos: Int,
    val grasa: Int,
    val carboEntreno: Int,
    val carboDescanso: Int,
    val kcalEntreno: Int,
    val kcalDescanso: Int,
) {
    val entreno: Manos get() = Manos(palmas, carboEntreno, grasa, 3)
    val descanso: Manos get() = Manos(palmas, carboDescanso, grasa, 4)
    private val palmas get() = (proteinaGramos / GRAMOS_PALMA).roundToInt()

    /** Por debajo de esto la app no propone bajar nunca. */
    val mediaMinima: Int get() = maxOf(SUELO, redondear(gasto * 0.8, 50))

    fun media(diasEntreno: Int): Int = ((kcalEntreno * diasEntreno + kcalDescanso * (7 - diasEntreno)) / 7.0).roundToInt()

    fun con(entreno: Int = 0, descanso: Int = 0) = copy(
        carboEntreno = carboEntreno + entreno, carboDescanso = carboDescanso + descanso,
        kcalEntreno = kcalEntreno + entreno * KCAL_MANO, kcalDescanso = kcalDescanso + descanso * KCAL_MANO,
    )

    companion object {
        const val KCAL_MANO = 175
        private const val GRAMOS_PALMA = 34.0
        private const val GRAMOS_PULGAR = 14.0
        /** Gasto diario aproximado por kilo de alguien con trabajo de oficina que entrena cuatro días. El peso real lo corrige. */
        private const val KCAL_POR_KILO = 33.7
        private const val DEFICIT = 300
        /** Suelo fijo: ningún plan ni propuesta baja de esta media, aunque cambien el peso o la meta. */
        const val SUELO = 2300

        fun calcular(peso: Double, meta: Double, fase: Fase): PlanDieta {
            val gasto = redondear(peso * KCAL_POR_KILO, 50)
            val media = if (fase == Fase.BAJADA) maxOf(gasto - DEFICIT, SUELO + 50).coerceAtMost(gasto) else gasto
            val proteina = redondear(meta * 2.1, 5)
            val grasa = (peso * 0.85 / GRAMOS_PULGAR).roundToInt()
            fun manos(kcal: Int) = ((kcal - proteina * 4 - grasa * GRAMOS_PULGAR * 9) / KCAL_MANO).roundToInt().coerceAtLeast(2)
            val entreno = media + 150; val descanso = media - 200
            return PlanDieta(gasto, proteina, grasa, manos(entreno), manos(descanso), entreno, descanso)
        }

        fun faseInicial(peso: Double, meta: Double) = if (peso > meta + 1) Fase.BAJADA else Fase.MANTENIMIENTO

        internal fun redondear(valor: Double, paso: Int): Int = (valor / paso).roundToInt() * paso
    }
}

/** Una cena fuera: una mano menos en los dos días de descanso más cercanos, sin tocar los de entreno ni el de la cena. */
fun diasParaCompensar(cena: LocalDate, hoy: LocalDate, esEntreno: (LocalDate) -> Boolean): List<LocalDate> =
    (-3L..3L).map(cena::plusDays).filter { it != cena && it >= hoy && !esEntreno(it) }
        .sortedWith(compareBy({ kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(cena, it)) }, { it })).take(2).sorted()
