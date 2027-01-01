package io.github.franrodr10.gastos.motor

/** Lo que dice una notificación, una vez leída. */
sealed interface Lectura {
    /** [centimos] con signo: negativo si el dinero sale. */
    data class Pago(val centimos: Long, val moneda: String, val comercio: String, val tipo: Tipo) : Lectura
    /** No mueve dinero: un pago rechazado, una solicitud, publicidad. */
    data class Nada(val motivo: String) : Lectura
    /** Tiene un importe, pero no está claro qué es. Se enseña; no se cuenta. */
    data object Duda : Lectura
    /** Android ha tapado el texto. */
    data object Tapado : Lectura
}

/**
 * Entiende los avisos de Sabadell y de Google Wallet. Los textos de Sabadell no están publicados: esto reconoce las palabras
 * de cualquier aviso bancario y, ante la duda, no cuenta nada. Se afina con los avisos reales.
 */
object Avisos {
    private val TAPADO = Regex("SENSITIVE NOTIFICATION CONTENT HIDDEN|(CONTENIDO|INFORMACION) .{0,40}(SENSIBLE|CONFIDENCIAL).{0,40}(OCULT|PROTEG)|(OCULT|PROTEG).{0,40}(CONTENIDO|INFORMACION).{0,40}(SENSIBLE|CONFIDENCIAL)")
    /** Vale para cualquier app. */
    private val RECHAZO = Regex("RECHAZAD|DENEGAD|DECLINED|FALLID|NO (SE )?HA(N|S)? PODIDO|NO SE PUDO|ANULAD|CANCELAD|CADUCAD")
    /** Solo en los del banco: solicitudes, cargos que aún no han llegado y publicidad. */
    private val NO_OCURRE = Regex(
        "TE (HA )?(SOLICITA|PIDE|PEDIDO)|SOLICITUD|HAS SOLICITADO|PENDIENTE DE (ACEPTAR|FIRMA|AUTORIZA)|\\b(AUTORIZA|CONFIRMA|FIRMA)\\b|" +
            "SE (CARGARA|COBRARA|PASARA)|PROXIM[OA] (CARGO|RECIBO|PAGO)|\\bVENCE\\b|\\bMANANA (SE|TE)\\b|" +
            "HASTA [\\d.]+ ?(€|EUR)|PRECONCEDID|\\bCONSIGUE\\b|SORTEO|PROMOCION|\\bCONTRATA\\b",
    )
    private val ENTRA = Regex("DEVOLUCION|DEVUELT|REEMBOLS|RETROCES|ABONO|ABONAD|INGRESO|INGRESAD|RECIBID[OA]|TE HA(N)? (ENVIADO|HECHO)|NOMINA|A TU FAVOR")
    private val SALE = Regex("COMPRA|PAGO|PAGAD|CARGO|CARGAD|ADEUDO|RECIBO\\b|DOMICILI|ENVIAD[OA]|EMITID|REALIZAD|REINTEGRO|RETIRAD|DISPOSICION|CAJERO|COMISION|TRASPASO")
    private val SEGURO_QUE_SALE = Regex("HAS (ENVIADO|PAGADO)|BIZUM (ENVIADO|REALIZADO)|TRANSFERENCIA (ENVIADA|EMITIDA|REALIZADA)|COMPRA")
    private val NO_ES_EL_IMPORTE = Regex("(SALDO|DISPONIBLE|LIMITE|QUEDAN?|ACUMULAD[OA])[^.;\\n]{0,25}$")

    fun leer(aviso: Aviso): Lectura {
        val limpio = normalizar(aviso.entero)
        if (TAPADO.containsMatchIn(limpio)) return Lectura.Tapado
        val importe = Importes.buscar(aviso.entero).firstOrNull { it.centimos > 0 && !NO_ES_EL_IMPORTE.containsMatchIn(normalizar(aviso.entero.take(it.desde))) }
            ?: return Lectura.Nada("Sin importe")
        if (RECHAZO.containsMatchIn(limpio) || aviso.origen == Origen.BANCO && NO_OCURRE.containsMatchIn(limpio)) return Lectura.Nada("No mueve dinero")
        if (aviso.origen == Origen.WALLET) {
            // Google Wallet pone el comercio en el título y «12,50 € con Visa» en el texto.
            val devuelve = Regex("DEVOLUCION|REEMBOLS|REFUND").containsMatchIn(limpio)
            val comercio = aviso.titulo.trim().ifEmpty { comercio(aviso.entero, Tipo.COMPRA) }.ifEmpty { "Compra" }
            return Lectura.Pago(if (devuelve) importe.centimos else -importe.centimos, importe.moneda, comercio, if (devuelve) Tipo.DEVOLUCION else Tipo.COMPRA)
        }
        val tipo = tipo(limpio)
        val entra = tipo == Tipo.DEVOLUCION || ENTRA.containsMatchIn(limpio) && !SEGURO_QUE_SALE.containsMatchIn(limpio)
        if (!entra && !SALE.containsMatchIn(limpio)) return Lectura.Duda
        return Lectura.Pago(if (entra) importe.centimos else -importe.centimos, importe.moneda, comercio(aviso.entero, tipo).ifEmpty { tipo.texto }, tipo)
    }

    /** Vale para los avisos y para los conceptos del listado, ya normalizados. */
    fun tipo(limpio: String): Tipo = when {
        Regex("DEVOLUCION|DEVUELT|REEMBOLS|RETROCES|REFUND").containsMatchIn(limpio) -> Tipo.DEVOLUCION
        "BIZUM" in limpio -> Tipo.BIZUM
        Regex("CAJERO|REINTEGRO|RETIRADA|DISPOSICION").containsMatchIn(limpio) -> Tipo.CAJERO
        "NOMINA" in limpio -> Tipo.NOMINA
        Regex("COMPRA|CONTACTLESS|PAGO (CON|EN|MOVIL)|CARGO .{0,20}TARJ").containsMatchIn(limpio) -> Tipo.COMPRA
        Regex("RECIBO\\b|ADEUDO|DOMICILI").containsMatchIn(limpio) -> Tipo.RECIBO
        Regex("TRANSF|TRASPASO").containsMatchIn(limpio) -> Tipo.TRANSFERENCIA
        Regex("COMISION|INTERESES").containsMatchIn(limpio) -> Tipo.COMISION
        "TARJ" in limpio -> Tipo.COMPRA
        else -> Tipo.OTRO
    }

    /** El concepto del listado sin el número de tarjeta ni las palabras de relleno, para leerlo de un vistazo. */
    fun nombre(concepto: String): String = concepto.replace(Regex("\\s+"), " ").trim()
        .replace(Regex("^(COMPRA|PAGO)( CON)? TARJ(ETA|\\.)?\\s*[\\dX*]{0,19}\\s*", RegexOption.IGNORE_CASE), "").ifEmpty { concepto.trim() }

    private const val FIN = "(?=\\s+(?:con|el(?=\\s+(?:\\d|día))|por|de(?=\\s+\\d)|desde|a las|mediante|importe|ha sido|se ha|tarjeta)\\b|[.,;:]?\\s*\\n|[.;,](?:\\s|$)|\\s*$|\\s+\\d+[.,]\\d{2}|\\s*[•*]{2})"

    /** El comercio o la persona, si el texto lo dice con una fórmula habitual. Vacío si no se encuentra. */
    private fun comercio(texto: String, tipo: Tipo): String {
        val preposiciones = when (tipo) {
            Tipo.COMPRA, Tipo.CAJERO -> listOf("en", "a")
            Tipo.BIZUM, Tipo.TRANSFERENCIA -> listOf("a favor de", "de parte de", "a", "de")
            else -> listOf("de", "en", "a favor de")
        }
        for (p in preposiciones) {
            // El nombre no empieza por cifra («de 12,50 €») ni es «tu tarjeta» o «tu cuenta».
            Regex("\\b$p\\s+(?!\\d|tu\\b|la\\b|el\\b|una?\\b|las\\b|tarjeta\\b|cuenta\\b|importe\\b|[€$£])([^\\n]{2,60}?)$FIN", RegexOption.IGNORE_CASE).findAll(texto)
                .map { it.groupValues[1].trim(' ', '.', ',', ':', '"', '«', '»') }.firstOrNull { it.any(Char::isLetter) }?.let { return it }
        }
        return ""
    }
}
