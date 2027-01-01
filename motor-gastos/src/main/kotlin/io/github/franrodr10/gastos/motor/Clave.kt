package io.github.franrodr10.gastos.motor

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import java.util.Base64

/** El archivo .pem que descarga Enable Banking al registrar la aplicación. Su nombre es el identificador de la aplicación. */
object Clave {
    private val UUID = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
    private val BLOQUE = Regex("-----BEGIN ((?:RSA )?PRIVATE KEY)-----(.*?)-----END \\1-----", RegexOption.DOT_MATCHES_ALL)
    private val RSA = byteArrayOf(0x30, 0x0d, 0x06, 0x09, 0x2a, 0x86.toByte(), 0x48, 0x86.toByte(), 0xf7.toByte(), 0x0d, 0x01, 0x01, 0x01, 0x05, 0x00)
    private val SHA256_RSA = byteArrayOf(0x30, 0x0d, 0x06, 0x09, 0x2a, 0x86.toByte(), 0x48, 0x86.toByte(), 0xf7.toByte(), 0x0d, 0x01, 0x01, 0x0b, 0x05, 0x00)

    fun identificador(texto: String?): String? = texto?.let { UUID.find(it)?.value?.lowercase() }

    /** Lanza [IllegalArgumentException] si el texto no contiene una clave RSA utilizable. */
    fun leer(pem: String): RSAPrivateCrtKey {
        val bloque = requireNotNull(BLOQUE.find(pem)) { "El archivo no contiene una clave privada" }
        val clave = try {
            val datos = Base64.getMimeDecoder().decode(bloque.groupValues[2].trim())
            val pkcs8 = if (bloque.groupValues[1].startsWith("RSA")) secuencia(der(0x02, byteArrayOf(0)), RSA, der(0x04, datos)) else datos
            KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(pkcs8))
        } catch (e: Exception) {
            throw IllegalArgumentException("La clave del archivo está dañada", e)
        }
        return requireNotNull(clave as? RSAPrivateCrtKey) { "La clave no es del tipo esperado" }
    }

    /**
     * El almacén seguro de Android solo importa una clave privada si viene con un certificado. Este es propio y mínimo:
     * nunca sale del móvil ni lo mira nadie.
     */
    fun certificado(clave: RSAPrivateCrtKey): X509Certificate {
        val publica = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(clave.modulus, clave.publicExponent))
        val nombre = secuencia(der(0x31, secuencia(byteArrayOf(0x06, 0x03, 0x55, 0x04, 0x03), der(0x0c, "Gastos".toByteArray()))))
        val validez = secuencia(der(0x17, "200101000000Z".toByteArray()), der(0x17, "491231235959Z".toByteArray()))
        val cuerpo = secuencia(der(0x02, byteArrayOf(1)), SHA256_RSA, nombre, validez, nombre, publica.encoded)
        val firma = firmar(clave, cuerpo)
        val certificado = secuencia(cuerpo, SHA256_RSA, der(0x03, byteArrayOf(0) + firma))
        return CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(certificado)) as X509Certificate
    }

    fun firmar(clave: PrivateKey, datos: ByteArray): ByteArray =
        Signature.getInstance("SHA256withRSA").run { initSign(clave); update(datos); sign() }

    private fun secuencia(vararg partes: ByteArray) = der(0x30, *partes)

    private fun der(etiqueta: Int, vararg partes: ByteArray): ByteArray {
        val largo = partes.sumOf { it.size }
        val salida = ByteArrayOutputStream()
        salida.write(etiqueta)
        when {
            largo < 0x80 -> salida.write(largo)
            largo < 0x100 -> { salida.write(0x81); salida.write(largo) }
            largo < 0x10000 -> { salida.write(0x82); salida.write(largo shr 8); salida.write(largo and 0xff) }
            else -> { salida.write(0x83); salida.write(largo shr 16); salida.write(largo shr 8 and 0xff); salida.write(largo and 0xff) }
        }
        partes.forEach { salida.write(it, 0, it.size) }
        return salida.toByteArray()
    }
}
