package io.github.franrodr10.entrenos.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import io.github.franrodr10.comun.Apartado
import io.github.franrodr10.comun.Cifras
import io.github.franrodr10.comun.Contador
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.entrenos.Datos
import io.github.franrodr10.entrenos.ModeloVista
import io.github.franrodr10.entrenos.Podometro
import io.github.franrodr10.entrenos.miles
import io.github.franrodr10.entrenos.motor.PlanDieta
import io.github.franrodr10.entrenos.motor.Pasos as Cuenta

/** Pide el permiso si falta y empieza a contar. Devuelve la acción y si Android ha dicho que no. */
@Composable
private fun conectarPasos(modelo: ModeloVista): Pair<() -> Unit, Boolean> {
    val contexto = LocalContext.current
    var negado by rememberSaveable { mutableStateOf(false) }
    val permiso = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { si -> negado = !si; if (si) modelo.usarPasos(true) }
    return Pair({ if (Podometro.permitido(contexto)) modelo.usarPasos(true) else permiso.launch(Podometro.PERMISO) }, negado)
}

/** Si Android no llega a preguntar (pasa tras negarlo dos veces), el permiso se da en su pantalla. */
@Composable
private fun SiNoPregunta() {
    val contexto = LocalContext.current
    Column(Modifier.padding(horizontal = MARGEN)) {
        Secundario("Falta el permiso para leer los pasos. Se da en Health Connect.")
        TextButton({ runCatching { contexto.startActivity(Intent("android.health.connect.action.MANAGE_HEALTH_PERMISSIONS").putExtra(Intent.EXTRA_PACKAGE_NAME, contexto.packageName)) } }) { Text("Abrir Health Connect") }
    }
}

@Composable
internal fun PasosDeHoy(d: Datos, modelo: ModeloVista) {
    if (!Podometro.disponible) return
    val contexto = LocalContext.current
    if (!d.ajustes.usarPasos) {
        val (conectar, negado) = conectarPasos(modelo)
        Apartado("Pasos")
        Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(8.dp)) {
            Text("Cada día, los de Samsung Health. Los enseño aquí y en tu semana, y los uso para ajustar la comida y las propuestas.", style = MaterialTheme.typography.bodyLarge)
            FilledTonalButton(conectar) { Text("Contar mis pasos") }
        }
        if (negado) SiNoPregunta()
        return
    }
    Apartado("Pasos")
    if (!Podometro.permitido(contexto)) { SiNoPregunta(); return }
    val hoy = d.andado.dias[d.hoy] ?: 0; val objetivo = d.andado.objetivo
    Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(miles(hoy), style = MaterialTheme.typography.headlineMedium.merge(Cifras))
            if (objetivo != null) Secundario("de ${miles(objetivo)}", Modifier.padding(bottom = 4.dp))
        }
        if (objetivo != null && objetivo > 0) {
            val fondo = MaterialTheme.colorScheme.surfaceVariant; val lleno = MaterialTheme.colorScheme.primary
            Canvas(Modifier.fillMaxWidth().height(10.dp).clearAndSetSemantics {}) {
                val r = CornerRadius(4.dp.toPx()); drawRoundRect(fondo, Offset.Zero, size, r); drawRoundRect(lleno, Offset.Zero, Size(size.width * (hoy.toFloat() / objetivo).coerceIn(0f, 1f), size.height), r)
            }
        }
        val peso = d.ultimoPeso
        Secundario(
            when {
                objetivo == null -> "Con una semana de pasos sabré lo que es normal para ti."
                d.manosPorPasos > 0 -> "Vas ${miles(hoy - objetivo)} por encima, unas ${miles(Cuenta.kcal(hoy - objetivo, peso!!))} kcal: ${if (d.manosPorPasos == 1) "una mano, ya sumada" else "dos manos, ya sumadas"} a la comida."
                peso != null -> "Si te pasas unos ${miles(pasosPorMano(peso))}, sumo una mano de hidratos. Quedarte corto un día no quita nada."
                else -> ""
            },
        )
        DeDondeSalen(d)
    }
}

/** De qué app son los pasos y, si Samsung Health no los está pasando, cómo arreglarlo. */
@Composable
private fun DeDondeSalen(d: Datos) {
    val contexto = LocalContext.current; val reciente = d.pasos.firstOrNull { it.fecha >= d.hoy.minusDays(2).toString() && it.pasos > 0 }
    if (reciente?.fuente == Podometro.SAMSUNG) { Secundario("De Samsung Health."); return }
    Secundario(
        (if (reciente == null) "Samsung Health todavía no me ha pasado ninguno." else "Ahora salen ${if (reciente.fuente == null || reciente.fuente == "android" || reciente.fuente.startsWith("com.android.healthconnect")) "del contador del móvil" else "de otra app"}, no de Samsung Health.") +
            " Para que los pase: en Samsung Health, entra en Ajustes, Health Connect, y permite que escriba los pasos.",
    )
    TextButton({ runCatching { contexto.startActivity(Intent("android.health.connect.action.HEALTH_HOME_SETTINGS")) } }) { Text("Abrir Health Connect") }
}

private fun pasosPorMano(peso: Double): Int = (1..40).first { Cuenta.kcal(it * 500, peso) >= PlanDieta.KCAL_MANO } * 500

@Composable
internal fun AjustesPasos(d: Datos, modelo: ModeloVista) {
    if (!Podometro.disponible) return
    val (conectar, negado) = conectarPasos(modelo)
    val a = d.ajustes
    Apartado("Pasos")
    Interruptor("Contar mis pasos", a.usarPasos) { if (it) conectar() else modelo.usarPasos(false) }
    if (negado && !a.usarPasos) SiNoPregunta()
    if (!a.usarPasos) { Secundario("Los leo de Health Connect, donde los dejan Samsung Health y el propio móvil. No salen de aquí.", Modifier.padding(horizontal = MARGEN)); return }
    val objetivo = d.andado.objetivo
    if (objetivo == null) Secundario("Con una semana de pasos sabré lo que es normal para ti y pondré un objetivo.", Modifier.padding(horizontal = MARGEN))
    else {
        Fila("Objetivo al día", "Lo normal para ti: ${miles(a.pasosNormal!!)}") { Contador("objetivo de pasos", miles(objetivo), { modelo.hacer { ponerObjetivoPasos((objetivo - 500).coerceAtLeast(1000)) } }, { modelo.hacer { ponerObjetivoPasos((objetivo + 500).coerceAtMost(30_000)) } }) }
    }
}

/** Un aviso con lo que se puede hacer ahí mismo. */
@Composable
internal fun FranjaConBotones(texto: String, botones: List<Pair<String, () -> Unit>>, modifier: Modifier = Modifier) {
    val extra = LocalExtra.current
    Surface(modifier.fillMaxWidth(), color = extra.fondoAviso, contentColor = extra.aviso, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
            Text(texto, style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { botones.forEachIndexed { i, (t, hacer) -> if (i == 0) Button(hacer) { Text(t) } else FilledTonalButton(hacer) { Text(t) } } }
        }
    }
}
