package io.github.franrodr10.entrenos.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.comun.Titulo
import io.github.franrodr10.entrenos.DIAS
import io.github.franrodr10.entrenos.Datos
import io.github.franrodr10.entrenos.FilaPlantilla
import io.github.franrodr10.entrenos.ModeloVista
import io.github.franrodr10.entrenos.hora
import io.github.franrodr10.entrenos.motor.Fase
import io.github.franrodr10.entrenos.motor.Foco
import io.github.franrodr10.entrenos.motor.PlanDieta
import io.github.franrodr10.entrenos.motor.Tipo
import io.github.franrodr10.entrenos.miles

internal val PESOS = 45.0..180.0

/** Lo mínimo para empezar: peso y meta. De ahí sale el plan de comida. */
@Composable
internal fun Principio(modelo: ModeloVista) {
    var peso by rememberSaveable { mutableStateOf<Double?>(null) }
    var meta by rememberSaveable { mutableStateOf<Double?>(null) }
    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState())) {
        Titulo("Empecemos por el peso", "Con estos dos datos sale el plan de comida. Todo se queda en este móvil: la app no tiene acceso a internet.")
        Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(16.dp)) {
            CampoNumero("Tu peso de hoy", peso, PESOS, Modifier.fillMaxWidth(), "kg") { peso = it }
            CampoNumero("El peso en el que quieres estar", meta, PESOS, Modifier.fillMaxWidth(), "kg") { meta = it }
            val p = peso; val m = meta
            if (p != null && m != null) {
                val fase = PlanDieta.faseInicial(p, m)
                val plan = PlanDieta.calcular(p, m, fase)
                Secundario(
                    "Unas ${miles(plan.kcalEntreno)} kcal los días de entreno y ${miles(plan.kcalDescanso)} los de descanso, contando manos y sin pesar comida. " +
                        if (fase == Fase.BAJADA) "Bajarías sobre un kilo al mes." else "Es para mantenerte.",
                )
            }
            Button({ modelo.hacer { empezar(p!!, m!!) } }, enabled = p != null && m != null) { Text("Seguir") }
        }
    }
}

@Composable
internal fun RevisarSemana(d: Datos, modelo: ModeloVista) {
    val avisos = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { modelo.hacer { semanaRevisada() } }
    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState())) {
        Titulo("Tu semana tipo", "Toca una sesión para cambiar el día, la hora o la duración. La hora sirve para avisarte al acabar; cada semana la puedes mover a tu gusto.")
        ListaPlantilla(d, modelo, tambienEsta = true)
        Button(
            { if (Build.VERSION.SDK_INT >= 33) avisos.launch(Manifest.permission.POST_NOTIFICATIONS) else modelo.hacer { semanaRevisada() } },
            Modifier.padding(horizontal = MARGEN, vertical = 20.dp),
        ) { Text("Está bien así") }
    }
}

/** La semana tipo, sesión a sesión. Se usa al empezar y en Ajustes. */
@Composable
internal fun ListaPlantilla(d: Datos, modelo: ModeloVista, tambienEsta: Boolean) {
    var editando by rememberSaveable { mutableStateOf<Long?>(null) }
    Column {
        d.plantilla.forEach { p ->
            val s = p.sesion()
            Column(Modifier.clickable { editando = p.id }.padding(horizontal = MARGEN)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Marca(s.tipo)
                    Column(Modifier.weight(1f)) {
                        Text(DIAS[p.dia - 1], style = MaterialTheme.typography.bodyLarge)
                        Secundario(listOfNotNull(s.tipo.texto, s.foco?.texto?.lowercase(), hora(p.hora), "${p.minutos} min").joinToString(" · "))
                    }
                    Text("Cambiar", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
        TextButton({ editando = 0 }, Modifier.padding(horizontal = 8.dp)) { Text("Añadir una sesión") }
    }
    editando?.let { id ->
        val fila = d.plantilla.firstOrNull { it.id == id } ?: FilaPlantilla(0, 3, "19:00", Tipo.GIMNASIO.name, Tipo.GIMNASIO.minutos, Foco.COMPLETO.name)
        EditarSesion(
            if (id == 0L) "Nueva sesión" else "Cambiar sesión",
            Edicion(Tipo.valueOf(fila.tipo), fila.dia, fila.hora, fila.minutos, fila.foco?.let(Foco::valueOf), false), conSuave = false,
            quitar = if (id == 0L) null else ({ modelo.hacer { guardarPlantilla(fila, borrar = true, tambienEsta = tambienEsta) }; editando = null }),
            cerrar = { editando = null },
        ) { e ->
            modelo.hacer { guardarPlantilla(fila.copy(dia = e.dia, hora = e.hora, tipo = e.tipo.name, minutos = e.minutos, foco = e.foco?.name), tambienEsta = tambienEsta) }
            editando = null
        }
    }
}
