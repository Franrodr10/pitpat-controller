package io.github.franrodr10.entrenos.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.entrenos.R

private class Porcion(@param:DrawableRes val imagen: Int, val nombre: String, val cuanto: String, val ademas: String? = null)

/** Una unidad de cada, dibujada a escala sobre una mano de 19 cm. Los gramos son los que usa el plan: 45 de hidratos, 34 de proteína y 14 de grasa. */
private val PORCIONES = listOf(
    "Una mano de hidratos" to listOf(
        Porcion(R.drawable.porcion_arroz, "Arroz", "150 g cocido, 60 g en seco"),
        Porcion(R.drawable.porcion_pasta, "Pasta", "140 g cocida, 60 g en seco"),
        Porcion(R.drawable.porcion_patata, "Patata", "230 g, una grande"),
        Porcion(R.drawable.porcion_pan, "Pan", "80 g de barra"),
        Porcion(R.drawable.porcion_avena, "Avena", "55 g en seco"),
        Porcion(R.drawable.porcion_platano, "Plátano", "2 pequeños"),
    ),
    "Una palma de proteína" to listOf(
        Porcion(R.drawable.porcion_pollo, "Pollo", "110 g hecho, 150 g en crudo"),
        Porcion(R.drawable.porcion_ternera, "Ternera magra", "105 g hecha, 150 g en crudo"),
        Porcion(R.drawable.porcion_salmon, "Salmón", "160 g en crudo", "Cuenta también como un pulgar de grasa."),
        Porcion(R.drawable.porcion_huevos, "Huevos", "5 huevos", "Cuentan también como dos pulgares de grasa."),
    ),
    "Un pulgar de grasa" to listOf(
        Porcion(R.drawable.porcion_aceite, "Aceite de oliva", "1 cucharada sopera"),
        Porcion(R.drawable.porcion_almendras, "Almendras", "25 g, unas 18"),
        Porcion(R.drawable.porcion_aguacate, "Aguacate", "Medio, mediano"),
        Porcion(R.drawable.porcion_queso, "Queso curado", "40 g"),
    ),
    "Un puño de verdura" to listOf(Porcion(R.drawable.porcion_brocoli, "Brócoli", "Un puño. Puedes pasarte")),
)

@Composable
internal fun Porciones() {
    var grande by rememberSaveable { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Secundario("Así es una de cada. Toca para verla grande.", Modifier.padding(horizontal = MARGEN))
        PORCIONES.forEach { (titulo, lista) ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(titulo, Modifier.padding(horizontal = MARGEN), style = MaterialTheme.typography.bodyLarge)
                LazyRow(contentPadding = PaddingValues(horizontal = MARGEN), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(lista, key = { it.nombre }) { p ->
                        Column(Modifier.width(156.dp).clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "Ver grande") { grande = p.nombre }.padding(bottom = 6.dp), Arrangement.spacedBy(2.dp)) {
                            Image(painterResource(p.imagen), "${p.nombre} sobre una mano", Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium))
                            Text(p.nombre, Modifier.padding(start = 4.dp, top = 6.dp), style = MaterialTheme.typography.titleMedium)
                            Secundario(p.cuanto, Modifier.padding(horizontal = 4.dp))
                        }
                    }
                }
            }
        }
    }
    PORCIONES.flatMap { (titulo, lista) -> lista.map { titulo to it } }.firstOrNull { it.second.nombre == grande }?.let { (titulo, p) ->
        Dialog({ grande = null }) {
            Surface(Modifier.clickable { grande = null }, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column {
                    Image(painterResource(p.imagen), "${p.nombre} sobre una mano", Modifier.fillMaxWidth().aspectRatio(1f))
                    Column(Modifier.padding(20.dp), Arrangement.spacedBy(4.dp)) {
                        Text(p.nombre, style = MaterialTheme.typography.headlineSmall)
                        Text("$titulo: ${p.cuanto.replaceFirstChar { it.lowercase() }}.", style = MaterialTheme.typography.bodyLarge)
                        p.ademas?.let { Secundario(it) }
                    }
                }
            }
        }
    }
}
