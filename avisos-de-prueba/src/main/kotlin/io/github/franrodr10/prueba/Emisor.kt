package io.github.franrodr10.prueba

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Base64

/** Pone el aviso que se le pida desde la consola. Los textos van en Base64 para no pelearse con las comillas. */
class Emisor : BroadcastReceiver() {
    override fun onReceive(contexto: Context, intento: Intent) {
        fun texto(c: String) = intento.getStringExtra(c)?.let { String(Base64.decode(it, Base64.DEFAULT)) }.orEmpty()
        val avisos = contexto.getSystemService(NotificationManager::class.java)
        if (intento.hasExtra("quitar")) return avisos.cancelAll()
        avisos.createNotificationChannel(NotificationChannel("a", "Avisos", NotificationManager.IMPORTANCE_DEFAULT))
        avisos.notify(
            intento.getIntExtra("id", 1),
            Notification.Builder(contexto, "a").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(texto("titulo")).setContentText(texto("texto")).setStyle(Notification.BigTextStyle().bigText(texto("texto"))).build(),
        )
    }
}
