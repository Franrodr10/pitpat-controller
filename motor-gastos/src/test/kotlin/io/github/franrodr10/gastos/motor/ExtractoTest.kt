package io.github.franrodr10.gastos.motor

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Los archivos de prueba son inventados, con la forma de los del banco. */
class ExtractoTest {
    private fun archivo(n: String): ByteArray = assertNotNull(ExtractoTest::class.java.getResourceAsStream("/$n"), n).readBytes()

    @Test fun `lee igual todos los formatos del banco`() {
        val esperados = listOf(-123456L, -2500L, -6531L, 185000L, -150L, -150L, -4520L)
        for (n in listOf("sabadell.xls", "sabadell-texto.xls", "moderno.xlsx", "libreoffice.xls", "sabadell.txt", "norma43.txt")) {
            val e = Extracto.leer(archivo(n))
            assertEquals(esperados, e.lineas.map { it.centimos }, n)
            assertEquals(LocalDate.of(2027, 2, 22), e.desde, n); assertEquals(LocalDate.of(2027, 2, 26), e.hasta, n)
            assertEquals(true, e.cuadra, n); assertTrue(e.ilegibles.isEmpty(), n)
            assertEquals("BIZUM ENVIADO A LUCÍA CONCEPTO CENA", e.lineas[1].concepto, n)
            assertEquals(LocalDate.of(2027, 2, 25), e.lineas.last().valor, n)
            assertEquals(347693L, e.lineas.last().saldo, n)
        }
    }

    @Test fun `un listado largo se lee entero`() {
        val e = Extracto.leer(archivo("grande.xls"))
        assertEquals(1200, e.lineas.size); assertEquals(true, e.cuadra)
        assertTrue(e.lineas.all { it.concepto.startsWith("COMPRA TARJ. 5402XXXXXXXX1234 COMERCIO Nº ") })
        assertTrue(e.lineas.first { "Nº 3 " in it.concepto }.concepto.contains("ŁÓDŹ €"))
        assertEquals((1..1200).toList(), e.lineas.map { it.concepto.substringAfter("Nº ").substringBefore(" ").toInt() })
    }

    private fun csv(vararg l: String) = Extracto.leer(l.joinToString("\n").toByteArray())

    @Test fun `admite cargo y abono por separado, comillas y fechas cortas`() {
        val e = csv("Fecha;Concepto;Cargo;Abono;Saldo", "01/03/27;\"CAFE; BAR \"\"SOL\"\"\";1,20;;98,80", "02/03/27;NOMINA;;1.000,00;1.098,80")
        assertEquals(listOf(-120L, 100000L), e.lineas.map { it.centimos }); assertEquals("CAFE; BAR \"SOL\"", e.lineas[0].concepto); assertEquals(true, e.cuadra)
    }

    @Test fun `avisa si falta una linea en medio o si hay filas que no entiende`() {
        assertEquals(false, csv("Fecha;Concepto;Importe;Saldo", "01/03/2027;A;-10,00;90,00", "02/03/2027;B;-10,00;70,00").cuadra)
        val e = csv("Fecha;Concepto;Importe;Saldo", "01/03/2027;A;-10,00;90,00", "02/03/2027;B;¿?;80,00", "Total;;;", ";;;")
        assertEquals(listOf(3), e.ilegibles); assertEquals(1, e.lineas.size)
        assertEquals(null, csv("Fecha;Concepto;Importe;Otro", "01/03/2027;A;-10,00;x").cuadra)
    }

    @Test fun `una tabla web con nombre de Excel tambien vale`() {
        val t = "<html><table><tr><th>F. Operativa</th><th>Concepto</th><th>F. Valor</th><th>Importe</th><th>Saldo</th></tr><tr><td>01/03/2027</td><td>CAF&Eacute; &amp; BAR</td><td>01/03/2027</td><td>-1.234,50 &euro;</td><td>10,00</td></tr></table>"
        Extracto.leer(t.toByteArray()).lineas.single().let { assertEquals("CAFÉ & BAR", it.concepto); assertEquals(-123450L, it.centimos) }
    }

    @Test fun `lo que no es un listado se explica`() {
        fun falla(b: ByteArray) = assertFailsWith<ArchivoNoValido> { Extracto.leer(b) }.message!!
        assertTrue("PDF" in falla("%PDF-1.7 x".toByteArray()))
        assertTrue("vacío" in falla(ByteArray(0)))
        assertTrue("columnas" in falla("hola\nesto es una carta".toByteArray()))
        assertTrue("ningún movimiento" in falla("Fecha;Concepto;Importe;Saldo\n".toByteArray()))
        // Cortado a medias en cualquier punto: o se explica o se lee, pero nunca se cae.
        val x = archivo("sabadell.xls"); for (n in listOf(8, 100, 600, 1500, 3000, x.size / 2, x.size - 700)) try { Extracto.leer(x.copyOf(n)) } catch (_: ArchivoNoValido) { }
        val z = archivo("moderno.xlsx"); for (n in listOf(8, 100, 1500, z.size / 2)) try { Extracto.leer(z.copyOf(n)) } catch (_: ArchivoNoValido) { }
    }
}
