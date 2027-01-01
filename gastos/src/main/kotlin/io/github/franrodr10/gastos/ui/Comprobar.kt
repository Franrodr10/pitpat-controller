package io.github.franrodr10.gastos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.franrodr10.gastos.Datos
import io.github.franrodr10.gastos.ModeloVista
import io.github.franrodr10.gastos.TipoPago
import io.github.franrodr10.gastos.dia
import io.github.franrodr10.gastos.importe
import java.time.LocalDate

/** La semana de prueba: comparar con la app del banco y apuntar lo que no llega. */
@Composable
internal fun PantallaComprobar(datos: Datos, modelo: ModeloVista) {
    val hoy = LocalDate.now()
    var apuntando by rememberSaveable { mutableStateOf<String?>(null) }
    val dias = (1L..10L).map { hoy.minusDays(it) }
    val hechos = datos.marcas.keys.count { it.startsWith("dia:") }

    LazyColumn(Modifier.fillMaxSize().testTag("comprobar"), contentPadding = PaddingValues(bottom = 72.dp)) {
        item {
            Titulo(
                "Comprobar",
                "Abre la app de Sabadell y mira si cada día tiene los mismos movimientos que aquí. Con siete días basta" + if (hechos > 0) "; llevas $hechos." else ".",
            )
        }
        item { Apartado("Día a día") }
        items(dias, key = { it.toString() }) { fecha ->
            val lista = datos.movimientos.filter { it.fecha == fecha.toString() && it.cuentaEnTotales }
            val sale = lista.filter { it.centimos < 0 }.sumOf { it.centimos }
            val entra = lista.filter { it.centimos > 0 }.sumOf { it.centimos }
            val clave = "dia:$fecha"
            Pregunta(
                dia(fecha, hoy),
                if (lista.isEmpty()) "Ningún movimiento" else
                    listOfNotNull("${lista.size} ${if (lista.size == 1) "movimiento" else "movimientos"}", importe(sale).takeIf { sale < 0 }, importe(entra).takeIf { entra > 0 }).joinToString(" · "),
                "Coincide", "Falta algo", datos.marcas[clave],
            ) { valor ->
                modelo.marcar(clave, valor)
                if (valor == false) apuntando = fecha.toString()
            }
        }
        item { Apartado("¿Llega cada tipo de pago?") }
        items(TipoPago.entries, key = { it.name }) { tipo ->
            Pregunta(tipo.texto, null, "Llega", "No llega", datos.marcas[tipo.clave]) { modelo.marcar(tipo.clave, it) }
        }
        item {
            Apartado("Lo que falta")
            if (datos.faltas.isEmpty()) Text(
                "Si ves en la app de Sabadell algo que aquí no aparece después de un día, apúntalo.",
                Modifier.padding(horizontal = MARGEN), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(datos.faltas, key = { "falta${it.id}" }) { f ->
            Row(Modifier.fillMaxWidth().padding(start = MARGEN, end = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                    Text(TipoPago.de(f.tipo)?.texto ?: f.tipo, style = MaterialTheme.typography.bodyLarge)
                    Text(listOf(dia(LocalDate.parse(f.fecha), hoy), f.nota).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton({ modelo.borrarFalta(f) }) { Icon(Icons.Filled.Delete, "Quitar de la lista") }
            }
        }
        item { OutlinedButton({ apuntando = hoy.minusDays(1).toString() }, Modifier.padding(horizontal = MARGEN, vertical = 16.dp)) { Text("Apuntar algo que falta") } }
    }
    apuntando?.let { Apuntar(LocalDate.parse(it), hoy, { apuntando = null }) { tipo, fecha, nota -> modelo.apuntarFalta(tipo, fecha, nota); apuntando = null } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Pregunta(titulo: String, detalle: String?, si: String, no: String, valor: Boolean?, responder: (Boolean?) -> Unit) {
    Column(Modifier.padding(horizontal = MARGEN)) {
        Column(Modifier.padding(top = 12.dp, bottom = 4.dp)) {
            Text(titulo, style = MaterialTheme.typography.bodyLarge)
            if (detalle != null) Text(detalle, style = MaterialTheme.typography.bodyMedium.merge(Cifras), color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(valor == true, { responder(if (valor == true) null else true) }, { Text(si) })
                FilterChip(valor == false, { responder(if (valor == false) null else false) }, { Text(no) })
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Apuntar(fecha: LocalDate, hoy: LocalDate, cerrar: () -> Unit, guardar: (TipoPago, LocalDate, String) -> Unit) {
    var tipo by rememberSaveable { mutableStateOf<TipoPago?>(null) }
    var atras by rememberSaveable { mutableIntStateOf(java.time.temporal.ChronoUnit.DAYS.between(fecha, hoy).toInt()) }
    var nota by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text("¿Qué falta?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ atras++ }) { Text("Antes") }
                    Text(dia(hoy.minusDays(atras.toLong()), hoy), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton({ atras-- }, enabled = atras > 0) { Text("Después") }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TipoPago.entries.forEach { t -> FilterChip(tipo == t, { tipo = t }, { Text(t.texto) }) }
                }
                OutlinedTextField(nota, { nota = it }, label = { Text("Nota para ti (opcional)") }, supportingText = { Text("Se queda en el móvil.") }, maxLines = 3)
            }
        },
        confirmButton = { TextButton({ guardar(tipo!!, hoy.minusDays(atras.toLong()), nota) }, enabled = tipo != null) { Text("Apuntar") } },
        dismissButton = { TextButton(cerrar) { Text("Ahora no") } },
    )
}
