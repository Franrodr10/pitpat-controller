package io.github.franrodr10.gastos

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

val ES: Locale = Locale.forLanguageTag("es-ES")
private val NUMERO get() = DecimalFormat("#,##0.00", DecimalFormatSymbols(ES).apply { groupingSeparator = '.'; decimalSeparator = ',' })

/** «−12,30 €», «+1.500,00 €». */
fun importe(centimos: Long, moneda: String = "EUR", conSigno: Boolean = true): String {
    val signo = if (!conSigno) "" else if (centimos < 0) "−" else if (centimos > 0) "+" else ""
    return signo + NUMERO.format(Math.abs(centimos).toBigDecimal().movePointLeft(2)) + " " + if (moneda == "EUR") "€" else moneda
}

fun dia(fecha: LocalDate, hoy: LocalDate): String {
    val texto = when (fecha) {
        hoy -> "Hoy"
        hoy.minusDays(1) -> "Ayer"
        else -> fecha.format(DateTimeFormatter.ofPattern(if (fecha.year == hoy.year) "EEEE d 'de' MMMM" else "d 'de' MMMM 'de' yyyy", ES))
    }
    return texto.replaceFirstChar { it.uppercase(ES) }
}

fun fecha(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("d 'de' MMMM", ES))

/** «hoy a las 14:05», «ayer a las 21:30», «el 3 de enero a las 8:00». */
fun momento(cuando: Instant, hoy: LocalDate): String {
    val t = cuando.atZone(ZoneId.systemDefault())
    val dia = when (t.toLocalDate()) { hoy -> "hoy"; hoy.minusDays(1) -> "ayer"; else -> "el " + fecha(t.toLocalDate()) }
    return dia + " a las " + t.format(DateTimeFormatter.ofPattern("H:mm", ES))
}

fun etiqueta(m: FilaMovimiento): String? = when {
    m.sinBanco -> "El banco no lo tiene: no cuenta"
    !m.confirmado && m.moneda != "EUR" -> "En otra moneda: el importe en euros llegará con el listado"
    !m.confirmado -> "Falta verlo en el listado del banco"
    else -> null
}
