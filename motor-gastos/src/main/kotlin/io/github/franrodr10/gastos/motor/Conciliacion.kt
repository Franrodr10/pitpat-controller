package io.github.franrodr10.gastos.motor

import java.time.Duration
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Qué ha encontrado el listado del banco. */
data class Cruce(
    /** Línea del banco para cada movimiento que ya estaba. */
    val confirmados: Map<Long, Linea>,
    /** De los anteriores, los que ya tenían esa misma línea de otro listado. */
    val repetidos: Set<Long>,
    val nuevos: List<Linea>,
    /** Avisos que el banco no tiene aunque el listado cubre sus días. No se borran: dejan de contar. */
    val sinBanco: Set<Long>,
)

/**
 * Junta lo que cuentan los avisos con el listado del banco sin duplicar. El listado manda: lo trae todo y con el importe final.
 * Cada movimiento se empareja una sola vez, así que dos cafés iguales el mismo día siguen siendo dos.
 */
object Conciliacion {
    /** El banco y Wallet avisan del mismo pago con minutos de diferencia como mucho. */
    private val MISMO_PAGO: Duration = Duration.ofMinutes(30)
    private val REPETIDO: Duration = Duration.ofSeconds(60)
    /** Lo que puede tardar el banco en apuntar una compra: la de un viernes puede salir el lunes o el martes. */
    const val DIAS_DE_MARGEN = 7L
    /** Hasta que no pasan estos días desde el aviso no se da por perdido. */
    const val DIAS_PARA_DUDAR = 5L

    /** El movimiento que ya contaba este mismo pago, o nulo si es nuevo. */
    fun aviso(pago: Lectura.Pago, aviso: Aviso, guardados: List<Movimiento>): Long? {
        val iguales = guardados.filter { it.centimos == pago.centimos && it.moneda == pago.moneda }
        val dia = aviso.momento.dia()
        // La misma app repite el mismo aviso al momento.
        iguales.firstOrNull { aviso.origen in it.origenes && entre(it, aviso) <= REPETIDO && normalizar(it.concepto) == normalizar(pago.comercio) }?.let { return it.id }
        // La otra app ya lo había contado.
        iguales.filter { it.momento != null && aviso.origen !in it.origenes && entre(it, aviso) <= MISMO_PAGO }.minByOrNull { entre(it, aviso) }?.let { return it.id }
        // El aviso llega después de importar el listado que ya lo traía.
        return iguales.filter { m -> m.momento == null && m.linea?.let { encaja(dia, pago.comercio, pago.tipo, it) } == true }.minByOrNull { lejania(dia, pago.comercio, it.linea!!) }?.id
    }

    /** [cubierto]: desde cuándo está cubierto sin huecos por los listados anteriores, si este enlaza con ellos. */
    fun listado(lineas: List<Linea>, guardados: List<Movimiento>, cubierto: LocalDate? = null): Cruce {
        val confirmados = LinkedHashMap<Long, Linea>()
        val repetidos = mutableSetOf<Long>()
        val faltan = lineas.toMutableList()

        // 1. Líneas que ya trajo otro listado. El saldo distingue dos movimientos iguales del mismo día.
        val conLinea = guardados.filter { it.linea != null }.toMutableList()
        fun repetidas(vale: (Linea, Linea) -> Boolean) {
            val sitio = faltan.iterator()
            while (sitio.hasNext()) {
                val l = sitio.next()
                val m = conLinea.firstOrNull { it.linea!!.centimos == l.centimos && vale(it.linea, l) } ?: continue
                conLinea -= m; confirmados[m.id] = l; repetidos += m.id; sitio.remove()
            }
        }
        fun mismoTexto(a: Linea, b: Linea) = normalizar(a.concepto) == normalizar(b.concepto)
        fun mismoSaldo(a: Linea, b: Linea) = a.saldo != null && a.saldo == b.saldo
        repetidas { a, b -> a.fecha == b.fecha && mismoSaldo(a, b) && mismoTexto(a, b) }
        repetidas { a, b -> a.fecha == b.fecha && mismoSaldo(a, b) }
        // El banco puede recolocar lo de un mismo día y cambiar los saldos intermedios, o corregir la fecha.
        repetidas { a, b -> a.fecha == b.fecha && mismoTexto(a, b) }
        repetidas { a, b -> a.valor != null && a.valor == b.valor && mismoTexto(a, b) && abs(ChronoUnit.DAYS.between(a.fecha, b.fecha)) <= 3 }

        // 2. Avisos que esperaban confirmación: primero los que además coinciden en el nombre, y siempre el más cercano.
        val avisos = guardados.filter { it.linea == null }.toMutableList()
        fun emparejar(parejas: List<Pair<Movimiento, Linea>>) = parejas.sortedBy { (m, l) -> lejania(m.fecha, m.concepto, l) }.forEach { (m, l) ->
            val i = faltan.indexOfFirst { it === l }
            if (m in avisos && i >= 0) { faltan.removeAt(i); avisos -= m; confirmados[m.id] = l }
        }
        emparejar(avisos.filter { it.moneda == "EUR" }.flatMap { m -> faltan.filter { it.centimos == m.centimos && encaja(m.fecha, m.concepto, m.tipo, it) }.map { m to it } })
        // En otra moneda el importe no puede coincidir: hace falta el nombre, el sentido y que haya una sola candidata.
        avisos.filter { it.moneda != "EUR" }.forEach { m ->
            faltan.filter { (it.centimos < 0) == (m.centimos < 0) && encaja(m.fecha, m.concepto, m.tipo, it) && parecidos(m.concepto, it.concepto) }.singleOrNull()?.let { emparejar(listOf(m to it)) }
        }

        val desde = listOfNotNull(lineas.minOfOrNull { it.fecha }, cubierto).minOrNull(); val hasta = lineas.maxOfOrNull { it.fecha }
        val sinBanco = if (desde == null || hasta == null) emptySet() else avisos.filter { it.fecha >= desde && it.fecha <= hasta.minusDays(DIAS_PARA_DUDAR) }.map { it.id }.toSet()
        return Cruce(confirmados, repetidos, faltan, sinBanco)
    }

    /** El banco apunta el mismo día o después. Antes, solo si además coincide el nombre o es un recibo, del que avisa más tarde. */
    private fun encaja(dia: LocalDate, comercio: String, tipo: Tipo, l: Linea): Boolean {
        val d = ChronoUnit.DAYS.between(dia, l.fecha)
        return d in 0..DIAS_DE_MARGEN || d == -1L && parecidos(comercio, l.concepto) || d in -3..-1 && tipo in DESPUES && Avisos.tipo(normalizar(l.concepto)) == tipo
    }

    private val DESPUES = setOf(Tipo.RECIBO, Tipo.NOMINA, Tipo.TRANSFERENCIA, Tipo.COMISION)

    private fun lejania(dia: LocalDate, comercio: String, l: Linea) = abs(ChronoUnit.DAYS.between(dia, l.fecha)) + if (parecidos(comercio, l.concepto)) 0 else 20

    private fun entre(m: Movimiento, a: Aviso): Duration = m.momento?.let { Duration.between(it, a.momento).abs() } ?: Duration.ofDays(9999)

    /** Comparten alguna palabra de verdad: «Decathlon» y «COMPRA TARJ. 5402XXXXXXXX1234 DECATHLON-MADRID». */
    internal fun parecidos(a: String, b: String): Boolean {
        val x = palabras(a); val y = palabras(b)
        return x.any { p -> y.any { q -> p == q || p.length >= 5 && q.length >= 5 && (p.startsWith(q) || q.startsWith(p)) } }
    }

    private val COMUNES = setOf("COMPRA", "TARJ", "TARJETA", "PAGO", "MOVIL", "RECIBO", "BIZUM", "TRANSFERENCIA", "ENVIADO", "RECIBIDO", "CONCEPTO", "FAVOR", "ESPANA", "MADRID", "SLU", "COM", "WWW", "DEL", "LAS", "LOS", "CON", "POR", "REF", "OTRO", "DEVOLUCION")
    private fun palabras(t: String) = Regex("[A-Z]{3,}").findAll(normalizar(t)).map { it.value }.filter { it !in COMUNES && it.any { c -> c != 'X' } }.toSet()
}
