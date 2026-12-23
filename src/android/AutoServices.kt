package com.tabernatracker.app

import android.app.Activity
import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.inputmethod.InputMethodManager
import com.tabernatracker.app.core.AppEvent
import com.tabernatracker.app.core.AutoStart

/**
 * Espera a que se abra Hearthstone y pone en marcha el seguimiento sin tener que abrir esta app. Mira el nombre de la app que hay
 * delante (permiso de «acceso a datos de uso»), solo con la pantalla encendida, y no guarda nada de las demás.
 */
class WatchService : Service() {
    private val thread = HandlerThread("espera").apply { start() }
    private val handler = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private lateinit var auto: AutoStart
    private var from = 0L
    private val poll = Runnable { check() }
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            handler.removeCallbacks(poll)
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                handler.post { apply(auto.onScreenOff(System.currentTimeMillis(), CaptureService.sharing)) }
            } else {
                handler.post(poll)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val passing = setOf(packageName, "android", "com.android.systemui", "com.android.permissioncontroller", "com.google.android.permissioncontroller") +
            getSystemService(InputMethodManager::class.java).enabledInputMethodList.map { it.packageName }
        auto = AutoStart(HEARTHSTONE, passing)
        // Por si el juego ya estaba abierto
        from = System.currentTimeMillis() - LOOK_BACK_MS
        registerReceiver(
            screen,
            IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            },
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notification())
            }
        } catch (e: RuntimeException) {
            Log.e(TAG, "No se puede esperar a Hearthstone", e)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!isReady(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        instance = this
        handler.removeCallbacks(poll)
        handler.post(poll)
        return START_STICKY
    }

    private fun check() {
        handler.removeCallbacks(poll)
        if (!getSystemService(PowerManager::class.java).isInteractive) return
        try {
            apply(auto.onEvents(events(), System.currentTimeMillis(), CaptureService.sharing))
        } catch (e: RuntimeException) {
            Log.w(TAG, "No se puede mirar qué app hay delante", e)
        }
        handler.postDelayed(poll, if (auto.inFront) PLAYING_MS else WAITING_MS)
    }

    private fun events(): List<AppEvent> {
        val now = System.currentTimeMillis()
        // Si se ha atrasado el reloj del móvil, no hay que esperar a que vuelva a esa hora
        if (from > now) from = now - 10_000
        val found = getSystemService(UsageStatsManager::class.java).queryEvents(from, now + 1_000) ?: return emptyList()
        val list = ArrayList<AppEvent>()
        val event = UsageEvents.Event()
        while (found.hasNextEvent()) {
            found.getNextEvent(event)
            from = maxOf(from, event.timeStamp)
            val shown = event.eventType == EVENT_RESUMED
            if (!shown && event.eventType != EVENT_STOPPED) continue
            list += AppEvent(event.packageName.orEmpty(), event.className.orEmpty(), shown)
        }
        return list
    }

    private fun apply(step: AutoStart.Step) {
        when (step) {
            AutoStart.Step.NONE -> Unit
            AutoStart.Step.START -> main.post { begin() }
            AutoStart.Step.RESUME -> main.post { CaptureService.current?.setInFront(true) }
            AutoStart.Step.PAUSE -> main.post { CaptureService.current?.setInFront(false) }
            AutoStart.Step.END -> main.post { stopService(Intent(this, CaptureService::class.java)) }
        }
    }

    /** Hearthstone está delante: a leer. Con un permiso que aún vale no se pregunta nada; si no, sale el aviso de Android. */
    private fun begin() {
        if (CaptureService.sharing || TrackerService.isEnabled(this)) return
        val grant = app.grant
        if (grant != null) {
            startSharing(grant.first, Intent(grant.second), reused = true)
            return
        }
        val asked = SystemClock.elapsedRealtime()
        try {
            startActivity(AskActivity.intent(this))
        } catch (e: RuntimeException) {
            Log.w(TAG, "No se puede preguntar", e)
        }
        // Algunas marcas no dejan que salga solo: queda una notificación que tocar
        main.postDelayed({
            if (AskActivity.shownAt < asked && !CaptureService.sharing) getSystemService(NotificationManager::class.java).notify(ASK_ID, askNotification())
        }, ASK_WAIT_MS)
    }

    private fun askNotification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(ASK_CHANNEL, "Hearthstone abierto", NotificationManager.IMPORTANCE_HIGH),
        )
        val open = PendingIntent.getActivity(this, 4, AskActivity.intent(this), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, ASK_CHANNEL).setSmallIcon(R.drawable.ic_stat).setContentTitle("¿Abro el tracker?")
            .setContentText("Toca para ver tu mazo encima de Hearthstone").setContentIntent(open).setAutoCancel(true).setTimeoutAfter(60_000).build()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Esperar a Hearthstone", NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) },
        )
        val open = PendingIntent.getActivity(
            this, 3, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat).setContentTitle("Taberna Tracker")
            .setContentText("Se abrirá cuando entres en Hearthstone").setOngoing(true).setContentIntent(open).build()
    }

    override fun onDestroy() {
        instance = null
        runCatching { unregisterReceiver(screen) }
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
        super.onDestroy()
    }

    companion object {
        private const val EVENT_RESUMED = 1
        private const val EVENT_STOPPED = 23
        private const val WAITING_MS = 1_500L
        private const val PLAYING_MS = 2_000L
        private const val LOOK_BACK_MS = 3 * 60 * 60_000L
        private const val ASK_WAIT_MS = 2_500L
        private const val CHANNEL = "espera"
        private const val ASK_CHANNEL = "abrir"
        private const val NOTIFICATION_ID = 8
        const val ASK_ID = 9

        @Volatile
        private var instance: WatchService? = null

        private fun memory(context: Context) = context.getSharedPreferences("abrir-solo", Context.MODE_PRIVATE)
        fun isOn(context: Context): Boolean = memory(context).getBoolean("on", false)

        fun hasUsageAccess(context: Context): Boolean {
            val ops = context.getSystemService(AppOpsManager::class.java)
            @Suppress("DEPRECATION")
            return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
        }

        fun isReady(context: Context): Boolean = isOn(context) && hasUsageAccess(context) && Settings.canDrawOverlays(context)

        fun turn(context: Context, on: Boolean) {
            memory(context).edit().putBoolean("on", on).apply()
            if (on) {
                start(context)
            } else {
                context.stopService(Intent(context, WatchService::class.java))
                // Ya nadie avisará de que Hearthstone vuelve a estar delante
                CaptureService.current?.setInFront(true)
            }
        }

        /** No hace nada si está apagado, si falta un permiso o si ya está esperando. */
        fun start(context: Context) {
            if (instance != null || !isReady(context)) return
            try {
                context.startForegroundService(Intent(context, WatchService::class.java))
            } catch (e: RuntimeException) {
                Log.w(TAG, "Ahora no se puede esperar a Hearthstone", e)
            }
        }

        fun declined() {
            instance?.let { service -> service.handler.post { service.auto.onDeclined() } }
        }
    }
}

/** Sin nada que ver: solo pide compartir la pantalla encima de Hearthstone y se quita. */
class AskActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        shownAt = SystemClock.elapsedRealtime()
        getSystemService(NotificationManager::class.java).cancel(WatchService.ASK_ID)
        if (savedInstanceState != null) return
        if (CaptureService.sharing) {
            finish()
            return
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(screenCaptureIntent(), 1)
        } catch (e: RuntimeException) {
            Log.w(TAG, "No se puede pedir la pantalla", e)
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (resultCode == RESULT_OK && data != null) startSharing(resultCode, data) else WatchService.declined()
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    companion object {
        @Volatile
        var shownAt = 0L
            private set

        fun intent(context: Context): Intent = Intent(context, AskActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
    }
}

/** Tras reiniciar el móvil o actualizar la app, se vuelve a esperar a Hearthstone. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) WatchService.start(context)
    }
}

/** El permiso de Android para compartir la pantalla. Desde Android 14 se pide directamente la pantalla entera, sin tener que elegirla. */
fun Context.screenCaptureIntent(): Intent {
    val manager = getSystemService(MediaProjectionManager::class.java)
    return if (Build.VERSION.SDK_INT >= 34) manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()) else manager.createScreenCaptureIntent()
}

fun Context.startSharing(code: Int, data: Intent, reused: Boolean = false) {
    // Hasta Android 13 el mismo permiso vale mientras la app siga viva; desde el 14, una sola vez
    if (Build.VERSION.SDK_INT in 29..33 && !reused) app.grant = code to Intent(data)
    try {
        startForegroundService(
            Intent(this, CaptureService::class.java).setAction(CaptureService.ACTION_START)
                .putExtra(CaptureService.EXTRA_CODE, code).putExtra(CaptureService.EXTRA_DATA, data).putExtra(CaptureService.EXTRA_REUSED, reused),
        )
    } catch (e: RuntimeException) {
        Log.e(TAG, "No arranca el seguimiento", e)
        app.hub.capture.error = "Android no ha dejado empezar. Abre la app y toca «Compartir pantalla y jugar»."
    }
}
