package io.github.franrodr10.entrenos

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
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.franrodr10.entrenos.motor.Alimento
import io.github.franrodr10.entrenos.motor.Catalogo
import io.github.franrodr10.entrenos.motor.Diario
import io.github.franrodr10.entrenos.motor.Dolor
import io.github.franrodr10.entrenos.motor.Foco
import io.github.franrodr10.entrenos.motor.Grupo
import io.github.franrodr10.entrenos.motor.Hecha
import io.github.franrodr10.entrenos.motor.Momento
import io.github.franrodr10.entrenos.motor.PlanDieta
import io.github.franrodr10.entrenos.motor.Planificada
import io.github.franrodr10.entrenos.motor.Plato
import io.github.franrodr10.entrenos.motor.SesionTipo
import io.github.franrodr10.entrenos.motor.Tipo
import kotlinx.coroutines.flow.Flow
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** La semana tipo. Cada semana nueva se crea a partir de estas filas. */
@Entity(tableName = "plantilla")
data class FilaPlantilla(@PrimaryKey(autoGenerate = true) val id: Long = 0, val dia: Int, val hora: String, val tipo: String, val minutos: Int, val foco: String?) {
    fun sesion() = SesionTipo(DayOfWeek.of(dia), LocalTime.parse(hora), Tipo.valueOf(tipo), minutos, foco?.let(Foco::valueOf))
}

/** Semanas ya creadas. Las que Fran ha tocado no se rehacen al cambiar la semana tipo. */
@Entity(tableName = "semana")
data class FilaSemana(@PrimaryKey val lunes: String, val tocada: Boolean = false)

@Entity(tableName = "planificada", indices = [Index("fecha")])
data class FilaPlanificada(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val fecha: String, val hora: String, val tipo: String, val minutos: Int, val foco: String?,
    val suave: Boolean = false, val hecha: Boolean = false, val avisada: Boolean = false,
) {
    fun motor() = Planificada(id, LocalDate.parse(fecha), LocalTime.parse(hora), Tipo.valueOf(tipo), minutos, foco?.let(Foco::valueOf), suave, hecha)
}

@Entity(tableName = "hecha", indices = [Index("fecha")])
data class FilaHecha(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val planificada: Long?, val fecha: String, val hora: String?, val tipo: String, val minutos: Int,
    val intensidad: Int, val cansancio: Int, /** 1 mal, 2 normal, 3 bien */ val sensacion: Int, val nota: String = "",
) {
    fun motor() = Hecha(LocalDate.parse(fecha), Tipo.valueOf(tipo), minutos, intensidad, cansancio, hora?.let(LocalTime::parse))
}

@Entity(tableName = "dolor", indices = [Index("hecha")])
data class FilaDolor(@PrimaryKey(autoGenerate = true) val id: Long = 0, val hecha: Long, val fecha: String, val zona: String, val intensidad: Int) {
    fun motor() = Dolor(LocalDate.parse(fecha), zona, intensidad)
}

@Entity(tableName = "diario")
data class FilaDiario(@PrimaryKey val fecha: String, val peso: Double? = null, val sueno: Double? = null, val energia: Int? = null, val agujetas: Int? = null, val comida: String? = null) {
    fun motor() = Diario(LocalDate.parse(fecha), peso, sueno, energia, agujetas, comida == "A medias" || comida == "Libre")
    val vacio get() = peso == null && sueno == null && energia == null && agujetas == null && comida == null
}

/** El plan de comida vigente desde una fecha. Cada cambio aceptado añade una fila. */
@Entity(tableName = "dieta")
data class FilaDieta(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val desde: String, val gasto: Int, val proteina: Int, val grasa: Int,
    val carboEntreno: Int, val carboDescanso: Int, val kcalEntreno: Int, val kcalDescanso: Int,
) {
    fun motor() = PlanDieta(gasto, proteina, grasa, carboEntreno, carboDescanso, kcalEntreno, kcalDescanso)

    companion object {
        fun de(p: PlanDieta, desde: LocalDate) = FilaDieta(0, desde.toString(), p.gasto, p.proteinaGramos, p.grasa, p.carboEntreno, p.carboDescanso, p.kcalEntreno, p.kcalDescanso)
    }
}

/** Una cena fuera y los días en que se come una mano menos para compensarla. */
@Entity(tableName = "cena")
data class FilaCena(@PrimaryKey val fecha: String, val compensar: String) {
    val dias: List<LocalDate> get() = compensar.split(",").filter { it.isNotEmpty() }.map(LocalDate::parse)
}

@Entity(tableName = "propuesta")
data class FilaPropuesta(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val regla: String, val texto: String, val motivo: String, val cambio: String, val creada: String,
    /** Nula mientras está pendiente. */
    val respuesta: String? = null, val decidida: String? = null,
)

/** Los pasos de cada día, tal como los da Health Connect. El de hoy se va poniendo al día. [fuente] es la app que los contó. */
@Entity(tableName = "paso")
data class FilaPaso(@PrimaryKey val fecha: String, val pasos: Int, val fuente: String? = null)

/** Un alimento que ha añadido Fran, con los datos de la etiqueta por 100 g. [queda]: lo que pesan, cocinados, 100 g en crudo. */
@Entity(tableName = "alimento")
data class FilaAlimento(@PrimaryKey(autoGenerate = true) val id: Long = 0, val nombre: String, val grupo: String, val proteina: Double, val hidratos: Double, val grasa: Double, val queda: Int? = null) {
    val clave get() = "$MIO$id"
    fun motor(): Alimento? = Alimento.propio(clave, nombre, Grupo.valueOf(grupo), proteina, hidratos, grasa, queda)
}

/** Un plato de Fran. Los ingredientes van como «arroz:2,pollo:1.5», en porciones. */
@Entity(tableName = "plato")
data class FilaPlato(@PrimaryKey(autoGenerate = true) val id: Long = 0, val nombre: String, val momentos: String, val ingredientes: String, val nota: String = "") {
    val clave get() = "$MIO$id"
    fun motor(c: Catalogo) = Plato(clave, nombre, Catalogo.momentos(momentos), Catalogo.leerIngredientes(ingredientes, c::alimento), nota, propio = true)
}

@Entity(tableName = "favorito")
data class FilaFavorito(@PrimaryKey val plato: String)

/** Lo que toca en una comida de un día, ya con sus cantidades. [firma] dice para qué reparto se calculó. */
@Entity(tableName = "menu", primaryKeys = ["fecha", "momento"])
data class FilaMenu(val fecha: String, val momento: String, val plato: String, val nombre: String, val ingredientes: String, /** Lo ha elegido Fran. */ val elegido: Boolean, val firma: String) {
    fun motor(c: Catalogo): Plato { val m = Momento.valueOf(momento); return Plato(plato, nombre, setOf(m), Catalogo.leerIngredientes(ingredientes, c::alimento), c.plato(plato)?.nota.orEmpty(), plato.startsWith(MIO)) }
}

const val MIO = "mio-"

/** Meta, fase, umbrales y avisos. Van en la base para que entren en la copia. */
@Entity(tableName = "ajuste")
data class FilaAjuste(@PrimaryKey val clave: String, val valor: String)

@Dao
interface Consultas {
    @Query("SELECT * FROM plantilla ORDER BY dia, hora") fun verPlantilla(): Flow<List<FilaPlantilla>>
    @Query("SELECT * FROM plantilla ORDER BY dia, hora") suspend fun plantilla(): List<FilaPlantilla>
    @Upsert suspend fun guardar(fila: FilaPlantilla)
    @Query("DELETE FROM plantilla WHERE id = :id") suspend fun borrarPlantilla(id: Long)

    @Query("SELECT * FROM semana") suspend fun semanas(): List<FilaSemana>
    @Upsert suspend fun guardar(fila: FilaSemana)

    @Query("SELECT * FROM planificada ORDER BY fecha, hora") fun verPlanificadas(): Flow<List<FilaPlanificada>>
    @Query("SELECT * FROM planificada ORDER BY fecha, hora") suspend fun planificadas(): List<FilaPlanificada>
    @Query("SELECT * FROM planificada WHERE id = :id") suspend fun planificada(id: Long): FilaPlanificada?
    @Upsert suspend fun guardar(fila: FilaPlanificada)
    @Query("DELETE FROM planificada WHERE id = :id") suspend fun borrarPlanificada(id: Long)
    @Query("DELETE FROM planificada WHERE fecha >= :desde AND fecha < :hasta AND NOT hecha") suspend fun vaciar(desde: String, hasta: String)

    @Query("SELECT * FROM hecha ORDER BY fecha DESC, id DESC") fun verHechas(): Flow<List<FilaHecha>>
    @Query("SELECT * FROM hecha ORDER BY fecha DESC, id DESC") suspend fun hechas(): List<FilaHecha>
    @Insert suspend fun anadir(fila: FilaHecha): Long
    @Upsert suspend fun guardar(fila: FilaHecha)
    @Query("DELETE FROM hecha WHERE id = :id") suspend fun borrarHecha(id: Long)

    @Query("SELECT * FROM dolor ORDER BY fecha DESC") fun verDolores(): Flow<List<FilaDolor>>
    @Query("SELECT * FROM dolor ORDER BY fecha DESC") suspend fun dolores(): List<FilaDolor>
    @Insert suspend fun anadir(filas: List<FilaDolor>)
    @Query("DELETE FROM dolor WHERE hecha = :hecha") suspend fun borrarDolores(hecha: Long)

    @Query("SELECT * FROM diario ORDER BY fecha DESC") fun verDiarios(): Flow<List<FilaDiario>>
    @Query("SELECT * FROM diario ORDER BY fecha DESC") suspend fun diarios(): List<FilaDiario>
    @Query("SELECT * FROM diario WHERE fecha = :fecha") suspend fun diario(fecha: String): FilaDiario?
    @Upsert suspend fun guardar(fila: FilaDiario)
    @Query("DELETE FROM diario WHERE fecha = :fecha") suspend fun borrarDiario(fecha: String)

    @Query("SELECT * FROM dieta ORDER BY desde, id") fun verDietas(): Flow<List<FilaDieta>>
    @Query("SELECT * FROM dieta ORDER BY desde, id") suspend fun dietas(): List<FilaDieta>
    @Insert suspend fun anadir(fila: FilaDieta)
    @Query("DELETE FROM dieta WHERE desde > :hoy") suspend fun borrarDietasFuturas(hoy: String)

    @Query("SELECT * FROM cena ORDER BY fecha") fun verCenas(): Flow<List<FilaCena>>
    @Query("SELECT * FROM cena ORDER BY fecha") suspend fun cenas(): List<FilaCena>
    @Upsert suspend fun guardar(fila: FilaCena)
    @Query("DELETE FROM cena WHERE fecha = :fecha") suspend fun borrarCena(fecha: String)

    @Query("SELECT * FROM propuesta ORDER BY id DESC") fun verPropuestas(): Flow<List<FilaPropuesta>>
    @Query("SELECT * FROM propuesta ORDER BY id DESC") suspend fun propuestas(): List<FilaPropuesta>
    @Upsert suspend fun guardar(fila: FilaPropuesta)
    @Query("DELETE FROM propuesta WHERE id = :id") suspend fun borrarPropuesta(id: Long)

    @Query("SELECT * FROM paso ORDER BY fecha DESC") fun verPasos(): Flow<List<FilaPaso>>
    @Query("SELECT * FROM paso ORDER BY fecha DESC") suspend fun pasos(): List<FilaPaso>
    @Upsert suspend fun guardarPasos(filas: List<FilaPaso>)
    @Query("DELETE FROM paso") suspend fun borrarPasos()

    @Query("SELECT * FROM alimento ORDER BY nombre") fun verAlimentos(): Flow<List<FilaAlimento>>
    @Query("SELECT * FROM alimento ORDER BY nombre") suspend fun alimentos(): List<FilaAlimento>
    @Upsert suspend fun guardar(fila: FilaAlimento)
    @Query("DELETE FROM alimento WHERE id = :id") suspend fun borrarAlimento(id: Long)

    @Query("SELECT * FROM plato ORDER BY nombre") fun verPlatos(): Flow<List<FilaPlato>>
    @Query("SELECT * FROM plato ORDER BY nombre") suspend fun platos(): List<FilaPlato>
    @Upsert suspend fun guardar(fila: FilaPlato): Long
    @Query("DELETE FROM plato WHERE id = :id") suspend fun borrarPlato(id: Long)

    @Query("SELECT * FROM favorito") fun verFavoritos(): Flow<List<FilaFavorito>>
    @Query("SELECT * FROM favorito") suspend fun favoritos(): List<FilaFavorito>
    @Upsert suspend fun guardar(fila: FilaFavorito)
    @Query("DELETE FROM favorito WHERE plato = :plato") suspend fun borrarFavorito(plato: String)

    @Query("SELECT * FROM menu WHERE fecha >= :desde ORDER BY fecha") fun verMenus(desde: String): Flow<List<FilaMenu>>
    @Query("SELECT * FROM menu WHERE fecha >= :desde ORDER BY fecha") suspend fun menus(desde: String): List<FilaMenu>
    @Upsert suspend fun guardarMenu(filas: List<FilaMenu>)
    @Query("DELETE FROM menu WHERE fecha = :fecha") suspend fun borrarMenu(fecha: String)
    @Query("DELETE FROM menu WHERE fecha < :antes") suspend fun borrarMenusViejos(antes: String)

    @Query("SELECT * FROM ajuste") fun verAjustes(): Flow<List<FilaAjuste>>
    @Query("SELECT * FROM ajuste") suspend fun ajustes(): List<FilaAjuste>
    @Upsert suspend fun guardar(fila: FilaAjuste)
    @Query("DELETE FROM ajuste WHERE clave = :clave") suspend fun borrarAjuste(clave: String)
}

@Database(
    entities = [
        FilaPlantilla::class, FilaSemana::class, FilaPlanificada::class, FilaHecha::class, FilaDolor::class, FilaDiario::class,
        FilaDieta::class, FilaCena::class, FilaPropuesta::class, FilaAjuste::class, FilaPaso::class,
        FilaAlimento::class, FilaPlato::class, FilaFavorito::class, FilaMenu::class,
    ],
    version = 3,
)
abstract class Base : RoomDatabase() {
    abstract fun consultas(): Consultas

    companion object {
        /** Todo lo que entra en la copia de seguridad. */
        val TABLAS = listOf("plantilla", "semana", "planificada", "hecha", "dolor", "diario", "dieta", "cena", "propuesta", "ajuste", "paso", "alimento", "plato", "favorito", "menu")

        /** De la 1.0 a la 1.1: solo se añade la tabla de pasos. */
        private val DE_1_A_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("CREATE TABLE IF NOT EXISTS `paso` (`fecha` TEXT NOT NULL, `pasos` INTEGER NOT NULL, PRIMARY KEY(`fecha`))")
        }

        /** De la 1.1 a la 1.2: de dónde salen los pasos, los platos y el menú de cada día. */
        private val DE_2_A_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) = listOf(
                "ALTER TABLE `paso` ADD COLUMN `fuente` TEXT",
                "CREATE TABLE IF NOT EXISTS `alimento` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `nombre` TEXT NOT NULL, `grupo` TEXT NOT NULL, `proteina` REAL NOT NULL, `hidratos` REAL NOT NULL, `grasa` REAL NOT NULL, `queda` INTEGER)",
                "CREATE TABLE IF NOT EXISTS `plato` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `nombre` TEXT NOT NULL, `momentos` TEXT NOT NULL, `ingredientes` TEXT NOT NULL, `nota` TEXT NOT NULL)",
                "CREATE TABLE IF NOT EXISTS `favorito` (`plato` TEXT NOT NULL, PRIMARY KEY(`plato`))",
                "CREATE TABLE IF NOT EXISTS `menu` (`fecha` TEXT NOT NULL, `momento` TEXT NOT NULL, `plato` TEXT NOT NULL, `nombre` TEXT NOT NULL, `ingredientes` TEXT NOT NULL, `elegido` INTEGER NOT NULL, `firma` TEXT NOT NULL, PRIMARY KEY(`fecha`, `momento`))",
            ).forEach(db::execSQL)
        }

        fun abrir(contexto: Context, nombre: String = "entrenos.db"): Base = Room.databaseBuilder(contexto, Base::class.java, nombre).addMigrations(DE_1_A_2, DE_2_A_3).build()
    }
}
