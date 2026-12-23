// Derivado en parte de "HS Deck Tracker for Android" (© stroexd y colaboradores, GPL-3.0). Modificado en diciembre de 2026.
package com.tabernatracker.app

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager

/**
 * Seguimiento automático: al abrirse Hearthstone aparece la ventana y se lee la pantalla con capturas de accesibilidad,
 * sin aviso de compartir pantalla. Solo mira qué app está delante; nunca lee el contenido de otras apps.
 */
class TrackerService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var overlay: OverlayWindow? = null
    private var loop: ScreenLoop? = null
    private var passing: Set<String> = emptySet()

    @Volatile
    private var inFront = false
    private val endSession = Runnable { stopSession() }

    override fun onServiceConnected() {
        // Barra del sistema, teclados y permisos salen encima de Hearthstone sin que se haya cerrado
        passing = setOf(packageName, "android", "com.android.systemui", "com.android.permissioncontroller", "com.google.android.permissioncontroller") +
            getSystemService(InputMethodManager::class.java).enabledInputMethodList.map { it.packageName }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val name = event.packageName?.toString() ?: return
        when {
            name == HEARTHSTONE -> setInFront(true)
            name == packageName && event.className?.toString() == MainActivity::class.java.name -> setInFront(false)
            name in passing -> Unit
            else -> setInFront(false)
        }
    }

    private fun setInFront(value: Boolean) {
        if (value == inFront) return
        inFront = value
        if (value) {
            handler.removeCallbacks(endSession)
            startSession()
        } else {
            overlay?.hide()
            // La partida aguanta un vistazo rápido a otra app
            handler.postDelayed(endSession, SESSION_TIMEOUT_MS)
        }
    }

    private fun startSession() {
        if (Build.VERSION.SDK_INT < 30) return
        // Si ya se está compartiendo pantalla, sigue ese modo
        if (loop == null && app.hub.capture.active) return
        val window = overlay ?: OverlayWindow(this, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, onHide = {}).also { overlay = it }
        window.show()
        if (loop == null) {
            lateinit var started: ScreenLoop
            started = ScreenLoop(
                this, AccessibilitySource(this), isActive = { inFront }, mask = { window.covered },
                onStopped = { handler.post { if (loop === started) loop = null } },
            )
            loop = started
            started.start()
        }
    }

    private fun stopSession() {
        loop?.stop()
        loop = null
        overlay?.destroy()
        overlay = null
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        handler.removeCallbacks(endSession)
        stopSession()
        super.onDestroy()
    }

    companion object {
        private const val SESSION_TIMEOUT_MS = 10 * 60_000L

        /** La edición «compartir pantalla» no lleva este servicio. */
        fun isIncluded(context: Context): Boolean =
            context.packageManager.resolveService(Intent(context, TrackerService::class.java), 0) != null

        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val component = ComponentName(context, TrackerService::class.java)
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == component }
        }
    }
}

/** Seguimiento compartiendo pantalla, para quien no pueda o no quiera usar la accesibilidad. */
class CaptureService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var overlay: OverlayWindow? = null

    @Volatile
    private var loop: ScreenLoop? = null

    @Volatile
    private var inFront = true

    /** Con otra app delante, ni ventana ni capturas; al volver a Hearthstone sigue donde estaba. */
    fun setInFront(value: Boolean) {
        if (value == inFront) return
        inFront = value
        if (value) overlay?.show() else overlay?.hide()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHOW -> {
                inFront = true
                overlay?.show()
                return START_NOT_STICKY
            }
            ACTION_START -> Unit
            else -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        val code = intent.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED)
        val data: Intent? = if (Build.VERSION.SDK_INT >= 34) {
            intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_DATA)
        }
        try {
            // Android 14 exige estar en primer plano antes de pedir la captura
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else {
                startForeground(NOTIFICATION_ID, notification())
            }
            val projection = data?.let { getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, it) }
            if (projection == null || !Settings.canDrawOverlays(this)) {
                stopSelf()
                return START_NOT_STICKY
            }
            loop?.stop()
            inFront = true
            val window = overlay ?: OverlayWindow(this, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, onHide = {}).also { overlay = it }
            window.show()
            lateinit var started: ScreenLoop
            started = ScreenLoop(
                this, ProjectionSource(this, projection), isActive = { inFront }, mask = { window.covered },
                onStopped = { handler.post { if (loop === started) stopSelf() } },
            )
            loop = started
            current = this
            started.start()
        } catch (e: RuntimeException) {
            Log.e(TAG, "No se puede compartir la pantalla", e)
            // El permiso guardado ya no vale: se pide otra vez
            app.grant = null
            if (intent.getBooleanExtra(EXTRA_REUSED, false)) runCatching { startActivity(AskActivity.intent(this)) }
            else app.hub.capture.error = "No se ha podido compartir la pantalla"
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Seguimiento de partidas", NotificationManager.IMPORTANCE_LOW),
        )
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags)
        val show = PendingIntent.getService(this, 1, Intent(this, CaptureService::class.java).setAction(ACTION_SHOW), flags)
        val stop = PendingIntent.getService(this, 2, Intent(this, CaptureService::class.java).setAction(ACTION_STOP), flags)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Taberna Tracker")
            .setContentText("Leyendo Hearthstone")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Mostrar ventana", show).build())
            .addAction(Notification.Action.Builder(null, "Parar", stop).build())
            .build()
    }

    override fun onDestroy() {
        if (current === this) current = null
        val running = loop
        loop = null
        running?.stop()
        overlay?.destroy()
        overlay = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.tabernatracker.app.START"
        const val ACTION_STOP = "com.tabernatracker.app.STOP"
        const val ACTION_SHOW = "com.tabernatracker.app.SHOW"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val EXTRA_REUSED = "reused"

        @Volatile
        var current: CaptureService? = null
            private set
        val sharing: Boolean get() = current?.loop != null
        private const val CHANNEL = "seguimiento"
        private const val NOTIFICATION_ID = 7
    }
}
