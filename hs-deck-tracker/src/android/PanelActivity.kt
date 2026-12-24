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
import android.view.View
import android.view.WindowInsets
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import com.tabernatracker.app.core.MatchExporter
import com.tabernatracker.app.core.UiApi
import org.json.JSONObject

/** Los paneles: una página local (assets/ui) que habla con [UiApi] y con lo que solo puede hacer Android. */
class PanelActivity : Activity() {
    private var api: UiApi? = null
    private var web: WebView? = null
    private val listener: () -> Unit = { emit("changed", JSONObject()) }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        window.statusBarColor = BACKGROUND
        @Suppress("DEPRECATION")
        window.navigationBarColor = BACKGROUND
        val page = try {
            WebView(this)
        } catch (e: RuntimeException) {
            // WebView actualizándose o desactivado
            Log.e(TAG, "WebView no disponible", e)
            say("Falta «Android System WebView». Actualízalo o actívalo en Google Play y vuelve a abrir la app.")
            return
        }
        web = page
        page.setBackgroundColor(BACKGROUND)
        page.settings.javaScriptEnabled = true
        page.settings.textZoom = 100
        page.overScrollMode = View.OVER_SCROLL_NEVER
        page.webViewClient = object : WebViewClient() {
            // Nada de fuera se abre dentro de la app
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.url.scheme == "https") runCatching { startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                return true
            }
        }
        page.addJavascriptInterface(Bridge(), "Native")
        val frame = FrameLayout(this)
        frame.setBackgroundColor(BACKGROUND)
        frame.addView(page, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Desde Android 15 la ventana llega hasta los bordes: hay que dejar libre el sitio de las barras y del teclado
        frame.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                view.setPadding(i.left, i.top, i.right, i.bottom)
                WindowInsets.CONSUMED
            } else {
                insets
            }
        }
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        setContentView(frame)
        // La página pregunta por los datos nada más cargar: que ya estén
        Plus.background.execute {
            try {
                Plus.follow()
                api = UiApi(Plus.hub)
                runOnUiThread { web?.loadUrl("file:///android_asset/ui/paneles.html") }
            } catch (e: Exception) {
                Log.e(TAG, "Sin datos", e)
                runOnUiThread { say("No se han podido cargar los paneles. Cierra la app del todo y vuelve a abrirla.") }
            }
        }
    }

    private fun say(message: String) = setContentView(TextView(this).apply {
        text = message
        setTextColor(Color.WHITE)
        setBackgroundColor(BACKGROUND)
        setPadding(48, 160, 48, 48)
        textSize = 17f
    })

    /** Abierta desde la notificación no hay nada debajo. */
    private fun leave() {
        if (isTaskRoot) Plus.openApp(this)
        finish()
    }

    override fun onResume() {
        super.onResume()
        Plus.listen(listener)
        Plus.background.execute(Plus::follow)
        Plus.sync()
        WatchService.start(this)
        web?.onResume()
        emit("changed", JSONObject())
    }

    override fun onPause() {
        Plus.unlisten(listener)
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
        page.evaluateJavascript("window.goBack ? goBack() : false") { handled -> if (handled != "true") leave() }
    }

    private fun emit(event: String, data: JSONObject) {
        runOnUiThread { web?.evaluateJavascript("window.onNative && onNative(${JSONObject.quote(event)}, $data)", null) }
    }

    private fun toast(message: String, error: Boolean = false) = emit("toast", JSONObject().put("text", message).put("error", error))

    /** Métodos que llama la página; llegan en un hilo de WebView. */
    private inner class Bridge {
        @JavascriptInterface
        fun call(method: String, args: String): String = try {
            val input = JSONObject(args)
            (api?.handle(method, input) ?: device(method, input)).toString()
        } catch (e: Exception) {
            Log.e(TAG, "Fallo en $method", e)
            JSONObject().put("error", e.message ?: e.javaClass.simpleName).toString()
        }
    }

    private fun device(method: String, args: JSONObject): JSONObject {
        val result = JSONObject().put("ok", true)
        when (method) {
            "device" -> result.put("restricted", Build.VERSION.SDK_INT >= 33)
                .put("overlay", Settings.canDrawOverlays(this))
                .put("auto", WatchService.isOn(this)).put("usage", WatchService.hasUsageAccess(this)).put("asksAlways", Build.VERSION.SDK_INT >= 34)
                .put("awake", getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName))
                .put("version", packageManager.getPackageInfo(packageName, 0).versionName)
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
            "openAppInfo" -> runOnUiThread { Plus.openAppInfo(this) }
            "openApp" -> runOnUiThread { leave() }
            "openOriginal" -> runOnUiThread {
                if (Plus.openOriginal(args.optString("route"))) finish() else toast("Abre primero la app, entra en Paneles y prueba otra vez", true)
            }
            "saveDeck" -> runOnUiThread {
                Plus.saveDeck(this, args.optString("name"), args.optString("code"))
                finish()
            }
            "copy" -> runOnUiThread {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Mazo de Hearthstone", args.optString("text")))
            }
            "refreshMeta" -> Plus.network.execute {
                val error = Plus.hub.refreshMeta(force = true) ?: Plus.hub.refreshReport(force = true)
                emit("meta", JSONObject().also { o -> error?.let { o.put("error", it) } })
            }
            "loadGuide" -> Plus.network.execute {
                val id = args.optString("id")
                val hub = Plus.hub
                val deck = hub.deck(id) ?: hub.metaDeck(id)
                val error = if (deck == null) "Ese mazo ya no está" else hub.refreshGuide(deck, args.optBoolean("force"))
                if (deck != null) hub.refreshMatchups(deck)
                emit("guide", JSONObject().put("id", id).also { o -> error?.let { o.put("error", it) } })
            }
            "loadArena" -> Plus.network.execute {
                val error = Plus.hub.community.refreshArena(Plus.hub.db, args.optBoolean("force"))
                emit("arena", JSONObject().also { o -> error?.let { o.put("error", it) } })
            }
            "updateCards" -> Plus.network.execute {
                val error = Plus.hub.updateCards()
                emit("cards", JSONObject().also { o -> error?.let { o.put("error", it) } })
            }
            "export" -> runOnUiThread { export() }
            else -> return JSONObject().put("error", "Orden desconocida: $method")
        }
        return result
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

    // ---------- Exportar ----------

    private fun export() {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(
                Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/csv").putExtra(Intent.EXTRA_TITLE, "partidas-hearthstone.csv"),
                REQUEST_CSV,
            )
        } catch (e: ActivityNotFoundException) {
            toast("Tu móvil no puede abrir esa pantalla", true)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data?.takeIf { resultCode == RESULT_OK && requestCode == REQUEST_CSV } ?: return
        Plus.background.execute {
            try {
                val hub = Plus.hub
                contentResolver.openOutputStream(uri, "wt")!!.use { out ->
                    // La marca inicial hace que Excel abra bien las tildes
                    out.write(("\uFEFF" + MatchExporter.toCsv(hub.matches, hub.db, hub.settings.language)).toByteArray())
                }
                toast("Archivo guardado")
            } catch (e: Exception) {
                Log.e(TAG, "Fallo con el archivo", e)
                toast("No se ha podido guardar el archivo", true)
            }
        }
    }

    private companion object {
        const val BACKGROUND = 0xFF14111A.toInt()
        const val REQUEST_CSV = 3
        const val REQUEST_AUTO = 7
    }
}
