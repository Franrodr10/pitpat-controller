package io.github.franrodr10.gastos.motor

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Textos inventados: los de verdad se sabrán con el móvil de Fran. */
class AvisosTest {
    private val ahora = Instant.parse("2027-02-26T10:00:00Z")
    private fun banco(titulo: String, texto: String) = Avisos.leer(Aviso(Origen.BANCO, ahora, titulo, texto))
    private fun wallet(titulo: String, texto: String) = Avisos.leer(Aviso(Origen.WALLET, ahora, titulo, texto))
    private fun pago(l: Lectura) = assertIs<Lectura.Pago>(l)

    @Test fun `importes escritos de muchas formas`() {
        for ((t, c) in listOf("12,50" to 1250L, "1.234,56" to 123456L, "1,234.56" to 123456L, "12.5" to 1250L, "1.234" to 123400L, "-3,40" to -340L, "45,00-" to -4500L, "(45,00)" to -4500L, "1 234,56 €" to 123456L, "1\u202F234,56" to 123456L, "0,99" to 99L, "7" to 700L))
            assertEquals(c, Importes.leer(t), t)
        for (t in listOf("", "abc", "12,3456", "¿?", "12/03/2027")) assertEquals(null, Importes.leer(t), t)
        assertEquals(listOf(1250L, 100000L), Importes.buscar("Compra de 12,50€ con ****1234. Saldo: 1.000,00 EUR").map { it.centimos })
        assertEquals("USD", Importes.buscar("$25.00 con Visa").single().moneda)
        assertEquals(listOf(3350L), Importes.buscar("€33.50 with Visa ••1234").map { it.centimos })
        assertEquals(emptyList(), Importes.buscar("Tu código es 123456. Tarjeta 1234").map { it.centimos })
    }

    @Test fun `compras, recibos, bizum y abonos del banco`() {
        pago(banco("Compra con tarjeta", "Has realizado una compra de 12,50 € en CAFETERIA EL PUERTO con tu tarjeta ****1234")).let { assertEquals(-1250, it.centimos); assertEquals("CAFETERIA EL PUERTO", it.comercio); assertEquals(Tipo.COMPRA, it.tipo) }
        pago(banco("", "Compra de 12,50 EUR con tarjeta 1234 en MERCADO. Saldo disponible: 980,00 EUR")).let { assertEquals(-1250, it.centimos); assertEquals("MERCADO", it.comercio) }
        pago(banco("Recibo domiciliado", "Se ha cargado en tu cuenta un recibo de COMPAÑIA DE LUZ por importe de 65,31 €")).let { assertEquals(-6531, it.centimos); assertEquals(Tipo.RECIBO, it.tipo); assertEquals("COMPAÑIA DE LUZ", it.comercio) }
        pago(banco("Bizum recibido", "Has recibido un Bizum de 20,00 € de Carlos R.")).let { assertEquals(2000, it.centimos); assertEquals(Tipo.BIZUM, it.tipo); assertEquals("Carlos R", it.comercio) }
        pago(banco("Bizum", "Has enviado 25,00 € a Lucía P.")).let { assertEquals(-2500, it.centimos); assertEquals("Lucía P", it.comercio) }
        pago(banco("Nómina", "Te han ingresado la nómina: 1.850,00 €")).let { assertEquals(185000, it.centimos) }
        pago(banco("Devolución", "Devolución de compra de 30,00 € en TIENDA")).let { assertEquals(3000, it.centimos); assertEquals(Tipo.DEVOLUCION, it.tipo) }
        pago(banco("Transferencia recibida", "Has recibido una transferencia de 100,00 €")).let { assertEquals(10000, it.centimos) }
        pago(banco("Cajero", "Retirada de efectivo de 50,00 € en cajero")).let { assertEquals(-5000, it.centimos); assertEquals(Tipo.CAJERO, it.tipo) }
        pago(banco("Cargo", "Cargo de la cuota de tu préstamo: 210,00 €")).let { assertEquals(-21000, it.centimos) }
    }

    @Test fun `google wallet`() {
        pago(wallet("Cafetería La Mañana", "3,40 € con Visa ••1234")).let { assertEquals(-340, it.centimos); assertEquals("Cafetería La Mañana", it.comercio) }
        pago(wallet("SumUp *Descuentos Pepe", "€33.50 with Visa Debit")).let { assertEquals(-3350, it.centimos) }
        assertIs<Lectura.Nada>(wallet("Tarjeta añadida", "Ya puedes pagar con Visa ••1234"))
        assertIs<Lectura.Nada>(wallet("Supermercado", "Pago de 12,00 € rechazado"))
    }

    @Test fun `lo que no mueve dinero no se cuenta`() {
        for (t in listOf("Compra rechazada de 30,00 € en TIENDA", "Lucía te ha solicitado un Bizum de 20,00 €", "Mañana se cargará un recibo de 65,31 €", "Consigue hasta 10.000 € para tus proyectos", "Autoriza la compra de 99,00 € en TIENDA", "Has iniciado sesión desde un dispositivo nuevo", "Tu saldo es de 1.000,00 €"))
            assertIs<Lectura.Nada>(banco("Banco Sabadell", t), t)
        assertEquals(Lectura.Duda, banco("Banco Sabadell", "Novedades en tu cuenta: 12,50 €"))
        for (t in listOf("Sensitive notification content hidden", "Contenido sensible de la notificación oculto", "Se ha ocultado el contenido sensible de la notificación")) assertEquals(Lectura.Tapado, banco("Banco Sabadell", t), t)
    }

    @Test fun `el nombre del listado se lee de un vistazo`() {
        assertEquals("SUPERMERCADO CENTRO", Avisos.nombre("COMPRA TARJ. 5402XXXXXXXX1234 SUPERMERCADO CENTRO")); assertEquals("RECIBO LUZ", Avisos.nombre("RECIBO LUZ"))
    }

    @Test fun `el informe no lleva importes, nombres ni cuentas`() {
        val fichas = listOf(Aviso(Origen.BANCO, ahora, "Compra con tarjeta", "Has realizado una compra de 12,50 € en CAFETERIA EL PUERTO con tu tarjeta ****1234"), Aviso(Origen.BANCO, ahora, "Bizum", "Has enviado 25,00 € a Lucía Pérez"), Aviso(Origen.WALLET, ahora, "Cafetería", "3,40 € con Visa ••1234")).map { FichaAviso(it, Avisos.leer(it), false) }
        val t = Informe.escribir("0.2.0", "prueba", fichas, listOf(Linea(ahora.dia(), "TRANSFERENCIA A FAVOR DE PEDRO GOMEZ", -84000, saldo = 100)), listOf(Cobertura(Tipo.COMPRA, 3, 4)), listOf("Excel antiguo"), "activo")
        for (x in listOf("LUCIA", "PEREZ", "PEDRO", "GOMEZ", "CAFETERIA", "PUERTO", "1234", "12,50", "25", "3,40", "840")) assertTrue(x !in t.uppercase(), "$x en\n$t")
        assertTrue("HAS REALIZADO UNA COMPRA DE 0 € EN x EL x CON TU TARJETA ****0" in t, t); assertTrue("Compra: 3 de 4" in t)
    }
}
