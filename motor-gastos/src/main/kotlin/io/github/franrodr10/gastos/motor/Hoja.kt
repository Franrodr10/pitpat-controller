package io.github.franrodr10.gastos.motor

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory

/** Una casilla: texto, número o nada. Las fechas de Excel llegan como número. */
sealed interface Casilla {
    data class Texto(val v: String) : Casilla
    data class Numero(val v: Double) : Casilla
    data object Vacia : Casilla
}

/** Las filas de un archivo, sin interpretar. */
class Hoja(val filas: List<List<Casilla>>, val formato: String, /** Excel de Mac antiguo: los días se cuentan desde 1904. */ val desde1904: Boolean = false)

class ArchivoNoValido(mensaje: String) : Exception(mensaje)

/** Abre el archivo que descarga el banco: Excel antiguo (.xls), Excel (.xlsx), texto con separadores o una tabla web con nombre de Excel. */
object Archivo {
    private const val MAXIMO = 20 * 1024 * 1024
    internal const val DANADO = "El Excel está dañado o incompleto. Descárgalo otra vez."

    fun hojas(datos: ByteArray): List<Hoja> {
        if (datos.size > MAXIMO) throw ArchivoNoValido("El archivo es demasiado grande para ser un listado de movimientos.")
        fun empieza(vararg b: Int) = datos.size >= b.size && b.indices.all { datos[it] == b[it].toByte() }
        return when {
            datos.isEmpty() -> throw ArchivoNoValido("El archivo está vacío.")
            empieza(0xD0, 0xCF, 0x11, 0xE0) -> Xls.leer(datos)
            empieza(0x50, 0x4B) -> try { Xlsx.leer(datos) } catch (_: java.io.IOException) { throw ArchivoNoValido(DANADO) } catch (_: org.xml.sax.SAXException) { throw ArchivoNoValido(DANADO) }
            empieza(0x25, 0x50, 0x44, 0x46) -> throw ArchivoNoValido("Es un PDF. Descarga el listado otra vez eligiendo Excel.")
            else -> texto(datos).let { t -> listOf(if (Regex("<table", RegexOption.IGNORE_CASE).containsMatchIn(t)) html(t) else separado(t)) }
        }
    }

    /** UTF-8 si lo es de verdad; si no, el juego de caracteres de Windows. */
    fun texto(datos: ByteArray): String {
        if (datos.size > 2 && datos[0] == 0xFF.toByte() && datos[1] == 0xFE.toByte()) return String(datos, 2, datos.size - 2, Charsets.UTF_16LE)
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(datos)).toString().removePrefix("\uFEFF")
        } catch (_: java.nio.charset.CharacterCodingException) {
            String(datos, Charset.forName("windows-1252"))
        }
    }

    private fun separado(texto: String): Hoja {
        val lineas = texto.lines().filter { it.isNotBlank() }
        val separador = listOf('|', ';', '\t', ',').maxByOrNull { s -> lineas.take(50).count { l -> l.count { it == s } >= 3 } } ?: ';'
        return Hoja(lineas.map { trocear(it, separador).map { c -> if (c.isBlank()) Casilla.Vacia else Casilla.Texto(c.trim()) } }, "Texto")
    }

    private fun trocear(linea: String, separador: Char): List<String> {
        val salida = mutableListOf<String>(); val actual = StringBuilder(); var dentro = false; var i = 0
        while (i < linea.length) {
            val c = linea[i]
            when {
                c == '"' && dentro && linea.getOrNull(i + 1) == '"' -> { actual.append('"'); i++ }
                c == '"' -> dentro = !dentro
                c == separador && !dentro -> { salida += actual.toString(); actual.clear() }
                else -> actual.append(c)
            }
            i++
        }
        return salida + actual.toString()
    }

    private fun html(texto: String): Hoja {
        val fila = Regex("<tr[^>]*>(.*?)</tr>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val celda = Regex("<t[dh][^>]*>(.*?)</t[dh]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val entidades = mapOf("&nbsp;" to " ", "&euro;" to "€", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&#39;" to "'", "&ntilde;" to "ñ", "&Ntilde;" to "Ñ", "&ccedil;" to "ç", "&Ccedil;" to "Ç",
            "&aacute;" to "á", "&eacute;" to "é", "&iacute;" to "í", "&oacute;" to "ó", "&uacute;" to "ú", "&Aacute;" to "Á", "&Eacute;" to "É", "&Iacute;" to "Í", "&Oacute;" to "Ó", "&Uacute;" to "Ú")
        fun limpiar(t: String): String {
            var s = t.replace(Regex("<[^>]*>"), " ")
            entidades.forEach { (a, b) -> s = s.replace(a, b) }
            s = Regex("&#(\\d{1,6});").replace(s) { it.groupValues[1].toInt().let { n -> if (Character.isValidCodePoint(n)) String(Character.toChars(n)) else "" } }
            return s.replace("&amp;", "&").replace(Regex("\\s+"), " ").trim()
        }
        return Hoja(fila.findAll(texto).map { f -> celda.findAll(f.groupValues[1]).map { limpiar(it.groupValues[1]).let { c -> if (c.isEmpty()) Casilla.Vacia else Casilla.Texto(c) } }.toList() }.toList(), "Tabla web")
    }
}

/** El Excel actual: un ZIP con XML dentro. */
internal object Xlsx {
    private const val MAXIMO = 60 * 1024 * 1024

    fun leer(datos: ByteArray): List<Hoja> {
        val partes = HashMap<String, ByteArray>()
        var total = 0
        ZipInputStream(ByteArrayInputStream(datos)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name != "xl/sharedStrings.xml" && e.name != "xl/workbook.xml" && !e.name.startsWith("xl/worksheets/sheet")) continue
                val salida = ByteArrayOutputStream(); val trozo = ByteArray(16384)
                while (true) { val n = zip.read(trozo); if (n < 0) break; total += n; if (total > MAXIMO) throw ArchivoNoValido("El archivo es demasiado grande para ser un listado de movimientos."); salida.write(trozo, 0, n) }
                partes[e.name] = salida.toByteArray()
            }
        }
        val textos = partes["xl/sharedStrings.xml"]?.let(::compartidos).orEmpty()
        val en1904 = partes["xl/workbook.xml"]?.decodeToString()?.let { Regex("date1904=\"(1|true)\"").containsMatchIn(it) } == true
        val hojas = partes.keys.filter { it.startsWith("xl/worksheets/sheet") }.sortedBy { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        if (hojas.isEmpty()) throw ArchivoNoValido("El archivo no es un Excel con movimientos.")
        return hojas.map { Hoja(hoja(partes.getValue(it), textos), "Excel", en1904) }
    }

    private fun recorrer(xml: ByteArray, manejador: DefaultHandler) {
        // Nada de buscar archivos externos citados dentro del XML.
        SAXParserFactory.newInstance().newSAXParser().parse(ByteArrayInputStream(xml), object : DefaultHandler() {
            override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(ByteArrayInputStream(ByteArray(0)))
            override fun startElement(uri: String?, localName: String?, qName: String, a: Attributes) = manejador.startElement(uri, localName, qName.substringAfter(':'), a)
            override fun endElement(uri: String?, localName: String?, qName: String) = manejador.endElement(uri, localName, qName.substringAfter(':'))
            override fun characters(ch: CharArray, start: Int, length: Int) = manejador.characters(ch, start, length)
        })
    }

    private fun compartidos(xml: ByteArray): List<String> {
        val salida = mutableListOf<String>(); val actual = StringBuilder(); var enTexto = false
        recorrer(xml, object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String, a: Attributes) { if (qName == "si") actual.clear(); if (qName == "t") enTexto = true }
            override fun endElement(uri: String?, localName: String?, qName: String) { if (qName == "t") enTexto = false; if (qName == "si") salida += actual.toString() }
            override fun characters(ch: CharArray, start: Int, length: Int) { if (enTexto) actual.append(ch, start, length) }
        })
        return salida
    }

    private fun hoja(xml: ByteArray, textos: List<String>): List<List<Casilla>> {
        val filas = mutableListOf<List<Casilla>>(); var fila = mutableListOf<Casilla>()
        var tipo = ""; var columna = 0; val valor = StringBuilder(); var dentro = false
        recorrer(xml, object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String, a: Attributes) {
                when (qName) {
                    "row" -> fila = mutableListOf()
                    "c" -> { tipo = a.getValue("t").orEmpty(); columna = a.getValue("r")?.let(::columna) ?: fila.size; valor.clear() }
                    "v", "t" -> dentro = true
                }
            }
            override fun endElement(uri: String?, localName: String?, qName: String) {
                when (qName) {
                    "v", "t" -> dentro = false
                    "c" -> {
                        while (fila.size < columna) fila += Casilla.Vacia
                        val v = valor.toString()
                        fila += when {
                            v.isBlank() -> Casilla.Vacia
                            tipo == "s" -> Casilla.Texto(textos.getOrElse(v.trim().toIntOrNull() ?: -1) { "" })
                            tipo == "inlineStr" || tipo == "str" || tipo == "d" || tipo == "e" -> Casilla.Texto(v)
                            else -> v.trim().toDoubleOrNull()?.let { Casilla.Numero(it) } ?: Casilla.Texto(v)
                        }
                    }
                    "row" -> filas += fila
                }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) { if (dentro) valor.append(ch, start, length) }
        })
        return filas
    }

    private fun columna(referencia: String) = referencia.takeWhile(Char::isLetter).fold(0) { n, c -> n * 26 + (c.uppercaseChar() - 'A' + 1) } - 1
}

/** El Excel antiguo (.xls), que es el que descarga Sabadell: un contenedor OLE con registros BIFF. Solo lo necesario para leer casillas. */
internal object Xls {
    fun leer(datos: ByteArray): List<Hoja> = try {
        libro(flujo(datos) ?: throw ArchivoNoValido("El archivo no es un Excel con movimientos."))
    } catch (e: ArchivoNoValido) {
        throw e
    } catch (e: RuntimeException) {
        throw ArchivoNoValido(Archivo.DANADO)
    }

    /** Saca el libro del contenedor OLE. */
    private fun flujo(d: ByteArray): ByteArray? {
        val b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN)
        val sector = 1 shl b.getShort(30).toInt(); val mini = 1 shl b.getShort(32).toInt()
        fun posicion(s: Int) = (s + 1) * sector
        val porSector = sector / 4
        // Dónde están los sectores de la tabla de asignación: 109 en la cabecera y el resto encadenados.
        val lista = (0 until 109).map { b.getInt(76 + it * 4) }.filter { it >= 0 }.toMutableList()
        var siguiente = b.getInt(68); var vueltas = 0
        while (siguiente >= 0 && vueltas++ < 10_000) { (0 until porSector - 1).map { b.getInt(posicion(siguiente) + it * 4) }.filterTo(lista) { it >= 0 }; siguiente = b.getInt(posicion(siguiente) + (porSector - 1) * 4) }
        val tabla = IntArray(lista.size * porSector) { b.getInt(posicion(lista[it / porSector]) + it % porSector * 4) }
        fun cadena(inicio: Int, t: IntArray): List<Int> {
            val salida = mutableListOf<Int>(); var s = inicio
            while (s >= 0 && s < t.size && salida.size <= t.size) { salida += s; s = t[s] }
            return salida
        }
        fun leer(inicio: Int): ByteArray = ByteArrayOutputStream().also { o -> cadena(inicio, tabla).forEach { s -> posicion(s).let { p -> if (p < d.size) o.write(d, p, minOf(sector, d.size - p)) } } }.toByteArray()

        val directorio = leer(b.getInt(48)); val e = ByteBuffer.wrap(directorio).order(ByteOrder.LITTLE_ENDIAN)
        var raiz = -1; var inicio = -1; var largo = 0
        for (i in 0 until directorio.size / 128) {
            val o = i * 128; val n = e.getShort(o + 64).toInt()
            if (n < 2 || n > 64) continue
            val nombre = String(directorio, o, n - 2, Charsets.UTF_16LE)
            if (directorio[o + 66].toInt() == 5) raiz = e.getInt(o + 116)
            if (nombre.equals("Workbook", true) || nombre.equals("Book", true) && inicio < 0) { inicio = e.getInt(o + 116); largo = e.getInt(o + 120) }
        }
        if (inicio < 0) return null
        if (largo >= b.getInt(56)) return leer(inicio).let { if (it.size > largo) it.copyOf(largo) else it }
        // Los libros muy pequeños van en sectores pequeños, dentro del flujo raíz.
        val contenedor = leer(raiz)
        val mt = ByteBuffer.wrap(leer(b.getInt(60))).order(ByteOrder.LITTLE_ENDIAN).let { m -> IntArray(m.capacity() / 4) { m.getInt(it * 4) } }
        val salida = ByteArrayOutputStream()
        cadena(inicio, mt).forEach { s -> (s * mini).let { p -> if (p < contenedor.size) salida.write(contenedor, p, minOf(mini, contenedor.size - p)) } }
        return salida.toByteArray().let { if (it.size > largo) it.copyOf(largo) else it }
    }

    private class Registro(val tipo: Int, val desde: Int, val largo: Int)

    private fun libro(w: ByteArray): List<Hoja> {
        val b = ByteBuffer.wrap(w).order(ByteOrder.LITTLE_ENDIAN)
        fun u16(p: Int) = b.getShort(p).toInt() and 0xFFFF
        val registros = mutableListOf<Registro>()
        var p = 0
        while (p + 4 <= w.size) { val largo = u16(p + 2); if (p + 4 + largo > w.size) break; registros += Registro(u16(p), p + 4, largo); p += 4 + largo }
        var textos = emptyList<String>(); var en1904 = false; var biff8 = true
        var juego = Charset.forName("windows-1252")
        val hojas = mutableListOf<HashMap<Int, HashMap<Int, Casilla>>>()
        var casillas: HashMap<Int, HashMap<Int, Casilla>>? = null
        var nivel = 0; var formula: Pair<Int, Int>? = null

        fun poner(fila: Int, columna: Int, c: Casilla) { casillas?.getOrPut(fila) { HashMap() }?.put(columna, c) }
        fun cadena(o: Int): String {
            val n = u16(o)
            if (!biff8) return String(w, o + 2, n, juego)
            val bandera = w[o + 2].toInt()
            val inicio = o + 3 + (if (bandera and 8 != 0) 2 else 0) + (if (bandera and 4 != 0) 4 else 0)
            return if (bandera and 1 != 0) String(w, inicio, n * 2, Charsets.UTF_16LE) else String(w, inicio, n, Charsets.ISO_8859_1)
        }
        registros.forEachIndexed { i, r ->
            val o = r.desde
            when (r.tipo) {
                0x809, 0x409, 0x209, 0x009 -> {
                    nivel++
                    if (nivel == 1) { if (r.tipo == 0x809) biff8 = u16(o) == 0x0600; if (u16(o + 2) == 0x0010) casillas = HashMap<Int, HashMap<Int, Casilla>>().also { hojas += it } }
                }
                0x00A -> { nivel--; if (nivel == 0) casillas = null }
                0x02F -> throw ArchivoNoValido("El Excel tiene contraseña. Descárgalo sin ella.")
                0x042 -> if (!biff8) juego = runCatching { Charset.forName("windows-" + u16(o)) }.getOrDefault(juego)
                0x022 -> en1904 = u16(o) == 1
                0x0FC -> textos = compartidos(w, registros, i)
                else -> if (nivel == 1 && casillas != null) when (r.tipo) {
                    0x0FD -> poner(u16(o), u16(o + 2), Casilla.Texto(textos.getOrElse(b.getInt(o + 6)) { "" }))
                    0x204, 0x0D6 -> poner(u16(o), u16(o + 2), Casilla.Texto(cadena(o + 6)))
                    0x203 -> poner(u16(o), u16(o + 2), Casilla.Numero(b.getDouble(o + 6)))
                    0x27E -> poner(u16(o), u16(o + 2), Casilla.Numero(rk(b.getInt(o + 6))))
                    0x0BD -> for (k in 0 until (r.largo - 6) / 6) poner(u16(o), u16(o + 2) + k, Casilla.Numero(rk(b.getInt(o + 4 + k * 6 + 2))))
                    0x006, 0x206, 0x406 -> if (u16(o + 12) != 0xFFFF) poner(u16(o), u16(o + 2), Casilla.Numero(b.getDouble(o + 6))) else formula = (u16(o) to u16(o + 2)).takeIf { w[o + 6].toInt() == 0 }
                    0x207 -> formula?.let { (f, c) -> poner(f, c, Casilla.Texto(cadena(o))); formula = null }
                }
            }
        }
        if (hojas.isEmpty()) throw ArchivoNoValido("El archivo no es un Excel con movimientos.")
        return hojas.map { h ->
            val ultima = h.keys.maxOrNull() ?: -1
            Hoja((0..ultima).map { f -> h[f]?.let { c -> (0..c.keys.max()).map { k -> c[k]?.takeUnless { it is Casilla.Texto && it.v.isBlank() } ?: Casilla.Vacia } }.orEmpty() }, "Excel antiguo", en1904)
        }
    }

    private fun rk(v: Int): Double {
        val n = if (v and 2 != 0) (v shr 2).toDouble() else Double.fromBits((v.toLong() and 0xFFFFFFFCL) shl 32)
        return if (v and 1 != 0) n / 100 else n
    }

    /** La lista de textos puede seguir en los registros siguientes, y partirse por cualquier sitio: dentro de un texto, la continuación repite si va a uno o dos bytes. */
    private fun compartidos(w: ByteArray, registros: List<Registro>, indice: Int): List<String> {
        val trozos = mutableListOf(registros[indice]); var k = indice + 1
        while (k < registros.size && registros[k].tipo == 0x03C) trozos += registros[k++]
        var t = 0; var p = trozos[0].desde
        fun fin() = trozos[t].desde + trozos[t].largo
        fun byte(): Int { while (p >= fin()) { t++; p = trozos[t].desde }; return w[p++].toInt() and 0xFF }
        fun u16() = byte() or (byte() shl 8)
        fun u32() = u16() or (u16() shl 16)
        u32(); val cuantos = u32()
        val salida = ArrayList<String>(minOf(cuantos, 100_000))
        repeat(cuantos) {
            val n = u16(); var bandera = byte()
            val formatos = if (bandera and 8 != 0) u16() else 0
            val extra = if (bandera and 4 != 0) u32() else 0
            val s = StringBuilder(n)
            while (s.length < n) {
                if (p >= fin()) { t++; p = trozos[t].desde; bandera = w[p++].toInt() }
                s.append(if (bandera and 1 != 0) u16().toChar() else byte().toChar())
            }
            repeat(formatos * 4 + extra) { byte() }
            salida += s.toString()
        }
        return salida
    }
}
