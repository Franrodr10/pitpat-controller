package io.github.franrodr10.entrenos.ui

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.entrenos.R
import io.github.franrodr10.entrenos.motor.Alimento
import io.github.franrodr10.entrenos.motor.Cuenta
import io.github.franrodr10.entrenos.motor.Grupo
import io.github.franrodr10.entrenos.motor.Ingrediente
import io.github.franrodr10.entrenos.motor.Plato
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Normalizer

// ---------- Textos

/** «1½ palmas · 2 manos · 1 pulgar». */
internal fun Cuenta.texto(separador: String = " · "): String = Grupo.entries.mapNotNull { g -> Alimento.fraccion(this[g])?.let { "$it ${if (this[g] < 1.1) g.una else g.varias}" } }.joinToString(separador)

/** Siempre los dos pesos cuando cambian al cocinar: «110 g en seco · 310 g cocido». */
internal fun Alimento.pesos(porciones: Double): String {
    val crudo = "${pesoCrudo(porciones)} g" + if (comoCrudo.isEmpty()) "" else " $comoCrudo"
    return pesoHecho(porciones)?.let { "$crudo · $it g $comoHecho" } ?: crudo
}

internal fun Ingrediente.texto(): String = listOfNotNull(alimento.enPiezas(porciones), alimento.pesos(porciones)).joinToString(" · ")

/** Para las listas: «arroz blanco 110 g (310 g cocido)». */
internal fun Ingrediente.corto(): String = "${alimento.nombre.lowercase()} ${alimento.pesoCrudo(porciones)} g" + (alimento.pesoHecho(porciones)?.let { " ($it g ${alimento.comoHecho})" } ?: "")

private val TILDES = Regex("\\p{Mn}+")
internal fun sinTildes(t: String): String = TILDES.replace(Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD), "")

/** Cada palabra buscada tiene que salir en algún sitio. */
internal fun busca(texto: String, donde: String): Boolean = sinTildes(donde).let { d -> sinTildes(texto).split(" ").filter { it.isNotBlank() }.all { it in d } }

// ---------- Dibujos

private val guardados = object : LruCache<Int, ImageBitmap>(24 * 1024) { override fun sizeOf(key: Int, value: ImageBitmap) = value.width * value.height * 4 / 1024 }

/** El dibujo de un alimento, leído fuera de la pantalla y al tamaño justo. Lo que añade Fran no tiene, así que va su inicial. */
@Composable
internal fun Dibujo(a: Alimento, modifier: Modifier = Modifier, /** 1 entero, 2 la mitad, 4 un cuarto. */ reduce: Int = 4, descripcion: String? = null) {
    val recurso = DIBUJOS[a.id]; val recursos = LocalResources.current
    if (recurso == null) {
        Box(modifier.background(MaterialTheme.colorScheme.primaryContainer).semantics { descripcion?.let { contentDescription = it } }, Alignment.Center) { Text(a.nombre.take(1).uppercase(), Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimaryContainer) }
        return
    }
    val clave = recurso * 31 + reduce
    // Con su clave: al cambiar de alimento no puede quedarse ni un momento el dibujo del anterior.
    val imagen by key(clave) { produceState(guardados[clave], clave) {
        if (value == null) value = withContext(Dispatchers.IO) { BitmapFactory.decodeResource(recursos, recurso, BitmapFactory.Options().apply { inSampleSize = reduce; inScaled = false })?.asImageBitmap()?.also { guardados.put(clave, it) } }
    } }
    Box(modifier.clipToBounds().background(MaterialTheme.colorScheme.surfaceVariant)) { imagen?.let {
            // En pequeño se acerca a la comida, que está algo a la izquierda del centro.
            val cerca = if (reduce == 4) Modifier.graphicsLayer { scaleX = 1.45f; scaleY = 1.45f; transformOrigin = TransformOrigin(0.36f, 0.54f) } else Modifier
            Image(it, descripcion, Modifier.fillMaxSize().then(cerca), contentScale = ContentScale.Crop)
        } }
}

/** Los ingredientes de un plato en pequeño. */
@Composable
internal fun Miniaturas(p: Plato, lado: Int = 56, maximo: Int = 5) = Row(Modifier.clearAndSetSemantics {}, Arrangement.spacedBy(4.dp)) {
    p.ingredientes.take(maximo).forEach { Dibujo(it.alimento, Modifier.size(lado.dp).clip(RoundedCornerShape(10.dp))) }
}

// ---------- Piezas

@Composable
internal fun Estrella(nombre: String, si: Boolean, cambiar: (Boolean) -> Unit) = IconToggleButton(si, cambiar) {
    Icon(painterResource(if (si) R.drawable.ic_estrella else R.drawable.ic_estrella_borde), if (si) "Quitar $nombre de favoritos" else "Hacer favorito $nombre", tint = if (si) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Un ingrediente con sus dos pesos. */
@Composable
internal fun LineaIngrediente(i: Ingrediente, modifier: Modifier = Modifier, alFinal: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Dibujo(i.alimento, Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)))
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(i.alimento.nombre, style = MaterialTheme.typography.bodyLarge)
            Secundario(i.texto())
        }
        alFinal()
    }
}

/** Una fila del catálogo. */
@Composable
internal fun FilaPlatoCatalogo(p: Plato, favorito: Boolean, alFavorito: (Boolean) -> Unit, tocar: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().clickable(onClick = tocar).padding(start = MARGEN, end = 8.dp, top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        p.ingredientes.firstOrNull()?.let { Dibujo(it.alimento, Modifier.size(64.dp).clip(RoundedCornerShape(12.dp))) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(p.nombre, style = MaterialTheme.typography.titleMedium)
            Secundario(p.cuenta.texto())
            Text(p.ingredientes.joinToString(", ") { it.corto() }.replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        Estrella(p.nombre, favorito, alFavorito)
    }
}

@Composable
internal fun Buscador(texto: String, que: String, modifier: Modifier = Modifier, cambiar: (String) -> Unit) = OutlinedTextField(
    texto, cambiar, modifier.fillMaxWidth(), placeholder = { Text(que) }, singleLine = true, shape = MaterialTheme.shapes.large,
    leadingIcon = { Icon(Icons.Filled.Search, null) }, trailingIcon = if (texto.isEmpty()) null else { { IconButton({ cambiar("") }) { Icon(Icons.Filled.Clear, "Borrar lo escrito") } } },
)
