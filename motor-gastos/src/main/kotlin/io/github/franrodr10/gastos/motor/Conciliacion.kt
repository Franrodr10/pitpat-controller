package io.github.franrodr10.gastos.motor

import java.security.MessageDigest
import java.text.Normalizer
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Un movimiento que ya estaba en el móvil. */
data class Guardado(val id: String, val movimiento: MovimientoBanco)

data class Cambios(
    val nuevos: List<MovimientoBanco>,
    /** Los que ya estaban, con lo que dice ahora el banco. */
    val actualizados: Map<String, MovimientoBanco>,
    /** Estaban y el banco ya no los manda: una retención anulada, por ejemplo. Se marcan, no se borran. */
    val desaparecidos: List<String>,
)

/**
 * Cruza lo que acaba de mandar el banco con lo guardado del mismo periodo. Sabadell no pone identificador a sus movimientos
 * y un pago pendiente puede cambiar de fecha y de texto al confirmarse, así que se empareja de lo más seguro a lo menos.
 * Cada movimiento se empareja una sola vez: dos cafés iguales el mismo día siguen siendo dos.
 */
object Conciliacion {
    const val DIAS_DE_MARGEN = 8L

    /**
     * [guardados] debe incluir también los algo anteriores a [desde]: el banco filtra por la fecha del apunte, y una compra del
     * viernes puede llegar apuntada el lunes. Solo se dan por desaparecidos los que caen enteros dentro del periodo leído.
     */
    fun cruzar(guardados: List<Guardado>, recibidos: List<MovimientoBanco>, desde: LocalDate? = null): Cambios {
        val quedan = guardados.toMutableList()
        val faltan = recibidos.toMutableList()
        val actualizados = LinkedHashMap<String, MovimientoBanco>()

        fun emparejar(vale: (MovimientoBanco, MovimientoBanco) -> Boolean) {
            val parejas = quedan.flatMap { g -> faltan.filter { vale(g.movimiento, it) }.map { g to it } }
                .sortedBy { (g, r) -> distancia(g.movimiento, r) }
            val usados = mutableSetOf<String>()
            val cogidos = mutableListOf<MovimientoBanco>()
            for ((g, r) in parejas) {
                if (g.id in usados || cogidos.any { it === r }) continue
                usados += g.id; cogidos += r; actualizados[g.id] = r
            }
            quedan.removeAll { it.id in usados }
            faltan.removeAll { f -> cogidos.any { it === f } }
        }

        emparejar { g, r -> mismoImporte(g, r) && g.referencia != null && g.referencia == r.referencia }
        emparejar { g, r -> mismoImporte(g, r) && g.fecha == r.fecha && normalizar(g.concepto) == normalizar(r.concepto) }
        emparejar { g, r -> mismoImporte(g, r) && distancia(g, r) <= DIAS_DE_MARGEN && normalizar(g.concepto) == normalizar(r.concepto) && g.estado.provisional }
        emparejar { g, r -> mismoImporte(g, r) && distancia(g, r) <= DIAS_DE_MARGEN && g.estado.provisional && !r.estado.provisional }

        return Cambios(faltan, actualizados, quedan.filter { g -> desde == null || g.movimiento.fechas.let { it.isNotEmpty() && it.all { f -> f >= desde } } }.map { it.id })
    }

    /** Desde cuándo volver a leer: la última fecha conocida menos ocho días. */
    fun desde(ultima: LocalDate?): LocalDate? = ultima?.minusDays(DIAS_DE_MARGEN)

    private fun mismoImporte(a: MovimientoBanco, b: MovimientoBanco) = a.centimos == b.centimos && a.moneda == b.moneda

    private fun distancia(a: MovimientoBanco, b: MovimientoBanco): Long {
        val x = a.fecha; val y = b.fecha
        return if (x == null || y == null) 0 else abs(ChronoUnit.DAYS.between(x, y))
    }
}

/** Mayúsculas, sin tildes y con espacios simples. */
fun normalizar(texto: String): String =
    Normalizer.normalize(texto, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").uppercase().replace(Regex("\\s+"), " ").trim()

internal fun huella(texto: String): String =
    MessageDigest.getInstance("SHA-256").digest(texto.toByteArray()).joinToString("") { "%02x".format(it) }

/**
 * Cuándo se puede volver a preguntar al banco. Los bancos como Sabadell admiten unas cuatro consultas al día por permiso,
 * y si se pasa el límite conviene esperar seis horas.
 */
object Cupo {
    const val POR_DIA = 4
    val ESPERA: Duration = Duration.ofHours(6)
    /** Dos lecturas automáticas al día: por la mañana y por la noche, más o menos. */
    val ENTRE_AUTOMATICAS: Duration = Duration.ofHours(11)
    /** Al abrir la app solo se actualiza si el dato es viejo. */
    val AL_ABRIR: Duration = Duration.ofHours(6)

    fun quedan(lecturas: List<Instant>, ahora: Instant): Int =
        (POR_DIA - lecturas.count { it > ahora.minus(Duration.ofDays(1)) }).coerceAtLeast(0)

    /** Cuándo vuelve a haber una lectura disponible; nulo si ya la hay. */
    fun proxima(lecturas: List<Instant>, esperaHasta: Instant?, ahora: Instant): Instant? {
        val porCupo = if (quedan(lecturas, ahora) > 0) null else
            lecturas.filter { it > ahora.minus(Duration.ofDays(1)) }.sorted().let { it[it.size - POR_DIA] }.plus(Duration.ofDays(1))
        return listOfNotNull(porCupo, esperaHasta?.takeIf { it > ahora }).maxOrNull()
    }
}
