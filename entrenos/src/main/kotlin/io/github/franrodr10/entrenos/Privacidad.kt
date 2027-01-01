package io.github.franrodr10.entrenos

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Titulo
import io.github.franrodr10.entrenos.ui.Tema

/** La explicación que Android enseña al pedir permiso para leer los pasos. */
class Privacidad : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            Tema {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.systemBarsPadding()) {
                        Titulo("Tus pasos", "Entrenos lee cuántos pasos das cada día para ajustar la comida y las propuestas. No lee nada más de tu salud ni escribe nada.")
                        Text("Se guardan solo en este móvil: la app no tiene acceso a internet. Puedes dejar de contarlos en Ajustes, y entonces se borran.", Modifier.padding(horizontal = MARGEN), style = MaterialTheme.typography.bodyLarge)
                        Button({ finish() }, Modifier.padding(horizontal = MARGEN, vertical = 20.dp)) { Text("Entendido") }
                    }
                }
            }
        }
    }
}
