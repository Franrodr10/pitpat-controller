package io.github.franrodr10.gastos

import io.github.franrodr10.gastos.motor.ErrorBanco
import io.github.franrodr10.gastos.motor.Estado
import io.github.franrodr10.gastos.motor.TipoError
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

/** «hoy a las 14:05», «ayer a las 21:30», «el 3 de enero a las 8:00». */
fun momento(cuando: Instant, zona: ZoneId = ZoneId.systemDefault(), hoy: LocalDate = LocalDate.now(zona)): String {
    val t = cuando.atZone(zona)
    val dia = when (t.toLocalDate()) {
        hoy -> "hoy"
        hoy.minusDays(1) -> "ayer"
        hoy.plusDays(1) -> "mañana"
        else -> "el " + t.format(DateTimeFormatter.ofPattern("d 'de' MMMM", ES))
    }
    return dia + " a las " + t.format(DateTimeFormatter.ofPattern("H:mm", ES))
}

fun fechaLarga(cuando: Instant, zona: ZoneId = ZoneId.systemDefault()): String =
    cuando.atZone(zona).format(DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", ES))

fun etiqueta(m: Movimiento): String? = when {
    m.retirado -> "El banco lo ha retirado"
    else -> when (Estado.de(m.estado)) {
        Estado.PENDIENTE -> "Pendiente"
        Estado.RETENIDO -> "Retención"
        Estado.PROGRAMADO -> "Programado"
        Estado.ANULADO -> "Anulado"
        Estado.RECHAZADO -> "Rechazado"
        else -> null
    }
}

/** Qué ha pasado y qué puede hacer Fran, sin jerga. */
fun explicar(e: ErrorBanco, proxima: Instant? = null): String = when (e.tipo) {
    TipoError.SIN_RED -> "No hay conexión a internet. Se ve lo último que se leyó."
    TipoError.LIMITE -> "El banco no deja preguntar más veces por ahora." + (proxima?.let { " Podrás volver a leer ${momento(it)}." } ?: " Prueba dentro de unas horas.")
    TipoError.PERMISO_CADUCADO -> "El permiso de lectura ha caducado. Renuévalo en Ajustes."
    TipoError.CLAVE -> "Enable Banking no reconoce la clave. Comprueba en su web que la aplicación está activa (Active) y vuelve a elegir el archivo."
    TipoError.DIRECCION_VUELTA -> "La dirección de vuelta registrada en Enable Banking no es la de la app. Cópiala otra vez desde el paso 1, en «Allowed redirect URLs», y guarda."
    TipoError.CODIGO -> "Esa autorización ya no vale. Vuelve a pulsar «Conectar»."
    TipoError.SIN_CUENTAS -> "El banco ha dado permiso, pero la cuenta no está vinculada en Enable Banking. Entra en su web, pulsa «Activate by linking accounts», vincula esta cuenta y vuelve a conectar."
    TipoError.CANCELADO -> "La conexión se ha cancelado en la web del banco. No se ha guardado nada."
    TipoError.BANCO -> "El banco no responde ahora mismo. Prueba dentro de un rato."
    TipoError.PERIODO, TipoError.DESCONOCIDO -> "No se ha podido leer el banco."
} + codigoParaLeno(e)

/** El código permite saber qué pasó sin pedirle nada más a Fran. */
private fun codigoParaLeno(e: ErrorBanco): String =
    if (e.tipo in setOf(TipoError.SIN_RED, TipoError.LIMITE, TipoError.PERMISO_CADUCADO)) "" else
        listOfNotNull(e.http?.toString(), e.codigo, e.detalle?.takeIf { e.codigo == null }).joinToString(" ").let { if (it.isEmpty()) "" else "\n\nCódigo: $it" }
