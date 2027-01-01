package io.github.franrodr10.entrenos.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.franrodr10.comun.Apartado
import io.github.franrodr10.comun.Cifras
import io.github.franrodr10.comun.Contador
import io.github.franrodr10.comun.Franja
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.comun.Titulo
import io.github.franrodr10.entrenos.COMIDAS
import io.github.franrodr10.entrenos.Datos
import io.github.franrodr10.entrenos.FilaDiario
import io.github.franrodr10.entrenos.FilaPropuesta
import io.github.franrodr10.entrenos.ModeloVista
import io.github.franrodr10.entrenos.fechaLarga
import io.github.franrodr10.entrenos.hora
import io.github.franrodr10.entrenos.horas
import io.github.franrodr10.entrenos.miles
import io.github.franrodr10.entrenos.motor.Cambio
import io.github.franrodr10.entrenos.motor.Foco
import io.github.franrodr10.entrenos.motor.Manos
import io.github.franrodr10.entrenos.motor.PlanDieta
import io.github.franrodr10.entrenos.motor.Regla
import io.github.franrodr10.entrenos.motor.Respuesta
import io.github.franrodr10.entrenos.motor.Tipo
import io.github.franrodr10.entrenos.motor.boton
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
internal fun PantallaHoy(d: Datos, modelo: ModeloVista, abrir: (Encima) -> Unit, irDieta: () -> Unit, irAjustes: () -> Unit) {
    val hoy = d.hoy
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).testTag("hoy").padding(bottom = 32.dp)) {
        Titulo("Hoy", fechaLarga(hoy))

        d.pendientes.firstOrNull()?.let { TarjetaPropuesta(it, modelo, Modifier.padding(horizontal = MARGEN, vertical = 4.dp)) }
        if (d.pendientes.size > 1) TextButton({ abrir(Encima.Propuestas) }, Modifier.padding(horizontal = 8.dp)) { Text("Ver las ${d.pendientes.size} propuestas") }
        zonasEnDescanso(d).forEach { Franja("Deja descansar: $it.", LocalExtra.current.fondoAviso, LocalExtra.current.aviso, Modifier.padding(horizontal = MARGEN, vertical = 4.dp)) }

        // Entreno
        val hechas = d.hechas(hoy)
        val quedan = d.sesiones(hoy).filter { !it.hecha }
        if (hechas.isEmpty() && quedan.isEmpty()) Text("Día de descanso", Modifier.padding(horizontal = MARGEN, vertical = 12.dp), style = MaterialTheme.typography.headlineSmall)
        quedan.forEach { s ->
            Row(Modifier.fillMaxWidth().padding(horizontal = MARGEN, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                val tipo = Tipo.valueOf(s.tipo)
                Marca(tipo)
                Column(Modifier.weight(1f)) {
                    Text(tipo.texto, style = MaterialTheme.typography.headlineSmall)
                    Secundario(listOfNotNull(s.foco?.let { Foco.valueOf(it).texto }, hora(s.hora), "${s.minutos} min", "suave".takeIf { s.suave }).joinToString(" · "))
                }
                Button({ abrir(Encima.Registrar(planificada = s.id)) }) { Text("Registrar") }
            }
        }
        hechas.forEach { h ->
            Row(Modifier.fillMaxWidth().padding(horizontal = MARGEN, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                val tipo = Tipo.valueOf(h.tipo)
                Marca(tipo)
                Column(Modifier.weight(1f)) {
                    Text("${tipo.texto}, hecho", style = MaterialTheme.typography.headlineSmall)
                    Secundario("${h.minutos} min · intensidad ${h.intensidad} · carga ${miles(h.minutos * h.intensidad)}")
                }
                TextButton({ abrir(Encima.Registrar(hecha = h.id)) }) { Text("Cambiar") }
            }
        }
        // Lo de ayer, por si se quedó sin apuntar. Sin insistir más allá.
        d.sesiones(hoy.minusDays(1)).filter { !it.hecha }.forEach { s ->
            TextButton({ abrir(Encima.Registrar(planificada = s.id)) }, Modifier.padding(horizontal = 8.dp)) { Text("Registrar ${Tipo.valueOf(s.tipo).texto.let { if (it == "BJJ") it else it.lowercase() }} de ayer") }
        }
        TextButton({ abrir(Encima.Registrar()) }, Modifier.padding(horizontal = 8.dp)) { Text("Registrar otro entreno") }

        PasosDeHoy(d, modelo)

        d.plan(hoy)?.let { Comida(d, it, modelo, abrir, irDieta) }

        // Registro del día
        RegistroDiario(d, modelo)

        val sinCopia = d.ajustes.ultimaCopia ?: d.ajustes.inicio
        if (sinCopia != null && ChronoUnit.DAYS.between(sinCopia, hoy) >= 30) {
            HorizontalDivider(Modifier.padding(horizontal = MARGEN, vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(horizontal = MARGEN), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Secundario("Hace más de un mes que no guardas una copia.", Modifier.weight(1f))
                TextButton(irAjustes) { Text("Guardar") }
            }
        }
    }
}

/** Zonas que Fran aceptó evitar en los últimos catorce días. */
internal fun zonasEnDescanso(d: Datos): List<String> = d.propuestas
    .filter { it.respuesta == Respuesta.ACEPTADA.name && it.regla == Regla.MOLESTIA.name && LocalDate.parse(it.decidida!!) > d.hoy.minusDays(14) }
    .mapNotNull { when (val c = Cambio.leer(it.cambio)) { is Cambio.Evitar -> c.zona; is Cambio.Consultar -> c.zona; else -> null } }.distinct()

@Composable
internal fun TarjetaPropuesta(p: FilaPropuesta, modelo: ModeloVista, modifier: Modifier = Modifier) {
    val regla = Regla.valueOf(p.regla)
    val cambio = Cambio.leer(p.cambio)
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer, shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(18.dp), Arrangement.spacedBy(8.dp)) {
            Text(regla.titulo, style = MaterialTheme.typography.titleSmall)
            Text(p.texto, style = MaterialTheme.typography.titleMedium)
            Text(p.motivo, style = MaterialTheme.typography.bodyMedium)
            Button({ modelo.responder(p, Respuesta.ACEPTADA) }, Modifier.fillMaxWidth().padding(top = 4.dp)) { Text(cambio.boton) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    { modelo.responder(p, Respuesta.RECHAZADA) }, border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onPrimaryContainer),
                ) { Text("Rechazar") }
                TextButton({ modelo.responder(p, Respuesta.POSPUESTA) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onPrimaryContainer)) { Text("Posponer") }
            }
        }
    }
}

internal fun manosDelDia(d: Datos, plan: PlanDieta, dia: LocalDate): Manos {
    val base = d.diaComida(dia)?.manos ?: if (d.esEntreno(dia)) plan.entreno else plan.descanso
    return if (dia == d.hoy) base.copy(carbohidrato = base.carbohidrato + d.manosPorPasos) else base
}

internal fun kcalDelDia(d: Datos, plan: PlanDieta, dia: LocalDate): Int =
    (if (d.esEntreno(dia)) plan.kcalEntreno else plan.kcalDescanso) + ((if (dia == d.hoy) d.manosPorPasos else 0) - if (d.cenaQueCompensa(dia) != null) 1 else 0) * PlanDieta.KCAL_MANO

/** Lo que hace distinto a ese día: una cena, compensarla o haber andado de más. */
internal fun porQueCambia(d: Datos, dia: LocalDate): String {
    val cena = when {
        d.cenas.any { it.fecha == dia.toString() } -> if (dia == d.hoy) " Hoy tienes cena: disfrútala." else " Ese día tienes cena."
        d.cenaQueCompensa(dia) != null -> " Una mano menos por la cena."
        else -> ""
    }
    val pasos = when {
        dia != d.hoy -> ""
        d.manosPorPasos > 0 -> " Con ${if (d.manosPorPasos == 1) "una mano" else "dos manos"} más por lo que has andado."
        d.andado.objetivo == null && d.ajustes.pasosExtra > 0 -> " Y unos ${miles(d.ajustes.pasosExtra)} pasos más de lo normal."
        else -> ""
    }
    return cena + pasos
}

@Composable
private fun Comida(d: Datos, plan: PlanDieta, modelo: ModeloVista, abrir: (Encima) -> Unit, irDieta: () -> Unit) {
    Apartado(if (d.esEntreno(d.hoy)) "Comida de un día de entreno" else "Comida de un día de descanso")
    FilaManos(manosDelDia(d, plan, d.hoy), Modifier.padding(horizontal = MARGEN))
    Secundario("Unas ${miles(kcalDelDia(d, plan, d.hoy))} kcal.${porQueCambia(d, d.hoy)}", Modifier.padding(horizontal = MARGEN, vertical = 8.dp))
    d.menu(d.hoy).forEach { (m, p) ->
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Ver el plato") { abrir(Encima.Plato(p.id, d.hoy.toString(), m.name)) }.padding(horizontal = MARGEN, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            p.ingredientes.firstOrNull()?.let { Dibujo(it.alimento, Modifier.size(52.dp).clip(MaterialTheme.shapes.medium)) }
            Column(Modifier.weight(1f)) { Secundario(m.texto); Text(p.nombre, style = MaterialTheme.typography.bodyLarge) }
        }
    }
    TextButton(irDieta, Modifier.padding(horizontal = 8.dp)) { Text("Ver el menú con los gramos") }
    Text("¿Qué tal has comido?", Modifier.padding(start = MARGEN, end = MARGEN, top = 8.dp), style = MaterialTheme.typography.bodyLarge)
    Row(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        val puesta = d.diario(d.hoy)?.comida
        COMIDAS.forEach { c -> FilterChip(puesta == c, { modelo.dia(d.hoy) { it.copy(comida = if (it.comida == c) null else c) } }, { Text(c) }) }
    }
}

@Composable
internal fun FilaManos(m: Manos, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        listOf(Triple("${m.proteina}", "palmas", "proteína"), Triple("${m.carbohidrato}", "manos", "hidratos"), Triple("${m.grasa}", "pulgares", "grasa"), Triple("${m.verdura}+", "puños", "verdura")).forEach { (n, medida, que) ->
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(n, style = MaterialTheme.typography.headlineMedium.merge(Cifras))
                Text(medida, style = MaterialTheme.typography.bodyMedium)
                Text(que, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1)
            }
        }
    }
}

@Composable
private fun RegistroDiario(d: Datos, modelo: ModeloVista) {
    val fila = d.diario(d.hoy)
    fun cambiar(f: (FilaDiario) -> FilaDiario) = modelo.dia(d.hoy, f)
    Apartado("Cómo estás hoy")
    Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(14.dp)) {
        CampoNumero("Peso en ayunas", fila?.peso, PESOS, Modifier.fillMaxWidth(), "kg") { p -> cambiar { it.copy(peso = p) } }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Sueño", style = MaterialTheme.typography.bodyLarge)
            val habitual = d.diarios.firstOrNull { it.sueno != null }?.sueno ?: 7.0
            // El primer toque apunta lo de la última vez; a partir de ahí, de media en media hora.
            val sueno = fila?.sueno
            if (sueno == null) FilledTonalButton({ cambiar { it.copy(sueno = habitual) } }) { Text("Apuntar ${horas(habitual)}") }
            else Contador("sueño", horas(sueno), { cambiar { it.copy(sueno = (sueno - 0.5).coerceAtLeast(0.0)) } }, { cambiar { it.copy(sueno = (sueno + 0.5).coerceAtMost(14.0)) } })
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Energía", style = MaterialTheme.typography.bodyLarge)
            Escala("Energía", 5, fila?.energia, "Agotado" to "A tope", { n -> cambiar { it.copy(energia = if (it.energia == n) null else n) } })
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Agujetas", style = MaterialTheme.typography.bodyLarge)
            Escala("Agujetas", 5, fila?.agujetas, "Ninguna" to "Muchas", { n -> cambiar { it.copy(agujetas = if (it.agujetas == n) null else n) } })
        }
        Secundario("Se guarda solo. Apunta lo que quieras: nada es obligatorio.")
    }
}
