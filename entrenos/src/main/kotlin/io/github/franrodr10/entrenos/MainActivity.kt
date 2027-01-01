package io.github.franrodr10.entrenos

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.franrodr10.entrenos.ui.Pantalla
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val modelo: ModeloVista by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) leer(intent)
        setContent { Pantalla(modelo) }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { delay(60_000); modelo.refrescarPasos() } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        leer(intent)
    }

    override fun onStart() {
        super.onStart()
        modelo.alAbrir()
    }

    private fun leer(intento: Intent) {
        if (intento.hasExtra(Recordatorio.REGISTRAR) && intento.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            modelo.registrar.value = intento.getLongExtra(Recordatorio.REGISTRAR, 0)
        }
    }
}
