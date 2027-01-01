package io.github.franrodr10.gastos.ui

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.franrodr10.gastos.Avisos
import io.github.franrodr10.gastos.BuildConfig
import io.github.franrodr10.gastos.Conexion
import io.github.franrodr10.gastos.Datos
import io.github.franrodr10.gastos.ModeloVista
import io.github.franrodr10.gastos.Situacion
import io.github.franrodr10.gastos.fechaLarga
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

private enum class Pregunta { BORRAR, DESCONECTAR }

@Composable
internal fun PantallaAjustes(datos: Datos, situacion: Situacion, modelo: ModeloVista, conectarOtro: () -> Unit, abrirWeb: (String) -> Unit) {
    var enInforme by rememberSaveable { mutableStateOf(false) }
    if (enInforme) {
        BackHandler { enInforme = false }
        return PantallaInforme(situacion, modelo) { enInforme = false }
    }
    val contexto = LocalContext.current
    var pregunta by rememberSaveable { mutableStateOf<Pregunta?>(null) }
    var cual by remember { mutableStateOf<Conexion?>(null) }
    var conAvisos by remember { mutableStateOf(Avisos.permitidos(contexto)) }
    val pedirAvisos = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { conAvisos = it }
    val libre = situacion.ocupado == null

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("ajustes").padding(bottom = 72.dp)) {
        Titulo("Ajustes")
        Apartado("Bancos")
        datos.conexiones.forEach { c ->
            val valida = !c.rechazada && c.caduca > System.currentTimeMillis()
            Column(Modifier.padding(horizontal = MARGEN, vertical = 8.dp), Arrangement.spacedBy(6.dp)) {
                Text(c.banco, style = MaterialTheme.typography.bodyLarge)
                val dias = Duration.ofMillis(c.caduca - System.currentTimeMillis()).toDays()
                if (valida) Text(
                    "Solo lectura. El permiso dura hasta el ${fechaLarga(Instant.ofEpochMilli(c.caduca))}.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                ) else FranjaAviso("El permiso ha caducado. Renuévalo para seguir recibiendo movimientos.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val renovar = { modelo.renovar(c, abrirWeb) }
                    if (!valida || dias < 10) Button(renovar, enabled = libre) { Text("Renovar permiso") } else OutlinedButton(renovar, enabled = libre) { Text("Renovar permiso") }
                    TextButton({ cual = c; pregunta = Pregunta.DESCONECTAR }, enabled = libre) { Text("Desconectar") }
                }
            }
        }
        TextButton(conectarOtro, Modifier.padding(horizontal = 8.dp), enabled = libre) { Text(if (datos.conexiones.isEmpty()) "Conectar un banco" else "Conectar otro banco") }
        if (!conAvisos && Build.VERSION.SDK_INT >= 33) {
            Text("La app puede avisarte una semana antes de que caduque el permiso.", Modifier.padding(horizontal = MARGEN), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton({ pedirAvisos.launch(Manifest.permission.POST_NOTIFICATIONS) }, Modifier.padding(horizontal = 8.dp)) { Text("Permitir ese aviso") }
        }

        Apartado("Informe para Leno")
        Text(
            "Cuenta cómo escribe Sabadell cada tipo de movimiento, sin importes, fechas, cuentas ni nombres. Lo lees antes y lo compartes tú.",
            Modifier.padding(horizontal = MARGEN), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton({ enInforme = true }, Modifier.padding(horizontal = 8.dp)) { Text("Ver el informe") }

        Apartado("Seguridad")
        Row(
            Modifier.fillMaxWidth().toggleable(situacion.bloqueo, role = Role.Switch, onValueChange = modelo::cambiarBloqueo).padding(horizontal = MARGEN, vertical = 10.dp),
            Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
        ) {
            Text("Pedir la huella al abrir", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(situacion.bloqueo, null)
        }
        TextButton({ pregunta = Pregunta.BORRAR }, Modifier.padding(horizontal = 8.dp), enabled = libre) { Text("Borrar todo", color = MaterialTheme.colorScheme.error) }
        Text("Gastos ${BuildConfig.VERSION_NAME}", Modifier.padding(horizontal = MARGEN, vertical = 20.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    when (pregunta) {
        Pregunta.BORRAR -> Confirmar("¿Borrar todo?", "Se cierran los permisos del banco y se borran del móvil los movimientos, la clave y lo que has comprobado. No se puede deshacer.", "Borrar todo", { pregunta = null }) { pregunta = null; modelo.borrarTodo() }
        Pregunta.DESCONECTAR -> Confirmar("¿Desconectar ${cual?.banco.orEmpty()}?", "Se cierra el permiso de lectura. Los movimientos que ya están en el móvil se quedan.", "Desconectar", { pregunta = null }) { pregunta = null; cual?.let(modelo::desconectar) }
        null -> Unit
    }
}

@Composable
private fun Confirmar(titulo: String, texto: String, boton: String, cerrar: () -> Unit, aceptar: () -> Unit) = AlertDialog(
    onDismissRequest = cerrar, title = { Text(titulo) }, text = { Text(texto) },
    confirmButton = { TextButton(aceptar) { Text(boton, color = MaterialTheme.colorScheme.error) } },
    dismissButton = { TextButton(cerrar) { Text("Cancelar") } },
)

@Composable
private fun PantallaInforme(situacion: Situacion, modelo: ModeloVista, volver: () -> Unit) {
    var conComercios by rememberSaveable { mutableStateOf(false) }
    val portapapeles = LocalClipboard.current
    val ambito = rememberCoroutineScope()
    val contexto = LocalContext.current
    LaunchedEffect(conComercios) { modelo.prepararInforme(conComercios) }
    val texto = situacion.informe.orEmpty()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 72.dp)) {
        IconButton(volver, Modifier.padding(start = 8.dp, top = 8.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver a Ajustes") }
        Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(14.dp)) {
            Text("Informe para Leno", style = MaterialTheme.typography.headlineMedium)
            Text("Léelo antes de mandarlo: las letras tapadas salen como «x» y los números como «0».", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                Modifier.fillMaxWidth().toggleable(conComercios, role = Role.Switch) { conComercios = it }.padding(vertical = 6.dp),
                Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Incluir nombres de tiendas", style = MaterialTheme.typography.bodyLarge)
                    Text("Ayuda a clasificar los gastos desde el primer día. Los nombres de personas siguen tapados.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(conComercios, null)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({
                    contexto.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, texto), "Compartir el informe"))
                }, enabled = texto.isNotEmpty()) { Text("Compartir") }
                OutlinedButton({ ambito.launch { portapapeles.setClipEntry(ClipEntry(ClipData.newPlainText("Informe de Gastos", texto))) } }, enabled = texto.isNotEmpty()) { Text("Copiar") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Surface(Modifier.fillMaxWidth().testTag("informe"), color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = MaterialTheme.shapes.medium) {
                SelectionContainer { Text(texto, Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
            }
        }
    }
}
