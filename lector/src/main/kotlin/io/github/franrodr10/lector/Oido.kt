package io.github.franrodr10.lector

import android.app.Notification
import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Android le entrega cada aviso del móvil. Mira de qué app es y suelta sin leer todo lo que no sea de Sabadell o de Google Wallet. */
class Oido : NotificationListenerService() {
    override fun onListenerConnected() {
        conectado = true
        // Lo que haya llegado mientras no estaba: lo repetido no se guarda dos veces.
        runCatching { activeNotifications }.getOrNull()?.forEach(::atender)
    }

    override fun onListenerDisconnected() {
        conectado = false
        requestRebind(ComponentName(this, Oido::class.java))
    }

    override fun onNotificationPosted(aviso: StatusBarNotification) = atender(aviso)

    private fun atender(aviso: StatusBarNotification) {
        val app = Filtro.app(aviso.packageName) ?: return
        val e = aviso.notification.extras
        fun campo(c: String) = e.getCharSequence(c)?.toString()?.trim().orEmpty()
        val lineas = e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n").orEmpty()
        // El resumen de un grupo repite lo que ya dicen sus avisos.
        if (aviso.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 && (lineas.isNotEmpty() || campo(Notification.EXTRA_TEXT).isEmpty())) return
        val corto = campo(Notification.EXTRA_TEXT); val largo = campo(Notification.EXTRA_BIG_TEXT)
        val texto = listOf(if (corto in largo) largo else if (largo in corto) corto else "$corto\n$largo", lineas).filter { it.isNotBlank() }.joinToString("\n")
        val titulo = campo(Notification.EXTRA_TITLE)
        val tapado = texto.isNotEmpty() && texto == textoTapado()
        when {
            app == Filtro.GOOGLE && !tapado && !Filtro.pareceUnPago("$titulo\n$texto") -> return
            app == Filtro.GOOGLE && tapado -> return
            Filtro.llevaCodigo("$titulo\n$texto") -> Almacen.de(this).descartado()
            else -> Almacen.de(this).guardar(aviso.key, app, aviso.postTime, titulo, if (tapado) "" else texto, tapado)
        }
    }

    /** Lo que pone Android en lugar del texto cuando cree que el aviso lleva un código. */
    private fun textoTapado(): String? = resources.getIdentifier("redacted_notification_message", "string", "android").takeIf { it != 0 }?.let(::getString)

    companion object {
        @Volatile var conectado = false
            private set
    }
}

object Filtro {
    const val SABADELL = "SABADELL"
    const val WALLET = "WALLET"
    /** En algunos móviles el aviso del pago lo pone el servicio de Google, no la app. De ahí solo interesan los pagos. */
    const val GOOGLE = "GOOGLE"

    fun app(paquete: String): String? = when {
        "sabadell" in paquete.lowercase() -> SABADELL
        paquete == "com.google.android.apps.walletnfcrel" -> WALLET
        paquete == "com.google.android.gms" -> GOOGLE
        else -> null
    }

    private val PAGO = Regex("(\\d[.,]\\d{2}\\s?(€|EUR))|((€|EUR)\\s?\\d)", RegexOption.IGNORE_CASE)
    private val TARJETA = Regex("[•*·.]{2,}\\s?\\d{4}|visa|mastercard", RegexOption.IGNORE_CASE)
    fun pareceUnPago(texto: String) = PAGO.containsMatchIn(texto) && TARJETA.containsMatchIn(texto)

    private val CODIGO = Regex("(c[oó]digo|clave|contrase[nñ]a|\\botp\\b|\\bcode\\b)[^\\n]{0,40}?\\b\\d{4,8}\\b|\\b\\d{4,8}\\b[^\\n]{0,20}(c[oó]digo|clave|contrase[nñ]a|\\bcode\\b)", RegexOption.IGNORE_CASE)
    /** Los códigos para firmar no son movimientos y no deben quedar guardados en ningún sitio. */
    fun llevaCodigo(texto: String) = CODIGO.containsMatchIn(texto)
}
