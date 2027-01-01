package io.github.franrodr10.entrenos.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.franrodr10.entrenos.leerNumero
import io.github.franrodr10.entrenos.motor.Tipo
import io.github.franrodr10.entrenos.numero

/** Del 1 al [hasta], de cinco en cinco para que cada casilla sea fácil de acertar. */
@Composable
internal fun Escala(nombre: String, hasta: Int, valor: Int?, extremos: Pair<String, String>?, elegir: (Int) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, Arrangement.spacedBy(6.dp)) {
        (1..hasta).chunked(5).forEach { fila ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                fila.forEach { n -> Casilla("$n", "$nombre $n", valor == n, Modifier.weight(1f).height(48.dp)) { elegir(n) } }
            }
        }
        if (extremos != null) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(extremos.first, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(extremos.second, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun Casilla(texto: String, descripcion: String, elegida: Boolean, modifier: Modifier = Modifier, elegir: () -> Unit) {
    val forma = RoundedCornerShape(10.dp)
    Box(
        modifier.clip(forma).background(if (elegida) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, if (elegida) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, forma)
            .selectable(elegida, role = Role.RadioButton, onClick = elegir).semantics { contentDescription = descripcion },
        Alignment.Center,
    ) { Text(texto, style = MaterialTheme.typography.titleMedium, color = if (elegida) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface) }
}

/** Una cara sencilla: 1 mal, 2 normal, 3 bien. */
@Composable
internal fun Cara(cual: Int, color: Color, tamano: Dp = 32.dp) {
    Canvas(Modifier.size(tamano)) {
        val g = size.width / 14
        drawCircle(color, size.width / 2 - g / 2, style = Stroke(g))
        drawCircle(color, g * 0.9f, Offset(size.width * 0.34f, size.height * 0.4f))
        drawCircle(color, g * 0.9f, Offset(size.width * 0.66f, size.height * 0.4f))
        val y = size.height * 0.66f
        val curva = when (cual) { 1 -> -0.14f; 2 -> 0f; else -> 0.14f } * size.height
        drawPath(Path().apply { moveTo(size.width * 0.3f, y - curva / 2); quadraticTo(size.width * 0.5f, y + curva * 1.5f, size.width * 0.7f, y - curva / 2) }, color, style = Stroke(g, cap = StrokeCap.Round))
    }
}

/** La barra de color que identifica el deporte. Siempre va con su nombre. */
@Composable
internal fun Marca(tipo: Tipo, modifier: Modifier = Modifier) = Box(modifier.width(5.dp).height(36.dp).clip(RoundedCornerShape(3.dp)).background(LocalExtra.current.de(tipo)))

/** Un número con coma decimal. Lo que no vale se marca en rojo y no se guarda. */
@Composable
internal fun CampoNumero(etiqueta: String, valor: Double?, limites: ClosedRange<Double>, modifier: Modifier = Modifier, sufijo: String? = null, decimales: Int = 1, cambiar: (Double?) -> Unit) {
    fun escrito() = valor?.let { numero(it, decimales).removeSuffix(",0") }.orEmpty()
    var texto by rememberSaveable { mutableStateOf(escrito()) }
    var escribiendo by remember { mutableStateOf(false) }
    // Mientras se escribe manda lo escrito: guardar «84» no puede comerse la coma de «84,5».
    LaunchedEffect(valor, escribiendo) { if (!escribiendo) texto = escrito() }
    val leido = leerNumero(texto)
    val malo = texto.isNotBlank() && (leido == null || leido !in limites)
    OutlinedTextField(
        texto,
        { nuevo ->
            texto = nuevo.filter { it.isDigit() || it in ",." }.take(6)
            val n = leerNumero(texto)
            if (!texto.endsWith(",") && !texto.endsWith(".")) cambiar(n?.takeIf { it in limites })
        },
        modifier.onFocusChanged { escribiendo = it.isFocused }, label = { Text(etiqueta) }, suffix = sufijo?.let { { Text(it) } }, singleLine = true, isError = malo,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
    )
}

