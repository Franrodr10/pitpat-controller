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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
    /** Un plato del catálogo o, con [fecha] y [momento], el que toca ese día. */
    data class Plato(val id: String, val fecha: String? = null, val momento: String? = null) : Encima
    data class Cambiar(val fecha: String, val momento: String) : Encima
    data class EditarPlato(val id: String?, val copia: Boolean = false) : Encima
    data class EditarAlimento(val id: String?) : Encima

    /** Como texto, para que Android lo recuerde si cierra la app por detrás. */
    fun escribir(): String = when (this) {
        is Registrar -> "registrar|${planificada ?: ""}|${hecha ?: ""}"
        Propuestas -> "propuestas"
        is Plato -> "plato|$id|${fecha ?: ""}|${momento ?: ""}"
        is Cambiar -> "cambiar|$fecha|$momento"
        is EditarPlato -> "editar|${id ?: ""}|${if (copia) "copia" else ""}"
        is EditarAlimento -> "alimento|${id ?: ""}"
    }

    companion object {
        fun leer(t: String): Encima {
            val c = t.split("|"); fun o(i: Int) = c[i].takeIf { it.isNotEmpty() }
            return when (c[0]) {
                "registrar" -> Registrar(o(1)?.toLong(), o(2)?.toLong())
                "plato" -> Plato(c[1], o(2), o(3))
                "cambiar" -> Cambiar(c[1], c[2])
                "editar" -> EditarPlato(o(1), c[2] == "copia")
                "alimento" -> EditarAlimento(o(1))
                else -> Propuestas
            }
        }
    }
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
        // Lo abierto encima, una pantalla por línea: atrás quita la última.
        var pila by rememberSaveable { mutableStateOf("") }
        val encima = pila.substringAfterLast('\n').takeIf { it.isNotEmpty() }
        fun abrir(e: Encima) { pila = if (pila.isEmpty()) e.escribir() else "$pila\n${e.escribir()}" }
        fun cerrar() { pila = pila.substringBeforeLast('\n', "") }
        val guardado = rememberSaveableStateHolder()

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
            encima != null -> guardado.SaveableStateProvider(pila) {
                BackHandler { cerrar() }
                when (val e = Encima.leer(encima)) {
                    Encima.Propuestas -> PantallaPropuestas(d, modelo) { cerrar() }
                    is Encima.Registrar -> Registrar(d, modelo, e.planificada, e.hecha) { cerrar() }
                    is Encima.Plato -> VerPlato(d, modelo, e, ::abrir) { cerrar() }
                    is Encima.Cambiar -> CambiarComida(d, modelo, e) { cerrar() }
                    is Encima.EditarPlato -> EditarPlato(d, modelo, e, ::abrir) { cerrar() }
                    is Encima.EditarAlimento -> EditarAlimento(d, modelo, e.id) { cerrar() }
                }
                DisposableEffect(Unit) { val suya = pila; onDispose { if (!pila.startsWith(suya)) guardado.removeState(suya) } }
            }
            else -> guardado.SaveableStateProvider("secciones") { Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        Seccion.entries.forEach { s -> NavigationBarItem(seccion == s, { seccion = s }, { Icon(icono(s), null) }, label = { Text(s.texto, maxLines = 1) }) }
                    }
                },
            ) { margen ->
                Box(Modifier.padding(margen).consumeWindowInsets(margen)) {
                    when (seccion) {
                        Seccion.HOY -> PantallaHoy(d, modelo, ::abrir, { seccion = Seccion.DIETA }) { seccion = Seccion.AJUSTES }
                        Seccion.SEMANA -> PantallaSemana(d, modelo, ::abrir)
                        Seccion.PROGRESO -> PantallaProgreso(d)
                        Seccion.DIETA -> PantallaDieta(d, modelo, ::abrir)
                        Seccion.AJUSTES -> PantallaAjustes(d, modelo) { abrir(Encima.Propuestas) }
                    }
                }
            } }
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
        Box(Modifier.fillMaxSize().systemBarsPadding().padding(bottom = if (encima == null) 80.dp else 0.dp), Alignment.BottomCenter) { SnackbarHost(franja) }

        // Cifrar tarda un momento a propósito: así probar contraseñas al azar sale carísimo.
        if (ocupado) AlertDialog({}, confirmButton = {}, text = { Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(); Text("Un momento…", style = MaterialTheme.typography.bodyLarge) } })
        aviso?.let { a ->
            AlertDialog({ modelo.aviso.value = null }, title = { Text(a.titulo) }, text = { Text(a.texto) }, confirmButton = { TextButton({ modelo.aviso.value = null }) { Text("Entendido") } })
        }
    }
}
