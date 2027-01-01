package io.github.franrodr10.gastos.motor

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConciliacionTest {
    private fun m(centimos: Long, concepto: String, dia: Int, estado: Estado = Estado.CONFIRMADO, apunte: Int = dia) =
        MovimientoBanco(centimos, "EUR", estado, concepto, fechaOperacion = LocalDate.of(2027, 1, dia), fechaContable = LocalDate.of(2027, 1, apunte))
    private fun g(id: String, x: MovimientoBanco) = Guardado(id, x)

    @Test fun `repetir la lectura no duplica`() {
        val lote = listOf(m(-120, "CAFE", 5), m(-120, "CAFE", 5), m(-3000, "SUPER", 6))
        val c = Conciliacion.cruzar(lote.mapIndexed { i, x -> g("$i", x) }, lote)
        assertEquals(0, c.nuevos.size); assertEquals(3, c.actualizados.size); assertEquals(0, c.desaparecidos.size)
    }

    @Test fun `dos cargos iguales el mismo dia siguen siendo dos`() {
        val c = Conciliacion.cruzar(listOf(g("a", m(-120, "CAFE", 5))), listOf(m(-120, "CAFE", 5), m(-120, "Café", 5)))
        assertEquals(1, c.nuevos.size); assertEquals(setOf("a"), c.actualizados.keys)
    }

    @Test fun `un pendiente confirmado con otra fecha y otro texto no se duplica`() {
        val c = Conciliacion.cruzar(listOf(g("p", m(-4520, "PENDIENTE MERCADONA", 5, Estado.PENDIENTE))), listOf(m(-4520, "COMPRA TARJ. 1234 MERCADONA", 7)))
        assertEquals(0, c.nuevos.size); assertEquals(Estado.CONFIRMADO, c.actualizados.getValue("p").estado)
    }

    @Test fun `un confirmado no se confunde con otra compra igual de otro dia`() {
        val c = Conciliacion.cruzar(listOf(g("a", m(-120, "CAFE", 5))), listOf(m(-120, "CAFE", 5), m(-120, "CAFE", 6)))
        assertEquals(1, c.nuevos.size); assertEquals(LocalDate.of(2027, 1, 6), c.nuevos.single().fecha)
    }

    @Test fun `empareja primero el mas cercano`() {
        val guardados = listOf(g("lunes", m(-500, "PARKING", 4, Estado.PENDIENTE)), g("jueves", m(-500, "PARKING", 7, Estado.PENDIENTE)))
        val c = Conciliacion.cruzar(guardados, listOf(m(-500, "PARKING SOL", 8), m(-500, "PARKING SOL", 5)))
        assertEquals(LocalDate.of(2027, 1, 5), c.actualizados.getValue("lunes").fecha)
        assertEquals(LocalDate.of(2027, 1, 8), c.actualizados.getValue("jueves").fecha)
    }

    @Test fun `la retencion de una gasolinera con otro importe se retira y entra el cargo real`() {
        val c = Conciliacion.cruzar(listOf(g("r", m(-10000, "REPSOL", 5, Estado.RETENIDO))), listOf(m(-5520, "REPSOL", 5)))
        assertEquals(listOf("r"), c.desaparecidos); assertEquals(-5520, c.nuevos.single().centimos)
    }

    @Test fun `una compra del viernes apuntada el lunes no se duplica al leer desde el domingo`() {
        val compra = m(-2000, "CENA", 1, apunte = 4)
        val c = Conciliacion.cruzar(listOf(g("a", compra), g("vieja", m(-100, "PAN", 1))), listOf(compra), desde = LocalDate.of(2027, 1, 3))
        assertEquals(0, c.nuevos.size); assertEquals(setOf("a"), c.actualizados.keys)
        assertEquals(emptyList(), c.desaparecidos, "lo anterior al periodo leído no se da por retirado")
    }

    @Test fun `vuelve a leer ocho dias`() {
        assertEquals(LocalDate.of(2026, 12, 25), Conciliacion.desde(LocalDate.of(2027, 1, 2))); assertNull(Conciliacion.desde(null))
    }

    @Test fun `cuatro lecturas al dia y seis horas de espera si el banco se queja`() {
        val t = Instant.parse("2027-01-02T20:00:00Z")
        fun hace(h: Long) = t.minus(Duration.ofHours(h))
        assertEquals(4, Cupo.quedan(emptyList(), t)); assertEquals(2, Cupo.quedan(listOf(hace(30), hace(23), hace(2)), t))
        assertNull(Cupo.proxima(listOf(hace(1), hace(2), hace(3)), null, t))
        assertEquals(hace(20).plus(Duration.ofDays(1)), Cupo.proxima(listOf(hace(1), hace(2), hace(3), hace(20)), null, t))
        assertEquals(t.plus(Cupo.ESPERA), Cupo.proxima(emptyList(), t.plus(Cupo.ESPERA), t)); assertNull(Cupo.proxima(emptyList(), hace(1), t))
    }
}

class InformeTest {
    @Test fun `tapa numeros, nombres y comercios`() {
        assertEquals("BIZUM ENVIADO A xxxxx xxxxx CONCEPTO xxxx", Informe.plantilla("Bizum enviado a María López concepto cena"))
        assertEquals("COMPRA TARJ. 0000xxxxxxxx0000 xxxxxxxxx xxxxxxxx", Informe.plantilla("COMPRA TARJ. 5402XXXXXXXX1234 MERCADONA PLASENCI"))
    }

    @Test fun `los comercios solo salen si Fran quiere, y las personas nunca`() {
        assertEquals("COMPRA TARJ. 0000 MERCADONA", Informe.plantilla("COMPRA TARJ. 5402 MERCADONA", true))
        assertEquals("PAGO CON BIZUM A xxxxx", Informe.plantilla("PAGO CON BIZUM A MARIA", true))
        assertEquals("TRANSFERENCIA A FAVOR DE xxxxx xxxxx", Informe.plantilla("Transferencia a favor de Laura Pérez", true))
    }

    @Test fun `el informe no lleva importes, fechas ni identificadores`() {
        val f = FichaInforme(MovimientoBanco(-4567, "EUR", Estado.CONFIRMADO, "BIZUM ENVIADO A MARIA 600123123", fechaContable = LocalDate.of(2027, 1, 3),
            contraparte = "MARIA LOPEZ", referencia = "REF998877", saldoDespues = 123456, codigoBanco = "Bizum · 1234567"), 5, false)
        val texto = Informe.escribir("0.1", "Móvil", listOf(f, f), listOf("bien"), listOf("Bizum enviado: ha llegado"), false)
        for (secreto in listOf("45", "MARIA", "LOPEZ", "600", "2027", "998877", "1234")) assertFalse(secreto in texto, "$secreto en:\n$texto")
        assertTrue("2× BIZUM ENVIADO A x 0" in texto, texto); assertTrue("mediana 5" in texto)
    }
}
