package io.github.franrodr10.gastos.motor

import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** De dónde sale un aviso. */
enum class Origen(val texto: String) { BANCO("Sabadell"), WALLET("Google Wallet") }

enum class Tipo(val texto: String) {
    COMPRA("Compra"), RECIBO("Recibo"), BIZUM("Bizum"), TRANSFERENCIA("Transferencia"), NOMINA("Nómina"),
    CAJERO("Cajero"), DEVOLUCION("Devolución"), COMISION("Comisión"), OTRO("Otro")
}

/** Una notificación tal como la guardó el lector. */
data class Aviso(val origen: Origen, val momento: Instant, val titulo: String, val texto: String) {
    val entero: String get() = listOf(titulo, texto).filter { it.isNotBlank() }.joinToString("\n")
}

/** Una línea del listado que se descarga del banco. [centimos] es negativo cuando el dinero sale. */
data class Linea(
    val fecha: LocalDate,
    val concepto: String,
    val centimos: Long,
    val valor: LocalDate? = null,
    val saldo: Long? = null,
    val referencias: String = "",
)

/** Un movimiento de la app: lo ha contado un aviso, el listado del banco o los dos. */
data class Movimiento(
    val id: Long,
    val centimos: Long,
    val moneda: String,
    val fecha: LocalDate,
    val concepto: String,
    val tipo: Tipo,
    /** Cuándo llegó el primer aviso; nulo si solo está en el listado. */
    val momento: Instant? = null,
    val origenes: Set<Origen> = emptySet(),
    /** La línea del banco que lo confirma; nula mientras solo haya aviso. */
    val linea: Linea? = null,
)

val MADRID: ZoneId = ZoneId.of("Europe/Madrid")
fun Instant.dia(): LocalDate = atZone(MADRID).toLocalDate()

/** Mayúsculas, sin tildes y con espacios simples. */
fun normalizar(texto: String): String =
    Normalizer.normalize(texto, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").uppercase().replace(Regex("[\\s\\u00A0\\u202F]+"), " ").trim()
