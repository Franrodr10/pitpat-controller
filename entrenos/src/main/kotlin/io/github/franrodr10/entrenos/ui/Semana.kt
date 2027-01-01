package io.github.franrodr10.entrenos.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.franrodr10.comun.Cifras
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.entrenos.DIAS
import io.github.franrodr10.entrenos.Datos
import io.github.franrodr10.entrenos.FilaHecha
import io.github.franrodr10.entrenos.FilaPlanificada
import io.github.franrodr10.entrenos.ModeloVista
import io.github.franrodr10.entrenos.fechaCorta
import io.github.franrodr10.entrenos.hora
import io.github.franrodr10.entrenos.miles
import io.github.franrodr10.entrenos.motor.Calculos
import io.github.franrodr10.entrenos.motor.Foco
import io.github.franrodr10.entrenos.motor.Tipo
import io.github.franrodr10.entrenos.motor.diaParaPierna
import io.github.franrodr10.entrenos.motor.lunes

@Composable
internal fun PantallaSemana(d: Datos, modelo: ModeloVista, abrir: (Encima) -> Unit) {
    var salto by rememberSaveable { mutableLongStateOf(0) }
    /** Id de la sesión que se edita, o el día en negativo para una nueva. */
    var editando by rememberSaveable { mutableStateOf<Long?>(null) }
    val lunes = d.hoy.lunes().plusWeeks(salto)
    val domingo = lunes.plusDays(6)
    LaunchedEffect(lunes) { modelo.hacer { verSemana(lunes) } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("semana").padding(bottom = 32.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = MARGEN, end = 8.dp, top = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(when (salto) { 0L -> "Esta semana"; 1L -> "La que viene"; -1L -> "La pasada"; else -> "Semana" }, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                Secundario("${fechaCorta(lunes)} – ${fechaCorta(domingo)}")
            }
            IconButton({ salto-- }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Semana anterior") }
            IconButton({ salto++ }, enabled = salto < 8) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Semana siguiente") }
        }
        Carga(d, salto, Modifier.padding(horizontal = MARGEN, vertical = 16.dp))
        Calculos.piernaAntesDeBjj(d.planificadas.map { it.motor() }.filter { it.fecha >= maxOf(lunes, d.hoy) && it.fecha <= domingo.plusDays(1) }).filter { it.fecha <= domingo }.forEach {
            val otroDia = diaParaPierna(d.planificadas.map { p -> p.motor() }, it, d.hoy)
            FranjaConBotones(
                "Pierna el ${DIAS[it.fecha.dayOfWeek.value - 1].lowercase()} y BJJ al día siguiente.",
                listOfNotNull("Cambiar a torso" to { modelo.arreglarPierna(it.id, null) }, otroDia?.let { dia -> "Pasarla al ${DIAS[dia.dayOfWeek.value - 1].lowercase()}" to { modelo.arreglarPierna(it.id, dia) } }),
                Modifier.padding(horizontal = MARGEN, vertical = 4.dp),
            )
        }
        (0L..6L).map(lunes::plusDays).forEach { dia ->
            val hechas = d.hechas(dia)
            val planes = d.sesiones(dia).filter { !it.hecha }
            Column(Modifier.padding(horizontal = MARGEN)) {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(DIAS[dia.dayOfWeek.value - 1], style = MaterialTheme.typography.titleMedium, color = if (dia == d.hoy) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    Secundario(if (dia == d.hoy) "  ${dia.dayOfMonth} · hoy" else "  ${dia.dayOfMonth}", Modifier.weight(1f))
                    if (d.ajustes.usarPasos && dia <= d.hoy) (d.andado.dias[dia] ?: if (dia == d.hoy) 0 else null)?.let { n -> Text("${miles(n)} pasos", Modifier.padding(end = if (dia < d.hoy) 0.dp else 4.dp), style = MaterialTheme.typography.bodyMedium.merge(Cifras)) }
                        ?: Secundario("sin pasos guardados")
                    if (dia >= d.hoy) IconButton({ editando = -dia.dayOfWeek.value.toLong() }) { Icon(Icons.Filled.Add, "Añadir sesión el ${DIAS[dia.dayOfWeek.value - 1].lowercase()}") }
                }
                if (hechas.isEmpty() && planes.isEmpty()) Secundario("Descanso", Modifier.padding(bottom = 12.dp))
                hechas.forEach { LineaHecha(it) { abrir(Encima.Registrar(hecha = it.id)) } }
                planes.forEach { s -> LineaPlan(s, pasada = dia < d.hoy) { if (dia < d.hoy) abrir(Encima.Registrar(planificada = s.id)) else editando = s.id } }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }

    editando?.let { id ->
        val s = d.planificadas.firstOrNull { it.id == id }
        if (id > 0 && s == null) return@let
        val dias = (1..7).filter { lunes.plusDays(it - 1L) >= d.hoy }
        EditarSesion(
            if (s == null) "Nueva sesión" else "Cambiar sesión",
            s?.motor()?.let { Edicion(it.tipo, it.fecha.dayOfWeek.value, s.hora, it.minutos, it.foco, it.suave) } ?: Edicion(Tipo.GIMNASIO, (-id).toInt(), "19:00", 60, Foco.COMPLETO, false),
            conSuave = true, quitar = s?.let { { modelo.hacer { quitarSesion(it) }; editando = null } }, cerrar = { editando = null }, dias = dias,
        ) { e ->
            val fila = FilaPlanificada(s?.id ?: 0, lunes.plusWeeks(if (e.otraSemana) 1 else 0).plusDays(e.dia - 1L).toString(), e.hora, e.tipo.name, e.minutos, e.foco?.name, e.suave)
            modelo.hacer { if (e.otraSemana) verSemana(lunes.plusWeeks(1)); guardarSesion(fila) }
            editando = null
        }
    }
}

@Composable
private fun LineaPlan(s: FilaPlanificada, pasada: Boolean, tocar: () -> Unit) {
    val tipo = Tipo.valueOf(s.tipo)
    Row(Modifier.fillMaxWidth().clickable(onClick = tocar).padding(vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Marca(tipo)
        Column(Modifier.weight(1f)) {
            Text(tipo.texto, style = MaterialTheme.typography.bodyLarge)
            Secundario(listOfNotNull(s.foco?.let { Foco.valueOf(it).texto }, hora(s.hora), "${s.minutos} min", "suave".takeIf { s.suave }).joinToString(" · "))
        }
        Text(if (pasada) "Registrar" else "Cambiar", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun LineaHecha(h: FilaHecha, tocar: () -> Unit) {
    val tipo = Tipo.valueOf(h.tipo)
    Row(Modifier.fillMaxWidth().clickable(onClick = tocar).padding(vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Marca(tipo)
        Column(Modifier.weight(1f)) {
            Text("${tipo.texto}, hecho", style = MaterialTheme.typography.bodyLarge)
            Secundario("${h.minutos} min · intensidad ${h.intensidad} · cansancio ${h.cansancio}")
        }
        Text(miles(h.minutos * h.intensidad), style = MaterialTheme.typography.titleMedium.merge(Cifras))
    }
}

/** La carga de la semana frente a la habitual de Fran y su tope. */
@Composable
private fun Carga(d: Datos, salto: Long, modifier: Modifier) {
    val lunes = d.hoy.lunes().plusWeeks(salto)
    val hechas = d.hechas.map { it.motor() }
    val hecha = Calculos.cargaSemana(hechas, lunes)
    val prevista = Calculos.cargaPrevista(hechas, d.planificadas.map { it.motor() }, lunes, d.hoy)
    val habitual = Calculos.cargaHabitual(hechas, minOf(lunes, d.hoy.lunes()))
    val tope = habitual?.let { it * (100 + d.ajustes.umbrales.sobrecarga) / 100 }
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
            Column {
                Secundario(if (salto < 0) "Carga de la semana" else "Carga prevista")
                Text(miles(prevista), style = MaterialTheme.typography.headlineMedium.merge(Cifras))
            }
            if (salto == 0L && hecha > 0) Secundario("${miles(hecha)} ya hecha")
        }
        val maximo = maxOf(prevista, tope ?: 0, 1) * 1.1f
        val fondo = MaterialTheme.colorScheme.surfaceVariant; val lleno = MaterialTheme.colorScheme.primary; val claro = lleno.copy(alpha = 0.35f); val raya = MaterialTheme.colorScheme.onSurface
        Canvas(Modifier.fillMaxWidth().height(18.dp).clearAndSetSemantics {}) {
            val r = CornerRadius(4.dp.toPx()); val alto = 10.dp.toPx(); val y = (size.height - alto) / 2
            drawRoundRect(fondo, Offset(0f, y), Size(size.width, alto), r)
            drawRoundRect(claro, Offset(0f, y), Size(size.width * prevista / maximo, alto), r)
            drawRoundRect(lleno, Offset(0f, y), Size(size.width * hecha / maximo, alto), r)
            habitual?.let { x -> (size.width * x / maximo).let { drawLine(raya, Offset(it, 0f), Offset(it, size.height), 2.dp.toPx()) } }
        }
        Secundario(
            if (habitual == null) "Minutos por intensidad. Cuando lleves cuatro semanas registradas, aquí saldrá tu media para comparar."
            else "La raya es tu media de cuatro semanas: ${miles(habitual)}. A partir de ${miles(tope!!)} te propondría aflojar.",
        )
    }
}
