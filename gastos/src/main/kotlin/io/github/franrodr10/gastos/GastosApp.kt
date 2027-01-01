package io.github.franrodr10.gastos

import android.app.Application
import android.app.NotificationManager
import android.app.job.JobScheduler
import java.io.File
import java.security.KeyStore
import java.time.Clock

class GastosApp : Application() {
    val ajustes by lazy { Ajustes(this) }
    val base by lazy { Base.abrir(this) }
    val lector by lazy { Lector(this) }
    val gestor by lazy { Gestor(base, lector) { reloj } }

    override fun onCreate() {
        super.onCreate()
        limpiarVersionAnterior()
    }

    /** La 0.1 guardaba otros datos y una clave que ya no sirven. Se borran una vez, al actualizar. */
    private fun limpiarVersionAnterior() {
        if (!getDatabasePath("gastos.db").exists()) return
        deleteDatabase("gastos.db")
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.let { k -> k.aliases().toList().forEach(k::deleteEntry) } }
        getSystemService(JobScheduler::class.java).cancelAll()
        File(noBackupFilesDir, ".").listFiles().orEmpty().filter { it.name.startsWith("androidx.work") }.forEach { it.delete() }
        getSystemService(NotificationManager::class.java).deleteNotificationChannel("permiso")
        deleteSharedPreferences("ajustes")
    }

    companion object {
        /** Las pruebas del emulador fijan aquí un día concreto. */
        @Volatile var reloj: Clock = Clock.systemDefaultZone()
    }
}
