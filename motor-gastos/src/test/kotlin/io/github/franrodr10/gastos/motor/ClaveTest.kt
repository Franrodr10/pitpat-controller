package io.github.franrodr10.gastos.motor

import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPrivateCrtKey
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClaveTest {
    private val par = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private fun pem(nombre: String, datos: ByteArray) =
        "-----BEGIN $nombre-----\n${Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(datos)}\n-----END $nombre-----\n"

    @Test fun `el identificador sale del nombre del archivo, tambien si el movil lo renombra`() {
        assertEquals("aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee", Clave.identificador("AAAAAAAA-bbbb-4ccc-8ddd-eeeeeeeeeeee (1).pem"))
        assertNull(Clave.identificador("clave.pem"))
    }

    @Test fun `lee los dos formatos de clave`() {
        val privada = par.private as RSAPrivateCrtKey
        assertEquals(privada.modulus, Clave.leer(pem("PRIVATE KEY", privada.encoded)).modulus)
        // El PKCS#1 son los últimos bytes del PKCS#8, tras 26 de cabecera en una clave de 2048 bits.
        assertEquals(privada.modulus, Clave.leer(pem("RSA PRIVATE KEY", privada.encoded.drop(26).toByteArray())).modulus)
    }

    @Test fun `rechaza lo que no es una clave`() {
        assertFailsWith<IllegalArgumentException> { Clave.leer("hola") }
        assertFailsWith<IllegalArgumentException> { Clave.leer(pem("PUBLIC KEY", par.public.encoded)) }
        assertFailsWith<IllegalArgumentException> { Clave.leer(pem("PRIVATE KEY", ByteArray(50))) }
    }

    @Test fun `el certificado propio es valido para su clave`() {
        for (bits in listOf(2048, 4096)) {
            val p = KeyPairGenerator.getInstance("RSA").apply { initialize(bits) }.generateKeyPair()
            val c = Clave.certificado(p.private as RSAPrivateCrtKey)
            c.verify(p.public); c.checkValidity()
            assertEquals(p.public, c.publicKey)
        }
    }

    @Test fun `firma con SHA256 y RSA`() {
        val datos = "hola".toByteArray()
        assertTrue(Signature.getInstance("SHA256withRSA").run { initVerify(par.public); update(datos); verify(Clave.firmar(par.private, datos)) })
    }
}
