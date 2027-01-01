package io.github.franrodr10.gastos

import android.content.Context
import androidx.core.content.edit

/** Una autorización que Fran está completando en la web del banco. */
data class EnCurso(val estado: String, val banco: String, val desde: Long)

class Ajustes(contexto: Context) {
    private val p = contexto.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    var aplicacion: String?
        get() = p.getString("aplicacion", null)
        set(v) = p.edit { putString("aplicacion", v) }

    var bloqueo: Boolean
        get() = p.getBoolean("bloqueo", true)
        set(v) = p.edit { putBoolean("bloqueo", v) }

    /** Se escribe al momento: Android puede cerrar la app mientras Fran está en la web del banco. */
    var enCurso: EnCurso?
        get() = p.getString("estado", null)?.let { EnCurso(it, p.getString("banco", "").orEmpty(), p.getLong("desde", 0)) }
        set(v) = p.edit(commit = true) {
            if (v == null) { remove("estado"); remove("banco"); remove("desde") } else { putString("estado", v.estado); putString("banco", v.banco); putLong("desde", v.desde) }
        }

    fun yaAvisado(clave: String): Boolean = p.getBoolean("aviso:$clave", false)
    fun avisado(clave: String) = p.edit { putBoolean("aviso:$clave", true) }

    fun borrar() = p.edit(commit = true) { clear() }
}
