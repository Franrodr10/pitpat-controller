package io.github.franrodr10.entrenos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.franrodr10.entrenos.ModeloVista
import io.github.franrodr10.entrenos.R

private enum class Seccion(val texto: String) { HOY("Hoy"), SEMANA("Semana"), PROGRESO("Progreso"), DIETA("Dieta"), AJUSTES("Ajustes") }

/** Lo que se abre encima de las secciones. */
sealed interface Encima {
    data class Registrar(val planificada: Long? = null, val hecha: Long? = null) : Encima
    data object Propuestas : Encima
}

@Composable
private fun icono(s: Seccion): Painter = when (s) {
    Seccion.HOY -> rememberVectorPainter(Icons.Filled.Home)
    Seccion.SEMANA -> rememberVectorPainter(Icons.Filled.DateRange)
    Seccion.PROGRESO -> painterResource(R.drawable.ic_progreso)
    Seccion.DIETA -> rememberVectorPainter(Icons.Filled.Favorite)
    Seccion.AJUSTES -> rememberVectorPainter(Icons.Filled.Settings)
}

@Composable
fun Pantalla(modelo: ModeloVista) = Tema {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        val datos by modelo.datos.collectAsStateWithLifecycle()
        val aviso by modelo.aviso.collectAsStateWithLifecycle()
        val ocupado by modelo.ocupado.collectAsStateWithLifecycle()
        val pedida by modelo.registrar.collectAsStateWithLifecycle()
        val d = datos ?: return@Surface
        var seccion by rememberSaveable { mutableStateOf(Seccion.HOY) }
        var registro by rememberSaveable { mutableStateOf<String?>(null) }
        fun abrir(e: Encima?) { registro = when (e) { null -> null; Encima.Propuestas -> "propuestas"; is Encima.Registrar -> "${e.planificada ?: ""}|${e.hecha ?: ""}" } }

        LaunchedEffect(pedida, d.ajustes.meta) {
            pedida?.let { id ->
                if (d.ajustes.meta != null) {
                    if (d.planificadas.any { it.id == id && !it.hecha }) abrir(Encima.Registrar(planificada = id))
                    modelo.registrar.value = null
                }
            }
        }

        when {
            d.ajustes.meta == null -> Principio(modelo)
            !d.ajustes.semanaRevisada -> RevisarSemana(d, modelo)
            registro == "propuestas" -> { BackHandler { registro = null }; PantallaPropuestas(d, modelo) { registro = null } }
            registro != null -> {
                BackHandler { registro = null }
                val (p, h) = registro!!.split("|").map { it.toLongOrNull() }
                Registrar(d, modelo, p, h) { registro = null }
            }
            else -> Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        Seccion.entries.forEach { s -> NavigationBarItem(seccion == s, { seccion = s }, { Icon(icono(s), null) }, label = { Text(s.texto, maxLines = 1) }) }
                    }
                },
            ) { margen ->
                Box(Modifier.padding(margen).consumeWindowInsets(margen)) {
                    when (seccion) {
                        Seccion.HOY -> PantallaHoy(d, modelo, ::abrir) { seccion = Seccion.AJUSTES }
                        Seccion.SEMANA -> PantallaSemana(d, modelo, ::abrir)
                        Seccion.PROGRESO -> PantallaProgreso(d)
                        Seccion.DIETA -> PantallaDieta(d, modelo)
                        Seccion.AJUSTES -> PantallaAjustes(d, modelo) { abrir(Encima.Propuestas) }
                    }
                }
            }
        }

        // Lo que acaba de cambiar un botón, con la opción de volver atrás.
        val recien by modelo.hecho.collectAsStateWithLifecycle()
        val franja = remember { SnackbarHostState() }
        LaunchedEffect(recien) {
            recien?.let { h ->
                val r = franja.showSnackbar(h.texto, "Deshacer", duration = SnackbarDuration.Long)
                modelo.hecho.value = null
                if (r == SnackbarResult.ActionPerformed) modelo.deshacer()
            }
        }
        Box(Modifier.fillMaxSize().systemBarsPadding().padding(bottom = if (registro == null) 80.dp else 0.dp), Alignment.BottomCenter) { SnackbarHost(franja) }

        // Cifrar tarda un momento a propósito: así probar contraseñas al azar sale carísimo.
        if (ocupado) AlertDialog({}, confirmButton = {}, text = { Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(); Text("Un momento…", style = MaterialTheme.typography.bodyLarge) } })
        aviso?.let { a ->
            AlertDialog({ modelo.aviso.value = null }, title = { Text(a.titulo) }, text = { Text(a.texto) }, confirmButton = { TextButton({ modelo.aviso.value = null }) { Text("Entendido") } })
        }
    }
}
