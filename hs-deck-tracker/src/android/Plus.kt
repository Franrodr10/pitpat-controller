package com.tabernatracker.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.job.JobScheduler
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import com.stroexd.hsdecktracker.core.vision.OcrFrame
import com.stroexd.hsdecktracker.core.vision.OcrLine as TheirLine
import com.tabernatracker.app.core.Deck
import com.tabernatracker.app.core.Hub
import com.tabernatracker.app.core.MatchRecord
import com.tabernatracker.app.core.Migration
import com.tabernatracker.app.core.OcrLine
import com.tabernatracker.app.core.Original
import com.tabernatracker.app.core.ScreenRegions
import com.tabernatracker.app.core.Spanish
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

const val HEARTHSTONE = "com.blizzard.wtcg.hearthstone"
const val TAG = "HsPlus"
const val RELEASES = "https://github.com/Franrodr10/pitpat-controller/tree/taberna-tracker"

/**
 * Lo que se añade a HS Deck Tracker: la guía de mulligan y los paneles. La app original llama aquí desde tres sitios (al arrancar,
 * en cada captura leída y al tocar la pestaña de estadísticas). Nada de lo que falle aquí puede pararla: por eso todo va protegido.
 */
@SuppressLint("StaticFieldLeak")
object Plus {
    private lateinit var context: Context
    private var ready = false
    private val main = Handler(Looper.getMainLooper())
    private val loaded = CountDownLatch(1)

    /** Lectura de las capturas, aparte de la original para no frenarla. */
    private val reading = Executors.newSingleThreadExecutor()
    private val waiting = AtomicInteger()

    /** Archivos, fuera del hilo principal. */
    val background = Executors.newSingleThreadExecutor()

    /** Aparte, porque HSReplay puede tardar medio minuto en contestar. */
    val network = Executors.newSingleThreadExecutor()

    /** Permiso para compartir pantalla que aún se puede volver a usar (Android 10 a 13). */
    @Volatile
    var grant: Pair<Int, Intent>? = null

    @Volatile
    private var core: Hub? = null
    private lateinit var window: MulliganWindow

    /** Espera a que esté cargado: no usar desde el hilo principal nada más arrancar. */
    val hub: Hub
        get() {
            loaded.await()
            return core ?: error("No se han podido cargar los datos")
        }

    val hubOrNull: Hub? get() = core

    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val publish = Runnable {
        listeners.forEach { it() }
        window.refresh()
    }

    /** Se llaman siempre en el hilo principal. */
    fun listen(listener: () -> Unit) = listeners.add(listener)
    fun unlisten(listener: () -> Unit) = listeners.remove(listener)

    /** Antes de que la app original lea sus datos. */
    @JvmStatic
    fun start(app: Application) {
        try {
            context = app
            window = MulliganWindow(app)
            Migration.run(app.filesDir)
            // Lo que dejó programado Taberna Tracker
            app.getSystemService(JobScheduler::class.java)?.cancel(1)
            background.execute(::load)
            ready = true
            WatchService.start(app)
        } catch (e: Throwable) {
            Log.e(TAG, "No arrancan el mulligan y los paneles", e)
        }
    }

    private fun load() {
        try {
            val dir = File(context.filesDir, Migration.MINE)
            val hub = Hub(dir)
            hub.update { it.copy(autoDecks = false, activeDeckId = null) }
            hub.onChange = {
                main.removeCallbacks(publish)
                main.post(publish)
            }
            hub.onNetwork = { work -> network.execute { runCatching(work).onFailure { Log.w(TAG, "Fallo de red", it) } } }
            hub.loadCards(Hub.newestCards({ context.assets.open("cards.tsv").bufferedReader() }, dir))
            core = hub
            loaded.countDown()
            follow()
            sync()
        } catch (e: Throwable) {
            Log.e(TAG, "No se han podido cargar los datos", e)
        } finally {
            loaded.countDown()
        }
    }

    private val followed = LongArray(3)
    private var decks: List<Deck> = emptyList()
    private var matches: List<MatchRecord> = emptyList()

    /** Recoge los mazos, las partidas y el idioma de la app original si han cambiado. Bloquea. */
    @Synchronized
    fun follow() {
        try {
            val dir = File(context.filesDir, Migration.THEIRS)
            val files = listOf("decks.json", "matches.json", "settings.json").map { File(dir, it) }
            val stamps = files.map { it.lastModified() }
            if (stamps == followed.toList()) return
            if (stamps[0] != followed[0]) decks = if (files[0].exists()) Original.readDecks(files[0].readText()) else emptyList()
            if (stamps[1] != followed[1]) matches = if (files[1].exists()) Original.readMatches(files[1].readText()) else emptyList()
            val language = if (files[2].exists()) Original.language(files[2].readText()) else null
            hub.follow(decks, matches, language)
            stamps.forEachIndexed { i, stamp -> followed[i] = stamp }
        } catch (e: Exception) {
            Log.w(TAG, "No se han podido leer los datos de la app", e)
        }
    }

    /** Pone al día el meta, las guías y las cartas; no hace nada si ya lo están. */
    fun sync() {
        network.execute {
            try {
                if (hub.settings.autoUpdate) hub.refreshAll(freeNetwork = !context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered)
            } catch (e: Exception) {
                Log.w(TAG, "No se ha podido poner al día", e)
            }
        }
    }

    // ---------- Capturas ----------

    @Volatile
    private var lastFrame = 0L

    /** Cada captura leída por la original. Devuelve la misma sin los carteles del mulligan y con los textos en español que entiende. */
    @JvmStatic
    fun onFrame(frame: OcrFrame): OcrFrame {
        if (!ready) return frame
        try {
            val now = System.currentTimeMillis()
            // Empieza a compartir: por si has cambiado un mazo desde la última vez
            if (now - lastFrame > 30_000) {
                background.execute(::follow)
                sync()
            }
            lastFrame = now
            val hidden = window.boxes
            val lines = if (hidden.isEmpty()) frame.b else frame.b.filter { l -> hidden.none { it.contains((l.b + l.d) / 2, (l.c + l.e) / 2) } }
            val mine = lines.map { OcrLine(it.a, it.b, it.c, it.d, it.e) }
            if (core != null && waiting.get() < MAX_WAITING) {
                waiting.incrementAndGet()
                val copy = com.tabernatracker.app.core.OcrFrame(frame.a, mine, frame.c)
                reading.execute {
                    try {
                        read(copy)
                    } catch (e: Throwable) {
                        Log.w(TAG, "Fallo al leer la captura", e)
                    } finally {
                        waiting.decrementAndGet()
                    }
                }
            }
            return OcrFrame(frame.a, lines.mapIndexed { i, l -> Spanish.fix(ScreenRegions.toBoard(mine[i], frame.c))?.let { TheirLine(it, l.b, l.c, l.d, l.e) } ?: l }, frame.c)
        } catch (e: Throwable) {
            Log.w(TAG, "Fallo con la captura", e)
            return frame
        }
    }

    private fun read(frame: com.tabernatracker.app.core.OcrFrame) {
        val hub = core ?: return
        val before = hub.inGame
        hub.onFrame(frame)
        // La original tarda un poco en guardar la partida
        if (before && !hub.inGame) main.postDelayed({ background.execute(::follow) }, 4_000)
        main.post(window::refresh)
    }

    // ---------- Navegación ----------

    private var navigation = WeakReference<Any>(null)
    private var letThrough = false

    /** Al tocar una pestaña de la app original. Devuelve si se abre otra cosa en su lugar. */
    @JvmStatic
    fun onTab(controller: Any, route: String): Boolean {
        if (!ready) return false
        navigation = WeakReference(controller)
        if (route != "stats" || letThrough) {
            letThrough = false
            return false
        }
        return try {
            context.startActivity(Intent(context, PanelActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Throwable) {
            Log.w(TAG, "No se abren los paneles", e)
            false
        }
    }

    /** Abre una pantalla de la app original: «stats», «match/…» o «deck/…». Los nombres son los que tiene dentro de la 1.5.0. */
    fun openOriginal(route: String): Boolean = try {
        val controller = navigation.get()
        val type = Class.forName("E1.I")
        if (controller == null) {
            false
        } else if (route == "stats") {
            letThrough = true
            Class.forName("x3.m").getMethod("b", type, String::class.java).invoke(null, controller, route)
            true
        } else {
            val options = Class.forName("E1.L")
            type.getMethod("k", type, String::class.java, options, Int::class.javaPrimitiveType).invoke(null, controller, route, null, 6)
            true
        }
    } catch (e: Throwable) {
        Log.w(TAG, "No se abre $route", e)
        letThrough = false
        false
    }

    /** La original lo pregunta para ofrecer el permiso de instalar actualizaciones, que esta no usa: así no lo ofrece. */
    @JvmStatic
    @Suppress("UNUSED_PARAMETER")
    fun canInstall(manager: PackageManager): Boolean = true

    /** El botón de buscar actualizaciones: las de la app original no valen para esta. */
    @JvmStatic
    fun openReleases(context: Context) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Throwable) {
            Log.w(TAG, "Sin navegador", e)
        }
    }

    // ---------- Compartir pantalla ----------

    private const val SHARING_SERVICE = "com.stroexd.hsdecktracker.overlay.OverlayService"

    /** La original ya está leyendo la pantalla. */
    val sharing: Boolean
        get() = try {
            @Suppress("DEPRECATION")
            context.getSystemService(ActivityManager::class.java).getRunningServices(50).any { it.service.className == SHARING_SERVICE }
        } catch (e: RuntimeException) {
            false
        }

    fun share(code: Int, data: Intent) {
        context.startForegroundService(
            Intent().setClassName(context, SHARING_SERVICE).putExtra("capture_result_code", code).putExtra("capture_result_data", data),
        )
    }

    fun stopSharing() {
        context.stopService(Intent().setClassName(context, SHARING_SERVICE))
    }

    fun openApp(from: Activity) {
        from.startActivity(Intent().setClassName(context, "com.stroexd.hsdecktracker.MainActivity").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }

    /** Un mazo del meta: la app original pregunta y lo guarda. */
    fun saveDeck(from: Activity, name: String, code: String) {
        from.startActivity(
            Intent(Intent.ACTION_SEND).setClassName(context, "com.stroexd.hsdecktracker.MainActivity").setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "### $name\n$code").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
    }

    fun openAppInfo(from: Activity) {
        from.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
    }

    private const val MAX_WAITING = 6
}
