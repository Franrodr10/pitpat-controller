package io.github.franrodr10.entrenos

import android.app.Activity
import android.app.ActivityOptions
import android.app.Instrumentation
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.franrodr10.entrenos.motor.Tipo
import io.github.franrodr10.entrenos.motor.lunes
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.random.Random

/**
 * Un mes inventado en la app de verdad. Cada paso deja una captura y dónde se ha tocado, y con eso se monta el vídeo.
 * Ni el peso, ni la meta, ni los entrenos son de nadie.
 */
@RunWith(AndroidJUnit4::class)
class Pelicula {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val app get() = ins.targetContext.applicationContext as EntrenosApp
    private val consultas get() = app.base.consultas()
    private val inicio: LocalDate = LocalDate.of(2027, 1, 4)
    private var actividad: MainActivity? = null
    private val guion = JSONArray()
    private val carpeta by lazy { File(app.getExternalFilesDir(null), "pelicula").apply { deleteRecursively(); mkdirs() } }
    private var n = 0
    private var hoy = inicio

    @get:Rule val regla = createEmptyComposeRule()

    private val peso = listOf(
        88.4, 88.2, 88.3, 88.0, 88.0, 87.8, 87.9, 87.6, 87.6, 87.7, 87.5, 87.5, 87.3, 87.3, 86.9, 86.7, 86.6,
        86.7, 86.9, 86.8, 87.1, 87.2, 87.1, 87.4, 87.5, 87.6, 87.7, 87.5, 87.7, 87.5, 87.6,
    )
    private val sueno = listOf(
        7.0, 7.5, 7.0, 7.0, 7.5, 8.0, 7.5, 7.0, 7.0, 7.5, 7.0, 7.0, 7.5, 5.5, 5.5, 6.5, 7.5,
        7.0, 7.5, 8.0, 7.5, 7.0, 7.0, 7.5, 7.0, 7.5, 7.5, 7.5, 7.5, 7.0, 7.5,
    )

    // ---- Lo que se apunta para el montaje

    private fun apuntar(e: String, vararg datos: Pair<String, Any>) { guion.put(JSONObject().put("e", e).apply { datos.forEach { (k, v) -> put(k, v) } }); File(carpeta, "guion.json").writeText(guion.toString(1)) }
    private fun tu(texto: String) = apuntar("rotulo", "quien" to "tu", "texto" to texto)
    private fun laApp(texto: String) = apuntar("rotulo", "quien" to "app", "texto" to texto)
    private fun rapido(texto: String) = apuntar("rotulo", "quien" to "rapido", "texto" to texto)
    private fun espera(segundos: Double) = apuntar("espera", "s" to segundos)

    private fun foto() {
        regla.waitForIdle(); Thread.sleep(450)
        val nombre = "%04d.png".format(++n)
        FileOutputStream(File(carpeta, nombre)).use { ins.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
        val hechas = JSONObject(); runBlocking { consultas.hechas() }.reversed().forEach { h -> hechas.put(h.fecha, hechas.optJSONArray(h.fecha) ?: JSONArray()); hechas.getJSONArray(h.fecha).put(h.tipo) }
        val comida = JSONObject(); runBlocking { consultas.diarios() }.forEach { d -> d.comida?.let { comida.put(d.fecha, it) } }
        apuntar("foto", "f" to nombre, "hechas" to hechas, "comida" to comida)
    }

    private fun lugar(s: SemanticsNode): Offset { val p = IntArray(2); (s.root as ViewRootForTest).view.getLocationOnScreen(p); return Offset(p[0].toFloat(), p[1].toFloat()) }
    private fun caja(i: SemanticsNodeInteraction): Rect = i.fetchSemanticsNode().let { it.boundsInRoot.translate(lugar(it)) }

    private fun texto(t: String, parte: Boolean = false) = regla.onAllNodesWithText(t, parte).onFirst()
    private fun ultimo(t: String) = regla.onAllNodesWithText(t).onLast()
    private fun marca(t: String) = regla.onAllNodesWithContentDescription(t).onFirst()

    private fun toca(i: SemanticsNodeInteraction, fotografiar: Boolean = true) {
        val c = caja(i); check(c.height > 8 && c.width > 8) { "No se ve lo que hay que tocar: $c" }
        apuntar("toque", "x" to c.center.x, "y" to c.center.y)
        i.performClick(); if (fotografiar) foto()
    }

    private fun mira(i: SemanticsNodeInteraction) = mira(caja(i))
    private fun mira(c: Rect) = apuntar("mira", "x0" to c.left, "y0" to c.top, "x1" to c.right, "y1" to c.bottom)
    /** La tarjeta entera de una propuesta, de su título a sus botones. */
    private fun miraTarjeta(titulo: String) = Rect(60f, caja(texto(titulo)).top - 34f, 1020f, caja(texto("Aceptar").takeIf { hay("Aceptar") } ?: texto("Entendido")).bottom + 26f).let(::mira)

    private fun baja(pantalla: String, i: SemanticsNodeInteraction, hueco: Float = 0.3f) {
        val marco = regla.onNodeWithTag(pantalla); val c = caja(marco)
        fun valor() = marco.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].let { it.value() to it.maxValue() }
        val (antes, tope) = valor(); val s = i.fetchSemanticsNode()
        val dy = (s.positionInRoot.y + lugar(s).y - c.top - c.height * hueco).coerceIn(-antes, tope - antes)
        if (kotlin.math.abs(dy) < 6) return
        marco.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dy) }; regla.waitForIdle()
        apuntar("rueda", "dy" to (valor().first - antes), "y0" to c.top, "y1" to c.bottom); foto()
    }

    private fun arriba(pantalla: String) {
        val marco = regla.onNodeWithTag(pantalla); val c = caja(marco); val antes = marco.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        if (antes > 1) { marco.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -antes) }; regla.waitForIdle(); apuntar("rueda", "dy" to -antes, "y0" to c.top, "y1" to c.bottom) }
        foto()
    }

    // ---- Lo mismo que en las pruebas

    private fun ordenar(orden: String) = ins.uiAutomation.executeShellCommand(orden).use { ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
    private fun hay(t: String) = regla.onAllNodesWithText(t, true).fetchSemanticsNodes().isNotEmpty()
    private fun esperar(t: String, segundos: Long = 20) = try { regla.waitUntil(segundos * 1000) { hay(t) } } catch (e: Throwable) { foto(); throw AssertionError("No aparece «$t»", e) }
    private fun hora(h: Int, m: Int) {
        EntrenosApp.reloj = ZoneId.systemDefault().let { Clock.fixed(hoy.atTime(h, m).atZone(it).toInstant(), it) }
        ordenar("am broadcast -a com.android.systemui.demo -e command clock -e hhmm %02d%02d".format(h, m))
        apuntar("hora", "dia" to hoy.toString(), "h" to "%d:%02d".format(h, m))
    }
    private fun abrir(t: String = "Registrar otro entreno") { actividad = ins.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity; esperar(t) }
    private fun cerrar() { actividad?.let { a -> ins.runOnMainSync { a.finishAndRemoveTask() } }; actividad = null; ins.waitForIdleSync() }
    private fun pendientes() = runBlocking { consultas.propuestas() }.filter { it.respuesta == null }.map { it.regla }
    private fun proponen(vararg r: String) = assertEquals("propuestas del $hoy", r.toSet(), pendientes().toSet())

    /** Empieza el día [d] del mes: peso y sueño apuntados, como cada mañana. */
    private fun dia(d: Int, h: Int = 8, m: Int = 0, energia: Int = 4, agujetas: Int = 2, apuntarSueno: Boolean = true, comida: String? = null, antes: suspend () -> Unit = {}) {
        cerrar(); hoy = inicio.plusDays(d - 1L); hora(h, m)
        runBlocking {
            app.gestor.alAbrir()
            app.gestor.apuntarDia(hoy) { if (apuntarSueno) it.copy(peso = peso[d - 1], sueno = sueno[d - 1], energia = energia, agujetas = agujetas, comida = comida) else it.copy(peso = peso[d - 1]) }
            antes()
        }
        abrir()
    }

    private suspend fun hecho(tipo: Tipo, intensidad: Int, cansancio: Int, sensacion: Int, dolor: Map<String, Int> = emptyMap()) {
        val p = consultas.planificadas().first { it.fecha == hoy.toString() && it.tipo == tipo.name && !it.hecha }
        app.gestor.registrar(FilaHecha(0, p.id, p.fecha, p.hora, p.tipo, p.minutos, intensidad, cansancio, sensacion), dolor)
    }

    private fun comer(que: String) { baja("hoy", texto(que), 0.45f); toca(texto(que)) }
    private fun seccion(t: String, espera: String) { toca(ultimo(t), false); esperar(espera); foto() }

    private fun fechaDelMovil(h: Int, m: Int) { val f = hoy.atTime(h, m).format(DateTimeFormatter.ofPattern("MMddHHmmyyyy")); ordenar("su 0 date $f.00"); ordenar("date $f.00"); Thread.sleep(1500) }

    /** La cortina de avisos abierta con el de la app, y lo que hace Android al tocarlo. */
    private fun cortina(titulo: String) {
        val avisos = app.getSystemService(NotificationManager::class.java)
        runBlocking { Recordatorio.avisar(app) }
        regla.waitUntil(8_000) { avisos.activeNotifications.isNotEmpty() }
        ordenar("am broadcast -a com.android.systemui.demo -e command notifications -e visible true")
        // Los avisos del propio emulador estorban.
        String(ordenar("cmd notification list")).lines().map(String::trim).filter { it.isNotEmpty() && "entrenos" !in it }.forEach { ordenar("cmd notification snooze --for 864000000 $it") }
        ordenar("cmd statusbar expand-notifications"); Thread.sleep(2500); foto()
        val r = android.graphics.Rect(90, 600, 990, 800)
        ins.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(titulo)?.firstOrNull()?.getBoundsInScreen(r)
        espera(1.2); apuntar("toque", "x" to 540, "y" to r.centerY())
        ordenar("cmd statusbar collapse"); Thread.sleep(1200)
        avisos.activeNotifications.first().notification.contentIntent.send(app, 0, null, null, null, null, ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle())
        ordenar("am broadcast -a com.android.systemui.demo -e command notifications -e visible false"); Thread.sleep(1200)
        avisos.cancelAll()
    }

    @Test fun un_mes() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("pelicula") == "si")
        ordenar("settings put global auto_time 0"); ordenar("settings put global sysui_demo_allowed 1")
        ordenar("am broadcast -a com.android.systemui.demo -e command enter")
        ordenar("am broadcast -a com.android.systemui.demo -e command battery -e level 82 -e plugged false")
        ordenar("am broadcast -a com.android.systemui.demo -e command network -e wifi show -e level 4 -e fully true")
        ordenar("am broadcast -a com.android.systemui.demo -e command notifications -e visible false")
        hoy = inicio; hora(8, 0); runBlocking { app.gestor.borrarTodo() }; app.getSystemService(NotificationManager::class.java).cancelAll()
        try { semana1(); semana2(); semana3(); semana4(); febrero(); meta(); apuntar("fin") }
        catch (e: Throwable) { runCatching { foto() }; throw e }
        finally { cerrar(); ordenar("cmd uimode night no"); ordenar("am broadcast -a com.android.systemui.demo -e command exit"); EntrenosApp.reloj = Clock.systemDefaultZone() }
    }

    private fun semana1() {
        // Lunes 4: el principio
        abrir("Empecemos por el peso"); foto()
        tu("Peso 88,4 kilos y quiero estar en 84.")
        texto("Tu peso de hoy").performTextInput("88,4"); foto()
        texto("El peso en el que quieres estar").performTextInput("84"); texto("El peso en el que quieres estar").performImeAction(); esperar("kcal los días de entreno"); foto()
        laApp("Con esos dos datos ya sabe cuánto te toca comer cada día.")
        mira(texto("kcal los días de entreno", true)); toca(texto("Seguir"), false); esperar("Tu semana tipo"); foto()
        tu("Esta es mi semana normal, pero el BJJ del jueves es a las 20:00.")
        toca(texto("Jueves"), false); esperar("Cambiar sesión"); foto()
        toca(marca("Más hora")); toca(marca("Más hora")); toca(texto("Guardar"), false); regla.waitUntil(10_000) { hay("BJJ · 20:00") }; foto()
        toca(texto("Está bien así"), false); esperar("Registrar otro entreno"); foto()
        laApp("Hoy tocan dos entrenos, y esto es lo que comes. En manos, sin pesar nada.")
        mira(Rect(50f, caja(texto("Comida de un día de entreno")).top - 10, 1030f, caja(texto("kcal.", true)).bottom + 8)); espera(0.8)
        tu("He dormido 7 horas y estoy con energía.")
        baja("hoy", texto("Cómo estás hoy"), 0.12f); toca(texto("Apuntar 7 h")); toca(marca("Energía 4")); toca(marca("Agujetas 1"))

        // Por la noche: aviso y registro del boxeo
        hora(20, 50); fechaDelMovil(20, 50)
        laApp("Al acabar el entreno te avisa para que lo apuntes.")
        cortina("¿Qué tal el boxeo?"); esperar("Cansancio al acabar"); Thread.sleep(800); foto()
        tu("Boxeo: intensidad 7, cansancio 6 y me he sentido bien.")
        toca(marca("Intensidad 7")); toca(marca("Cansancio 6")); toca(texto("Bien")); toca(texto("Guardar"), false); esperar("Boxeo, hecho"); foto()
        laApp("Cuatro toques y queda hecho.")
        mira(texto("Boxeo, hecho"))
        tu("El gimnasio también. Y hoy he comido bien.")
        toca(texto("Registrar"), false); esperar("Cansancio al acabar"); foto(); toca(marca("Intensidad 6")); toca(marca("Cansancio 5")); toca(texto("Bien")); toca(texto("Guardar"), false); esperar("Gimnasio, hecho"); foto(); comer("Bien")

        dia(2, 21, 15, agujetas = 3, comida = "Bien") { hecho(Tipo.BJJ, 8, 7, 3) }
        rapido("BJJ fuerte, intensidad 8. Comí bien."); foto()

        // Miércoles 6: descanso y comida libre
        dia(3, 14, 30); foto()
        laApp("Día de descanso: dos manos menos de hidratos. La proteína, igual.")
        mira(regla.onAllNodesWithText("hidratos").onFirst()); espera(0.6)
        tu("Hoy he comido libre."); comer("Libre")
        laApp("Lo apunta y ya está: el plan no se mueve por un día suelto. Se mueve con tu peso."); mira(texto("kcal.", true)); espera(0.5)

        // Jueves 7: cambiar un entreno por otro
        dia(4, 17, 0)
        foto(); tu("Hoy no llego al BJJ. Lo cambio por boxeo.")
        seccion("Semana", "Carga prevista"); toca(ultimo("BJJ"), false); esperar("Cambiar sesión"); foto(); toca(ultimo("Boxeo")); toca(texto("Guardar"), false); regla.waitUntil(10_000) { hay("2.280") }; foto()
        laApp("Recalcula la carga de la semana: baja de 2.580 a 2.280."); mira(texto("2.280")); espera(0.6)
        runBlocking { hora(21, 10); hecho(Tipo.BOXEO, 8, 6, 2); app.gestor.apuntarDia(hoy) { it.copy(comida = "Bien") } }
        regla.waitUntil(10_000) { hay("Boxeo, hecho") }; rapido("Boxeo hecho, intensidad 8."); foto()

        dia(5, 21, 0, comida = "A medias"); rapido("Descanso. Hoy comí mal: «A medias»."); foto()

        // Sábado 9: un mal día
        dia(6, 12, 15, energia = 2, agujetas = 4); foto()
        tu("Pierna en el gimnasio, y hoy fatal: poca intensidad y muy cansado.")
        toca(texto("Registrar"), false); esperar("Cansancio al acabar"); foto(); toca(marca("Intensidad 4")); toca(marca("Cansancio 8")); toca(texto("Mal")); toca(texto("Guardar"), false); esperar("Gimnasio, hecho"); foto()
        laApp("Si aprietas menos, suma menos carga: 60 minutos por 4, 240."); mira(texto("carga 240", true)); comer("Bien")

        // Domingo 10: primera media
        dia(7, 10, 0, comida = "Bien"); foto()
        laApp("Fin de la primera semana. En Progreso ya sale tu media de peso.")
        seccion("Progreso", "Tu media es"); mira(texto("Tu media es", true)); espera(1.0)
    }

    private fun semana2() {
        // Lunes 11: cambios por una cena
        dia(8, 9, 0); foto()
        tu("El sábado tengo cena. Paso la pierna del sábado al miércoles.")
        seccion("Semana", "Carga prevista"); baja("semana", texto("Pierna", true), 0.55f); toca(texto("Pierna", true), false); esperar("Cambiar sesión"); foto(); toca(texto("Mié")); toca(texto("Guardar"), false); esperar("Pierna el miércoles y BJJ al día siguiente"); foto()
        laApp("Avisa: pierna la víspera de BJJ. Mejor torso, o cambiarlo de día."); baja("semana", texto("Pierna el miércoles", true), 0.3f); mira(texto("Pierna el miércoles", true)); espera(0.8)
        tu("Vale, lo dejo en torso.")
        baja("semana", texto("Pierna ·", true), 0.5f); toca(texto("Pierna ·", true), false); esperar("Cambiar sesión"); foto(); toca(texto("Torso")); toca(texto("Guardar"), false); regla.waitUntil(10_000) { !hay("Pierna el miércoles") }; foto()
        tu("Y en Dieta le digo que el sábado ceno fuera.")
        seccion("Dieta", "Día de entreno"); baja("dieta", texto("Cenas fuera"), 0.25f); toca(texto("Tengo una cena"), false); esperar("¿Qué día?"); foto(); toca(texto("Sáb 16")); toca(texto("Guardar"), false); esperar("Disfruta la cena"); foto()
        laApp("Lo compensa con una mano menos en los dos descansos de al lado. La cena no se toca."); espera(1.0); toca(texto("Entendido")); 
        runBlocking { hora(21, 0); hecho(Tipo.GIMNASIO, 7, 6, 3); hecho(Tipo.BOXEO, 7, 7, 3); app.gestor.apuntarDia(hoy) { it.copy(comida = "Bien") } }
        seccion("Hoy", "Boxeo, hecho"); rapido("Gimnasio y boxeo, hechos.")

        // Martes 12: molestia en el hombro
        dia(9, 21, 10, agujetas = 3); foto()
        tu("BJJ duro, y me molesta el hombro: un 5 de 10.")
        toca(texto("Registrar"), false); esperar("Cansancio al acabar"); foto(); toca(marca("Intensidad 8")); toca(marca("Cansancio 7")); toca(texto("Normal")); baja("registrar", texto("Molestias"), 0.2f); toca(texto("Hombro")); baja("registrar", texto("Molestias"), 0.1f); toca(marca("Molestia en hombro 5")); toca(texto("Guardar"), false); esperar("BJJ, hecho"); foto(); comer("Bien")
        dia(10, 20, 0, comida = "Bien") { hecho(Tipo.GIMNASIO, 6, 5, 2, mapOf("hombro" to 5)) }
        rapido("Torso. El hombro sigue en 5."); foto()

        // Jueves 14: tercera vez
        dia(11, 21, 40, comida = "A medias") { hecho(Tipo.BJJ, 7, 7, 2, mapOf("hombro" to 6)) }; proponen("MOLESTIA"); foto()
        laApp("Tercera vez que te duele el hombro: te propone dejarlo descansar."); miraTarjeta("Molestia repetida"); espera(1.6)
        tu("Ahora no. Lo pospongo."); toca(texto("Posponer"), false); regla.waitUntil(10_000) { !hay("Molestia repetida") }; foto()
        laApp("No cambia nada. Te lo volverá a preguntar en dos días.")
        dia(12, 9, 0, comida = "Bien"); foto()
        rapido("Descanso, con una mano menos por la cena de mañana."); mira(texto("Una mano menos por la cena", true))

        // Sábado 16: vuelve, y cena
        dia(13, 10, 0); proponen("MOLESTIA"); foto()
        laApp("Aquí está otra vez."); miraTarjeta("Molestia repetida"); espera(0.3)
        tu("Ahora sí: la acepto."); toca(texto("Aceptar"), false); esperar("Deja descansar: hombro"); foto()
        laApp("Te lo recuerda arriba durante dos semanas."); mira(texto("Deja descansar: hombro", true))
        laApp("Y hoy es la cena: sin recortes."); mira(texto("disfrútala", true)); espera(0.3)
        runBlocking { app.gestor.apuntarDia(hoy) { it.copy(comida = "Libre") } }

        // Domingo 17: la semana entera
        dia(14, 11, 0, energia = 2, comida = "Bien"); foto()
        laApp("La segunda semana, sesión a sesión, con lo que ha pesado cada una.")
        seccion("Semana", "Carga prevista"); espera(1.6)
    }

    private fun semana3() {
        // Lunes 18: mal descanso
        dia(15, 21, 0, energia = 2, agujetas = 4, comida = "Bien") { hecho(Tipo.GIMNASIO, 6, 7, 2) }; foto()
        proponen("DESCANSO")
        laApp("Dos noches durmiendo poco y ya cansado: propone cambiar el boxeo de hoy por descanso."); miraTarjeta("Mal descanso"); espera(1.0)
        tu("Voy igual… y acabo fundido. Cansancio 9, me he sentido mal.")
        toca(texto("Registrar"), false); esperar("Cansancio al acabar"); foto(); toca(marca("Intensidad 7")); toca(marca("Cansancio 9")); toca(texto("Mal")); toca(texto("Guardar"), false); esperar("Mal descanso"); proponen("DESCANSO"); foto()
        laApp("Se adapta a lo que has hecho: ahora propone que el BJJ de mañana sea suave."); miraTarjeta("Mal descanso"); espera(1.4)
        tu("Acepto."); toca(texto("Aceptar"), false); regla.waitUntil(10_000) { !hay("Mal descanso") }; foto()
        seccion("Semana", "Carga prevista"); laApp("El BJJ del martes pasa a suave y la carga de la semana baja."); baja("semana", texto("suave", true), 0.4f); mira(texto("suave", true)); espera(0.6)
        dia(16, 21, 10, energia = 3, agujetas = 3, comida = "Bien") { hecho(Tipo.BJJ, 4, 4, 3) }
        rapido("BJJ suave, solo técnica. Mucho mejor."); foto()

        // Miércoles 20: baja demasiado rápido
        dia(17, 8, 30, comida = "Bien"); proponen("RAPIDO"); foto()
        laApp("Estás bajando demasiado rápido. Propone que comas más, no menos."); miraTarjeta("Bajas demasiado rápido"); espera(1.6)
        tu("Acepto encantado."); toca(texto("Aceptar"), false); regla.waitUntil(10_000) { !hay("Bajas demasiado rápido") }; foto()
        laApp("Los días de entreno pasan de 9 a 10 manos de hidratos.")
        seccion("Dieta", "Día de entreno"); mira(regla.onAllNodesWithText("hidratos").onFirst()); espera(1.0)
        dia(18, 21, 40, comida = "Bien") { hecho(Tipo.BJJ, 7, 6, 3) }; rapido("BJJ. Me he sentido bien, el hombro ya no molesta."); foto()
        dia(19, 21, 0, comida = "Libre"); rapido("Descanso. Cena con amigos: «Libre»."); foto()

        // Sábado 23: otra cosa distinta de la prevista
        dia(20, 13, 0, comida = "Bien"); foto()
        tu("Tenía pierna, pero acabé en un open mat de BJJ. Lo cambio al registrarlo.")
        toca(texto("Registrar"), false); esperar("Cansancio al acabar"); foto(); toca(texto("Cambiar")); toca(texto("BJJ")); toca(marca("Intensidad 7")); baja("registrar", texto("Cansancio al acabar"), 0.25f); toca(marca("Cansancio 7")); toca(texto("Bien")); toca(texto("Guardar"), false); esperar("BJJ, hecho"); foto()
        laApp("Cuenta lo que has hecho, no lo que tocaba."); mira(texto("BJJ, hecho"))
        dia(21, 21, 0, comida = "Libre"); rapido("Descanso. Otra vez «Libre»."); foto()
    }

    private fun semana4() {
        // Lunes 25: no puede entrenar
        dia(22, 16, 0, comida = "A medias"); foto()
        tu("Hoy salgo tarde. Paso el boxeo al miércoles.")
        seccion("Semana", "Carga prevista"); toca(texto("Boxeo"), false); esperar("Cambiar sesión"); foto(); toca(texto("Mié")); toca(texto("Guardar"), false); Thread.sleep(800); foto(); baja("semana", texto("Miércoles"), 0.35f); mira(texto("Boxeo"))
        dia(23, 9, 0); foto()
        tu("Y el gimnasio de ayer me lo salté.")
        mira(texto("Registrar gimnasio de ayer")); espera(0.2)
        laApp("Te deja apuntarlo un día más, y no insiste. No hay rachas que perder."); espera(0.4)
        runBlocking { hora(21, 10); hecho(Tipo.BJJ, 8, 6, 3); app.gestor.apuntarDia(hoy) { it.copy(comida = "Libre") } }; esperar("BJJ, hecho"); rapido("BJJ, intensidad 8. Comí libre."); foto()
        dia(24, 21, 0, comida = "Bien") { hecho(Tipo.BOXEO, 7, 6, 3) }; rapido("El boxeo que moví del lunes."); foto()
        dia(25, 21, 40, comida = "A medias") { hecho(Tipo.BJJ, 7, 6, 2) }; rapido("BJJ. Comí «A medias»."); foto()

        // Viernes 29: ajustes
        dia(26, 18, 0, comida = "Libre"); foto()
        laApp("En Ajustes cambias la meta, tu semana normal y los avisos."); seccion("Ajustes", "Semana tipo"); espera(0.8)
        tu("Que me avise también por la mañana, para apuntar el peso y el sueño.")
        baja("ajustes", texto("Avisos"), 0.25f); toca(texto("Una vez al día, para el registro"))
        laApp("Y aquí decides cuándo salta cada propuesta."); baja("ajustes", texto("Cuándo te propongo algo"), 0.06f); espera(1.6)

        // Sábado 30: aviso diario
        dia(27, 8, 0, apuntarSueno = false); foto(); fechaDelMovil(8, 0)
        laApp("El aviso de la mañana."); cortina("Registro de hoy"); foto()
        tu("Siete horas y media, y con ganas."); baja("hoy", texto("Cómo estás hoy"), 0.12f); toca(texto("Apuntar 7 h 30 min")); toca(marca("Energía 5")); toca(marca("Agujetas 2"))
        runBlocking { hora(12, 30); hecho(Tipo.GIMNASIO, 7, 6, 3); app.gestor.apuntarDia(hoy) { it.copy(comida = "Bien") } }; esperar("Gimnasio, hecho"); arriba("hoy"); rapido("Pierna, por fin en sábado.")

        // Domingo 31: uno fuera de plan, y el mes
        dia(28, 13, 0); foto()
        tu("Hoy he ido a rodar sin tenerlo planeado.")
        toca(texto("Registrar otro entreno"), false); esperar("Cansancio al acabar"); foto(); toca(marca("Intensidad 6")); baja("registrar", texto("Cansancio al acabar"), 0.25f); toca(marca("Cansancio 5")); toca(texto("Bien")); toca(texto("Guardar"), false); esperar("BJJ, hecho"); foto(); comer("Libre")
        laApp("El mes de un vistazo. El peso: cada pesaje y tu media."); seccion("Progreso", "Tu media es"); espera(0.5)
        regla.onNode(hasContentDescription("Gráfica del peso", substring = true)).let { g -> val c = caja(g); apuntar("toque", "x" to c.left + c.width * 0.55f, "y" to c.top + c.height * 0.45f); g.performTouchInput { click(Offset(width * 0.55f, height * 0.45f)) }; foto() }
        laApp("La carga de cada semana, por deporte."); baja("progreso", texto("Carga semanal"), 0.08f); espera(1.0)
        laApp("Cuánto duermes y qué te ha dolido."); baja("progreso", texto("Sueño"), 0.08f); espera(1.0)
    }

    private fun febrero() {
        // Lunes 1: hueco para BJJ
        dia(29, 8, 30, energia = 5, comida = "Bien"); proponen("HUECO_BJJ"); foto()
        laApp("Con cuatro semanas ya te conoce. Duermes bien y hay sitio: te ofrece otro BJJ."); miraTarjeta("Hueco para BJJ"); espera(1.8)
        tu("Venga, acepto."); toca(texto("Aceptar"), false); regla.waitUntil(10_000) { !hay("Hueco para BJJ") }; foto()
        seccion("Semana", "Carga prevista"); baja("semana", texto("Miércoles"), 0.45f); laApp("Ya está puesto el miércoles a las 21:00."); mira(texto("21:00", true)); espera(0.3)
        runBlocking { hora(21, 0); hecho(Tipo.GIMNASIO, 6, 5, 3); hecho(Tipo.BOXEO, 7, 6, 3) }; seccion("Hoy", "Boxeo, hecho"); rapido("Gimnasio y boxeo, hechos.")

        // Martes 2: se pasa de carga
        dia(30, 17, 0, comida = "Bien"); foto()
        tu("Estoy fuerte: añado otro boxeo el viernes.")
        seccion("Semana", "Carga prevista"); baja("semana", marca("Añadir sesión el viernes"), 0.5f); toca(marca("Añadir sesión el viernes"), false); esperar("Nueva sesión"); foto(); toca(ultimo("Boxeo")); toca(texto("Guardar"), false); regla.waitUntil(10_000) { pendientes().isNotEmpty() }; proponen("SOBRECARGA"); foto()
        seccion("Hoy", "Sobrecarga"); laApp("Un 30 % más que tus semanas normales. Propone hacer suave ese boxeo."); miraTarjeta("Sobrecarga"); espera(1.6)
        tu("Esta vez no: la rechazo."); toca(texto("Rechazar"), false); regla.waitUntil(10_000) { !hay("Sobrecarga") }; foto()
        laApp("Tú decides. La semana se queda como la has puesto y no insiste en dos semanas."); seccion("Semana", "Carga prevista"); baja("semana", texto("Viernes"), 0.55f); espera(0.6)
        runBlocking { hora(21, 10); hecho(Tipo.BJJ, 7, 6, 3) }; 

        // Miércoles 3: peso parado, copia y BJJ de noche
        dia(31, 8, 30, comida = "Bien"); proponen("ESTANCADO"); foto()
        laApp("Tres semanas casi sin bajar. Propone andar más, sin tocar la comida."); miraTarjeta("Peso estancado"); espera(1.6)
        tu("Acepto."); toca(texto("Aceptar"), false); esperar("1.500 pasos más de lo normal"); foto()
        laApp("Desde hoy te lo recuerda junto a la comida."); mira(texto("pasos más", true)); espera(0.4)
        laApp("Y como hace un mes que empezaste, te pide guardar una copia."); baja("hoy", texto("Hace más de un mes", true), 0.7f); mira(texto("Hace más de un mes", true)); espera(0.3); copia()
        laApp("Todo lo que has decidido queda apuntado."); baja("ajustes", texto("Ver propuestas y decisiones"), 0.5f); toca(texto("Ver propuestas y decisiones"), false); esperar("Lo que has decidido"); foto(); espera(0.6); baja("propuestas", texto("Evitar durante dos semanas", true), 0.6f); espera(0.8)

        cerrar(); ordenar("cmd uimode night yes"); Thread.sleep(2500); hora(22, 10); abrir(); foto()
        tu("Último BJJ del mes, a las 21:00. De noche, la app en oscuro.")
        toca(texto("Registrar"), false); esperar("Cansancio al acabar"); foto(); toca(marca("Intensidad 6")); toca(marca("Cansancio 5")); toca(texto("Bien")); toca(texto("Guardar"), false); esperar("BJJ, hecho"); foto(); espera(0.6)
        cerrar(); ordenar("cmd uimode night no"); Thread.sleep(2000)
    }

    private fun copia() {
        val uri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, "entrenos-pelicula.copia"); put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream") })!!
        app.contentResolver.openOutputStream(uri)!!.use { it.write(1) }
        val selector = Instrumentation.ActivityMonitor(
            IntentFilter(Intent.ACTION_CREATE_DOCUMENT).apply { addDataType("*/*"); addDataType("application/octet-stream") }, Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri)), true,
        ).also(ins::addMonitor)
        try {
            toca(texto("Guardar"), false); esperar("Semana tipo"); foto()
            tu("La guardo, cifrada con una contraseña."); baja("ajustes", texto("Copia de seguridad"), 0.4f); toca(texto("Guardar una copia"), false); esperar("Protege la copia"); foto()
            texto("Contraseña").performTextInput("caballo verde"); foto(); texto("Repítela").performTextInput("caballo verde"); texto("Repítela").performImeAction(); Thread.sleep(1200); foto()
            toca(ultimo("Guardar"), false); esperar("Copia guardada", 120); foto(); toca(texto("Entendido"))
        } finally { ins.removeMonitor(selector); app.contentResolver.delete(uri, null, null) }
    }

    /** Un salto hasta la meta, para ver también esa parte. */
    private fun meta() {
        val azar = Random(3); val ultimo = inicio.plusDays(30); hoy = LocalDate.of(2027, 4, 21)
        runBlocking {
            val dias = ultimo.until(hoy, java.time.temporal.ChronoUnit.DAYS)
            (1..dias).forEach { k -> consultas.guardar(FilaDiario(ultimo.plusDays(k).toString(), Math.round((87.5 - 3.2 * minOf(k / 68.0, 1.0) + azar.nextDouble(-0.35, 0.35)) * 10) / 10.0, if (k % 2 == 0L) 7.0 else 6.5, 4, 2, "Bien")) }
            var l = ultimo.lunes().plusWeeks(1)
            while (l < hoy) {
                listOf(Triple(0L, Tipo.GIMNASIO, "18:30"), Triple(0L, Tipo.BOXEO, "19:45"), Triple(1L, Tipo.BJJ, "19:30"), Triple(3L, Tipo.BJJ, "20:00"), Triple(5L, Tipo.GIMNASIO, "11:00")).forEach { (d, t, h) ->
                    if (l.plusDays(d) < hoy) consultas.anadir(FilaHecha(0, null, l.plusDays(d).toString(), h, t.name, t.minutos, 6 + azar.nextInt(2), 5 + azar.nextInt(2), 3))
                }
                l = l.plusWeeks(1)
            }
        }
        apuntar("salto"); hora(8, 30); runBlocking { app.gestor.alAbrir() }; abrir(); foto()
        proponen("META")
        laApp("Salto a abril: once semanas después, así se ve la bajada."); seccion("Progreso", "Tu media es"); espera(1.6)
        seccion("Hoy", "Meta alcanzada"); laApp("Has llegado a tu meta: propone comer más, para mantenerte."); miraTarjeta("Meta alcanzada"); espera(1.6)
        tu("Acepto."); toca(texto("Aceptar"), false); regla.waitUntil(10_000) { !hay("Meta alcanzada") }; foto()
        laApp("Una mano más cada día desde hoy, y otra dentro de una semana."); seccion("Dieta", "Día de entreno"); mira(texto("para mantenerte", true)); espera(1.4)
    }
}
