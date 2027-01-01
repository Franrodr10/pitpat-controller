package io.github.franrodr10.gastos.motor

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import java.security.KeyPairGenerator
import java.security.Signature
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EnableBankingTest {
    private val par = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val ahora = Instant.parse("2027-01-02T10:00:00Z")
    private val pedidas = mutableListOf<Peticion>()

    private fun api(vararg respuestas: Pair<Int, String>): EnableBanking {
        val cola = ArrayDeque(respuestas.toList())
        return EnableBanking(
            { pedidas += it; cola.removeFirst().let { (c, t) -> Respuesta(c, t) } },
            Credencial("aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee") { Clave.firmar(par.private, it) },
            Clock.fixed(ahora, ZoneOffset.UTC),
        )
    }

    @Test fun `la ficha lleva los datos que pide Enable Banking y una firma valida`() {
        val (cabecera, cuerpo, firma) = api().ficha().split(".")
        val b = Base64.getUrlDecoder()
        assertEquals("""{"typ":"JWT","alg":"RS256","kid":"aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee"}""", b.decode(cabecera).decodeToString())
        assertEquals("""{"iss":"enablebanking.com","aud":"api.enablebanking.com","iat":1798884000,"exp":1798887600}""", b.decode(cuerpo).decodeToString())
        assertTrue(Signature.getInstance("SHA256withRSA").run { initVerify(par.public); update("$cabecera.$cuerpo".toByteArray()); verify(b.decode(firma)) })
    }

    @Test fun `lista los bancos por nombre`() {
        val bancos = api(200 to """{"aspsps":[{"name":"MyInvestor","country":"ES","maximum_consent_validity":15552000},
            {"name":"Banco de Sabadell","country":"ES","maximum_consent_validity":7776000,"required_psu_headers":[],"beta":false}]}""").bancos()
        assertEquals(listOf("Banco de Sabadell", "MyInvestor"), bancos.map { it.nombre })
        assertEquals(7776000, bancos[0].segundosMaximos)
        assertEquals("https://api.enablebanking.com/aspsps?country=ES&psu_type=personal", pedidas.single().url)
        assertTrue(pedidas.single().cabeceras.getValue("Authorization").startsWith("Bearer ey"))
    }

    @Test fun `pide el permiso mas largo que admite el banco sin pasarse`() {
        val a = api(200 to """{"url":"https://tilisy.enablebanking.com/ais/start?sessionid=1","authorization_id":"x","psu_id_hash":"y"}""")
            .autorizar(Banco("Banco de Sabadell", "ES", 7776000), "estado1", "https://ejemplo.es/vuelta/")
        assertEquals("https://tilisy.enablebanking.com/ais/start?sessionid=1", a.url)
        assertEquals(
            """{"access":{"valid_until":"2027-04-02T09:50:00+00:00"},"aspsp":{"name":"Banco de Sabadell","country":"ES"},"state":"estado1","redirect_url":"https://ejemplo.es/vuelta/","psu_type":"personal","language":"es"}""",
            pedidas.single().cuerpo,
        )
        assertEquals("POST", pedidas.single().metodo)
    }

    @Test fun `no abre una direccion que no sea segura`() {
        assertFailsWith<ErrorBanco> { api(200 to """{"url":"http://malo.example"}""").autorizar(Banco("B", "ES", null), "e", "https://v/") }
    }

    @Test fun `crea el permiso y guarda solo el final del IBAN`() {
        val s = api(200 to """{"session_id":"s1","accounts":[{"account_id":{"iban":"ES9100810000000000001234"},"uid":"u1","identification_hash":"h1",
            "name":"CUENTA ONLINE","currency":"EUR","cash_account_type":"CACC"}],"aspsp":{"name":"Banco de Sabadell","country":"ES"},"psu_type":"personal",
            "access":{"valid_until":"2027-04-02T09:50:00.000000+00:00"}}""").crearSesion("c0")
        assertEquals("""{"code":"c0"}""", pedidas.single().cuerpo)
        assertEquals(CuentaBanco("u1", "h1", "1234", "CUENTA ONLINE", "EUR"), s.cuentas.single())
        assertEquals(Instant.parse("2027-04-02T09:50:00Z"), s.caduca)
    }

    @Test fun `avisa si la cuenta no estaba vinculada`() {
        val e = assertFailsWith<ErrorBanco> { api(200 to """{"session_id":"s1","accounts":[],"access":{"valid_until":"2027-04-02T09:50:00Z"}}""").crearSesion("c") }
        assertEquals(TipoError.SIN_CUENTAS, e.tipo)
    }

    @Test fun `lee todas las paginas aunque una venga vacia y guarda cada respuesta antes`() {
        val originales = mutableListOf<String>()
        val m = api(
            200 to """{"transactions":[${compra("12.30", "DBIT")}],"continuation_key":"k/1"}""",
            200 to """{"transactions":[],"continuation_key":"k2"}""",
            200 to """{"transactions":[${compra("1500", "CRDT")}],"continuation_key":null}""",
        ).movimientos("u 1", LocalDate.parse("2026-12-25"), originales::add)
        assertEquals(listOf(-1230L, 150000L), m.map { it.centimos })
        assertEquals(3, originales.size)
        assertEquals(
            listOf("date_from=2026-12-25", "date_from=2026-12-25&continuation_key=k%2F1", "date_from=2026-12-25&continuation_key=k2"),
            pedidas.map { it.url.substringAfter("/accounts/u+1/transactions?") },
        )
    }

    @Test fun `la primera vez pide el historial mas largo`() {
        api(200 to """{"transactions":[]}""").movimientos("u", null)
        assertTrue(pedidas.single().url.endsWith("?strategy=longest"))
    }

    @Test fun `una clave de pagina repetida no deja la app dando vueltas`() {
        val pagina = """{"transactions":[],"continuation_key":"k"}"""
        api(200 to pagina, 200 to pagina).movimientos("u", null)
        assertEquals(2, pedidas.size)
    }

    @Test fun `interpreta un movimiento completo`() {
        val m = api(200 to """{"transactions":[{"entry_reference":null,"merchant_category_code":"5541","transaction_amount":{"currency":"EUR","amount":"-50.05"},
            "creditor":{"name":"REPSOL"},"bank_transaction_code":{"description":"Compra","code":"PMNT","sub_code":null},"credit_debit_indicator":"DBIT","status":"PDNG",
            "booking_date":"2027-01-02","value_date":"2027-01-02","transaction_date":"2026-12-31","balance_after_transaction":{"currency":"EUR","amount":"100.1"},
            "remittance_information":["COMPRA TARJ. ","  REPSOL   CENTRO"]}]}""").movimientos("u", null).single()
        assertEquals(-5005, m.centimos)
        assertEquals(Estado.PENDIENTE, m.estado)
        assertEquals("COMPRA TARJ. REPSOL CENTRO", m.concepto)
        assertEquals(LocalDate.parse("2026-12-31"), m.fecha)
        assertEquals("REPSOL", m.contraparte)
        assertEquals("Compra · PMNT", m.codigoBanco)
        assertEquals(10010, m.saldoDespues)
        assertEquals("transaction_amount.amount" to "-50.05", EnableBanking.campos(m.original).first { it.first.endsWith(".amount") })
    }

    @Test fun `un movimiento casi vacio no rompe nada`() {
        val m = api(200 to """{"transactions":[{"transaction_amount":{"amount":"3","currency":"EUR"},"credit_debit_indicator":"DBIT","status":"NUEVO"}]}""").movimientos("u", null).single()
        assertEquals(-300, m.centimos); assertNull(m.fecha); assertEquals("", m.concepto); assertEquals(Estado.OTRO, m.estado)
    }

    @Test fun `elige el saldo contable`() {
        val s = api(200 to """{"balances":[{"name":"d","balance_type":"ITAV","balance_amount":{"amount":"90","currency":"EUR"}},
            {"name":"c","balance_type":"CLBD","balance_amount":{"amount":"100.55","currency":"EUR"}}]}""").saldo("u")
        assertEquals(Saldo(10055, "EUR", "CLBD"), s)
    }

    @Test fun `traduce los errores`() {
        fun tipo(http: Int, cuerpo: String) = EnableBanking.error(Respuesta(http, cuerpo)).tipo
        assertEquals(TipoError.LIMITE, tipo(429, """{"code":429,"message":"x","error":"ASPSP_RATE_LIMIT_EXCEEDED"}"""))
        assertEquals(TipoError.PERMISO_CADUCADO, tipo(401, """{"code":401,"message":"x","error":"EXPIRED_SESSION"}"""))
        assertEquals(TipoError.CLAVE, tipo(401, """{"code":401,"message":"Authorization header is not provided"}"""))
        assertEquals(TipoError.DIRECCION_VUELTA, tipo(422, """{"code":422,"message":"x","error":"REDIRECT_URI_NOT_ALLOWED"}"""))
        assertEquals(TipoError.CODIGO, tipo(422, """{"message":"x","error":"EXPIRED_AUTHORIZATION_CODE"}"""))
        assertEquals(TipoError.BANCO, tipo(502, "<html>"))
        assertEquals(TipoError.BANCO, tipo(400, """{"message":"x","error":"ASPSP_ERROR"}"""))
        assertEquals(TipoError.DESCONOCIDO, tipo(422, """{"message":"x","error":"PSU_HEADER_NOT_PROVIDED"}"""))
    }

    @Test fun `sin conexion lo dice`() {
        val sinRed = EnableBanking({ throw IOException("no") }, Credencial("a") { it })
        assertEquals(TipoError.SIN_RED, assertFailsWith<ErrorBanco> { sinRed.bancos() }.tipo)
    }

    @Test fun `habla HTTP de verdad, con cuerpo, cabeceras y errores`() {
        val servidor = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var metodo = ""; var cuerpo = ""; var ficha = ""
        servidor.createContext("/bien") { x ->
            metodo = x.requestMethod; cuerpo = x.requestBody.readBytes().decodeToString(); ficha = x.requestHeaders.getFirst("Authorization")
            "ñ".toByteArray().let { x.sendResponseHeaders(200, it.size.toLong()); x.responseBody.write(it) }; x.close()
        }
        servidor.createContext("/mal") { x -> x.sendResponseHeaders(429, 2); x.responseBody.write("{}".toByteArray()); x.close() }
        servidor.start()
        try {
            val base = "http://127.0.0.1:${servidor.address.port}"
            val t = TransporteHttp()
            assertEquals(Respuesta(200, "ñ"), t.pedir(Peticion("POST", "$base/bien", mapOf("Authorization" to "Bearer z"), "{\"á\":1}")))
            assertContentEquals(arrayOf("POST", "{\"á\":1}", "Bearer z"), arrayOf(metodo, cuerpo, ficha))
            t.pedir(Peticion("DELETE", "$base/bien", mapOf("Authorization" to "Bearer z"))); assertEquals("DELETE", metodo)
            assertEquals(429, t.pedir(Peticion("GET", "$base/mal")).codigo)
        } finally { servidor.stop(0) }
        assertFailsWith<IOException> { TransporteHttp().pedir(Peticion("GET", "http://127.0.0.1:${servidor.address.port}/bien")) }
    }

    @Test fun `no hay ninguna funcion de pago`() {
        assertFalse(EnableBanking::class.java.declaredMethods.any { it.name.contains("pag", true) || it.name.contains("pay", true) })
    }

    private fun compra(importe: String, sentido: String) =
        """{"transaction_amount":{"currency":"EUR","amount":"$importe"},"credit_debit_indicator":"$sentido","status":"BOOK","booking_date":"2026-12-30"}"""
}
