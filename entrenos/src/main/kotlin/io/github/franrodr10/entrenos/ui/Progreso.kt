package io.github.franrodr10.entrenos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.franrodr10.comun.Apartado
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.comun.Titulo
import io.github.franrodr10.entrenos.Datos
import io.github.franrodr10.entrenos.fechaCorta
import io.github.franrodr10.entrenos.horas
import io.github.franrodr10.entrenos.miles
import io.github.franrodr10.entrenos.motor.Calculos
import io.github.franrodr10.entrenos.motor.Pasos
import io.github.franrodr10.entrenos.motor.lunes
import io.github.franrodr10.entrenos.numero
import java.time.LocalDate

@Composable
internal fun PantallaProgreso(d: Datos) {
    val diarios = remember(d.diarios) { d.diarios.map { it.motor() } }
    val hechas = remember(d.hechas) { d.hechas.map { it.motor() } }
    val meta = d.ajustes.meta ?: return
    val margen = d.ajustes.umbrales.margen
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("progreso").padding(bottom = 32.dp)) {
        val media = Calculos.mediaPeso(diarios, d.hoy)
        val bajada = (3 downTo 1).firstNotNullOfOrNull { Calculos.bajadaSemanal(diarios, d.hoy, it) }
        Titulo(
            "Progreso",
            when {
                media == null -> "La media de peso sale con tres pesajes en siete días; faltan ${(3 - d.diarios.count { it.peso != null && LocalDate.parse(it.fecha) > d.hoy.minusDays(7) }).coerceAtLeast(1)}."
                kotlin.math.abs(media - meta) <= margen -> "Tu media es ${numero(media)} kg: estás en tu meta."
                media > meta -> "Tu media es ${numero(media)} kg. Quedan ${numero(media - meta)} kg" + (bajada?.takeIf { it > 0.05 }?.let { ", y bajas ${numero(it, 2)} kg por semana." } ?: ".")
                else -> "Tu media es ${numero(media)} kg, ${numero(meta - media)} por debajo de tu meta."
            },
        )
        Apartado("Peso")
        val primero = d.diarios.lastOrNull { it.peso != null }?.let { LocalDate.parse(it.fecha) }
        if (primero == null) Secundario("Todavía no hay pesajes. Apúntalos en Hoy, mejor en ayunas.", Modifier.padding(horizontal = MARGEN))
        else {
            val puntos = remember(diarios, d.hoy) {
                val desde = maxOf(primero, d.hoy.minusWeeks(16)).let { if (it > d.hoy.minusDays(13)) d.hoy.minusDays(13) else it }
                diasEntre(desde, d.hoy).map { dia -> PuntoPeso(dia, diarios.firstOrNull { it.fecha == dia }?.peso, Calculos.mediaPeso(diarios, dia)) }
            }
            GraficaPeso(puntos, (meta - margen)..(meta + margen), Modifier.padding(horizontal = MARGEN))
        }

        Apartado("Carga semanal")
        if (hechas.isEmpty()) Secundario("Saldrá con tu primer entreno registrado. Es la suma de minutos por intensidad.", Modifier.padding(horizontal = MARGEN))
        else {
            val esta = d.hoy.lunes()
            val semanas = (7L downTo 0L).map(esta::minusWeeks).filter { l -> l >= hechas.minOf { it.fecha }.lunes() }
            val barras = semanas.map { l ->
                val suyas = hechas.filter { it.fecha >= l && it.fecha < l.plusWeeks(1) }
                BarraCarga(l, suyas.groupBy { it.tipo }.mapValues { (_, x) -> x.sumOf { it.carga } }, if (l == esta) Calculos.cargaPrevista(hechas, d.planificadas.map { it.motor() }, l, d.hoy) - suyas.sumOf { it.carga } else 0)
            }
            GraficaCarga(barras, Calculos.cargaHabitual(hechas, esta), Modifier.padding(horizontal = MARGEN))
        }

        Apartado("Sueño")
        val noches = diasEntre(d.hoy.minusDays(20), d.hoy).map { dia -> dia to diarios.firstOrNull { it.fecha == dia }?.sueno }
        val dormidas = noches.mapNotNull { it.second }
        if (dormidas.isEmpty()) Secundario("Apunta en Hoy cuánto has dormido y aquí verás las tres últimas semanas.", Modifier.padding(horizontal = MARGEN))
        else Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(8.dp)) {
            Text("Duermes ${horas(dormidas.average())} de media", style = MaterialTheme.typography.titleMedium)
            GraficaDias(noches, 10.0, listOf(0.0 to "0 h", 5.0 to "5 h", 10.0 to "10 h"), 7.0, "Horas de sueño de las últimas ${noches.size} noches.")
            Calculos.suenoTrasBjjTarde(hechas, diarios)?.let { (tras, resto) ->
                Secundario("Después de un BJJ de noche duermes ${horas(tras)}; el resto de noches, ${horas(resto)}.")
            }
        }

        if (d.ajustes.usarPasos) {
            Apartado("Pasos")
            val dias = diasEntre(d.hoy.minusDays(20), d.hoy).map { dia -> dia to d.andado.dias[dia]?.toDouble() }
            if (dias.all { it.second == null }) Secundario("Todavía no ha llegado ninguno.", Modifier.padding(horizontal = MARGEN))
            else Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(8.dp)) {
                Text(Pasos.semana(d.andado.dias, d.hoy)?.let { "Esta semana andas ${miles(it)} al día" } ?: "Con cinco días saldrá tu media", style = MaterialTheme.typography.titleMedium)
                val tope = (maxOf(dias.maxOf { it.second ?: 0.0 }, d.andado.objetivo?.toDouble() ?: 0.0, 5_000.0) / 5_000).let { kotlin.math.ceil(it) * 5_000 }
                GraficaDias(dias, tope, listOf(0.0, tope / 2, tope).map { it to miles(it.toInt()) }, d.andado.objetivo?.toDouble(), "Pasos de las últimas tres semanas.")
                d.andado.objetivo?.let { Secundario("Raya discontinua: tu objetivo, ${miles(it)}.") }
            }
        }

        Apartado("Molestias")
        val zonas = d.dolores.filter { LocalDate.parse(it.fecha) > d.hoy.minusDays(28) }.groupBy { it.zona }.entries.sortedByDescending { it.value.size }
        if (zonas.isEmpty()) Secundario("Ninguna en las últimas cuatro semanas.", Modifier.padding(horizontal = MARGEN))
        zonas.forEach { (zona, lista) ->
            Column(Modifier.padding(horizontal = MARGEN)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.SpaceBetween) {
                    Text(zona.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyLarge)
                    Secundario("${lista.size} ${if (lista.size == 1) "vez" else "veces"} · la última, ${lista.first().intensidad} el ${fechaCorta(LocalDate.parse(lista.first().fecha))}")
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}
