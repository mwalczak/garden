package com.mwalczak.garden.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.mwalczak.garden.data.About
import com.mwalczak.garden.data.DocumentKind
import com.mwalczak.garden.data.Documents
import com.mwalczak.garden.data.EntryKind
import com.mwalczak.garden.data.Equipment
import com.mwalczak.garden.data.EquipmentCategory
import com.mwalczak.garden.data.EquipmentRecord
import com.mwalczak.garden.data.EquipmentStatus
import com.mwalczak.garden.data.PickedDocument
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.equipmentLike
import com.mwalczak.garden.data.heading
import com.mwalczak.garden.data.historyOf
import com.mwalczak.garden.data.icon
import com.mwalczak.garden.data.id
import com.mwalczak.garden.data.inOrder
import com.mwalczak.garden.data.money
import com.mwalczak.garden.data.of
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.plain
import com.mwalczak.garden.data.short
import java.io.File
import java.time.LocalDate

/** Tools and machines of the garden. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EquipmentScreen(snapshot: Snapshot, photos: List<ShownPhoto>, today: LocalDate = LocalDate.now()) {
    val ui = LocalUi.current
    var search by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<EquipmentCategory?>(null) }
    var status by rememberSaveable { mutableStateOf<EquipmentStatus?>(null) }
    val shown = remember(snapshot, search, category, status) { snapshot.equipmentLike(search, category, status) }
    Scaffold(
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, 
        topBar = { PageBar("Sprzęt i narzędzia", ui.nav::back) { BarAction("Dodaj sprzęt") { ui.form = HealthForm.OfEquipment() } } },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            if (snapshot.equipment.isEmpty()) {
                item("nothing") {
                    EmptyList("Zapisz narzędzia i maszyny z ogrodu. Wystarczy nazwa, np. Grabki, a gwarancję, dokumenty i serwis dodasz, kiedy zechcesz.")
                }
                return@LazyColumn
            }
            item("filters") {
                val criteria = listOfNotNull(category?.let { Criterion("${it.icon} ${it.label}") { category = null } }, status?.let { Criterion(it.label) { status = null } })
                fun clear(words: Boolean) {
                    category = null
                    status = null
                    if (words) search = ""
                }
                FilterBar(search, { search = it.take(100) }, criteria, ::clear, shown.size, title = "Filtry sprzętu") {
                    Chips("Kategoria", EquipmentCategory.entries.map { it to "${it.icon} ${it.label}" }, category, clearable = true) { category = it }
                    Chips("Status", EquipmentStatus.entries.map { it to it.label }, status, clearable = true) { status = it }
                }
                if (shown.isEmpty()) NothingFits({ clear(true) })
            }
            items(shown, { it.id }) { EquipmentRow(it, photos, today, Modifier.animateItem()) }
        }
    }
}

@Composable
private fun StateBadge(one: Equipment, today: LocalDate) = when {
    one.status != EquipmentStatus.Working -> Badge(one.status.label, bad = one.status == EquipmentStatus.ToRepair)
    one.warrantyEnds(today) -> Badge("Gwarancja do ${one.warrantyUntil!!.short(today)}", bad = true)
    else -> {}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EquipmentRow(one: Equipment, photos: List<ShownPhoto>, today: LocalDate, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    val cover = remember(photos, one) { photos.of(one).firstOrNull() }
    Row(modifier.fillMaxWidth().clickable { ui.nav.open(Screen.EquipmentCard(one.id)) }.padding(vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
        if (cover != null) Thumb(cover, Modifier.size(56.dp))
        else Box(Modifier.size(56.dp).background(GreenSoft, MaterialTheme.shapes.small), Alignment.Center) { Text(one.category.icon, fontSize = 24.sp) }
        Column(Modifier.weight(1f)) {
            // Beside the name, or below it where there is no room.
            FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(one.name, style = MaterialTheme.typography.titleMedium)
                StateBadge(one, today)
            }
            for (fact in listOfNotNull(one.make, one.keptIn)) Text(fact, color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Warranties that end soon, for the start of the app; nothing when there are none. */
fun LazyListScope.warranties(snapshot: Snapshot, photos: List<ShownPhoto>, today: LocalDate) {
    val ending = snapshot.equipment.filter { it.warrantyEnds(today) }.sortedBy { it.warrantyUntil }
    if (ending.isEmpty()) return
    item("warranties") { Section("Kończy się gwarancja") }
    items(ending, { "warranty ${it.id}" }) { EquipmentRow(it, photos, today) }
}

private const val HISTORY = "Zapisuj tu przeglądy, naprawy i wymianę części. Prace z kalendarza wykonane tym sprzętem pojawią się same."

/** Everything about a tool: its papers, what is planned for it and what was done. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EquipmentCardScreen(snapshot: Snapshot, photos: List<ShownPhoto>, id: String, today: LocalDate = LocalDate.now()) {
    val ui = LocalUi.current
    val context = LocalContext.current
    val one = snapshot.equipment.firstOrNull { it.id == id }
    var editing by remember { mutableStateOf<TaskEdit?>(null) }
    // Deleted in the meantime, here or by someone else.
    LaunchedEffect(one == null) { if (one == null) ui.nav.leave() }
    if (one == null) return
    val about = About(equipmentId = id)
    val planned = remember(snapshot, id) { snapshot.tasks.filter { it.equipmentId == id && it.doneOn == null }.inOrder() }
    val history = remember(snapshot, one) { snapshot.historyOf(one) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        var picked: PickedDocument? = null
        if (uri != null) ui.act({ ui.form = HealthForm.OfDocument(one, picked!!) }) { picked = Documents.read(context, uri) }
    }
    // A paper photographed with the app's camera.
    LaunchedEffect(ui.taken) {
        val picture = ui.taken ?: return@LaunchedEffect
        ui.taken = null
        ui.form = HealthForm.OfDocument(one, PickedDocument(picture.file, false))
    }
    Scaffold(
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = {
            PageBar(one.name, ui.nav::back) {
                IconButton({ ui.form = HealthForm.OfEquipment(one) }) { Icon(Icons.Rounded.Edit, "Zmień sprzęt") }
            }
        },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            item("about") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${one.category.icon} ${one.category.label}", Modifier.weight(1f), color = Muted)
                    StateBadge(one, today)
                }
                PhotoStrip(photos, Subject(""), about, photos.of(one))
                Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(2.dp)) {
                    val until = one.warrantyUntil
                    Fact("Producent", one.manufacturer)
                    Fact("Model", one.model)
                    Fact("Kupiony", one.boughtOn?.short())
                    Fact("Cena", one.price?.let(::money))
                    Fact("Gwarancja", until?.let { if (it < today) "minęła ${it.short()}" else "do ${it.short()}" })
                    Fact("Miejsce", one.keptIn)
                    if (one.make == null && one.boughtOn == null && until == null && one.keptIn == null) Link("Dopisz szczegóły") { ui.form = HealthForm.OfEquipment(one) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ ui.form = HealthForm.OfEntry(one) }) { Text("Dodaj wpis") }
                    OutlinedButton({ editing = TaskEdit(null, null, equipmentId = id, notes = "Serwis") }) { Text("Zaplanuj serwis") }
                    Box {
                        var open by remember { mutableStateOf(false) }
                        PhotoButton("Zdjęcie") { open = true }
                        DropdownMenu(open, { open = false }, containerColor = Card) {
                            DropdownMenuItem({ Text("Zrób zdjęcie") }, { open = false; ui.nav.open(Screen.Camera(Subject(""), about)) }, leadingIcon = { Icon(Icons.Rounded.PhotoCamera, null) })
                            DropdownMenuItem({ Text("Wybierz z galerii ogrodu") }, { open = false; ui.nav.open(Screen.PhotosFor(id)) }, leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, null) })
                        }
                    }
                }
            }
            item("mower") { MowerPart(snapshot.garden.id, one) }
            if (one.notes != null) item("notes") {
                Section("Notatki")
                Text(one.notes)
            }
            if (planned.isNotEmpty()) {
                item("planned") { Section("Zaplanowane") }
                items(planned, { it.id }) { TaskRow(snapshot, it, Modifier.animateItem(), stays = false) { editing = TaskEdit(it, null) } }
            }
            item("documents") {
                Section("Dokumenty", info = "Dołącz paragon, fakturę, kartę gwarancyjną albo instrukcję. Nie widać ich w publicznym podglądzie ogrodu.")
            }
            items(one.documents, { it.id }) { DocumentRow(it) }
            item("add document") {
                FlowRow {
                    AddButton("Plik") { picker.launch(arrayOf("application/pdf", "image/*")) }
                    AddButton("Zdjęcie dokumentu") { ui.nav.open(Screen.Camera(null, about, forForm = true)) }
                }
            }
            if (history.isNotEmpty()) item("history") {
                Section("Historia", info = HISTORY)
                val spent = history.mapNotNull { it.cost }
                if (spent.isNotEmpty()) {
                    val now = history.filter { it.day.year == today.year }.mapNotNull { it.cost }.sum()
                    Text("Koszty eksploatacji: ${money(spent.sum())}" + if (now > 0 && now < spent.sum()) ", w tym roku ${money(now)}" else "")
                }
            }
            items(history, { if (it is EquipmentRecord.Written) it.entry.id else (it as EquipmentRecord.Work).task.id }) { record ->
                val paid = record.cost?.let(::money)
                when (record) {
                    is EquipmentRecord.Written -> Line(
                        record.entry.kind.icon, record.entry.description, listOf(listOfNotNull(record.day.short(), record.entry.kind.label.lowercase(), paid).joinToString(" · ")),
                        Modifier.clickable { ui.form = HealthForm.OfEntry(one, record.entry) },
                    )
                    is EquipmentRecord.Work -> Line(
                        record.task.icon, record.task.heading().first,
                        listOf(listOfNotNull(record.day.short(), snapshot.placeOf(record.task), paid).joinToString(" · "), record.task.heading().second),
                        Modifier.clickable { editing = TaskEdit(record.task, null) },
                    )
                }
            }
        }
    }
    editing?.let { TaskSheet(snapshot, it) { editing = null } }
}

/** The papers of every tool and machine in one place; they are added on the page of each. */
@Composable
fun PapersScreen(snapshot: Snapshot) {
    val ui = LocalUi.current
    val owners = snapshot.equipment.filter { it.documents.isNotEmpty() }
    Scaffold(
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = { PageBar("Dokumenty", ui.nav::back) { InfoButton("Paragon, gwarancję albo instrukcję dodasz na karcie sprzętu. Nie widać ich w publicznym podglądzie ogrodu.") } },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            if (owners.isEmpty()) item { Empty("Nie ma jeszcze żadnego dokumentu. Dodasz go na karcie sprzętu.") { Button({ ui.nav.open(Screen.Equipment) }) { Text("Sprzęt i narzędzia") } } }
            for (one in owners) {
                item(one.id) { Section(one.name, first = one == owners.first()) { TextButton({ ui.nav.open(Screen.EquipmentCard(one.id)) }) { Text("Karta sprzętu") } } }
                items(one.documents, { it.id }) { DocumentRow(it) }
            }
        }
    }
}

@Composable
private fun DocumentRow(document: Equipment.Document) {
    val ui = LocalUi.current
    val context = LocalContext.current
    var deleting by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = !ui.busy) {
            var file: File? = null
            ui.act({ if (!open(context, document, file!!)) ui.say("Na tym telefonie nie ma aplikacji, która otwiera takie pliki.") }) { file = ui.app.gardens.documentFile(context, document) }
        },
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Text(if (document.pdf) "📄" else "🖼️", fontSize = 22.sp)
        Column(Modifier.weight(1f)) {
            Text(document.name, style = MaterialTheme.typography.titleMedium)
            Text(listOf(document.kind.label, if (document.pdf) "PDF" else "zdjęcie").joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
        IconButton({ deleting = true }) { Icon(Icons.Rounded.Delete, "Usuń dokument: ${document.name}", tint = Muted) }
    }
    if (deleting) Confirm("Usunąć dokument?", "„${document.name}”. Tego nie da się cofnąć.", "Usuń", { deleting = false }) {
        ui.act { ui.app.gardens.deleteRecord("equipment-documents", document.id) }
    }
}

/** Shows a file in an app that can; false when there is none. */
private fun open(context: Context, document: Equipment.Document, file: File): Boolean {
    val type = if (document.pdf) "application/pdf" else "image/jpeg"
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file, "${document.name}.${file.extension}")
    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

@Composable
fun MoneyField(amount: String, label: String, onAmount: (String) -> Unit) = OutlinedTextField(
    amount, { onAmount(it.take(12)) }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, isError = !amountIsValid(amount), supportingText = notNumber(amount),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
)

@Composable
fun EquipmentSheet(old: Equipment?) {
    val ui = LocalUi.current
    var name by remember { mutableStateOf(old?.name.orEmpty()) }
    var category by remember { mutableStateOf(old?.category ?: EquipmentCategory.Other) }
    var status by remember { mutableStateOf(old?.status ?: EquipmentStatus.Working) }
    var manufacturer by remember { mutableStateOf(old?.manufacturer.orEmpty()) }
    var model by remember { mutableStateOf(old?.model.orEmpty()) }
    var boughtOn by remember { mutableStateOf(old?.boughtOn) }
    var price by remember { mutableStateOf(old?.price?.plain().orEmpty()) }
    var warranty by remember { mutableStateOf(old?.warrantyUntil) }
    var keptIn by remember { mutableStateOf(old?.keptIn.orEmpty()) }
    var notes by remember { mutableStateOf(old?.notes.orEmpty()) }
    FormSheet(
        old?.name ?: "Nowy sprzęt", name.isNotBlank() && amountIsValid(price),
        {
            val id = ui.app.gardens.saveRecord(
                "equipment", old?.id,
                body(
                    "name" to name.trim(), "category" to category.id(), "status" to status.id(), "manufacturer" to text(manufacturer), "model" to text(model), "bought_on" to boughtOn,
                    "price" to amountOf(price), "warranty_until" to warranty, "kept_in" to text(keptIn), "notes" to text(notes),
                ),
            )
            Next(Subject(""), About(equipmentId = id)) { if (old == null) ui.nav.open(Screen.EquipmentCard(id)) }
        },
        listOf(name, category, status, manufacturer, model, boughtOn, price, warranty, keptIn, notes),
        photo = if (old == null) "Zapisz i dodaj zdjęcie" else null,
        deletion = old?.let {
            Deletion("Usuń sprzęt", "Usunąć sprzęt?", "Razem z historią, dokumentami i zdjęciami. Tego nie da się cofnąć. Zdjęcia wybrane z galerii ogrodu zostaną w galerii. Żeby zachować historię, ustaw zamiast tego status „Wycofany”.", "equipment", it.id)
        },
        info = "Wystarczy nazwa. Resztę możesz dopisać później.".takeIf { old == null },
    ) {
        TextField(name, { name = it }, "Nazwa", 200, "np. Grabki", needed = "Podaj nazwę.")
        Details("Rodzaj i stan", listOf("${category.icon} ${category.label}", status.label)) {
            Chips("Kategoria", EquipmentCategory.entries.map { it to "${it.icon} ${it.label}" }, category) { if (it != null) category = it }
            Chips("Status", EquipmentStatus.entries.map { it to it.label }, status) { if (it != null) status = it }
        }
        Details("Dane techniczne", listOf(manufacturer, model)) {
            TextField(manufacturer, { manufacturer = it }, "Producent", 200)
            TextField(model, { model = it }, "Model", 200)
        }
        Details("Zakup i gwarancja", listOf(boughtOn?.let { "kupiony ${it.short()}" }, amountOf(price)?.let(::money), warranty?.let { "gwarancja do ${it.short()}" })) {
            Labelled("Kupiony") { DayButton(boughtOn, "Ustaw datę", clearable = true, pastOnly = true) { boughtOn = it } }
            MoneyField(price, "Cena (zł)") { price = it }
            Labelled("Gwarancja do") { DayButton(warranty, "Ustaw datę", clearable = true) { warranty = it } }
        }
        Details("Miejsce i notatki", listOf(keptIn, notes.lineSequence().first())) {
            TextField(keptIn, { keptIn = it }, "Miejsce przechowywania", 200, "np. szopa, lewa półka")
            TextField(notes, { notes = it }, "Notatki", 4000, lines = 2)
        }
        if (old == null) Text("Dokumenty i serwis dodasz na karcie sprzętu, zaraz po zapisaniu.", color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

/** What was done with a tool, or to it. */
@Composable
fun EntrySheet(form: HealthForm.OfEntry) {
    val ui = LocalUi.current
    val (one, old) = form
    var kind by remember { mutableStateOf(old?.kind ?: EntryKind.Maintenance) }
    var day by remember { mutableStateOf(old?.doneOn ?: LocalDate.now()) }
    var description by remember { mutableStateOf(old?.description.orEmpty()) }
    var cost by remember { mutableStateOf(old?.cost?.plain().orEmpty()) }
    FormSheet(
        "${if (old == null) "Nowy wpis" else "Zmień wpis"}: ${one.name}", description.isNotBlank() && amountIsValid(cost),
        {
            val of = if (old == null) arrayOf("equipment_id" to one.id) else emptyArray()
            ui.app.gardens.saveRecord("equipment-entries", old?.id, body(*of, "kind" to kind.id(), "done_on" to day, "description" to description.trim(), "cost" to amountOf(cost)))
            Next { ui.say("Wpis zapisany.") }
        },
        listOf(kind, day, description, cost),
        deletion = old?.let { Deletion("Usuń wpis", "Usunąć wpis?", "Tego nie da się cofnąć.", "equipment-entries", it.id) },
    ) {
        Chips("Rodzaj", EntryKind.entries.map { it to "${it.icon} ${it.label}" }, kind) { if (it != null) kind = it }
        TextField(description, { description = it }, "Co zrobiono", 4000, "np. ostrzenie noża, wymiana oleju, przegląd", needed = "Napisz, co zrobiono.")
        Labelled("Kiedy") { DayButton(day, "Kiedy", pastOnly = true) { if (it != null) day = it } }
        MoneyField(cost, "Koszt (zł, opcjonalnie)") { cost = it }
    }
}

/** What a chosen file is. */
@Composable
fun DocumentSheet(form: HealthForm.OfDocument) {
    val ui = LocalUi.current
    val (one, picked) = form
    var kind by remember { mutableStateOf(DocumentKind.Receipt) }
    var name by remember { mutableStateOf(picked.name.orEmpty()) }
    FormSheet(
        "Dokument: ${one.name}", true,
        {
            ui.app.gardens.addDocument(one.id, kind, text(name) ?: if (kind == DocumentKind.Other) "Dokument" else kind.label, picked)
            Next { ui.say("Dokument zapisany.") }
        },
        listOf(kind, name),
    ) {
        if (!picked.pdf) coil3.compose.AsyncImage(picked.file, "Podgląd dokumentu", Modifier.fillMaxWidth().size(220.dp))
        Chips("Rodzaj", DocumentKind.entries.map { it to it.label }, kind) { if (it != null) kind = it }
        TextField(name, { name = it }, "Nazwa (opcjonalnie)", 200, kind.label)
    }
}
