package io.github.franrodr10.gastos.motor

import java.time.Instant
import java.time.LocalDate

/** Un banco de la lista de Enable Banking. */
data class Banco(
    val nombre: String,
    val pais: String,
    /** Duración máxima del permiso que admite el banco, en segundos. */
    val segundosMaximos: Long?,
    val cabecerasObligatorias: List<String> = emptyList(),
)

data class Autorizacion(val url: String, val id: String?)

data class CuentaBanco(
    /** Identificador para consultar; cambia en cada permiso. */
    val uid: String,
    /** Identificador estable entre permisos. */
    val huella: String,
    /** Solo los cuatro últimos dígitos: el resto del IBAN no hace falta. */
    val final: String?,
    val nombre: String?,
    val moneda: String?,
)

data class Sesion(val id: String, val banco: String, val pais: String, val caduca: Instant, val cuentas: List<CuentaBanco>)

data class Saldo(val centimos: Long, val moneda: String, val tipo: String)

enum class Estado(val codigo: String) {
    CONFIRMADO("BOOK"), PENDIENTE("PDNG"), RETENIDO("HOLD"), PROGRAMADO("SCHD"), ANULADO("CNCL"), RECHAZADO("RJCT"), OTRO("OTHR");

    /** Lo programado aún no ha ocurrido, y lo anulado o rechazado no mueve dinero. */
    val cuenta: Boolean get() = this == CONFIRMADO || this == PENDIENTE || this == RETENIDO || this == OTRO
    val provisional: Boolean get() = this == PENDIENTE || this == RETENIDO

    companion object {
        fun de(codigo: String?) = entries.firstOrNull { it.codigo == codigo } ?: OTRO
    }
}

/** Un movimiento tal como lo manda el banco. [centimos] es negativo cuando el dinero sale. */
data class MovimientoBanco(
    val centimos: Long,
    val moneda: String,
    val estado: Estado,
    val concepto: String,
    val fechaOperacion: LocalDate? = null,
    val fechaContable: LocalDate? = null,
    val fechaValor: LocalDate? = null,
    val contraparte: String? = null,
    val codigoComercio: String? = null,
    val codigoBanco: String? = null,
    val referencia: String? = null,
    val saldoDespues: Long? = null,
    /** El JSON del movimiento, sin tocar. */
    val original: String = "",
) {
    /** La fecha en que Fran pagó, si el banco la manda; si no, la del apunte. */
    val fecha: LocalDate? get() = fechaOperacion ?: fechaContable ?: fechaValor
    val fechas: List<LocalDate> get() = listOfNotNull(fechaOperacion, fechaContable, fechaValor)
}

enum class TipoError {
    SIN_RED, LIMITE, PERMISO_CADUCADO, CLAVE, DIRECCION_VUELTA, CODIGO, SIN_CUENTAS, CANCELADO, BANCO, PERIODO, DESCONOCIDO
}

class ErrorBanco(
    val tipo: TipoError,
    val http: Int? = null,
    val codigo: String? = null,
    val detalle: String? = null,
    causa: Throwable? = null,
) : Exception("$tipo${http?.let { " $it" } ?: ""}${codigo?.let { " $it" } ?: ""}${detalle?.let { ": $it" } ?: ""}", causa)
