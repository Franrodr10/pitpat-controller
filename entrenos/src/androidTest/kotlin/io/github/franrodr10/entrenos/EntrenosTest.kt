package io.github.franrodr10.entrenos

import android.app.Activity
import android.app.ActivityOptions
import android.app.Instrumentation
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.franrodr10.entrenos.motor.Catalogo
import io.github.franrodr10.entrenos.motor.Fase
import io.github.franrodr10.entrenos.motor.Momento
import io.github.franrodr10.entrenos.motor.Regla
import io.github.franrodr10.entrenos.motor.Respuesta
import io.github.franrodr10.entrenos.motor.Tipo
import io.github.franrodr10.entrenos.motor.lunes
import io.github.franrodr10.entrenos.ui.DIBUJOS
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random

/** Todos los pesos, metas y entrenos de estas pruebas son inventados. */
@RunWith(AndroidJUnit4::class)
class EntrenosTest {
    private val instrumentacion = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentacion.targetContext.applicationContext as EntrenosApp
    private val consultas get() = app.base.consultas()
    private val martes: LocalDate = LocalDate.of(2027, 3, 9)
    private var actividad: MainActivity? = null

    @get:Rule val regla = createEmptyComposeRule()

    @Before fun antes() { ponerHora(martes, 9, 0); runBlocking { app.gestor.borrarTodo() }; avisos.cancelAll() }

    @After fun despues() {
        ordenar("cmd statusbar collapse"); cerrar(); ordenar("cmd uimode night no"); ordenar("settings put system font_scale 1.0"); EntrenosApp.reloj = Clock.systemDefaultZone()
    }

    private val avisos get() = app.getSystemService(NotificationManager::class.java)
    /** Android los quita con un poco de retraso. */
    private fun quitarAvisos() { avisos.cancelAll(); regla.waitUntil(5_000) { avisos.activeNotifications.isEmpty() } }
    private fun ponerHora(dia: LocalDate, h: Int, m: Int) { EntrenosApp.reloj = ZoneId.systemDefault().let { Clock.fixed(dia.atTime(h, m).atZone(it).toInstant(), it) } }
    private fun abrir() { actividad = instrumentacion.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity }
    private fun cerrar() { actividad?.let { a -> instrumentacion.runOnMainSync { a.finishAndRemoveTask() } }; actividad = null; instrumentacion.waitForIdleSync() }

    private fun foto(nombre: String) {
        regla.waitForIdle(); Thread.sleep(400)
        val carpeta = File(app.getExternalFilesDir(null), "fotos").apply { mkdirs() }
        FileOutputStream(File(carpeta, "$nombre.png")).use { instrumentacion.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun ordenar(orden: String) = instrumentacion.uiAutomation.executeShellCommand(orden).use { ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
    private fun esperar(texto: String, segundos: Long = 15) = try { regla.waitUntil(segundos * 1000) { regla.onAllNodesWithText(texto, true).fetchSemanticsNodes().isNotEmpty() } } catch (e: Throwable) {
        foto("fallo-" + texto.filter(Char::isLetter)); val hilos = Thread.getAllStackTraces().filter { (t, _) -> "Dispatcher" in t.name || "room" in t.name.lowercase() || "arch" in t.name }.map { (t, p) -> t.name + ": " + p.take(6).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}" } }
        throw AssertionError("No aparece «$texto». Hilos: ${hilos.joinToString("; ")}", e)
    }
    private fun hasta(que: String, condicion: suspend () -> Boolean) = try { regla.waitUntil(10_000) { runBlocking { condicion() } } } catch (e: Throwable) { throw AssertionError("No ha pasado: $que", e) }
    private fun tocar(texto: String, parte: Boolean = false) { regla.waitUntil(15_000) { regla.onAllNodesWithText(texto, parte).fetchSemanticsNodes().isNotEmpty() }; regla.onAllNodesWithText(texto, parte).onFirst().performClick() }
    private fun tocarUltimo(texto: String) = regla.onAllNodesWithText(texto).onLast().performClick()
    private fun marcar(descripcion: String) = regla.onAllNodesWithContentDescription(descripcion).onFirst().performClick()
    private fun bajarA(texto: String) { regla.onAllNodesWithText(texto, true).onFirst().performScrollTo(); regla.waitForIdle(); Thread.sleep(250) }
    private fun hay(texto: String) = regla.onAllNodesWithText(texto, true).fetchSemanticsNodes().isNotEmpty()
    private fun preferencias() = runBlocking { app.gestor.preferencias() }
    private fun propuestas() = runBlocking { consultas.propuestas() }
    private fun plan() = runBlocking { consultas.dietas().vigente(app.gestor.hoy())!! }

    /** Peso y meta ya puestos y la semana revisada, sin pasar por las pantallas. */
    private fun empezado(peso: Double = 95.0, meta: Double = 90.0) = runBlocking { app.gestor.empezar(peso, meta); app.gestor.semanaRevisada() }

    /** Entrenos ya hechos las [semanas] anteriores a esta: BJJ martes y jueves. */
    private suspend fun pasado(semanas: Int, minutos: Int, intensidad: Int) = (1L..semanas).forEach { s ->
        listOf(1L, 3L).forEach { d -> consultas.anadir(FilaHecha(0, null, app.gestor.hoy().lunes().minusWeeks(s).plusDays(d).toString(), "19:30", Tipo.BJJ.name, minutos, intensidad, 5, 3)) }
    }

    private suspend fun pesos(dias: Int, de: (Int) -> Double) = (0 until dias).forEach { n ->
        app.gestor.hoy().minusDays(n.toLong()).toString().let { f -> consultas.guardar((consultas.diario(f) ?: FilaDiario(f)).copy(peso = de(n))) }
    }

    @Test fun primer_dia() {
        abrir()
        esperar("Empecemos por el peso"); regla.onNodeWithText("Seguir").assertIsNotEnabled()
        regla.onNodeWithText("Tu peso de hoy").performTextInput("951"); regla.onNodeWithText("El peso en el que quieres estar").performTextInput("90")
        regla.onNodeWithText("Seguir").assertIsNotEnabled()
        // Letra a letra, como al escribir: la coma no se puede perder.
        regla.onNodeWithText("Tu peso de hoy").performTextReplacement("")
        "95,4".forEach { regla.onNodeWithText("Tu peso de hoy").performTextInput("$it") }
        regla.onNodeWithText("El peso en el que quieres estar").performImeAction()
        esperar("kcal los días de entreno"); foto("01-principio")
        regla.onNodeWithText("Seguir").performScrollTo().performClick()
        esperar("Tu semana tipo"); foto("02-semana-tipo")
        assertEquals(95.4, runBlocking { consultas.diario(martes.toString())!!.peso!! }, 0.001)

        // Cambiar la semana tipo aquí cambia ya esta semana: el BJJ del jueves pasa a las 20:00.
        regla.onAllNodesWithText("Jueves").onFirst().performClick(); esperar("Cambiar sesión")
        marcar("Más hora"); marcar("Más hora"); foto("03-editar-sesion"); tocar("Guardar")
        hasta("el jueves a las 20:00") { consultas.planificadas().any { it.fecha == martes.plusDays(2).toString() && it.hora == "20:00" } }
        regla.onNodeWithText("Está bien así").performScrollTo().performClick()
        esperar("Registrar otro entreno"); foto("04-hoy-martes")
        assertTrue("nada de lunes, que ya pasó", runBlocking { consultas.planificadas() }.none { it.fecha < martes.toString() })

        // Registrar el BJJ: cinco toques contando el de abrir.
        ponerHora(martes, 21, 30)
        tocar("Registrar"); esperar("Cansancio al acabar"); foto("05-registrar")
        regla.onNodeWithText("Marca intensidad, cansancio y sensación").assertIsNotEnabled()
        marcar("Intensidad 7"); marcar("Cansancio 6"); tocar("Bien"); foto("06-registrar-marcado"); tocar("Guardar")
        hasta("entreno guardado") { consultas.hechas().size == 1 }
        runBlocking { consultas.hechas().single() }.let { assertEquals(630, it.motor().carga); assertEquals(Tipo.BJJ.name, it.tipo); assertEquals(90, it.minutos) }
        esperar("carga 630"); foto("07-hoy-hecho")

        // Registro diario: tres toques y se guarda solo.
        bajarA("Sueño"); tocar("Apuntar 7 h"); hasta("sueño") { consultas.diario(martes.toString())?.sueno == 7.0 }
        regla.waitUntil(10_000) { regla.onAllNodesWithContentDescription("Más sueño").fetchSemanticsNodes().isNotEmpty() }
        regla.onNodeWithContentDescription("Más sueño").performScrollTo().performClick(); hasta("media hora más") { consultas.diario(martes.toString())?.sueno == 7.5 }
        regla.onNodeWithContentDescription("Energía 4").performScrollTo().performClick(); regla.onNodeWithContentDescription("Agujetas 2").performScrollTo().performClick()
        hasta("energía y agujetas") { consultas.diario(martes.toString())?.let { it.energia == 4 && it.agujetas == 2 } == true }
        // Letra a letra también aquí, con la app guardando por medio.
        regla.onNodeWithText("Peso en ayunas").performScrollTo().performTextReplacement("")
        "94,8".forEach { regla.onNodeWithText("Peso en ayunas").performTextInput("$it"); Thread.sleep(300) }
        hasta("peso con coma") { consultas.diario(martes.toString())?.peso == 94.8 }
        regla.onNodeWithText("Peso en ayunas").performImeAction(); foto("08-registro-diario")

        // Corregir y añadir una molestia no duplica.
        bajarA("Cambiar"); tocar("Cambiar"); esperar("Borrar este registro"); marcar("Intensidad 8")
        regla.onNodeWithText("Hombro").performScrollTo().performClick(); regla.onNodeWithContentDescription("Molestia en hombro 6").performScrollTo().performClick(); foto("09-molestia")
        tocar("Guardar"); hasta("corregido") { consultas.hechas().singleOrNull()?.intensidad == 8 && consultas.dolores().singleOrNull()?.intensidad == 6 }
    }

    @Test fun la_semana_se_mueve() {
        empezado(); abrir()
        tocar("Semana"); esperar("Carga prevista"); foto("10-semana")
        // BJJ martes y jueves (630 cada uno) y gimnasio el sábado (360).
        esperar("1.620")
        // Quitar el del jueves baja la carga al momento.
        fun abrirJueves() { regla.onAllNodesWithText("BJJ").let { it[it.fetchSemanticsNodes().size - 1].performScrollTo().performClick() }; esperar("Cambiar sesión") }
        abrirJueves(); foto("11-editar"); tocar("Quitar esta sesión"); regla.waitUntil(10_000) { hay("990") }
        // Añadir boxeo el miércoles la sube.
        regla.onNodeWithContentDescription("Añadir sesión el miércoles").performScrollTo().performClick(); esperar("Nueva sesión")
        tocarUltimo("Boxeo"); tocar("Guardar"); regla.waitUntil(10_000) { hay("1.410") }
        // Alargarlo también, y marcarlo suave la baja.
        regla.onNodeWithText("Boxeo").performScrollTo().performClick(); esperar("Cambiar sesión"); marcar("Más duración"); marcar("Más duración"); tocar("Guardar"); regla.waitUntil(10_000) { hay("1.620") }
        regla.onNodeWithText("Boxeo").performScrollTo().performClick(); esperar("Cambiar sesión"); regla.onNodeWithText("Sesión suave").performScrollTo().performClick(); tocar("Guardar"); regla.waitUntil(10_000) { hay("1.350") }
        // Pasarlo a la semana siguiente lo quita de esta y lo suma a la otra.
        regla.onNodeWithText("Boxeo").performScrollTo().performClick(); esperar("Cambiar sesión"); tocar("Semana siguiente"); tocar("Guardar"); regla.waitUntil(10_000) { hay("990") }
        marcar("Semana siguiente"); esperar("La que viene"); esperar("2.760"); foto("12-semana-siguiente")
        // Pierna la víspera de BJJ: solo avisa.
        regla.onAllNodesWithText("Pierna", true).onFirst().performScrollTo().performClick(); esperar("Cambiar sesión"); tocar("Mié"); tocar("Guardar")
        esperar("Pierna el miércoles y BJJ al día siguiente"); regla.onNodeWithTag("semana").performTouchInput { down(center); moveBy(Offset(0f, 3000f)); up() }; foto("13-pierna-antes")
        // La semana tipo no pisa lo que Fran ha tocado.
        runBlocking {
            val antes = consultas.planificadas().filter { it.fecha < martes.lunes().plusWeeks(2).toString() }
            app.gestor.guardarPlantilla(consultas.plantilla().first { it.tipo == Tipo.BJJ.name }, borrar = true)
            assertEquals(antes, consultas.planificadas().filter { it.fecha < martes.lunes().plusWeeks(2).toString() })
            assertEquals(1, consultas.planificadas().count { it.fecha >= martes.lunes().plusWeeks(2).toString() && it.fecha < martes.lunes().plusWeeks(3).toString() && it.tipo == Tipo.BJJ.name })
        }
    }

    @Test fun nada_cambia_sin_aceptar() {
        empezado()
        // Cinco semanas clavado en 94 kg y una semana prevista muy por encima de lo habitual.
        runBlocking { pesos(36) { 94.0 }; pasado(4, 60, 5); app.gestor.alAbrir() }
        val plan = plan(); val semana = runBlocking { consultas.planificadas() }
        assertEquals(setOf(Regla.ESTANCADO.name, Regla.SOBRECARGA.name), propuestas().map { it.regla }.toSet())
        abrir(); esperar("Ver las 2 propuestas"); foto("20-hoy-propuesta"); tocar("Ver las 2 propuestas"); esperar("el cambio se hace solo"); foto("21-propuestas")
        assertEquals(plan, plan()); assertEquals(semana, runBlocking { consultas.planificadas() }); assertEquals(0, preferencias().pasosExtra)

        // Rechazar la sobrecarga: la semana no cambia y la regla calla catorce días.
        val sobrecarga = propuestas().single { it.regla == Regla.SOBRECARGA.name }
        assertFalse("nunca BJJ primero", "BJJ" in sobrecarga.texto)
        runBlocking { app.gestor.responder(sobrecarga, Respuesta.RECHAZADA) }
        assertEquals(semana, runBlocking { consultas.planificadas() })
        esperar("Rechazada el 9 mar"); foto("22-decididas")
        for ((dias, sale) in listOf(1L to false, 13L to false, 14L to true)) {
            ponerHora(martes.plusDays(dias), 9, 0); runBlocking { app.gestor.alAbrir() }
            assertEquals("a los $dias días", sale, propuestas().any { it.regla == Regla.SOBRECARGA.name && it.respuesta == null })
        }

        // Aceptar andar más: cambian los pasos, no la comida. Y ninguna otra de dieta en catorce días.
        ponerHora(martes, 9, 0); runBlocking { pesos(36) { 94.0 }; app.gestor.alAbrir() }
        esperar("Andar unos 1.500 pasos más"); tocar("Andar más")
        hasta("pasos") { preferencias().pasosExtra == 1500 }; assertEquals(plan, plan())
        for ((dias, sale) in listOf(13L to false, 14L to true)) {
            ponerHora(martes.plusDays(dias), 9, 0); runBlocking { pesos(36) { 94.0 }; app.gestor.alAbrir() }
            assertEquals("dieta a los $dias días", sale, propuestas().any { it.respuesta == null && Regla.valueOf(it.regla).dieta })
        }
        // A las dos semanas toca comer algo menos en descanso; aceptarlo cambia justo eso.
        val menos = propuestas().single { it.respuesta == null && Regla.valueOf(it.regla).dieta }
        runBlocking { app.gestor.responder(menos, Respuesta.ACEPTADA) }
        assertEquals(plan.con(0, -1), plan()); assertTrue(plan().media(4) >= 2300)

        // Sobrecarga aceptada: toca solo esa sesión.
        val otra = propuestas().single { it.respuesta == null && it.regla == Regla.SOBRECARGA.name }
        val antes = runBlocking { consultas.planificadas() }
        runBlocking { app.gestor.responder(otra, Respuesta.ACEPTADA) }
        val despues = runBlocking { consultas.planificadas() }
        assertEquals("solo cambia una", 1, (antes - despues.toSet()).size); assertEquals("y no es BJJ", Tipo.GIMNASIO.name, (antes - despues.toSet()).single().tipo)
    }

    @Test fun meta_alcanzada_y_cena() {
        empezado(95.0, 90.0)
        runBlocking { pesos(21) { 90.3 }; app.gestor.alAbrir() }
        val plan = plan()
        abrir(); esperar("Pasar a mantenimiento:"); tocar("Pasar a mantenimiento"); hasta("mantenimiento") { preferencias().fase == Fase.MANTENIMIENTO }
        assertEquals(plan.con(1, 1), plan())
        ponerHora(martes.plusWeeks(1), 9, 0); assertEquals("otra mano a la semana", plan.con(2, 2), plan()); ponerHora(martes, 9, 0)

        // Cena el viernes: se compensa el miércoles... y el domingo, que son los descansos más cercanos.
        regla.waitUntil(15_000) { !hay("Deshacer") }
        tocar("Dieta"); esperar("Día de entreno"); esperar("En total"); foto("30-dieta"); bajarA("Tengo una cena"); tocar("Tengo una cena"); esperar("¿Qué día?"); foto("31-cena"); tocarUltimo("Vie 12"); tocar("Guardar")
        esperar("Disfruta la cena"); foto("32-cena-guardada"); tocar("Entendido")
        assertEquals(listOf(LocalDate.of(2027, 3, 10), LocalDate.of(2027, 3, 14)), compensaciones())
        bajarA("Cifras orientativas"); foto("33-dieta-abajo")
        // Ese día el menú deja la cena libre y el resto sigue igual; los que compensan, con una mano menos.
        val viernes = martes.plusDays(3); assertEquals(setOf("DESAYUNO", "COMIDA", "MERIENDA"), menu(viernes).map { it.momento }.toSet())
        tocar("Vie 12"); esperar("Cenas fuera: disfrútala"); bajarA("Cenas fuera: disfrútala"); foto("35-menu-cena")
        ponerHora(martes.plusDays(1), 9, 0); cerrar(); abrir(); esperar("Una mano menos por la cena"); foto("34-hoy-descanso")
    }

    private fun compensaciones(): List<LocalDate> = app.base.query("SELECT compensar FROM cena", null).use { c -> c.moveToFirst(); c.getString(0).split(",").map(LocalDate::parse) }

    @Test fun avisos() {
        empezado()
        runBlocking {
            assertEquals("al acabar el BJJ", martes.atTime(21, 0), Recordatorio.siguiente(app))
            Recordatorio.avisar(app); assertEquals("antes de acabar no avisa", 0, avisos.activeNotifications.size)
            ponerHora(martes, 21, 5); Recordatorio.avisar(app)
        }
        regla.waitUntil(5_000) { avisos.activeNotifications.isNotEmpty() }
        assertEquals("¿Qué tal el BJJ?", avisos.activeNotifications.single().notification.extras.getString("android.title"))
        runBlocking { quitarAvisos(); Recordatorio.avisar(app); assertEquals("solo una vez", 0, avisos.activeNotifications.size) }

        // Tocarlo desde la cortina abre el registro de esa sesión.
        runBlocking { consultas.planificadas().first().let { consultas.guardar(it.copy(avisada = false)) }; Recordatorio.avisar(app) }
        try { regla.waitUntil(5_000) { avisos.activeNotifications.isNotEmpty() } } catch (e: Throwable) {
            throw AssertionError("sin aviso: ${runBlocking { consultas.planificadas().first() }}\n" + String(ordenar("dumpsys notification --noredact")).lines().filter { "entrenos" in it }.take(40).joinToString("\n"), e)
        }
        abrir(); esperar("Registrar otro entreno")
        ordenar("cmd statusbar expand-notifications"); Thread.sleep(2000); foto("40-aviso")
        ordenar("cmd statusbar collapse"); Thread.sleep(1000)
        // Lo mismo que hace Android al tocarlo.
        avisos.activeNotifications.single().notification.contentIntent.send(app, 0, null, null, null, null, ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle())
        esperar("Cansancio al acabar"); Thread.sleep(2000); foto("41-desde-el-aviso"); assertTrue("el registro sigue abierto", hay("Cansancio al acabar"))

        // Aviso diario: apagado al principio; encendido, a su hora y solo si falta el registro.
        runBlocking {
            quitarAvisos(); ponerHora(martes.plusDays(1), 8, 0); app.gestor.ponerAvisoDiario(LocalTime.of(8, 0)); Recordatorio.avisar(app)
            regla.waitUntil(5_000) { avisos.activeNotifications.isNotEmpty() }
            assertEquals("Registro de hoy", avisos.activeNotifications.single().notification.extras.getString("android.title"))
            quitarAvisos(); app.gestor.apuntarDia(martes.plusDays(1)) { it.copy(sueno = 7.0) }; Recordatorio.avisar(app); assertEquals(0, avisos.activeNotifications.size)
            assertEquals("el siguiente, mañana", martes.plusDays(2).atTime(8, 0), Recordatorio.siguiente(app))
        }
    }

    @Test fun copia_cifrada() {
        empezado(); runBlocking { historia(); app.gestor.ponerUmbral("sobrecarga", "40") }
        val antes = volcado()
        val uri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, "entrenos-prueba.copia"); put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream") })!!
        // Con el archivo ya creado, como lo deja el selector de Android: una entrada sin archivo la borra el sistema al repasar el almacenamiento.
        app.contentResolver.openOutputStream(uri)!!.use { it.write(1) }
        val guardar = elector(Intent.ACTION_CREATE_DOCUMENT, uri); val recuperar = elector(Intent.ACTION_OPEN_DOCUMENT, uri)
        try {
            abrir(); tocar("Ajustes"); esperar("Semana tipo"); foto("50-ajustes"); bajarA("Cuándo te propongo algo"); foto("51-umbrales"); bajarA("Borrar todo"); foto("52-copia")
            tocar("Guardar una copia"); esperar("Protege la copia")
            regla.onNodeWithText("Contraseña").performTextInput("caballo verde"); regla.onNodeWithText("Repítela").performTextInput("caballo verdE"); regla.onAllNodesWithText("Guardar").onLast().assertIsNotEnabled()
            regla.onNodeWithText("Repítela").performTextReplacement("caballo verde"); foto("53-contrasena"); regla.onNodeWithText("Repítela").performImeAction(); Thread.sleep(1500); tocarUltimo("Guardar"); esperar("Copia guardada", 90); tocar("Entendido")
            assertEquals(martes, preferencias().ultimaCopia)
            val archivo = app.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            assertTrue(archivo.size > 500); for (claro in listOf("hombro", "planificada", "BJJ", "caballo")) assertFalse(claro, claro in archivo.toString(Charsets.ISO_8859_1))

            // Borrar todo, empezar como nuevo y recuperar.
            bajarA("Borrar todo"); tocar("Borrar todo"); esperar("¿Borrar todo?"); tocarUltimo("Borrar todo"); esperar("Empecemos por el peso"); assertEquals(0, runBlocking { consultas.hechas() }.size)
            empezado(70.0, 70.0); tocar("Ajustes"); esperar("Semana tipo"); bajarA("Recuperar"); tocar("Recuperar"); esperar("Recuperar la copia")
            regla.onNodeWithText("Contraseña").performTextInput("otra cosa distinta"); regla.onNodeWithText("Contraseña").performImeAction(); Thread.sleep(1500); tocarUltimo("Recuperar"); esperar("No se puede abrir", 90); foto("54-contrasena-mala"); tocar("Entendido"); assertEquals(70.0, preferencias().meta!!, 0.0)
            bajarA("Recuperar"); tocar("Recuperar"); esperar("Recuperar la copia"); regla.onNodeWithText("Contraseña").performTextInput("caballo verde"); regla.onNodeWithText("Contraseña").performImeAction(); Thread.sleep(1500); tocarUltimo("Recuperar"); esperar("Copia recuperada", 90); tocar("Entendido")
            assertEquals("todo igual que antes", antes, volcado())
        } finally {
            instrumentacion.removeMonitor(guardar); instrumentacion.removeMonitor(recuperar); app.contentResolver.delete(uri, null, null)
        }
    }

    /** Hace de ventana de archivos del sistema y devuelve siempre el mismo. */
    private fun elector(accion: String, uri: Uri) = Instrumentation.ActivityMonitor(
        IntentFilter(accion).apply { addDataType("*/*"); addDataType("application/octet-stream") },
        Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri)), true,
    ).also(instrumentacion::addMonitor)

    // Lo nuevo de la 1.1

    @Test fun un_boton_hace_el_cambio() {
        empezado(); val miercoles = martes.plusDays(1)
        runBlocking { consultas.planificadas().first { it.foco == "PIERNA" && it.fecha < martes.lunes().plusWeeks(1).toString() }.let { app.gestor.guardarSesion(it.copy(fecha = miercoles.toString())) } }
        fun pierna() = runBlocking { consultas.planificadas() }.first { it.tipo == Tipo.GIMNASIO.name && it.fecha >= martes.toString() }
        abrir(); tocar("Semana"); esperar("Pierna el miércoles y BJJ al día siguiente"); foto("14-pierna-botones")
        tocar("Cambiar a torso"); esperar("Cambiado a torso."); foto("15-hecho"); assertEquals("TORSO", pierna().foco); assertFalse(hay("Pierna el miércoles"))
        tocar("Deshacer"); esperar("Pierna el miércoles"); assertEquals("PIERNA" to miercoles.toString(), pierna().let { it.foco to it.fecha })
        tocar("Pasarla al viernes"); esperar("Pierna, el viernes 12."); assertEquals("PIERNA" to martes.plusDays(3).toString(), pierna().let { it.foco to it.fecha })
        cerrar()

        // Tercera molestia de hombro: el botón cambia las sesiones, y deshacer las deja como estaban.
        runBlocking {
            listOf(0L, 2L, 5L).forEach { n -> app.gestor.hoy().minusDays(n).toString().let { f -> app.gestor.registrar(FilaHecha(0, null, f, "19:30", Tipo.BJJ.name, 90, 6, 5, 2), mapOf("hombro" to 6)) } }
        }
        val semana = runBlocking { consultas.planificadas() }
        abrir(); esperar("Molestia repetida"); esperar("BJJ suave, sin boxeo y pierna en vez de torso"); foto("16-molestia-boton"); tocar("Cambiar mis sesiones"); esperar("Dos semanas cambiadas"); foto("17-molestia-hecho")
        runBlocking { consultas.planificadas() }.filter { it.fecha < martes.plusDays(14).toString() && !it.hecha }.let { s -> assertTrue(s.isNotEmpty()); assertTrue(s.none { it.tipo == Tipo.BOXEO.name }); assertTrue(s.filter { it.tipo == Tipo.BJJ.name }.all { it.suave }) }
        tocar("Deshacer"); hasta("todo como estaba") { consultas.planificadas() == semana && consultas.propuestas().single().respuesta == null }
        // Si se ha tocado otra cosa, no se vuelve atrás a ciegas.
        tocar("Cambiar mis sesiones"); esperar("Dos semanas cambiadas"); runBlocking { app.gestor.apuntarDia(martes) { it.copy(sueno = 7.0) } }
        tocar("Deshacer"); esperar("Ya no se puede deshacer"); assertEquals(7.0, runBlocking { consultas.diario(martes.toString()) }!!.sueno!!, 0.0)
    }

    private val hoyDeVerdad: LocalDate get() = LocalDate.now()

    /** Health Connect no admite pasos en el futuro, así que aquí el reloj es el del emulador. */
    private fun ponerPasos(dias: Map<LocalDate, Int>) {
        listOf("READ_STEPS", "WRITE_STEPS").forEach { instrumentacion.uiAutomation.grantRuntimePermission(app.packageName, "android.permission.health.$it") }
        val zona = ZoneId.systemDefault(); val ahora = java.time.Instant.now()
        val filas = dias.map { (d, n) ->
            val fin = d.atTime(22, 0).atZone(zona).toInstant().coerceAtMost(ahora.minusSeconds(60)); val inicio = d.atTime(0, 1).atZone(zona).toInstant().coerceAtMost(fin.minusSeconds(60))
            android.health.connect.datatypes.StepsRecord.Builder(android.health.connect.datatypes.Metadata.Builder().setClientRecordId("prueba-$d").setClientRecordVersion(System.nanoTime()).build(), inicio, fin, n.toLong()).build()
        }
        val fallo = java.util.concurrent.CompletableFuture<String>()
        app.getSystemService(android.health.connect.HealthConnectManager::class.java).insertRecords(filas, app.mainExecutor, object : android.os.OutcomeReceiver<android.health.connect.InsertRecordsResponse, android.health.connect.HealthConnectException> {
            override fun onResult(r: android.health.connect.InsertRecordsResponse) { fallo.complete("") }
            override fun onError(e: android.health.connect.HealthConnectException) { fallo.complete(e.toString()) }
        })
        assertEquals("", fallo.get(20, java.util.concurrent.TimeUnit.SECONDS))
    }

    @Test fun pasos_de_verdad() {
        EntrenosApp.reloj = Clock.systemDefaultZone(); val hoy = hoyDeVerdad
        empezado(95.0, 90.0); ponerPasos((1L..20L).associate { hoy.minusDays(it) to 7200 } + (hoy to 3000))
        runBlocking { println("PASOS totales=${Podometro.totales(app, hoy.minusDays(29), hoy)} apuntes=${Podometro.apuntes(app, hoy.minusDays(29), hoy)}") }
        assertEquals("un apunte por día", 21, runBlocking { Podometro.apuntes(app, hoy.minusDays(29), hoy) }.size); assertEquals(3000, runBlocking { Podometro.leer(app, hoy) }!![hoy]!!.pasos)
        abrir(); esperar("Contar mis pasos"); bajarA("Contar mis pasos"); foto("80-pasos-oferta"); tocar("Contar mis pasos")
        esperar("de 7.200"); assertEquals(7200, preferencias().pasosNormal); assertEquals(3000, runBlocking { consultas.pasos() }.first().pasos); bajarA("de otra app"); foto("81-pasos-hoy")
        fun manos() = io.github.franrodr10.entrenos.motor.Pasos.manosDeMas(runBlocking { consultas.pasos() }.first().pasos, 7200, 95.0)
        assertEquals(0, manos())

        // Un día de mucho andar: se suma a la comida sin pedir nada.
        cerrar(); ponerPasos(mapOf(hoy to 13_500)); abrir(); esperar("una mano más por lo que has andado"); assertEquals(1, manos()); foto("82-pasos-de-mas")
        bajarA("por encima"); foto("83-pasos-detalle")

        // Peso parado: propone subir el objetivo con cifras, y el botón lo sube.
        runBlocking { pesos(36) { 94.0 }; app.gestor.alAbrir() }
        regla.onNodeWithTag("hoy").performTouchInput { down(center); moveBy(Offset(0f, 4000f)); up() }
        esperar("Subir tu objetivo de 7.200 a 8.700 pasos"); foto("84-pasos-propuesta"); tocar("Andar más"); esperar("Objetivo de pasos cambiado."); assertEquals(1500, preferencias().pasosExtra); esperar("de 8.700"); foto("85-pasos-aceptada")
        regla.waitUntil(15_000) { !hay("Deshacer") }
        tocar("Progreso"); esperar("Esta semana andas 7.200 al día"); bajarA("Esta semana andas"); foto("86-pasos-progreso")
        tocar("Ajustes"); esperar("Semana tipo"); bajarA("Objetivo al día"); regla.onNodeWithContentDescription("Más objetivo de pasos").performScrollTo().performClick(); hasta("objetivo a mano") { app.gestor.preferencias().pasosExtra == 2000 }; foto("87-pasos-ajustes")

        // Cada día de la semana lleva los suyos.
        tocar("Semana"); esperar("Carga prevista"); esperar("13.500 pasos"); foto("88-pasos-semana"); marcar("Semana anterior"); esperar("La pasada"); assertEquals("los siete días", 7, regla.onAllNodesWithText("7.200 pasos").fetchSemanticsNodes().size); foto("89-pasos-semana-pasada")

        // Doce días sin abrir la app: al volver no falta ninguno.
        cerrar(); app.base.openHelper.writableDatabase.execSQL("DELETE FROM paso WHERE fecha >= '${hoy.minusDays(12)}'"); assertEquals(8, runBlocking { consultas.pasos() }.size)
        abrir(); hasta("todos los días otra vez") { consultas.pasos().size == 21 }; assertEquals(7200, runBlocking { consultas.pasos() }.first { it.fecha == hoy.minusDays(12).toString() }.pasos)

        // Con la app abierta, los de hoy suben solos.
        ponerPasos(mapOf(hoy to 14_100)); instrumentacion.runOnMainSync { androidx.lifecycle.ViewModelProvider(actividad!!)[ModeloVista::class.java].refrescarPasos() }; esperar("14.100")
        tocar("Ajustes"); esperar("Semana tipo"); bajarA("Contar mis pasos")

        // Dejar de contarlos los borra.
        tocar("Contar mis pasos"); hasta("pasos borrados") { consultas.pasos().isEmpty() && !app.gestor.preferencias().usarPasos }
        tocar("Hoy"); esperar("Registrar otro entreno"); assertTrue("se puede volver a activar desde ahí", hay("Contar mis pasos"))
    }

    @Test fun manda_samsung_health() {
        val s = Podometro.SAMSUNG
        assertEquals(Podometro.Lectura(8000, s), Podometro.elegir(8300, mapOf(s to 8000, "android" to 8300)))
        assertEquals("si se ha quedado atrás, el más alto", Podometro.Lectura(8300, "android"), Podometro.elegir(8300, mapOf(s to 2000, "android" to 8300)))
        assertEquals(Podometro.Lectura(5000, "android"), Podometro.elegir(null, mapOf("android" to 5000))); assertEquals(Podometro.Lectura(6000, null), Podometro.elegir(6000, emptyMap()))
    }

    /** Una base como la que dejaban las versiones anteriores, con datos, abierta con esta. */
    @Test fun viene_de_las_anteriores() {
        for (version in listOf(1, 2)) {
            val nombre = "vieja.db"; app.deleteDatabase(nombre)
            Base.abrir(app, nombre).let { b ->
                runBlocking { b.consultas().guardar(FilaAjuste("meta", "90.0")); b.consultas().guardar(FilaDiario("2027-01-04", 95.0)) }
                b.openHelper.writableDatabase.run {
                    listOf("paso", "alimento", "plato", "favorito", "menu").forEach { execSQL("DROP TABLE `$it`") }; execSQL("DELETE FROM room_master_table")
                    if (version == 2) { execSQL("CREATE TABLE `paso` (`fecha` TEXT NOT NULL, `pasos` INTEGER NOT NULL, PRIMARY KEY(`fecha`))"); execSQL("INSERT INTO paso VALUES ('2027-01-04', 7300)") }
                    this.version = version
                }
                b.close()
            }
            Base.abrir(app, nombre).let { b ->
                runBlocking { assertEquals("90.0", b.consultas().ajustes().single().valor); assertEquals(95.0, b.consultas().diario("2027-01-04")!!.peso!!, 0.0); assertEquals(if (version == 2) listOf(FilaPaso("2027-01-04", 7300)) else emptyList<FilaPaso>(), b.consultas().pasos()); assertEquals(0, b.consultas().platos().size) }
                assertEquals(3, b.openHelper.readableDatabase.version); b.close()
            }
            app.deleteDatabase(nombre)
        }
    }

    // Lo nuevo de la 1.2

    private fun menu(dia: LocalDate) = runBlocking { consultas.menus(dia.toString()) }.filter { it.fecha == dia.toString() }
    private fun escribir(donde: String, texto: String) = regla.onNodeWithText(donde).performTextInput(texto)

    @Test fun menu_de_cada_dia() {
        empezado(); val t0 = System.nanoTime(); runBlocking { app.gestor.alAbrir() }; println("MENU ${(System.nanoTime() - t0) / 1_000_000} ms")
        assertEquals("siete días, cuatro comidas", 28, runBlocking { consultas.menus(martes.toString()) }.size); assertTrue((0L..6L).all { n -> menu(martes.plusDays(n)).map { it.plato }.toSet().size == 4 })
        abrir(); esperar("Ver el menú con los gramos"); bajarA("Ver el menú con los gramos"); foto("100-hoy-menu"); tocar("Ver el menú con los gramos")
        esperar("En total: 6 palmas"); foto("101-menu"); bajarA("Merienda, antes de entrenar"); foto("102-menu-abajo")
        // Mañana es descanso: más verdura y menos hidratos, y ya está pensado.
        tocar("Mié 10"); esperar("Día de descanso"); foto("103-menu-descanso"); tocar("Hoy")

        // Cambiar la comida: sale con sus cantidades, las demás no se mueven y se puede deshacer.
        val antes = menu(martes); regla.onAllNodesWithText("Cambiar")[1].performScrollTo().performClick(); esperar("Cambiar la comida"); esperar("g cocido"); foto("104-cambiar")
        escribir("Busca un plato o un ingrediente", "Arroz con pollo al curry"); regla.waitUntil(5_000) { regla.onAllNodesWithText("Pechuga de pollo", true).fetchSemanticsNodes().size == 1 }
        regla.onAllNodesWithText("Arroz con pollo al curry").onLast().performClick()
        esperar("Puesto en la comida de hoy."); bajarA("Arroz con pollo al curry"); foto("105-cambiada")
        val ahora = menu(martes); assertEquals("arroz-con-pollo-al-curry", ahora.single { it.momento == "COMIDA" }.plato); assertTrue(ahora.single { it.momento == "COMIDA" }.elegido); assertEquals(antes.filter { it.momento != "COMIDA" }.toSet(), ahora.filter { it.momento != "COMIDA" }.toSet())
        tocar("Deshacer"); hasta("como estaba") { menu(martes).toSet() == antes.toSet() }
        // Otro menú entero, sin ninguno de los de antes.
        bajarA("Proponer otro menú"); tocar("Proponer otro menú"); esperar("Menú nuevo."); assertTrue(menu(martes).none { m -> antes.any { it.plato == m.plato } })

        // Si cambia el plan, cambian los gramos, no los platos.
        runBlocking { app.gestor.cambiarComida(martes.plusDays(1), Momento.CENA, "lentejas-al-curry-con-arroz"); app.gestor.cambiarComida(martes.plusDays(1), Momento.CENA, "arroz-con-pollo-y-brocoli") }
        val cena = menu(martes.plusDays(1)).single { it.momento == "CENA" }; runBlocking { app.gestor.guardarSesion(FilaPlanificada(0, martes.plusDays(1).toString(), "19:30", Tipo.BOXEO.name, 60, null)) }
        menu(martes.plusDays(1)).single { it.momento == "CENA" }.let { assertEquals(cena.plato, it.plato); assertTrue(it.elegido); assertFalse(cena.firma == it.firma) }
        // Al día siguiente aparece un día más y lo que ya estaba sigue igual.
        val jueves = menu(martes.plusDays(2)); ponerHora(martes.plusDays(1), 9, 0); runBlocking { app.gestor.alAbrir() }; assertEquals(jueves, menu(martes.plusDays(2))); assertEquals(4, menu(martes.plusDays(7)).size)
    }

    @Test fun platos_favoritos_y_propios() {
        empezado(); abrir(); tocar("Dieta"); esperar("En total"); tocar("Platos"); esperar("638 platos"); foto("110-platos")
        // La estrella lo pone el primero.
        escribir("Busca un plato o un ingrediente", "lentejas atun"); esperar("1 plato"); foto("111-buscar"); marcar("Hacer favorito Lentejas con atún"); hasta("favorito") { consultas.favoritos().singleOrNull()?.plato == "lentejas-con-atun" }
        marcar("Borrar lo escrito"); esperar("638 platos"); assertTrue("el primero", regla.onAllNodesWithContentDescription("Quitar Lentejas con atún de favoritos").fetchSemanticsNodes().isNotEmpty()); foto("112-favorito-primero")
        // Un plato con los dos pesos de cada cosa.
        escribir("Busca un plato o un ingrediente", "Arroz con pollo y brócoli"); esperar("2 platos"); regla.onAllNodesWithText("Arroz con pollo y brócoli").onLast().performClick()
        esperar("1½ palmas · 2 manos · 1 pulgar · 1 puño"); listOf("225 g en crudo", "165 g hecha", "110 g en seco", "310 g cocido", "1 cucharada").forEach { assertTrue(it, hay(it)) }; foto("113-plato")
        tocar("Ponerlo hoy de comida"); esperar("Puesto en la comida de hoy."); assertEquals("arroz-con-pollo-y-brocoli", menu(martes).single { it.momento == "COMIDA" }.plato); regla.waitUntil(15_000) { !hay("Deshacer") }

        // Uno mío, con gramos puestos a mano.
        marcar("Borrar lo escrito"); tocar("Añadir uno mío"); esperar("Un plato mío"); escribir("Nombre", "Mi arroz con huevos"); tocar("Añadir alimento"); esperar("No está: añadirlo"); foto("114-elegir-alimento")
        escribir("Busca un alimento", "arroz blanco"); regla.waitUntil(5_000) { regla.onAllNodesWithText("Arroz integral").fetchSemanticsNodes().isEmpty() }; tocarUltimo("Arroz blanco"); esperar("Poner gramos")
        tocar("Poner gramos"); regla.onNodeWithText("Gramos").performTextInput("100"); esperar("280 g cocido"); foto("115-gramos"); tocarUltimo("Guardar"); esperar("100 g en seco")
        tocar("Añadir alimento"); escribir("Busca un alimento", "huevos"); regla.waitUntil(5_000) { regla.onAllNodesWithText("Arroz integral").fetchSemanticsNodes().isEmpty() }; tocarUltimo("Huevos"); esperar("5 huevos"); marcar("Menos Huevos"); marcar("Menos Huevos"); esperar("3 huevos"); foto("116-mi-plato")
        regla.onAllNodesWithText("Guardar").onLast().performScrollTo().performClick(); hasta("guardado") { consultas.platos().singleOrNull()?.nombre == "Mi arroz con huevos" }; esperar("639 platos"); regla.onNodeWithText("Míos").performScrollTo().performClick(); esperar("1 plato"); assertTrue(hay("Mi arroz con huevos")); foto("117-mios")
        val mio = runBlocking { consultas.platos() }.single(); runBlocking { app.gestor.cambiarComida(martes, Momento.CENA, mio.clave) }; assertEquals(mio.clave, menu(martes).single { it.momento == "CENA" }.plato)

        // Un alimento mío desde su etiqueta, que sale en porciones y no se borra si lo lleva un plato.
        tocar("Porciones"); esperar("Añadir un alimento"); foto("118-porciones"); tocar("Añadir un alimento"); esperar("Un alimento nuevo"); escribir("Nombre", "Costilla")
        regla.onAllNodesWithText("Proteína").onLast().performTextInput("17"); regla.onAllNodesWithText("Grasa").onLast().performTextInput("20"); escribir("100 g en crudo, ya cocinados pesan", "70"); esperar("200 g en crudo · 140 g cocinado"); foto("119-alimento"); regla.onAllNodesWithText("Guardar").onLast().performScrollTo().performClick()
        esperar("Costilla"); foto("120-alimento-mio"); val a = runBlocking { consultas.alimentos() }.single(); runBlocking { app.gestor.guardarPlato(FilaPlato(0, "Costilla con patata", "C", "${a.clave}:1.0,patata:1.5")); assertEquals(listOf("Costilla con patata"), app.gestor.borrarAlimento(a)) }
        // El repositorio, por grupos y en grande.
        regla.onAllNodesWithText("Grasa").onFirst().performClick(); esperar("Almendras"); foto("121-porciones-grasa"); regla.onNodeWithTag("porciones").performScrollToNode(hasText("Nueces")); tocar("Nueces"); esperar("Un pulgar de grasa:"); foto("122-en-grande")
        assertEquals("cada alimento tiene su dibujo", emptyList<String>(), Catalogo.con().alimentos.map { it.id }.filter { it !in DIBUJOS })
    }

    /** Todas las tablas menos la fecha de la última copia, que se apunta después de guardarla. */
    private fun volcado(): Map<String, List<String>> = Base.TABLAS.associateWith { t ->
        app.base.query("SELECT * FROM $t", null).use { c -> buildList { while (c.moveToNext()) add((0 until c.columnCount).joinToString("|") { "${c.getString(it)}" }) } }.filter { !it.startsWith("ultimaCopia") }.sorted()
    }

    /** Diez semanas inventadas: baja despacio, entrena casi siempre y duerme regular tras el BJJ de noche. */
    private suspend fun historia() {
        val azar = Random(7); val hoy = app.gestor.hoy(); val lunes = hoy.lunes()
        pesos(70) { n -> Math.round((93.1 + n * 0.035 + azar.nextDouble(-0.5, 0.5)) * 10) / 10.0 }
        (0L..69L).forEach { n -> hoy.minusDays(n).let { d -> if (azar.nextInt(10) > 0) app.base.consultas().run { guardar((diario(d.toString()) ?: FilaDiario(d.toString())).copy(sueno = if (d.dayOfWeek.value == 3) 6.5 else 7.0 + azar.nextInt(3) * 0.5, energia = 2 + azar.nextInt(4), agujetas = 1 + azar.nextInt(4))) } } }
        (1L..9L).forEach { s ->
            val l = lunes.minusWeeks(s)
            listOf(Triple(0L, Tipo.GIMNASIO, "18:30"), Triple(0L, Tipo.BOXEO, "19:45"), Triple(1L, Tipo.BJJ, "21:00"), Triple(3L, Tipo.BJJ, "19:30"), Triple(5L, Tipo.GIMNASIO, "11:00")).forEach { (d, t, h) ->
                if (azar.nextInt(8) > 0) consultas.anadir(FilaHecha(0, null, l.plusDays(d).toString(), h, t.name, t.minutos, 5 + azar.nextInt(4), 4 + azar.nextInt(4), 2 + azar.nextInt(2)))
            }
        }
        val id = consultas.hechas().first().id
        consultas.anadir(listOf(FilaDolor(0, id, hoy.minusDays(3).toString(), "hombro", 4), FilaDolor(0, id, hoy.minusDays(12).toString(), "hombro", 3), FilaDolor(0, id, hoy.minusDays(20).toString(), "rodilla", 5)))
        app.gestor.alAbrir()
    }

    @Test fun progreso() {
        empezado(); abrir(); tocar("Progreso"); esperar("La media de peso sale con tres pesajes en siete días; faltan 2."); foto("60-progreso-vacio"); cerrar()
        runBlocking { historia() }
        abrir(); tocar("Progreso"); esperar("Tu media es"); foto("61-progreso")
        regla.onNode(hasContentDescription("Gráfica del peso", substring = true)).performTouchInput { click(Offset(width * 0.5f, height * 0.5f)) }; foto("62-peso-tocado")
        regla.onNode(hasContentDescription("Gráfica de la carga", substring = true)).performScrollTo().performTouchInput { click(Offset(width * 0.5f, height * 0.5f)) }; foto("63-carga")
        bajarA("Molestias"); foto("64-sueno"); assertTrue(hay("Después de un BJJ de noche")); assertTrue(hay("Hombro"))
    }

    @Test fun oscuro_y_con_letra_grande() {
        ordenar("cmd uimode night yes"); ordenar("settings put system font_scale 1.3"); Thread.sleep(2500)
        empezado(); runBlocking { historia(); pesos(36) { 94.0 }; app.gestor.alAbrir() }
        abrir(); esperar("Registrar otro entreno"); foto("70-oscuro-hoy"); bajarA("Energía"); foto("71-oscuro-diario")
        bajarA("Registrar"); tocar("Registrar"); esperar("Cansancio al acabar"); marcar("Intensidad 7"); foto("72-oscuro-registrar"); marcar("Volver")
        tocar("Semana"); esperar("Carga prevista"); foto("73-oscuro-semana"); tocar("BJJ"); esperar("Cambiar sesión"); foto("74-oscuro-editar"); tocar("Cancelar")
        tocar("Progreso"); esperar("Tu media es"); foto("75-oscuro-progreso"); bajarA("Carga semanal"); foto("76-oscuro-carga")
        tocar("Dieta"); esperar("Día de entreno"); esperar("En total"); foto("77-oscuro-dieta"); bajarA("Proponer otro menú"); foto("79-oscuro-menu"); tocar("Platos"); esperar("638 platos"); foto("79b-oscuro-platos"); tocar("Porciones"); esperar("Añadir un alimento"); Thread.sleep(800); foto("79c-oscuro-porciones"); tocar("Ajustes"); esperar("Semana tipo"); bajarA("Cuándo te propongo algo"); foto("78-oscuro-ajustes")
    }
}
