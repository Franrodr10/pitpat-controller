package io.github.franrodr10.gastos

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper

enum class Salud { NO_INSTALADO, SIN_PERMISO, PARADO, TAPADO, BIEN }

data class EstadoLector(val salud: Salud, val ultimo: Long? = null, val maximo: Long = 0, val version: String? = null)

/** La puerta a la app Lector, que es la que oye las notificaciones. */
class Lector(private val contexto: Context) {
    fun estado(): EstadoLector = runCatching {
        contexto.contentResolver.query(ESTADO, null, null, null, null)?.use { c ->
            if (!c.moveToFirst()) return@use null
            fun n(campo: String) = c.getInt(c.getColumnIndexOrThrow(campo))
            val salud = when {
                n("permiso") == 0 -> Salud.SIN_PERMISO
                n("conectado") == 0 -> Salud.PARADO
                n("textosCompletos") == 0 -> Salud.TAPADO
                else -> Salud.BIEN
            }
            val u = c.getColumnIndexOrThrow("ultimo")
            EstadoLector(salud, if (c.isNull(u)) null else c.getLong(u), c.getLong(c.getColumnIndexOrThrow("maximo")), c.getString(c.getColumnIndexOrThrow("version")))
        }
    }.getOrNull() ?: EstadoLector(Salud.NO_INSTALADO)

    /** Los avisos con número mayor que [desde], con ese número. */
    fun avisos(desde: Long): List<Pair<Long, FilaAviso>> = runCatching {
        contexto.contentResolver.query(AVISOS.buildUpon().appendQueryParameter("desde", "$desde").build(), null, null, null, null)?.use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0) to FilaAviso(0, c.getString(1), c.getLong(2), c.getString(3), c.getString(4), c.getInt(5) == 1)) }
        }
    }.getOrNull().orEmpty()

    fun borrar() { runCatching { contexto.contentResolver.delete(AVISOS, null, null) } }

    fun alLlegar(hacer: () -> Unit): ContentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(propio: Boolean) = hacer()
    }.also { o -> runCatching { contexto.contentResolver.registerContentObserver(AVISOS, true, o) } }

    fun abrir(): Intent? = contexto.packageManager.getLaunchIntentForPackage("io.github.franrodr10.lector")

    private companion object {
        val AVISOS: Uri = Uri.parse("content://io.github.franrodr10.lector/avisos")
        val ESTADO: Uri = Uri.parse("content://io.github.franrodr10.lector/estado")
    }
}
