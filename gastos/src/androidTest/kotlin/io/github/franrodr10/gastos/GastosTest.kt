package io.github.franrodr10.gastos

import android.app.Activity
import android.app.Instrumentation
import android.content.ContentValues
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Base64
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.franrodr10.gastos.motor.MADRID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.time.Clock
import java.time.LocalDate

/**
 * El lector está instalado de verdad y dos apps de mentira ponen avisos como los pondrían el banco y Google Wallet.
 * Todos los nombres, importes y textos son inventados.
 */
@RunWith(AndroidJUnit4::class)
class GastosTest {
    private val instrumentacion = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentacion.targetContext.applicationContext as GastosApp
    private val consultas get() = app.base.consultas()
    private val creados = mutableListOf<Uri>()
    private var actividad: MainActivity? = null

    @get:Rule val regla = createEmptyComposeRule()

    @Before fun antes() { runBlocking { app.gestor.borrarTodo() } }
    @After fun despues() {
        actividad?.let { a -> instrumentacion.runOnMainSync { a.finishAndRemoveTask() } }; instrumentacion.waitForIdleSync()
        creados.forEach { app.contentResolver.delete(it, null, null) }
        ordenar("cmd uimode night no"); ordenar("settings put system font_scale 1.0"); quitarAvisos(); GastosApp.reloj = Clock.systemDefaultZone()
    }

    private fun abrir(intento: Intent = Intent(app, MainActivity::class.java)) { actividad = instrumentacion.startActivitySync(intento.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity }
    private fun ordenar(orden: String) = instrumentacion.uiAutomation.executeShellCommand(orden).use { ParcelFileDescriptor.AutoCloseInputStream(it).readBytes().decodeToString() }
    private fun esperar(texto: String) = try { regla.waitUntil(15_000) { hay(texto) } } catch (e: Throwable) { throw AssertionError("No aparece «$texto»", e) }
    private fun hay(texto: String) = regla.onAllNodesWithText(texto, true).fetchSemanticsNodes().isNotEmpty()
    private fun tocar(texto: String, parte: Boolean = false) = regla.onAllNodesWithText(texto, parte).onFirst().performClick()
    private fun bajarA(texto: String) = regla.onAllNodesWithText(texto, true).onFirst().performScrollTo()
    private fun hasta(que: String, condicion: suspend () -> Boolean) = try { regla.waitUntil(15_000) { runBlocking { condicion() } } } catch (e: Throwable) { throw AssertionError("No ha pasado: $que. ${runBlocking { consultas.movimientos() }}", e) }
    private fun movimientos() = runBlocking { consultas.movimientos() }

    private fun foto(nombre: String) {
        regla.waitForIdle(); Thread.sleep(400)
        val carpeta = File(app.getExternalFilesDir(null), "fotos").apply { mkdirs() }
        FileOutputStream(File(carpeta, "$nombre.png")).use { instrumentacion.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private var numero = 100
    /** Un aviso de verdad en la barra de Android. */
    private fun avisar(paquete: String, titulo: String, texto: String) {
        fun b(t: String) = Base64.encodeToString(t.toByteArray(), Base64.NO_WRAP)
        ordenar("am broadcast -n $paquete/io.github.franrodr10.prueba.Emisor --ei id ${numero++} --es titulo ${b(titulo)} --es texto ${b(texto)}")
    }
    private fun quitarAvisos() = listOf("com.bancsabadell.prueba", "com.google.android.apps.walletnfcrel").forEach { ordenar("am broadcast -n $it/io.github.franrodr10.prueba.Emisor --ei quitar 1") }
    private fun banco(titulo: String, texto: String) = avisar("com.bancsabadell.prueba", titulo, texto)
    private fun wallet(comercio: String, texto: String) = avisar("com.google.android.apps.walletnfcrel", comercio, texto)

    private fun archivo(nombre: String, datos: ByteArray, tipo: String = "application/vnd.ms-excel"): Uri = app.contentResolver.insert(
        MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, nombre); put(MediaStore.Downloads.MIME_TYPE, tipo) },
    )!!.also { u -> creados += u; app.contentResolver.openOutputStream(u)!!.use { it.write(datos) } }
    private fun listado(nombre: String) = instrumentacion.context.assets.open(nombre).use { it.readBytes() }

    /** Hace de ventana de archivos y devuelve [uri]. */
    private fun eligiendo(uri: Uri, hacer: () -> Unit) {
        val m = Instrumentation.ActivityMonitor(IntentFilter(Intent.ACTION_OPEN_DOCUMENT).apply { addDataType("*/*") }, Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri)), true)
        instrumentacion.addMonitor(m); try { hacer() } finally { instrumentacion.removeMonitor(m) }
    }

    private fun aviso(app: String, dia: Int, hora: Int, titulo: String, texto: String) = FilaAviso(0, app, LocalDate.of(2027, 2, dia).atTime(hora, 0).atZone(MADRID).toInstant().toEpochMilli(), titulo, texto)
    private fun hoyEs(d: LocalDate) { GastosApp.reloj = Clock.fixed(d.atTime(12, 0).atZone(MADRID).toInstant(), MADRID) }

    @Test fun los_avisos_llegan_solos() {
        abrir(); esperar("Aquí saldrá cada pago"); foto("01-vacio")
        // El número de la tarjeta va a propósito: Android lo confunde con un código y lo taparía sin el permiso del paso del ordenador.
        wallet("Cafetería El Puerto", "3,40 € con Visa ••1234"); banco("Compra con tarjeta", "Has pagado 3,40 € en CAFETERIA EL PUERTO con tu tarjeta 5402********1234")
        hasta("un solo café") { consultas.avisos().size == 2 && consultas.movimientos().size == 1 }
        movimientos().single().let { assertEquals(-340, it.centimos); assertEquals("BANCO,WALLET", it.origenes.split(",").sorted().joinToString(",")); assertEquals("Cafetería El Puerto", it.concepto) }
        banco("Recibo domiciliado", "Se ha cargado en tu cuenta un recibo de COMPAÑIA DE LUZ por importe de 65,31 €")
        banco("Bizum recibido", "Has recibido un Bizum de 20,00 € de Carlos R.")
        banco("Compra rechazada", "Compra rechazada de 300,00 € en TIENDA"); banco("Novedades", "Novedades en tu cuenta: 12,50 €")
        banco("Firma digital", "Tu código para firmar es 482913. No lo compartas."); wallet("Supermercado Centro", "45,20 € con Visa ••1234")
        hasta("cuatro movimientos") { consultas.movimientos().size == 4 && consultas.avisos().size == 7 }
        assertTrue("ningún código guardado", runBlocking { consultas.avisos() }.none { "482913" in it.texto })
        assertEquals(listOf(-6531L, -4520L, -340L, 2000L), movimientos().map { it.centimos }.sorted())
        esperar("Supermercado Centro"); foto("02-movimientos")
        tocar("Cafetería El Puerto"); esperar("Los avisos"); esperar("Aún no está en ningún listado"); foto("03-detalle"); regla.onNodeWithContentDescription("Volver a la lista").performClick()
        tocar("Avisos"); esperar("Sin entender"); foto("04-avisos"); regla.onNodeWithTag("avisos").performScrollToNode(hasText("No mueve dinero", true)); foto("05-avisos-abajo")
        tocar("Ajustes"); esperar("Funciona."); foto("06-ajustes")
        // Volver a leer no repite nada, tampoco si el lector se reinstalara y empezara a numerar de nuevo.
        runBlocking { app.gestor.sincronizar(); consultas.guardar(FilaAjuste("visto", "99999")); app.gestor.sincronizar() }
        assertEquals(4, movimientos().size); assertEquals(7, runBlocking { consultas.avisos() }.size)
    }

    @Test fun el_listado_manda_y_no_duplica() {
        hoyEs(LocalDate.of(2027, 2, 27))
        runBlocking {
            app.gestor.recibir(listOf(
                aviso("WALLET", 25, 19, "Supermercado Centro", "45,20 € con Visa ••1234"), aviso("SABADELL", 26, 9, "Compra con tarjeta", "Has pagado 1,50 € en MAQUINA CAFE"),
                aviso("SABADELL", 24, 10, "Recibo", "Se ha cargado un recibo de COMERCIALIZADORA DE LUZ por importe de 65,31 €"), aviso("WALLET", 23, 20, "Gasolinera Sur", "100,00 € con Visa ••1234"),
            ))
        }
        assertEquals(4, movimientos().size)
        abrir(); tocar("Listado"); esperar("Elegir el archivo"); foto("10-listado")
        // Un archivo que no es, y luego el Excel antiguo como el del banco.
        eligiendo(archivo("carta.pdf", "%PDF-1.7".toByteArray(), "application/pdf")) { tocar("Elegir el archivo"); esperar("Es un PDF"); foto("11-pdf"); tocar("Entendido") }
        eligiendo(archivo("movimientos.xls", listado("sabadell.xls"))) { tocar("Elegir el archivo"); esperar("Los saldos cuadran") }
        foto("12-resumen"); assertEquals("mirar no guarda", 4, movimientos().size)
        bajarA("Guardar"); tocar("Guardar"); esperar("Los que has traído"); foto("13-guardado")
        assertEquals("7 del banco y la gasolinera, que aún puede llegar", 8, movimientos().size); assertEquals(7, movimientos().count { it.confirmado }); assertEquals(3, movimientos().count { it.confirmado && it.momento != null })
        assertEquals(listOf(7, 4, 3, 0), runBlocking { consultas.listados() }.single().let { listOf(it.lineas, it.nuevas, it.confirmadas, it.repetidas) })

        // El mismo periodo en otro formato, compartido desde otra app: todo repetido.
        val otro = archivo("movimientos.xlsx", listado("moderno.xlsx"), XLSX)
        app.startActivity(Intent(Intent.ACTION_SEND).setType(XLSX).putExtra(Intent.EXTRA_STREAM, otro).setPackage(app.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
        esperar("Ya los habías traído"); foto("14-repetido"); bajarA("Guardar"); tocar("Guardar"); hasta("segundo listado") { consultas.listados().size == 2 }
        assertEquals(8, movimientos().size)

        // La semana siguiente, en texto: enlaza con lo anterior, confirma la compra que tardó y retira la retención de la gasolinera.
        hoyEs(LocalDate.of(2027, 3, 8))
        val semana = "26/02/2027|COMPRA TARJ. 5402XXXXXXXX1234 SUPERMERCADO CENTRO-VALENCIA|25/02/2027|-45.20|3476.93||\n01/03/2027|COMPRA TARJ. 5402XXXXXXXX1234 GASOLINERA SUR|23/02/2027|-52.10|3424.83||\n07/03/2027|RECIBO GIMNASIO|07/03/2027|-35.00|3389.83||\n"
        eligiendo(archivo("semana.txt", semana.toByteArray(), "text/plain")) { tocar("Elegir el archivo"); esperar("Avisos que el banco no tiene"); foto("15-semana"); bajarA("Guardar"); tocar("Guardar") }
        hasta("tercer listado") { consultas.listados().size == 3 }
        assertEquals(10, movimientos().size); assertEquals(listOf(-10000L), movimientos().filter { it.sinBanco }.map { it.centimos })
        assertEquals("cuadra con el banco", 338983L - 300000L, movimientos().filter { it.cuenta }.sumOf { it.centimos })
        bajarA("Cuánto cubren los avisos"); foto("16-cobertura")
        tocar("Movimientos"); esperar("GIMNASIO"); foto("17-movimientos"); regla.onNodeWithTag("movimientos").performScrollToNode(hasText("El banco no lo tiene", true)); foto("18-retencion")
        tocar("Supermercado Centro"); esperar("Saldo después"); foto("19-detalle"); regla.onNodeWithContentDescription("Volver a la lista").performClick()

        // Un listado que no enlaza avisa del hueco.
        eligiendo(archivo("hueco.txt", "20/03/2027|CAFE|20/03/2027|-1.00|100.00||\n".toByteArray(), "text/plain")) { tocar("Listado"); regla.onNodeWithTag("listado"); bajarA("Elegir el archivo"); tocar("Elegir el archivo"); esperar("Puede faltar algo entre el 7 de marzo y el 20 de marzo"); foto("20-hueco"); bajarA("Cancelar"); tocar("Cancelar") }
        hasta("cancelado") { consultas.listados().size == 3 && consultas.movimientos().size == 10 }

        // El informe no lleva nada personal.
        tocar("Ajustes"); tocar("Ver el informe"); esperar("CUÁNTO CUBREN"); foto("21-informe")
        val informe = runBlocking { app.gestor.informe("x", "y") }; File(app.getExternalFilesDir(null), "informe.txt").writeText(informe)
        for (x in listOf("PEDRO", "GÓMEZ", "GOMEZ", "LUC", "1234", "45,20", "4520", "GASOLINERA", "SUPERMERCADO", "VALENCIA")) assertFalse(x, x in informe.uppercase())
        regla.onNodeWithContentDescription("Volver a Ajustes").performClick(); bajarA("Borrar todo"); tocar("Borrar todo"); esperar("¿Borrar todo?"); regla.onAllNodesWithText("Borrar todo").onLast().performClick()
        hasta("vacío") { consultas.movimientos().isEmpty() && consultas.avisos().isEmpty() && consultas.listados().isEmpty() }
    }

    @Test fun en_otra_moneda() {
        hoyEs(LocalDate.of(2027, 2, 27))
        runBlocking { app.gestor.recibir(listOf(aviso("WALLET", 26, 9, "STEAMGAMES.COM", "$25.00 con Visa ••1234"))) }
        abrir(); esperar("25,00 USD"); foto("25-dolares"); assertFalse(movimientos().single().cuenta)
        runBlocking { app.gestor.guardar(app.gestor.preparar("27/02/2027|COMPRA TARJ. 5402XXXXXXXX1234 STEAMGAMES.COM|26/02/2027|-23.12|100.00||\n".toByteArray())) }
        movimientos().single().let { assertEquals(-2312, it.centimos); assertEquals("EUR", it.moneda); assertTrue(it.cuenta) }; assertNull(runBlocking { consultas.movimiento(999) })
    }

    @Test fun oscuro_y_con_letra_grande() {
        ordenar("cmd uimode night yes"); ordenar("settings put system font_scale 1.3"); Thread.sleep(2500)
        hoyEs(LocalDate.of(2027, 2, 27)); runBlocking { app.gestor.recibir(listOf(aviso("WALLET", 26, 9, "Cafetería El Puerto", "3,40 € con Visa ••1234"), aviso("SABADELL", 26, 10, "Novedades", "Novedades en tu cuenta: 12,50 €"))) }
        abrir(); esperar("Cafetería"); foto("30-oscuro-movimientos"); tocar("Listado"); esperar("Elegir el archivo"); foto("31-oscuro-listado")
        eligiendo(archivo("m.xls", listado("sabadell.xls"))) { bajarA("Elegir el archivo"); tocar("Elegir el archivo"); esperar("Los saldos cuadran") }; foto("32-oscuro-resumen")
        tocar("Avisos"); esperar("Sin entender"); foto("33-oscuro-avisos"); tocar("Ajustes"); esperar("Informe para Leno"); foto("34-oscuro-ajustes")
    }

    private companion object { const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" }
}
