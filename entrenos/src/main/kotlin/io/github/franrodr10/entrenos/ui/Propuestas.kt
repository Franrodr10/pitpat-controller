package io.github.franrodr10.entrenos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.franrodr10.comun.Apartado
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.entrenos.Datos
import io.github.franrodr10.entrenos.ModeloVista
import io.github.franrodr10.entrenos.fechaCorta
import io.github.franrodr10.entrenos.motor.Regla
import io.github.franrodr10.entrenos.motor.Respuesta
import java.time.LocalDate

@Composable
internal fun PantallaPropuestas(d: Datos, modelo: ModeloVista, cerrar: () -> Unit) {
    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).testTag("propuestas").padding(bottom = 32.dp)) {
        IconButton(cerrar, Modifier.padding(4.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
        Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(10.dp)) {
            Text("Propuestas", style = MaterialTheme.typography.headlineMedium)
            Secundario("Con el primer botón el cambio se hace solo. Rechazar una regla la calla dos semanas; posponerla, dos días.")
            if (d.pendientes.isEmpty()) Text("No hay ninguna pendiente.", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
            d.pendientes.forEach { TarjetaPropuesta(it, modelo) }
        }
        val decididas = d.propuestas.filter { it.respuesta != null }
        if (decididas.isNotEmpty()) Apartado("Lo que has decidido")
        decididas.forEach { p ->
            Column(Modifier.padding(horizontal = MARGEN)) {
                Text(p.texto, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyLarge)
                Secundario("${Respuesta.valueOf(p.respuesta!!).texto} el ${fechaCorta(LocalDate.parse(p.decidida!!))} · ${Regla.valueOf(p.regla).titulo}")
                Secundario(p.motivo, Modifier.padding(bottom = 12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}
