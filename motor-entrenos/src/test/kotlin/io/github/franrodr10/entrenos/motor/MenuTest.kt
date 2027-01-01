package io.github.franrodr10.entrenos.motor

import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs

class MenuTest {
    private val cat = Catalogo.con()
    private fun cierto(que: String, si: Boolean) = assertTrue(si, que)
    private val lunes = LocalDate.of(2027, 1, 4)

    @Test fun `el catalogo es grande y esta entero`() {
        assertTrue(cat.alimentos.size >= 110); assertTrue(cat.platos.size >= 600)
        assertEquals(cat.platos.size, cat.platos.map { it.id }.toSet().size); assertEquals(cat.platos.size, cat.platos.map { it.nombre }.toSet().size)
        cat.platos.forEach { p ->
            cierto(p.nombre, p.ingredientes.size >= 2 && p.momentos.isNotEmpty())
            cierto(p.nombre, p.cuenta.proteina >= 0.5 && p.cuenta.carbohidrato >= 0.2)
            p.ingredientes.forEach { cierto("${p.nombre}: ${it.alimento.nombre}", it.porciones > 0 && it.porciones <= it.alimento.tope + 1e-6) }
        }
        Momento.entries.forEach { m -> cierto(m.texto, cat.platos.count { m in it.momentos } >= 60) }
        Grupo.entries.forEach { g -> cierto(g.texto, cat.alimentos.count { it.grupo == g } >= 15) }
    }

    @Test fun `arroz y pollo con los gramos en crudo y cocinados`() {
        val p = cat.plato("arroz-con-pollo-y-brocoli")!!; val (pollo, arroz) = p.ingredientes
        assertEquals(225, pollo.alimento.pesoCrudo(1.5)); assertEquals(165, pollo.alimento.pesoHecho(1.5))
        assertEquals(110, arroz.alimento.pesoCrudo(2.0)); assertEquals(310, arroz.alimento.pesoHecho(2.0))
        assertEquals(Cuenta(1.5, 2.0, 1.0, 1.0), p.cuenta)
    }

    @Test fun `las piezas se dicen como en la cocina`() {
        assertEquals("2 huevos", cat.alimento("huevos")!!.enPiezas(0.4)); assertEquals("1 huevo", cat.alimento("huevos")!!.enPiezas(0.2))
        assertEquals("½ aguacate", cat.alimento("aguacate")!!.enPiezas(1.0)); assertEquals("¼ aguacate", cat.alimento("aguacate")!!.enPiezas(0.5))
        assertEquals("1½ cucharadas", cat.alimento("aceite")!!.enPiezas(1.5)); assertEquals("2 latas", cat.alimento("atun_lata")!!.enPiezas(0.8))
        assertEquals("1 cacito", cat.alimento("proteina")!!.enPiezas(2.0 / 3)); assertNull(cat.alimento("arroz")!!.enPiezas(2.0))
    }

    @Test fun `el reparto suma lo del dia y no pone grasa antes de entrenar`() {
        for (p in 4..6) for (c in 4..14) for (g in 4..7) for (previa in listOf(null, Momento.DESAYUNO, Momento.MERIENDA)) {
            val dia = DiaComida(Manos(p, c, g, if (previa == null) 4 else 3), previa, false); val r = Menu.reparto(dia)
            assertEquals(Cuenta.de(dia.manos), r.values.fold(Cuenta(), Cuenta::plus)); previa?.let { assertEquals(0.0, r.getValue(it).grasa) }
        }
        assertEquals(Momento.DESAYUNO, DiaComida.previa(LocalTime.of(11, 0))); assertEquals(Momento.MERIENDA, DiaComida.previa(LocalTime.of(19, 30))); assertNull(DiaComida.previa(null))
    }

    /** Lo importante: con planes distintos y muchos días, el menú cuadra con las porciones. */
    @Test fun `el menu de cada dia cuadra con las porciones`() {
        var peor = 0.0; var malos = 0; var dias = 0; var mucho = 0
        for (peso in listOf(70.0, 78.0, 85.0, 95.0)) {
            val plan = PlanDieta.calcular(peso, peso - 5, Fase.BAJADA); val hechos = mutableMapOf<LocalDate, Map<Momento, Plato>>()
            for (n in 0L until 28) {
                val f = lunes.plusDays(n); val entreno = n % 7 in listOf(0L, 1L, 3L, 5L)
                val dia = DiaComida(if (entreno) plan.entreno else plan.descanso, if (!entreno) null else if (n % 7 == 5L) Momento.DESAYUNO else Momento.MERIENDA, false)
                val menu = Menu.proponer(dia, f, cat, emptySet(), Menu.Historia(hechos)); hechos[f] = menu; dias++
                val t = menu.values.fold(Cuenta()) { a, p -> a + p.cuenta }; val m = Cuenta.de(dia.manos)
                val e = listOf(abs(t.proteina - m.proteina), abs(t.carbohidrato - m.carbohidrato), abs(t.grasa - m.grasa), (m.verdura - t.verdura).coerceAtLeast(0.0)).max(); peor = maxOf(peor, e); if (e > 0.26) { malos++; println("$f $dia $t ${menu.values.map { it.nombre }}") }
                menu.values.forEach { p -> p.ingredientes.forEach { i -> if (i.alimento.pesoCrudo(i.porciones) > 600) { mucho++; println("mucho: ${p.nombre} ${i.alimento.nombre} ${i.alimento.pesoCrudo(i.porciones)}") } } }
                dia.previa?.let { cierto("grasa antes de entrenar: ${menu.getValue(it).nombre}", menu.getValue(it).cuenta.grasa <= 1.0) }
                if (peso == 85.0 && n < 7) menu.forEach { (mo, p) -> println("$f ${mo.texto}: ${p.nombre} · ${p.ingredientes.joinToString { "${it.alimento.nombre} ${it.alimento.pesoCrudo(it.porciones)}${it.alimento.pesoHecho(it.porciones)?.let { h -> "/$h" } ?: ""}" }} ${p.cuenta}") }
            }
            // Ningún plato se repite en tres días
            hechos.forEach { (f, m) -> (1L..3L).forEach { k -> assertTrue(m.values.none { p -> hechos[f.plusDays(k)]?.values?.any { it.id == p.id } == true }) } }
        }
        println("$dias días, peor $peor, flojos $malos, raciones enormes $mucho"); cierto("peor $peor", peor <= 0.51); cierto("flojos $malos", malos <= dias / 20); assertEquals(0, mucho)
    }

    @Test fun `cambiar una comida no mueve las demas y sigue cuadrando`() {
        val dia = DiaComida(Manos(5, 9, 5, 3), Momento.MERIENDA, false); val menu = Menu.proponer(dia, lunes, cat, emptySet(), Menu.Historia(emptyMap())); var bien = 0; val opciones = cat.platos.filter { Momento.CENA in it.momentos }
        opciones.forEach { p -> val n = Menu.cambiar(dia, menu, Momento.CENA, p); if (Menu.desvio(n.cuenta, Menu.hueco(dia, menu, Momento.CENA)) <= 0.8) bien++ }
        println("encajan $bien de ${opciones.size}"); assertTrue(bien > opciones.size * 8 / 10)
    }

    @Test fun `los favoritos salen mas y otra vuelta da otro menu`() {
        val dia = DiaComida(Manos(5, 9, 5, 3), Momento.MERIENDA, false); val fav = setOf("arroz-con-pollo-y-brocoli", "lentejas-con-atun", "bol-de-avena-proteico", "salmon-con-arroz-y-brocoli")
        fun veces(f: Set<String>): Int { val h = mutableMapOf<LocalDate, Map<Momento, Plato>>(); return (0L until 28).sumOf { n -> val m = Menu.proponer(dia, lunes.plusDays(n), cat, f, Menu.Historia(h)); h[lunes.plusDays(n)] = m; m.values.count { it.id in fav } } }
        val con = veces(fav); val sin = veces(emptySet()); println("favoritos: $con frente a $sin"); assertTrue(con >= 8 && con > sin * 2)
        val a = Menu.proponer(dia, lunes, cat, emptySet(), Menu.Historia(emptyMap())); val b = Menu.proponer(dia, lunes, cat, emptySet(), Menu.Historia(emptyMap()), vuelta = 1)
        assertEquals(a, Menu.proponer(dia, lunes, cat, emptySet(), Menu.Historia(emptyMap()))); assertTrue(a.values.map { it.id } != b.values.map { it.id })
    }

    @Test fun `la cena fuera deja esa comida libre`() {
        val dia = DiaComida(Manos(5, 9, 5, 3), Momento.MERIENDA, true); val menu = Menu.proponer(dia, lunes, cat, emptySet(), Menu.Historia(emptyMap()))
        assertEquals(setOf(Momento.DESAYUNO, Momento.COMIDA, Momento.MERIENDA), menu.keys)
        assertTrue(menu.values.fold(Cuenta()) { a, p -> a + p.cuenta }.carbohidrato <= 7.0)
    }

    @Test fun `un alimento propio sale de su etiqueta`() {
        val pan = Alimento.propio("x", "Pan de centeno", Grupo.CARBOHIDRATO, 8.5, 48.0, 3.3, null)!!
        assertEquals(95, pan.pesoCrudo(1.0)); assertEquals(Cuenta(0.0, 1.0, 0.0, 0.0), pan.aporta); assertNull(pan.pesoHecho(1.0))
        val codillo = Alimento.propio("y", "Costilla", Grupo.PROTEINA, 17.0, 0.0, 20.0, 70)!!
        assertEquals(200, codillo.pesoCrudo(1.0)); assertEquals(140, codillo.pesoHecho(1.0)); assertEquals(3.0, codillo.aporta.grasa)
        assertNull(Alimento.propio("z", "Caldo", Grupo.PROTEINA, 1.0, 0.0, 0.0, null)); assertNotNull(Alimento.propio("v", "Kale", Grupo.VERDURA, 3.0, 4.0, 1.0, null))
    }

    @Test fun `un plato propio se guarda y se lee igual`() {
        val mio = Plato("mio-1", "Mi bol", setOf(Momento.CENA), listOf(Ingrediente(cat.alimento("arroz")!!, 1.5), Ingrediente(cat.alimento("huevos")!!, 0.6)), propio = true)
        val c = Catalogo.con { base -> listOf(mio.copy(ingredientes = Catalogo.leerIngredientes(Catalogo.escribirIngredientes(mio.ingredientes), base::alimento))) }
        assertEquals(mio, c.platos.first()); assertEquals(mio, c.plato("mio-1"))
    }
}
