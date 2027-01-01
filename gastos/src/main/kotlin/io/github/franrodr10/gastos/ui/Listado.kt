package io.github.franrodr10.gastos.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.franrodr10.comun.Apartado
import io.github.franrodr10.comun.Cifras
import io.github.franrodr10.comun.Franja
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.comun.Titulo
import io.github.franrodr10.gastos.Datos
import io.github.franrodr10.gastos.ModeloVista
import io.github.franrodr10.gastos.Previsto
import io.github.franrodr10.gastos.fecha
import io.github.franrodr10.gastos.motor.Informe
import io.github.franrodr10.gastos.motor.dia
import java.time.Instant
import java.time.LocalDate

@Composable
internal fun PantallaListado(d: Datos, previsto: Previsto?, ocupado: Boolean, modelo: ModeloVista) {
    val elegir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(modelo::elegir) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("listado").padding(bottom = 72.dp)) {
        Titulo("Listado del banco", d.cubierto?.let { "El último llega hasta el ${fecha(it)}." } ?: "Confirma los avisos y trae lo que no avisó.")
        if (previsto != null) Resumen(previsto, ocupado, modelo) else Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(12.dp)) {
            // Una semana de solape: lo repetido se reconoce y no se duplica.
            val desde = d.cubierto?.minusDays(7)
            Paso(1, "En Sabadell, entra en tu cuenta y busca «Saldos y movimientos».")
            Paso(2, if (desde == null) "Elige las fechas: los últimos tres meses, para empezar." else "Elige las fechas: desde el ${fecha(desde)} hasta hoy.")
            Paso(3, "Pulsa «Descargar» y elige Excel.")
            Paso(4, "Elige aquí ese archivo, o compártelo con Gastos.")
            Button({ elegir.launch(arrayOf("*/*")) }, enabled = !ocupado) { Text("Elegir el archivo") }
            Secundario("El archivo se lee en el móvil. No se lo mandes a nadie.")
        }

        val desdeAvisos = d.avisos.minOfOrNull { it.momento }?.let { Instant.ofEpochMilli(it).dia() }
        val cobertura = remember(d.movimientos, desdeAvisos) { Informe.cobertura(d.movimientos.map { it.motor() }, desdeAvisos) }
        if (cobertura.isNotEmpty()) {
            Apartado("Cuánto cubren los avisos")
            Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(8.dp)) {
                Secundario("De los movimientos del banco desde que funciona el lector, cuántos habían llegado antes por aviso.")
                cobertura.forEach { c ->
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(c.tipo.texto, style = MaterialTheme.typography.bodyLarge); Text("${c.conAviso} de ${c.total}", style = MaterialTheme.typography.bodyLarge.merge(Cifras)) }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("Total", style = MaterialTheme.typography.titleMedium); Text("${cobertura.sumOf { it.conAviso }} de ${cobertura.sumOf { it.total }}", style = MaterialTheme.typography.titleMedium.merge(Cifras)) }
            }
        }
        if (d.listados.isNotEmpty()) Apartado("Los que has traído")
        d.listados.take(12).forEach { l ->
            Column(Modifier.padding(horizontal = MARGEN)) {
                Text("Del ${fecha(LocalDate.parse(l.desde))} al ${fecha(LocalDate.parse(l.hasta))}", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyLarge)
                Secundario("${l.lineas} movimientos: ${l.nuevas} nuevos, ${l.confirmadas} confirmados, ${l.repetidas} ya estaban", Modifier.padding(bottom = 10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

@Composable
private fun Paso(n: Int, texto: String) = Row(verticalAlignment = Alignment.Top) {
    Text("$n.", Modifier.width(26.dp), style = MaterialTheme.typography.bodyLarge.merge(Cifras), color = MaterialTheme.colorScheme.primary)
    Text(texto, style = MaterialTheme.typography.bodyLarge)
}

/** Lo que va a pasar, antes de que pase. */
@Composable
private fun Resumen(p: Previsto, ocupado: Boolean, modelo: ModeloVista) {
    val e = p.extracto
    Surface(Modifier.fillMaxWidth().padding(horizontal = MARGEN), color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(18.dp), Arrangement.spacedBy(10.dp)) {
            Text("Del ${fecha(e.desde)} al ${fecha(e.hasta)}", style = MaterialTheme.typography.titleMedium)
            listOf(
                "Movimientos en el listado" to e.lineas.size, "Nuevos" to p.nuevos, "Confirman un aviso" to p.confirmados, "Ya los habías traído" to p.repetidos, "Avisos que el banco no tiene" to p.sinBanco,
            ).forEachIndexed { i, (t, n) -> if (i < 2 || n > 0) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(t, style = MaterialTheme.typography.bodyLarge); Text("$n", style = MaterialTheme.typography.titleMedium.merge(Cifras)) } }
            val fondo = LocalExtra.current.fondoAviso; val tinta = LocalExtra.current.aviso
            if (e.cuadra == true) Secundario("Los saldos cuadran: no falta ningún movimiento entre esas fechas.")
            if (e.cuadra == false) Franja("Los saldos no encadenan: al archivo le falta algún movimiento. Descárgalo otra vez sin filtros.", fondo, tinta)
            if (e.ilegibles.isNotEmpty()) Franja("No he podido leer ${if (e.ilegibles.size == 1) "la fila ${e.ilegibles[0]}" else "${e.ilegibles.size} filas (${e.ilegibles.take(5).joinToString(", ")})"} del archivo.", fondo, tinta)
            p.hueco?.let { (a, b) -> Franja("Puede faltar algo entre el ${fecha(a)} y el ${fecha(b)}: este listado no enlaza con el anterior.", fondo, tinta) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(modelo::guardar, enabled = !ocupado) { Text("Guardar") }
                TextButton(modelo::descartar, enabled = !ocupado) { Text("Cancelar") }
            }
        }
    }
}
