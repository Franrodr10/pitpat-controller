package io.github.franrodr10.gastos.motor

import java.security.KeyPairGenerator
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Una sola pregunta a la API de verdad, con una aplicación que no existe: dirección, cifrado y formato de sus errores. */
class ContratoTest {
    @Test fun `la API real entiende la peticion y rechaza una aplicacion desconocida`() {
        if (System.getenv("PROBAR_API_REAL") != "1") return
        val clave = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().private
        val api = EnableBanking(TransporteHttp(), Credencial(UUID.randomUUID().toString()) { Clave.firmar(clave, it) })
        val e = assertFailsWith<ErrorBanco> { api.bancos() }
        println("API REAL: $e")
        assertEquals(TipoError.CLAVE, e.tipo, e.toString())
    }
}
