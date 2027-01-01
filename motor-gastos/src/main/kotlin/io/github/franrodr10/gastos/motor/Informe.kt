package io.github.franrodr10.gastos.motor

/** Un aviso guardado y lo que se ha entendido de él. */
data class FichaAviso(val aviso: Aviso, val lectura: Lectura, val confirmado: Boolean)

/** Cuántos movimientos del banco llegaron también por aviso. Es lo que dice si los avisos bastan. */
data class Cobertura(val tipo: Tipo, val conAviso: Int, val total: Int)

/**
 * El resumen que Fran puede compartir para preparar la versión 1.0: cómo escriben Sabadell y Google Wallet cada aviso y cada
 * línea del listado, sin importes, fechas, cuentas ni nombres. Solo se conservan palabras de la lista de abajo; lo demás se tapa.
 */
object Informe {
    private val VISIBLES = """
        A ABONADO ABONO ACEPTADA ACEPTADO ADEUDO AL ALQUILER ANULACION ANULADA APLE APP AUTORIZADA AVISO BANCO BIZUM CAJERO CARGADO CARGO CARGOS
        COMERCIO COMISION COMISIONES COMPRA COMPRAS CON CONCEPTO CONTACTLESS CREDITO CTA CUENTA CUOTA DE DEBITO DEL DENEGADA DESDE DEVOLUCION
        DEVUELTO DIA DISPONIBLE DISPOSICION DOMICILIACION DOMICILIADO EFECTIVO EL EMITIDA EMITIDO EN ENVIADA ENVIADO EUR EUROS FACTURA FAVOR FECHA
        GASTOS GOOGLE HA HACER HAN HAS HORA IMPORTE INGRESO INMEDIATA INSTANTANEA INTERES INTERESES LA LAS LIQUIDACION MANTENIMIENTO MASTERCARD MOVIL
        MOVIMIENTO NOMINA NUEVA NUEVO NUM OFICINA OPERACION ORDEN PAGADO PAGO PAGOS PENDIENTE PERIODICA POR PAY REALIZADA REALIZADO RECARGA RECHAZADA
        RECHAZADO RECIBIDA RECIBIDO RECIBO RECIBOS REEMBOLSO REF REFERENCIA REINTEGRO RETENCION RETIRADA RETROCESION SABADELL SALDO SE SEPA SIN SU TARJ
        TARJETA TE TERMINADA TITULAR TPV TRANSF TRANSFERENCIA TRANSFERENCIAS TRASPASO TRASPASOS TU UN UNA VISA WALLET WEB
    """.trim().split(Regex("\\s+")).toSet()

    fun plantilla(texto: String): String = Regex("[A-ZÑ]+|[0-9]+|[^A-ZÑ0-9]+").findAll(normalizar(texto)).joinToString("") { trozo ->
        val t = trozo.value
        when { t[0].isDigit() -> "0"; !t[0].isLetter() -> t; t in VISIBLES -> t; else -> "x" }
    }.replace(Regex("x([ .,'&/-]+x)+"), "x").replace(Regex("0([.,]0)+"), "0")

    fun cobertura(movimientos: List<Movimiento>, desdeQueHayAvisos: java.time.LocalDate?): List<Cobertura> = if (desdeQueHayAvisos == null) emptyList() else
        movimientos.filter { it.linea != null && it.linea.fecha > desdeQueHayAvisos }.groupBy { it.tipo }.map { (t, l) -> Cobertura(t, l.count { it.momento != null }, l.size) }.sortedByDescending { it.total }

    fun escribir(version: String, movil: String, avisos: List<FichaAviso>, lineas: List<Linea>, cobertura: List<Cobertura>, listados: List<String>, lector: String): String = buildString {
        appendLine("Gastos $version · $movil"); appendLine("Sin importes, fechas, cuentas ni nombres."); appendLine("Lector: $lector"); appendLine()
        appendLine("CUÁNTO CUBREN LOS AVISOS")
        if (cobertura.isEmpty()) appendLine("  Falta un listado posterior al primer aviso") else {
            cobertura.forEach { appendLine("  ${it.tipo.texto}: ${it.conAviso} de ${it.total}") }
            appendLine("  Total: ${cobertura.sumOf { it.conAviso }} de ${cobertura.sumOf { it.total }}")
        }
        appendLine()
        Origen.entries.forEach { o ->
            appendLine("AVISOS DE ${o.texto.uppercase()}")
            val suyos = avisos.filter { it.aviso.origen == o }
            if (suyos.isEmpty()) appendLine("  Ninguno")
            suyos.groupBy { f ->
                val que = when (val l = f.lectura) { is Lectura.Pago -> "${if (l.centimos < 0) "sale" else "entra"}, ${l.tipo.texto}${if (l.comercio == l.tipo.texto) ", sin nombre" else ""}"; is Lectura.Nada -> l.motivo; Lectura.Duda -> "sin entender"; Lectura.Tapado -> "tapado por Android" }
                (if (o == Origen.WALLET) "x" else plantilla(f.aviso.titulo)) + " / " + plantilla(f.aviso.texto) + "\n      [$que]"
            }.entries.sortedByDescending { it.value.size }.take(60).forEach { (t, l) -> appendLine("  ${l.size}× $t") }
            appendLine()
        }
        appendLine("CÓMO LOS ESCRIBE EL LISTADO")
        if (lineas.isEmpty()) appendLine("  Ningún listado todavía")
        lineas.groupBy { l -> plantilla(l.concepto).ifEmpty { "(vacío)" } + "  [${if (l.centimos < 0) "sale" else "entra"}${if (l.saldo != null) ", con saldo" else ""}${if (l.referencias.isNotEmpty()) ", con referencias" else ""}]" }
            .entries.sortedByDescending { it.value.size }.take(80).forEach { (t, l) -> appendLine("  ${l.size}× $t") }
        appendLine(); appendLine("LISTADOS")
        if (listados.isEmpty()) appendLine("  Ninguno") else listados.forEach { appendLine("  $it") }
    }.trimEnd()
}
