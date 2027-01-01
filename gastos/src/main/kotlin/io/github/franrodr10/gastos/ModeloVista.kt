package io.github.franrodr10.gastos

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.franrodr10.gastos.motor.Banco
import io.github.franrodr10.gastos.motor.ErrorBanco
import io.github.franrodr10.gastos.motor.TipoError
import io.github.franrodr10.gastos.motor.normalizar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate

/** Lo que hay guardado. Es nulo mientras se lee la base de datos. */
data class Datos(
    val conexiones: List<Conexion>,
    val cuentas: List<Cuenta>,
    val movimientos: List<Movimiento>,
    val lecturas: List<Lectura>,
    val marcas: Map<String, Boolean>,
    val faltas: List<Falta>,
) {
    val ultimoDato: Instant? get() = lecturas.firstOrNull { it.resultado == "BIEN" }?.let { Instant.ofEpochMilli(it.momento) }
}

data class Situacion(
    val hayClave: Boolean,
    val bancos: List<Banco>? = null,
    val cargandoBancos: Boolean = false,
    /** Texto de lo que se está haciendo; nulo si nada. */
    val ocupado: String? = null,
    val aviso: Aviso? = null,
    /** La clave recién importada, por si Fran quiere borrar el archivo de Descargas. */
    val archivoClave: Uri? = null,
    val quedan: Int? = null,
    val bloqueo: Boolean = true,
    val informe: String? = null,
)

data class Aviso(val titulo: String, val texto: String)

class ModeloVista(aplicacion: Application) : AndroidViewModel(aplicacion) {
    private val app = aplicacion as GastosApp
    private val gestor = app.gestor
    private val consultas = gestor.consultas

    private val _situacion = MutableStateFlow(Situacion(hayClave = gestor.hayClave, bloqueo = app.ajustes.bloqueo))
    val situacion: StateFlow<Situacion> = _situacion.asStateFlow()

    val datos: StateFlow<Datos?> = combine(
        combine(consultas.verConexiones(), consultas.verCuentas(), consultas.verMovimientos(), ::Triple),
        combine(consultas.verLecturas(), consultas.verComprobaciones(), consultas.verFaltas(), ::Triple),
    ) { (conexiones, cuentas, movimientos), (lecturas, marcas, faltas) ->
        Datos(conexiones, cuentas, movimientos, lecturas, marcas.associate { it.clave to it.coincide }, faltas)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun cerrarAviso() = _situacion.update { it.copy(aviso = null) }
    private fun avisar(titulo: String, texto: String) = _situacion.update { it.copy(aviso = Aviso(titulo, texto)) }

    /** Ejecuta [tarea] enseñando qué se está haciendo, y explica el error si falla. */
    private fun hacer(que: String, esperar: Boolean = false, tarea: suspend () -> Unit) {
        if (_situacion.value.ocupado != null && !esperar) return
        viewModelScope.launch {
            _situacion.first { it.ocupado == null }
            _situacion.update { it.copy(ocupado = que) }
            try {
                tarea()
            } catch (e: ErrorBanco) {
                avisar(if (e.tipo == TipoError.CANCELADO) "Sin conectar" else "No ha salido bien", explicar(e))
            } catch (e: IllegalArgumentException) {
                avisar("Ese archivo no sirve", e.message.orEmpty())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                avisar("No ha salido bien", "Error interno: ${e.javaClass.simpleName}. Díselo a Leno.")
            } finally {
                _situacion.update { it.copy(ocupado = null, hayClave = gestor.hayClave) }
                contarLecturas()
            }
        }
    }

    suspend fun contarLecturas() {
        val quedan = consultas.conexiones().map { gestor.quedan(it) }.minOrNull()
        _situacion.update { it.copy(quedan = quedan) }
    }

    fun elegirClave(uri: Uri) = hacer("Guardando la clave") {
        val (nombre, texto) = withContext(Dispatchers.IO) {
            val resolver = app.contentResolver
            val nombre = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            val bytes = resolver.openInputStream(uri)?.use { it.readNBytesSeguro(64 * 1024) } ?: ByteArray(0)
            nombre to bytes.decodeToString()
        }
        importar(nombre, texto)
        _situacion.update { it.copy(archivoClave = uri) }
    }

    suspend fun importar(nombre: String?, texto: String) {
        gestor.importarClave(nombre, texto)
        _situacion.update { it.copy(hayClave = true, bancos = null) }
    }

    fun borrarArchivoClave() {
        val uri = _situacion.value.archivoClave ?: return
        viewModelScope.launch {
            val borrado = withContext(Dispatchers.IO) { runCatching { DocumentsContract.deleteDocument(app.contentResolver, uri) }.getOrDefault(false) }
            _situacion.update { it.copy(archivoClave = null) }
            if (!borrado) avisar("Bórralo a mano", "Android no me deja borrarlo. Está en Mis archivos > Descargas y termina en .pem.")
        }
    }

    fun conservarArchivoClave() = _situacion.update { it.copy(archivoClave = null) }

    fun cargarBancos() {
        if (_situacion.value.cargandoBancos || _situacion.value.bancos != null) return
        _situacion.update { it.copy(cargandoBancos = true) }
        viewModelScope.launch {
            try {
                val bancos = gestor.bancos()
                // Los dos de Fran, primero.
                val propios = listOf("SABADELL", "MYINVESTOR")
                _situacion.update { s -> s.copy(bancos = bancos.sortedBy { b -> propios.indexOfFirst { it in normalizar(b.nombre) }.let { if (it < 0) 9 else it } }) }
            } catch (e: ErrorBanco) {
                avisar("No puedo ver la lista de bancos", explicar(e))
            } finally {
                _situacion.update { it.copy(cargandoBancos = false) }
            }
        }
    }

    fun conectar(banco: Banco, abrir: (String) -> Unit) = hacer("Abriendo ${banco.nombre}") { abrir(gestor.empezarConexion(banco)) }

    /** Vuelve a pedir permiso al mismo banco, con la duración máxima que admita. */
    fun renovar(conexion: Conexion, abrir: (String) -> Unit) = hacer("Abriendo ${conexion.banco}") {
        abrir(gestor.empezarConexion(gestor.bancos().firstOrNull { it.nombre == conexion.banco } ?: Banco(conexion.banco, conexion.pais, null)))
    }

    /** El banco ha devuelto a Fran a la app, o ha pegado él la dirección. */
    fun volver(direccion: Uri) {
        if (!direccion.isHierarchical) return avisar("Esa dirección no sirve", "Tiene que ser la de la página a la que te llevó el banco.")
        val vuelta = Vuelta(
            direccion.getQueryParameter("code"), direccion.getQueryParameter("state"),
            direccion.getQueryParameter("error"), direccion.getQueryParameter("error_description")?.take(200),
        )
        // El código solo vale una vez: si la app está ocupada se espera, no se pierde.
        hacer("Leyendo tus movimientos", esperar = true) {
            val r = gestor.completarConexion(vuelta)
            if (r.error != null) avisar("Conectado, pero a medias", explicar(r.error, r.proxima))
        }
    }

    fun volver(intento: Intent?) {
        val direccion = intento?.data ?: return
        // Sin conexión en marcha es una vuelta ya usada: pasa al abrir la app desde recientes.
        if (direccion.scheme == "gastosfran" && app.ajustes.enCurso != null) volver(direccion)
    }

    fun actualizar() = hacer("Leyendo el banco") {
        val r = gestor.sincronizar(automatica = false)
        if (r.error != null) avisar("No hay nada nuevo todavía", explicar(r.error, r.proxima))
    }

    /** Al abrir la app. Si falla no molesta: la hora del último dato está a la vista. */
    fun alAbrir() {
        viewModelScope.launch {
            contarLecturas()
            if (_situacion.value.ocupado != null || app.ajustes.enCurso != null || gestor.consultas.conexiones().isEmpty()) return@launch
            _situacion.update { it.copy(ocupado = "Leyendo el banco") }
            try {
                val r = gestor.alAbrir()
                if (r?.error?.tipo == TipoError.PERMISO_CADUCADO) avisar("Hay que renovar el permiso", explicar(r.error))
            } finally {
                _situacion.update { it.copy(ocupado = null) }
                contarLecturas()
            }
        }
    }

    fun desconectar(conexion: Conexion) = hacer("Cerrando el permiso") { gestor.desconectar(conexion) }

    fun borrarTodo() = hacer("Borrando") {
        gestor.borrarTodo()
        _situacion.update { Situacion(hayClave = false, ocupado = it.ocupado) }
    }

    fun cambiarBloqueo(activo: Boolean) {
        app.ajustes.bloqueo = activo
        _situacion.update { it.copy(bloqueo = activo) }
    }

    fun marcar(clave: String, coincide: Boolean?) {
        viewModelScope.launch { if (coincide == null) consultas.borrarComprobacion(clave) else consultas.guardar(Comprobacion(clave, coincide)) }
    }

    fun apuntarFalta(tipo: TipoPago, fecha: LocalDate, nota: String) {
        viewModelScope.launch {
            consultas.anadir(Falta(tipo = tipo.name, fecha = fecha.toString(), nota = nota.trim().take(200), creada = System.currentTimeMillis()))
            consultas.guardar(Comprobacion(tipo.clave, false))
        }
    }

    fun borrarFalta(falta: Falta) {
        viewModelScope.launch { consultas.borrarFalta(falta.id) }
    }

    fun prepararInforme(conComercios: Boolean) {
        viewModelScope.launch {
            val texto = gestor.informe(conComercios)
            _situacion.update { it.copy(informe = texto) }
        }
    }
}

private fun java.io.InputStream.readNBytesSeguro(maximo: Int): ByteArray {
    val salida = java.io.ByteArrayOutputStream()
    val tramo = ByteArray(8192)
    while (salida.size() <= maximo) {
        val n = read(tramo)
        if (n < 0) return salida.toByteArray()
        salida.write(tramo, 0, n)
    }
    throw IllegalArgumentException("Es demasiado grande para ser la clave. Elige el archivo que termina en .pem.")
}
