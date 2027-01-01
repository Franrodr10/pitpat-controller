package io.github.franrodr10.entrenos.ui

import android.Manifest
import android.net.Uri
import android.os.Build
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import io.github.franrodr10.comun.Apartado
import io.github.franrodr10.comun.Contador
import io.github.franrodr10.comun.CopiaCifrada
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.comun.Titulo
import io.github.franrodr10.entrenos.BuildConfig
import io.github.franrodr10.entrenos.Datos
import io.github.franrodr10.entrenos.ModeloVista
import io.github.franrodr10.entrenos.Recordatorio
import io.github.franrodr10.entrenos.fechaCorta
import io.github.franrodr10.entrenos.horas
import io.github.franrodr10.entrenos.numero
import java.time.LocalTime

private data class Umbral(val clave: String, val texto: String, val valor: Double, val paso: Double, val rango: ClosedRange<Double>, val entero: Boolean, val escribir: (Double) -> String)

@Composable
internal fun PantallaAjustes(d: Datos, modelo: ModeloVista, verPropuestas: () -> Unit) {
    var pregunta by rememberSaveable { mutableStateOf<String?>(null) }
    var archivo by rememberSaveable { mutableStateOf<String?>(null) }
    val contexto = LocalContext.current
    var conPermiso by remember { mutableStateOf(Recordatorio.permitidos(contexto)) }
    val permiso = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { conPermiso = it }
    val guardar = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { it?.let { u -> archivo = u.toString(); pregunta = "guardar" } }
    val abrir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> archivo = u.toString(); pregunta = "restaurar" } }
    val a = d.ajustes

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("ajustes").padding(bottom = 32.dp)) {
        Titulo("Ajustes")
        Apartado("Meta")
        Fila("Peso que quieres", "${numero(a.meta ?: 0.0)} kg, con un margen de ${numero(a.umbrales.margen)}") { TextButton({ pregunta = "meta" }) { Text("Cambiar") } }

        Apartado("Semana tipo")
        Secundario("Los cambios valen desde la semana que viene. Esta se cambia en Semana.", Modifier.padding(horizontal = MARGEN))
        ListaPlantilla(d, modelo, tambienEsta = false)

        AjustesPasos(d, modelo)

        Apartado("Avisos")
        if (!conPermiso && Build.VERSION.SDK_INT >= 33) Fila("Los avisos están apagados", "Sin ellos tienes que acordarte tú.") { TextButton({ permiso.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Permitir") } }
        Interruptor("Al acabar cada entreno", a.avisoEntreno) { modelo.hacer { ponerAvisoEntreno(it) } }
        Interruptor("Una vez al día, para el registro", a.avisoDiario != null) { modelo.avisoDiario(if (it) LocalTime.of(8, 0) else null) }
        a.avisoDiario?.let { h -> Fila("Hora del aviso diario", null) { Contador("hora del aviso", h.toString().removePrefix("0"), { modelo.avisoDiario(h.minusMinutes(15)) }, { modelo.avisoDiario(h.plusMinutes(15)) }) } }

        Apartado("Cuándo te propongo algo")
        Secundario("Son puntos de partida. Si una regla salta demasiado o nunca, muévela.", Modifier.padding(horizontal = MARGEN))
        val u = a.umbrales
        listOf(
            Umbral("estancado", "Peso estancado: baja menos de", u.estancado, 0.05, 0.0..0.3, false) { "${numero(it, 2)} kg" },
            Umbral("rapido", "Bajada rápida: más de", u.rapido, 0.1, 0.3..1.0, false) { "${numero(it, 1)} kg" },
            Umbral("margen", "Margen alrededor de la meta", u.margen, 0.5, 0.5..3.0, false) { "${numero(it, 1)} kg" },
            Umbral("sobrecarga", "Sobrecarga: por encima de tu media", u.sobrecarga.toDouble(), 5.0, 10.0..100.0, true) { "${it.toInt()} %" },
            Umbral("suenoCorto", "Noches cortas: menos de", u.suenoCorto, 0.5, 4.0..8.0, false) { horas(it) },
            Umbral("cansancio", "Cansancio alto: desde", u.cansancio.toDouble(), 1.0, 4.0..10.0, true) { "${it.toInt()}" },
            Umbral("molestia", "Molestia que cuenta: desde", u.molestia.toDouble(), 1.0, 2.0..9.0, true) { "${it.toInt()}" },
            Umbral("suenoBueno", "Sueño para ofrecer BJJ de noche", u.suenoBueno, 0.5, 6.0..9.0, false) { horas(it) },
        ).forEach { x ->
            fun poner(v: Double) { val n = v.coerceIn(x.rango.start, x.rango.endInclusive); modelo.hacer { ponerUmbral(x.clave, if (x.entero) n.toInt().toString() else String.format(java.util.Locale.ROOT, "%.2f", n)) } }
            Fila(x.texto, null) { Contador(x.texto, x.escribir(x.valor), { poner(x.valor - x.paso) }, { poner(x.valor + x.paso) }) }
        }
        TextButton(verPropuestas, Modifier.padding(horizontal = 8.dp)) { Text("Ver propuestas y decisiones") }

        Apartado("Copia de seguridad")
        Secundario(
            "Un archivo cifrado con tu contraseña, en la carpeta que elijas. " + (a.ultimaCopia?.let { "La última, el ${fechaCorta(it)}." } ?: "Aún no has guardado ninguna."),
            Modifier.padding(horizontal = MARGEN),
        )
        Row(Modifier.padding(horizontal = 8.dp)) {
            TextButton({ guardar.launch("entrenos-${d.hoy}.copia") }) { Text("Guardar una copia") }
            TextButton({ abrir.launch(arrayOf("*/*")) }) { Text("Recuperar") }
        }
        TextButton({ pregunta = "borrar" }, Modifier.padding(horizontal = 8.dp)) { Text("Borrar todo", color = MaterialTheme.colorScheme.error) }
        Secundario("Entrenos ${BuildConfig.VERSION_NAME}. Sin acceso a internet.", Modifier.padding(horizontal = MARGEN, vertical = 20.dp))
    }

    when (pregunta) {
        "meta" -> {
            var nueva by rememberSaveable { mutableStateOf(a.meta) }
            AlertDialog(
                { pregunta = null }, title = { Text("Cambiar la meta") },
                text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Text("El plan de comida se calcula otra vez con tu peso de ahora."); CampoNumero("Peso que quieres", nueva, PESOS, Modifier.fillMaxWidth(), "kg") { nueva = it } } },
                confirmButton = { TextButton({ nueva?.let { m -> modelo.hacer { cambiarMeta(m) } }; pregunta = null }, enabled = nueva != null && nueva != a.meta) { Text("Cambiar") } },
                dismissButton = { TextButton({ pregunta = null }) { Text("Cancelar") } },
            )
        }
        "guardar" -> Contrasena("Protege la copia", "Elige una contraseña de al menos ${CopiaCifrada.LARGO_MINIMO} caracteres. Sin ella nadie puede abrir la copia, tú tampoco.", "Guardar", repetir = true, { pregunta = null }) { pregunta = null; modelo.guardarCopia(Uri.parse(archivo), it) }
        "restaurar" -> Contrasena("Recuperar la copia", "Sustituye todo lo que hay ahora en la app.", "Recuperar", repetir = false, { pregunta = null }) { pregunta = null; modelo.restaurar(Uri.parse(archivo), it) }
        "borrar" -> AlertDialog(
            { pregunta = null }, title = { Text("¿Borrar todo?") }, text = { Text("Se borran entrenos, pesos, semana y propuestas. No se puede deshacer.") },
            confirmButton = { TextButton({ pregunta = null; modelo.hacer { borrarTodo() } }) { Text("Borrar todo", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ pregunta = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
internal fun Fila(texto: String, debajo: String?, accion: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = MARGEN, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(texto, style = MaterialTheme.typography.bodyLarge)
            if (debajo != null) Secundario(debajo)
        }
        accion()
    }
}

@Composable
internal fun Interruptor(texto: String, puesto: Boolean, cambiar: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(puesto, role = Role.Switch, onValueChange = cambiar).padding(horizontal = MARGEN, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(texto, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(puesto, null)
    }
}

@Composable
private fun Contrasena(titulo: String, texto: String, boton: String, repetir: Boolean, cerrar: () -> Unit, seguir: (String) -> Unit) {
    // Sin rememberSaveable: la contraseña no se escribe en ningún sitio.
    var una by remember { mutableStateOf("") }
    var otra by remember { mutableStateOf("") }
    AlertDialog(
        cerrar, title = { Text(titulo) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(texto)
                OutlinedTextField(una, { una = it }, label = { Text("Contraseña") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = if (repetir) ImeAction.Next else ImeAction.Done))
                if (repetir) OutlinedTextField(otra, { otra = it }, label = { Text("Repítela") }, singleLine = true, isError = otra.isNotEmpty() && otra != una, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done))
            }
        },
        confirmButton = { TextButton({ seguir(una) }, enabled = una.length >= CopiaCifrada.LARGO_MINIMO && (!repetir || una == otra)) { Text(boton) } },
        dismissButton = { TextButton(cerrar) { Text("Cancelar") } },
        // Un toque fuera por error no debe tirar lo que se ha escrito.
        properties = DialogProperties(dismissOnClickOutside = false),
    )
}
