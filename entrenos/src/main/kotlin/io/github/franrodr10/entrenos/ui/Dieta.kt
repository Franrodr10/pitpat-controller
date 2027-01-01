package io.github.franrodr10.entrenos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.franrodr10.comun.Apartado
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.comun.Titulo
import io.github.franrodr10.entrenos.DIAS_CORTOS
import io.github.franrodr10.entrenos.Datos
import io.github.franrodr10.entrenos.ModeloVista
import io.github.franrodr10.entrenos.diaConArticulo
import io.github.franrodr10.entrenos.fechaLarga
import io.github.franrodr10.entrenos.miles
import io.github.franrodr10.entrenos.motor.Calculos
import io.github.franrodr10.entrenos.motor.Fase
import java.time.LocalDate

private val COMIDAS_BASE = listOf(
    "Bol de avena proteico" to "Avena, skyr, proteína en polvo, plátano y canela",
    "Tortilla con tostadas" to "3 huevos, claras, espinacas, tomate y 2 tostadas",
    "Pollo, arroz y brócoli" to "El pollo del domingo sirve para tres días",
    "Bol de atún" to "2 latas, arroz, maíz, aguacate y tomate",
    "Salmón con patata" to "Salmón al microondas, patata cocida y espárragos",
    "Wrap de pavo" to "2 tortillas, pavo, queso fresco, lechuga y tomate",
    "Salteado de ternera" to "Ternera magra, verduras, noodles y soja",
    "Lentejas con atún" to "Lentejas de bote, atún, cebolla y aceite: dos minutos",
    "Batido" to "Proteína, plátano, avena y leche",
    "Cena rápida" to "Queso fresco batido, fruta y frutos secos",
)

@Composable
internal fun PantallaDieta(d: Datos, modelo: ModeloVista) {
    var eligiendo by rememberSaveable { mutableStateOf(false) }
    val plan = d.plan(d.hoy) ?: return
    val dias = d.plantilla.map { it.dia }.distinct().size
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("dieta").padding(bottom = 32.dp)) {
        Titulo("Dieta", "Cuenta manos, no gramos. Lo que importa es la semana, no un día suelto.")
        Apartado("Día de entreno")
        FilaManos(plan.entreno, Modifier.padding(horizontal = MARGEN))
        Secundario("Unas ${miles(plan.kcalEntreno)} kcal.", Modifier.padding(horizontal = MARGEN, vertical = 6.dp))
        Apartado("Día de descanso")
        FilaManos(plan.descanso, Modifier.padding(horizontal = MARGEN))
        Secundario("Unas ${miles(plan.kcalDescanso)} kcal.", Modifier.padding(horizontal = MARGEN, vertical = 6.dp))
        Column(Modifier.padding(horizontal = MARGEN, vertical = 8.dp), Arrangement.spacedBy(6.dp)) {
            val media = plan.media(dias)
            Text("De media, ${miles(media)} kcal y ${plan.proteinaGramos} g de proteína al día" + if (d.ajustes.fase == Fase.BAJADA) ", para ir bajando poco a poco." else ", para mantenerte.", style = MaterialTheme.typography.bodyLarge)
            val real = Calculos.gastoReal(d.diarios.map { it.motor() }, d.hoy, media)
            Secundario(if (real == null) "Calculado para un gasto de ${miles(plan.gasto)} kcal al día. Con tres semanas de pesajes verás el tuyo de verdad." else "Según tus tres últimas semanas gastas unas ${miles(real)} kcal al día, si has comido lo previsto.")
            d.dietas.firstOrNull { it.desde > d.hoy.toString() }?.let { Secundario("Desde ${diaConArticulo(LocalDate.parse(it.desde))}, una mano más: ${it.carboEntreno} los días de entreno y ${it.carboDescanso} los de descanso.") }
        }

        Apartado("Cenas fuera")
        Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(8.dp)) {
            Text("Dime qué día tienes una y quito una mano de carbohidrato en los dos descansos más cercanos. El día de la cena no se toca.", style = MaterialTheme.typography.bodyLarge)
            d.cenas.filter { it.fecha >= d.hoy.toString() }.forEach { c ->
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(fechaLarga(LocalDate.parse(c.fecha)), style = MaterialTheme.typography.titleMedium)
                        Secundario(if (c.dias.isEmpty()) "Sin cambios" else "Una mano menos ${c.dias.joinToString(" y ") { diaConArticulo(it) }}")
                    }
                    TextButton({ modelo.hacer { quitarCena(c.fecha) } }) { Text("Quitar") }
                }
            }
            OutlinedButton({ eligiendo = true }) { Text("Tengo una cena") }
        }

        Apartado("Las medidas")
        Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(6.dp)) {
            listOf(
                "Palma: carne, pescado, huevos, lácteos proteicos o legumbre.",
                "Mano ahuecada: arroz, pasta, patata, pan, avena o fruta, ya cocinados.",
                "Pulgar: aceite, frutos secos, aguacate o queso. Una copa de vino cuenta como un pulgar.",
                "Puño: verdura. Puedes pasarte.",
            ).forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
            Text("Antes de entrenar, carbohidrato y proteína sin grasa, una hora y media o dos antes.", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyLarge)
        }

        Apartado("Comidas que siempre valen")
        COMIDAS_BASE.forEach { (nombre, que) ->
            Column(Modifier.padding(horizontal = MARGEN)) {
                Text(nombre, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyLarge)
                Secundario(que, Modifier.padding(bottom = 10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
        Secundario("Cifras orientativas, no una pauta médica. Con una enfermedad o medicación de por medio, consulta a un médico o dietista.", Modifier.padding(horizontal = MARGEN, vertical = 20.dp))
    }
    if (eligiendo) ElegirDia(d.hoy, { eligiendo = false }) { eligiendo = false; modelo.cena(it) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ElegirDia(hoy: LocalDate, cerrar: () -> Unit, elegir: (LocalDate) -> Unit) {
    var dia by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
        cerrar, title = { Text("¿Qué día?") },
        text = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (0L..13L).map(hoy::plusDays).forEach { f -> FilterChip(dia == f.toString(), { dia = f.toString() }, { Text(if (f == hoy) "Hoy" else "${DIAS_CORTOS[f.dayOfWeek.value - 1]} ${f.dayOfMonth}") }) }
            }
        },
        confirmButton = { TextButton({ elegir(LocalDate.parse(dia!!)) }, enabled = dia != null) { Text("Guardar") } },
        dismissButton = { TextButton(cerrar) { Text("Cancelar") } },
    )
}
