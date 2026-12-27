package com.mwalczak.garden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.About
import com.mwalczak.garden.data.CHECK_ICON
import com.mwalczak.garden.data.CheckResult
import com.mwalczak.garden.data.Forecast
import com.mwalczak.garden.data.HealthRecord
import com.mwalczak.garden.data.HistoryFilter
import com.mwalczak.garden.data.Occurrence
import com.mwalczak.garden.data.POLISH
import com.mwalczak.garden.data.Problem
import com.mwalczak.garden.data.Product
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Step
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.TREATMENT_ICON
import com.mwalczak.garden.data.UNKNOWN_PROBLEM
import com.mwalczak.garden.data.count
import com.mwalczak.garden.data.full
import com.mwalczak.garden.data.history
import com.mwalczak.garden.data.isCheck
import com.mwalczak.garden.data.json
import com.mwalczak.garden.data.nameOf
import com.mwalczak.garden.data.of
import com.mwalczak.garden.data.plantName
import com.mwalczak.garden.data.quantity
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.steps
import com.mwalczak.garden.data.summary
import java.time.LocalDate

val Forecast.key get() = "$plantId $problemId $season"
val HealthRecord.key get() = when (this) {
    is HealthRecord.Seen -> occurrence.id
    is HealthRecord.Prevention -> check.id
}

private val FilterSaver = Saver<HistoryFilter, String>(
    save = { json.encodeToString(HistoryFilter.serializer(), it) }, restore = { json.decodeFromString(HistoryFilter.serializer(), it) },
)

@Composable
fun HealthScreen(snapshot: Snapshot, photos: List<ShownPhoto>) {
    val ui = LocalUi.current
    Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, topBar = { PageBar("Zdrowie", ui.nav::back) }) { inside ->
        Box(Modifier.padding(inside)) { HealthTab(snapshot, photos) }
    }
}

/** Pests and diseases: what happened, what there is to use, and the list to choose from. */
@Composable
private fun HealthTab(snapshot: Snapshot, photos: List<ShownPhoto>) {
    var part by rememberSaveable { mutableIntStateOf(0) }
    var filter by rememberSaveable(stateSaver = FilterSaver) { mutableStateOf(HistoryFilter()) }
    var all by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            for ((i, label) in listOf("Historia", "Środki", "Problemy").withIndex()) {
                SegmentedButton(
                    part == i, { part = i }, SegmentedButtonDefaults.itemShape(i, 3),
                    colors = SegmentedButtonDefaults.colors(inactiveContainerColor = Card), icon = {},
                ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp)) {
            when (part) {
                0 -> history(snapshot, photos, filter) { filter = it }
                1 -> products(snapshot, all) { all = it }
                else -> problems(snapshot)
            }
        }
    }
}

/** The history of one plant, problem or product, opened from elsewhere. */
@Composable
fun HistoryScreen(snapshot: Snapshot, photos: List<ShownPhoto>, start: HistoryFilter) {
    val ui = LocalUi.current
    var filter by rememberSaveable(stateSaver = FilterSaver) { mutableStateOf(start) }
    Scaffold(
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, topBar = { PageBar("Historia zdrowia", ui.nav::back) },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp)) {
            history(snapshot, photos, filter) { filter = it }
        }
    }
}

private fun LazyListScope.history(snapshot: Snapshot, photos: List<ShownPhoto>, filter: HistoryFilter, onFilter: (HistoryFilter) -> Unit) {
    val health = snapshot.health
    val of = filter.subject
    fun fits(species: String?, plant: String?, problem: String?) =
        (of == null || if (of.plantId != null) plant == of.plantId else species == of.speciesId) && (filter.problemId == null || problem == filter.problemId)
    forecasts(snapshot, health.forecasts.filter { fits(snapshot.plants[it.plantId]?.speciesId, it.plantId, it.problemId) })
    val planned = snapshot.tasks.filter { t ->
        val seen = health.occurrence(t.occurrenceId)
        t.isCheck && t.doneOn == null &&
            fits(seen?.speciesId ?: snapshot.plants[t.plantId]?.speciesId, seen?.plantId ?: t.plantId, t.problemId ?: seen?.problemId)
    }.sortedBy { it.dueOn }
    if (planned.isNotEmpty()) {
        item("planned") { Section("Zaplanowane kontrole") }
        items(planned, { it.id }) { task ->
            var editing by remember { mutableStateOf(false) }
            TaskRow(snapshot, task) { editing = true }
            if (editing) TaskSheet(snapshot, TaskEdit(task, null)) { editing = false }
        }
    }
    item("history") {
        val ui = LocalUi.current
        Section("Historia") {
            if (snapshot.garden.plants.isNotEmpty()) AddButton("Dodaj") { ui.form = HealthForm.Noticed(subject = of) }
        }
    }
    val everything = health.history(HistoryFilter())
    if (everything.isNotEmpty()) item("filters") { Filters(snapshot, everything, filter, onFilter) }
    val records = health.history(filter)
    if (records.isEmpty()) {
        item("nothing") {
            Text(
                if (everything.isNotEmpty() && filter != HistoryFilter(of)) "Nic nie pasuje do wybranych filtrów."
                else "Nic tu jeszcze nie ma. Zapisz, gdy zauważysz na roślinie szkodnika lub chorobę, żeby za rok wiedzieć, co pomogło.",
                Modifier.padding(vertical = 8.dp), color = Muted,
            )
        }
    }
    for ((year, inYear) in records.groupBy { it.day.year }) {
        item("year $year") { Text("$year", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium) }
        items(inYear, { it.key }) { RecordRow(snapshot, it, photos = photos) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Filters(snapshot: Snapshot, records: List<HealthRecord>, filter: HistoryFilter, onFilter: (HistoryFilter) -> Unit) {
    val health = snapshot.health
    val subjects = (records.map { r ->
        when (r) {
            is HealthRecord.Seen -> r.occurrence.subject
            is HealthRecord.Prevention -> Subject(r.check.speciesId.orEmpty(), r.check.plantId)
        }
    }.filter { it.plantId != null } + listOfNotNull(filter.subject)).distinct()
    fun nameOf(s: Subject) = if (s.plantId != null) snapshot.plantName(s) else snapshot.species[s.speciesId]?.let { "${it.emoji} ${it.name}, wszystkie" }.orEmpty()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pick("Roślina", "Wszystkie", subjects.map { it to nameOf(it) }, filter.subject) { onFilter(filter.copy(subject = it)) }
        Pick("Problem", "Wszystkie", health.problems.map { it.id to it.name }, filter.problemId) { onFilter(filter.copy(problemId = it)) }
        if (health.products.isNotEmpty()) Pick("Środek", "Dowolny", health.products.map { it.id to it.name }, filter.productId) { onFilter(filter.copy(productId = it)) }
        Pick("Sezon", "Wszystkie", records.map { it.day.year }.distinct().map { it to "$it" }, filter.year) { onFilter(filter.copy(year = it)) }
    }
}

/** A choice from a list that opens; `none` is the one that stands for no choice. */
@Composable
fun <T : Any> Pick(label: String, none: String?, options: List<Pair<T, String>>, chosen: T?, onPick: (T?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            chosen != null, { open = true },
            { Text(options.firstOrNull { it.first == chosen }?.second ?: label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null, Modifier.size(20.dp)) },
        )
        DropdownMenu(open, { open = false }, containerColor = Card) {
            if (none != null) DropdownMenuItem({ Text(none) }, { open = false; onPick(null) })
            for ((value, name) in options) DropdownMenuItem({ Text(name) }, { open = false; onPick(value) })
        }
    }
}

@Composable
private fun AddButton(text: String, onClick: () -> Unit) = TextButton(onClick) {
    Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
    Text(text, Modifier.padding(start = 4.dp))
}

/** Something with an icon, a name and a few facts. */
@Composable
private fun Line(
    icon: String, title: String, facts: List<String?>, modifier: Modifier = Modifier, end: @Composable () -> Unit = {}, more: @Composable ColumnScope.() -> Unit = {},
) = Row(modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
    Text(icon, fontSize = 22.sp)
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        for (fact in facts) if (!fact.isNullOrBlank()) Text(fact, color = Muted, style = MaterialTheme.typography.bodyMedium)
        more()
    }
    end()
}

@Composable
private fun Badge(text: String, bad: Boolean = false) = Text(
    text,
    Modifier.background(if (bad) MaterialTheme.colorScheme.errorContainer else GreenSoft, MaterialTheme.shapes.small).padding(8.dp, 3.dp),
    color = if (bad) MaterialTheme.colorScheme.onErrorContainer else Ink, style = MaterialTheme.typography.labelMedium,
)

@Composable
private fun Badges(o: Occurrence) = Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    if (o.resolvedOn != null) Badge("Ustąpił") else if (o.lasts(LocalDate.now())) Badge("Trwa", bad = true)
    if (o.problemId != null) Badge(o.diagnosis.label)
}

/** An occurrence, or a preventive check, in the history. */
@Composable
fun RecordRow(snapshot: Snapshot, record: HealthRecord, showPlant: Boolean = true, photos: List<ShownPhoto> = emptyList()) {
    val ui = LocalUi.current
    val health = snapshot.health
    when (record) {
        is HealthRecord.Seen -> {
            val o = record.occurrence
            Line(
                health.problemIcon(o.problemId), health.problemName(o.problemId),
                listOf(snapshot.plantName(o.subject).takeIf { showPlant }, "${o.noticedOn.relative()}, ${o.summary()}"),
                Modifier.clickable { ui.nav.open(Screen.Occurrence(o.id)) }, { Badges(o) },
            )
        }
        is HealthRecord.Prevention -> {
            val check = record.check
            val subject = Subject(check.speciesId.orEmpty(), check.plantId)
            Line(
                CHECK_ICON, "Kontrola: ${health.problemName(check.problemId)}",
                listOf(snapshot.plantName(subject).takeIf { showPlant }, check.checkedOn.relative(), check.notes),
                Modifier.clickable { ui.form = HealthForm.Checked(subject, null, check.problemId, editing = check) },
                { Badge(check.result.label, bad = check.result == CheckResult.Symptoms) },
            ) { PhotoStrip(photos, subject, About(checkId = check.id)) }
        }
    }
}

@Composable
private fun PhotoStrip(photos: List<ShownPhoto>, subject: Subject, about: About, shown: List<ShownPhoto> = photos.of(subject, about)) {
    val ui = LocalUi.current
    if (shown.isEmpty()) return
    LazyRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(shown, { it.photo.id }) { Thumb(it, Modifier.size(72.dp, 92.dp)) { ui.nav.open(Screen.Viewer(subject, it.photo.id, about)) } }
    }
}

fun LazyListScope.forecasts(snapshot: Snapshot, forecasts: List<Forecast>) {
    if (forecasts.isEmpty()) return
    item("forecasts") {
        Section("Warto sprawdzić wcześniej")
        Text(
            "Ten sam problem pojawił się na tej samej roślinie o podobnej porze dwa sezony z rzędu. To tylko obejrzenie rośliny, bez oprysku na zapas.",
            color = Muted, style = MaterialTheme.typography.bodyMedium,
        )
    }
    items(forecasts, { it.key }) { ForecastCard(snapshot, it) }
}

/** A proposal to look at a plant early, to add to the calendar or turn down. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ForecastCard(snapshot: Snapshot, forecast: Forecast) {
    val ui = LocalUi.current
    val plant = snapshot.plants[forecast.plantId] ?: return
    val subject = Subject(plant.speciesId, plant.id)
    var day by remember(forecast) { mutableStateOf(forecast.checkOn) }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).background(Card, MaterialTheme.shapes.medium).padding(12.dp), Arrangement.spacedBy(4.dp),
    ) {
        Text("$CHECK_ICON ${snapshot.health.problemName(forecast.problemId)} · ${snapshot.plantName(subject)}", style = MaterialTheme.typography.titleMedium)
        Text("Zauważone wcześniej: ${forecast.basedOn.joinToString { it.noticedOn.full() }}.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            DayButton(day, "Dzień kontroli") { if (it != null) day = it }
            TextButton({ ui.nav.open(Screen.History(HistoryFilter(subject, forecast.problemId))) }) { Text("Historia") }
            Button({ ui.act({ ui.say("Kontrola jest w kalendarzu.") }) { ui.app.gardens.acceptForecast(forecast, day) } }, enabled = !ui.busy) { Text("Dodaj do kalendarza") }
            TextButton({ ui.act { ui.app.gardens.rejectForecast(forecast) } }, enabled = !ui.busy) { Text("Nie trzeba") }
        }
    }
}

private fun LazyListScope.products(snapshot: Snapshot, all: Boolean, onAll: (Boolean) -> Unit) {
    val today = LocalDate.now()
    val products = snapshot.health.products
    val shown = products.filter { all || it.available(today) }
    item("products") {
        val ui = LocalUi.current
        Section("Moje środki") { AddButton("Dodaj") { ui.form = HealthForm.OfProduct() } }
        if (products.isNotEmpty()) {
            val hidden = products.count { !it.available(today) }
            FilterChip(!all, { onAll(!all) }, { Text("Tylko dostępne" + if (!all && hidden > 0) " (ukryte: $hidden)" else "") })
        }
        if (shown.isEmpty()) {
            Text(
                if (products.isEmpty()) "Zapisz, co masz w domu: na mszyce, na choroby grzybowe i inne." else "Nie masz teraz dostępnych środków.",
                Modifier.padding(vertical = 8.dp), color = Muted,
            )
        }
    }
    items(shown, { it.id }) { ProductRow(snapshot, it, today) }
}

@Composable
private fun ProductRow(snapshot: Snapshot, product: Product, today: LocalDate) {
    val ui = LocalUi.current
    val uses = snapshot.health.uses(product.id)
    Line(
        TREATMENT_ICON, product.name,
        listOf(
            listOfNotNull(product.purpose, product.activeSubstance).joinToString(),
            listOfNotNull(product.quantity(), product.expiresOn?.let { "ważny do ${it.full()}" }).joinToString(),
        ),
        Modifier.clickable { ui.form = HealthForm.OfProduct(product) },
        { if (product.usedUpOn != null) Badge("Zużyty") else if (product.expired(today)) Badge("Po terminie", bad = true) },
    ) {
        if (uses > 0) Link("Użyty: ${count(uses, "raz", "razy", "razy")}") { ui.nav.open(Screen.History(HistoryFilter(productId = product.id))) }
    }
}

@Composable
private fun Link(text: String, onClick: () -> Unit) = TextButton(onClick, contentPadding = PaddingValues(0.dp)) { Text(text) }

private fun LazyListScope.problems(snapshot: Snapshot) {
    val health = snapshot.health
    item("problems") {
        val ui = LocalUi.current
        Section("Szkodniki i choroby") { AddButton("Dodaj") { ui.form = HealthForm.OfProblem() } }
        Text(
            "Z tej listy wybierasz, zapisując problem na roślinie. Każdy może wystąpić wiele razy, na różnych roślinach.",
            color = Muted, style = MaterialTheme.typography.bodyMedium,
        )
        val unknown = health.occurrences.count { it.problemId == null }
        if (unknown > 0) {
            Text("$UNKNOWN_PROBLEM: ${count(unknown, "wpis czeka", "wpisy czekają", "wpisów czeka")} w historii na rozpoznanie.", Modifier.padding(top = 8.dp), color = Muted)
        }
    }
    items(health.problems, { it.id }) { ProblemRow(snapshot, it) }
}

@Composable
private fun ProblemRow(snapshot: Snapshot, problem: Problem) {
    val ui = LocalUi.current
    val seen = snapshot.health.occurrences.filter { it.problemId == problem.id }
    Line(problem.kind.icon, problem.name, listOf(problem.kind.label), Modifier.clickable { ui.form = HealthForm.OfProblem(problem) }) {
        if (seen.isNotEmpty()) {
            Link("${count(seen.size, "wystąpienie", "wystąpienia", "wystąpień")}, ostatnio ${seen.maxOf { it.noticedOn }.relative()}") {
                ui.nav.open(Screen.History(HistoryFilter(problemId = problem.id)))
            }
        }
    }
}

/** One occurrence: when it was noticed, and each treatment and check since. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OccurrenceScreen(snapshot: Snapshot, photos: List<ShownPhoto>, id: String) {
    val ui = LocalUi.current
    val health = snapshot.health
    val o = health.occurrence(id)
    // Deleted in the meantime, here or by someone else.
    LaunchedEffect(o == null) { if (o == null) ui.nav.back() }
    if (o == null) return
    val about = About(occurrenceId = o.id)
    val pictures = remember(photos, o) { photos.of(o.subject, about) }
    val planned = snapshot.tasks.filter { it.occurrenceId == o.id && it.doneOn == null }.sortedBy { it.dueOn }
    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = {
            PageBar("${health.problemIcon(o.problemId)} ${health.problemName(o.problemId)}", ui.nav::back) {
                IconButton({ ui.form = HealthForm.Noticed(editing = o) }) { Icon(Icons.Rounded.Edit, "Zmień wpis") }
            }
        },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            item("about") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        if (o.plantId != null) Link(snapshot.plantName(o.subject)) { ui.nav.open(Screen.Page(o.subject)) }
                        else Text(snapshot.plantName(o.subject))
                        if (o.problemId != null) Link("Ten sam problem gdzie indziej i dawniej") { ui.nav.open(Screen.History(HistoryFilter(problemId = o.problemId))) }
                        else Link("Ustal rozpoznanie") { ui.form = HealthForm.Noticed(editing = o) }
                    }
                    Badges(o)
                }
                health.problem(o.problemId)?.notes?.let {
                    Text(it, Modifier.padding(vertical = 6.dp).fillMaxWidth().background(GreenSoft, MaterialTheme.shapes.medium).padding(12.dp))
                }
            }
            item("actions") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ ui.form = HealthForm.Treated(o) }) { Text("Zapisz zabieg") }
                    Button({ ui.form = HealthForm.Checked(o.subject, o.id, o.problemId) }) { Text("Zapisz kontrolę") }
                    OutlinedButton({ ui.form = HealthForm.Planned(o) }) { Text("Zaplanuj kontrolę") }
                    OutlinedButton({ ui.nav.open(Screen.Camera(o.subject, about)) }) {
                        Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(20.dp))
                        Text("Zdjęcie", Modifier.padding(start = 8.dp))
                    }
                    if (pictures.size > 1) {
                        OutlinedButton({ ui.nav.open(Screen.Compare(o.subject, about)) }) {
                            Icon(Icons.Rounded.Compare, null, Modifier.size(20.dp))
                            Text("Porównaj", Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
            for (task in planned) item(task.id) {
                var editing by remember { mutableStateOf(false) }
                TaskRow(snapshot, task, showPlace = false) { editing = true }
                if (editing) TaskSheet(snapshot, TaskEdit(task, null)) { editing = false }
            }
            item("course") { Section("Przebieg") }
            item("noticed") {
                Line(health.problemIcon(o.problemId), "Zauważono", listOf(dated(o.noticedOn, o.severity?.label?.let { "nasilenie: ${it.lowercase(POLISH)}" }), o.symptoms)) {
                    PhotoStrip(photos, o.subject, about, pictures.filter { it.photo.checkId == null })
                }
            }
            items(o.steps(), { if (it is Step.Done) it.treatment.id else (it as Step.Checked).check.id }) { step ->
                when (step) {
                    is Step.Done -> {
                        val t = step.treatment
                        Line(
                            TREATMENT_ICON, "Zabieg: ${health.nameOf(t)}",
                            listOf(dated(t.doneOn, t.method.takeIf { t.productId != null }, t.dose?.let { "dawka: $it" }), t.notes),
                            Modifier.clickable { ui.form = HealthForm.Treated(o, t) },
                        )
                    }
                    is Step.Checked -> {
                        val c = step.check
                        Line(
                            CHECK_ICON, "Kontrola: ${c.result.label.lowercase(POLISH)}",
                            listOf(dated(c.checkedOn, c.severity?.label?.let { "nasilenie: ${it.lowercase(POLISH)}" }), c.notes),
                            Modifier.clickable { ui.form = HealthForm.Checked(o.subject, o.id, o.problemId, editing = c) },
                        ) { PhotoStrip(photos, o.subject, about, pictures.filter { it.photo.checkId == c.id }) }
                    }
                }
            }
        }
    }
}

private fun dated(day: LocalDate, vararg facts: String?) = (listOf(day.full()) + facts.filterNotNull()).joinToString()
