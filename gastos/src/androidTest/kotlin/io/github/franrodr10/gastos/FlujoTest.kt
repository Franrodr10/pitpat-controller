package io.github.franrodr10.gastos

import android.app.Instrumentation
import android.content.ContentValues
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import io.github.franrodr10.gastos.BancoSimulado.Companion.movimiento
import io.github.franrodr10.gastos.motor.Respuesta
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.security.KeyPairGenerator
import java.util.Base64

private const val APLICACION = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee"

@RunWith(AndroidJUnit4::class)
class FlujoTest {
    private val instrumentacion: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentacion.targetContext.applicationContext as GastosApp
    private val par = KeyPairGenerator.getInstance("RSA").apply { initialize(4096) }.generateKeyPair()
    private val pem = "-----BEGIN PRIVATE KEY-----\n${Base64.getMimeEncoder().encodeToString(par.private.encoded)}\n-----END PRIVATE KEY-----\n"
    private val banco = BancoSimulado(par.public, APLICACION)
    private val regla = createEmptyComposeRule()

    /** El banco simulado y los datos limpios tienen que estar antes de que se abra la app. */
    @get:Rule val orden: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            GastosApp.transporteDePrueba = banco
            runBlocking { app.gestor.borrarTodo() }
        }
        override fun after() { GastosApp.transporteDePrueba = null }
    }).around(regla)

    /** Nada abre el navegador de verdad. */
    private val navegador = Instrumentation.ActivityMonitor(
        IntentFilter(Intent.ACTION_VIEW).apply { addDataScheme("https") }, Instrumentation.ActivityResult(0, null), true,
    )

    @Before fun antes() = instrumentacion.addMonitor(navegador)
    @After fun despues() {
        instrumentacion.runOnMainSync { actividad.finishAndRemoveTask() }
        instrumentacion.removeMonitor(navegador); ordenar("cmd uimode night no"); ordenar("settings put system font_scale 1.0")
    }

    private lateinit var actividad: MainActivity

    private fun abrir() {
        actividad = instrumentacion.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    }

    private val modelo get() = ViewModelProvider(actividad)[ModeloVista::class.java]

    private fun foto(nombre: String) {
        regla.waitForIdle()
        Thread.sleep(400)
        val carpeta = File(app.getExternalFilesDir(null), "fotos").apply { mkdirs() }
        FileOutputStream(File(carpeta, "$nombre.png")).use { instrumentacion.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun ordenar(orden: String) = instrumentacion.uiAutomation.executeShellCommand(orden).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }

    private fun esperar(texto: String, parte: Boolean = true) = regla.waitUntil(15_000) { regla.onAllNodesWithText(texto, parte).fetchSemanticsNodes().isNotEmpty() }
    private fun tocar(texto: String, parte: Boolean = false) = regla.onAllNodesWithText(texto, parte).onFirst().performClick()
    private fun irA(lista: String, texto: String) = regla.onNodeWithTag(lista).performScrollToNode(hasText(texto, substring = true))

    private fun archivo(nombre: String, contenido: String): Uri {
        val uri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, nombre); put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
        })!!
        app.contentResolver.openOutputStream(uri)!!.use { it.write(contenido.toByteArray()) }
        return uri
    }

    private fun volverDelBanco(codigo: String?, estado: String?) {
        val uri = Uri.Builder().scheme("gastosfran").authority("vuelta").apply {
            codigo?.let { appendQueryParameter("code", it) } ?: appendQueryParameter("error", "access_denied")
            estado?.let { appendQueryParameter("state", it) }
        }.build()
        app.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(app.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private val primeraTanda get() = listOf(
        movimiento("-3.40", "PAGO MOVIL CAFETERIA EL PUERTO", 0, "PDNG"),
        movimiento("-100.00", "RETENCION GASOLINERA", 0, "HOLD", mcc = "5542"),
        movimiento("-45.20", "PAGO MOVIL SUPERMERCADO CENTRO", 1, "PDNG", mcc = "5411"),
        movimiento("-1.50", "COMPRA TARJ. 5402XXXXXXXX1234 MAQUINA CAFE", 2),
        movimiento("-1.50", "COMPRA TARJ. 5402XXXXXXXX1234 MAQUINA CAFE", 2),
        movimiento("-25.00", "BIZUM ENVIADO A LUCIA PEREZ CONCEPTO CENA", 2),
        movimiento("12.50", "BIZUM RECIBIDO DE CARLOS RUIZ", 3),
        movimiento("-65.31", "RECIBO COMERCIALIZADORA DE LUZ REF 000123456789", 4),
        movimiento("-840.00", "TRANSFERENCIA A FAVOR DE PEDRO GOMEZ ALQUILER", 5),
        movimiento("-20.00", "REINTEGRO CAJERO 0081", 6),
        movimiento("1850.00", "NOMINA EMPRESA DE PRUEBA SL", 8),
        movimiento("-38.90", "COMPRA TARJ. 5402XXXXXXXX1234 RESTAURANTE", 12, apunteHace = 7),
    )

    private fun conectar() {
        runBlocking { modelo.importar("$APLICACION.pem", pem) }
        esperar("Conectar Banco de Sabadell"); tocar("Conectar Banco de Sabadell")
        regla.waitUntil(10_000) { navegador.hits > 0 }
        regla.waitUntil(10_000) { modelo.situacion.value.ocupado == null }
        volverDelBanco("codigo1", banco.estado)
        esperar("CAFETERIA")
        regla.waitUntil(10_000) { modelo.situacion.value.ocupado == null }
    }

    @Test fun de_la_instalacion_al_informe() {
        banco.movimientos = primeraTanda
        abrir()
        // Paso 1
        esperar("Conecta tu banco"); foto("01-paso1")
        regla.onNodeWithText("Ya tengo el archivo").performScrollTo(); foto("02-paso1-final")
        tocar("Ya tengo el archivo"); regla.onNodeWithText("Elegir archivo").assertIsDisplayed(); foto("03-paso2")

        // Un archivo que no es, y luego el bueno
        instrumentacion.runOnMainSync { modelo.elegirClave(archivo("foto.pem", "no soy una clave")) }
        esperar("Ese archivo no sirve"); foto("04-archivo-malo"); tocar("Entendido")
        instrumentacion.runOnMainSync { modelo.elegirClave(archivo("$APLICACION.pem", pem)) }
        esperar("Clave guardada"); foto("05-clave-guardada"); tocar("Conservarlo")

        // Paso 3: se abre el navegador, primero se cancela y luego se acepta
        esperar("Conectar Banco de Sabadell"); foto("06-paso3")
        tocar("Conectar Banco de Sabadell"); regla.waitUntil(10_000) { navegador.hits == 1 }
        assertEquals(Enlaces.VUELTA, banco.vuelta)
        regla.waitUntil(10_000) { modelo.situacion.value.ocupado == null }
        volverDelBanco(null, banco.estado); esperar("se ha cancelado"); tocar("Entendido")
        tocar("Conectar Banco de Sabadell"); regla.waitUntil(10_000) { navegador.hits == 2 }
        regla.waitUntil(10_000) { modelo.situacion.value.ocupado == null }
        volverDelBanco("codigo1", "estado-de-otro"); esperar("ya no vale"); tocar("Entendido")
        volverDelBanco("codigo1", banco.estado)
        esperar("CAFETERIA"); esperar("2.345,67 €"); esperar("Quedan 3 lecturas hoy"); foto("07-movimientos")
        assertEquals(12, guardados().size)

        // Un movimiento tal cual llega
        tocar("SUPERMERCADO", parte = true); esperar("Tal cual lo manda el banco"); foto("08-detalle")
        regla.onNodeWithContentDescription("Volver a la lista").performClick()
        irA("movimientos", "NOMINA"); foto("09-movimientos-abajo")
        irA("movimientos", "Último dato")

        // Segunda lectura: el pendiente se confirma con otra fecha y otro texto, la retención se cambia por el cargo real y hay un gasto nuevo
        banco.movimientos = primeraTanda.drop(3) + listOf(
            movimiento("-3.40", "PAGO MOVIL CAFETERIA EL PUERTO", 0, "PDNG"),
            movimiento("-45.20", "COMPRA TARJ. 5402XXXXXXXX1234 SUPERMERCADO CENTRO", 1, apunteHace = 0, mcc = "5411"),
            movimiento("-52.10", "COMPRA TARJ. 5402XXXXXXXX1234 GASOLINERA", 0, mcc = "5542"),
            movimiento("-8.99", "COMPRA TARJ. 5402XXXXXXXX1234 TIENDA WEB", 0),
        )
        tocar("Actualizar"); esperar("TIENDA WEB"); foto("10-tras-actualizar")
        val m = guardados()
        assertEquals("sin duplicados", 14, m.size)
        assertEquals(1, m.count { it.centimos == -4520L }); assertEquals("BOOK", m.single { it.centimos == -4520L }.estado)
        assertTrue(m.single { it.centimos == -10000L }.retirado)
        assertEquals(2, m.count { it.centimos == -150L })
        assertEquals("la cena vieja no se duplica ni se retira", 1, m.count { it.centimos == -3890L && !it.retirado })
        assertTrue(banco.pedidas.any { "date_from=" in it.url }); assertTrue(banco.pedidas.any { "strategy=longest" in it.url })

        // Comprobar
        tocar("Comprobar"); esperar("Día a día"); tocar("Coincide"); foto("11-comprobar")
        regla.onAllNodesWithText("Coincide").onFirst().assertIsSelected()
        irA("comprobar", "Bizum que envías"); foto("12-tipos")
        irA("comprobar", "Apuntar algo que falta"); tocar("Apuntar algo que falta"); esperar("¿Qué falta?")
        regla.onAllNodesWithText("Comisión o intereses").fetchSemanticsNodes().let { n -> regla.onAllNodesWithText("Comisión o intereses")[n.size - 1].performClick() }
        foto("13-apuntar"); tocar("Apuntar"); regla.waitUntil(5_000) { runBlocking { app.base.consultas().faltas() }.size == 1 }
        irA("comprobar", "Apuntar algo que falta"); foto("14-falta")

        // Ajustes e informe
        tocar("Ajustes"); esperar("Solo lectura"); foto("15-ajustes")
        regla.onNodeWithText("Ver el informe").performScrollTo().performClick(); esperar("CÓMO LOS ESCRIBE EL BANCO"); foto("16-informe")
        val informe = modelo.situacion.value.informe!!
        File(app.getExternalFilesDir(null), "informe.txt").writeText(informe)
        for (secreto in listOf("LUCIA", "PEREZ", "CARLOS", "PEDRO", "840", "1850", "1234", "2345", "CAFETERIA", "ALQUILER DE")) assertFalse("$secreto en el informe", secreto in informe)
        assertTrue("BIZUM ENVIADO A x x CONCEPTO x" in informe)
    }

    @Test fun lo_que_puede_ir_mal() {
        banco.movimientos = primeraTanda
        abrir(); conectar()
        // El banco corta por límite diario
        banco.fallo = Respuesta(429, """{"code":429,"message":"Too many","error":"ASPSP_RATE_LIMIT_EXCEEDED"}""")
        tocar("Actualizar"); esperar("no deja preguntar más veces"); foto("20-limite"); tocar("Entendido")
        val pedidas = banco.pedidas.size
        banco.fallo = null
        tocar("Actualizar"); esperar("no deja preguntar más veces"); tocar("Entendido")
        assertEquals("no insiste durante la espera", pedidas, banco.pedidas.size)
        // Sin red no gasta lectura y se ve lo anterior
        runBlocking { app.base.consultas().apply { guardar(conexiones().single().copy(esperaHasta = null)) } }
        banco.sinRed = true
        tocar("Actualizar"); esperar("No hay conexión"); tocar("Entendido"); regla.onAllNodesWithText("CAFETERIA", true).onFirst().assertIsDisplayed()
        banco.sinRed = false
        // El permiso se revoca desde el banco
        banco.fallo = Respuesta(401, """{"code":401,"message":"Session expired","error":"EXPIRED_SESSION"}""")
        tocar("Actualizar"); esperar("Renuévalo en Ajustes"); tocar("Entendido"); esperar("El permiso de lectura ha caducado. Toca aquí"); foto("21-caducado")
        banco.fallo = null
        tocar("El permiso de lectura ha caducado", parte = true); esperar("Renovar permiso"); foto("22-renovar")
        val antes = navegador.hits
        tocar("Renovar permiso"); regla.waitUntil(10_000) { navegador.hits > antes }
        regla.waitUntil(10_000) { modelo.situacion.value.ocupado == null }
        volverDelBanco("codigo2", banco.estado)
        esperar("El permiso dura hasta"); regla.waitUntil(10_000) { modelo.situacion.value.ocupado == null }
        assertEquals("renovar no duplica", 12, guardados().size); assertEquals(listOf("s1"), banco.cerradas.takeLast(1))
        // Borrar todo cierra el permiso y vuelve al principio
        regla.onNodeWithText("Borrar todo").performScrollTo().performClick(); esperar("¿Borrar todo?"); foto("23-borrar")
        regla.onAllNodesWithText("Borrar todo").let { it[it.fetchSemanticsNodes().size - 1].performClick() }
        esperar("Conecta tu banco"); assertEquals("s2", banco.cerradas.last()); assertEquals(0, guardados().size); assertFalse(Llavero().hayClave)
    }

    @Test fun lectura_automatica() {
        banco.movimientos = primeraTanda
        abrir(); conectar()
        fun trabajar() = runBlocking { TestListenableWorkerBuilder<TareaBanco>(app).build().doWork() }
        val consultas = app.base.consultas()
        val pedidas = banco.pedidas.size
        assertEquals(ListenableWorker.Result.success(), trabajar())
        assertEquals("recién leído, no vuelve a preguntar", pedidas, banco.pedidas.size)
        runBlocking { app.base.openHelper.writableDatabase.execSQL("UPDATE lectura SET momento = momento - 43200000") }
        assertEquals(ListenableWorker.Result.success(), trabajar())
        assertTrue(runBlocking { consultas.lecturas() }.first().automatica)
        assertEquals(12, guardados().size)
    }

    @Test fun oscuro_y_con_letra_grande() {
        ordenar("cmd uimode night yes"); ordenar("settings put system font_scale 1.3")
        Thread.sleep(2500)
        banco.movimientos = primeraTanda
        abrir()
        esperar("Conecta tu banco"); foto("30-oscuro-paso1")
        conectar(); foto("31-oscuro-movimientos")
        tocar("Comprobar"); esperar("Día a día"); foto("32-oscuro-comprobar")
        tocar("Ajustes"); esperar("Solo lectura"); foto("33-oscuro-ajustes")
    }

    private fun guardados() = runBlocking { app.base.consultas().movimientos() }
}
