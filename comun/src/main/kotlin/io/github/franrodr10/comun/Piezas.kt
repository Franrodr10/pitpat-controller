package io.github.franrodr10.comun

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val MARGEN = 20.dp

/** Cifras de ancho fijo, para que cuadren en columna. */
val Cifras = TextStyle(fontFeatureSettings = "tnum")

fun tipografia(): Typography = Typography().let { b ->
    b.copy(
        headlineMedium = b.headlineMedium.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
        headlineSmall = b.headlineSmall.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleMedium = b.titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleSmall = b.titleSmall.copy(letterSpacing = 0.sp),
        bodyLarge = b.bodyLarge.copy(letterSpacing = 0.sp),
        bodyMedium = b.bodyMedium.copy(letterSpacing = 0.sp),
        labelLarge = b.labelLarge.copy(letterSpacing = 0.sp),
    )
}

@Composable
fun Titulo(texto: String, debajo: String? = null) {
    Column(Modifier.padding(start = MARGEN, end = MARGEN, top = 24.dp, bottom = 12.dp)) {
        Text(texto, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        if (debajo != null) Text(debajo, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun Apartado(texto: String, modifier: Modifier = Modifier) {
    Text(texto, modifier.padding(start = MARGEN, end = MARGEN, top = 28.dp, bottom = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
fun Secundario(texto: String, modifier: Modifier = Modifier) {
    Text(texto, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun Franja(texto: String, fondo: Color, tinta: Color, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), color = fondo, contentColor = tinta, shape = MaterialTheme.shapes.medium) {
        Text(texto, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

/** «− valor +», con botones grandes. */
@Composable
fun Contador(nombre: String, valor: String, menos: () -> Unit, mas: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        FilledTonalIconButton(menos, Modifier.semantics { contentDescription = "Menos $nombre" }) { Text("−", style = MaterialTheme.typography.titleLarge) }
        Text(valor, Modifier.widthIn(min = 76.dp), style = MaterialTheme.typography.titleMedium.merge(Cifras), textAlign = TextAlign.Center)
        FilledTonalIconButton(mas, Modifier.semantics { contentDescription = "Más $nombre" }) { Text("+", style = MaterialTheme.typography.titleLarge) }
    }
}
