package io.github.franrodr10.entrenos.motor

import java.time.LocalDate

/** Lo que se le puede hacer a una pierna puesta la víspera de BJJ: el día al que pasa, si lo hay. Dejarla en torso siempre vale. */
fun diaParaPierna(planificadas: List<Planificada>, pierna: Planificada, hoy: LocalDate): LocalDate? {
    val lunes = pierna.fecha.lunes()
    return (0L..6L).map(lunes::plusDays).filter { d ->
        d >= hoy && d != pierna.fecha && planificadas.none { it.fecha == d } && planificadas.none { it.tipo == Tipo.BJJ && it.fecha == d.plusDays(1) }
    }.minByOrNull { kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(pierna.fecha, it)) }
}

private val ARRIBA = setOf("cuello", "hombro", "codo", "muñeca o mano", "costillas")
private val ABAJO = setOf("cadera", "rodilla", "tobillo o pie")

/** Cómo queda cada sesión de las dos próximas semanas para no cargar [zona]. Nulo es quitarla. Solo salen las que cambian. */
fun cuidar(zona: String, planificadas: List<Planificada>, hoy: LocalDate): Map<Planificada, Planificada?> {
    val vispera = planificadas.filter { it.tipo == Tipo.BJJ }.map { it.fecha.minusDays(1) }.toSet()
    return planificadas.filter { !it.hecha && it.fecha >= hoy && it.fecha < hoy.plusDays(14) }.associateWith { s ->
        when (s.tipo) {
            Tipo.BJJ -> s.copy(suave = true)
            Tipo.BOXEO -> if (zona in ARRIBA) null else s.copy(suave = true)
            Tipo.GIMNASIO -> when {
                // Pierna en vez de torso, salvo que al día siguiente haya BJJ.
                zona in ARRIBA -> if (s.foco == Foco.PIERNA) s else if (s.fecha in vispera) s.copy(suave = true) else s.copy(foco = Foco.PIERNA)
                zona in ABAJO -> if (s.foco == Foco.TORSO) s else s.copy(foco = Foco.TORSO)
                else -> s.copy(suave = true)
            }
        }
    }.filter { (antes, despues) -> antes != despues }
}

/** Lo mismo, contado en una frase para decidir antes de tocar nada. */
fun resumenCuidar(zona: String, planificadas: List<Planificada>, hoy: LocalDate): String {
    val cambios = cuidar(zona, planificadas, hoy)
    val partes = listOfNotNull(
        "BJJ suave".takeIf { cambios.keys.any { it.tipo == Tipo.BJJ } },
        cambios.entries.filter { it.key.tipo == Tipo.BOXEO }.takeIf { it.isNotEmpty() }?.let { e -> if (e.all { it.value == null }) "sin boxeo" else "boxeo suave" },
        cambios.values.filter { it?.tipo == Tipo.GIMNASIO }.takeIf { it.isNotEmpty() }?.let { g ->
            when {
                g.any { it!!.foco == Foco.PIERNA && !it.suave } -> "pierna en vez de torso"
                zona in ABAJO -> "torso en vez de pierna"
                else -> "gimnasio suave"
            }
        },
    )
    if (partes.isEmpty()) return "Dejar descansar esa zona dos semanas."
    return "Dos semanas cuidándola: " + (if (partes.size == 1) partes[0] else partes.dropLast(1).joinToString(", ") + " y " + partes.last()) + "."
}
