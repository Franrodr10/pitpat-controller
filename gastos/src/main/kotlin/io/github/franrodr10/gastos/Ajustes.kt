package io.github.franrodr10.gastos

import android.content.Context
import androidx.core.content.edit

class Ajustes(contexto: Context) {
    private val p = contexto.getSharedPreferences("gastos", Context.MODE_PRIVATE)

    var bloqueo: Boolean
        get() = p.getBoolean("bloqueo", true)
        set(v) = p.edit { putBoolean("bloqueo", v) }

    fun borrar() = p.edit(commit = true) { clear() }
}
