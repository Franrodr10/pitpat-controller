package io.github.franrodr10.lector

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri

/** Los avisos guardados, tal cual llegaron. Aquí no se interpreta nada: eso lo hace Gastos, que se actualiza sin cable. */
class Almacen private constructor(private val contexto: Context) : SQLiteOpenHelper(contexto, "avisos.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE aviso (id INTEGER PRIMARY KEY AUTOINCREMENT, clave TEXT NOT NULL, app TEXT NOT NULL, momento INTEGER NOT NULL, titulo TEXT NOT NULL, texto TEXT NOT NULL, tapado INTEGER NOT NULL, UNIQUE (clave, momento))")
    }

    override fun onUpgrade(db: SQLiteDatabase, antes: Int, ahora: Int) = Unit

    fun guardar(clave: String, app: String, momento: Long, titulo: String, texto: String, tapado: Boolean) {
        val db = writableDatabase
        // La app vuelve a poner el mismo aviso al momento, por ejemplo para quitarle el sonido.
        val repetido = db.rawQuery(
            "SELECT 1 FROM aviso WHERE clave = ? AND titulo = ? AND texto = ? AND ABS(momento - ?) < 60000 LIMIT 1", arrayOf(clave, titulo, texto, momento.toString()),
        ).use { it.moveToFirst() }
        if (repetido) return
        val fila = ContentValues().apply { put("clave", clave); put("app", app); put("momento", momento); put("titulo", titulo); put("texto", texto); put("tapado", if (tapado) 1 else 0) }
        if (db.insertWithOnConflict("aviso", null, fila, SQLiteDatabase.CONFLICT_IGNORE) < 0) return
        db.delete("aviso", "momento < ?", arrayOf((System.currentTimeMillis() - UN_ANO_Y_PICO).toString()))
        contexto.contentResolver.notifyChange(AVISOS, null)
        contexto.sendBroadcast(Intent(NUEVO).setPackage(GASTOS), PERMISO)
    }

    fun avisos(desde: Long): Cursor = readableDatabase.rawQuery("SELECT id, app, momento, titulo, texto, tapado FROM aviso WHERE id > ? ORDER BY id LIMIT 2000", arrayOf(desde.toString()))

    fun cuantos(donde: String): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM aviso WHERE $donde", null).use { it.moveToFirst(); it.getInt(0) }
    fun ultimo(): Long? = readableDatabase.rawQuery("SELECT MAX(momento) FROM aviso", null).use { it.moveToFirst(); if (it.isNull(0)) null else it.getLong(0) }

    /** El último número dado. Si baja, es que el lector se ha reinstalado. */
    fun maximo(): Long = readableDatabase.rawQuery("SELECT MAX(id) FROM aviso", null).use { it.moveToFirst(); it.getLong(0) }

    private val cuenta = contexto.getSharedPreferences("cuenta", Context.MODE_PRIVATE)
    val descartados get() = cuenta.getInt("codigos", 0)
    fun descartado() = cuenta.edit().putInt("codigos", descartados + 1).apply()

    fun borrar() { writableDatabase.delete("aviso", null, null); cuenta.edit().clear().apply(); contexto.contentResolver.notifyChange(AVISOS, null) }

    companion object {
        const val PERMISO = "io.github.franrodr10.permiso.LEER_AVISOS"
        const val NUEVO = "io.github.franrodr10.lector.NUEVO"
        const val GASTOS = "io.github.franrodr10.gastos"
        val AVISOS: Uri = Uri.parse("content://io.github.franrodr10.lector/avisos")
        private const val UN_ANO_Y_PICO = 400L * 24 * 3600 * 1000

        @Volatile private var unico: Almacen? = null
        fun de(contexto: Context): Almacen = unico ?: synchronized(this) { unico ?: Almacen(contexto.applicationContext).also { unico = it } }
    }
}
