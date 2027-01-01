package io.github.franrodr10.entrenos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.franrodr10.comun.Contador
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.entrenos.Datos
import io.github.franrodr10.entrenos.FilaHecha
import io.github.franrodr10.entrenos.ModeloVista
import io.github.franrodr10.entrenos.SENSACIONES
import io.github.franrodr10.entrenos.ZONAS
import io.github.franrodr10.entrenos.fechaLarga
import io.github.franrodr10.entrenos.hora
import io.github.franrodr10.entrenos.motor.Tipo
import java.time.LocalDate

/** El formulario tras entrenar. Con la sesión del calendario, basta con cuatro toques: intensidad, cansancio, sensación y guardar. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Registrar(d: Datos, modelo: ModeloVista, planificada: Long?, hecha: Long?, cerrar: () -> Unit) {
    val previa = remember { d.hechas.firstOrNull { it.id == hecha } }
    val plan = remember { d.planificadas.firstOrNull { it.id == (planificada ?: previa?.planificada) } }
    val dolorPrevio = remember { d.dolores.filter { it.hecha == hecha }.associate { it.zona to it.intensidad } }

    var tipo by rememberSaveable { mutableStateOf(Tipo.valueOf(previa?.tipo ?: plan?.tipo ?: Tipo.BJJ.name)) }
    var minutos by rememberSaveable { mutableIntStateOf(previa?.minutos ?: plan?.minutos ?: Tipo.BJJ.minutos) }
    var fecha by rememberSaveable { mutableStateOf(previa?.fecha ?: plan?.fecha ?: d.hoy.toString()) }
    var intensidad by rememberSaveable { mutableStateOf(previa?.intensidad) }
    var cansancio by rememberSaveable { mutableStateOf(previa?.cansancio) }
    var sensacion by rememberSaveable { mutableStateOf(previa?.sensacion) }
    var nota by rememberSaveable { mutableStateOf(previa?.nota.orEmpty()) }
    // Zona e intensidad en un texto, para que sobreviva a girar el móvil.
    var dolor by rememberSaveable { mutableStateOf(dolorPrevio.entries.joinToString(";") { "${it.key}=${it.value}" }) }
    val dolores = dolor.split(";").filter { "=" in it }.associate { it.substringBefore("=") to it.substringAfter("=").toInt() }
    fun poner(m: Map<String, Int>) { dolor = m.entries.joinToString(";") { "${it.key}=${it.value}" } }
    var detalles by rememberSaveable { mutableStateOf(plan == null && previa == null) }

    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(end = MARGEN), verticalAlignment = Alignment.CenterVertically) {
            IconButton(cerrar, Modifier.padding(4.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
            Column(Modifier.weight(1f)) {
                Text(tipo.texto, style = MaterialTheme.typography.headlineSmall)
                Secundario(listOfNotNull(fechaLarga(LocalDate.parse(fecha)), plan?.let { hora(it.hora) }, "$minutos min").joinToString(" · "))
            }
            if (!detalles) TextButton({ detalles = true }) { Text("Cambiar") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).testTag("registrar").padding(horizontal = MARGEN, vertical = 8.dp), Arrangement.spacedBy(20.dp)) {
            if (detalles) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tipo.entries.forEach { t -> FilterChip(tipo == t, { if (minutos == tipo.minutos) minutos = t.minutos; tipo = t }, { Text(t.texto) }) }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Duración", style = MaterialTheme.typography.bodyLarge)
                    Contador("duración", "$minutos min", { minutos = (minutos - 15).coerceAtLeast(15) }, { minutos = (minutos + 15).coerceAtMost(240) })
                }
                if (plan == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Hoy" to 0L, "Ayer" to 1L, "Anteayer" to 2L).forEach { (t, n) -> d.hoy.minusDays(n).toString().let { f -> FilterChip(fecha == f, { fecha = f }, { Text(t) }) } }
                }
            }
            Grupo("Intensidad") { Escala("Intensidad", 10, intensidad, "Muy suave" to "Al límite", { intensidad = it }) }
            Grupo("Cansancio al acabar") { Escala("Cansancio", 10, cansancio, "Fresco" to "Fundido", { cansancio = it }) }
            Grupo("Sensación") {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    SENSACIONES.forEachIndexed { i, texto ->
                        val elegida = sensacion == i + 1
                        androidx.compose.material3.Surface(
                            Modifier.weight(1f).selectable(elegida, role = Role.RadioButton) { sensacion = i + 1 }, shape = MaterialTheme.shapes.medium,
                            color = if (elegida) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = androidx.compose.foundation.BorderStroke(1.dp, if (elegida) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            val tinta = if (elegida) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            Column(Modifier.padding(vertical = 10.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) { Cara(i + 1, tinta); Text(texto, color = tinta, style = MaterialTheme.typography.labelLarge) }
                        }
                    }
                }
            }
            Grupo("Molestias") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(dolores.isEmpty(), { poner(emptyMap()) }, { Text("Ninguna") })
                    ZONAS.forEach { z -> FilterChip(z in dolores, { poner(if (z in dolores) dolores - z else dolores + (z to 3)) }, { Text(z.replaceFirstChar { it.uppercase() }) }) }
                }
                dolores.forEach { (zona, n) ->
                    Secundario("Cuánto molesta: $zona", Modifier.padding(top = 8.dp, bottom = 4.dp))
                    Escala("Molestia en $zona", 10, n, null, { poner(dolores + (zona to it)) })
                }
            }
            OutlinedTextField(nota, { nota = it.take(300) }, Modifier.fillMaxWidth(), label = { Text("Nota (opcional)") }, maxLines = 4)
            if (previa != null) TextButton({ modelo.hacer { borrarRegistro(previa) }; cerrar() }) { Text("Borrar este registro", color = MaterialTheme.colorScheme.error) }
        }
        val listo = intensidad != null && cansancio != null && sensacion != null
        Button(
            {
                val fila = FilaHecha(previa?.id ?: 0, plan?.id ?: previa?.planificada, fecha, previa?.hora ?: plan?.hora, tipo.name, minutos, intensidad!!, cansancio!!, sensacion!!, nota.trim())
                modelo.hacer { registrar(fila, dolores) }
                cerrar()
            },
            Modifier.fillMaxWidth().padding(horizontal = MARGEN, vertical = 12.dp), enabled = listo,
        ) { Text(if (listo) "Guardar" else "Marca intensidad, cansancio y sensación") }
    }
}

@Composable
private fun Grupo(titulo: String, contenido: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(titulo, style = MaterialTheme.typography.titleMedium)
    contenido()
}
