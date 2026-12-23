package com.tabernatracker.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import com.tabernatracker.app.core.Hub
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

const val HEARTHSTONE = "com.blizzard.wtcg.hearthstone"
const val TAG = "TabernaTracker"

class App : Application() {
    lateinit var hub: Hub
        private set

    /** Archivos, fuera del hilo principal. */
    val background = Executors.newSingleThreadExecutor()

    /** Aparte, porque HSReplay puede tardar medio minuto en contestar. */
    val network = Executors.newSingleThreadExecutor()

    /** Permiso para compartir pantalla que aún se puede volver a usar (Android 10 a 13). */
    @Volatile
    var grant: Pair<Int, Intent>? = null
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val publish = Runnable { listeners.forEach { it() } }

    override fun onCreate() {
        super.onCreate()
        SyncJob.schedule(this)
        hub = Hub(File(filesDir, "data"))
        hub.onChange = {
            main.removeCallbacks(publish)
            main.post(publish)
        }
        hub.onNetwork = { work -> network.execute { runCatching(work).onFailure { Log.w(TAG, "Fallo de red", it) } } }
        background.execute {
            try {
                hub.loadCards(Hub.newestCards({ assets.open("cards.tsv").bufferedReader() }, File(filesDir, "data")))
                sync()
            } catch (e: Exception) {
                Log.e(TAG, "No se pudieron cargar las cartas", e)
                hub.capture.error = "No se pudieron cargar las cartas"
            }
        }
    }

    /** Pone al día mazos, guías y cartas; no hace nada si ya lo están. [done] se llama al acabar. */
    fun sync(done: () -> Unit = {}) {
        if (!hub.settings.autoUpdate) {
            done()
            return
        }
        network.execute {
            try {
                hub.refreshAll(freeNetwork = !getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered)
            } catch (e: Exception) {
                Log.w(TAG, "No se ha podido poner al día", e)
            } finally {
                done()
            }
        }
    }

    /** Se llaman siempre en el hilo principal. */
    fun listen(listener: () -> Unit) = listeners.add(listener)
    fun unlisten(listener: () -> Unit) = listeners.remove(listener)
}

val Context.app: App get() = applicationContext as App

fun Context.launchHearthstone(): Boolean {
    val intent = packageManager.getLaunchIntentForPackage(HEARTHSTONE) ?: return false
    startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    return true
}

fun Context.openAppInfo() {
    startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
