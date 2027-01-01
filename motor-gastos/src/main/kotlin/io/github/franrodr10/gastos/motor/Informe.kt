package io.github.franrodr10.gastos.motor

/** Lo que el informe necesita saber de un movimiento guardado. */
data class FichaInforme(val movimiento: MovimientoBanco, val diasHastaVerlo: Long?, val desaparecido: Boolean)

/**
 * El resumen que Fran puede compartir para preparar la versión 1.0: cómo escribe el banco cada tipo de movimiento, sin
 * importes, fechas, cuentas ni nombres. Solo se conservan palabras de la lista de abajo; todo lo demás se tapa.
 */
object Informe {
    private val VISIBLES = """
        A ABONO ADEUDO AL ALQUILER AMAZON ANULACION APLE PAY BIZUM CAJERO CARGO CARGOS COMERCIO COMISION COMISIONES COMPRA COMPRAS CON
        CONCEPTO CONTACTLESS CREDITO CTA CUENTA CUOTA DE DEBITO DEL DEVOLUCION DEVUELTO DISPOSICION DOMICILIACION DOMICILIADO
        EFECTIVO EMITIDA EMITIDO EN ENVIADA ENVIADO EUR EUROS FACTURA FAVOR FECHA GASTOS GOOGLE INGRESO INMEDIATA INSTANTANEA INTERES
        INTERESES LIQUIDACION MANTENIMIENTO MOVIL NOMINA NUM OFICINA OPERACION ORDEN PAGO PAGOS PENDIENTE PERIODICA POR RECARGA
        RECIBIDA RECIBIDO RECIBO RECIBOS REEMBOLSO REF REFERENCIA REINTEGRO RETENCION RETROCESION SEPA SIN SU TARJ TARJETA TITULAR TPV
        TRANSF TRANSFERENCIA TRANSFERENCIAS TRASPASO TRASPASOS WALLET WEB
    """.trim().split(Regex("\\s+")).toSet()

    /** Solo en compras con tarjeta y recibos puede enseñarse el comercio, y únicamente si Fran lo pide. */
    private val CON_COMERCIO = Regex("^(COMPRA|PAGO (CON|EN|MOVIL|TARJ)|TARJ|RECIBO|ADEUDO|CARGO (COMPRA|TARJ))")

    private val CON_PERSONAS = Regex("BIZUM|TRANSF|TRASPASO|NOMINA|FAVOR|ORDEN")

    fun plantilla(concepto: String, conComercios: Boolean = false): String {
        val limpio = normalizar(concepto)
        val abierto = conComercios && CON_COMERCIO.containsMatchIn(limpio) && !CON_PERSONAS.containsMatchIn(limpio)
        return Regex("[A-ZÑ]+|[0-9]+|[^A-ZÑ0-9]+").findAll(limpio).joinToString("") { trozo ->
            val t = trozo.value
            when {
                t[0].isDigit() -> "0".repeat(t.length)
                !t[0].isLetter() -> t
                abierto || t in VISIBLES -> t
                else -> "x".repeat(t.length)
            }
        }
    }

    fun escribir(
        version: String,
        movil: String,
        fichas: List<FichaInforme>,
        intentos: List<String>,
        comprobaciones: List<String>,
        conComercios: Boolean,
    ): String = buildString {
        appendLine("Gastos $version · $movil")
        appendLine("Sin importes, fechas, cuentas ni nombres.")
        appendLine()
        appendLine("MOVIMIENTOS: ${fichas.size} (${fichas.count { it.desaparecido }} retirados por el banco)")
        Estado.entries.forEach { e -> fichas.count { it.movimiento.estado == e }.takeIf { it > 0 }?.let { appendLine("  ${e.codigo}: $it") } }
        val dias = fichas.mapNotNull { it.diasHastaVerlo }.sorted()
        if (dias.isNotEmpty()) appendLine("  Tardan en aparecer (días): mediana ${dias[dias.size / 2]}, máximo ${dias.last()}")
        appendLine()
        appendLine("CÓMO LOS ESCRIBE EL BANCO")
        fichas.groupBy { f ->
            val m = f.movimiento
            val campos = listOfNotNull(
                m.estado.codigo,
                if (m.centimos < 0) "sale" else "entra",
                "fechas:" + listOfNotNull(m.fechaOperacion?.let { "op" }, m.fechaContable?.let { "cont" }, m.fechaValor?.let { "val" }).joinToString("+"),
                m.codigoBanco?.let { "código:" + plantillaCodigo(it) },
                m.codigoComercio?.let { "mcc:$it" },
                m.contraparte?.let { "con contraparte" },
                m.referencia?.let { "con referencia" },
                m.saldoDespues?.let { "con saldo" },
                m.moneda.takeIf { it != "EUR" },
            ).joinToString(" ")
            plantilla(m.concepto, conComercios).replace(Regex("0+"), "0").replace(Regex("x+"), "x").ifEmpty { "(vacío)" } + "\n      [" + campos + "]"
        }.entries.sortedByDescending { it.value.size }.take(80).forEach { (texto, grupo) -> appendLine("  ${grupo.size}× $texto") }
        appendLine()
        appendLine("COMPROBACIONES")
        if (comprobaciones.isEmpty()) appendLine("  Ninguna todavía") else comprobaciones.forEach { appendLine("  $it") }
        appendLine()
        appendLine("LECTURAS DEL BANCO")
        if (intentos.isEmpty()) appendLine("  Ninguna") else intentos.forEach { appendLine("  $it") }
    }.trimEnd()

    private fun plantillaCodigo(codigo: String) = codigo.replace(Regex("[0-9]{5,}"), "#").take(60)
}
