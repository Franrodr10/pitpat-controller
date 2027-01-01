package io.github.franrodr10.gastos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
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
    COMPROBAR("Comprobar", Icons.Filled.CheckCircle),
    AJUSTES("Ajustes", Icons.Filled.Settings),
}

@Composable
fun Pantalla(modelo: ModeloVista, abierta: Boolean, pedirHuella: () -> Unit, abrirWeb: (String) -> Unit) = Tema {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (!abierta) return@Surface Cerrada(pedirHuella)
        val datos by modelo.datos.collectAsStateWithLifecycle()
        val situacion by modelo.situacion.collectAsStateWithLifecycle()
        val d = datos ?: return@Surface
        var conectando by rememberSaveable { mutableStateOf(false) }
        var seccion by rememberSaveable { mutableStateOf(Seccion.MOVIMIENTOS) }

        if (d.conexiones.isEmpty() && d.movimientos.isEmpty()) {
            Alta(modelo, situacion, abrirWeb, alCerrar = null)
        } else if (conectando) {
            BackHandler { conectando = false }
            Alta(modelo, situacion, abrirWeb, alCerrar = { conectando = false }, conexiones = d.conexiones.size)
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        Seccion.entries.forEach { s ->
                            NavigationBarItem(seccion == s, { seccion = s }, icon = { Icon(s.icono, null) }, label = { Text(s.texto) })
                        }
                    }
                },
            ) { margen ->
                Box(Modifier.padding(margen)) {
                    when (seccion) {
                        Seccion.MOVIMIENTOS -> PantallaMovimientos(d, situacion, modelo::actualizar, renovar = { seccion = Seccion.AJUSTES })
                        Seccion.COMPROBAR -> PantallaComprobar(d, modelo)
                        Seccion.AJUSTES -> PantallaAjustes(d, situacion, modelo, conectarOtro = { conectando = true }, abrirWeb = abrirWeb)
                    }
                    if (situacion.ocupado != null) Trabajando(situacion.ocupado!!, Modifier.align(Alignment.BottomCenter))
                }
            }
        }

        situacion.aviso?.let { aviso ->
            AlertDialog(
                onDismissRequest = modelo::cerrarAviso, title = { Text(aviso.titulo) }, text = { Text(aviso.texto) },
                confirmButton = { TextButton(modelo::cerrarAviso) { Text("Entendido") } },
            )
        }
        if (situacion.archivoClave != null && situacion.aviso == null) {
            AlertDialog(
                onDismissRequest = modelo::conservarArchivoClave,
                title = { Text("Clave guardada") },
                text = { Text("Ya está en el almacén seguro del móvil. El archivo de Descargas sobra: quien lo tuviera podría hacerse pasar por tu app. Si un día reinstalas, se crea otro en unos minutos.") },
                confirmButton = { TextButton(modelo::borrarArchivoClave) { Text("Borrar el archivo") } },
                dismissButton = { TextButton(modelo::conservarArchivoClave) { Text("Conservarlo") } },
            )
        }
    }
}

@Composable
internal fun Trabajando(que: String, modifier: Modifier = Modifier) {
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
