package io.github.franrodr10.gastos.motor

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Base64

data class Peticion(val metodo: String, val url: String, val cabeceras: Map<String, String> = emptyMap(), val cuerpo: String? = null)
data class Respuesta(val codigo: Int, val cuerpo: String)

fun interface Transporte {
    /** Lanza [IOException] si no hay conexión. */
    fun pedir(peticion: Peticion): Respuesta
}

/** HTTPS con lo que ya trae Android, sin librerías. */
class TransporteHttp(private val esperaConexion: Int = 15_000, private val esperaLectura: Int = 90_000) : Transporte {
    override fun pedir(peticion: Peticion): Respuesta {
        val conexion = URI(peticion.url).toURL().openConnection() as HttpURLConnection
        try {
            conexion.requestMethod = peticion.metodo
            conexion.connectTimeout = esperaConexion
            conexion.readTimeout = esperaLectura
            conexion.instanceFollowRedirects = false
            conexion.useCaches = false
            peticion.cabeceras.forEach(conexion::setRequestProperty)
            peticion.cuerpo?.let { cuerpo ->
                conexion.doOutput = true
                conexion.outputStream.use { it.write(cuerpo.toByteArray()) }
            }
            val codigo = conexion.responseCode
            val flujo = if (codigo >= 400) conexion.errorStream else conexion.inputStream
            return Respuesta(codigo, flujo?.use { it.readBytes().decodeToString() }.orEmpty())
        } finally {
            conexion.disconnect()
        }
    }
}

/** Quién pide: el identificador de la aplicación de Fran y la firma con su clave, que no sale del almacén seguro. */
class Credencial(val aplicacion: String, val firmar: (ByteArray) -> ByteArray)

/** Lectura de cuentas con Enable Banking (PSD2). Solo lee: aquí no hay ninguna función de pago. */
class EnableBanking(
    private val transporte: Transporte,
    private val credencial: Credencial,
    private val reloj: Clock = Clock.systemUTC(),
    private val base: String = "https://api.enablebanking.com",
) {
    fun bancos(pais: String = "ES"): List<Banco> =
        lista(pedir("GET", "/aspsps?country=$pais&psu_type=personal").objeto()["aspsps"]).map {
            Banco(
                nombre = it.texto("name").orEmpty(),
                pais = it.texto("country") ?: pais,
                segundosMaximos = (it["maximum_consent_validity"] as? JsonPrimitive)?.longOrNull,
                cabecerasObligatorias = (it["required_psu_headers"] as? JsonArray).orEmpty().mapNotNull { c -> (c as? JsonPrimitive)?.contentOrNull },
            )
        }.filter { it.nombre.isNotBlank() }.sortedBy { it.nombre.lowercase() }

    /** Empieza la autorización. Fran la completa en la web de su banco, que se abre con la dirección devuelta. */
    fun autorizar(banco: Banco, estado: String, vuelta: String): Autorizacion {
        // Un pequeño margen, para no pasarnos del máximo del banco por un desfase de reloj.
        val maximo = Duration.ofSeconds(banco.segundosMaximos ?: DIAS_90.seconds).coerceAtMost(DIAS_180)
        val hasta = reloj.instant().plus(maximo).minus(Duration.ofMinutes(10)).truncatedTo(ChronoUnit.SECONDS)
        val cuerpo = buildJsonObject {
            putJsonObject("access") { put("valid_until", FECHA_HORA.format(hasta.atOffset(ZoneOffset.UTC))) }
            putJsonObject("aspsp") { put("name", banco.nombre); put("country", banco.pais) }
            put("state", estado)
            put("redirect_url", vuelta)
            put("psu_type", "personal")
            put("language", "es")
        }
        val respuesta = pedir("POST", "/auth", cuerpo.toString()).objeto()
        val url = respuesta.texto("url") ?: throw ErrorBanco(TipoError.DESCONOCIDO, detalle = "Sin dirección de autorización")
        if (!url.startsWith("https://")) throw ErrorBanco(TipoError.DESCONOCIDO, detalle = "Dirección de autorización no segura")
        return Autorizacion(url, respuesta.texto("authorization_id"))
    }

    /** Cambia el código de un solo uso de la vuelta del banco por un permiso de lectura. */
    fun crearSesion(codigo: String): Sesion {
        val r = pedir("POST", "/sessions", buildJsonObject { put("code", codigo) }.toString()).objeto()
        val banco = r["aspsp"] as? JsonObject
        val cuentas = lista(r["accounts"]).mapNotNull { c ->
            val uid = c.texto("uid") ?: return@mapNotNull null
            val iban = (c["account_id"] as? JsonObject)?.let { it.texto("iban") ?: (it["other"] as? JsonObject)?.texto("identification") }
            CuentaBanco(
                uid = uid,
                huella = c.texto("identification_hash") ?: huella(iban ?: uid),
                final = iban?.filter(Char::isLetterOrDigit)?.takeLast(4),
                nombre = c.texto("name") ?: c.texto("product") ?: c.texto("details"),
                moneda = c.texto("currency"),
            )
        }
        val sesion = Sesion(
            id = r.texto("session_id") ?: throw ErrorBanco(TipoError.DESCONOCIDO, detalle = "Sin identificador de permiso"),
            banco = banco?.texto("name").orEmpty(),
            pais = banco?.texto("country") ?: "ES",
            caduca = (r["access"] as? JsonObject)?.texto("valid_until")?.let(::instante) ?: reloj.instant().plus(DIAS_90),
            cuentas = cuentas,
        )
        // Una cuenta que no se vinculó en el panel de Enable Banking llega como una lista vacía.
        if (cuentas.isEmpty()) throw ErrorBanco(TipoError.SIN_CUENTAS)
        return sesion
    }

    fun cerrarSesion(id: String) {
        pedir("DELETE", "/sessions/${ruta(id)}")
    }

    /** El saldo contable si lo hay, porque es el que cuadra con los movimientos confirmados. */
    fun saldo(uid: String): Saldo? {
        val saldos = lista(pedir("GET", "/accounts/${ruta(uid)}/balances").objeto()["balances"]).mapNotNull { s ->
            val importe = s["balance_amount"] as? JsonObject ?: return@mapNotNull null
            Saldo(centimos(importe.texto("amount") ?: return@mapNotNull null), importe.texto("currency") ?: "EUR", s.texto("balance_type") ?: "OTHR")
        }
        return saldos.minByOrNull { s -> ORDEN_SALDOS.indexOf(s.tipo).let { if (it < 0) ORDEN_SALDOS.size else it } }
    }

    /**
     * Todos los movimientos desde [desde], o el historial más largo que dé el banco si es nulo.
     * Cada respuesta se entrega a [alRecibir] antes de interpretarla.
     */
    fun movimientos(uid: String, desde: LocalDate?, alRecibir: (String) -> Unit = {}): List<MovimientoBanco> {
        val resultado = mutableListOf<MovimientoBanco>()
        val vistas = mutableSetOf<String>()
        var siguiente: String? = null
        do {
            val parametros = listOfNotNull(
                if (desde == null) "strategy=longest" else "date_from=$desde",
                siguiente?.let { "continuation_key=" + URLEncoder.encode(it, "UTF-8") },
            ).joinToString("&")
            val texto = pedir("GET", "/accounts/${ruta(uid)}/transactions?$parametros")
            alRecibir(texto)
            val pagina = texto.objeto()
            resultado += interpretar(texto)
            siguiente = pagina.texto("continuation_key")?.takeIf { it.isNotEmpty() && vistas.add(it) }
        } while (siguiente != null && vistas.size < PAGINAS_MAXIMAS)
        return resultado
    }

    private fun pedir(metodo: String, ruta: String, cuerpo: String? = null): String {
        val cabeceras = buildMap {
            put("Authorization", "Bearer ${ficha()}")
            put("Accept", "application/json")
            if (cuerpo != null) put("Content-Type", "application/json")
        }
        val r = try {
            transporte.pedir(Peticion(metodo, base + ruta, cabeceras, cuerpo))
        } catch (e: IOException) {
            throw ErrorBanco(TipoError.SIN_RED, detalle = e.javaClass.simpleName, causa = e)
        }
        if (r.codigo in 200..299) return r.cuerpo
        throw error(r)
    }

    /** Un JWT de una hora. Enable Banking admite hasta 24. */
    internal fun ficha(): String {
        val ahora = reloj.instant().epochSecond
        val cabecera = buildJsonObject { put("typ", "JWT"); put("alg", "RS256"); put("kid", credencial.aplicacion) }
        val cuerpo = buildJsonObject {
            put("iss", "enablebanking.com"); put("aud", "api.enablebanking.com"); put("iat", ahora); put("exp", ahora + 3600)
        }
        val b64 = Base64.getUrlEncoder().withoutPadding()
        val texto = b64.encodeToString(cabecera.toString().toByteArray()) + "." + b64.encodeToString(cuerpo.toString().toByteArray())
        return texto + "." + b64.encodeToString(credencial.firmar(texto.toByteArray()))
    }

    companion object {
        val DIAS_90: Duration = Duration.ofDays(90)
        val DIAS_180: Duration = Duration.ofDays(180)
        private const val PAGINAS_MAXIMAS = 200
        private val ORDEN_SALDOS = listOf("CLBD", "ITBD", "XPCD", "CLAV", "ITAV")
        private val FECHA_HORA = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx")
        private val JSON = Json { ignoreUnknownKeys = true; isLenient = true }

        fun error(r: Respuesta): ErrorBanco {
            val cuerpo = runCatching { JSON.parseToJsonElement(r.cuerpo) as? JsonObject }.getOrNull()
            val codigo = cuerpo?.texto("error")
            val tipo = when {
                r.codigo == 429 || codigo == "ASPSP_RATE_LIMIT_EXCEEDED" -> TipoError.LIMITE
                codigo in setOf("EXPIRED_SESSION", "REVOKED_SESSION", "CLOSED_SESSION", "SESSION_DOES_NOT_EXIST", "WRONG_SESSION_STATUS") -> TipoError.PERMISO_CADUCADO
                codigo == "REDIRECT_URI_NOT_ALLOWED" -> TipoError.DIRECCION_VUELTA
                codigo in setOf("EXPIRED_AUTHORIZATION_CODE", "WRONG_AUTHORIZATION_CODE", "AUTHORIZATION_NOT_PROVIDED", "ALREADY_AUTHORIZED") -> TipoError.CODIGO
                codigo in setOf("NO_ACCOUNTS_ADDED", "ASPSP_ACCOUNT_NOT_ACCESSIBLE") -> TipoError.SIN_CUENTAS
                codigo in setOf("WRONG_TRANSACTIONS_PERIOD", "WRONG_DATE_INTERVAL") -> TipoError.PERIODO
                codigo in setOf("ASPSP_ERROR", "ASPSP_TIMEOUT", "ASPSP_PSU_ACTION_REQUIRED") || r.codigo == 408 || r.codigo >= 500 -> TipoError.BANCO
                r.codigo == 401 || (r.codigo == 403 && codigo in setOf(null, "UNAUTHORIZED_ACCESS")) -> TipoError.CLAVE
                else -> TipoError.DESCONOCIDO
            }
            return ErrorBanco(tipo, r.codigo, codigo, cuerpo?.texto("message")?.take(200))
        }

        /** Los movimientos de una respuesta ya guardada. */
        fun interpretar(texto: String): List<MovimientoBanco> = lista(texto.objeto()["transactions"]).map(::movimiento)

        fun movimiento(t: JsonObject): MovimientoBanco {
            val importe = t["transaction_amount"] as? JsonObject
            val valor = centimos(importe?.texto("amount") ?: "0")
            val sale = t.texto("credit_debit_indicator") == "DBIT"
            val moneda = importe?.texto("currency") ?: "EUR"
            val codigo = t["bank_transaction_code"] as? JsonObject
            val otro = (if (sale) t["creditor"] else t["debtor"]) as? JsonObject
            return MovimientoBanco(
                // El signo lo pone el indicador: algunos bancos mandan además el importe ya negativo.
                centimos = if (sale) -Math.abs(valor) else if (t.texto("credit_debit_indicator") == "CRDT") Math.abs(valor) else valor,
                moneda = moneda,
                estado = Estado.de(t.texto("status")),
                concepto = (t["remittance_information"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
                    .filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { t.texto("note").orEmpty() }.replace(Regex("\\s+"), " "),
                fechaOperacion = fecha(t.texto("transaction_date")),
                fechaContable = fecha(t.texto("booking_date")),
                fechaValor = fecha(t.texto("value_date")),
                contraparte = otro?.texto("name"),
                codigoComercio = t.texto("merchant_category_code"),
                codigoBanco = codigo?.let { c -> listOfNotNull(c.texto("description"), c.texto("code"), c.texto("sub_code")).joinToString(" · ") }?.ifEmpty { null },
                referencia = t.texto("entry_reference") ?: t.texto("reference_number"),
                saldoDespues = (t["balance_after_transaction"] as? JsonObject)?.texto("amount")?.let(::centimos),
                original = t.toString(),
            )
        }

        /** Las parejas campo-valor de un movimiento, para enseñarlo tal cual llega. */
        fun campos(original: String): List<Pair<String, String>> {
            val salida = mutableListOf<Pair<String, String>>()
            fun recorrer(nombre: String, e: JsonElement) {
                when (e) {
                    is JsonNull -> Unit
                    is JsonObject -> e.forEach { (k, v) -> recorrer(if (nombre.isEmpty()) k else "$nombre.$k", v) }
                    is JsonArray -> e.forEachIndexed { i, v -> recorrer(if (e.size == 1) nombre else "$nombre ${i + 1}", v) }
                    is JsonPrimitive -> e.contentOrNull?.takeIf { it.isNotBlank() }?.let { salida += nombre to it }
                }
            }
            runCatching { recorrer("", JSON.parseToJsonElement(original)) }
            return salida
        }

        fun centimos(texto: String): Long =
            (texto.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO).movePointRight(2).setScale(0, RoundingMode.HALF_EVEN).toLong()

        private fun fecha(texto: String?): LocalDate? = texto?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }

        private fun instante(texto: String): Instant? =
            runCatching { OffsetDateTime.parse(texto).toInstant() }.getOrNull() ?: runCatching { Instant.parse(texto) }.getOrNull()

        private fun ruta(id: String) = URLEncoder.encode(id, "UTF-8")
        private fun lista(e: JsonElement?): List<JsonObject> = (e as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        private fun JsonObject.texto(campo: String): String? = (this[campo] as? JsonPrimitive)?.contentOrNull
        private fun String.objeto(): JsonObject = runCatching { JSON.parseToJsonElement(this) as? JsonObject }.getOrNull()
            ?: throw ErrorBanco(TipoError.DESCONOCIDO, detalle = "Respuesta ilegible")
    }
}
