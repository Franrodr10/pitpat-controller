package io.github.franrodr10.gastos

import io.github.franrodr10.gastos.motor.Peticion
import io.github.franrodr10.gastos.motor.Respuesta
import io.github.franrodr10.gastos.motor.Transporte
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.PublicKey
import java.security.Signature
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Base64

/** Responde como la API de Enable Banking, con sus mismos campos, y comprueba que cada petición va bien firmada. */
class BancoSimulado(private val publica: PublicKey, private val aplicacion: String) : Transporte {
    val pedidas = mutableListOf<Peticion>()
    var estado: String? = null
    var vuelta: String? = null
    var movimientos: List<JSONObject> = emptyList()
    var fallo: Respuesta? = null
    var sinRed = false
    var cerradas = mutableListOf<String>()
    private var sesiones = 0

    override fun pedir(peticion: Peticion): Respuesta {
        if (sinRed) throw IOException("sin red")
        pedidas += peticion
        comprobarFirma(peticion.cabeceras.getValue("Authorization").removePrefix("Bearer "))
        val ruta = peticion.url.removePrefix("https://api.enablebanking.com")
        if (ruta.startsWith("/accounts")) fallo?.let { return it }
        return Respuesta(200, when {
            ruta.startsWith("/aspsps?country=ES") -> """{"aspsps":[{"name":"Abanca","country":"ES","maximum_consent_validity":15552000},
                {"name":"Banco de Sabadell","country":"ES","maximum_consent_validity":7776000},{"name":"MyInvestor","country":"ES","maximum_consent_validity":15552000}]}"""
            peticion.metodo == "POST" && ruta == "/auth" -> JSONObject(peticion.cuerpo!!).let {
                estado = it.getString("state"); vuelta = it.getString("redirect_url")
                """{"url":"https://tilisy.enablebanking.com/welcome?sessionid=prueba","authorization_id":"a1","psu_id_hash":"h"}"""
            }
            peticion.metodo == "POST" && ruta == "/sessions" -> {
                sesiones++
                val hasta = Instant.now().plus(90, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS)
                """{"session_id":"s$sesiones","accounts":[{"account_id":{"iban":"ES9100810000000000001234"},"uid":"u$sesiones","identification_hash":"cuenta1",
                    "name":"CUENTA ONLINE","currency":"EUR","cash_account_type":"CACC","usage":"PRIV"}],"aspsp":{"name":"Banco de Sabadell","country":"ES"},
                    "psu_type":"personal","access":{"valid_until":"$hasta"}}"""
            }
            peticion.metodo == "DELETE" -> { cerradas += ruta.removePrefix("/sessions/"); """{"message":"OK"}""" }
            ruta == "/accounts/u$sesiones/balances" -> """{"balances":[{"name":"Contable","balance_amount":{"currency":"EUR","amount":"2345.67"},"balance_type":"CLBD"}]}"""
            ruta.startsWith("/accounts/u$sesiones/transactions") -> {
                // Dos páginas, como el banco cuando hay muchos movimientos.
                val segunda = "continuation_key=p2" in ruta
                val desde = Regex("date_from=([0-9-]+)").find(ruta)?.groupValues?.get(1)
                val todos = movimientos.filter { desde == null || (it.optString("booking_date").ifEmpty { it.getString("transaction_date") }) >= desde }
                val mitad = todos.size / 2
                JSONObject().put("transactions", JSONArray(if (segunda) todos.drop(mitad) else todos.take(mitad)))
                    .put("continuation_key", if (segunda) JSONObject.NULL else "p2").toString()
            }
            else -> return Respuesta(404, """{"code":404,"message":"No existe $ruta"}""")
        })
    }

    private fun comprobarFirma(ficha: String) {
        val (cabecera, cuerpo, firma) = ficha.split(".")
        val b = Base64.getUrlDecoder()
        check(JSONObject(b.decode(cabecera).decodeToString()).getString("kid") == aplicacion) { "kid" }
        check(JSONObject(b.decode(cuerpo).decodeToString()).getString("aud") == "api.enablebanking.com") { "aud" }
        check(Signature.getInstance("SHA256withRSA").run { initVerify(publica); update("$cabecera.$cuerpo".toByteArray()); verify(b.decode(firma)) }) { "firma" }
    }

    companion object {
        /** Textos inventados para la prueba: los de Sabadell se sabrán cuando Fran conecte su cuenta. */
        fun movimiento(importe: String, concepto: String, hace: Long, estado: String = "BOOK", apunteHace: Long = hace, mcc: String? = null) = JSONObject().apply {
            val hoy = LocalDate.now()
            put("entry_reference", JSONObject.NULL)
            mcc?.let { put("merchant_category_code", it) }
            put("transaction_amount", JSONObject().put("currency", "EUR").put("amount", importe.removePrefix("-")))
            put("credit_debit_indicator", if (importe.startsWith("-")) "DBIT" else "CRDT")
            put("status", estado)
            if (estado == "BOOK") put("booking_date", hoy.minusDays(apunteHace).toString())
            put("transaction_date", hoy.minusDays(hace).toString())
            put("remittance_information", JSONArray().put(concepto))
        }
    }
}
