package io.github.franrodr10.gastos

import android.security.keystore.KeyProperties
import android.security.keystore.KeyProtection
import io.github.franrodr10.gastos.motor.Clave
import java.security.KeyStore
import java.security.PrivateKey

/** La clave de Enable Banking dentro del almacén seguro de Android: se puede usar para firmar, pero no se puede sacar. */
class Llavero(private val alias: String = "enable-banking") {
    private val almacen: KeyStore get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    val hayClave: Boolean get() = almacen.containsAlias(alias)

    /** Lanza [IllegalArgumentException] si el texto no es una clave válida. */
    fun guardar(pem: String) {
        val clave = Clave.leer(pem)
        almacen.setEntry(
            alias,
            KeyStore.PrivateKeyEntry(clave, arrayOf(Clave.certificado(clave))),
            KeyProtection.Builder(KeyProperties.PURPOSE_SIGN)
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                .build(),
        )
    }

    fun firmar(datos: ByteArray): ByteArray =
        Clave.firmar(checkNotNull(almacen.getKey(alias, null) as? PrivateKey) { "No hay clave guardada" }, datos)

    fun borrar() = almacen.deleteEntry(alias)
}
