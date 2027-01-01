package io.github.franrodr10.entrenos.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.franrodr10.comun.Apartado
import io.github.franrodr10.comun.Contador
import io.github.franrodr10.comun.MARGEN
import io.github.franrodr10.comun.Secundario
import io.github.franrodr10.entrenos.Datos
import io.github.franrodr10.entrenos.FilaPlato
import io.github.franrodr10.entrenos.ModeloVista
import io.github.franrodr10.entrenos.diaConArticulo
import io.github.franrodr10.entrenos.motor.Alimento
import io.github.franrodr10.entrenos.motor.Catalogo
import io.github.franrodr10.entrenos.motor.Cuenta
import io.github.franrodr10.entrenos.motor.Grupo
import io.github.franrodr10.entrenos.motor.Ingrediente
import io.github.franrodr10.entrenos.motor.Menu
import io.github.franrodr10.entrenos.motor.Momento
import io.github.franrodr10.entrenos.motor.Plato
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

private const val FAVORITOS = "Favoritos"
private const val MIOS = "Míos"

/** El catálogo entero: primero los favoritos, luego los de Fran y luego el resto. */
@Composable
internal fun Platos(d: Datos, modelo: ModeloVista, abrir: (Encima) -> Unit) {
    var buscar by rememberSaveable { mutableStateOf("") }
    var filtro by rememberSaveable { mutableStateOf<String?>(null) }
    val lista = remember(d.catalogo, d.favoritos, buscar, filtro) {
        d.catalogo.platos.filter { p -> (when (filtro) { null -> true; FAVORITOS -> p.id in d.favoritos; MIOS -> p.propio; else -> p.momentos.any { it.texto == filtro } }) && busca(buscar, p.nombre + " " + p.ingredientes.joinToString(" ") { it.alimento.nombre }) }
            .sortedWith(compareBy({ it.id !in d.favoritos }, { !it.propio }, { filtro == null && Momento.COMIDA !in it.momentos }))
    }
    LazyColumn(Modifier.fillMaxSize().imePadding().testTag("platos"), contentPadding = PaddingValues(bottom = 32.dp)) {
        item(key = "arriba") {
            Column(Modifier.padding(top = 12.dp), Arrangement.spacedBy(4.dp)) {
                Buscador(buscar, "Busca un plato o un ingrediente", Modifier.padding(horizontal = MARGEN)) { buscar = it }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = MARGEN), Arrangement.spacedBy(8.dp)) {
                    (listOf(FAVORITOS) + Momento.entries.map { it.texto } + MIOS).forEach { f -> FilterChip(filtro == f, { filtro = if (filtro == f) null else f }, { Text(f) }) }
                }
                Row(Modifier.fillMaxWidth().padding(start = MARGEN, end = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Secundario(if (lista.size == 1) "1 plato" else "${lista.size} platos", Modifier.weight(1f))
                    TextButton({ abrir(Encima.EditarPlato(null)) }) { Icon(Icons.Filled.Add, null); Text("Añadir uno mío", Modifier.padding(start = 6.dp)) }
                }
            }
        }
        if (lista.isEmpty()) item(key = "nada") {
            Secundario(when { filtro == FAVORITOS && buscar.isEmpty() -> "Toca la estrella de un plato y saldrá aquí, y el primero en la lista."; filtro == MIOS && buscar.isEmpty() -> "Aún no has añadido ninguno."; else -> "No hay ninguno con eso. Puedes añadirlo tú." }, Modifier.padding(horizontal = MARGEN, vertical = 20.dp))
        }
        items(lista, key = { it.id }) { p ->
            FilaPlatoCatalogo(p, p.id in d.favoritos, { modelo.hacer { favorito(p.id, it) } }, { abrir(Encima.Plato(p.id)) })
            HorizontalDivider(Modifier.padding(horizontal = MARGEN), color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

/** La cabecera de las pantallas que se abren encima. */
@Composable
internal fun Cabecera(titulo: String, cerrar: () -> Unit, alFinal: @Composable () -> Unit = {}) = Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    IconButton(cerrar) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
    Text(titulo, Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge); alFinal()
}

/** Un plato entero. Si se abre desde el menú, con las cantidades de ese día. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VerPlato(d: Datos, modelo: ModeloVista, que: Encima.Plato, abrir: (Encima) -> Unit, cerrar: () -> Unit) {
    val servido = que.fecha?.let { f -> d.menu(LocalDate.parse(f))[Momento.valueOf(que.momento!!)]?.takeIf { it.id == que.id } }
    val p = servido ?: d.catalogo.plato(que.id)
    if (p == null) { LaunchedEffect(Unit) { cerrar() }; return }
    val catalogo = d.catalogo.plato(p.id); val mio = d.misPlatos.firstOrNull { it.clave == p.id }
    var borrar by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).testTag("plato").padding(bottom = 32.dp)) {
        Cabecera(p.nombre, cerrar) { Estrella(p.nombre, p.id in d.favoritos) { modelo.hacer { favorito(p.id, it) } } }
        Column(Modifier.padding(horizontal = MARGEN), Arrangement.spacedBy(10.dp)) {
            Text(p.cuenta.texto(), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
            Secundario("Unas ${p.cuenta.kcal} kcal." + if (servido != null) " Cantidades para ${cualComida(Momento.valueOf(que.momento!!), LocalDate.parse(que.fecha), d.hoy)}." else " En tu menú, las cantidades se ajustan a lo que toque ese día.")
            p.ingredientes.chunked(2).forEach { fila ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                    fila.forEach { i ->
                        Column(Modifier.weight(1f).padding(bottom = 6.dp).semantics(mergeDescendants = true) {}) {
                            Dibujo(i.alimento, Modifier.fillMaxWidth().aspectRatio(1.25f).clip(MaterialTheme.shapes.medium), 2)
                            Text(i.alimento.nombre, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleMedium)
                            i.alimento.enPiezas(i.porciones)?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                            i.alimento.pesos(i.porciones).split(" · ").forEach { Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            Secundario("Cuenta ${i.cuenta.texto(" y ")}")
                        }
                    }
                    if (fila.size == 1) Box(Modifier.weight(1f))
                }
            }
            if (p.nota.isNotEmpty()) Text(p.nota, style = MaterialTheme.typography.bodyLarge)
            if (servido == null && catalogo != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                p.momentos.filter { it in d.menu(d.hoy) }.forEach { m -> FilledTonalButton({ modelo.ponerPlato(d.hoy, m, p.id, "Puesto en ${cualComida(m, d.hoy, d.hoy)}."); cerrar() }) { Text("Ponerlo hoy de ${m.texto.lowercase()}") } }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (mio != null) { TextButton({ abrir(Encima.EditarPlato(p.id)) }) { Text("Cambiar el plato") }; TextButton({ borrar = true }) { Text("Borrar") } }
                else if (catalogo != null) TextButton({ abrir(Encima.EditarPlato(p.id, copia = true)) }) { Text("Hacer mi versión") }
            }
        }
    }
    if (borrar && mio != null) AlertDialog({ borrar = false }, title = { Text("¿Borrar «${mio.nombre}»?") }, text = { Text("Donde ya esté puesto en el menú, se queda.") }, confirmButton = { TextButton({ borrar = false; modelo.hacer { borrarPlato(mio) }; cerrar() }) { Text("Borrar") } }, dismissButton = { TextButton({ borrar = false }) { Text("Cancelar") } })
}

/** «la cena de hoy», «el desayuno del sábado 2». */
private fun cualComida(m: Momento, dia: LocalDate, hoy: LocalDate) = "${if (m == Momento.DESAYUNO) "el" else "la"} ${m.texto.lowercase()} ${if (dia == hoy) "de hoy" else "d" + diaConArticulo(dia)}"

/** Elegir otro plato para una comida: cada uno sale ya con las cantidades que cuadran ese día. */
@Composable
internal fun CambiarComida(d: Datos, modelo: ModeloVista, que: Encima.Cambiar, cerrar: () -> Unit) {
    val fecha = LocalDate.parse(que.fecha); val m = Momento.valueOf(que.momento); val menu = d.menu(fecha); val dia = d.diaComida(fecha)
    var buscar by rememberSaveable { mutableStateOf("") }
    val hueco = remember(menu, dia) { dia?.let { Menu.hueco(it, menu, m) } ?: Cuenta() }
    val opciones by produceState<List<Plato>?>(null, d.catalogo, hueco, d.favoritos) {
        value = withContext(Dispatchers.Default) {
            d.catalogo.platos.filter { m in it.momentos && it.id != menu[m]?.id }.map { Menu.ajustar(it, hueco) }
                // Los favoritos primero; después los que mejor encajan, sin hilar más fino que media porción.
                .sortedWith(compareBy({ it.id !in d.favoritos }, { (Menu.desvio(it.cuenta, hueco) / 0.5).toInt() }, { !it.propio }, { it.nota.isEmpty() }))
        }
    }
    LazyColumn(Modifier.fillMaxSize().systemBarsPadding().imePadding().testTag("cambiar"), contentPadding = PaddingValues(bottom = 32.dp)) {
        item(key = "arriba") {
            Cabecera("Cambiar ${if (m == Momento.DESAYUNO) "el" else "la"} ${m.texto.lowercase()}", cerrar)
            Column(Modifier.padding(horizontal = MARGEN, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                Text("Toca ${hueco.texto(", ")}. Cada plato sale ya con sus cantidades.", style = MaterialTheme.typography.bodyLarge)
                Buscador(buscar, "Busca un plato o un ingrediente") { buscar = it }
            }
        }
        items(opciones.orEmpty().filter { p -> busca(buscar, p.nombre + " " + p.ingredientes.joinToString(" ") { it.alimento.nombre }) }, key = { it.id }) { p ->
            FilaPlatoCatalogo(p, p.id in d.favoritos, { modelo.hacer { favorito(p.id, it) } }, { modelo.ponerPlato(fecha, m, p.id, "Puesto en ${cualComida(m, fecha, d.hoy)}."); cerrar() })
            HorizontalDivider(Modifier.padding(horizontal = MARGEN), color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

/** Un plato de Fran: nombre, cuándo se come y qué lleva, con la cuenta hecha mientras lo monta. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditarPlato(d: Datos, modelo: ModeloVista, que: Encima.EditarPlato, abrir: (Encima) -> Unit, cerrar: () -> Unit) {
    val origen = que.id?.let { d.catalogo.plato(it) }; val fila = d.misPlatos.firstOrNull { it.clave == que.id && !que.copia }
    var nombre by rememberSaveable { mutableStateOf(origen?.let { if (que.copia) "${it.nombre}, a mi manera" else it.nombre }.orEmpty()) }
    var momentos by rememberSaveable { mutableStateOf(origen?.momentos?.joinToString("") { "${it.letra}" } ?: "CN") }
    var lleva by rememberSaveable { mutableStateOf(origen?.let { Catalogo.escribirIngredientes(it.ingredientes) }.orEmpty()) }
    var nota by rememberSaveable { mutableStateOf(origen?.nota.orEmpty()) }
    var eligiendo by rememberSaveable { mutableStateOf(false) }
    var pesando by rememberSaveable { mutableStateOf<String?>(null) }
    val ingredientes = remember(lleva, d.catalogo) { Catalogo.leerIngredientes(lleva, d.catalogo::alimento) }
    fun poner(lista: List<Ingrediente>) { lleva = Catalogo.escribirIngredientes(lista) }
    fun cambiar(a: Alimento, n: Double) = poner(ingredientes.map { if (it.alimento.id == a.id) it.copy(porciones = n) else it })
    if (eligiendo) {
        ElegirAlimento(d, ingredientes.map { it.alimento.id }.toSet(), { abrir(Encima.EditarAlimento(null)) }, { eligiendo = false }) { a -> poner(ingredientes + Ingrediente(a, 1.0)); eligiendo = false }
        return
    }
    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).testTag("editar-plato").padding(bottom = 32.dp)) {
        Cabecera(if (fila == null) "Un plato mío" else "Cambiar el plato", cerrar)
        Column(Modifier.padding(horizontal = MARGEN, vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(nombre, { nombre = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Nombre") }, singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Momento.entries.forEach { m -> val si = m.letra in momentos; FilterChip(si, { momentos = if (si) momentos.filter { it != m.letra } else momentos + m.letra }, { Text(m.texto) }) } }
        }
        Apartado("Lo que lleva")
        Column(Modifier.padding(horizontal = MARGEN)) {
            ingredientes.forEach { i ->
                val a = i.alimento
                Column(Modifier.fillMaxWidth()) {
                    LineaIngrediente(i) { IconButton({ poner(ingredientes - i) }) { Icon(Icons.Filled.Clear, "Quitar ${a.nombre}") } }
                    FlowRow(Modifier.padding(start = 68.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        Contador(a.nombre, "${Alimento.fraccion(i.porciones) ?: "0"} ${if (i.porciones < 1.1) a.grupo.una else a.grupo.varias}", { cambiar(a, (i.porciones - a.paso).coerceAtLeast(a.paso)) }, { cambiar(a, (i.porciones + a.paso).coerceAtMost(8.0)) })
                        TextButton({ pesando = a.id }) { Text("Poner gramos") }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            FilledTonalButton({ eligiendo = true }, Modifier.padding(top = 12.dp)) { Icon(Icons.Filled.Add, null); Text("Añadir alimento", Modifier.padding(start = 8.dp)) }
        }
        val total = ingredientes.fold(Cuenta()) { a, i -> a + i.cuenta }
        Column(Modifier.padding(horizontal = MARGEN, vertical = 16.dp), Arrangement.spacedBy(12.dp)) {
            if (ingredientes.isNotEmpty()) Text("En total: ${total.texto(", ")}. Unas ${total.kcal} kcal.", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(nota, { nota = it.take(200) }, Modifier.fillMaxWidth(), label = { Text("Cómo se hace (si quieres)") }, minLines = 2, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            val falta = when { nombre.isBlank() -> "Ponle un nombre"; momentos.isEmpty() -> "Marca cuándo te lo comes"; ingredientes.isEmpty() -> "Añade algún alimento"; else -> null }
            Button({ modelo.hacer { guardarPlato(FilaPlato(fila?.id ?: 0, nombre.trim(), momentos, lleva, nota.trim())) }; cerrar() }, Modifier.fillMaxWidth(), enabled = falta == null) { Text(falta ?: "Guardar") }
        }
    }
    ingredientes.firstOrNull { it.alimento.id == pesando }?.let { i -> PonerGramos(i, { pesando = null }) { cambiar(i.alimento, it); pesando = null } }
}

/** Para quien pesa: los gramos en crudo o ya cocinados, y la porción sale sola. */
@Composable
private fun PonerGramos(i: Ingrediente, cerrar: () -> Unit, poner: (Double) -> Unit) {
    val a = i.alimento; var cocinado by rememberSaveable { mutableStateOf(false) }; var gramos by rememberSaveable { mutableStateOf<Double?>(null) }
    val una = if (cocinado) a.hecho!! else a.crudo
    AlertDialog(
        cerrar, title = { Text(a.nombre) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (a.hecho != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { FilterChip(!cocinado, { cocinado = false }, { Text(a.comoCrudo.replaceFirstChar(Char::uppercase)) }); FilterChip(cocinado, { cocinado = true }, { Text(a.comoHecho.replaceFirstChar(Char::uppercase)) }) }
                CampoNumero("Gramos", gramos, 1.0..2000.0, Modifier.fillMaxWidth(), "g", 0) { gramos = it }
                gramos?.let { g -> Secundario("${(a.aporta * (g / una)).texto()}${if (a.hecho != null) ". ${if (cocinado) "${a.pesoCrudo(g / una)} g ${a.comoCrudo}" else "${a.pesoHecho(g / una)} g ${a.comoHecho}"}" else ""}.") }
            }
        },
        confirmButton = { TextButton({ poner(gramos!! / una) }, enabled = gramos != null) { Text("Guardar") } }, dismissButton = { TextButton(cerrar) { Text("Cancelar") } },
    )
}

@Composable
private fun ElegirAlimento(d: Datos, puestos: Set<String>, nuevo: () -> Unit, cerrar: () -> Unit, elegir: (Alimento) -> Unit) {
    androidx.activity.compose.BackHandler(onBack = cerrar)
    var buscar by rememberSaveable { mutableStateOf("") }; var grupo by rememberSaveable { mutableStateOf<Grupo?>(null) }
    val lista = d.catalogo.alimentos.filter { it.id !in puestos && (grupo == null || it.grupo == grupo) && busca(buscar, it.nombre) }
    LazyColumn(Modifier.fillMaxSize().systemBarsPadding().imePadding().testTag("elegir-alimento"), contentPadding = PaddingValues(bottom = 32.dp)) {
        item(key = "arriba") {
            Cabecera("Añadir alimento", cerrar)
            Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(4.dp)) {
                Buscador(buscar, "Busca un alimento", Modifier.padding(horizontal = MARGEN)) { buscar = it }
                FiltroGrupos(grupo) { grupo = it }
                TextButton(nuevo, Modifier.padding(horizontal = 8.dp)) { Icon(Icons.Filled.Add, null); Text("No está: añadirlo", Modifier.padding(start = 6.dp)) }
            }
        }
        items(lista, key = { it.id }) { a -> LineaIngrediente(Ingrediente(a, 1.0), Modifier.clickableFila { elegir(a) }.padding(horizontal = MARGEN)) { Text("1 ${a.grupo.una}", Modifier.width(72.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.End) } }
    }
}
