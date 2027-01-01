package io.github.franrodr10.entrenos.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.franrodr10.comun.Cifras
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.entrenos.fechaCorta
import io.github.franrodr10.entrenos.miles
import io.github.franrodr10.entrenos.motor.Tipo
import io.github.franrodr10.entrenos.numero
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

data class PuntoPeso(val dia: LocalDate, val peso: Double?, val media: Double?)
data class BarraCarga(val lunes: LocalDate, val porTipo: Map<Tipo, Int>, val pendiente: Int)

private fun DrawScope.etiqueta(m: TextMeasurer, texto: String, estilo: TextStyle, x: Float, y: Float, ancla: Float = 0f, vertical: Float = 0.5f) {
    val t = m.measure(texto, estilo)
    drawText(t, topLeft = Offset((x - t.size.width * ancla).coerceIn(0f, size.width - t.size.width), y - t.size.height * vertical))
}

/** Pesajes sueltos en gris, media de siete días en línea y la franja de la meta sombreada. Al tocar, los datos de ese día. */
@Composable
internal fun GraficaPeso(puntos: List<PuntoPeso>, franja: ClosedRange<Double>, modifier: Modifier = Modifier) {
    var tocado by remember(puntos) { mutableStateOf<Int?>(null) }
    val medidor = rememberTextMeasurer()
    val c = MaterialTheme.colorScheme
    val estilo = MaterialTheme.typography.bodySmall.merge(Cifras).copy(color = c.onSurfaceVariant)
    val valores = puntos.flatMap { listOfNotNull(it.peso, it.media) } + listOf(franja.start, franja.endInclusive)
    val bajo = floor(valores.min() - 0.3); val alto = ceil(valores.max() + 0.3)
    val paso = ceil((alto - bajo) / 4).coerceAtLeast(1.0)
    val elegido = tocado?.let { puntos[it] } ?: puntos.lastOrNull { it.media != null } ?: puntos.last()
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        Text(
            fechaCorta(elegido.dia) + ": " + (listOfNotNull(elegido.media?.let { "media ${numero(it)} kg" }, elegido.peso?.let { "pesaje ${numero(it)} kg" }).joinToString(" · ").ifEmpty { "sin pesaje" }),
            style = MaterialTheme.typography.titleMedium.merge(Cifras),
        )
        fun indice(x: Float, ancho: Float, izquierda: Float) = ((x - izquierda) / (ancho - izquierda) * (puntos.size - 1)).roundToInt().coerceIn(0, puntos.size - 1)
        Canvas(
            Modifier.fillMaxWidth().height(220.dp)
                .pointerInput(puntos) { detectTapGestures { tocado = indice(it.x, size.width.toFloat(), 34.dp.toPx()) } }
                .pointerInput(puntos) { detectHorizontalDragGestures { cambio, _ -> tocado = indice(cambio.position.x, size.width.toFloat(), 34.dp.toPx()) } }
                .clearAndSetSemantics { contentDescription = "Gráfica del peso. " + (puntos.firstOrNull { it.media != null }?.let { "Empieza en ${numero(it.media!!)} kilos de media y va por ${numero(puntos.last { p -> p.media != null }.media!!)}." } ?: "Todavía sin media.") },
        ) {
            val izq = 34.dp.toPx(); val abajo = size.height - 22.dp.toPx(); val arriba = 8.dp.toPx(); val der = size.width - 6.dp.toPx()
            fun x(i: Int) = izq + (der - izq) * i / (puntos.size - 1).coerceAtLeast(1)
            fun y(v: Double) = (abajo - (abajo - arriba) * (v - bajo) / (alto - bajo)).toFloat()
            drawRect(c.primary.copy(alpha = 0.18f), Offset(izq, y(franja.endInclusive)), Size(der - izq, y(franja.start) - y(franja.endInclusive)))
            var v = bajo
            while (v <= alto + 0.01) { drawLine(c.outlineVariant, Offset(izq, y(v)), Offset(der, y(v)), 1.dp.toPx()); etiqueta(medidor, numero(v, 0), estilo, izq - 8.dp.toPx(), y(v), ancla = 1f); v += paso }
            etiqueta(medidor, fechaCorta(puntos.first().dia), estilo, izq, size.height, vertical = 1f)
            etiqueta(medidor, fechaCorta(puntos.last().dia), estilo, der, size.height, ancla = 1f, vertical = 1f)
            puntos.forEachIndexed { i, p -> p.peso?.let { drawCircle(c.outline.copy(alpha = 0.55f), 2.5.dp.toPx(), Offset(x(i), y(it))) } }
            val linea = Path(); var dentro = false
            puntos.forEachIndexed { i, p -> if (p.media == null) dentro = false else { if (dentro) linea.lineTo(x(i), y(p.media)) else linea.moveTo(x(i), y(p.media)); dentro = true } }
            drawPath(linea, c.primary, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            val i = tocado ?: puntos.indexOfLast { it.media != null }
            if (i >= 0) {
                if (tocado != null) drawLine(c.outline, Offset(x(i), arriba), Offset(x(i), abajo), 1.dp.toPx())
                (puntos[i].media ?: puntos[i].peso)?.let { drawCircle(c.background, 6.5.dp.toPx(), Offset(x(i), y(it))); drawCircle(c.primary, 4.5.dp.toPx(), Offset(x(i), y(it))) }
            }
        }
        Secundario("Línea: media de 7 días. Puntos: cada pesaje. Banda: tu meta, de ${numero(franja.start, 0)} a ${numero(franja.endInclusive, 0)} kg.")
    }
}

/** Una barra por semana, apilada por deporte. Lo que falta por hacer esta semana va más claro. */
@Composable
internal fun GraficaCarga(barras: List<BarraCarga>, habitual: Int?, modifier: Modifier = Modifier) {
    var tocada by remember(barras) { mutableIntStateOf(barras.size - 1) }
    val medidor = rememberTextMeasurer()
    val c = MaterialTheme.colorScheme; val extra = LocalExtra.current
    val estilo = MaterialTheme.typography.bodySmall.merge(Cifras).copy(color = c.onSurfaceVariant)
    val maximo = maxOf(barras.maxOf { it.porTipo.values.sum() + it.pendiente }, habitual ?: 0, 500).let { m -> val p = if (m > 2000) 1000 else 500; ((m + p - 1) / p) * p }
    val b = barras[tocada]
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        Text("Semana del ${fechaCorta(b.lunes)}: ${miles(b.porTipo.values.sum())}" + if (b.pendiente > 0) " hecha y ${miles(b.pendiente)} por hacer" else "", style = MaterialTheme.typography.titleMedium.merge(Cifras))
        Secundario(Tipo.entries.mapNotNull { t -> b.porTipo[t]?.takeIf { it > 0 }?.let { "${t.texto} ${miles(it)}" } }.joinToString(" · ").ifEmpty { "Nada registrado" })
        Canvas(
            Modifier.fillMaxWidth().height(200.dp).pointerInput(barras) { detectTapGestures { tocada = ((it.x - 40.dp.toPx()) / (size.width - 40.dp.toPx()) * barras.size).toInt().coerceIn(0, barras.size - 1) } }
                .clearAndSetSemantics { contentDescription = "Gráfica de la carga de las últimas ${barras.size} semanas: " + barras.joinToString(", ") { miles(it.porTipo.values.sum()) } + "." + (habitual?.let { " Media de cuatro semanas, ${miles(it)}." } ?: "") },
        ) {
            val izq = 40.dp.toPx(); val abajo = size.height - 22.dp.toPx(); val arriba = 8.dp.toPx()
            fun y(v: Int) = abajo - (abajo - arriba) * v / maximo
            val paso = if (maximo > 2000) 1000 else 500
            (0..maximo step paso).forEach { drawLine(c.outlineVariant, Offset(izq, y(it)), Offset(size.width, y(it)), 1.dp.toPx()); etiqueta(medidor, miles(it), estilo, izq - 8.dp.toPx(), y(it), ancla = 1f) }
            val hueco = (size.width - izq) / barras.size; val ancho = minOf(hueco * 0.62f, 30.dp.toPx()); val sep = 2.dp.toPx(); val r = CornerRadius(4.dp.toPx())
            barras.forEachIndexed { i, s ->
                val x = izq + hueco * i + (hueco - ancho) / 2
                var suma = 0
                val tramos = Tipo.entries.map { extra.de(it) to (s.porTipo[it] ?: 0) } + (c.outline.copy(alpha = 0.35f) to s.pendiente)
                val ultimo = tramos.indexOfLast { it.second > 0 }
                tramos.forEachIndexed { n, (color, valor) ->
                    if (valor > 0) {
                        val techo = y(suma + valor); val suelo = y(suma) - if (suma > 0) sep else 0f
                        if (n == ultimo) drawPath(Path().apply { addRoundRect(RoundRect(Rect(x, techo, x + ancho, suelo), r, r, CornerRadius.Zero, CornerRadius.Zero)) }, color)
                        else drawRect(color, Offset(x, techo), Size(ancho, suelo - techo))
                        suma += valor
                    }
                }
                if (i == tocada) drawLine(c.onSurface, Offset(x, abajo + 3.dp.toPx()), Offset(x + ancho, abajo + 3.dp.toPx()), 2.dp.toPx())
                if (barras.size <= 5 || i % 2 == (barras.size - 1) % 2) etiqueta(medidor, fechaCorta(s.lunes), estilo, x + ancho / 2, size.height, ancla = 0.5f, vertical = 1f)
            }
            habitual?.let { drawLine(c.onSurface, Offset(izq, y(it)), Offset(size.width, y(it)), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { Tipo.entries.forEach { Leyenda(extra.de(it), it.texto) }; if (barras.last().pendiente > 0) Leyenda(c.outline.copy(alpha = 0.35f), "Por hacer") }
        if (habitual != null) Secundario("Raya discontinua: tu media de cuatro semanas, ${miles(habitual)}.")
    }
}

/** Una barra por día, con una raya discontinua en [raya] si la hay. */
@Composable
internal fun GraficaDias(dias: List<Pair<LocalDate, Double?>>, maximo: Double, marcas: List<Pair<Double, String>>, raya: Double?, descripcion: String, modifier: Modifier = Modifier) {
    val medidor = rememberTextMeasurer(); val c = MaterialTheme.colorScheme
    val estilo = MaterialTheme.typography.bodySmall.merge(Cifras).copy(color = c.onSurfaceVariant)
    Canvas(modifier.fillMaxWidth().height(130.dp).clearAndSetSemantics { contentDescription = descripcion }) {
        val izq = marcas.maxOf { medidor.measure(it.second, estilo).size.width } + 8.dp.toPx(); val abajo = size.height - 22.dp.toPx(); val arriba = 6.dp.toPx()
        fun y(v: Double) = (abajo - (abajo - arriba) * v / maximo).toFloat()
        marcas.forEach { (v, texto) -> drawLine(c.outlineVariant, Offset(izq, y(v)), Offset(size.width, y(v)), 1.dp.toPx()); etiqueta(medidor, texto, estilo, izq - 6.dp.toPx(), y(v), ancla = 1f) }
        val hueco = (size.width - izq) / dias.size; val ancho = (hueco - 2.dp.toPx()).coerceAtMost(14.dp.toPx()); val r = CornerRadius(3.dp.toPx())
        dias.forEachIndexed { i, (_, h) -> if (h != null) { val x = izq + hueco * i + (hueco - ancho) / 2; drawPath(Path().apply { addRoundRect(RoundRect(Rect(x, y(h.coerceAtMost(maximo)), x + ancho, abajo), r, r, CornerRadius.Zero, CornerRadius.Zero)) }, c.primary) } }
        raya?.let { drawLine(c.onSurface, Offset(izq, y(it)), Offset(size.width, y(it)), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))) }
        etiqueta(medidor, fechaCorta(dias.first().first), estilo, izq, size.height, vertical = 1f); etiqueta(medidor, fechaCorta(dias.last().first), estilo, size.width, size.height, ancla = 1f, vertical = 1f)
    }
}

@Composable
private fun Leyenda(color: androidx.compose.ui.graphics.Color, texto: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    Box(Modifier.size(10.dp).background(color, RoundedCornerShape(3.dp)))
    Text(texto, style = MaterialTheme.typography.bodySmall)
}

internal fun diasEntre(a: LocalDate, b: LocalDate): List<LocalDate> = (0..ChronoUnit.DAYS.between(a, b)).map(a::plusDays)
