package io.github.franrodr10.gastos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.franrodr10.gastos.ModeloVista

private enum class Seccion(val texto: String, val icono: ImageVector) {
    MOVIMIENTOS("Movimientos", Icons.AutoMirrored.Filled.List),
    LISTADO("Listado", Icons.Filled.DateRange),
    AVISOS("Avisos", Icons.Filled.Notifications),
    AJUSTES("Ajustes", Icons.Filled.Settings),
}

@Composable
fun Pantalla(modelo: ModeloVista, abierta: Boolean, pedirHuella: () -> Unit) = Tema {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (!abierta) return@Surface Cerrada(pedirHuella)
        val datos by modelo.datos.collectAsStateWithLifecycle()
        val lector by modelo.lector.collectAsStateWithLifecycle()
        val ocupado by modelo.ocupado.collectAsStateWithLifecycle()
        val mensaje by modelo.mensaje.collectAsStateWithLifecycle()
        val previsto by modelo.previsto.collectAsStateWithLifecycle()
        val d = datos ?: return@Surface
        var seccion by rememberSaveable { mutableStateOf(Seccion.MOVIMIENTOS) }
        // Un listado compartido desde otra app lleva directo a su resumen.
        LaunchedEffect(previsto != null) { if (previsto != null) seccion = Seccion.LISTADO }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    Seccion.entries.forEach { s -> NavigationBarItem(seccion == s, { seccion = s }, icon = { Icon(s.icono, null) }, label = { Text(s.texto, maxLines = 1) }) }
                }
            },
        ) { margen ->
            Box(Modifier.padding(margen)) {
                when (seccion) {
                    Seccion.MOVIMIENTOS -> PantallaMovimientos(d, lector, irListado = { seccion = Seccion.LISTADO }, irAjustes = { seccion = Seccion.AJUSTES })
                    Seccion.LISTADO -> PantallaListado(d, previsto, ocupado != null, modelo)
                    Seccion.AVISOS -> PantallaAvisos(d)
                    Seccion.AJUSTES -> PantallaAjustes(lector, ocupado != null, modelo)
                }
                ocupado?.let { Trabajando(it, Modifier.align(Alignment.BottomCenter)) }
            }
        }
        mensaje?.let { m ->
            AlertDialog({ modelo.mensaje.value = null }, title = { Text(m.titulo) }, text = { Text(m.texto) }, confirmButton = { TextButton({ modelo.mensaje.value = null }) { Text("Entendido") } })
        }
    }
}

@Composable
private fun Trabajando(que: String, modifier: Modifier = Modifier) {
    Surface(modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.primaryContainer) {
        Column {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("$que…", Modifier.padding(horizontal = 20.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Cerrada(pedirHuella: () -> Unit) {
    Column(Modifier.fillMaxSize(), Arrangement.spacedBy(20.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Icon(Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.primary)
        Text("Gastos está cerrada", style = MaterialTheme.typography.titleMedium)
        Button(pedirHuella) { Text("Abrir con la huella") }
    }
}
