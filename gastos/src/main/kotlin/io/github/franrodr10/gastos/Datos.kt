package io.github.franrodr10.gastos

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import io.github.franrodr10.gastos.motor.Estado
import io.github.franrodr10.gastos.motor.MovimientoBanco
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** Un permiso de lectura concedido en la web del banco. */
@Entity(tableName = "conexion")
data class Conexion(
    @PrimaryKey val id: String,
    val banco: String,
    val pais: String,
    val creada: Long,
    val caduca: Long,
    val esperaHasta: Long? = null,
    /** El banco ya no acepta el permiso, aunque no haya llegado su fecha. */
    val rechazada: Boolean = false,
)

@Entity(tableName = "cuenta")
data class Cuenta(
    /** Estable entre permisos; [uid] cambia en cada uno. */
    @PrimaryKey val huella: String,
    val uid: String,
    val conexion: String,
    val banco: String,
    val terminacion: String?,
    val nombre: String?,
    val saldo: Long? = null,
    val moneda: String? = null,
    val saldoLeido: Long? = null,
    /** Ya se bajó el historial completo; desde ahí basta con lo reciente. */
    val leidaEntera: Boolean = false,
)

@Entity(tableName = "movimiento", indices = [Index("cuenta", "fecha")])
data class Movimiento(
    @PrimaryKey val id: String,
    val cuenta: String,
    val centimos: Long,
    val moneda: String,
    val estado: String,
    val concepto: String,
    val fecha: String,
    val fechaOperacion: String?,
    val fechaContable: String?,
    val fechaValor: String?,
    val contraparte: String?,
    val codigoComercio: String?,
    val codigoBanco: String?,
    val referencia: String?,
    val saldoDespues: Long?,
    val original: String,
    val primeraVez: Long,
    val ultimaVez: Long,
    val retirado: Boolean = false,
) {
    val cuentaEnTotales: Boolean get() = !retirado && Estado.de(estado).cuenta

    fun comoBanco() = MovimientoBanco(
        centimos, moneda, Estado.de(estado), concepto, fechaOperacion?.let(LocalDate::parse), fechaContable?.let(LocalDate::parse),
        fechaValor?.let(LocalDate::parse), contraparte, codigoComercio, codigoBanco, referencia, saldoDespues, original,
    )
}

/** Cada respuesta del banco, tal cual, para poder recalcular sin volver a preguntar. */
@Entity(tableName = "original")
data class Original(@PrimaryKey(autoGenerate = true) val id: Long = 0, val cuenta: String, val recibido: Long, val texto: String)

@Entity(tableName = "lectura", indices = [Index("conexion", "momento")])
data class Lectura(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conexion: String,
    val momento: Long,
    val automatica: Boolean,
    /** "BIEN" o el error, sin datos personales. */
    val resultado: String,
    val nuevos: Int = 0,
    /** Falso si no se llegó a preguntar al banco, y por tanto no gasta lectura. */
    val cuenta: Boolean = true,
)

/** Lo que Fran marca al comparar con la app del banco: "dia:2027-01-02" o "tipo:BIZUM_ENVIADO". */
@Entity(tableName = "comprobacion")
data class Comprobacion(@PrimaryKey val clave: String, val coincide: Boolean)

@Entity(tableName = "falta")
data class Falta(@PrimaryKey(autoGenerate = true) val id: Long = 0, val tipo: String, val fecha: String, val nota: String, val creada: Long)

@Dao
interface Consultas {
    @Query("SELECT * FROM conexion ORDER BY creada") fun verConexiones(): Flow<List<Conexion>>
    @Query("SELECT * FROM conexion ORDER BY creada") suspend fun conexiones(): List<Conexion>
    @Upsert suspend fun guardar(conexion: Conexion)
    @Query("DELETE FROM conexion WHERE id = :id") suspend fun borrarConexion(id: String)

    @Query("SELECT * FROM cuenta ORDER BY banco, huella") fun verCuentas(): Flow<List<Cuenta>>
    @Query("SELECT * FROM cuenta WHERE conexion = :conexion ORDER BY huella") suspend fun cuentas(conexion: String): List<Cuenta>
    @Query("SELECT * FROM cuenta WHERE huella = :huella") suspend fun cuenta(huella: String): Cuenta?
    @Upsert suspend fun guardar(cuenta: Cuenta)

    @Query("SELECT * FROM movimiento ORDER BY fecha DESC, primeraVez DESC, id") fun verMovimientos(): Flow<List<Movimiento>>
    @Query("SELECT * FROM movimiento ORDER BY fecha DESC, primeraVez DESC, id") suspend fun movimientos(): List<Movimiento>
    @Query("SELECT * FROM movimiento WHERE cuenta = :cuenta AND fecha >= :desde AND NOT retirado") suspend fun movimientos(cuenta: String, desde: String): List<Movimiento>
    @Query("SELECT MAX(fecha) FROM movimiento WHERE cuenta = :cuenta AND fecha <= :hoy") suspend fun ultimaFecha(cuenta: String, hoy: String): String?
    @Insert suspend fun anadir(movimientos: List<Movimiento>)
    @Update suspend fun cambiar(movimientos: List<Movimiento>)

    @Insert suspend fun anadir(original: Original)
    @Query("DELETE FROM original WHERE recibido < :antes") suspend fun limpiarOriginales(antes: Long)

    @Insert suspend fun anadir(lectura: Lectura)
    @Query("SELECT * FROM lectura ORDER BY momento DESC LIMIT 60") fun verLecturas(): Flow<List<Lectura>>
    @Query("SELECT * FROM lectura WHERE conexion = :conexion ORDER BY momento DESC LIMIT 60") suspend fun lecturas(conexion: String): List<Lectura>
    @Query("SELECT * FROM lectura ORDER BY momento DESC LIMIT 30") suspend fun lecturas(): List<Lectura>

    @Query("SELECT * FROM comprobacion") fun verComprobaciones(): Flow<List<Comprobacion>>
    @Query("SELECT * FROM comprobacion") suspend fun comprobaciones(): List<Comprobacion>
    @Upsert suspend fun guardar(comprobacion: Comprobacion)
    @Query("DELETE FROM comprobacion WHERE clave = :clave") suspend fun borrarComprobacion(clave: String)
    @Query("SELECT * FROM falta ORDER BY creada DESC") fun verFaltas(): Flow<List<Falta>>
    @Query("SELECT * FROM falta ORDER BY creada DESC") suspend fun faltas(): List<Falta>
    @Insert suspend fun anadir(falta: Falta)
    @Query("DELETE FROM falta WHERE id = :id") suspend fun borrarFalta(id: Long)
}

@Database(
    entities = [Conexion::class, Cuenta::class, Movimiento::class, Original::class, Lectura::class, Comprobacion::class, Falta::class],
    version = 1,
)
abstract class Base : RoomDatabase() {
    abstract fun consultas(): Consultas

    companion object {
        fun abrir(contexto: Context): Base = Room.databaseBuilder(contexto, Base::class.java, "gastos.db").build()
    }
}
