package io.github.franrodr10.gastos

import androidx.room.withTransaction
import io.github.franrodr10.gastos.motor.Avisos
import io.github.franrodr10.gastos.motor.Conciliacion
import io.github.franrodr10.gastos.motor.Cruce
import io.github.franrodr10.gastos.motor.Extracto
import io.github.franrodr10.gastos.motor.FichaAviso
import io.github.franrodr10.gastos.motor.Informe
import io.github.franrodr10.gastos.motor.Lectura
import io.github.franrodr10.gastos.motor.Linea
import io.github.franrodr10.gastos.motor.Origen
import io.github.franrodr10.gastos.motor.Tipo
import io.github.franrodr10.gastos.motor.dia
import io.github.franrodr10.gastos.motor.normalizar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/** Un listado leído y comparado, a la espera de que Fran diga que sí. */
data class Previsto(
    val extracto: Extracto,
    val nuevos: Int, val confirmados: Int, val repetidos: Int, val sinBanco: Int,
    /** El listado no enlaza con el anterior: entre medias faltan días. */
    val hueco: Pair<LocalDate, LocalDate>?,
)

class Gestor(private val base: Base, private val lector: Lector, private val reloj: () -> Clock) {
    private val consultas = base.consultas()
    private val turno = Mutex()

    private suspend fun <T> cambiar(bloque: suspend () -> T): T = withContext(Dispatchers.IO) { turno.withLock { base.withTransaction { bloque() } } }

    /** Recoge del lector lo que haya llegado y lo convierte en movimientos. */
    suspend fun sincronizar() {
        val estado = withContext(Dispatchers.IO) { lector.estado() }
        if (estado.salud == Salud.NO_INSTALADO) return
        while (true) {
            val visto = consultas.ajuste(VISTO)?.toLongOrNull() ?: 0
            // Si el lector se ha reinstalado, empieza a numerar otra vez. Lo que ya se tenía no se repite: la fila es la misma.
            val desde = if (estado.maximo < visto) 0 else visto
            val llegan = withContext(Dispatchers.IO) { lector.avisos(desde) }
            if (llegan.isEmpty()) return
            recibir(llegan.map { it.second }, llegan.maxOf { it.first })
        }
    }

    suspend fun recibir(avisos: List<FilaAviso>, hasta: Long? = null) = cambiar {
        avisos.sortedBy { it.momento }.forEach { a ->
            val id = consultas.anadir(a)
            if (id > 0) colocar(a.copy(id = id))
        }
        if (hasta != null) consultas.guardar(FilaAjuste(VISTO, "$hasta"))
    }

    private suspend fun colocar(a: FilaAviso) {
        if (a.tapado) return
        val aviso = a.motor()
        val pago = Avisos.leer(aviso) as? Lectura.Pago ?: return
        val junto = Conciliacion.aviso(pago, aviso, consultas.movimientos().map { it.motor() })
        val id = if (junto != null) consultas.movimiento(junto)!!.let { m ->
            // El comercio de Google Wallet viene limpio; el del banco a veces falta.
            val mejor = if (aviso.origen == Origen.WALLET || m.concepto == Tipo.valueOf(m.tipo).texto) pago.comercio else m.concepto
            consultas.guardar(m.copy(momento = m.momento ?: a.momento, origenes = (m.origenes.split(",") + aviso.origen.name).filter { it.isNotEmpty() }.distinct().joinToString(","), concepto = mejor))
            junto
        } else consultas.anadir(FilaMovimiento(0, pago.centimos, pago.moneda, aviso.momento.dia().toString(), pago.comercio, pago.tipo.name, a.momento, aviso.origen.name))
        consultas.guardar(a.copy(movimiento = id))
    }

    /** Lee el archivo y dice qué pasaría al guardarlo. No cambia nada. */
    suspend fun preparar(datos: ByteArray): Previsto = withContext(Dispatchers.IO) {
        val extracto = Extracto.leer(datos)
        val guardados = consultas.movimientos()
        val (c, hueco) = cruzar(extracto, guardados)
        Previsto(extracto, c.nuevos.size, c.confirmados.size - c.repetidos.size, c.repetidos.size, c.sinBanco.size, hueco)
    }

    private suspend fun cruzar(e: Extracto, guardados: List<FilaMovimiento>): Pair<Cruce, Pair<LocalDate, LocalDate>?> {
        val m = guardados.map { it.motor() }
        val solo = Conciliacion.listado(e.lineas, m)
        val hueco = hueco(e, solo, guardados)
        if (hueco != null) return solo to hueco
        // Hacia atrás mientras cada listado enlace con el anterior.
        var cubierto: LocalDate? = null
        for (l in consultas.listados()) { cubierto = listOfNotNull(cubierto, LocalDate.parse(l.desde)).min(); if (!l.enlaza) break }
        return Conciliacion.listado(e.lineas, m, cubierto) to null
    }

    private fun hueco(e: Extracto, c: Cruce, guardados: List<FilaMovimiento>): Pair<LocalDate, LocalDate>? {
        if (c.repetidos.isNotEmpty()) return null
        val anterior = guardados.filter { it.confirmado && LocalDate.parse(it.bancoFecha) <= e.desde }.maxWithOrNull(compareBy({ it.bancoFecha }, { it.bancoOrden })) ?: return null
        val primera = e.lineas.first()
        if (anterior.bancoSaldo != null && primera.saldo?.minus(primera.centimos) == anterior.bancoSaldo) return null
        return LocalDate.parse(anterior.bancoFecha) to e.desde
    }

    suspend fun guardar(p: Previsto) = cambiar {
        // Se vuelve a comparar: puede haber llegado un aviso mientras Fran miraba el resumen.
        val guardados = consultas.movimientos().associateBy { it.id }
        val (c, hueco) = cruzar(p.extracto, guardados.values.toList())
        val ahora = Instant.now(reloj()).toEpochMilli()
        val orden = p.extracto.lineas.withIndex().associate { (i, l) -> System.identityHashCode(l) to ahora + i }
        fun lugar(l: Linea) = orden[System.identityHashCode(l)] ?: ahora
        c.confirmados.forEach { (id, l) -> consultas.guardar(guardados.getValue(id).con(l, lugar(l))) }
        c.nuevos.forEach { l ->
            consultas.anadir(FilaMovimiento(0, l.centimos, "EUR", l.fecha.toString(), Avisos.nombre(l.concepto).ifEmpty { "Sin texto del banco" }, Avisos.tipo(normalizar(l.concepto)).name).con(l, lugar(l)))
        }
        if (c.sinBanco.isNotEmpty()) consultas.sinBanco(c.sinBanco.toList())
        val e = p.extracto
        consultas.anadir(FilaListado(0, ahora, e.formato, e.desde.toString(), e.hasta.toString(), e.lineas.size, c.nuevos.size, c.confirmados.size - c.repetidos.size, c.repetidos.size, e.ilegibles.size, e.cuadra, hueco == null))
    }

    suspend fun informe(version: String, movil: String): String = withContext(Dispatchers.Default) {
        val movimientos = consultas.movimientos(); val porId = movimientos.associateBy { it.id }; val avisos = consultas.avisos(); val estado = lector.estado()
        Informe.escribir(
            version, movil,
            avisos.map { FichaAviso(it.motor(), if (it.tapado) Lectura.Tapado else Avisos.leer(it.motor()), porId[it.movimiento]?.confirmado == true) },
            movimientos.mapNotNull { it.linea }, Informe.cobertura(movimientos.map { it.motor() }, avisos.minOfOrNull { it.momento }?.let { Instant.ofEpochMilli(it).dia() }),
            consultas.listados().map { l -> "${l.formato}: ${l.lineas} líneas, ${l.nuevas} nuevas, ${l.confirmadas} confirmadas, ${l.repetidas} repetidas, ${l.ilegibles} sin leer, saldos ${when (l.cuadra) { true -> "cuadran"; false -> "no cuadran"; null -> "no vienen" }}" },
            "${estado.salud.name.lowercase()}${estado.version?.let { " $it" }.orEmpty()}",
        )
    }

    suspend fun borrarTodo() = withContext(Dispatchers.IO) { turno.withLock { base.clearAllTables(); lector.borrar() } }

    private companion object { const val VISTO = "visto" }
}
