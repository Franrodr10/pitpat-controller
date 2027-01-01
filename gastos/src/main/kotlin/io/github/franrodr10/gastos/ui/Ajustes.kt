package io.github.franrodr10.gastos.ui

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.BackHandler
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.franrodr10.comun.Apartado
import io.github.franrodr10.comun.Franja
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.comun.Titulo
import io.github.franrodr10.gastos.BuildConfig
import io.github.franrodr10.gastos.EstadoLector
import io.github.franrodr10.gastos.GastosApp
import io.github.franrodr10.gastos.ModeloVista
import io.github.franrodr10.gastos.Salud
import kotlinx.coroutines.launch

@Composable
internal fun PantallaAjustes(lector: EstadoLector, ocupado: Boolean, modelo: ModeloVista) {
    var enInforme by rememberSaveable { mutableStateOf(false) }
    if (enInforme) {
        BackHandler { enInforme = false }
        return PantallaInforme(modelo) { enInforme = false }
    }
    val contexto = LocalContext.current
    val bloqueo by modelo.bloqueo.collectAsStateWithLifecycle()
    var borrar by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("ajustes").padding(bottom = 72.dp)) {
        Titulo("Ajustes")
        Apartado("Lector de avisos")
        Column(Modifier.padding(horizontal = MARGEN)) {
            val mal = problema(lector)
            if (mal == null) Text("Funciona.", style = MaterialTheme.typography.bodyLarge) else Franja(mal, LocalExtra.current.fondoAviso, LocalExtra.current.aviso)
        }
        if (lector.salud != Salud.NO_INSTALADO) TextButton({ (contexto.applicationContext as GastosApp).lector.abrir()?.let(contexto::startActivity) }, Modifier.padding(horizontal = 8.dp)) { Text("Abrir el lector") }

        Apartado("Informe para Leno")
        Secundario("Cuenta cómo escribe Sabadell cada aviso y cada línea del listado, sin importes, fechas, cuentas ni nombres. Lo lees antes y lo compartes tú.", Modifier.padding(horizontal = MARGEN))
        TextButton({ enInforme = true }, Modifier.padding(horizontal = 8.dp)) { Text("Ver el informe") }

        Apartado("Seguridad")
        Row(Modifier.fillMaxWidth().toggleable(bloqueo, role = Role.Switch, onValueChange = modelo::cambiarBloqueo).padding(horizontal = MARGEN, vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Text("Pedir la huella al abrir", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(bloqueo, null)
        }
        TextButton({ borrar = true }, Modifier.padding(horizontal = 8.dp), enabled = !ocupado) { Text("Borrar todo", color = MaterialTheme.colorScheme.error) }
        Secundario("Gastos ${BuildConfig.VERSION_NAME}. Sin acceso a internet: nada sale del móvil si no lo compartes tú.", Modifier.padding(horizontal = MARGEN, vertical = 20.dp))
    }
    if (borrar) AlertDialog(
        { borrar = false }, title = { Text("¿Borrar todo?") }, text = { Text("Se borran los movimientos, los avisos guardados y los listados. En el banco no cambia nada. No se puede deshacer.") },
        confirmButton = { TextButton({ borrar = false; modelo.borrarTodo() }) { Text("Borrar todo", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ borrar = false }) { Text("Cancelar") } },
    )
}

@Composable
private fun PantallaInforme(modelo: ModeloVista, volver: () -> Unit) {
    val portapapeles = LocalClipboard.current; val ambito = rememberCoroutineScope(); val contexto = LocalContext.current
    LaunchedEffect(Unit) { modelo.prepararInforme() }
    val texto = modelo.informe.collectAsStateWithLifecycle().value.orEmpty()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 72.dp)) {
        IconButton(volver, Modifier.padding(start = 8.dp, top = 8.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver a Ajustes") }
        Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(14.dp)) {
            Text("Informe para Leno", style = MaterialTheme.typography.headlineMedium)
            Secundario("Léelo antes de mandarlo: lo tapado sale como «x» y los números como «0».")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ contexto.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, texto), "Compartir el informe")) }, enabled = texto.isNotEmpty()) { Text("Compartir") }
                OutlinedButton({ ambito.launch { portapapeles.setClipEntry(ClipEntry(ClipData.newPlainText("Informe de Gastos", texto))) } }, enabled = texto.isNotEmpty()) { Text("Copiar") }
            }
            Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = MaterialTheme.shapes.medium) {
                SelectionContainer { Text(texto, Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
            }
        }
    }
}
