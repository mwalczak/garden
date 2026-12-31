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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalDensity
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
import com.mwalczak.garden.data.OccurrenceStatus
import com.mwalczak.garden.data.POLISH
import com.mwalczak.garden.data.Problem
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Step
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.TREATMENT_ICON
import com.mwalczak.garden.data.TreatmentEffect
import com.mwalczak.garden.data.UNKNOWN_PROBLEM
import com.mwalczak.garden.data.beforeAndAfter
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.count
import com.mwalczak.garden.data.history
import com.mwalczak.garden.data.isCheck
import com.mwalczak.garden.data.json
import com.mwalczak.garden.data.matches
import com.mwalczak.garden.data.nameOf
import com.mwalczak.garden.data.of
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.plantName
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.steps
import com.mwalczak.garden.data.summary
import com.mwalczak.garden.data.words

val Forecast.key get() = "$plantId $problemId $season"
private val FilterSaver = Saver<HistoryFilter, String>(
    save = { json.encodeToString(HistoryFilter.serializer(), it) }, restore = { json.decodeFromString(HistoryFilter.serializer(), it) },
)

/** Which part of the health screen has the products. */
const val PRODUCTS = 1

@Composable
fun HealthScreen(snapshot: Snapshot, photos: List<ShownPhoto>, start: Int) {
    val ui = LocalUi.current
    var part by rememberSaveable { mutableIntStateOf(start) }
    var filter by rememberSaveable(stateSaver = FilterSaver) { mutableStateOf(HistoryFilter()) }
    Scaffold(
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, 
        topBar = {
            PageBar("Zdrowie", ui.nav::back) {
                when (part) {
                    0 -> AddProblem(snapshot, filter)
                    PRODUCTS -> BarAction("Dodaj środek") { ui.form = HealthForm.OfProduct() }
                    else -> BarAction("Dodaj szkodnika lub chorobę") { ui.form = HealthForm.OfProblem() }
                }
            }
        },
    ) { inside ->
        Box(Modifier.padding(inside)) { HealthTab(snapshot, photos, part, { part = it }, filter) { filter = it } }
    }
}

/** Notes a pest or a disease, on what the history is narrowed to. */
@Composable
private fun AddProblem(snapshot: Snapshot, filter: HistoryFilter) {
    val ui = LocalUi.current
    if (snapshot.garden.plants.isNotEmpty() || snapshot.garden.sections.isNotEmpty()) BarAction("Dodaj obserwację") { ui.form = HealthForm.Noticed(subject = filter.subject, sectionId = filter.sectionId) }
}

/** Pests and diseases: what happened, what there is to use, and the list to choose from. */
@Composable
private fun HealthTab(snapshot: Snapshot, photos: List<ShownPhoto>, part: Int, onPart: (Int) -> Unit, filter: HistoryFilter, onFilter: (HistoryFilter) -> Unit) {
    var stock by rememberSaveable(stateSaver = StockSaver) { mutableStateOf(Stock()) }
    Column(Modifier.fillMaxSize()) {
        ViewSwitch(listOf("Historia", "Środki", "Problemy"), part, Modifier.fillMaxWidth().padding(horizontal = 16.dp), onPart)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            when (part) {
                0 -> history(snapshot, photos, filter, onFilter)
                PRODUCTS -> products(snapshot, photos, stock) { stock = it }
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
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, topBar = { PageBar(if (start.treated) "Zabiegi" else "Historia zdrowia", ui.nav::back) { AddProblem(snapshot, filter) } },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp)) {
            history(snapshot, photos, filter) { filter = it }
        }
    }
}

private fun LazyListScope.history(snapshot: Snapshot, photos: List<ShownPhoto>, filter: HistoryFilter, onFilter: (HistoryFilter) -> Unit) {
    val health = snapshot.health
    val of = filter.subject
    fun fits(species: String?, plant: String?, problem: String?, section: String? = null) =
        (filter.sectionId == null || section == filter.sectionId) && (of == null || if (of.plantId != null) plant == of.plantId else species == of.speciesId) && (filter.problemId == null || problem == filter.problemId)
    val early = if (filter.treated) emptyList() else health.forecasts.filter { fits(snapshot.plants[it.plantId]?.speciesId, it.plantId, it.problemId) }
    forecasts(snapshot, early, first = true)
    val planned = snapshot.tasks.filter { t ->
        val seen = health.occurrence(t.occurrenceId)
        t.isCheck && t.doneOn == null &&
            fits(seen?.speciesId ?: snapshot.plants[t.plantId]?.speciesId, seen?.plantId ?: t.plantId, t.problemId ?: seen?.problemId, seen?.sectionId)
    }.sortedBy { it.dueOn }
    val waiting = planned.isNotEmpty() && !filter.treated
    if (waiting) {
        item("planned") { Section("Zaplanowane kontrole", first = early.isEmpty()) }
        items(planned, { it.id }) { task ->
            var editing by remember { mutableStateOf(false) }
            TaskRow(snapshot, task) { editing = true }
            if (editing) TaskSheet(snapshot, TaskEdit(task, null)) { editing = false }
        }
    }
    item("history") {
        Section("Historia", first = early.isEmpty() && !waiting)
    }
    val everything = health.history(HistoryFilter())
    val records = health.history(filter).filter { filter.search.isBlank() || matches(snapshot.words(it), filter.search.trim()) }
    if (everything.isNotEmpty()) item("filters") { Filters(snapshot, everything, filter, records.size, onFilter) }
    if (records.isEmpty()) {
        item("nothing") {
            if (everything.isNotEmpty() && filter != HistoryFilter(of)) NothingFits({ onFilter(HistoryFilter()) })
            else EmptyList("Nic tu jeszcze nie ma. Zapisz, gdy zauważysz na roślinie albo w całej strefie szkodnika lub chorobę, żeby za rok wiedzieć, co pomogło.")
        }
    }
    for ((year, inYear) in records.groupBy { it.year }) {
        item("year $year") { Text(year?.toString() ?: "Data nieznana", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium) }
        items(inYear, { it.id }) { RecordRow(snapshot, it, photos = photos) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Filters(snapshot: Snapshot, records: List<HealthRecord>, filter: HistoryFilter, found: Int, onFilter: (HistoryFilter) -> Unit) {
    val health = snapshot.health
    val subjects = (records.map { r ->
        when (r) {
            is HealthRecord.Seen -> r.occurrence.subject
            is HealthRecord.Prevention -> Subject(r.check.speciesId.orEmpty(), r.check.plantId)
            is HealthRecord.Used -> Subject(r.treatment.speciesId, r.treatment.plantId)
        }
    }.filter { it.plantId != null } + listOfNotNull(filter.subject)).distinct()
    fun nameOf(s: Subject) = if (s.plantId != null) snapshot.plantName(s) else snapshot.species[s.speciesId]?.let { "${it.emoji} ${it.name}, wszystkie" }.orEmpty()
    val criteria = listOfNotNull(
        filter.subject?.let { Criterion(nameOf(it)) { onFilter(filter.copy(subject = null)) } },
        filter.sectionId?.let { Criterion(snapshot.section(it)?.title.orEmpty()) { onFilter(filter.copy(sectionId = null)) } },
        filter.status?.let { Criterion(it.label) { onFilter(filter.copy(status = null)) } },
        filter.problemId?.let { Criterion(health.problemName(it)) { onFilter(filter.copy(problemId = null)) } },
        filter.productId?.let { id -> Criterion(health.products.firstOrNull { it.id == id }?.name.orEmpty()) { onFilter(filter.copy(productId = null)) } },
        filter.year?.let { Criterion("$it") { onFilter(filter.copy(year = null)) } },
        if (filter.treated) Criterion("Tylko z zabiegami") { onFilter(filter.copy(treated = false)) } else null,
    )
    FilterBar(
        filter.search, { onFilter(filter.copy(search = it)) }, criteria, { words -> onFilter(HistoryFilter(search = if (words) "" else filter.search)) }, found,
        title = "Filtry historii", said = { count(it, "wpis", "wpisy", "wpisów") },
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pick("Roślina", "Wszystkie", subjects.map { it to nameOf(it) }, filter.subject) { onFilter(filter.copy(subject = it)) }
            SectionPick(snapshot, filter.sectionId) { onFilter(filter.copy(sectionId = it)) }
            Pick("Status", "Dowolny", OccurrenceStatus.entries.map { it to it.label }, filter.status) { onFilter(filter.copy(status = it)) }
            Pick("Problem", "Wszystkie", health.problems.map { it.id to it.name }, filter.problemId) { onFilter(filter.copy(problemId = it)) }
            if (health.products.isNotEmpty()) Pick("Środek", "Dowolny", health.products.map { it.id to it.name }, filter.productId) { onFilter(filter.copy(productId = it)) }
            Pick("Sezon", "Wszystkie", records.mapNotNull { it.year }.distinct().map { it to "$it" }, filter.year) { onFilter(filter.copy(year = it)) }
            FilterChip(filter.treated, { onFilter(filter.copy(treated = !filter.treated)) }, { Text("Tylko z zabiegami") })
        }
    }
}

/** A choice from a list that opens; `none` is the one that stands for no choice. */
@Composable
fun <T : Any> Pick(label: String, none: String?, options: List<Pair<T, String>>, chosen: T?, icon: @Composable (T) -> Unit = {}, onPick: (T?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            chosen != null, { open = true },
            { Text(options.firstOrNull { it.first == chosen }?.second ?: label, maxLines = shortText, overflow = TextOverflow.Ellipsis) },
            trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null, Modifier.size(20.dp)) },
        )
        DropdownMenu(open, { open = false }, containerColor = Card) {
            if (none != null) DropdownMenuItem({ Text(none) }, { open = false; onPick(null) })
            for ((value, name) in options) DropdownMenuItem({ Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { icon(value); Text(name) } }, { open = false; onPick(value) })
        }
    }
}

@Composable
fun AddButton(text: String, onClick: () -> Unit) = TextButton(onClick, contentPadding = PaddingValues(end = 12.dp), shape = MaterialTheme.shapes.small) {
    Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
    Text(text, Modifier.padding(start = 4.dp))
}

/** Something with an icon, a name and a few facts. */
@Composable
fun Line(
    icon: String, title: String, facts: List<String?>, modifier: Modifier = Modifier, end: @Composable () -> Unit = {}, more: @Composable ColumnScope.() -> Unit = {},
) = Row(modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = BESIDE), Arrangement.spacedBy(12.dp)) {
    // Beside the name there is no room for more in large letters.
    val under = LocalDensity.current.fontScale > 1.4f
    Text(icon, fontSize = 22.sp)
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        for (fact in facts) if (!fact.isNullOrBlank()) Text(fact, color = Muted, style = MaterialTheme.typography.bodyMedium)
        if (under) end()
        more()
    }
    if (!under) end()
}

@Composable
fun Badge(text: String, bad: Boolean = false) = Text(
    text,
    Modifier.background(if (bad) MaterialTheme.colorScheme.errorContainer else GreenSoft, MaterialTheme.shapes.small).padding(8.dp, 3.dp),
    color = if (bad) MaterialTheme.colorScheme.onErrorContainer else Ink, style = MaterialTheme.typography.bodyMedium,
)

@Composable
private fun Badges(o: Occurrence) = Column(horizontalAlignment = if (LocalDensity.current.fontScale > 1.4f) Alignment.Start else Alignment.End, verticalArrangement = Arrangement.spacedBy(NEAR)) {
    Badge(o.status.label, bad = o.status == OccurrenceStatus.Active)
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
                listOf(snapshot.placeOf(o).takeIf { showPlant }, "${o.noticed(relative = true)}, ${o.summary()}"),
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
        is HealthRecord.Used -> UseRow(snapshot, record.treatment, health.nameOf(record.treatment), showPlace = showPlant) {
            record.treatment.productId?.let { ui.nav.open(Screen.ProductCard(it)) }
        }
    }
}

@Composable
fun PhotoStrip(photos: List<ShownPhoto>, subject: Subject, about: About, shown: List<ShownPhoto> = photos.of(subject, about)) {
    val ui = LocalUi.current
    if (shown.isEmpty()) return
    LazyRow(Modifier.padding(top = BESIDE), horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
        items(shown, { it.photo.id }) { Thumb(it, Modifier.size(72.dp, 92.dp)) { ui.nav.open(Screen.Viewer(subject, it.photo.id, about)) } }
    }
}

fun LazyListScope.forecasts(snapshot: Snapshot, forecasts: List<Forecast>, first: Boolean = false) {
    if (forecasts.isEmpty()) return
    item("forecasts") {
        Section("Warto sprawdzić wcześniej", info = "Ten sam problem pojawił się na tej samej roślinie o podobnej porze dwa sezony z rzędu. To tylko obejrzenie rośliny, bez oprysku na zapas.", first = first)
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
    var rejecting by remember { mutableStateOf(false) }
    if (rejecting) Confirm("Nie planować tej kontroli?", "W tym sezonie aplikacja już jej nie podpowie. Kontrolę można zawsze zaplanować samemu.", "Nie planuj", { rejecting = false }, lost = false) {
        ui.act { ui.app.gardens.rejectForecast(forecast) }
    }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).background(Card, MaterialTheme.shapes.large).padding(12.dp), Arrangement.spacedBy(4.dp),
    ) {
        Text("$CHECK_ICON ${snapshot.health.problemName(forecast.problemId)} · ${snapshot.plantName(subject)}", style = MaterialTheme.typography.titleMedium)
        Text("Zauważone wcześniej: ${forecast.basedOn.joinToString { it.noticedOn.short() }}.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            DayButton(day, "Dzień kontroli") { if (it != null) day = it }
            TextButton({ ui.nav.open(Screen.History(HistoryFilter(subject, forecast.problemId))) }) { Text("Historia") }
            Button({ ui.act({ ui.say("Kontrola jest w kalendarzu.") }) { ui.app.gardens.acceptForecast(forecast, day) } }, enabled = !ui.busy) { Text("Dodaj do kalendarza") }
            TextButton({ rejecting = true }, enabled = !ui.busy) { Text("Nie trzeba") }
        }
    }
}

@Composable
fun Link(text: String, onClick: () -> Unit) = TextButton(onClick, shape = RectangleShape, contentPadding = PaddingValues(0.dp)) { Text(text) }

private fun LazyListScope.problems(snapshot: Snapshot) {
    val health = snapshot.health
    item("problems") {
        Section("Szkodniki i choroby", first = true)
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
fun ProblemRow(snapshot: Snapshot, problem: Problem) {
    val ui = LocalUi.current
    val seen = snapshot.health.occurrences.filter { it.problemId == problem.id }
    Line(problem.kind.icon, problem.name, listOf(problem.kind.label), Modifier.clickable { ui.form = HealthForm.OfProblem(problem) }) {
        if (seen.isNotEmpty()) {
            Link("${count(seen.size, "wystąpienie", "wystąpienia", "wystąpień")}, ostatnio: ${seen.maxBy { it.noticedOrder }.noticed(relative = true)}") {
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
    LaunchedEffect(o == null) { if (o == null) ui.nav.leave() }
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
                        if (o.plantId != null) WithCorrection(snapshot.species[o.subject.speciesId].takeIf { snapshot.plants[o.plantId]?.toIdentify != true }) { Box(Modifier.weight(1f)) { Link(snapshot.placeOf(o)) { ui.nav.open(Screen.Page(o.subject)) } } }
                        else if (o.sectionId != null) Link(snapshot.placeOf(o)) { ui.nav.open(Screen.Photos(o.sectionId)) }
                        else Text(snapshot.placeOf(o))
                        if (o.problemId != null) Link("Ten sam problem gdzie indziej i dawniej") { ui.nav.open(Screen.History(HistoryFilter(problemId = o.problemId))) }
                        else Link("Ustal rozpoznanie") { ui.form = HealthForm.Noticed(editing = o) }
                    }
                    if (o.problemId != null) Badge(o.diagnosis.label)
                }
                Chips("Status", OccurrenceStatus.entries.map { it to it.label }, o.status) { status ->
                    suspend fun save(status: OccurrenceStatus) = ui.app.gardens.saveRecord("occurrences", o.id, body("status" to status.name.lowercase()))
                    if (status != null && status != o.status) ui.act({ ui.undoable("Status: ${status.label.lowercase()}.") { save(o.status) } }) { save(status) }
                }
                health.problem(o.problemId)?.notes?.let {
                    Text(it, Modifier.padding(vertical = 6.dp).fillMaxWidth().background(GreenSoft, MaterialTheme.shapes.large).padding(12.dp))
                }
            }
            item("actions") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ ui.form = HealthForm.Treated(o) }) { Text("Zapisz zabieg") }
                    OutlinedButton({ ui.form = HealthForm.Checked(o.subject, o.id, o.problemId) }) { Text("Zapisz kontrolę") }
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
                Line(health.problemIcon(o.problemId), "Zauważono", listOf(dated(o.noticed(), o.severity?.label?.let { "nasilenie: ${it.lowercase(POLISH)}" }), o.symptoms)) {
                    PhotoStrip(photos, o.subject, about, pictures.filter { it.photo.checkId == null })
                }
            }
            items(o.steps(), { if (it is Step.Done) it.treatment.id else (it as Step.Checked).check.id }) { step ->
                when (step) {
                    is Step.Done -> {
                        val t = step.treatment
                        Line(
                            TREATMENT_ICON, "Zabieg: ${health.nameOf(t)}",
                            listOf(dated(t.doneOn.short(), t.method.takeIf { t.productId != null }, t.dose?.let { "dawka: $it" }), t.notes),
                            Modifier.clickable { ui.form = HealthForm.Treated(o, t) },
                            { t.effect?.let { Badge(it.label, bad = it == TreatmentEffect.NoEffect) } },
                        ) {
                            val pair = remember(pictures, t) { o.beforeAndAfter(t, pictures) }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                if (pair != null) Link("Zdjęcia przed i po") { ui.nav.open(Screen.Compare(o.subject, about, pair.toList().map { it.photo.id })) }
                                if (t.effect == null) Link("Oceń skuteczność") { ui.form = HealthForm.Treated(o, t) }
                            }
                        }
                    }
                    is Step.Checked -> {
                        val c = step.check
                        Line(
                            CHECK_ICON, "Kontrola: ${c.result.label.lowercase(POLISH)}",
                            listOf(dated(c.checkedOn.short(), c.severity?.label?.let { "nasilenie: ${it.lowercase(POLISH)}" }), c.notes),
                            Modifier.clickable { ui.form = HealthForm.Checked(o.subject, o.id, o.problemId, editing = c) },
                        ) { PhotoStrip(photos, o.subject, about, pictures.filter { it.photo.checkId == c.id }) }
                    }
                }
            }
        }
    }
}

private fun dated(day: String, vararg facts: String?) = (listOf(day) + facts.filterNotNull()).joinToString()
