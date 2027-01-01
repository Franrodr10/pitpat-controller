package io.github.franrodr10.gastos.ui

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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.franrodr10.comun.Apartado
import io.github.franrodr10.comun.Cifras
import io.github.franrodr10.comun.Franja
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.comun.Titulo
import io.github.franrodr10.gastos.Datos
import io.github.franrodr10.gastos.EstadoLector
import io.github.franrodr10.gastos.FilaAviso
import io.github.franrodr10.gastos.FilaMovimiento
import io.github.franrodr10.gastos.Salud
import io.github.franrodr10.gastos.dia
import io.github.franrodr10.gastos.etiqueta
import io.github.franrodr10.gastos.fecha
import io.github.franrodr10.gastos.importe
import io.github.franrodr10.gastos.momento
import io.github.franrodr10.gastos.motor.Tipo
import io.github.franrodr10.gastos.motor.normalizar
import java.time.Instant
import java.time.LocalDate

/** Qué le pasa al lector, en una frase. Nulo si va bien. */
internal fun problema(l: EstadoLector): String? = when (l.salud) {
    Salud.NO_INSTALADO -> "El lector de avisos no está instalado. Sin él, los movimientos solo llegan con el listado del banco."
    Salud.SIN_PERMISO -> "Al lector le falta el permiso para leer las notificaciones."
    Salud.PARADO -> "Android ha parado el lector de avisos."
    Salud.TAPADO -> "Android puede tapar los avisos con el número de la tarjeta. Falta el paso del ordenador."
    Salud.BIEN -> null
}

@Composable
internal fun PantallaMovimientos(d: Datos, lector: EstadoLector, irListado: () -> Unit, irAjustes: () -> Unit) {
    var abierto by rememberSaveable { mutableStateOf<Long?>(null) }
    val elegido = d.movimientos.firstOrNull { it.id == abierto }
    if (elegido != null) {
        BackHandler { abierto = null }
        return Detalle(elegido, d.avisos.filter { it.movimiento == elegido.id }, d.hoy) { abierto = null }
    }
    var buscar by rememberSaveable { mutableStateOf("") }
    val dias = remember(d.movimientos, buscar) { d.movimientos.filter { buscar.isBlank() || normalizar(buscar) in normalizar(it.concepto + " " + it.bancoConcepto.orEmpty()) }.groupBy { it.fecha }.toList() }
    LazyColumn(Modifier.fillMaxSize().testTag("movimientos"), contentPadding = PaddingValues(bottom = 64.dp)) {
        item { Titulo("Movimientos") }
        item {
            Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(10.dp)) {
                problema(lector)?.let { Franja(it, LocalExtra.current.fondoAviso, LocalExtra.current.aviso, Modifier.clickable(onClick = irAjustes)) }
                Secundario(
                    (lector.ultimo?.let { "Último aviso, ${momento(Instant.ofEpochMilli(it), d.hoy)}. " } ?: "") +
                        (d.cubierto?.let { "El listado del banco llega hasta el ${fecha(it)}." } ?: "Todavía no has traído ningún listado del banco."),
                    Modifier.clickable(onClick = irListado),
                )
            }
        }
        if (d.movimientos.size > 15) item { OutlinedTextField(buscar, { buscar = it }, Modifier.fillMaxWidth().padding(horizontal = MARGEN, vertical = 8.dp), label = { Text("Buscar") }, singleLine = true) }
        if (dias.isEmpty()) item {
            Text(
                if (buscar.isNotBlank()) "Nada con «$buscar»." else if (lector.salud == Salud.NO_INSTALADO) "Aquí saldrá cada pago en cuanto el lector esté puesto o traigas un listado." else "Aquí saldrá cada pago en cuanto llegue su aviso. Lo anterior entra con el listado del banco.",
                Modifier.padding(MARGEN), style = MaterialTheme.typography.bodyLarge,
            )
        }
        dias.forEach { (f, lista) ->
            item(key = f) {
                Row(Modifier.fillMaxWidth().padding(start = MARGEN, end = MARGEN, top = 22.dp, bottom = 6.dp).semantics(mergeDescendants = true) { heading() }, Arrangement.SpaceBetween, Alignment.Bottom) {
                    Text(dia(LocalDate.parse(f), d.hoy), style = MaterialTheme.typography.titleSmall)
                    Text(importe(lista.filter { it.cuenta }.sumOf { it.centimos }), style = MaterialTheme.typography.titleSmall.merge(Cifras), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(lista, key = { it.id }) { m -> Renglon(m) { abierto = m.id } }
        }
    }
}

@Composable
private fun Renglon(m: FilaMovimiento, abrir: () -> Unit) {
    Column(Modifier.clickable(onClick = abrir).padding(horizontal = MARGEN)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(m.concepto, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                etiqueta(m)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = if (m.sinBanco) LocalExtra.current.aviso else MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Text(
                importe(m.centimos, m.moneda), style = MaterialTheme.typography.titleMedium.merge(Cifras), maxLines = 1, textDecoration = if (m.sinBanco) TextDecoration.LineThrough else null,
                color = if (m.sinBanco) MaterialTheme.colorScheme.onSurfaceVariant else if (m.centimos > 0) LocalExtra.current.entra else MaterialTheme.colorScheme.onSurface,
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** El movimiento con lo que dijo cada aviso y lo que dice el banco, sin tocar. */
@Composable
private fun Detalle(m: FilaMovimiento, avisos: List<FilaAviso>, hoy: LocalDate, volver: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 64.dp)) {
        IconButton(volver, Modifier.padding(start = 8.dp, top = 8.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver a la lista") }
        Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(6.dp)) {
            Text(importe(m.centimos, m.moneda), style = MaterialTheme.typography.headlineMedium.merge(Cifras))
            Text(m.concepto, style = MaterialTheme.typography.titleMedium)
            Secundario(listOfNotNull(dia(LocalDate.parse(m.fecha), hoy), Tipo.valueOf(m.tipo).texto, etiqueta(m)).joinToString(" · "))
        }
        SelectionContainer {
            Column {
                if (avisos.isNotEmpty()) Apartado(if (avisos.size == 1) "El aviso" else "Los avisos")
                avisos.sortedBy { it.momento }.forEach { a ->
                    Column(Modifier.padding(horizontal = MARGEN, vertical = 6.dp)) {
                        Secundario("${a.motor().origen.texto}, ${momento(Instant.ofEpochMilli(a.momento), hoy)}")
                        Text(a.motor().entero, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Apartado("El banco")
                if (!m.confirmado) Secundario(if (m.sinBanco) "El listado cubre ese día y este pago no está. Suele ser una retención que se anuló o un pago que no llegó a hacerse." else "Aún no está en ningún listado.", Modifier.padding(horizontal = MARGEN))
                else Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(10.dp)) {
                    listOfNotNull(
                        "Concepto" to m.bancoConcepto.orEmpty().ifEmpty { "Vacío" }, "Fecha de operación" to fecha(LocalDate.parse(m.bancoFecha)), m.bancoValor?.let { "Fecha de valor" to fecha(LocalDate.parse(it)) },
                        m.bancoSaldo?.let { "Saldo después" to importe(it, conSigno = it < 0) }, m.bancoReferencias.takeIf { it.isNotEmpty() }?.let { "Referencias" to it },
                    ).forEach { (campo, valor) -> Column { Secundario(campo); Text(valor, style = MaterialTheme.typography.bodyLarge) } }
                }
            }
        }
    }
}
