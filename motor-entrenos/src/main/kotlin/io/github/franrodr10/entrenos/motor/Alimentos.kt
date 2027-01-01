package io.github.franrodr10.entrenos.motor

import kotlin.math.floor
import kotlin.math.roundToInt

/** Las cuatro medidas del plan. */
enum class Grupo(val letra: Char, val texto: String, val una: String, val varias: String, /** Gramos del nutriente que hay en una. */ val gramos: Double) {
    PROTEINA('P', "Proteína", "palma", "palmas", 34.0),
    CARBOHIDRATO('C', "Hidratos", "mano", "manos", 45.0),
    GRASA('G', "Grasa", "pulgar", "pulgares", 14.0),
    VERDURA('V', "Verdura", "puño", "puños", 0.0);

    companion object { fun de(letra: String) = entries.first { it.letra == letra.single() } }
}

/** Cuánto suma algo en palmas, manos, pulgares y puños. Admite fracciones. */
data class Cuenta(val proteina: Double = 0.0, val carbohidrato: Double = 0.0, val grasa: Double = 0.0, val verdura: Double = 0.0) {
    operator fun get(g: Grupo) = when (g) { Grupo.PROTEINA -> proteina; Grupo.CARBOHIDRATO -> carbohidrato; Grupo.GRASA -> grasa; Grupo.VERDURA -> verdura }
    operator fun plus(o: Cuenta) = Cuenta(proteina + o.proteina, carbohidrato + o.carbohidrato, grasa + o.grasa, verdura + o.verdura)
    operator fun minus(o: Cuenta) = Cuenta(proteina - o.proteina, carbohidrato - o.carbohidrato, grasa - o.grasa, verdura - o.verdura)
    operator fun times(k: Double) = Cuenta(proteina * k, carbohidrato * k, grasa * k, verdura * k)
    /** Calorías aproximadas. La verdura no se cuenta. */
    val kcal: Int get() = (proteina * 34 * 4 + carbohidrato * PlanDieta.KCAL_MANO + grasa * 14 * 9).roundToInt()

    companion object {
        fun de(g: Grupo, n: Double) = Cuenta(if (g == Grupo.PROTEINA) n else 0.0, if (g == Grupo.CARBOHIDRATO) n else 0.0, if (g == Grupo.GRASA) n else 0.0, if (g == Grupo.VERDURA) n else 0.0)
        fun de(m: Manos) = Cuenta(m.proteina.toDouble(), m.carbohidrato.toDouble(), m.grasa.toDouble(), m.verdura.toDouble())
    }
}

/**
 * Un alimento y lo que pesa una porción suya (una palma, una mano, un pulgar o un puño, según su grupo).
 * [crudo] es como se pesa antes de cocinar o tal cual viene; [hecho], ya cocinado, si cambia.
 */
data class Alimento(
    val id: String, val nombre: String, val grupo: Grupo, /** Lo que suma una porción, con lo que trae de los otros grupos. */ val aporta: Cuenta,
    val crudo: Double, val hecho: Double?, val comoCrudo: String, val comoHecho: String,
    /** Cómo se ve una porción: «1 grande», «unas 20». */ val medida: String,
    /** Lo máximo que tiene sentido poner en un plato, en porciones. */ val tope: Double,
    /** Cuánta porción enseña el dibujo. */ val dibujo: Double = 1.0,
    /** El salto más pequeño que se puede servir: un huevo, media cucharada. */ val paso: Double = 0.25,
    val piezas: Double? = null, val pieza: String = "", val piezasNombre: String = "", val propio: Boolean = false,
) {
    fun pesoCrudo(porciones: Double) = redondo(crudo * porciones)
    fun pesoHecho(porciones: Double) = hecho?.let { redondo(it * porciones) }

    /** «2 huevos», «½ aguacate», «1½ latas». Nulo si no se cuenta por piezas. */
    fun enPiezas(porciones: Double): String? {
        val n = piezas?.let { it * porciones } ?: return medida.takeIf { it.isNotEmpty() && porciones == 1.0 }?.replaceFirstChar(Char::lowercase)
        val t = fraccion(n) ?: return null
        return "$t ${if (n <= 1.05) pieza else piezasNombre}"
    }

    private fun redondo(g: Double): Int = if (g < 30) g.roundToInt().coerceAtLeast(1) else (g / 5).roundToInt() * 5

    companion object {
        /** Con cuartos, como se dice en la cocina. Nulo si no llega a un cuarto. */
        fun fraccion(n: Double): String? {
            val cuartos = (n * 4).roundToInt(); val e = cuartos / 4
            val f = when (cuartos % 4) { 1 -> "¼"; 2 -> "½"; 3 -> "¾"; else -> "" }
            return when { cuartos == 0 -> null; e == 0 -> f; else -> "$e$f" }
        }

        /** Lo que trae de otro grupo se cuenta de media en media porción, y solo si llega. */
        internal fun deMedias(x: Double): Double = floor(x * 2 + 0.39) / 2

        /**
         * Un alimento de Fran, con los datos de la etiqueta por 100 g. [queda] es lo que pesan, ya cocinados, 100 g en crudo.
         * Nulo si no tiene bastante de su grupo para medirlo así.
         */
        fun propio(id: String, nombre: String, grupo: Grupo, proteina: Double, carbohidrato: Double, grasa: Double, queda: Int?): Alimento? {
            val suyo = when (grupo) { Grupo.PROTEINA -> proteina; Grupo.CARBOHIDRATO -> carbohidrato; Grupo.GRASA -> grasa; Grupo.VERDURA -> 0.0 }
            if (grupo != Grupo.VERDURA && suyo < MINIMO) return null
            val gramos = if (grupo == Grupo.VERDURA) PUNO else grupo.gramos * 100 / suyo
            fun parte(g: Grupo, x: Double) = when { grupo == Grupo.VERDURA -> 0.0; g == grupo -> 1.0; else -> deMedias(x * gramos / 100 / g.gramos) }
            val aporta = Cuenta(parte(Grupo.PROTEINA, proteina), parte(Grupo.CARBOHIDRATO, carbohidrato), parte(Grupo.GRASA, grasa), if (grupo == Grupo.VERDURA) 1.0 else 0.0)
            return Alimento(id, nombre, grupo, aporta, gramos, queda?.let { gramos * it / 100 }, if (queda != null) "en crudo" else "", if (queda != null) "cocinado" else "", "", 3.0, propio = true, paso = if (grupo == Grupo.GRASA || grupo == Grupo.VERDURA) 0.5 else 0.25)
        }

        private const val PUNO = 150.0
        /** Menos de esto por 100 g daría porciones de más de medio kilo. */
        const val MINIMO = 6.0
    }
}

enum class Momento(val texto: String, val letra: Char) { DESAYUNO("Desayuno", 'D'), COMIDA("Comida", 'C'), MERIENDA("Merienda", 'M'), CENA("Cena", 'N') }

/** Un alimento y cuántas porciones suyas lleva el plato. */
data class Ingrediente(val alimento: Alimento, val porciones: Double) {
    val cuenta: Cuenta get() = alimento.aporta * porciones
}

data class Plato(val id: String, val nombre: String, val momentos: Set<Momento>, val ingredientes: List<Ingrediente>, val nota: String = "", val propio: Boolean = false) {
    val cuenta: Cuenta get() = ingredientes.fold(Cuenta()) { a, i -> a + i.cuenta }
    /** El alimento que manda en un grupo, para no repetir. */
    fun principal(g: Grupo): String? = ingredientes.filter { it.alimento.grupo == g }.maxByOrNull { it.porciones }?.alimento?.id
    fun con(porciones: List<Double>) = copy(ingredientes = ingredientes.mapIndexed { i, x -> x.copy(porciones = porciones[i]) })
}

/** El repositorio entero: lo que trae la app y lo que añade Fran. */
class Catalogo(val alimentos: List<Alimento>, val platos: List<Plato>) {
    private val porId = alimentos.associateBy { it.id }
    private val platosPorId = platos.associateBy { it.id }
    fun alimento(id: String) = porId[id]
    fun plato(id: String) = platosPorId[id]

    companion object {
        /** «arroz:2,pollo:1.5». Se pierde lo que ya no exista. */
        fun leerIngredientes(texto: String, alimento: (String) -> Alimento?): List<Ingrediente> = texto.split(",").filter { it.isNotBlank() }.mapNotNull { x ->
            val (id, n) = x.split(":"); alimento(id)?.let { Ingrediente(it, n.toDouble()) }
        }

        fun escribirIngredientes(lista: List<Ingrediente>) = lista.joinToString(",") { "${it.alimento.id}:${it.porciones}" }
        fun momentos(letras: String) = Momento.entries.filter { it.letra in letras }.toSet()

        private val base: Catalogo by lazy {
            val alimentos = lineas("alimentos").map { l ->
                val c = l.split("|")
                Alimento(
                    c[0], c[1], Grupo.de(c[2]), Cuenta(c[3].toDouble(), c[4].toDouble(), c[5].toDouble(), c[6].toDouble()), c[7].toDouble(), c[8].toDoubleOrNull(), c[9], c[10], c[11],
                    c[12].toDouble(), c[13].toDouble(), c[14].toDouble(), c[15].toDoubleOrNull(), c[16], c[17],
                )
            }
            val porId = alimentos.associateBy { it.id }
            Catalogo(alimentos, lineas("platos").map { l -> val c = l.split("|"); Plato(c[0], c[1], momentos(c[2]), leerIngredientes(c[3], porId::get), c[4]) })
        }

        private fun lineas(archivo: String): List<String> = Catalogo::class.java.getResourceAsStream("/comida/$archivo.txt")!!.bufferedReader().use { it.readLines() }.filter { it.isNotBlank() }

        /** El catálogo de la app con lo de Fran delante. */
        fun con(alimentos: List<Alimento> = emptyList(), platos: (Catalogo) -> List<Plato> = { emptyList() }): Catalogo {
            val todos = Catalogo(alimentos + base.alimentos, base.platos)
            return Catalogo(todos.alimentos, platos(todos) + base.platos)
        }
    }
}
