package io.github.franrodr10.entrenos.motor

import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Lo que define la comida de un día: las manos, la comida de antes de entrenar y si se cena fuera. */
data class DiaComida(val manos: Manos, val previa: Momento?, val cenaFuera: Boolean) {
    val firma get() = "${manos.proteina},${manos.carbohidrato},${manos.grasa},${manos.verdura}|${previa?.letra ?: ""}|${if (cenaFuera) "F" else ""}"
    val momentos get() = Momento.entries.filter { it != Momento.CENA || !cenaFuera }

    companion object {
        /** Lo último que se come antes de la primera sesión: si es por la mañana, el desayuno; si no, la merienda. */
        fun previa(primera: LocalTime?): Momento? = when { primera == null -> null; primera < LocalTime.of(16, 0) -> Momento.DESAYUNO; else -> Momento.MERIENDA }
    }
}

object Menu {
    /** Reparte el día entre las comidas, de media en media. Antes de entrenar no va grasa. */
    fun reparto(dia: DiaComida): Map<Momento, Cuenta> {
        val entreno = dia.previa != null
        fun pesos(d: Double, c: Double, m: Double, n: Double) = mapOf(Momento.DESAYUNO to d, Momento.COMIDA to c, Momento.MERIENDA to m, Momento.CENA to n)
        val proteina = pesos(0.2, 0.3, 0.2, 0.3)
        val hidratos = if (entreno) pesos(0.22, 0.33, 0.17, 0.28) else pesos(0.23, 0.38, 0.12, 0.27)
        val grasa = (if (entreno) pesos(0.28, 0.34, 0.1, 0.28) else pesos(0.25, 0.3, 0.18, 0.27)).mapValues { (m, x) -> if (m == dia.previa) 0.0 else x }
        val verdura = pesos(0.0, 0.5, 0.0, 0.5)
        val p = medias(dia.manos.proteina, proteina); val c = medias(dia.manos.carbohidrato, hidratos); val g = medias(dia.manos.grasa, grasa); val v = medias(dia.manos.verdura, verdura)
        return dia.momentos.associateWith { Cuenta(p.getValue(it), c.getValue(it), g.getValue(it), v.getValue(it)) }
    }

    /** Medias porciones que suman justo [total], lo más parecidas posible a los pesos. */
    private fun medias(total: Int, pesos: Map<Momento, Double>): Map<Momento, Double> {
        val suma = pesos.values.sum(); val exacto = pesos.mapValues { it.value / suma * total * 2 }; val r = exacto.mapValues { floor(it.value).toInt() }.toMutableMap()
        exacto.entries.filter { it.value > 0 }.sortedByDescending { it.value - floor(it.value) }.take(total * 2 - r.values.sum()).forEach { r.merge(it.key, 1, Int::plus) }
        return r.mapValues { it.value / 2.0 }
    }

    /** Lo lejos que queda un plato de lo que toca. Pasarse de verdura casi no importa. */
    fun desvio(tiene: Cuenta, toca: Cuenta): Double {
        val d = tiene - toca
        return abs(d.proteina) * 1.2 + abs(d.carbohidrato) + abs(d.grasa) * 0.9 + if (d.verdura < 0) -d.verdura * 0.5 else d.verdura * 0.08
    }

    /** Cambia las cantidades de un plato, no lo que lleva, para acercarlo a lo que toca. */
    fun ajustar(plato: Plato, toca: Cuenta): Plato {
        val base = plato.ingredientes; val q = base.map { it.porciones }.toMutableList()
        repeat(4) {
            for (g in Grupo.entries) {
                val suyos = base.indices.filter { base[it].alimento.grupo == g }; if (suyos.isEmpty()) continue
                val total = base.indices.sumOf { base[it].alimento.aporta[g] * q[it] }; val propio = suyos.sumOf { base[it].alimento.aporta[g] * q[it] }
                val k = ((toca[g] - (total - propio)) / propio).coerceIn(0.3, 3.0)
                suyos.forEach { q[it] = (q[it] * k).coerceIn(minimo(base[it]), base[it].alimento.tope) }
            }
        }
        val ideal = q.toList()
        base.indices.forEach { q[it] = aPaso(q[it], base[it]) }
        return plato.con(afinar(base, q, ideal) { desvio(it, toca) })
    }

    /** Lo menos que se pone de algo sin que deje de ser ese plato. */
    private fun minimo(i: Ingrediente) = maxOf(i.alimento.paso, i.porciones * 0.4)
    private fun aPaso(n: Double, i: Ingrediente): Double = ((n / i.alimento.paso).roundToInt().coerceAtLeast(1) * i.alimento.paso).let { if (it > i.alimento.tope + 1e-6) floor(i.alimento.tope / i.alimento.paso + 1e-6) * i.alimento.paso else it }

    /** Mueve un salto cada vez, mientras mejore. [ideal] evita que todo el ajuste caiga en un solo ingrediente. */
    private fun afinar(base: List<Ingrediente>, desde: List<Double>, ideal: List<Double>, error: (Cuenta) -> Double): List<Double> {
        val q = desde.toMutableList()
        fun total() = base.indices.fold(Cuenta()) { a, i -> a + base[i].alimento.aporta * q[i] }
        fun nota() = error(total()) + base.indices.sumOf { abs(q[it] - ideal[it]) } * 0.04
        var mejor = nota()
        repeat(40) {
            var cambio: Pair<Int, Double>? = null
            for (i in base.indices) for (s in listOf(-1, 1)) {
                val antes = q[i]; val n = antes + s * base[i].alimento.paso
                if (n < minimo(base[i]) - 1e-6 || n > base[i].alimento.tope + 1e-6) continue
                q[i] = n; val x = nota(); q[i] = antes
                if (x < mejor - 1e-6) { mejor = x; cambio = i to n }
            }
            val (i, n) = cambio ?: return q
            q[i] = n
        }
        return q
    }

    /** Ajusta el día entero a la vez: lo que le falta a una comida lo pone otra. */
    fun cuadrar(dia: DiaComida, platos: Map<Momento, Plato>): Map<Momento, Plato> {
        val toca = reparto(dia); val total = toca.values.fold(Cuenta(), Cuenta::plus)
        val orden = platos.keys.toList(); val listos = orden.associateWith { ajustar(platos.getValue(it), toca.getValue(it)) }
        val base = orden.flatMap { listos.getValue(it).ingredientes }; val q = base.map { it.porciones }; val trozos = mutableMapOf<Momento, IntRange>()
        var n = 0; orden.forEach { m -> val k = listos.getValue(m).ingredientes.size; trozos[m] = n until n + k; n += k }
        val original = orden.flatMap { m -> platos.getValue(m).ingredientes }
        val r = afinar(original, q, q) { desvio(it, total) }
        return orden.associateWith { m -> listos.getValue(m).con(trozos.getValue(m).map { r[it] }) }
    }

    /** Lo que se ha comido o está previsto esos días, para no repetir. */
    class Historia(val dias: Map<LocalDate, Map<Momento, Plato>>)

    /**
     * Elige los platos de un día y sus cantidades. Siempre da lo mismo para el mismo día y los mismos datos; [vuelta] pide otra propuesta.
     * Los [fijos] son los que ha elegido Fran.
     */
    fun proponer(dia: DiaComida, fecha: LocalDate, catalogo: Catalogo, favoritos: Set<String>, historia: Historia, fijos: Map<Momento, Plato> = emptyMap(), vuelta: Int = 0, evitar: Set<String> = emptySet()): Map<Momento, Plato> {
        val toca = reparto(dia); val elegidos = mutableMapOf<Momento, Plato>(); fijos.forEach { (m, p) -> if (m in toca) elegidos[m] = p }
        var debe = Cuenta()
        fijos.forEach { (m, p) -> toca[m]?.let { debe += it - ajustar(p, it).cuenta.sinPasarseDeVerdura(it) } }
        for (m in listOf(Momento.COMIDA, Momento.CENA, Momento.DESAYUNO, Momento.MERIENDA)) {
            if (m in elegidos || m !in toca) continue
            val meta = (toca.getValue(m) + debe).let { Cuenta(it.proteina.coerceAtLeast(0.5), it.carbohidrato.coerceAtLeast(0.5), if (m == dia.previa) 0.0 else it.grasa.coerceAtLeast(0.0), it.verdura.coerceAtLeast(0.0)) }
            val ayer = historia.dias[fecha.minusDays(1)]?.get(m)
            val mejor = catalogo.platos.filter { m in it.momentos && it.id !in evitar }.map { p -> p to ajustar(p, meta) }.minBy { (p, a) ->
                var nota = desvio(a.cuenta, meta) * 1.6
                (1L..6L).firstOrNull { n -> historia.dias[fecha.minusDays(n)]?.values?.any { it.id == p.id } == true || historia.dias[fecha.plusDays(n)]?.values?.any { it.id == p.id } == true }?.let { nota += if (it <= 3) 3.0 else 1.5 }
                elegidos.values.forEach { e -> if (e.principal(Grupo.PROTEINA) == p.principal(Grupo.PROTEINA)) nota += 0.8; if (m == Momento.CENA && e.principal(Grupo.CARBOHIDRATO) == p.principal(Grupo.CARBOHIDRATO)) nota += 0.4 }
                if (ayer != null && ayer.principal(Grupo.PROTEINA) == p.principal(Grupo.PROTEINA)) nota += 0.5
                if (p.id in favoritos) nota -= 1.2
                // Los platos con su receta van antes que las combinaciones sueltas.
                if (p.nota.isNotEmpty() || p.propio) nota -= 0.25
                nota + azar(fecha.toEpochDay() * 31 + m.ordinal + vuelta * 7919L, p.id)
            }
            elegidos[m] = mejor.first; debe = meta - mejor.second.cuenta.sinPasarseDeVerdura(meta)
        }
        return cuadrar(dia, dia.momentos.associateWith { elegidos.getValue(it) })
    }

    private fun Cuenta.sinPasarseDeVerdura(toca: Cuenta) = copy(verdura = minOf(verdura, toca.verdura))

    /** Cambia solo una comida: se ajusta a lo que dejan libre las demás, que se quedan como estaban. */
    fun cambiar(dia: DiaComida, actual: Map<Momento, Plato>, momento: Momento, nuevo: Plato): Plato = ajustar(nuevo, hueco(dia, actual, momento))

    /** Lo que le queda a una comida cuando las demás ya están puestas. */
    fun hueco(dia: DiaComida, actual: Map<Momento, Plato>, momento: Momento): Cuenta {
        val toca = reparto(dia); val suyo = toca[momento] ?: return Cuenta()
        val resto = toca.filterKeys { it != momento }.entries.fold(Cuenta()) { a, (m, c) -> a + c - (actual[m]?.cuenta?.sinPasarseDeVerdura(c) ?: c) }
        return (suyo + resto).let { Cuenta(it.proteina.coerceAtLeast(0.5), it.carbohidrato.coerceAtLeast(0.5), it.grasa.coerceAtLeast(0.0), it.verdura.coerceAtLeast(0.0)) }
    }

    /** Un número entre 0 y 0,8 que siempre sale igual para el mismo día y plato. */
    private fun azar(semilla: Long, id: String): Double {
        var x = semilla * -7046029254386353131L + id.hashCode() * 2654435761L
        x = (x xor (x ushr 30)) * -4658895280553007687L; x = (x xor (x ushr 27)) * -7723592293110705685L; x = x xor (x ushr 31)
        return (x ushr 11).toDouble() / (1L shl 53) * 0.8
    }
}
