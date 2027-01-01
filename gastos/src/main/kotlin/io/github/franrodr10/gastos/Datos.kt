package io.github.franrodr10.gastos

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import io.github.franrodr10.gastos.motor.Aviso
import io.github.franrodr10.gastos.motor.Linea
import io.github.franrodr10.gastos.motor.Movimiento
import io.github.franrodr10.gastos.motor.Origen
import io.github.franrodr10.gastos.motor.Tipo
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate

@Entity(tableName = "movimiento", indices = [Index("fecha")])
data class FilaMovimiento(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val centimos: Long, val moneda: String, val fecha: String, val concepto: String, val tipo: String,
    /** Cuándo llegó el primer aviso; nulo si solo está en el listado del banco. */
    val momento: Long? = null, val origenes: String = "",
    /** La línea del listado que lo confirma. */
    val bancoFecha: String? = null, val bancoConcepto: String? = null, val bancoCentimos: Long? = null, val bancoValor: String? = null,
    val bancoSaldo: Long? = null, val bancoReferencias: String = "", val bancoOrden: Long = 0,
    /** El listado cubre ese día y el banco no lo tiene. Se ve, pero no cuenta. */
    val sinBanco: Boolean = false,
) {
    val confirmado get() = bancoFecha != null
    val cuenta get() = !sinBanco && moneda == "EUR"
    val linea get() = bancoFecha?.let { Linea(LocalDate.parse(it), bancoConcepto.orEmpty(), bancoCentimos ?: centimos, bancoValor?.let(LocalDate::parse), bancoSaldo, bancoReferencias) }

    fun motor() = Movimiento(id, centimos, moneda, LocalDate.parse(fecha), concepto, Tipo.valueOf(tipo), momento?.let(Instant::ofEpochMilli), origenes.split(",").filter { it.isNotEmpty() }.map(Origen::valueOf).toSet(), linea)

    /** El importe final es el del banco. El nombre del aviso suele leerse mejor que el del listado, así que se conserva. */
    fun con(l: Linea, orden: Long) = copy(
        centimos = l.centimos, moneda = "EUR", bancoFecha = l.fecha.toString(), bancoConcepto = l.concepto, bancoCentimos = l.centimos,
        bancoValor = l.valor?.toString(), bancoSaldo = l.saldo, bancoReferencias = l.referencias, bancoOrden = orden, sinBanco = false,
    )
}

/** Cada aviso tal cual llegó, para poder entenderlo mejor en la siguiente versión. */
@Entity(tableName = "aviso", indices = [Index("app", "momento", "titulo", "texto", unique = true), Index("movimiento")])
data class FilaAviso(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val app: String, val momento: Long, val titulo: String, val texto: String, val tapado: Boolean = false, val movimiento: Long? = null,
) {
    fun motor() = Aviso(if (app == "SABADELL") Origen.BANCO else Origen.WALLET, Instant.ofEpochMilli(momento), titulo, texto)
}

@Entity(tableName = "listado")
data class FilaListado(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val momento: Long, val formato: String, val desde: String, val hasta: String,
    val lineas: Int, val nuevas: Int, val confirmadas: Int, val repetidas: Int, val ilegibles: Int, val cuadra: Boolean?,
    /** Empieza donde acababa el anterior, sin días sueltos en medio. */
    val enlaza: Boolean,
)

@Entity(tableName = "ajuste")
data class FilaAjuste(@PrimaryKey val clave: String, val valor: String)

@Dao
interface Consultas {
    @Query("SELECT * FROM movimiento ORDER BY fecha DESC, COALESCE(momento, 0) DESC, bancoOrden DESC, id DESC") fun verMovimientos(): Flow<List<FilaMovimiento>>
    @Query("SELECT * FROM movimiento ORDER BY fecha DESC, COALESCE(momento, 0) DESC, bancoOrden DESC, id DESC") suspend fun movimientos(): List<FilaMovimiento>
    @Query("SELECT * FROM movimiento WHERE id = :id") suspend fun movimiento(id: Long): FilaMovimiento?
    @Insert suspend fun anadir(fila: FilaMovimiento): Long
    @Upsert suspend fun guardar(fila: FilaMovimiento)
    @Query("UPDATE movimiento SET sinBanco = 1 WHERE id IN (:ids)") suspend fun sinBanco(ids: List<Long>)

    @Query("SELECT * FROM aviso ORDER BY momento DESC, id DESC") fun verAvisos(): Flow<List<FilaAviso>>
    @Query("SELECT * FROM aviso ORDER BY momento DESC, id DESC") suspend fun avisos(): List<FilaAviso>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun anadir(fila: FilaAviso): Long
    @Upsert suspend fun guardar(fila: FilaAviso)

    @Query("SELECT * FROM listado ORDER BY momento DESC") fun verListados(): Flow<List<FilaListado>>
    @Query("SELECT * FROM listado ORDER BY momento DESC") suspend fun listados(): List<FilaListado>
    @Insert suspend fun anadir(fila: FilaListado)

    @Query("SELECT valor FROM ajuste WHERE clave = :clave") suspend fun ajuste(clave: String): String?
    @Upsert suspend fun guardar(fila: FilaAjuste)
}

@Database(entities = [FilaMovimiento::class, FilaAviso::class, FilaListado::class, FilaAjuste::class], version = 1)
abstract class Base : RoomDatabase() {
    abstract fun consultas(): Consultas

    companion object {
        fun abrir(contexto: Context): Base = Room.databaseBuilder(contexto, Base::class.java, "movimientos.db").build()
    }
}
