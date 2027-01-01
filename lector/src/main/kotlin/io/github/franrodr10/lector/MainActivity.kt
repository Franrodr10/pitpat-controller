package io.github.franrodr10.lector

import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.franrodr10.comun.Franja
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.comun.Titulo
import io.github.franrodr10.comun.tipografia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(guardado: Bundle?) {
        super.onCreate(guardado)
        enableEdgeToEdge()
        setContent {
            val oscuro = isSystemInDarkTheme()
            val colores = if (oscuro) darkColorScheme(primary = Color(0xFF7FCFCB), onPrimary = Color(0xFF00302F), background = Color(0xFF0E1414), surface = Color(0xFF0E1414), surfaceContainerHigh = Color(0xFF1D2727), onSurfaceVariant = Color(0xFFA9B7B6), outlineVariant = Color(0xFF2D3A39))
                else lightColorScheme(primary = Color(0xFF0B5A5E), background = Color(0xFFF5F7F7), surface = Color(0xFFF5F7F7), surfaceContainerHigh = Color.White, onSurfaceVariant = Color(0xFF526160), outlineVariant = Color(0xFFD3DBDA))
            MaterialTheme(colores, typography = tipografia()) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Pantalla(oscuro, ::darPermiso) }
            }
        }
    }

    private fun darPermiso() {
        val directo = if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(this, Oido::class.java).flattenToString()) else null
        if (directo == null || runCatching { startActivity(directo) }.isFailure) startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }
}

@Composable
private fun Pantalla(oscuro: Boolean, darPermiso: () -> Unit) {
    val contexto = androidx.compose.ui.platform.LocalContext.current
    var estado by androidx.compose.runtime.remember { mutableStateOf<Estado?>(null) }
    var borrar by rememberSaveable { mutableStateOf(false) }
    val vida = LocalLifecycleOwner.current
    LaunchedEffect(vida) { vida.repeatOnLifecycle(Lifecycle.State.RESUMED) { while (true) { estado = withContext(Dispatchers.IO) { Estado.de(contexto) }; delay(2000) } } }
    val e = estado ?: return
    val fondo = if (oscuro) Color(0xFF3A2E15) else Color(0xFFFCEFD6); val tinta = if (oscuro) Color(0xFFF3C77A) else Color(0xFF7A4B00)

    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        Titulo(
            when { !e.permiso -> "Falta un permiso"; !e.conectado -> "Arrancando"; else -> "Leyendo avisos" },
            "Guarda los avisos de Sabadell y de Google Wallet para que Gastos los convierta en movimientos. No hace falta volver a abrir esta app.",
        )
        Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(12.dp)) {
            if (!e.permiso) {
                Franja("Android tiene que dejarle leer las notificaciones. En la pantalla que se abre, activa «Lector de avisos».", fondo, tinta)
                Button(darPermiso) { Text("Dar el permiso") }
            } else if (!e.textosCompletos) Franja(
                if (e.tapados == 0) "Android puede tapar los avisos que lleven el número de la tarjeta. Se arregla con el paso del ordenador." else "Android ha tapado ${e.tapados} avisos. Falta el paso del ordenador.", fondo, tinta,
            )
            Dato("Último aviso guardado", e.ultimo?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEEE d 'de' MMMM, H:mm", Locale.forLanguageTag("es-ES"))) } ?: "Ninguno todavía")
            Dato("De Sabadell", "${e.deSabadell}")
            Dato("De Google Wallet", "${e.deWallet}")
            if (e.codigos > 0) Dato("Con códigos de seguridad, no guardados", "${e.codigos}")
            Secundario("Los avisos de las demás apps no se leen. Esta app no tiene acceso a internet y solo Gastos puede ver lo que guarda.", Modifier.padding(top = 8.dp))
        }
        if (e.ultimo != null) TextButton({ borrar = true }, Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) { Text("Borrar lo guardado", color = MaterialTheme.colorScheme.error) }
        Secundario("Versión ${BuildConfig.VERSION_NAME}", Modifier.padding(horizontal = MARGEN, vertical = 12.dp))
    }
    if (borrar) AlertDialog(
        { borrar = false }, title = { Text("¿Borrar los avisos?") }, text = { Text("Los movimientos que ya estén en Gastos se quedan.") },
        confirmButton = { TextButton({ borrar = false; Almacen.de(contexto).borrar() }) { Text("Borrar", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ borrar = false }) { Text("Cancelar") } },
    )
}

@Composable
private fun Dato(nombre: String, valor: String) = Column(Modifier.fillMaxWidth()) {
    Secundario(nombre)
    Text(valor, style = MaterialTheme.typography.bodyLarge)
    HorizontalDivider(Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
}
