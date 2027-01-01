package io.github.franrodr10.entrenos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.franrodr10.comun.Contador
import io.github.franrodr10.entrenos.DIAS_CORTOS
import io.github.franrodr10.entrenos.hora
import io.github.franrodr10.entrenos.motor.Foco
import io.github.franrodr10.entrenos.motor.Tipo
import java.time.LocalTime

internal data class Edicion(val tipo: Tipo, val dia: Int, val hora: String, val minutos: Int, val foco: Foco?, val suave: Boolean, val otraSemana: Boolean = false)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditarSesion(
    titulo: String, inicial: Edicion, /** En el calendario se puede marcar suave y pasarla a la semana siguiente; en la semana tipo, no. */ conSuave: Boolean, quitar: (() -> Unit)?, cerrar: () -> Unit,
    /** Días de la semana que se pueden elegir. */
    dias: List<Int> = (1..7).toList(), guardar: (Edicion) -> Unit,
) {
    var tipo by rememberSaveable { mutableStateOf(inicial.tipo) }
    var dia by rememberSaveable { mutableIntStateOf(inicial.dia) }
    var cuando by rememberSaveable { mutableStateOf(inicial.hora) }
    var minutos by rememberSaveable { mutableIntStateOf(inicial.minutos) }
    var foco by rememberSaveable { mutableStateOf(inicial.foco) }
    var suave by rememberSaveable { mutableStateOf(inicial.suave) }
    var otraSemana by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = cerrar, title = { Text(titulo) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tipo.entries.forEach { t ->
                        FilterChip(tipo == t, { if (tipo != t) { if (minutos == tipo.minutos) minutos = t.minutos; tipo = t; foco = if (t == Tipo.GIMNASIO) Foco.COMPLETO else null } }, { Text(t.texto) })
                    }
                }
                if (tipo == Tipo.GIMNASIO) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Foco.entries.forEach { f -> FilterChip(foco == f, { foco = f }, { Text(f.texto) }) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (if (otraSemana) (1..7).toList() else dias).forEach { n -> FilterChip(dia == n, { dia = n }, { Text(DIAS_CORTOS[n - 1]) }) }
                    if (conSuave) FilterChip(otraSemana, { otraSemana = !otraSemana; if (!otraSemana && dia !in dias) dia = dias.first() }, { Text("Semana siguiente") })
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Hora", style = MaterialTheme.typography.bodyLarge)
                    Contador("hora", hora(cuando), { cuando = LocalTime.parse(cuando).minusMinutes(15).toString() }, { cuando = LocalTime.parse(cuando).plusMinutes(15).toString() })
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Duración", style = MaterialTheme.typography.bodyLarge)
                    Contador("duración", "$minutos min", { minutos = (minutos - 15).coerceAtLeast(15) }, { minutos = (minutos + 15).coerceAtMost(240) })
                }
                if (conSuave) Row(Modifier.fillMaxWidth().toggleable(suave, role = Role.Switch) { suave = it }, Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Sesión suave", style = MaterialTheme.typography.bodyLarge)
                    Switch(suave, null)
                }
                if (quitar != null) TextButton(quitar) { Text("Quitar esta sesión", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton({ guardar(Edicion(tipo, dia, cuando, minutos, foco.takeIf { tipo == Tipo.GIMNASIO }, suave, otraSemana)) }) { Text("Guardar") } },
        dismissButton = { TextButton(cerrar) { Text("Cancelar") } },
    )
}
