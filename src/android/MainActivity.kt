package com.tabernatracker.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import com.tabernatracker.app.core.MatchExporter
import com.tabernatracker.app.core.UiApi
import org.json.JSONObject

/** La app en sí: una página local (assets/ui) que habla con [UiApi] y con lo que solo puede hacer Android. */
class MainActivity : Activity() {
    private lateinit var api: UiApi
    private var web: WebView? = null
    private val listener: () -> Unit = { emit("changed", JSONObject()) }
    private var startAfterOverlay = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        api = UiApi(app.hub)
        window.statusBarColor = BACKGROUND
        window.navigationBarColor = BACKGROUND
        val page = try {
            WebView(this)
        } catch (e: RuntimeException) {
            // WebView actualizándose o desactivado
            Log.e(TAG, "WebView no disponible", e)
            setContentView(TextView(this).apply {
                text = "Falta «Android System WebView». Actualízalo o actívalo en Google Play y vuelve a abrir la app."
                setTextColor(Color.WHITE)
                setBackgroundColor(BACKGROUND)
                setPadding(48, 96, 48, 48)
                textSize = 17f
            })
            return
        }
        web = page
        page.setBackgroundColor(BACKGROUND)
        page.settings.javaScriptEnabled = true
        page.settings.textZoom = 100
        page.overScrollMode = WebView.OVER_SCROLL_NEVER
        page.webViewClient = object : WebViewClient() {
            // Nada de fuera se abre dentro de la app
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.url.scheme == "https") runCatching { startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                return true
            }

            override fun onPageFinished(view: WebView, url: String) = handleShared(intent)
        }
        page.addJavascriptInterface(Bridge(), "Native")
        setContentView(page, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        page.loadUrl("file:///android_asset/ui/index.html")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShared(intent)
    }

    /** Códigos de mazo compartidos desde el navegador, Discord… */
    private fun handleShared(intent: Intent?) {
        val text = intent?.takeIf { it.action == Intent.ACTION_SEND }?.getStringExtra(Intent.EXTRA_TEXT) ?: return
        setIntent(Intent(this, MainActivity::class.java))
        emit("shared", JSONObject().put("text", text))
    }

    override fun onResume() {
        super.onResume()
        app.listen(listener)
        app.sync()
        WatchService.start(this)
        web?.onResume()
        emit("changed", JSONObject())
        if (startAfterOverlay) {
            startAfterOverlay = false
            if (Settings.canDrawOverlays(this)) requestCapture()
        }
    }

    /** Copias el mazo en Hearthstone, abres la app y se guarda solo. Android solo deja mirar el portapapeles con la app delante. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || web == null || !app.hub.settings.autoDecks) return
        val clipboard = getSystemService(ClipboardManager::class.java)
        val info = clipboard.primaryClipDescription ?: return
        val memory = getSharedPreferences("portapapeles", MODE_PRIVATE)
        if (!info.hasMimeType("text/*") || info.timestamp == memory.getLong("visto", 0L)) return
        memory.edit().putLong("visto", info.timestamp).apply()
        val text = clipboardText()
        if ("AAE" !in text) return
        val saved = app.hub.importDecks(text)
        if (saved.isNotEmpty()) toast(if (saved.size == 1) "Mazo guardado: ${saved[0].name}" else "Guardados ${saved.size} mazos")
    }

    override fun onPause() {
        app.unlisten(listener)
        web?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        web?.destroy()
        web = null
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val page = web ?: return finish()
        page.evaluateJavascript("window.goBack ? goBack() : false") { handled -> if (handled != "true") finish() }
    }

    private fun emit(event: String, data: JSONObject) {
        val page = web ?: return
        runOnUiThread { page.evaluateJavascript("window.onNative && onNative(${JSONObject.quote(event)}, $data)", null) }
    }

    private fun toast(message: String, error: Boolean = false) = emit("toast", JSONObject().put("text", message).put("error", error))

    /** Métodos que llama la página; llegan en un hilo de WebView. */
    private inner class Bridge {
        @JavascriptInterface
        fun call(method: String, args: String): String = try {
            val input = JSONObject(args)
            (api.handle(method, input) ?: device(method, input)).toString()
        } catch (e: Exception) {
            Log.e(TAG, "Fallo en $method", e)
            JSONObject().put("error", e.message ?: e.javaClass.simpleName).toString()
        }
    }

    private fun device(method: String, args: JSONObject): JSONObject {
        val result = JSONObject().put("ok", true)
        when (method) {
            "device" -> result.put("accessibility", Build.VERSION.SDK_INT >= 30 && TrackerService.isEnabled(this))
                .put("canUseAccessibility", Build.VERSION.SDK_INT >= 30 && TrackerService.isIncluded(this))
                .put("restricted", Build.VERSION.SDK_INT >= 33)
                .put("overlay", Settings.canDrawOverlays(this))
                .put("auto", WatchService.isOn(this)).put("usage", WatchService.hasUsageAccess(this)).put("asksAlways", Build.VERSION.SDK_INT >= 34)
                .put("awake", getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName))
                .put("hearthstone", packageManager.getLaunchIntentForPackage(HEARTHSTONE) != null)
                .put("diagnosticsSize", Diagnostics.size(this))
                .put("version", packageManager.getPackageInfo(packageName, 0).versionName)
            "openAccessibility" -> open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            "autoOn" -> runOnUiThread {
                WatchService.turn(this, true)
                emit("changed", JSONObject())
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_AUTO)
                }
            }
            "autoOff" -> runOnUiThread {
                WatchService.turn(this, false)
                emit("changed", JSONObject())
            }
            "openUsage" -> runOnUiThread { openUsageAccess() }
            "openOverlay" -> open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            "openBattery" -> open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            "openAppInfo" -> runOnUiThread { openAppInfo() }
            "launchGame" -> runOnUiThread { if (!launchHearthstone()) toast("Hearthstone no está instalado en este móvil", true) }
            "startCapture" -> runOnUiThread { startCapture() }
            "stopCapture" -> runOnUiThread { stopService(Intent(this, CaptureService::class.java)) }
            "copy" -> runOnUiThread {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Mazo de Hearthstone", args.optString("text")))
            }
            "paste" -> result.put("text", clipboardText())
            "refreshMeta" -> app.network.execute {
                val error = app.hub.refreshMeta(force = true) ?: app.hub.refreshReport(force = true)
                emit("meta", JSONObject().also { o -> error?.let { o.put("error", it) } })
            }
            "loadGuide" -> app.network.execute {
                val id = args.optString("id")
                val deck = app.hub.deck(id) ?: app.hub.metaDeck(id)
                val error = if (deck == null) "Ese mazo ya no está" else app.hub.refreshGuide(deck, args.optBoolean("force"))
                if (deck != null) app.hub.refreshMatchups(deck)
                emit("guide", JSONObject().put("id", id).also { o -> error?.let { o.put("error", it) } })
            }
            "loadArena" -> app.network.execute {
                val error = app.hub.community.refreshArena(app.hub.db, args.optBoolean("force"))
                emit("arena", JSONObject().also { o -> error?.let { o.put("error", it) } })
            }
            "updateCards" -> app.network.execute {
                val error = app.hub.updateCards()
                emit("cards", JSONObject().also { o -> error?.let { o.put("error", it) } })
            }
            "export" -> runOnUiThread { export(args.optString("kind")) }
            "importBackup" -> runOnUiThread {
                pick(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQUEST_RESTORE)
            }
            "clearDiagnostics" -> Diagnostics.clear(this)
            else -> return JSONObject().put("error", "Orden desconocida: $method")
        }
        return result
    }

    private fun clipboardText(): String {
        val clip = getSystemService(ClipboardManager::class.java).primaryClip ?: return ""
        return if (clip.itemCount > 0) clip.getItemAt(0).coerceToText(this)?.toString().orEmpty() else ""
    }

    private fun open(intent: Intent) = runOnUiThread {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            toast("Tu móvil no tiene esa pantalla de ajustes", true)
        }
    }

    /** No todos los móviles saben ir directos a esta app: entonces se abre la lista. */
    private fun openUsageAccess() {
        try {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:$packageName")))
        } catch (e: RuntimeException) {
            open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
    }

    // ---------- Compartir pantalla ----------

    private fun startCapture() {
        if (!Settings.canDrawOverlays(this)) {
            startAfterOverlay = true
            toast("Activa «Mostrar sobre otras apps» para Taberna Tracker y vuelve aquí")
            open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        } else {
            requestCapture()
        }
    }

    /** Sin notificaciones también funciona: solo se pierde el botón de parar en la barra. */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == REQUEST_NOTIFICATIONS) requestCapture()
    }

    private fun requestCapture() = pick(screenCaptureIntent(), REQUEST_CAPTURE)

    private fun pick(intent: Intent, request: Int) {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, request)
        } catch (e: ActivityNotFoundException) {
            toast("Tu móvil no puede abrir esa pantalla", true)
        }
    }

    // ---------- Archivos ----------

    private fun export(kind: String) {
        val (name, type, request) = when (kind) {
            "csv" -> Triple("partidas-hearthstone.csv", "text/csv", REQUEST_CSV)
            "diagnostics" -> Triple("diagnostico-taberna-tracker.zip", "application/zip", REQUEST_DIAGNOSTICS)
            else -> Triple("copia-taberna-tracker.json", "application/json", REQUEST_BACKUP)
        }
        pick(
            Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type).putExtra(Intent.EXTRA_TITLE, name),
            request,
        )
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQUEST_CAPTURE) {
            if (resultCode != RESULT_OK || data == null) {
                toast("Sin permiso para compartir pantalla no puedo leer la partida", true)
                return
            }
            startSharing(resultCode, data)
            launchHearthstone()
            return
        }
        val uri = data?.data?.takeIf { resultCode == RESULT_OK } ?: return
        app.background.execute {
            try {
                when (requestCode) {
                    REQUEST_RESTORE -> {
                        val text = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                        val (decks, matches) = app.hub.restore(text)
                        toast("Añadidos $decks mazos y $matches partidas")
                    }
                    else -> {
                        contentResolver.openOutputStream(uri, "wt")!!.use { out ->
                            when (requestCode) {
                                REQUEST_DIAGNOSTICS -> Diagnostics.export(this, out)
                                REQUEST_CSV -> out.write(
                                    // La marca inicial hace que Excel abra bien las tildes
                                    ("\uFEFF" + MatchExporter.toCsv(app.hub.matches, app.hub.db, app.hub.settings.language)).toByteArray(),
                                )
                                else -> out.write(app.hub.backup().toByteArray())
                            }
                        }
                        toast("Archivo guardado")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Fallo con el archivo", e)
                toast(if (requestCode == REQUEST_RESTORE) "Ese archivo no es una copia de Taberna Tracker" else "No se ha podido guardar el archivo", true)
            }
        }
    }

    private companion object {
        const val BACKGROUND = 0xFF14111A.toInt()
        const val REQUEST_CAPTURE = 1
        const val REQUEST_NOTIFICATIONS = 2
        const val REQUEST_CSV = 3
        const val REQUEST_BACKUP = 4
        const val REQUEST_DIAGNOSTICS = 5
        const val REQUEST_RESTORE = 6
        const val REQUEST_AUTO = 7
    }
}
