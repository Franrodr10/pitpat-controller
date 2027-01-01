package io.github.franrodr10.entrenos.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.entrenos.Datos
import io.github.franrodr10.entrenos.FilaAlimento
import io.github.franrodr10.entrenos.ModeloVista
import io.github.franrodr10.entrenos.motor.Alimento
import io.github.franrodr10.entrenos.motor.Grupo
import kotlin.math.roundToInt

internal fun Modifier.clickableFila(tocar: () -> Unit) = clickable(onClick = tocar)

/** «Una mano de hidratos». */
internal fun Grupo.una(): String = when (this) { Grupo.PROTEINA -> "Una palma de proteína"; Grupo.CARBOHIDRATO -> "Una mano de hidratos"; Grupo.GRASA -> "Un pulgar de grasa"; Grupo.VERDURA -> "Un puño de verdura" }

@Composable
internal fun FiltroGrupos(grupo: Grupo?, cambiar: (Grupo?) -> Unit) = Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = MARGEN), Arrangement.spacedBy(8.dp)) {
    Grupo.entries.forEach { g -> FilterChip(grupo == g, { cambiar(if (grupo == g) null else g) }, { Text(g.texto) }) }
}

/** El repositorio: cómo se ve una porción de cada alimento y lo que pesa en crudo y cocinada. */
@Composable
internal fun Porciones(d: Datos, abrir: (Encima) -> Unit) {
    var buscar by rememberSaveable { mutableStateOf("") }; var grupo by rememberSaveable { mutableStateOf<Grupo?>(null) }; var grande by rememberSaveable { mutableStateOf<String?>(null) }
    val lista = d.catalogo.alimentos.filter { (grupo == null || it.grupo == grupo) && busca(buscar, it.nombre) }
    LazyVerticalGrid(GridCells.Adaptive(148.dp), Modifier.fillMaxSize().imePadding().testTag("porciones"), contentPadding = PaddingValues(start = MARGEN, end = MARGEN, top = 12.dp, bottom = 32.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item("buscar", { GridItemSpan(maxLineSpan) }) { Buscador(buscar, "Busca un alimento") { buscar = it } }
        item("grupos", { GridItemSpan(maxLineSpan) }) { Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { Grupo.entries.forEach { g -> FilterChip(grupo == g, { grupo = if (grupo == g) null else g }, { Text(g.texto) }) } } }
        item("nuevo", { GridItemSpan(maxLineSpan) }) {
            Column {
                Secundario("Cada dibujo es ${grupo?.una()?.replaceFirstChar(Char::lowercase) ?: "una porción"}, a escala. Si tu mano es más grande o más pequeña, tu ración también.")
                TextButton({ abrir(Encima.EditarAlimento(null)) }) { Icon(Icons.Filled.Add, null); Text("Añadir un alimento", Modifier.padding(start = 6.dp)) }
            }
        }
        items(lista, key = { it.id }) { a ->
            Column(Modifier.clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "Ver grande") { grande = a.id }.padding(bottom = 4.dp), Arrangement.spacedBy(1.dp)) {
                Dibujo(a, Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium), 2, "${a.nombre} sobre una mano")
                Text(a.nombre, Modifier.padding(start = 4.dp, top = 6.dp), style = MaterialTheme.typography.titleMedium)
                (listOfNotNull(a.enPiezas(1.0)?.replaceFirstChar(Char::uppercase)) + a.pesos(1.0).split(" · ")).forEach { Secundario(it, Modifier.padding(horizontal = 4.dp)) }
            }
        }
    }
    d.catalogo.alimento(grande.orEmpty())?.let { a -> EnGrande(a, d.misAlimentos.firstOrNull { it.clave == a.id }, { grande = null }) { grande = null; abrir(Encima.EditarAlimento(a.id)) } }
}

@Composable
private fun EnGrande(a: Alimento, mio: FilaAlimento?, cerrar: () -> Unit, editar: () -> Unit) = Dialog(cerrar) {
    Surface(Modifier.clickable(onClick = cerrar), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Dibujo(a, Modifier.fillMaxWidth().aspectRatio(1f), 1, "${a.nombre} sobre una mano")
            Column(Modifier.padding(20.dp), Arrangement.spacedBy(4.dp)) {
                Text(a.nombre, style = MaterialTheme.typography.headlineSmall)
                Text("${a.grupo.una()}:", style = MaterialTheme.typography.bodyLarge)
                (listOfNotNull(a.enPiezas(1.0)) + a.pesos(1.0).split(" · ")).forEach { Text(it, style = MaterialTheme.typography.titleMedium) }
                val ademas = a.aporta - io.github.franrodr10.entrenos.motor.Cuenta.de(a.grupo, 1.0)
                ademas.texto(" y ").takeIf { it.isNotEmpty() }?.let { Secundario("Además cuenta $it.") }
                if (a.dibujo < 1) Secundario("Es mucho para una mano: en el dibujo está la mitad.")
                if (mio != null) TextButton(editar) { Text("Cambiar") }
            }
        }
    }
}

/** Un alimento nuevo con lo que pone su etiqueta. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditarAlimento(d: Datos, modelo: ModeloVista, id: String?, cerrar: () -> Unit) {
    val fila = d.misAlimentos.firstOrNull { it.clave == id }
    var nombre by rememberSaveable { mutableStateOf(fila?.nombre.orEmpty()) }; var grupo by rememberSaveable { mutableStateOf(fila?.let { Grupo.valueOf(it.grupo) } ?: Grupo.PROTEINA) }
    var proteina by rememberSaveable { mutableStateOf(fila?.proteina) }; var hidratos by rememberSaveable { mutableStateOf(fila?.hidratos) }; var grasa by rememberSaveable { mutableStateOf(fila?.grasa) }; var queda by rememberSaveable { mutableStateOf(fila?.queda?.toDouble()) }
    val verdura = grupo == Grupo.VERDURA
    val a = Alimento.propio("x", nombre, grupo, proteina ?: 0.0, hidratos ?: 0.0, grasa ?: 0.0, queda?.roundToInt())
    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).testTag("editar-alimento").padding(bottom = 32.dp)) {
        Cabecera(if (fila == null) "Un alimento nuevo" else "Cambiar el alimento", cerrar)
        Column(Modifier.padding(horizontal = MARGEN, vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(nombre, { nombre = it.take(40) }, Modifier.fillMaxWidth(), label = { Text("Nombre") }, singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            Text("¿Por qué lo comes?", style = MaterialTheme.typography.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Grupo.entries.forEach { g -> FilterChip(grupo == g, { grupo = g }, { Text(g.texto) }) } }
            if (!verdura) {
                Text("Lo que pone la etiqueta por cada 100 g", style = MaterialTheme.typography.bodyLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                    CampoNumero("Proteína", proteina, 0.0..100.0, Modifier.weight(1f)) { proteina = it }
                    CampoNumero("Hidratos", hidratos, 0.0..100.0, Modifier.weight(1f)) { hidratos = it }
                    CampoNumero("Grasa", grasa, 0.0..100.0, Modifier.weight(1f)) { grasa = it }
                }
                CampoNumero("100 g en crudo, ya cocinados pesan", queda, 10.0..500.0, Modifier.fillMaxWidth(), "g", 0) { queda = it }
                Secundario("Esto último solo si se cocina. La carne y el pescado se quedan en unos 75 g; el arroz y la pasta suben a unos 250.")
            }
            a?.takeIf { verdura || proteina != null || hidratos != null || grasa != null }?.let { Text("${grupo.una()}: ${it.pesos(1.0)}. Cuenta ${it.aporta.texto(" y ")}.", style = MaterialTheme.typography.titleMedium) }
            val falta = when { nombre.isBlank() -> "Ponle un nombre"; a == null -> "Tiene muy poca ${if (grupo == Grupo.PROTEINA) "proteína" else if (grupo == Grupo.GRASA) "grasa" else "cantidad de hidratos"} para contarlo así"; else -> null }
            Button({ modelo.hacer { guardarAlimento(FilaAlimento(fila?.id ?: 0, nombre.trim(), grupo.name, proteina ?: 0.0, hidratos ?: 0.0, grasa ?: 0.0, queda?.roundToInt().takeIf { !verdura })) }; cerrar() }, Modifier.fillMaxWidth(), enabled = falta == null) { Text(falta ?: "Guardar") }
            if (fila != null) TextButton({ modelo.borrarAlimento(fila); cerrar() }) { Text("Borrar") }
        }
    }
}
