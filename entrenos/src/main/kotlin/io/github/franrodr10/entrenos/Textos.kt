package io.github.franrodr10.entrenos

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

val ES: Locale = Locale.forLanguageTag("es-ES")
val DIAS = listOf("Lunes", "Martes", "Miércoles", "Jueves", "Viernes", "Sábado", "Domingo")
val DIAS_CORTOS = listOf("Lun", "Mar", "Mié", "Jue", "Vie", "Sáb", "Dom")
val ZONAS = listOf("cuello", "hombro", "codo", "muñeca o mano", "espalda", "costillas", "cadera", "rodilla", "tobillo o pie")
val SENSACIONES = listOf("Mal", "Normal", "Bien")
val COMIDAS = listOf("Bien", "A medias", "Libre")

fun numero(v: Double, decimales: Int = 1): String = String.format(ES, "%.${decimales}f", v)
fun miles(v: Int): String = v.toString().reversed().chunked(3).joinToString(".").reversed()
fun leerNumero(texto: String): Double? = texto.trim().replace(',', '.').toDoubleOrNull()
fun hora(h: String): String = LocalTime.parse(h).format(DateTimeFormatter.ofPattern("H:mm"))
fun fechaLarga(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", ES)).replaceFirstChar { it.uppercase(ES) }
fun fechaCorta(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("d MMM", ES)).replace(".", "")
fun horas(v: Double): String = (v * 60).let { Math.round(it).toInt() }.let { m -> if (m % 60 == 0) "${m / 60} h" else "${m / 60} h ${m % 60} min" }
fun diaConArticulo(d: LocalDate): String = "el " + d.format(DateTimeFormatter.ofPattern("EEEE d", ES))
