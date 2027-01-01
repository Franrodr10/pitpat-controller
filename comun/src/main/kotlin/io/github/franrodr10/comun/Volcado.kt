package io.github.franrodr10.comun

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

/** Pasa las tablas de una base de datos a JSON y al revés, para la copia de seguridad. */
object Volcado {
    fun leer(base: SupportSQLiteDatabase, app: String, tablas: List<String>): String {
        val contenido = JSONObject()
        tablas.forEach { tabla ->
            val filas = JSONArray()
            base.query("SELECT * FROM `$tabla`").use { c ->
                while (c.moveToNext()) {
                    val fila = JSONObject()
                    for (i in 0 until c.columnCount) fila.put(c.getColumnName(i), when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                        Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                        Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                        else -> c.getString(i)
                    })
                    filas.put(fila)
                }
            }
            contenido.put(tabla, filas)
        }
        return JSONObject().put("app", app).put("version", base.version).put("tablas", contenido).toString()
    }

    /** Sustituye todo por la copia. Hay que llamarlo dentro de una transacción: si algo falla, no cambia nada. */
    fun escribir(base: SupportSQLiteDatabase, app: String, tablas: List<String>, texto: String) {
        val copia = JSONObject(texto)
        require(copia.optString("app") == app) { "Esta copia es de otra app." }
        require(copia.getInt("version") <= base.version) { "Esta copia es de una versión más nueva. Actualiza la app y vuelve a probar." }
        val contenido = copia.getJSONObject("tablas")
        tablas.forEach { tabla ->
            base.execSQL("DELETE FROM `$tabla`")
            val filas = contenido.optJSONArray(tabla) ?: return@forEach
            for (i in 0 until filas.length()) {
                val fila = filas.getJSONObject(i)
                val valores = ContentValues()
                fila.keys().forEach { campo ->
                    when (val v = fila.get(campo)) {
                        JSONObject.NULL -> valores.putNull(campo)
                        is Int -> valores.put(campo, v.toLong())
                        is Long -> valores.put(campo, v)
                        is Number -> valores.put(campo, v.toDouble())
                        else -> valores.put(campo, v.toString())
                    }
                }
                base.insert(tabla, SQLiteDatabase.CONFLICT_ABORT, valores)
            }
        }
    }
}
