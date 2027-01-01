package io.github.franrodr10.entrenos

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.franrodr10.entrenos.motor.Tipo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Avisa al acabar cada entreno planificado para registrarlo y, si Fran quiere, una vez al día para el registro diario. */
class Recordatorio : BroadcastReceiver() {
    override fun onReceive(contexto: Context, intento: Intent) {
        val pendiente = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (intento.action == null) avisar(contexto)
                programar(contexto)
            } finally {
                pendiente.finish()
            }
        }
    }

    companion object {
        private const val CANAL = "registro"
        const val REGISTRAR = "registrar"
        private const val AVISO_DIARIO = 1
        /** Más tarde de esto ya no merece la pena interrumpir. */
        private const val HORAS_DE_MARGEN = 3L

        fun crearCanal(contexto: Context) {
            val canal = NotificationChannel(CANAL, "Recordatorios de registro", NotificationManager.IMPORTANCE_DEFAULT)
            canal.description = "Al acabar un entreno y, si quieres, una vez al día"
            contexto.getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
        }

        fun permitidos(contexto: Context): Boolean =
            Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(contexto, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        private fun FilaPlanificada.fin(): LocalDateTime = LocalDate.parse(fecha).atTime(java.time.LocalTime.parse(hora)).plusMinutes(minutos.toLong())

        suspend fun siguiente(app: EntrenosApp): LocalDateTime? {
            val ahora = LocalDateTime.now(EntrenosApp.reloj)
            val p = app.gestor.preferencias()
            if (p.meta == null) return null
            val entreno = if (p.avisoEntreno) app.gestor.consultas.planificadas().filter { !it.hecha && !it.avisada }.map { it.fin() }.filter { it > ahora }.minOrNull() else null
            val diario = p.avisoDiario?.let { h -> ahora.toLocalDate().atTime(h).let { if (it > ahora) it else it.plusDays(1) } }
            return listOfNotNull(entreno, diario).minOrNull()
        }

        suspend fun programar(contexto: Context) {
            val app = contexto.applicationContext as EntrenosApp
            val alarmas = app.getSystemService(AlarmManager::class.java)
            val intento = PendingIntent.getBroadcast(app, 0, Intent(app, Recordatorio::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val cuando = siguiente(app)
            if (cuando == null) alarmas.cancel(intento)
            // Sin alarma exacta: no hace falta otro permiso y unos minutos de retraso dan igual.
            else alarmas.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cuando.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), intento)
        }

        suspend fun avisar(contexto: Context) {
            val app = contexto.applicationContext as EntrenosApp
            val p = app.gestor.preferencias()
            val ahora = LocalDateTime.now(EntrenosApp.reloj)
            val consultas = app.gestor.consultas
            if (p.avisoEntreno) {
                val acabadas = consultas.planificadas().filter { !it.hecha && !it.avisada && it.fin() <= ahora }
                acabadas.forEach { consultas.guardar(it.copy(avisada = true)) }
                acabadas.lastOrNull { it.fin() > ahora.minusHours(HORAS_DE_MARGEN) }?.let { s ->
                    mostrar(app, 100 + s.id.toInt(), "¿Qué tal el ${Tipo.valueOf(s.tipo).enFrase}?", "Regístralo en menos de medio minuto.", s.id)
                }
            }
            val diario = p.avisoDiario?.let { ahora.toLocalDate().atTime(it) } ?: return
            if (ahora >= diario && ahora < diario.plusHours(1) && consultas.diario(ahora.toLocalDate().toString())?.sueno == null) {
                mostrar(app, AVISO_DIARIO, "Registro de hoy", "Peso, sueño y cómo estás. Lo que quieras apuntar.", null)
            }
        }

        private fun mostrar(app: EntrenosApp, id: Int, titulo: String, texto: String, registrar: Long?) {
            if (!permitidos(app)) return
            val abrir = Intent(app, MainActivity::class.java).apply { registrar?.let { putExtra(REGISTRAR, it) } }
            val aviso = NotificationCompat.Builder(app, CANAL).setSmallIcon(R.drawable.ic_aviso).setContentTitle(titulo).setContentText(texto).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(app, id, abrir, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build()
            try { NotificationManagerCompat.from(app).notify(id, aviso) } catch (_: SecurityException) { /* Fran acaba de quitar el permiso. */ }
        }
    }
}

val Tipo.enFrase: String get() = if (this == Tipo.BJJ) texto else texto.lowercase()
