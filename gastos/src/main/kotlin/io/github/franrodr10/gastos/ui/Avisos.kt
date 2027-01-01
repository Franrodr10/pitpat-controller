package io.github.franrodr10.gastos.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import io.github.franrodr10.gastos.Datos
import io.github.franrodr10.gastos.FilaAviso
import io.github.franrodr10.gastos.importe
import io.github.franrodr10.gastos.momento
import io.github.franrodr10.gastos.motor.Avisos
import io.github.franrodr10.gastos.motor.Lectura
import java.time.Instant
import java.time.LocalDate

/** Cada aviso con lo que se ha entendido de él. Arriba, los que no se han entendido. */
@Composable
internal fun PantallaAvisos(d: Datos) {
    val leidos = remember(d.avisos) { d.avisos.map { it to if (it.tapado) Lectura.Tapado else Avisos.leer(it.motor()) } }
    val (dudas, resto) = remember(leidos) { leidos.partition { it.second == Lectura.Duda || it.second == Lectura.Tapado } }
    LazyColumn(Modifier.fillMaxSize().testTag("avisos"), contentPadding = PaddingValues(bottom = 64.dp)) {
        item { Titulo("Avisos", if (leidos.isEmpty()) "Aquí saldrán los avisos de Sabadell y de Google Wallet, tal como llegan." else "Tal como han llegado, y qué ha entendido la app de cada uno.") }
        if (dudas.isNotEmpty()) item { Apartado("Sin entender") }
        items(dudas, key = { it.first.id }) { (a, l) -> Uno(a, l, d.hoy) }
        if (dudas.isNotEmpty() && resto.isNotEmpty()) item { Apartado("Entendidos") }
        items(resto, key = { it.first.id }) { (a, l) -> Uno(a, l, d.hoy) }
    }
}

@Composable
private fun Uno(a: FilaAviso, l: Lectura, hoy: LocalDate) {
    Column(Modifier.padding(horizontal = MARGEN)) {
        Secundario("${a.motor().origen.texto}, ${momento(Instant.ofEpochMilli(a.momento), hoy)}", Modifier.padding(top = 12.dp))
        if (!a.tapado) Text(a.motor().entero.ifBlank { "Sin texto" }, style = MaterialTheme.typography.bodyLarge)
        Text(
            when (l) {
                is Lectura.Pago -> "${l.tipo.texto}, ${importe(l.centimos, l.moneda)}" + if (l.comercio == l.tipo.texto) "" else ", ${l.comercio}"
                is Lectura.Nada -> if (l.motivo == "Sin importe") "No lleva importe: no cuenta" else "No mueve dinero: no cuenta"
                Lectura.Duda -> "No sé qué es: no cuenta hasta que lo confirme el banco"
                Lectura.Tapado -> "Android ha tapado el texto. Falta el paso del ordenador"
            },
            Modifier.padding(top = 2.dp, bottom = 12.dp), style = MaterialTheme.typography.bodyMedium,
            color = if (l is Lectura.Pago) MaterialTheme.colorScheme.primary else if (l is Lectura.Nada) MaterialTheme.colorScheme.onSurfaceVariant else LocalExtra.current.aviso,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
