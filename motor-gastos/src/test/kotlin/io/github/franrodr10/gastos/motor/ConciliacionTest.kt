package io.github.franrodr10.gastos.motor

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConciliacionTest {
    private val dia = LocalDate.of(2027, 2, 24)
    private val ahora = Instant.parse("2027-02-24T10:00:00Z")
    private fun aviso(id: Long, cent: Long, comercio: String, hace: Long = 0, origen: Origen = Origen.BANCO, tipo: Tipo = Tipo.COMPRA, moneda: String = "EUR") =
        ahora.minus(Duration.ofDays(hace)).let { Movimiento(id, cent, moneda, it.dia(), comercio, tipo, it, setOf(origen)) }
    private fun linea(cent: Long, concepto: String, mas: Long = 0, saldo: Long? = null) = Linea(dia.plusDays(mas), concepto, cent, dia, saldo)
    private fun delBanco(id: Long, l: Linea) = Movimiento(id, l.centimos, "EUR", l.fecha, l.concepto, Avisos.tipo(normalizar(l.concepto)), linea = l)
    private fun llega(cent: Long, comercio: String, segundos: Long, origen: Origen, guardados: List<Movimiento>, tipo: Tipo = Tipo.COMPRA) =
        Conciliacion.aviso(Lectura.Pago(cent, "EUR", comercio, tipo), Aviso(origen, ahora.plusSeconds(segundos), comercio, ""), guardados)

    @Test fun `el banco y wallet cuentan el mismo pago una vez`() {
        val g = listOf(aviso(1, -1250, "CAFETERIA", origen = Origen.WALLET))
        assertEquals(1L, llega(-1250, "Cafetería El Puerto", 20, Origen.BANCO, g))
        assertEquals(null, llega(-1250, "Cafetería", 3 * 3600, Origen.BANCO, g), "tres horas después es otro")
        assertEquals(null, llega(-1260, "Cafetería", 20, Origen.BANCO, g), "otro importe es otro")
        // Dos cafés iguales: cada aviso del banco se junta con uno distinto.
        val dos = listOf(aviso(1, -150, "CAFE", origen = Origen.WALLET).copy(origenes = setOf(Origen.WALLET, Origen.BANCO)), aviso(2, -150, "CAFE", origen = Origen.WALLET).copy(momento = ahora.plusSeconds(600)))
        assertEquals(2L, llega(-150, "CAFE", 610, Origen.BANCO, dos))
    }

    @Test fun `un aviso repetido al momento no cuenta dos veces, otro cafe si`() {
        val g = listOf(aviso(1, -150, "CAFE"))
        assertEquals(1L, llega(-150, "CAFE", 5, Origen.BANCO, g)); assertEquals(null, llega(-150, "CAFE", 300, Origen.BANCO, g))
    }

    @Test fun `el aviso que llega tarde se junta con el listado ya importado`() {
        val g = listOf(delBanco(1, linea(-6531, "RECIBO COMERCIALIZADORA DE LUZ", -1)), delBanco(2, linea(-150, "COMPRA TARJ. 5402XXXXXXXX1234 CAFE SOL", -1)))
        assertEquals(1L, llega(-6531, "Compañía", 0, Origen.BANCO, g, Tipo.RECIBO))
        assertEquals(null, llega(-150, "Bar Luna", 0, Origen.BANCO, g), "el café de ayer no es el de hoy")
    }

    @Test fun `el listado confirma los avisos, anade lo que falta y no duplica`() {
        val g = listOf(aviso(1, -1250, "Cafetería"), aviso(2, -150, "CAFE"), aviso(3, -150, "CAFE"), aviso(4, -10000, "GASOLINERA"), aviso(5, -999, "RECIENTE").copy(fecha = dia.plusDays(6)))
        val l = listOf(linea(-1250, "COMPRA TARJ. 5402XXXXXXXX1234 CAFETERIA EL PUERTO", 2), linea(-150, "COMPRA TARJ. CAFE"), linea(-150, "COMPRA TARJ. CAFE"), linea(-5210, "COMPRA TARJ. GASOLINERA", 1), linea(-6531, "RECIBO LUZ", 7))
        val c = Conciliacion.listado(l, g)
        assertEquals(setOf(1L, 2L, 3L), c.confirmados.keys); assertTrue(c.repetidos.isEmpty())
        assertEquals(listOf(-5210L, -6531L), c.nuevos.map { it.centimos })
        assertEquals(setOf(4L), c.sinBanco, "la retención de la gasolinera deja de contar; la compra reciente aún puede llegar")
    }

    @Test fun `importar dos veces o con dias solapados no duplica nada`() {
        val l = listOf(linea(-150, "CAFE", 0, 9850), linea(-150, "CAFE", 0, 9700), linea(200, "BIZUM", 0, 9900), linea(-150, "CAFE", 1, 9750))
        val g = l.mapIndexed { i, x -> delBanco(i + 1L, x) }
        Conciliacion.listado(l, g).let { assertTrue(it.nuevos.isEmpty()); assertEquals(4, it.repetidos.size); assertTrue(it.sinBanco.isEmpty()) }
        Conciliacion.listado(l.takeLast(2) + linea(-500, "PAN", 2, 9250), g).let { assertEquals(listOf(-500L), it.nuevos.map { n -> n.centimos }); assertEquals(setOf(3L, 4L), it.repetidos) }
        // El banco recoloca el día y cambian los saldos intermedios.
        Conciliacion.listado(listOf(linea(200, "BIZUM", 0, 10200), linea(-150, "CAFE", 0, 10050), linea(-150, "CAFE", 0, 9900)), g).let { assertTrue(it.nuevos.isEmpty(), "${it.nuevos}") }
        // Uno más igual el mismo día sí es nuevo.
        assertEquals(1, Conciliacion.listado(l + linea(-150, "CAFE", 0, 9550), g).nuevos.size)
        // Otro formato escribe el concepto distinto, pero el saldo lo identifica.
        assertTrue(Conciliacion.listado(l.map { it.copy(concepto = it.concepto + " REF 1") }, g).nuevos.isEmpty())
    }

    @Test fun `con dos candidatos gana el que coincide en nombre`() {
        val g = listOf(aviso(1, -1000, "Farmacia Sol"), aviso(2, -1000, "Librería Luna"))
        val c = Conciliacion.listado(listOf(linea(-1000, "COMPRA TARJ. LIBRERIA LUNA", 0), linea(-1000, "COMPRA TARJ. FARMACIA SOL", 3)), g)
        assertEquals("COMPRA TARJ. FARMACIA SOL", c.confirmados[1]?.concepto); assertEquals("COMPRA TARJ. LIBRERIA LUNA", c.confirmados[2]?.concepto)
    }

    @Test fun `una compra en otra moneda se reconoce por el nombre`() {
        val g = listOf(aviso(1, -2500, "STEAMGAMES", moneda = "USD"), aviso(2, -2500, "DUDOSO", moneda = "USD"))
        val c = Conciliacion.listado(listOf(linea(-2312, "COMPRA TARJ. STEAMGAMES.COM", 1)), g)
        assertEquals(-2312L, c.confirmados[1]?.centimos); assertEquals(null, c.confirmados[2])
    }

    @Test fun `el listado no toca lo que no cubre`() {
        val g = listOf(aviso(1, -700, "ANTES", hace = 20), aviso(2, -800, "DENTRO", hace = 0))
        val l = listOf(linea(-1, "X", -3), linea(-1, "Y", 9))
        assertEquals(setOf(2L), Conciliacion.listado(l, g).sinBanco)
        assertEquals(setOf(1L, 2L), Conciliacion.listado(l, g, cubierto = dia.minusDays(25)).sinBanco, "lo anterior ya estaba cubierto por otro listado")
    }

    /** Un mes al azar: avisos con retraso y fallos, repartidos en cuatro listados que se solapan. El final debe ser el banco, ni más ni menos. */
    @Test fun `un mes al azar acaba igual que el banco`() {
        for (semilla in 1..300) {
            val r = kotlin.random.Random(semilla); val inicio = LocalDate.of(2027, 3, 1); var saldo = 500_000L
            val banco = (0 until 90).map { Triple(r.nextInt(30), listOf(-150L, -150L, -1250L, -340L, -6531L, 2000L, -4520L)[r.nextInt(7)], listOf("CAFE SOL", "MERCADO NORTE", "BAR LUNA", "GASOLINERA SUR")[r.nextInt(4)]) }.sortedBy { it.first }
                .map { (d, c, t) -> saldo += c; Linea(inicio.plusDays(d.toLong()), "COMPRA TARJ. 5402XXXXXXXX1234 $t", c, null, saldo) }
            var siguiente = 1L; val app = mutableListOf<Movimiento>()
            fun importar(l: List<Linea>) {
                val c = Conciliacion.listado(l, app)
                c.confirmados.forEach { (id, x) -> app.indexOfFirst { it.id == id }.let { app[it] = app[it].copy(linea = x, centimos = x.centimos) } }
                c.nuevos.forEach { app += Movimiento(siguiente++, it.centimos, "EUR", it.fecha, it.concepto, Tipo.COMPRA, linea = it) }
            }
            for (semana in 0..4) {
                val corte = inicio.plusDays(semana * 7L + 6)
                banco.filter { it.fecha > corte.minusDays(7) && it.fecha <= corte && r.nextInt(10) < 7 }.forEach { l ->
                    val cuando = l.fecha.minusDays(if (r.nextInt(4) == 0) 2 else 0).atTime(8 + r.nextInt(12), r.nextInt(60)).atZone(MADRID).toInstant(); val a = Aviso(Origen.BANCO, cuando, "", "")
                    val p = Lectura.Pago(l.centimos, "EUR", Avisos.nombre(l.concepto), Tipo.COMPRA)
                    val junto = Conciliacion.aviso(p, a, app)
                    if (junto == null) app += Movimiento(siguiente++, p.centimos, "EUR", a.momento.dia(), p.comercio, p.tipo, a.momento, setOf(Origen.BANCO))
                    else app.indexOfFirst { it.id == junto }.let { app[it] = app[it].copy(momento = app[it].momento ?: cuando, origenes = app[it].origenes + Origen.BANCO) }
                }
                importar(banco.filter { it.fecha > corte.minusDays(10) && it.fecha <= corte })
            }
            importar(banco)
            assertEquals(banco.map { Triple(it.fecha, it.centimos, it.saldo) }.sortedBy { "$it" }, app.mapNotNull { it.linea }.map { Triple(it.fecha, it.centimos, it.saldo) }.sortedBy { "$it" }, "semilla $semilla")
        }
    }
}
