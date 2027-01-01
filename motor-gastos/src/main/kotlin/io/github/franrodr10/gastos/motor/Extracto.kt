package io.github.franrodr10.gastos.motor

import java.time.LocalDate

/** El listado del banco, ya entendido. */
data class Extracto(
    val lineas: List<Linea>,
    val formato: String,
    /** Filas con contenido que no se han podido leer, con su número. Nunca se descartan en silencio. */
    val ilegibles: List<Int>,
    /** Cada saldo es el anterior más el movimiento: no falta ninguno en medio. Nulo si el archivo no trae saldos. */
    val cuadra: Boolean?,
) {
    val desde: LocalDate get() = lineas.minOf { it.fecha }
    val hasta: LocalDate get() = lineas.maxOf { it.fecha }

    companion object {
        /** Lanza [ArchivoNoValido] con un mensaje para Fran si el archivo no sirve. */
        fun leer(datos: ByteArray): Extracto {
            norma43(datos)?.let { return it }
            val hojas = Archivo.hojas(datos)
            return hojas.firstNotNullOfOrNull(::tabla) ?: throw ArchivoNoValido("No encuentro las columnas de fecha, concepto e importe. ¿Es el listado de movimientos de la cuenta?")
        }

        private class Columnas(val fecha: Int, val concepto: Int, val valor: Int?, val importe: Int?, val cargo: Int?, val abono: Int?, val saldo: Int?, val referencias: List<Int>)

        private fun Casilla.texto() = when (this) { is Casilla.Texto -> v.trim(); is Casilla.Numero -> if (v == Math.rint(v) && Math.abs(v) < 1e15) v.toLong().toString() else v.toString(); Casilla.Vacia -> "" }

        private fun columnas(fila: List<Casilla>): Columnas? {
            val n = fila.map { normalizar(it.texto()).trim('.', ':') }
            fun busca(vararg r: String) = r.firstNotNullOfOrNull { x -> n.indexOfFirst { Regex(x).matches(it) }.takeIf { it >= 0 } }
            val fecha = busca("F(ECHA)?[. ]*(DE )?(LA )?OPERA(TIVA|CION)", "FECHA( CONTABLE| MOVIMIENTO| DEL MOVIMIENTO)?", "F[. ]*CONTABLE", "FECHA.*(?<!VALOR)") ?: return null
            val concepto = busca("CONCEPTO", "DESCRIPCION", "MOVIMIENTO", "CONCEPTO.*", "DETALLE.*") ?: return null
            val importe = busca("IMPORTE", "IMPORTE.*", "CANTIDAD"); val cargo = busca("CARGOS?", "DEBE", "GASTOS?"); val abono = busca("ABONOS?", "HABER", "INGRESOS?")
            if (importe == null && (cargo == null || abono == null)) return null
            return Columnas(fecha, concepto, busca("F(ECHA)?[. ]*(DE )?VALOR"), importe, cargo, abono, busca("SALDO.*"), n.indices.filter { n[it].startsWith("REF") })
        }

        private fun tabla(hoja: Hoja): Extracto? {
            val cabecera = hoja.filas.indexOfFirst { columnas(it) != null }
            // El TXT de Sabadell no lleva cabecera: fecha | concepto | fecha valor | importe | saldo | referencias.
            val c = if (cabecera >= 0) columnas(hoja.filas[cabecera])!! else
                Columnas(0, 1, 2, 3, null, null, 4, listOf(5, 6)).takeIf { s -> hoja.filas.take(3).isNotEmpty() && hoja.filas.take(3).all { f -> linea(f, s, hoja.desde1904) != null } } ?: return null
            val lineas = mutableListOf<Linea>(); val ilegibles = mutableListOf<Int>()
            hoja.filas.drop(cabecera + 1).forEachIndexed { i, f ->
                if (f.all { it.texto().isBlank() }) return@forEachIndexed
                val l = linea(f, c, hoja.desde1904)
                if (l != null) lineas += l
                // Solo cuenta como movimiento perdido si tenía fecha o importe; los pies de página, no.
                else if (fecha(f.getOrNull(c.fecha), hoja.desde1904) != null || listOfNotNull(c.importe, c.cargo, c.abono).any { k -> centimos(f.getOrNull(k)) != null }) ilegibles += cabecera + 2 + i
            }
            if (lineas.isEmpty()) return if (ilegibles.isEmpty() && cabecera >= 0) throw ArchivoNoValido("El listado no tiene ningún movimiento. Elige un periodo con movimientos.") else null
            return Extracto(ordenar(lineas), hoja.formato, ilegibles, cuadra(lineas))
        }

        private fun linea(f: List<Casilla>, c: Columnas, en1904: Boolean): Linea? {
            val fecha = fecha(f.getOrNull(c.fecha), en1904) ?: return null
            val importe = if (c.importe != null) centimos(f.getOrNull(c.importe)) else {
                val cargo = c.cargo?.let { centimos(f.getOrNull(it)) }?.takeIf { it != 0L }; val abono = c.abono?.let { centimos(f.getOrNull(it)) }?.takeIf { it != 0L }
                cargo?.let { -Math.abs(it) } ?: abono?.let { Math.abs(it) }
            } ?: return null
            return Linea(
                fecha, f.getOrNull(c.concepto)?.texto().orEmpty().replace(Regex("\\s+"), " "), importe ?: return null,
                c.valor?.let { fecha(f.getOrNull(it), en1904) }, c.saldo?.let { centimos(f.getOrNull(it)) },
                c.referencias.mapNotNull { k -> f.getOrNull(k)?.texto()?.takeIf { it.isNotBlank() } }.joinToString(" "),
            )
        }

        private fun centimos(c: Casilla?): Long? = when (c) { is Casilla.Numero -> Importes.deNumero(c.v); is Casilla.Texto -> Importes.leer(c.v); else -> null }

        internal fun fecha(c: Casilla?, en1904: Boolean = false): LocalDate? = when (c) {
            is Casilla.Numero -> if (c.v in 20_000.0..80_000.0) LocalDate.of(1899, 12, 30).plusDays(c.v.toLong() + if (en1904) 1462 else 0) else null
            is Casilla.Texto -> Regex("^(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{4}|\\d{2})\\b").find(c.v.trim())?.destructured?.let { (d, m, a) -> dia(if (a.length == 2) "20$a" else a, m, d) }
                ?: Regex("^(\\d{4})-(\\d{2})-(\\d{2})\\b").find(c.v.trim())?.destructured?.let { (a, m, d) -> dia(a, m, d) }
            else -> null
        }

        private fun dia(a: String, m: String, d: String) = runCatching { LocalDate.of(a.toInt(), m.toInt(), d.toInt()) }.getOrNull()

        private fun encadena(l: List<Linea>, alReves: Boolean) = l.zipWithNext().count { (x, y) -> if (alReves) x.saldo!! == y.saldo!! + x.centimos else y.saldo!! == x.saldo!! + y.centimos }

        /** El banco puede listar de nuevo a viejo o al revés: vale cualquiera de los dos sentidos, pero entero. */
        private fun cuadra(l: List<Linea>): Boolean? = if (l.any { it.saldo == null }) null else l.size == 1 || encadena(l, true) == l.size - 1 || encadena(l, false) == l.size - 1

        /** De más antiguo a más reciente, respetando el orden del banco dentro de cada día. */
        private fun ordenar(l: List<Linea>): List<Linea> {
            val alReves = if (l.all { it.saldo != null } && l.size > 1) encadena(l, true) > encadena(l, false) else l.first().fecha > l.last().fecha
            return (if (alReves) l.reversed() else l).sortedBy { it.fecha }
        }

        /** El formato que usan los bancos españoles entre sí: líneas de 80 posiciones que empiezan por un código. Nulo si no lo es. */
        private fun norma43(datos: ByteArray): Extracto? {
            if (datos.size < 80 || datos[0] != '1'.code.toByte() || datos[1] != '1'.code.toByte()) return null
            val filas = Archivo.texto(datos).lines().filter { it.isNotBlank() }
            if (!Regex("11\\d{18}\\d{12}[12]\\d{14}.*").matches(filas[0])) return null
            fun fecha(t: String) = dia("20" + t.take(2), t.substring(2, 4), t.substring(4, 6))
            fun importe(signo: Char, t: String) = t.toLongOrNull()?.let { if (signo == '1') -it else it }
            val lineas = mutableListOf<Linea>(); val ilegibles = mutableListOf<Int>()
            var saldo: Long? = null; var bien = true
            filas.forEachIndexed { i, f ->
                when (f.take(2)) {
                    "11" -> saldo = importe(f[32], f.substring(33, 47))
                    "22" -> {
                        val dia = if (f.length >= 42) fecha(f.substring(10, 16)) else null
                        val n = if (f.length >= 42) importe(f[27], f.substring(28, 42)) else null
                        if (dia == null || n == null) ilegibles += i + 1 else {
                            saldo = saldo?.plus(n)
                            lineas += Linea(dia, "", n, fecha(f.substring(16, 22)), saldo, f.drop(52).trim())
                        }
                    }
                    "23" -> if (lineas.isNotEmpty()) lineas[lineas.size - 1] = lineas.last().let { it.copy(concepto = (it.concepto + " " + f.drop(4).trim()).replace(Regex("\\s+"), " ").trim()) }
                    "33" -> if (f.length >= 73 && saldo != importe(f[58], f.substring(59, 73))) bien = false
                }
            }
            if (lineas.isEmpty()) throw ArchivoNoValido("El listado no tiene ningún movimiento. Elige un periodo con movimientos.")
            return Extracto(lineas.sortedBy { it.fecha }, "Norma 43", ilegibles, bien)
        }
    }
}
