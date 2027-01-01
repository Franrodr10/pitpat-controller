package io.github.franrodr10.entrenos.motor

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Datos inventados. Cada regla tiene al menos un caso que la dispara y otro que no. */
class ReglasTest {
    private val hoy = LocalDate.of(2027, 3, 10) // miércoles
    private val lunes = hoy.lunes()
    private val meta = 90.0
    private val plan = PlanDieta.calcular(95.0, meta, Fase.BAJADA)

    /** Un pesaje al día durante cinco semanas: [peso] hoy y [bajada] kg por semana hacia atrás. */
    private fun pesos(peso: Double, bajada: Double, dias: Int = 36) = (0 until dias).map { Diario(hoy.minusDays(it.toLong()), peso = peso + bajada * it / 7) }
    private fun estado(diarios: List<Diario> = emptyList(), fase: Fase = Fase.BAJADA, hechas: List<Hecha> = emptyList(), planificadas: List<Planificada> = emptyList(),
        dolores: List<Dolor> = emptyList(), decisiones: List<Decision> = emptyList(), plan: PlanDieta = this.plan) =
        Estado(hoy, meta, fase, plan, 4, diarios, hechas, planificadas, dolores, decisiones)
    private fun propone(e: Estado, regla: Regla) = Reglas.evaluar(e).firstOrNull { it.regla == regla }
    private fun hace(d: Long) = hoy.minusDays(d)
    private fun decidida(regla: Regla, cambio: Cambio, hace: Long, r: Respuesta) = Decision(regla, cambio, hoy.minusDays(hace), r)
    private fun p(id: Long, fecha: LocalDate, tipo: Tipo, suave: Boolean = false, minutos: Int = tipo.minutos) = Planificada(id, fecha, LocalTime.of(19, 0), tipo, minutos, suave = suave)

    /** Cuatro semanas iguales: dos BJJ de 90 × 7 y un gimnasio de 60 × 6 = 1.620. */
    private val cuatroSemanas = (1L..4L).flatMap { s -> lunes.minusWeeks(s).let { l ->
        listOf(Hecha(l.plusDays(1), Tipo.BJJ, 90, 7, 5), Hecha(l.plusDays(3), Tipo.BJJ, 90, 7, 5), Hecha(l.plusDays(5), Tipo.GIMNASIO, 60, 6, 4)) } }

    // Dieta

    @Test fun `estancado propone primero andar mas`() {
        assertEquals(Cambio.Pasos(1500), propone(estado(pesos(94.0, 0.05)), Regla.ESTANCADO)?.cambio)
        assertEquals(Cambio.Pasos(1500), propone(estado(pesos(94.0, -0.3)), Regla.ESTANCADO)?.cambio, "subir también cuenta")
    }

    @Test fun `bajando a buen ritmo, cerca de la meta o sin pesajes no dice nada`() {
        assertEquals(emptyList(), Reglas.evaluar(estado(pesos(94.0, 0.27))))
        assertNull(propone(estado(pesos(90.9, 0.0)), Regla.ESTANCADO))
        assertEquals(emptyList(), Reglas.evaluar(estado(pesos(94.0, 0.0).filterIndexed { i, _ -> i % 7 < 2 })))
    }

    @Test fun `si andar mas no basto, a las dos semanas propone menos carbohidrato en descanso`() {
        val pasos = Cambio.Pasos(1500)
        assertNull(propone(estado(pesos(94.0, 0.0), decisiones = listOf(decidida(Regla.ESTANCADO, pasos, 13, Respuesta.ACEPTADA))), Regla.ESTANCADO))
        assertEquals(Cambio.Carbohidrato(0, -1), propone(estado(pesos(94.0, 0.0), decisiones = listOf(decidida(Regla.ESTANCADO, pasos, 14, Respuesta.ACEPTADA))), Regla.ESTANCADO)?.cambio)
        assertEquals(Cambio.Carbohidrato(0, -1), propone(estado(pesos(94.0, 0.0), decisiones = listOf(decidida(Regla.ESTANCADO, pasos, 14, Respuesta.RECHAZADA))), Regla.ESTANCADO)?.cambio)
    }

    @Test fun `nunca propone comer por debajo del minimo`() {
        var p = plan
        val pasos = decidida(Regla.ESTANCADO, Cambio.Pasos(1500), 30, Respuesta.ACEPTADA)
        repeat(20) {
            val c = propone(estado(pesos(94.0, 0.0), decisiones = listOf(pasos), plan = p), Regla.ESTANCADO)?.cambio as? Cambio.Carbohidrato ?: return@repeat
            p = p.con(c.entreno, c.descanso)
            assertTrue(p.media(4) >= p.mediaMinima)
        }
        assertNull(propone(estado(pesos(94.0, 0.0), decisiones = listOf(pasos), plan = p), Regla.ESTANCADO), "al llegar al mínimo se calla")
    }

    @Test fun `bajar demasiado rapido propone comer mas los dias de entreno`() {
        assertEquals(Cambio.Carbohidrato(1, 0), propone(estado(pesos(94.0, 0.7)), Regla.RAPIDO)?.cambio)
        assertNull(propone(estado(pesos(94.0, 0.45)), Regla.RAPIDO))
    }

    @Test fun `dos semanas en la franja propone mantenimiento`() {
        assertEquals(Cambio.Mantenimiento, propone(estado(pesos(90.2, 0.2)), Regla.META)?.cambio)
        assertNull(propone(estado(pesos(90.6, 0.45)), Regla.META), "la semana anterior aún estaba fuera")
        assertNull(propone(estado(pesos(90.2, 0.2), Fase.MANTENIMIENTO), Regla.META))
    }

    @Test fun `en mantenimiento vigila la franja`() {
        assertEquals(Cambio.Carbohidrato(0, -1), propone(estado(pesos(91.8, -0.1), Fase.MANTENIMIENTO), Regla.FRANJA)?.cambio)
        assertEquals(Cambio.Carbohidrato(1, 0), propone(estado(pesos(88.5, 0.1), Fase.MANTENIMIENTO), Regla.FRANJA)?.cambio)
        assertNull(propone(estado(pesos(90.4, 0.1), Fase.MANTENIMIENTO), Regla.FRANJA))
    }

    @Test fun `muy por debajo de la meta propone comer mas y ningun recorte`() {
        for (fase in Fase.entries) {
            val dieta = Reglas.evaluar(estado(pesos(87.2, 0.0), fase)).filter { it.regla.dieta }
            assertEquals(Cambio.Carbohidrato(1, 1), dieta.single().cambio)
        }
        assertNull(propone(estado(pesos(88.6, 0.0)), Regla.BAJO_PESO))
    }

    @Test fun `una sola propuesta de dieta cada catorce dias`() {
        val otra = decidida(Regla.RAPIDO, Cambio.Carbohidrato(1, 0), 10, Respuesta.ACEPTADA)
        assertEquals(0, Reglas.evaluar(estado(pesos(94.0, 0.0), decisiones = listOf(otra))).count { it.regla.dieta })
        assertEquals(1, Reglas.evaluar(estado(pesos(94.0, 0.0), decisiones = listOf(otra.copy(fecha = hace(14))))).count { it.regla.dieta })
    }

    // Carga

    @Test fun `noventa minutos con intensidad siete son 630`() = assertEquals(630, Hecha(hoy, Tipo.BJJ, 90, 7, 5).carga)

    @Test fun `sobrecarga afloja lo que no es BJJ`() {
        assertEquals(1620, Calculos.cargaHabitual(cuatroSemanas, lunes))
        // 630 + 630 + 360 + 420 + 300 = 2.340: un 44 % más
        val plan = listOf(p(1, hoy, Tipo.BJJ), p(2, hoy.plusDays(1), Tipo.BJJ), p(3, hoy.plusDays(3), Tipo.GIMNASIO), p(4, hoy.plusDays(2), Tipo.BOXEO), p(5, hoy.plusDays(2), Tipo.GIMNASIO, minutos = 50))
        val x = propone(estado(hechas = cuatroSemanas, planificadas = plan), Regla.SOBRECARGA)!!
        assertEquals(Cambio.Quitar(4), x.cambio, "aflojar no basta para volver al tope de 2.106")
        assertTrue("44 %" in x.motivo, x.motivo)
        val menos = plan.dropLast(1) + p(5, hoy.plusDays(2), Tipo.GIMNASIO, minutos = 20)
        assertEquals(Cambio.Suavizar(4), propone(estado(hechas = cuatroSemanas, planificadas = menos), Regla.SOBRECARGA)?.cambio)
    }

    @Test fun `nunca quita BJJ por sobrecarga`() {
        val soloBjj = (0L..4L).map { p(it, hoy.plusDays(it), Tipo.BJJ) }
        assertTrue(propone(estado(hechas = cuatroSemanas, planificadas = soloBjj), Regla.SOBRECARGA)?.cambio is Cambio.Suavizar)
        val mezcla = soloBjj + p(9, hoy.plusDays(1), Tipo.GIMNASIO)
        assertEquals(Cambio.Quitar(9), propone(estado(hechas = cuatroSemanas, planificadas = mezcla), Regla.SOBRECARGA)?.cambio)
    }

    @Test fun `semana normal o menos de cuatro semanas de datos no avisa`() {
        val normal = listOf(p(1, hoy, Tipo.BJJ), p(2, hoy.plusDays(1), Tipo.BJJ), p(3, hoy.plusDays(3), Tipo.GIMNASIO))
        assertNull(propone(estado(hechas = cuatroSemanas, planificadas = normal), Regla.SOBRECARGA))
        val muchas = (0L..4L).map { p(it, hoy.plusDays(it), Tipo.BOXEO) }
        assertNull(propone(estado(hechas = cuatroSemanas.filter { it.fecha >= lunes.minusWeeks(3) }, planificadas = muchas), Regla.SOBRECARGA))
    }

    // Descanso y molestias

    private fun noches(vararg horas: Double) = horas.mapIndexed { i, h -> Diario(hace(i.toLong()), sueno = h) }

    @Test fun `dormir mal y estar cansado propone descanso, y el BJJ solo se afloja`() {
        val cansado = listOf(Hecha(hace(1), Tipo.BOXEO, 60, 8, 8))
        assertEquals(Cambio.Quitar(1), propone(estado(noches(6.0, 6.0, 6.5), hechas = cansado, planificadas = listOf(p(1, hoy, Tipo.GIMNASIO))), Regla.DESCANSO)?.cambio)
        assertEquals(Cambio.Suavizar(2), propone(estado(noches(6.0, 6.0, 6.5), hechas = cansado, planificadas = listOf(p(2, hoy, Tipo.BJJ))), Regla.DESCANSO)?.cambio)
    }

    @Test fun `dormir bien, no estar cansado, faltar una noche o no tener sesion no propone nada`() {
        val cansado = listOf(Hecha(hace(1), Tipo.BOXEO, 60, 8, 8)); val sesion = listOf(p(1, hoy, Tipo.GIMNASIO))
        assertNull(propone(estado(noches(7.0, 7.0, 6.5), hechas = cansado, planificadas = sesion), Regla.DESCANSO))
        assertNull(propone(estado(noches(6.0, 6.0, 6.0), hechas = listOf(Hecha(hace(1), Tipo.BOXEO, 60, 8, 5)), planificadas = sesion), Regla.DESCANSO))
        assertNull(propone(estado(noches(6.0, 6.0), hechas = cansado, planificadas = sesion), Regla.DESCANSO))
        assertNull(propone(estado(noches(6.0, 6.0, 6.0), hechas = cansado), Regla.DESCANSO))
    }

    @Test fun `molestia repetida propone evitar la zona y, si dura, consultar`() {
        fun d(hace: Long, n: Int = 6, zona: String = "hombro") = Dolor(hace(hace), zona, n)
        assertEquals(Cambio.Evitar("hombro"), propone(estado(dolores = listOf(d(1), d(3), d(6))), Regla.MOLESTIA)?.cambio)
        val aceptada = decidida(Regla.MOLESTIA, Cambio.Evitar("hombro"), 10, Respuesta.ACEPTADA)
        assertEquals(Cambio.Consultar("hombro"), propone(estado(dolores = listOf(d(1), d(8), d(16)), decisiones = listOf(aceptada)), Regla.MOLESTIA)?.cambio)
        assertNull(propone(estado(dolores = listOf(d(1), d(3), d(6)), decisiones = listOf(aceptada.copy(fecha = hace(1)))), Regla.MOLESTIA))
    }

    @Test fun `molestias leves, de zonas distintas, repetidas el mismo dia o antiguas no avisan`() {
        fun d(hace: Long, n: Int = 6, zona: String = "hombro") = Dolor(hace(hace), zona, n)
        assertNull(propone(estado(dolores = listOf(d(1, 4), d(3, 4), d(6, 4))), Regla.MOLESTIA))
        assertNull(propone(estado(dolores = listOf(d(1), d(3), d(6, zona = "rodilla"))), Regla.MOLESTIA))
        assertNull(propone(estado(dolores = listOf(d(1), d(1), d(1))), Regla.MOLESTIA))
        assertNull(propone(estado(dolores = listOf(d(12), d(13), d(14))), Regla.MOLESTIA))
    }

    // Hueco para BJJ

    @Test fun `con sitio y buen sueno ofrece el BJJ de las nueve`() {
        val plan = listOf(p(2, hoy.plusDays(1), Tipo.BJJ), p(3, hoy.plusDays(3), Tipo.GIMNASIO))
        assertEquals(Cambio.AnadirBjj(hoy), propone(estado(noches(7.5, 7.2, 7.0), hechas = cuatroSemanas, planificadas = plan), Regla.HUECO_BJJ)?.cambio)
    }

    @Test fun `no lo ofrece durmiendo poco, con el dia ocupado, con la semana cargada o ya decidido`() {
        val plan = listOf(p(2, hoy.plusDays(1), Tipo.BJJ), p(3, hoy.plusDays(3), Tipo.GIMNASIO)); val bien = noches(7.5, 7.2, 7.0)
        assertNull(propone(estado(noches(6.8, 6.9, 7.0), hechas = cuatroSemanas, planificadas = plan), Regla.HUECO_BJJ))
        assertNull(propone(estado(bien, hechas = cuatroSemanas, planificadas = plan + p(4, hoy, Tipo.BOXEO)), Regla.HUECO_BJJ))
        assertNull(propone(estado(bien, hechas = cuatroSemanas + Hecha(lunes, Tipo.BJJ, 90, 9, 5), planificadas = plan), Regla.HUECO_BJJ))
        assertNull(propone(estado(bien, hechas = cuatroSemanas, planificadas = plan, decisiones = listOf(decidida(Regla.HUECO_BJJ, Cambio.AnadirBjj(hoy), 1, Respuesta.ACEPTADA))), Regla.HUECO_BJJ))
    }

    // Respuestas

    @Test fun `rechazar calla la regla catorce dias y posponer dos`() {
        val x = Cambio.Evitar("hombro"); val dolores = listOf(1L, 3L, 6L).map { Dolor(hace(it), "hombro", 7) }
        fun con(hace: Long, r: Respuesta) = propone(estado(dolores = dolores, decisiones = listOf(decidida(Regla.MOLESTIA, x, hace, r))), Regla.MOLESTIA)
        assertNull(con(13, Respuesta.RECHAZADA)); assertEquals(x, con(14, Respuesta.RECHAZADA)?.cambio)
        assertNull(con(1, Respuesta.POSPUESTA)); assertEquals(x, con(2, Respuesta.POSPUESTA)?.cambio)
    }

    @Test fun `los cambios se guardan y se leen igual`() {
        for (c in listOf(Cambio.Pasos(1500), Cambio.Carbohidrato(1, -1), Cambio.Mantenimiento, Cambio.Suavizar(3), Cambio.Quitar(4), Cambio.Evitar("rodilla"), Cambio.Consultar("cuello"), Cambio.AnadirBjj(hoy)))
            assertEquals(c, Cambio.leer(c.codificar()))
    }
}

class CalculosTest {
    private val hoy = LocalDate.of(2027, 3, 10)

    @Test fun `el plan sale del peso y la meta`() {
        val p = PlanDieta.calcular(95.0, 90.0, Fase.BAJADA)
        assertEquals(3200, p.gasto); assertEquals(3050, p.kcalEntreno); assertEquals(2700, p.kcalDescanso); assertEquals(2900, p.media(4))
        assertEquals(2, p.carboEntreno - p.carboDescanso); assertEquals(190, p.proteinaGramos); assertEquals(2550, p.mediaMinima)
        assertEquals(p.gasto, PlanDieta.calcular(95.0, 90.0, Fase.MANTENIMIENTO).media(4))
        assertEquals(p.kcalEntreno + 175, p.con(entreno = 1).kcalEntreno)
        assertEquals(Fase.BAJADA, PlanDieta.faseInicial(95.0, 90.0)); assertEquals(Fase.MANTENIMIENTO, PlanDieta.faseInicial(90.8, 90.0))
    }

    @Test fun `ningun plan de bajada empieza por debajo del suelo`() {
        for (peso in 74..120) for (dias in 3..5) PlanDieta.calcular(peso.toDouble(), peso - 3.0, Fase.BAJADA).let { assertTrue(it.media(dias) >= PlanDieta.SUELO, "$peso kg, $dias días: ${it.media(dias)}"); assertTrue(it.mediaMinima >= PlanDieta.SUELO) }
    }

    @Test fun `la media de peso exige tres pesajes en siete dias`() {
        assertNull(Calculos.mediaPeso(listOf(Diario(hoy, 90.0), Diario(hoy.minusDays(1), 91.0), Diario(hoy.minusDays(7), 99.0)), hoy))
        assertEquals(90.5, Calculos.mediaPeso(listOf(Diario(hoy, 90.0), Diario(hoy.minusDays(1), 91.0), Diario(hoy.minusDays(6), 90.5), Diario(hoy.minusDays(2))), hoy))
    }

    @Test fun `el gasto real sale de lo que baja`() {
        val pesos = (0L..30L).map { Diario(hoy.minusDays(it), 92.0 + 0.5 * it / 7) }
        assertEquals(2900 + 550, Calculos.gastoReal(pesos, hoy, 2900))
    }

    @Test fun `mover una sesion cambia la carga prevista`() {
        val lunes = hoy.lunes(); val s = Planificada(1, hoy.plusDays(1), LocalTime.of(19, 0), Tipo.BJJ, 90)
        assertEquals(630, Calculos.cargaPrevista(emptyList(), listOf(s), lunes, hoy))
        assertEquals(0, Calculos.cargaPrevista(emptyList(), listOf(s.copy(fecha = s.fecha.plusWeeks(1))), lunes, hoy))
        assertEquals(360, Calculos.cargaPrevista(emptyList(), listOf(s.copy(suave = true)), lunes, hoy))
        assertEquals(0, Calculos.cargaPrevista(emptyList(), listOf(s.copy(fecha = hoy.minusDays(1))), lunes, hoy), "lo pasado sin registrar no cuenta")
    }

    @Test fun `avisa de pierna la vispera de BJJ`() {
        val s = SEMANA_INICIAL.mapIndexed { i, t -> Planificada(i.toLong(), hoy.lunes().with(t.dia), t.hora, t.tipo, t.minutos, t.foco) }
        assertEquals(emptyList(), Calculos.piernaAntesDeBjj(s))
        assertEquals(1, Calculos.piernaAntesDeBjj(s.map { if (it.fecha.dayOfWeek == DayOfWeek.MONDAY && it.tipo == Tipo.GIMNASIO) it.copy(foco = Foco.PIERNA) else it }).size)
    }

    @Test fun `una cena se compensa en los descansos mas cercanos`() {
        val entreno = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.THURSDAY, DayOfWeek.SATURDAY)
        // Cena el viernes 12: descansos cercanos, miércoles 10 y domingo 14
        assertEquals(listOf(LocalDate.of(2027, 3, 10), LocalDate.of(2027, 3, 14)), diasParaCompensar(LocalDate.of(2027, 3, 12), hoy) { it.dayOfWeek in entreno })
        assertEquals(listOf(LocalDate.of(2027, 3, 14)), diasParaCompensar(LocalDate.of(2027, 3, 12), hoy.plusDays(1)) { it.dayOfWeek in entreno }, "nunca en el pasado")
    }

    @Test fun `compara el sueno tras BJJ de noche`() {
        val tarde = listOf(1L, 8L).map { Hecha(hoy.minusDays(it), Tipo.BJJ, 60, 7, 5, LocalTime.of(21, 0)) }
        val noches = listOf(Diario(hoy, sueno = 6.0), Diario(hoy.minusDays(7), sueno = 6.4), Diario(hoy.minusDays(2), sueno = 7.4), Diario(hoy.minusDays(3), sueno = 7.6))
        val (tras, resto) = Calculos.suenoTrasBjjTarde(tarde, noches)!!
        assertEquals(6.2, tras, 0.001); assertEquals(7.5, resto, 0.001)
        assertNull(Calculos.suenoTrasBjjTarde(tarde.take(1), noches))
    }
}
