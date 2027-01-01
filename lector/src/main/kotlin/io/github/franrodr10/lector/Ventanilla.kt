package io.github.franrodr10.lector

import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.os.Process

/** Por aquí lee Gastos. Android solo deja pasar a apps firmadas con la misma clave. */
class Ventanilla : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, campos: Array<out String>?, donde: String?, valores: Array<out String>?, orden: String?): Cursor? = when (uri.lastPathSegment) {
        "avisos" -> Almacen.de(context!!).avisos(uri.getQueryParameter("desde")?.toLongOrNull() ?: 0)
        "estado" -> Estado.de(context!!).let { e ->
            MatrixCursor(arrayOf("permiso", "conectado", "textosCompletos", "ultimo", "tapados", "maximo", "version")).apply {
                addRow(arrayOf<Any?>(if (e.permiso) 1 else 0, if (e.conectado) 1 else 0, if (e.textosCompletos) 1 else 0, e.ultimo, e.tapados, Almacen.de(context!!).maximo(), BuildConfig.VERSION_NAME))
            }
        }
        else -> null
    }

    override fun delete(uri: Uri, donde: String?, valores: Array<out String>?): Int { if (uri.lastPathSegment == "avisos") Almacen.de(context!!).borrar(); return 0 }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, valores: ContentValues?): Uri? = null
    override fun update(uri: Uri, valores: ContentValues?, donde: String?, v: Array<out String>?) = 0
}

data class Estado(val permiso: Boolean, val conectado: Boolean, /** Android no tapa los que parecen llevar un código. */ val textosCompletos: Boolean, val ultimo: Long?, val tapados: Int, val deSabadell: Int, val deWallet: Int, val codigos: Int) {
    companion object {
        fun de(c: Context): Estado {
            val a = Almacen.de(c)
            return Estado(
                c.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(ComponentName(c, Oido::class.java)), Oido.conectado, textosCompletos(c),
                a.ultimo(), a.cuantos("tapado = 1"), a.cuantos("app = '${Filtro.SABADELL}'"), a.cuantos("app <> '${Filtro.SABADELL}'"), a.descartados,
            )
        }

        private fun textosCompletos(c: Context): Boolean = Build.VERSION.SDK_INT < 35 || runCatching {
            c.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow("android:receive_sensitive_notifications", Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }
}
