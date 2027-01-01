package io.github.franrodr10.gastos

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.franrodr10.gastos.motor.Cupo
import io.github.franrodr10.gastos.motor.TipoError
import java.util.concurrent.TimeUnit

/** Cada tres horas mira si toca leer el banco (unas dos veces al día) y si el permiso está a punto de caducar. */
class TareaBanco(contexto: Context, parametros: WorkerParameters) : CoroutineWorker(contexto, parametros) {
    override suspend fun doWork(): Result {
        val app = applicationContext as GastosApp
        val gestor = app.gestor
        val conexiones = gestor.consultas.conexiones()
        if (conexiones.isEmpty()) return Result.success()
        Avisos.revisarPermisos(app, conexiones)
        if ((gestor.antiguedad() ?: Cupo.ENTRE_AUTOMATICAS) < Cupo.ENTRE_AUTOMATICAS) return Result.success()
        val r = gestor.sincronizar(automatica = true)
        if (r.error?.tipo == TipoError.PERMISO_CADUCADO) Avisos.revisarPermisos(app, gestor.consultas.conexiones())
        return if (r.error?.tipo == TipoError.SIN_RED && runAttemptCount < 3) Result.retry() else Result.success()
    }

    companion object {
        fun programar(contexto: Context) {
            val tarea = PeriodicWorkRequestBuilder<TareaBanco>(3, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(contexto).enqueueUniquePeriodicWork("banco", ExistingPeriodicWorkPolicy.KEEP, tarea)
        }
    }
}

object Avisos {
    private const val CANAL = "permiso"

    fun crearCanal(contexto: Context) {
        val canal = NotificationChannel(CANAL, "Permiso del banco", NotificationManager.IMPORTANCE_DEFAULT)
        canal.description = "Avisa cuando hay que renovar el permiso de lectura"
        contexto.getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
    }

    fun permitidos(contexto: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(contexto, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Un aviso siete días antes y otro el último día, una sola vez cada uno. */
    fun revisarPermisos(app: GastosApp, conexiones: List<Conexion>) {
        if (!permitidos(app)) return
        for (c in conexiones) {
            val dias = app.gestor.diasDePermiso(c)
            val cual = if (dias <= 1) "ultimo" else if (dias <= 7) "semana" else continue
            val clave = "${c.id}:$cual"
            if (app.ajustes.yaAvisado(clave)) continue
            val texto = if (dias <= 0) "Ha caducado: no llegarán movimientos nuevos hasta que lo renueves."
            else if (dias == 1L) "Caduca en menos de un día. Renuévalo en Ajustes." else "Caduca en $dias días. Renuévalo en Ajustes: son dos minutos."
            val abrir = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val aviso = NotificationCompat.Builder(app, CANAL).setSmallIcon(R.drawable.ic_aviso).setContentTitle("Permiso de ${c.banco}")
                .setContentText(texto).setStyle(NotificationCompat.BigTextStyle().bigText(texto)).setContentIntent(abrir).setAutoCancel(true).build()
            try {
                NotificationManagerCompat.from(app).notify(c.id.hashCode(), aviso)
                app.ajustes.avisado(clave)
            } catch (_: SecurityException) {
                // Fran acaba de quitar el permiso de avisos.
            }
        }
    }
}
