package io.github.franrodr10.gastos.ui

import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.franrodr10.gastos.Cuenta
import io.github.franrodr10.gastos.Datos
import io.github.franrodr10.gastos.Movimiento
import io.github.franrodr10.gastos.Situacion
import io.github.franrodr10.gastos.dia
import io.github.franrodr10.gastos.etiqueta
import io.github.franrodr10.gastos.importe
import io.github.franrodr10.gastos.momento
import io.github.franrodr10.gastos.motor.EnableBanking
import io.github.franrodr10.gastos.motor.normalizar
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate

@Composable
internal fun PantallaMovimientos(datos: Datos, situacion: Situacion, actualizar: () -> Unit, renovar: () -> Unit) {
    var abierto by rememberSaveable { mutableStateOf<String?>(null) }
    val elegido = datos.movimientos.firstOrNull { it.id == abierto }
    if (elegido != null) {
        BackHandler { abierto = null }
        return Detalle(elegido, datos.cuentas.firstOrNull { it.huella == elegido.cuenta }) { abierto = null }
    }

    var buscar by rememberSaveable { mutableStateOf("") }
    val hoy = LocalDate.now()
    val dias = remember(datos.movimientos, buscar) {
        datos.movimientos.filter { buscar.isBlank() || normalizar(buscar) in normalizar(it.concepto + " " + it.contraparte.orEmpty()) }.groupBy { it.fecha }.toList()
    }
    LazyColumn(Modifier.fillMaxSize().testTag("movimientos"), contentPadding = PaddingValues(bottom = 64.dp)) {
        item { Titulo("Movimientos") }
        item {
            Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(10.dp)) {
                datos.cuentas.filter { c -> datos.conexiones.any { it.id == c.conexion } }.forEach { LineaCuenta(it) }
                val ahora = System.currentTimeMillis()
                if (datos.conexiones.isEmpty()) FranjaAviso("No hay ningún banco conectado. Se ve lo último que se leyó.", Modifier.clickable(onClick = renovar))
                else if (datos.conexiones.any { it.rechazada || it.caduca <= ahora }) FranjaAviso("El permiso de lectura ha caducado. Toca aquí para renovarlo.", Modifier.clickable(onClick = renovar))
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    val quedan = situacion.quedan
                    Text(
                        listOfNotNull(
                            datos.ultimoDato?.let { "Último dato: ${momento(it)}." } ?: "Todavía no hay datos.",
                            quedan?.let { if (it == 0) "No quedan lecturas por hoy." else if (it == 1) "Queda 1 lectura hoy." else "Quedan $it lecturas hoy." },
                        ).joinToString(" "),
                        Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(actualizar, enabled = situacion.ocupado == null && datos.conexiones.isNotEmpty() && quedan != 0) { Text("Actualizar") }
                }
            }
        }
        if (datos.movimientos.size > 15) item {
            OutlinedTextField(buscar, { buscar = it }, Modifier.fillMaxWidth().padding(horizontal = MARGEN, vertical = 8.dp), label = { Text("Buscar") }, singleLine = true)
        }
        if (dias.isEmpty()) item {
            Text(
                if (buscar.isBlank()) "El banco no ha mandado ningún movimiento." else "Nada con «$buscar».",
                Modifier.padding(MARGEN), color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        dias.forEach { (fecha, lista) ->
            item(key = fecha) {
                val total = lista.filter { it.cuentaEnTotales && it.moneda == "EUR" }.sumOf { it.centimos }
                Row(
                    Modifier.fillMaxWidth().padding(start = MARGEN, end = MARGEN, top = 22.dp, bottom = 6.dp).semantics(mergeDescendants = true) { heading() },
                    Arrangement.SpaceBetween, Alignment.Bottom,
                ) {
                    Text(dia(LocalDate.parse(fecha), hoy), style = MaterialTheme.typography.titleSmall)
                    Text(importe(total), style = MaterialTheme.typography.titleSmall.merge(Cifras), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(lista, key = { it.id }) { m -> Linea(m) { abierto = m.id } }
        }
    }
}

@Composable
private fun LineaCuenta(cuenta: Cuenta) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Text(
            cuenta.banco + cuenta.terminacion?.let { " ···$it" }.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        cuenta.saldo?.let { Text(importe(it, cuenta.moneda ?: "EUR", conSigno = it < 0), style = MaterialTheme.typography.titleMedium.merge(Cifras)) }
    }
}

@Composable
private fun Linea(m: Movimiento, abrir: () -> Unit) {
    val apagado = !m.cuentaEnTotales
    Column(Modifier.clickable(onClick = abrir).padding(horizontal = MARGEN)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(m.concepto.ifEmpty { m.contraparte ?: "Sin texto del banco" }, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                etiqueta(m)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = LocalExtra.current.aviso) }
            }
            Text(
                importe(m.centimos, m.moneda), style = MaterialTheme.typography.titleMedium.merge(Cifras),
                color = if (apagado) MaterialTheme.colorScheme.onSurfaceVariant else if (m.centimos > 0) LocalExtra.current.entra else MaterialTheme.colorScheme.onSurface,
                textDecoration = if (apagado) TextDecoration.LineThrough else null, maxLines = 1,
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** El movimiento con todos los campos que ha mandado el banco, sin interpretar. */
@Composable
private fun Detalle(m: Movimiento, cuenta: Cuenta?, volver: () -> Unit) {
    val portapapeles = LocalClipboard.current
    val ambito = rememberCoroutineScope()
    val campos = remember(m.original) { EnableBanking.campos(m.original) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 64.dp)) {
        IconButton(volver, Modifier.padding(start = 8.dp, top = 8.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver a la lista") }
        Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(6.dp)) {
            Text(importe(m.centimos, m.moneda), style = MaterialTheme.typography.headlineMedium.merge(Cifras))
            Text(m.concepto.ifEmpty { "Sin texto del banco" }, style = MaterialTheme.typography.titleMedium)
            Text(
                listOfNotNull(dia(LocalDate.parse(m.fecha), LocalDate.now()), cuenta?.let { it.banco + it.terminacion?.let { t -> " ···$t" }.orEmpty() }, etiqueta(m)).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("Apareció en la app ${momento(Instant.ofEpochMilli(m.primeraVez))}.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Apartado("Tal cual lo manda el banco")
        SelectionContainer {
            Column(Modifier.padding(horizontal = MARGEN)) {
                campos.forEach { (campo, valor) ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(campo, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(valor, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
        TextButton(
            { ambito.launch { portapapeles.setClipEntry(ClipEntry(ClipData.newPlainText("Movimiento", campos.joinToString("\n") { (a, b) -> "$a: $b" }))) } },
            Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
        ) { Text("Copiar estos datos") }
    }
}
