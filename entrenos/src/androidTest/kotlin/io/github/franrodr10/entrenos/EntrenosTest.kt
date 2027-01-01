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
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.franrodr10.entrenos.motor.Fase
import io.github.franrodr10.entrenos.motor.Regla
import io.github.franrodr10.entrenos.motor.Respuesta
import io.github.franrodr10.entrenos.motor.Tipo
import io.github.franrodr10.entrenos.motor.lunes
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
    private fun tocar(texto: String, parte: Boolean = false) = regla.onAllNodesWithText(texto, parte).onFirst().performClick()
    private fun tocarUltimo(texto: String) = regla.onAllNodesWithText(texto).onLast().performClick()
    private fun marcar(descripcion: String) = regla.onAllNodesWithContentDescription(descripcion).onFirst().performClick()
    private fun bajarA(texto: String) = regla.onAllNodesWithText(texto, true).onFirst().performScrollTo()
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
        abrir(); esperar("Ver las 2 propuestas"); foto("20-hoy-propuesta"); tocar("Ver las 2 propuestas"); esperar("La app propone y tú decides"); foto("21-propuestas")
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
        esperar("Andar unos 1.500 pasos más"); tocar("Aceptar")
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
        abrir(); esperar("Pasar a mantenimiento"); tocar("Aceptar"); hasta("mantenimiento") { preferencias().fase == Fase.MANTENIMIENTO }
        assertEquals(plan.con(1, 1), plan())
        ponerHora(martes.plusWeeks(1), 9, 0); assertEquals("otra mano a la semana", plan.con(2, 2), plan()); ponerHora(martes, 9, 0)

        // Cena el viernes: se compensa el miércoles... y el domingo, que son los descansos más cercanos.
        tocar("Dieta"); esperar("Día de entreno"); foto("30-dieta"); bajarA("Tengo una cena"); tocar("Tengo una cena"); esperar("¿Qué día?"); foto("31-cena"); tocar("Vie 12"); tocar("Guardar")
        esperar("Disfruta la cena"); foto("32-cena-guardada"); tocar("Entendido")
        assertEquals(listOf(LocalDate.of(2027, 3, 10), LocalDate.of(2027, 3, 14)), compensaciones())
        bajarA("Comidas que siempre valen"); foto("33-dieta-abajo")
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
        tocar("Dieta"); esperar("Día de entreno"); foto("77-oscuro-dieta"); tocar("Ajustes"); esperar("Semana tipo"); bajarA("Cuándo te propongo algo"); foto("78-oscuro-ajustes")
    }
}
