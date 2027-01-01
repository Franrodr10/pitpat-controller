package io.github.franrodr10.comun

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Cifra un texto con una contraseña (PBKDF2 y AES-256-GCM). Sin la contraseña no hay forma de recuperarlo. */
object CopiaCifrada {
    private val MARCA = "APPSFRAN1".toByteArray()
    private const val VUELTAS = 310_000
    const val LARGO_MINIMO = 8

    class ContrasenaIncorrecta : Exception("La contraseña no es la de esta copia, o el archivo está dañado.")

    fun cifrar(texto: String, contrasena: String): ByteArray {
        require(contrasena.length >= LARGO_MINIMO)
        val azar = SecureRandom()
        val sal = ByteArray(16).also(azar::nextBytes)
        val vector = ByteArray(12).also(azar::nextBytes)
        val comprimido = ByteArrayOutputStream().also { s -> GZIPOutputStream(s).use { it.write(texto.toByteArray()) } }.toByteArray()
        val cifrado = Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.ENCRYPT_MODE, clave(contrasena, sal), GCMParameterSpec(128, vector)); updateAAD(MARCA); doFinal(comprimido) }
        return MARCA + sal + vector + cifrado
    }

    /** Lanza [IllegalArgumentException] si no es una copia y [ContrasenaIncorrecta] si no se puede abrir. */
    fun descifrar(datos: ByteArray, contrasena: String): String {
        require(datos.size > MARCA.size + 28 + 16 && datos.copyOf(MARCA.size).contentEquals(MARCA)) { "Ese archivo no es una copia de esta app." }
        val sal = datos.copyOfRange(MARCA.size, MARCA.size + 16)
        val vector = datos.copyOfRange(MARCA.size + 16, MARCA.size + 28)
        val comprimido = try {
            Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, clave(contrasena, sal), GCMParameterSpec(128, vector)); updateAAD(MARCA); doFinal(datos, MARCA.size + 28, datos.size - MARCA.size - 28) }
        } catch (_: GeneralSecurityException) {
            throw ContrasenaIncorrecta()
        }
        return GZIPInputStream(ByteArrayInputStream(comprimido)).use { it.readBytes().decodeToString() }
    }

    private fun clave(contrasena: String, sal: ByteArray): SecretKeySpec {
        val datos = PBEKeySpec(contrasena.toCharArray(), sal, VUELTAS, 256)
        return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(datos).encoded, "AES")
    }
}
