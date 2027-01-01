package io.github.franrodr10.gastos.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal val MARGEN = 20.dp

@Composable
internal fun Titulo(texto: String, debajo: String? = null) {
    Column(Modifier.padding(start = MARGEN, end = MARGEN, top = 24.dp, bottom = 12.dp)) {
        Text(texto, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        if (debajo != null) Text(debajo, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun Apartado(texto: String, modifier: Modifier = Modifier) {
    Text(
        texto, modifier.padding(start = MARGEN, end = MARGEN, top = 28.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
internal fun FranjaAviso(texto: String, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), color = LocalExtra.current.fondoAviso, contentColor = LocalExtra.current.aviso, shape = MaterialTheme.shapes.medium) {
        Text(texto, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
