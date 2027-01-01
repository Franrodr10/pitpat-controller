package io.github.franrodr10.entrenos.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.franrodr10.comun.Apartado
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.entrenos.DIAS_CORTOS
import io.github.franrodr10.entrenos.Datos
import io.github.franrodr10.entrenos.ModeloVista
import io.github.franrodr10.entrenos.diaConArticulo
import io.github.franrodr10.entrenos.fechaLarga
import io.github.franrodr10.entrenos.miles
import io.github.franrodr10.entrenos.motor.Calculos
import io.github.franrodr10.entrenos.motor.Cuenta
import io.github.franrodr10.entrenos.motor.Fase
import io.github.franrodr10.entrenos.motor.Momento
import io.github.franrodr10.entrenos.motor.Plato
import java.time.LocalDate

@Composable
internal fun PantallaDieta(d: Datos, modelo: ModeloVista, abrir: (Encima) -> Unit) {
    var parte by rememberSaveable { mutableIntStateOf(0) }
    val guardado = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(parte, containerColor = MaterialTheme.colorScheme.background) { listOf("Menú", "Platos", "Porciones").forEachIndexed { i, t -> Tab(parte == i, { parte = i }, text = { Text(t, maxLines = 1) }) } }
        guardado.SaveableStateProvider(parte) {
            when (parte) {
                0 -> MenuDelDia(d, modelo, abrir)
                1 -> Platos(d, modelo, abrir)
                else -> Porciones(d, abrir)
            }
        }
    }
}

@Composable
private fun MenuDelDia(d: Datos, modelo: ModeloVista, abrir: (Encima) -> Unit) {
    var salto by rememberSaveable { mutableIntStateOf(0) }
    var eligiendo by rememberSaveable { mutableStateOf(false) }
    val dia = d.hoy.plusDays(salto.toLong()); val plan = d.plan(dia) ?: return
    val entreno = d.esEntreno(dia); val menu = d.menu(dia); val pasos = if (salto == 0) d.manosPorPasos else 0
    Column(Modifier.fillMaxSize()) {
    // Los días se quedan arriba aunque se baje por el menú.
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = MARGEN, vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
        (0..6).forEach { n -> val f = d.hoy.plusDays(n.toLong()); FilterChip(salto == n, { salto = n }, { Text(if (n == 0) "Hoy" else "${DIAS_CORTOS[f.dayOfWeek.value - 1]} ${f.dayOfMonth}") }) }
    }
    // Cada día empieza por arriba.
    val bajada = key(salto) { rememberScrollState() }
    Column(Modifier.fillMaxSize().verticalScroll(bajada).testTag("dieta").padding(bottom = 32.dp)) {
        Apartado(if (entreno) "Día de entreno" else "Día de descanso")
        FilaManos(manosDelDia(d, plan, dia), Modifier.padding(horizontal = MARGEN))
        Secundario("Unas ${miles(kcalDelDia(d, plan, dia))} kcal.${porQueCambia(d, dia)}", Modifier.padding(horizontal = MARGEN, vertical = 8.dp))

        if (menu.isEmpty()) Secundario("Un momento, lo estoy pensando.", Modifier.padding(horizontal = MARGEN, vertical = 12.dp))
        Column(Modifier.padding(horizontal = MARGEN, vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
            menu.forEach { (m, p) -> TarjetaComida(m, p, p.id in d.favoritos, antes = d.diaComida(dia)?.previa == m, { modelo.hacer { favorito(p.id, it) } }, { abrir(Encima.Plato(p.id, dia.toString(), m.name)) }) { abrir(Encima.Cambiar(dia.toString(), m.name)) } }
            if (menu.isNotEmpty() && Momento.CENA !in menu) Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(16.dp)) { Secundario("Cena"); Text("Cenas fuera: disfrútala", style = MaterialTheme.typography.titleMedium) }
            }
        }
        if (menu.isNotEmpty()) {
            if (pasos > 0) Text("Por lo que has andado, suma ${if (pasos == 1) "una mano" else "dos manos"} de hidratos donde quieras: ${if (pasos == 1) "80 g de pan o dos plátanos pequeños" else "160 g de pan o 110 g de arroz en seco"}.", Modifier.padding(horizontal = MARGEN, vertical = 4.dp), style = MaterialTheme.typography.bodyLarge)
            Secundario("En total: ${menu.values.fold(Cuenta()) { a, p -> a + p.cuenta }.texto(", ")}.", Modifier.padding(horizontal = MARGEN, vertical = 4.dp))
            TextButton({ modelo.otroMenu(dia) }, Modifier.padding(horizontal = 8.dp)) { Text("Proponer otro menú") }
        }

        Apartado("Tu semana de comida")
        Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(6.dp)) {
            val hoy = d.plan(d.hoy) ?: plan; val media = hoy.media(d.plantilla.map { it.dia }.distinct().size)
            Text("Los días de entreno, unas ${miles(hoy.kcalEntreno)} kcal; los de descanso, unas ${miles(hoy.kcalDescanso)}. De media, ${miles(media)} kcal y ${hoy.proteinaGramos} g de proteína al día" + if (d.ajustes.fase == Fase.BAJADA) ", para ir bajando poco a poco." else ", para mantenerte.", style = MaterialTheme.typography.bodyLarge)
            val real = Calculos.gastoReal(d.diarios.map { it.motor() }, d.hoy, media)
            Secundario(if (real == null) "Calculado para un gasto de ${miles(hoy.gasto)} kcal al día. Con tres semanas de pesajes verás el tuyo de verdad." else "Según tus tres últimas semanas gastas unas ${miles(real)} kcal al día, si has comido lo previsto.")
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
        Secundario("Cifras orientativas, no una pauta médica. Con una enfermedad o medicación de por medio, consulta a un médico o dietista.", Modifier.padding(horizontal = MARGEN, vertical = 20.dp))
    }
    }
    if (eligiendo) ElegirDia(d.hoy, { eligiendo = false }) { eligiendo = false; modelo.cena(it) }
}

/** Una comida del día, con lo que pesa cada cosa en crudo y ya cocinada. */
@Composable
private fun TarjetaComida(m: Momento, p: Plato, favorito: Boolean, antes: Boolean, alFavorito: (Boolean) -> Unit, ver: () -> Unit, cambiar: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = MaterialTheme.shapes.large) {
        Column(Modifier.clickable(onClickLabel = "Ver el plato", onClick = ver).padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Secundario(if (antes) "${m.texto}, antes de entrenar" else m.texto, Modifier.weight(1f)); Estrella(p.nombre, favorito, alFavorito)
            }
            Text(p.nombre, style = MaterialTheme.typography.titleLarge)
            Secundario(p.cuenta.texto(), Modifier.padding(top = 2.dp, bottom = 6.dp))
            p.ingredientes.forEach { LineaIngrediente(it, Modifier.padding(end = 8.dp)) }
            TextButton(cambiar) { Text("Cambiar") }
        }
    }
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
