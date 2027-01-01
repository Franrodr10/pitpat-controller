package io.github.franrodr10.gastos.motor

import java.math.BigDecimal
import java.math.RoundingMode

/** Un importe encontrado en un texto, siempre positivo. */
data class Importe(val centimos: Long, val moneda: String, val desde: Int)

object Importes {
    private const val NUMERO = "\\d{1,3}(?:[.,\\u00A0\\u202F ]\\d{3})+(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d{1,2})?"
    private const val MONEDA = "€|EUR(?:OS?)?\\b|\\$|USD\\b|£|GBP\\b|CHF\\b"
    private val EN_TEXTO = Regex("(?<![\\d.,*•])(?:($MONEDA)[\\s\\u00A0\\u202F]?($NUMERO)(?![\\d])|($NUMERO)[\\s\\u00A0\\u202F]?($MONEDA))", RegexOption.IGNORE_CASE)

    /** Todos los importes con moneda de un texto, en orden. */
    fun buscar(texto: String): List<Importe> = EN_TEXTO.findAll(texto).mapNotNull { m ->
        val (antes, n1, n2, despues) = m.destructured
        leer(n1.ifEmpty { n2 })?.let { Importe(it, moneda(antes.ifEmpty { despues }), m.range.first) }
    }.toList()

    private fun moneda(t: String) = when (t.uppercase()) { "$", "USD" -> "USD"; "£", "GBP" -> "GBP"; "CHF" -> "CHF"; else -> "EUR" }

    /**
     * Céntimos de un número escrito a la española o a la inglesa: «1.234,56», «1,234.56», «12.5», «-3,40», «45,00-» o «(45,00)».
     * El último separador es el decimal si le siguen una o dos cifras; si le siguen tres, separa miles.
     */
    fun leer(texto: String): Long? {
        var t = texto.replace(Regex("[\\s\\u00A0\\u202F€]|EUR", RegexOption.IGNORE_CASE), "")
        val negativo = t.startsWith("-") || t.startsWith("−") || t.endsWith("-") || t.startsWith("(") && t.endsWith(")")
        t = t.trim('-', '−', '(', ')', '+')
        if (!Regex("\\d[\\d.,]*").matches(t)) return null
        val ultimo = t.indexOfLast { it == '.' || it == ',' }
        val decimales = if (ultimo < 0) 0 else t.length - ultimo - 1
        val limpio = when {
            ultimo < 0 || decimales == 3 -> t.filter(Char::isDigit)
            decimales in 1..2 -> t.take(ultimo).filter(Char::isDigit) + "." + t.drop(ultimo + 1)
            else -> return null
        }
        val valor = limpio.toBigDecimalOrNull()?.movePointRight(2)?.setScale(0, RoundingMode.HALF_UP)?.toLong() ?: return null
        return if (negativo) -valor else valor
    }

    fun deNumero(v: Double): Long = BigDecimal(v).movePointRight(2).setScale(0, RoundingMode.HALF_UP).toLong()
}
