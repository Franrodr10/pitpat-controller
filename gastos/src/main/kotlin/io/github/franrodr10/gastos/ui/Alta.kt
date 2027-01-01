package io.github.franrodr10.gastos.ui

import android.content.ClipData
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.franrodr10.gastos.Enlaces
import io.github.franrodr10.gastos.ModeloVista
import io.github.franrodr10.gastos.Situacion
import io.github.franrodr10.gastos.motor.Banco
import io.github.franrodr10.gastos.motor.normalizar
import kotlinx.coroutines.launch

/** Los tres pasos para conectar un banco. El primero se hace en la web de Enable Banking; los otros dos, aquí. */
@Composable
internal fun Alta(modelo: ModeloVista, situacion: Situacion, abrirWeb: (String) -> Unit, alCerrar: (() -> Unit)?, conexiones: Int = 0) {
    var paso by rememberSaveable(situacion.hayClave) { mutableIntStateOf(if (situacion.hayClave) 3 else 1) }
    // Al terminar de conectar otro banco se vuelve solo.
    val alEntrar = rememberSaveable { conexiones }
    LaunchedEffect(conexiones, situacion.ocupado) { if (alCerrar != null && conexiones > alEntrar && situacion.ocupado == null) alCerrar() }
    val elegir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(modelo::elegirClave) }

    Box(Modifier.fillMaxSize().systemBarsPadding()) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 72.dp)) {
            Titulo("Conecta tu banco", "Se hace una vez y lleva unos diez minutos. Después los movimientos entran solos.")
            Paso(1, "Crea tu acceso de lectura", paso, { paso = 1 }) { PasoUno(abrirWeb) { paso = 2 } }
            Paso(2, "Elige el archivo de la clave", paso, { paso = 2 }) {
                Parrafo("Es el que se ha descargado al registrar la aplicación. Está en Descargas y termina en .pem. No le cambies el nombre.")
                Button({ elegir.launch(arrayOf("*/*")) }, enabled = situacion.ocupado == null) { Text("Elegir archivo") }
            }
            Paso(3, "Conecta el banco", paso, { if (situacion.hayClave) paso = 3 }) { PasoTres(modelo, situacion, abrirWeb) }
            if (alCerrar != null) TextButton(alCerrar, Modifier.padding(horizontal = 8.dp, vertical = 12.dp)) { Text("Volver") }
        }
        if (situacion.ocupado != null) Trabajando(situacion.ocupado, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun Paso(numero: Int, titulo: String, actual: Int, abrir: () -> Unit, contenido: @Composable ColumnScope.() -> Unit) {
    val hecho = numero < actual
    HorizontalDivider(Modifier.padding(horizontal = MARGEN), color = MaterialTheme.colorScheme.outlineVariant)
    Row(
        Modifier.fillMaxWidth().clickable(enabled = numero != actual, onClick = abrir).padding(horizontal = MARGEN, vertical = 16.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Surface(
            Modifier.size(28.dp), CircleShape,
            color = if (numero == actual) MaterialTheme.colorScheme.primary else if (hecho) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (hecho) Icon(Icons.Filled.Check, "Hecho", Modifier.size(18.dp)) else Text("$numero", style = MaterialTheme.typography.labelLarge)
            }
        }
        Text(titulo, style = MaterialTheme.typography.titleMedium, color = if (numero > actual) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
    }
    if (numero == actual) {
        Column(Modifier.padding(start = MARGEN + 42.dp, end = MARGEN, bottom = 24.dp), Arrangement.spacedBy(14.dp), content = contenido)
    }
}

@Composable
private fun Parrafo(texto: String) = Text(texto, style = MaterialTheme.typography.bodyLarge)

@Composable
private fun PasoUno(abrirWeb: (String) -> Unit, seguir: () -> Unit) {
    Parrafo("Enable Banking es el servicio que lee la cuenta. Es gratis para tus propias cuentas y no puede mover dinero. Su web está en inglés; aquí tienes qué tocar.")
    Button({ abrirWeb(Enlaces.PANEL) }) { Text("Abrir Enable Banking") }
    Parrafo("Entra con tu correo y abre en este móvil el enlace que te manden.")
    Parrafo("En «Add a new application», elige «Production» y deja marcado «Generate in the browser».")
    Parrafo("Copia cada dato en su casilla:")
    Column(Modifier.testTag("datos")) {
        Dato("Application name", "Gastos")
        Dato("Allowed redirect URLs", Enlaces.VUELTA)
        Dato("Application description", "Uso personal")
        Dato("Data protection email", null)
        Dato("Privacy policy URL", Enlaces.PRIVACIDAD)
        Dato("Terms of service URL", Enlaces.CONDICIONES)
    }
    Parrafo("Pulsa «Register». Se descargará un archivo que termina en .pem.")
    Parrafo("En la aplicación que acabas de crear, pulsa «Activate by linking accounts», elige Spain, Sabadell y «personal», y pulsa «Link». Entra en tu banco y acepta.")
    Button(seguir) { Text("Ya tengo el archivo") }
}

@Composable
private fun Dato(casilla: String, valor: String?) {
    val portapapeles = LocalClipboard.current
    val ambito = rememberCoroutineScope()
    var copiado by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(casilla, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valor ?: "Tu correo", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (valor != null) TextButton({
            ambito.launch { portapapeles.setClipEntry(ClipEntry(ClipData.newPlainText(casilla, valor))) }
            copiado = true
        }) { Text(if (copiado) "Copiado" else "Copiar") }
    }
}

@Composable
private fun PasoTres(modelo: ModeloVista, situacion: Situacion, abrirWeb: (String) -> Unit) {
    var buscando by rememberSaveable { mutableStateOf(false) }
    var texto by rememberSaveable { mutableStateOf("") }
    var pegando by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(situacion.hayClave) { if (situacion.hayClave) modelo.cargarBancos() }
    val libre = situacion.ocupado == null

    Parrafo("Se abre la web de tu banco para que des permiso. La app no ve tu usuario ni tu contraseña.")
    val bancos = situacion.bancos
    when {
        situacion.cargandoBancos -> CircularProgressIndicator()
        bancos == null -> OutlinedButton(modelo::cargarBancos, enabled = libre) { Text("Ver los bancos") }
        else -> {
            val propios = bancos.filter { b -> listOf("SABADELL", "MYINVESTOR").any { it in normalizar(b.nombre) } }
            propios.forEach { b -> BotonBanco(b, libre) { modelo.conectar(b, abrirWeb) } }
            if (!buscando && propios.isNotEmpty()) TextButton({ buscando = true }) { Text("Buscar otro banco") }
            else {
                OutlinedTextField(texto, { texto = it }, Modifier.fillMaxWidth(), label = { Text("Nombre del banco") }, singleLine = true)
                bancos.filter { normalizar(texto) in normalizar(it.nombre) && it !in propios }.take(if (texto.isBlank()) 5 else 12).forEach { b ->
                    BotonBanco(b, libre) { modelo.conectar(b, abrirWeb) }
                }
            }
            TextButton({ pegando = true }) { Text("He dado permiso y no he vuelto a la app") }
        }
    }
    if (pegando) PegarDireccion({ pegando = false }) { pegando = false; modelo.volver(Uri.parse(it.trim())) }
}

@Composable
private fun BotonBanco(banco: Banco, libre: Boolean, conectar: () -> Unit) =
    Button(conectar, Modifier.fillMaxWidth(), enabled = libre) { Text("Conectar ${banco.nombre}") }

@Composable
private fun PegarDireccion(cerrar: () -> Unit, usar: (String) -> Unit) {
    var direccion by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text("Pega la dirección") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("En la página «Permiso concedido» que se quedó abierta en el navegador, toca «Copiar la dirección» y pégala aquí.")
                OutlinedTextField(direccion, { direccion = it }, label = { Text("Dirección") }, maxLines = 4)
            }
        },
        confirmButton = { TextButton({ usar(direccion) }, enabled = "code=" in direccion || "error=" in direccion) { Text("Seguir") } },
        dismissButton = { TextButton(cerrar) { Text("Cancelar") } },
    )
}
