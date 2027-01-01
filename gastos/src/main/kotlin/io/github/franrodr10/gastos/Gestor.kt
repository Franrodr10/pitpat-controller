package io.github.franrodr10.gastos

import android.os.Build
import androidx.room.withTransaction
import io.github.franrodr10.gastos.motor.Banco
import io.github.franrodr10.gastos.motor.Conciliacion
import io.github.franrodr10.gastos.motor.Credencial
import io.github.franrodr10.gastos.motor.Cupo
import io.github.franrodr10.gastos.motor.EnableBanking
import io.github.franrodr10.gastos.motor.ErrorBanco
import io.github.franrodr10.gastos.motor.FichaInforme
import io.github.franrodr10.gastos.motor.Guardado
import io.github.franrodr10.gastos.motor.Informe
import io.github.franrodr10.gastos.motor.MovimientoBanco
import io.github.franrodr10.gastos.motor.TipoError
import io.github.franrodr10.gastos.motor.Clave
import io.github.franrodr10.gastos.motor.Transporte
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Qué pasó al leer el banco. [error] es nulo si fue bien. */
data class Resultado(val nuevos: Int = 0, val error: ErrorBanco? = null, val proxima: Instant? = null, val leido: Boolean = false)

/** Lo que llega en la dirección de vuelta del banco. */
data class Vuelta(val codigo: String?, val estado: String?, val error: String?, val detalle: String?)

class Gestor(
    private val base: Base,
    private val ajustes: Ajustes,
    private val llavero: Llavero,
    private val transporte: Transporte,
    private val reloj: Clock = Clock.systemDefaultZone(),
) {
    val consultas = base.consultas()
    private val turno = Mutex()

    val hayClave: Boolean get() = ajustes.aplicacion != null && llavero.hayClave

    private fun api() = EnableBanking(transporte, Credencial(ajustes.aplicacion ?: throw ErrorBanco(TipoError.CLAVE, detalle = "Falta la clave"), llavero::firmar), reloj)
    private fun hoy(): LocalDate = LocalDate.now(reloj)

    /** Guarda la clave del archivo de Enable Banking. Lanza [IllegalArgumentException] con un texto para Fran si no vale. */
    suspend fun importarClave(nombreArchivo: String?, texto: String) = enSegundoPlano {
        val aplicacion = requireNotNull(Clave.identificador(nombreArchivo)) {
            "El nombre del archivo no es el que pone Enable Banking: letras y números separados por guiones, acabado en .pem. Si lo has renombrado, devuélvele su nombre."
        }
        llavero.guardar(texto)
        ajustes.aplicacion = aplicacion
    }

    suspend fun bancos(): List<Banco> = enSegundoPlano { api().bancos() }

    /** Devuelve la dirección en la que Fran autoriza la lectura en su banco. */
    suspend fun empezarConexion(banco: Banco): String = enSegundoPlano {
        val estado = UUID.randomUUID().toString()
        val autorizacion = api().autorizar(banco, estado, Enlaces.VUELTA)
        ajustes.enCurso = EnCurso(estado, banco.nombre, reloj.millis())
        autorizacion.url
    }

    /** Termina la conexión con lo que trae la vuelta del banco y lee por primera vez. */
    suspend fun completarConexion(vuelta: Vuelta): Resultado = enSegundoPlano {
        val enCurso = ajustes.enCurso ?: throw ErrorBanco(TipoError.CODIGO, detalle = "No había ninguna conexión en marcha")
        if (vuelta.estado != null && vuelta.estado != enCurso.estado) throw ErrorBanco(TipoError.CODIGO, detalle = "La respuesta no es de esta conexión")
        ajustes.enCurso = null
        if (vuelta.codigo.isNullOrBlank()) throw ErrorBanco(TipoError.CANCELADO, codigo = vuelta.error, detalle = vuelta.detalle)
        val sesion = api().crearSesion(vuelta.codigo)
        val nombre = sesion.banco.ifEmpty { enCurso.banco }
        val anteriores = consultas.conexiones().filter { it.banco == nombre }
        base.withTransaction {
            anteriores.forEach { consultas.borrarConexion(it.id) }
            consultas.guardar(Conexion(sesion.id, nombre, sesion.pais, reloj.millis(), sesion.caduca.toEpochMilli()))
            sesion.cuentas.forEach { c ->
                val previa = consultas.cuenta(c.huella)
                consultas.guardar(
                    previa?.copy(uid = c.uid, conexion = sesion.id, nombre = c.nombre ?: previa.nombre)
                        ?: Cuenta(c.huella, c.uid, sesion.id, nombre, c.final, c.nombre, moneda = c.moneda),
                )
            }
        }
        // El permiso anterior ya no hace falta. Si no se puede cerrar, caduca solo.
        anteriores.forEach { runCatching { api().cerrarSesion(it.id) } }
        sincronizar(automatica = false)
    }

    /** Lee el banco si queda cupo. Nunca lanza: lo que falle va en el resultado. */
    suspend fun sincronizar(automatica: Boolean): Resultado = enSegundoPlano {
        turno.withLock {
            var total = Resultado()
            for (conexion in consultas.conexiones()) {
                val r = leer(conexion, automatica)
                total = Resultado(total.nuevos + r.nuevos, total.error ?: r.error, listOfNotNull(total.proxima, r.proxima).minOrNull(), total.leido || r.leido)
            }
            total
        }
    }

    private suspend fun leer(conexion: Conexion, automatica: Boolean): Resultado {
        val ahora = reloj.instant()
        if (conexion.rechazada || conexion.caduca <= ahora.toEpochMilli()) return Resultado(error = ErrorBanco(TipoError.PERMISO_CADUCADO))
        proxima(conexion, ahora)?.let { return Resultado(proxima = it, error = ErrorBanco(TipoError.LIMITE)) }

        var nuevos = 0
        var error: ErrorBanco? = null
        for (cuenta in consultas.cuentas(conexion.id)) {
            try {
                nuevos += leer(cuenta)
            } catch (e: ErrorBanco) {
                nuevos += (e.cause as? LecturaParcial)?.nuevos ?: 0
                error = e
                break
            }
        }
        when (error?.tipo) {
            TipoError.LIMITE -> consultas.guardar(conexion.copy(esperaHasta = ahora.plus(Cupo.ESPERA).toEpochMilli()))
            TipoError.PERMISO_CADUCADO -> consultas.guardar(conexion.copy(rechazada = true))
            else -> if (conexion.esperaHasta != null) consultas.guardar(conexion.copy(esperaHasta = null))
        }
        consultas.anadir(
            Lectura(
                conexion = conexion.id, momento = ahora.toEpochMilli(), automatica = automatica, nuevos = nuevos, cuenta = error?.tipo != TipoError.SIN_RED,
                resultado = error?.let { listOfNotNull(it.tipo.name, it.http, it.codigo).joinToString(" ") } ?: "BIEN",
            ),
        )
        consultas.limpiarOriginales(ahora.minus(Duration.ofDays(90)).toEpochMilli())
        return Resultado(nuevos, error, error?.takeIf { it.tipo == TipoError.LIMITE }?.let { ahora.plus(Cupo.ESPERA) }, leido = error == null)
    }

    private class LecturaParcial(val nuevos: Int, causa: Throwable) : Exception(causa)

    private suspend fun leer(cuenta: Cuenta): Int {
        val hoy = hoy()
        val ultima = consultas.ultimaFecha(cuenta.huella, hoy.toString())?.let(LocalDate::parse)
        val desde = if (cuenta.leidaEntera) Conciliacion.desde(ultima) else null
        val paginas = mutableListOf<String>()
        val recibidos = try {
            try {
                api().movimientos(cuenta.uid, desde, paginas::add)
            } catch (e: ErrorBanco) {
                // Hay bancos que no aceptan "todo el historial": entonces, los 90 días que garantiza la norma europea.
                if (desde != null || e.tipo != TipoError.PERIODO) throw e
                paginas.clear()
                api().movimientos(cuenta.uid, hoy.minusDays(89), paginas::add)
            }
        } catch (e: ErrorBanco) {
            // Lo que llegó antes del corte se aprovecha, pero sin dar nada por retirado ni el historial por completo.
            guardarOriginales(cuenta, paginas)
            val nuevos = aplicar(cuenta, paginas.flatMap { runCatching { EnableBanking.interpretar(it) }.getOrDefault(emptyList()) }, null, completa = false)
            throw ErrorBanco(e.tipo, e.http, e.codigo, e.detalle, LecturaParcial(nuevos, e))
        }
        guardarOriginales(cuenta, paginas)
        val nuevos = aplicar(cuenta, recibidos, desde, completa = true)
        var leida = checkNotNull(consultas.cuenta(cuenta.huella)).copy(leidaEntera = true)
        // El saldo gasta otra consulta: con una al día basta, y si falla no estropea la lectura.
        if ((cuenta.saldoLeido ?: 0) < reloj.millis() - Duration.ofHours(20).toMillis()) {
            runCatching { api().saldo(cuenta.uid) }.getOrNull()?.let { leida = leida.copy(saldo = it.centimos, moneda = it.moneda, saldoLeido = reloj.millis()) }
        }
        consultas.guardar(leida)
        return nuevos
    }

    private suspend fun guardarOriginales(cuenta: Cuenta, paginas: List<String>) =
        paginas.forEach { consultas.anadir(Original(cuenta = cuenta.huella, recibido = reloj.millis(), texto = it)) }

    private suspend fun aplicar(cuenta: Cuenta, recibidos: List<MovimientoBanco>, desde: LocalDate?, completa: Boolean): Int = base.withTransaction {
        // Se miran también los 45 días anteriores: el banco filtra por la fecha del apunte y la compra puede ser de antes.
        val guardados = consultas.movimientos(cuenta.huella, desde?.minusDays(45)?.toString() ?: "").associateBy { it.id }
        val cambios = Conciliacion.cruzar(guardados.values.map { Guardado(it.id, it.comoBanco()) }, recibidos, desde)
        val ahora = reloj.millis()
        consultas.anadir(cambios.nuevos.map { fila(UUID.randomUUID().toString(), cuenta, it, ahora, ahora) })
        consultas.cambiar(cambios.actualizados.map { (id, m) -> fila(id, cuenta, m, guardados.getValue(id).primeraVez, ahora) })
        if (completa) consultas.cambiar(cambios.desaparecidos.map { guardados.getValue(it).copy(retirado = true) })
        cambios.nuevos.size
    }

    private fun fila(id: String, cuenta: Cuenta, m: MovimientoBanco, primeraVez: Long, ahora: Long) = Movimiento(
        id, cuenta.huella, m.centimos, m.moneda, m.estado.codigo, m.concepto, (m.fecha ?: hoy()).toString(), m.fechaOperacion?.toString(),
        m.fechaContable?.toString(), m.fechaValor?.toString(), m.contraparte, m.codigoComercio, m.codigoBanco, m.referencia, m.saldoDespues,
        m.original, primeraVez, ahora,
    )

    /** Cuándo se podrá volver a leer esta conexión; nulo si ya se puede. */
    suspend fun proxima(conexion: Conexion, ahora: Instant = reloj.instant()): Instant? =
        Cupo.proxima(gastadas(conexion), conexion.esperaHasta?.let(Instant::ofEpochMilli), ahora)

    suspend fun quedan(conexion: Conexion): Int = Cupo.quedan(gastadas(conexion), reloj.instant())

    private suspend fun gastadas(conexion: Conexion) = consultas.lecturas(conexion.id).filter { it.cuenta }.map { Instant.ofEpochMilli(it.momento) }

    /** Cuánto hace de la última lectura buena; nulo si no hay ninguna. */
    suspend fun antiguedad(): Duration? =
        consultas.lecturas().firstOrNull { it.resultado == "BIEN" }?.let { Duration.ofMillis(reloj.millis() - it.momento) }

    suspend fun alAbrir(): Resultado? {
        if (consultas.conexiones().isEmpty()) return null
        return if ((antiguedad() ?: Cupo.AL_ABRIR) >= Cupo.AL_ABRIR) sincronizar(automatica = true) else null
    }

    /** Días que le quedan a un permiso; cero o menos si ya no vale. */
    fun diasDePermiso(conexion: Conexion): Long =
        if (conexion.rechazada) 0 else Duration.ofMillis(conexion.caduca - reloj.millis()).let { if (it.isNegative) 0 else it.plusDays(1).minusMillis(1).toDays() }

    suspend fun desconectar(conexion: Conexion) = enSegundoPlano {
        try {
            api().cerrarSesion(conexion.id)
        } catch (e: ErrorBanco) {
            // Si el permiso ya no existe, no hay nada que cerrar. Sin red se avisa, para no dejarlo abierto sin que Fran lo sepa.
            if (e.tipo == TipoError.SIN_RED) throw e
        }
        consultas.borrarConexion(conexion.id)
    }

    /** Cierra los permisos y borra todo lo que hay en el móvil. */
    suspend fun borrarTodo() = enSegundoPlano {
        turno.withLock {
            consultas.conexiones().forEach { runCatching { api().cerrarSesion(it.id) } }
            base.clearAllTables()
            runCatching { llavero.borrar() }
            ajustes.borrar()
        }
    }

    suspend fun informe(conComercios: Boolean): String = enSegundoPlano {
        val conexiones = consultas.conexiones()
        val desdeCuando = conexiones.minOfOrNull { it.creada }
        val fichas = consultas.movimientos().map { m ->
            val visto = Instant.ofEpochMilli(m.primeraVez).atZone(reloj.zone).toLocalDate()
            // El retraso solo tiene sentido en lo que ocurrió con la app ya conectada.
            val dias = desdeCuando?.let { Instant.ofEpochMilli(it).atZone(reloj.zone).toLocalDate() }
                ?.takeIf { LocalDate.parse(m.fecha) >= it }?.let { ChronoUnit.DAYS.between(LocalDate.parse(m.fecha), visto) }
            FichaInforme(m.comoBanco(), dias, m.retirado)
        }
        val marcas = consultas.comprobaciones()
        val comprobaciones = buildList {
            val dias = marcas.filter { it.clave.startsWith("dia:") }
            if (dias.isNotEmpty()) add("Días que coinciden: ${dias.count { it.coincide }} de ${dias.size}")
            TipoPago.entries.forEach { t -> marcas.firstOrNull { it.clave == t.clave }?.let { add("${t.texto}: ${if (it.coincide) "llega" else "no llega"}") } }
            consultas.faltas().groupingBy { it.tipo }.eachCount().forEach { (tipo, n) -> add("Echa en falta: ${TipoPago.de(tipo)?.texto ?: tipo} ×$n") }
        }
        val lecturas = consultas.lecturas().map { "${if (it.automatica) "sola" else "a mano"}: ${it.resultado}, ${it.nuevos} nuevos" }
            .groupingBy { it }.eachCount().map { (texto, n) -> if (n > 1) "$n× $texto" else texto }
        Informe.escribir(
            BuildConfig.VERSION_NAME, "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} · ${conexiones.joinToString { it.banco }}",
            fichas, lecturas, comprobaciones, conComercios,
        )
    }

    private suspend fun <T> enSegundoPlano(bloque: suspend () -> T): T = withContext(Dispatchers.IO) { bloque() }
}

/** Lo que Fran comprueba durante la semana de prueba. */
enum class TipoPago(val texto: String) {
    GOOGLE_WALLET("Pago en tienda con Google Wallet"),
    ONLINE("Compra por internet con tarjeta"),
    BIZUM_ENVIADO("Bizum que envías"),
    BIZUM_RECIBIDO("Bizum que recibes"),
    RECIBO("Recibo domiciliado"),
    TRANSFERENCIA("Transferencia o traspaso"),
    COMISION("Comisión o intereses"),
    NOMINA("Nómina"),
    CAJERO("Dinero sacado del cajero");

    val clave get() = "tipo:$name"

    companion object { fun de(nombre: String) = entries.firstOrNull { it.name == nombre } }
}

/** Direcciones públicas. La de vuelta debe coincidir letra por letra con la registrada en Enable Banking. */
object Enlaces {
    private const val WEB = "https://franrodr10.github.io/pitpat-controller/gastos"
    const val VUELTA = "$WEB/vuelta/"
    const val PRIVACIDAD = "$WEB/privacidad/"
    const val CONDICIONES = "$WEB/condiciones/"
    const val PANEL = "https://enablebanking.com/cp/applications"
}
