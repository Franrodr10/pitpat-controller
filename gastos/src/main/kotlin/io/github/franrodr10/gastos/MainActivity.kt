package io.github.franrodr10.gastos

import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateOf
import io.github.franrodr10.gastos.ui.Pantalla

class MainActivity : ComponentActivity() {
    private val modelo: ModeloVista by viewModels()
    private val abierta = mutableStateOf(false)
    private var preguntando = false
    private var salida = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Los movimientos no se ven en la lista de apps recientes.
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false) else window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        abierta.value = ultimaApertura.let { it > 0 && SystemClock.elapsedRealtime() - it < MARGEN } || !hayQuePedirHuella()
        if (savedInstanceState == null) modelo.volver(intent)
        setContent { Pantalla(modelo, abierta.value, ::pedirHuella, ::abrirWeb) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        modelo.volver(intent)
    }

    override fun onStart() {
        super.onStart()
        // Ir al banco y volver no debería pedir la huella otra vez; dejar la app un rato, sí.
        val fuera = if (salida == 0L) 0 else SystemClock.elapsedRealtime() - salida
        val enElBanco = (application as GastosApp).ajustes.enCurso != null
        if (fuera > (if (enElBanco) MARGEN_BANCO else MARGEN) && hayQuePedirHuella()) abierta.value = false
        if (!abierta.value) pedirHuella()
        modelo.alAbrir()
    }

    override fun onStop() {
        super.onStop()
        if (abierta.value) { salida = SystemClock.elapsedRealtime(); ultimaApertura = salida }
    }

    /** Sin bloqueo de pantalla en el móvil no hay huella que pedir. */
    private fun hayQuePedirHuella() = (application as GastosApp).ajustes.bloqueo && getSystemService(KeyguardManager::class.java).isDeviceSecure

    private fun pedirHuella() {
        if (abierta.value || preguntando) return
        if (!hayQuePedirHuella()) { abierta.value = true; return }
        preguntando = true
        val pregunta = BiometricPrompt.Builder(this).setTitle("Abrir Gastos").setConfirmationRequired(false).apply {
            if (Build.VERSION.SDK_INT >= 30) setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            else @Suppress("DEPRECATION") setDeviceCredentialAllowed(true)
        }.build()
        pregunta.authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) { preguntando = false; abierta.value = true }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) { preguntando = false }
        })
    }

    /** Abre la web en una pestaña del navegador de Fran, donde él ve la dirección. La app no puede leer lo que escribe ahí. */
    private fun abrirWeb(direccion: String) {
        val intento = Intent(Intent.ACTION_VIEW, Uri.parse(direccion))
        intento.putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })
        runCatching { startActivity(intento) }
    }

    private companion object {
        const val MARGEN = 60_000L
        const val MARGEN_BANCO = 10 * 60_000L
        /** Sobrevive a que Android rehaga la pantalla, pero no a que cierre la app. */
        var ultimaApertura = 0L
    }
}
