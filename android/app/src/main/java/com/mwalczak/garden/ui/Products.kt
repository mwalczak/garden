package com.mwalczak.garden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.About
import com.mwalczak.garden.data.LABEL_BACK
import com.mwalczak.garden.data.LABEL_FRONT
import com.mwalczak.garden.data.Product
import com.mwalczak.garden.data.ProductCategory
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.TREATMENT_ICON
import com.mwalczak.garden.data.Treatment
import com.mwalczak.garden.data.TreatmentEffect
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.count
import com.mwalczak.garden.data.coverOf
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.json
import com.mwalczak.garden.data.matches
import com.mwalczak.garden.data.nameOf
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.plain
import com.mwalczak.garden.data.quantity
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.short
import java.time.LocalDate
import kotlinx.serialization.Serializable

private const val HOMEMADE_ICON = "🌿"
private val Product.icon get() = if (homemade) HOMEMADE_ICON else category.icon

/** Which products the list shows: at first those that can be used. */
@Serializable
data class Stock(val category: ProductCategory? = null, val all: Boolean = false, val search: String = "")

val StockSaver = Saver<Stock, String>(save = { json.encodeToString(Stock.serializer(), it) }, restore = { json.decodeFromString(Stock.serializer(), it) })

@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.products(snapshot: Snapshot, photos: List<ShownPhoto>, stock: Stock, onStock: (Stock) -> Unit) {
    val today = LocalDate.now()
    val products = snapshot.health.products
    val inCategory = products.filter {
        (stock.category == null || it.category == stock.category) &&
            matches(it.words, stock.search.trim())
    }
    val shown = inCategory.filter { stock.all || it.available(today) }
    item("products") {
        if (products.isEmpty()) EmptyList("Zapisz, co masz w domu: nawozy, środki na mszyce i choroby grzybowe, a także własne preparaty z przepisem, np. gnojówkę z pokrzywy.")
        else FilterBar(
            stock.search, { onStock(stock.copy(search = it.take(100))) },
            // Hiding what can't be used is the usual state, so showing it is the filter.
            listOfNotNull(stock.category?.let { Criterion(it.many) { onStock(stock.copy(category = null)) } }, if (stock.all) Criterion("Także niedostępne") { onStock(stock.copy(all = false)) } else null),
            { words -> onStock(Stock(search = if (words) "" else stock.search)) }, shown.size, title = "Filtry środków",
        ) {
            Chips("Kategoria", ProductCategory.entries.map { it to it.many }, stock.category, clearable = true) { onStock(stock.copy(category = it)) }
            FilterChip(stock.all, { onStock(stock.copy(all = !stock.all)) }, { Text("Także zużyte i po terminie") })
        }
        val hidden = inCategory.size - shown.size
        if (hidden > 0) TextButton({ onStock(stock.copy(all = true)) }, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) { Text("Pokaż też zużyte i po terminie ($hidden)") }
        else if (shown.isEmpty() && products.isNotEmpty()) NothingFits({ onStock(Stock()) })
    }
    items(shown, { it.id }) { ProductRow(snapshot, photos, it, today) }
}

@Composable
private fun StateBadge(product: Product, today: LocalDate) = when {
    product.usedUpOn != null -> Badge("Zużyty")
    product.expired(today) -> Badge("Po terminie", bad = true)
    product.expiresSoon(today) -> Badge("Do ${product.expiresOn!!.short(today)}", bad = true)
    else -> {}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProductRow(snapshot: Snapshot, photos: List<ShownPhoto>, product: Product, today: LocalDate) {
    val ui = LocalUi.current
    val cover = remember(photos, product) { photos.coverOf(product) }
    val uses = snapshot.health.usesOf(product.id).size
    Row(
        Modifier.fillMaxWidth().clickable { ui.nav.open(Screen.ProductCard(product.id)) }.padding(vertical = 8.dp), Arrangement.spacedBy(12.dp),
    ) {
        if (cover != null) Thumb(cover, Modifier.size(52.dp, 68.dp))
        else Box(Modifier.size(52.dp, 68.dp).background(GreenSoft, MaterialTheme.shapes.small), Alignment.Center) { Text(product.icon, fontSize = 24.sp) }
        Column(Modifier.weight(1f)) {
            // Beside the name, or below it where there is no room.
            FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(product.name, style = MaterialTheme.typography.titleMedium)
                StateBadge(product, today)
            }
            val facts = listOf(
                product.purpose ?: if (product.homemade) "Własny preparat" else product.category.label,
                listOfNotNull(product.quantity()?.takeIf { product.usedUpOn == null }?.let { "zostało $it" }, product.expiresOn?.let { "ważny do ${it.short()}" }).joinToString(" · "),
                if (uses > 0) "użyty ${count(uses, "raz", "razy", "razy")}" else "",
            )
            for (fact in facts) if (fact.isNotEmpty()) Text(fact, color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Products to use up soon, or past their date, for the start of the app; nothing when there are none. */
fun LazyListScope.expiring(snapshot: Snapshot, photos: List<ShownPhoto>, today: LocalDate) {
    val products = snapshot.health.products.filter { it.expiresSoon(today) }.sortedBy { it.expiresOn }
    if (products.isEmpty()) return
    item("expiring") { Section("Kończy się termin ważności") }
    items(products, { "expiring ${it.id}" }) { ProductRow(snapshot, photos, it, today) }
}

/** A product used: when, on what, how much and whether it helped. */
@Composable
fun UseRow(snapshot: Snapshot, use: Treatment, title: String, showPlace: Boolean = true, onClick: () -> Unit) = Line(
    TREATMENT_ICON, title,
    listOf(snapshot.placeOf(use).takeIf { showPlace }, listOfNotNull(use.doneOn.relative(), use.dose?.let { "dawka: $it" }).joinToString(), use.method, use.notes),
    Modifier.clickable(onClick = onClick), { use.effect?.let { Badge(it.label, bad = it == TreatmentEffect.NoEffect) } },
)

/** Everything about a product; also once there is none of it left. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProductScreen(snapshot: Snapshot, photos: List<ShownPhoto>, id: String, today: LocalDate = LocalDate.now()) {
    val ui = LocalUi.current
    val product = snapshot.health.product(id)
    // Deleted in the meantime, here or by someone else.
    LaunchedEffect(product == null) { if (product == null) ui.nav.back() }
    if (product == null) return
    val about = About(productId = id)
    val uses = snapshot.health.usesOf(id)
    fun photo(note: String = "") = ui.nav.open(Screen.Camera(Subject(""), about, note = note))
    Scaffold(
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = {
            PageBar(product.name, ui.nav::back) {
                IconButton({ ui.form = HealthForm.OfProduct(product, product.homemade) }) { Icon(Icons.Rounded.Edit, "Zmień środek") }
            }
        },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            item("about") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${product.icon} ${if (product.homemade) "Własny preparat" else product.category.label}", Modifier.weight(1f), color = Muted)
                    StateBadge(product, today)
                }
                PhotoStrip(photos, Subject(""), about)
                Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(2.dp)) {
                    Fact("Zostało", if (product.usedUpOn != null) "nic, zużyty ${product.usedUpOn.short()}" else product.quantity())
                    Fact("Ważny do", product.expiresOn?.short())
                    Fact("Otwarty", product.openedOn?.short())
                    Fact("Zastosowanie", product.purpose)
                    Fact("Substancja czynna", product.activeSubstance)
                }
                if (product.usedUpOn == null && product.expired(today)) Text("Termin ważności minął. Sprawdź etykietę, zanim go użyjesz lub wyrzucisz.", color = Clay)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ ui.form = HealthForm.Used(product) }) { Text("Zapisz użycie") }
                    if (product.homemade) {
                        Button({ ui.form = HealthForm.Made(product) }) { Text(if (product.batches.isEmpty()) "Przygotuj" else "Przygotuj ponownie") }
                        PhotoButton("Zdjęcie") { photo() }
                    } else {
                        PhotoButton("Przód etykiety") { photo(LABEL_FRONT) }
                        PhotoButton("Tył etykiety") { photo(LABEL_BACK) }
                    }
                }
            }
            if (product.homemade) {
                item("recipe") {
                    Section("Przepis")
                    if (product.ingredients == null && product.recipe == null && product.preparationTime == null) {
                        Link("Dopisz składniki i sposób przygotowania") { ui.form = HealthForm.OfProduct(product, true) }
                    }
                    Part("Składniki i proporcje", product.ingredients)
                    Part("Przygotowanie krok po kroku", product.recipe)
                    Part("Czas przygotowania", product.preparationTime)
                }
            }
            if (product.notes != null) item("notes") {
                Section(if (product.homemade) "Uwagi o stosowaniu" else "Notatki")
                Text(product.notes)
            }
            if (product.batches.isNotEmpty()) {
                item("batches") { Section("Przygotowane porcje") }
                items(product.batches.asReversed(), { it.id }) { batch -> BatchRow(batch) }
            }
            if (uses.isNotEmpty()) item("uses") { Section("Historia użycia") }
            items(uses, { it.id }) { use ->
                val seen = snapshot.health.occurrence(use.occurrenceId)
                UseRow(snapshot, use, seen?.let { snapshot.health.problemName(it.problemId) } ?: "Użycie bez problemu") {
                    if (seen != null) ui.nav.open(Screen.Occurrence(seen.id)) else ui.form = HealthForm.Used(product, use)
                }
            }
        }
    }
}

@Composable
fun PhotoButton(text: String, onClick: () -> Unit) = OutlinedButton(onClick) {
    Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(20.dp))
    Text(text, Modifier.padding(start = 8.dp))
}

@Composable
fun Fact(name: String, value: String?) {
    if (value != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("$name:", color = Muted)
        Text(value)
    }
}

@Composable
private fun Part(name: String, text: String?) {
    if (text != null) Column(Modifier.padding(vertical = 6.dp)) {
        Text(name, color = Muted, style = MaterialTheme.typography.bodyMedium)
        Text(text)
    }
}

@Composable
private fun BatchRow(batch: Product.Batch) {
    val ui = LocalUi.current
    var deleting by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(listOfNotNull(batch.madeOn.short(), quantity(batch.amount, batch.unit)).joinToString(" · "))
            batch.notes?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodyMedium) }
        }
        IconButton({ deleting = true }) { Icon(Icons.Rounded.Delete, "Usuń porcję z ${batch.madeOn.full()}", tint = Muted) }
    }
    if (deleting) Confirm("Usunąć porcję?", "Zniknie z historii przygotowania. Ilość, która została, się nie zmieni.", "Usuń", { deleting = false }) {
        ui.act { ui.app.gardens.deleteRecord("product-batches", batch.id) }
    }
}

/** An amount as it is typed. */
private class Typed(val text: String) {
    val number = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 }
    val valid = text.isBlank() || number != null
}

@Composable
fun AmountFields(amount: String, onAmount: (String) -> Unit, unit: String, onUnit: (String) -> Unit, label: String = "Ilość") = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    OutlinedTextField(
        amount, { onAmount(it.take(12)) }, Modifier.weight(1f), label = { Text(label) }, singleLine = true, isError = !amountIsValid(amount), supportingText = notNumber(amount),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
    OutlinedTextField(unit, { onUnit(it.take(20)) }, Modifier.weight(1f), label = { Text("Jednostka") }, singleLine = true)
}

fun amountIsValid(text: String) = Typed(text).valid

/** What to say under a field with something else than an amount. */
fun notNumber(text: String): (@Composable () -> Unit)? = if (amountIsValid(text)) null else ({ Text("Wpisz liczbę, np. 2,5.") })
fun amountOf(text: String) = Typed(text).number

@Composable
fun ProductSheet(snapshot: Snapshot, form: HealthForm.OfProduct) {
    val ui = LocalUi.current
    val old = form.editing
    var homemade by remember { mutableStateOf(form.homemade) }
    var name by remember { mutableStateOf(old?.name.orEmpty()) }
    var category by remember { mutableStateOf(old?.category ?: if (homemade) ProductCategory.Fertilizer else ProductCategory.Protection) }
    var substance by remember { mutableStateOf(old?.activeSubstance.orEmpty()) }
    var purpose by remember { mutableStateOf(old?.purpose.orEmpty()) }
    var ingredients by remember { mutableStateOf(old?.ingredients.orEmpty()) }
    var recipe by remember { mutableStateOf(old?.recipe.orEmpty()) }
    var time by remember { mutableStateOf(old?.preparationTime.orEmpty()) }
    var amount by remember { mutableStateOf(old?.amount?.plain().orEmpty()) }
    var unit by remember { mutableStateOf(old?.unit ?: if (homemade) "l" else "ml") }
    var expiresOn by remember { mutableStateOf(old?.expiresOn) }
    var openedOn by remember { mutableStateOf(old?.openedOn) }
    var usedUpOn by remember { mutableStateOf(old?.usedUpOn) }
    var notes by remember { mutableStateOf(old?.notes.orEmpty()) }
    FormSheet(
        old?.name ?: if (homemade) "Własny preparat" else "Nowy preparat", name.isNotBlank() && amountIsValid(amount),
        {
            val number = amountOf(amount)
            val made = if (homemade) arrayOf("homemade" to true, "ingredients" to text(ingredients), "recipe" to text(recipe), "preparation_time" to text(time)) else emptyArray()
            val id = ui.app.gardens.saveRecord(
                "products", old?.id,
                body(
                    "name" to name.trim(), "category" to category.name.lowercase(), "active_substance" to text(substance), "purpose" to text(purpose), "amount" to number,
                    "unit" to text(unit).takeIf { number != null }, "expires_on" to expiresOn, "opened_on" to openedOn, "used_up_on" to usedUpOn, "notes" to text(notes), *made,
                ),
            )
            Next(Subject(""), About(productId = id), if (homemade) "" else LABEL_FRONT) { if (old == null) ui.nav.open(Screen.ProductCard(id)) }
        },
        listOf(homemade, name, category, substance, purpose, ingredients, recipe, time, amount, unit, expiresOn, openedOn, usedUpOn, notes),
        photo = if (old != null) null else if (homemade) "Zapisz i dodaj zdjęcie" else "Zapisz i dodaj zdjęcie etykiety",
        // One that was used stays in the history.
        deletion = old?.takeIf { snapshot.health.usesOf(it.id).isEmpty() }?.let { Deletion("Usuń środek", "Usunąć środek?", "Razem ze zdjęciami${if (homemade) " i przepisem" else " etykiety"}. Tego nie da się cofnąć.", "products", it.id) },
        info = "Wystarczy nazwa. Resztę możesz dopisać później.".takeIf { old == null },
    ) {
        if (old == null) {
            Chips("Rodzaj", listOf(false to "Kupiony środek", true to "$HOMEMADE_ICON Własny preparat"), homemade) { made ->
                if (made == null || made == homemade) return@Chips
                homemade = made
                // What nobody has changed follows.
                if (category == if (made) ProductCategory.Protection else ProductCategory.Fertilizer) category = if (made) ProductCategory.Fertilizer else ProductCategory.Protection
                if (unit == if (made) "ml" else "l") unit = if (made) "l" else "ml"
            }
        }
        TextField(name, { name = it }, "Nazwa", 200, if (homemade) "np. Gnojówka z pokrzywy i skrzypu" else null, needed = "Podaj nazwę.")
        AmountFields(amount, { amount = it }, unit, { unit = it }, if (old == null) "Ilość" else "Ile zostało")
        if (homemade) Details("Składniki i przepis", listOf(ingredients.lineSequence().first(), time)) {
            TextField(ingredients, { ingredients = it }, "Składniki, ilości i proporcje", 4000, "np. 1 kg pokrzywy, 200 g skrzypu, 10 l wody", lines = 2)
            TextField(recipe, { recipe = it }, "Przygotowanie krok po kroku", 10_000, lines = 3)
            TextField(time, { time = it }, "Czas przygotowania", 200, "np. 2 tygodnie")
        }
        Details("Kategoria i zastosowanie", listOf(category.label, purpose)) {
            Chips("Kategoria", ProductCategory.entries.map { it to it.label }, category) { if (it != null) category = it }
            TextField(purpose, { purpose = it }, "Zastosowanie", 1000, "np. mszyce, choroby grzybowe")
            if (!homemade) TextField(substance, { substance = it }, "Substancja czynna", 300)
        }
        Details("Terminy", listOf(expiresOn?.let { "ważny do ${it.short()}" }, openedOn?.let { "otwarty ${it.short()}" })) {
            Labelled("Ważny do") { DayButton(expiresOn, "Ustaw datę", clearable = true) { expiresOn = it } }
            if (!homemade) Labelled("Otwarty") { DayButton(openedOn, "Ustaw datę", clearable = true, pastOnly = true) { openedOn = it } }
        }
        Details(if (homemade) "Uwagi o stosowaniu" else "Notatki", listOf(notes.lineSequence().first())) {
            TextField(notes, { notes = it }, if (homemade) "Uwagi o stosowaniu" else "Notatki", 4000, lines = 2)
        }
        if (old != null) FilterChip(usedUpOn != null, { usedUpOn = if (usedUpOn != null) null else old.usedUpOn ?: LocalDate.now() }, { Text("Zużyty (zostaje w historii)") })
    }
}

/** A product used without any problem, such as a fertilizer. Against a problem, it is a treatment of it. */
@Composable
fun UsedSheet(snapshot: Snapshot, form: HealthForm.Used) {
    val ui = LocalUi.current
    val (product, old) = form
    var day by remember { mutableStateOf(old?.doneOn ?: LocalDate.now()) }
    var where by remember { mutableStateOf(Where.Garden) }
    var subject by remember { mutableStateOf<Subject?>(null) }
    var section by remember { mutableStateOf<String?>(null) }
    var dose by remember { mutableStateOf(old?.dose.orEmpty()) }
    var method by remember { mutableStateOf(old?.method.orEmpty()) }
    var notes by remember { mutableStateOf(old?.notes.orEmpty()) }
    var effect by remember { mutableStateOf(old?.effect) }
    var left by remember { mutableStateOf(product.amount?.plain().orEmpty()) }
    var unit by remember { mutableStateOf(product.unit.orEmpty()) }
    var choosing by remember { mutableStateOf(false) }
    FormSheet(
        "${if (old == null) "Użycie" else "Zmień użycie"}: ${product.name}",
        old != null || amountIsValid(left) && when (where) { Where.Plant -> subject != null; Where.Section -> section != null; Where.Garden -> true },
        {
            val place = when {
                old != null -> emptyArray()
                where == Where.Plant -> arrayOf("species_id" to subject?.speciesId, "plant_id" to subject?.plantId)
                where == Where.Section -> arrayOf("section_id" to section)
                else -> emptyArray()
            }
            ui.app.gardens.saveRecord(
                "treatments", old?.id,
                body(*place, "product_id" to product.id, "done_on" to day, "dose" to text(dose), "method" to text(method), "effect" to effect?.id, "notes" to text(notes)),
            )
            val number = amountOf(left)
            if (old == null && (number != product.amount || number != null && text(unit) != product.unit)) {
                ui.app.gardens.saveRecord("products", product.id, body("amount" to number, "unit" to text(unit).takeIf { number != null }))
            }
            Next { ui.say("Użycie zapisane.") }
        },
        listOf(day, where, subject, section, dose, method, notes, effect, left, unit),
        deletion = old?.let { Deletion("Usuń użycie", "Usunąć użycie?", "Tego nie da się cofnąć.", "treatments", it.id) },
        info = "Przeciw szkodnikowi lub chorobie zapisz raczej zabieg przy tym problemie. Tu i tak będzie widoczny.",
    ) {
        if (old != null) Text(snapshot.placeOf(old), color = Muted)
        Labelled("Kiedy") { DayButton(day, "Kiedy", pastOnly = true) { if (it != null) day = it } }
        if (old == null) {
            WhereFields(snapshot, listOf(Where.Garden, Where.Section, Where.Plant), where, { where = it }, section, { section = it }, subject?.let(snapshot::nameOf) ?: "Wybierz roślinę") { choosing = true }
            Lacking(where == Where.Plant && subject == null, "Wskaż roślinę.")
            Lacking(where == Where.Section && section == null, "Wskaż strefę.")
        }
        TextField(dose, { dose = it }, "Użyta dawka", 200, "np. 1 l na 10 l wody")
        TextField(method, { method = it }, "Sposób (opcjonalnie)", 500, "np. podlewanie, oprysk liści")
        if (old == null) AmountFields(left, { left = it }, unit, { unit = it }, "Ile zostało")
        EffectChips(effect) { effect = it }
        TextField(notes, { notes = it }, "Uwagi", 4000, lines = 2)
    }
    if (choosing) SubjectPicker(snapshot, "Na jakiej roślinie?", { choosing = false }) {
        subject = it
        choosing = false
    }
}

/** Another portion of a homemade product; its recipe stays as it is. */
@Composable
fun MadeSheet(product: Product) {
    val ui = LocalUi.current
    var day by remember { mutableStateOf(LocalDate.now()) }
    var amount by remember { mutableStateOf(product.batches.lastOrNull()?.amount?.plain().orEmpty()) }
    var unit by remember { mutableStateOf(product.batches.lastOrNull()?.unit ?: product.unit ?: "l") }
    var expiresOn by remember { mutableStateOf<LocalDate?>(null) }
    var notes by remember { mutableStateOf("") }
    FormSheet(
        "Nowa porcja: ${product.name}", amountIsValid(amount),
        {
            val number = amountOf(amount)
            ui.app.gardens.saveRecord(
                "product-batches", null,
                body("product_id" to product.id, "made_on" to day, "amount" to number, "unit" to text(unit).takeIf { number != null }, "expires_on" to expiresOn, "notes" to text(notes)),
            )
            Next { ui.say("Porcja zapisana.") }
        },
        listOf(day, amount, unit, expiresOn, notes),
        info = "Przepis zostaje bez zmian. Ilość doda się do tego, co jeszcze zostało.",
    ) {
        Labelled("Kiedy") { DayButton(day, "Kiedy", pastOnly = true) { if (it != null) day = it } }
        AmountFields(amount, { amount = it }, unit, { unit = it })
        Labelled("Ważna do") { DayButton(expiresOn, "Ustaw datę", clearable = true) { expiresOn = it } }
        TextField(notes, { notes = it }, "Uwagi", 4000, lines = 2)
    }
}
