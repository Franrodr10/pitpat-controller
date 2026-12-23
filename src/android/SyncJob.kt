package com.tabernatracker.app

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log

/** Una vez al día, con red, pone al día los mazos del meta y las guías aunque no se abra la app. */
class SyncJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        // Si el móvil lo cerró para ahorrar batería, vuelve a estar pendiente
        WatchService.start(this)
        app.sync { jobFinished(params, false) }
        return true
    }

    /** Se ha ido la red: Android lo repite cuando vuelva. */
    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        private const val ID = 1
        private const val DAY = 86_400_000L

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(ID) != null) return
            try {
                scheduler.schedule(
                    JobInfo.Builder(ID, ComponentName(context, SyncJob::class.java)).setPeriodic(DAY)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build(),
                )
            } catch (e: RuntimeException) {
                Log.w(TAG, "No se puede programar la puesta al día", e)
            }
        }
    }
}
