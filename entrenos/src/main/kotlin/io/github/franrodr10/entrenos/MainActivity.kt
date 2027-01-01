package io.github.franrodr10.entrenos

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import io.github.franrodr10.entrenos.ui.Pantalla

class MainActivity : ComponentActivity() {
    private val modelo: ModeloVista by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) leer(intent)
        setContent { Pantalla(modelo) }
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
