package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.About
import com.mwalczak.garden.data.CheckResult
import com.mwalczak.garden.data.Diagnosis
import com.mwalczak.garden.data.Equipment
import com.mwalczak.garden.data.Harvest
import com.mwalczak.garden.data.MONTHS
import com.mwalczak.garden.data.Occurrence
import com.mwalczak.garden.data.OccurrenceStatus
import com.mwalczak.garden.data.POLISH
import com.mwalczak.garden.data.PickedDocument
import com.mwalczak.garden.data.PlantCheck
import com.mwalczak.garden.data.Problem
import com.mwalczak.garden.data.ProblemKind
import com.mwalczak.garden.data.Product
import com.mwalczak.garden.data.Purchase
import com.mwalczak.garden.data.SeedPacket
import com.mwalczak.garden.data.Severity
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.Treatment
import com.mwalczak.garden.data.TreatmentEffect
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.placeOf
import com.mwalczak.garden.data.plantName
import java.time.LocalDate

/** What is being recorded about plant health; with `editing`, changed. */
sealed interface HealthForm {
    data class Noticed(
        val editing: Occurrence? = null, val subject: Subject? = null, val problemId: String? = null, val day: LocalDate? = null, val severity: Severity? = null,
        val sectionId: String? = null,
    ) : HealthForm
    data class Treated(val occurrence: Occurrence, val editing: Treatment? = null) : HealthForm
    /** Without an occurrence, a preventive check. It completes `task`, its reminder. */
    data class Checked(
        val subject: Subject, val occurrenceId: String?, val problemId: String?, val task: Task? = null, val editing: PlantCheck? = null,
    ) : HealthForm
    /** A reminder in the calendar. */
    data class Planned(val occurrence: Occurrence) : HealthForm
    data class OfProduct(val editing: Product? = null, val homemade: Boolean = false) : HealthForm
    /** A product used without any problem. */
    data class Used(val product: Product, val editing: Treatment? = null) : HealthForm
    /** A homemade product made again. */
    data class Made(val product: Product) : HealthForm
    data class OfProblem(val editing: Problem? = null) : HealthForm
    /** A tool or a machine: not health, but recorded in the same way. */
    data class OfEquipment(val editing: Equipment? = null) : HealthForm
    data class OfEntry(val equipment: Equipment, val editing: Equipment.Entry? = null) : HealthForm
    data class OfDocument(val equipment: Equipment, val picked: PickedDocument) : HealthForm
    /** With `photos`, those of the gallery that show it, chosen before. */
    data class OfHarvest(val harvest: Harvest, val photos: List<String> = emptyList()) : HealthForm
    data class OfSeeds(val editing: SeedPacket? = null) : HealthForm
    data class OfPurchase(val editing: Purchase? = null) : HealthForm
}

/** The form with the result of a planned check; null for other work, and when its plant is gone. */
fun Snapshot.checkOf(task: Task): HealthForm.Checked? {
    val seen = health.occurrence(task.occurrenceId)
    if (seen != null) return HealthForm.Checked(seen.subject, seen.id, seen.problemId, task)
    val plant = plants[task.plantId] ?: return null
    return task.problemId?.let { HealthForm.Checked(Subject(plant.speciesId, plant.id), null, it, task) }
}

@Composable
fun HealthSheet(snapshot: Snapshot, form: HealthForm) = when (form) {
    is HealthForm.Noticed -> NoticedSheet(snapshot, form)
    is HealthForm.Treated -> TreatedSheet(snapshot, form)
    is HealthForm.Checked -> CheckedSheet(snapshot, form)
    is HealthForm.Planned -> PlannedSheet(snapshot, form.occurrence)
    is HealthForm.OfProduct -> ProductSheet(snapshot, form)
    is HealthForm.Used -> UsedSheet(snapshot, form)
    is HealthForm.Made -> MadeSheet(form.product)
    is HealthForm.OfProblem -> ProblemSheet(snapshot, form.editing)
    is HealthForm.OfEquipment -> EquipmentSheet(form.editing)
    is HealthForm.OfEntry -> EntrySheet(form)
    is HealthForm.OfDocument -> DocumentSheet(form)
    is HealthForm.OfHarvest -> HarvestSheet(snapshot, form)
    is HealthForm.OfSeeds -> SeedsSheet(snapshot, form.editing)
    is HealthForm.OfPurchase -> PurchaseSheet(snapshot, form.editing)
}

class Deletion(val button: String, val question: String, val text: String, val list: String, val id: String, /** In the menu at the top, away from the other buttons. */ val inMenu: Boolean = false)

/**
 * A form at the bottom of the screen. `save` saves it and tells what to do next. With `photo`, a second button saves
 * and then `takes` a photo of what was saved.
 */
@Composable
fun FormSheet(
    title: String, ready: Boolean, save: suspend () -> Next, /** What is in the fields. */ typed: List<Any?>, button: String = "Zapisz", photo: String? = null, deletion: Deletion? = null,
    /** How it works, for those who ask. */ info: String? = null, content: @Composable ColumnScope.() -> Unit,
) {
    val ui = LocalUi.current
    var problem by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val close = { ui.form = null }
    fun submit(withPhoto: Boolean) {
        var next: Next? = null
        problem = null
        ui.act({
            close()
            next?.run {
                then()
                if (withPhoto && about != null) ui.nav.open(Screen.Camera(subject, about, note = note))
            }
        }, { problem = it }) { next = save() }
    }
    val withPhoto: (@Composable ((() -> Unit) -> Unit) -> Unit)? = if (photo == null) null else { submit ->
        OutlinedButton({ submit { submit(true) } }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
            Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(20.dp))
            Text(photo, Modifier.padding(start = 8.dp))
        }
    }
    EditSheet(title, typed, close, Saving(ready, button, problem, withPhoto, deletion?.takeIf { !it.inMenu }?.let { it.button to { deleting = true } }) { submit(false) }, info, menu = {
        if (deletion?.inMenu == true) Menu { close -> DropdownMenuItem({ Text(deletion.button, color = MaterialTheme.colorScheme.error) }, { close(); deleting = true }, enabled = !ui.busy) }
    }, content = content)
    if (deleting && deletion != null) {
        Confirm(deletion.question, deletion.text, "Usuń", { deleting = false }) {
            ui.act(close, { problem = it }) { if (deletion.list == "harvests") ui.app.gardens.deleteHarvest(deletion.id) else ui.app.gardens.deleteRecord(deletion.list, deletion.id) }
        }
    }
}

/** After saving a form. `subject` and `about` say what a photo of it is of. */
class Next(val subject: Subject? = null, val about: About? = null, val note: String = "", val then: () -> Unit = {})

fun text(value: String) = value.trim().ifEmpty { null }

/** `needed` is said below when it is empty though saving was tried. */
@Composable
fun TextField(value: String, onChange: (String) -> Unit, label: String, limit: Int, example: String? = null, lines: Int = 1, modifier: Modifier = Modifier, needed: String? = null) {
    val lacks = needed != null && value.isBlank() && LocalTried.current
    OutlinedTextField(
        value, { onChange(it.take(limit)) }, modifier.fillMaxWidth(), label = { Text(label) }, placeholder = example?.let { { Text(it) } }, isError = lacks,
        supportingText = if (lacks) ({ Text(needed) }) else null,
        singleLine = lines == 1, minLines = lines, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
}

/** One of a few; touching the chosen one again takes the choice back when `clearable`. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T : Any> Chips(label: String, options: List<Pair<T, String>>, chosen: T?, clearable: Boolean = false, onPick: (T?) -> Unit) = Column {
    Text(label, color = Muted, style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((value, name) in options) FilterChip(value == chosen, { onPick(value.takeUnless { clearable && it == chosen }) }, { Text(name) })
    }
}

@Composable
private fun SeverityChips(chosen: Severity?, onPick: (Severity?) -> Unit) = Chips("Nasilenie", Severity.entries.map { it to it.label }, chosen, clearable = true, onPick = onPick)

@Composable
private fun KindChips(chosen: ProblemKind, onPick: (ProblemKind) -> Unit) =
    Chips("Rodzaj", ProblemKind.entries.map { it to "${it.icon} ${it.label}" }, chosen) { if (it != null) onPick(it) }

/** How much is known of the day a problem was noticed. */
private enum class Known(val label: String) { Day("Dzień"), Month("Miesiąc i rok"), Year("Tylko rok"), Nothing("Nie wiem") }

/** Where a problem is, or a product was used. */
enum class Where(val label: String) { Plant("Roślina"), Section("Strefa"), Garden("Cały ogród") }

/** Chooses a plant or a section, and for a species or a plant whatever `button` opens. */
@Composable
fun WhereFields(snapshot: Snapshot, options: List<Where>, where: Where, onWhere: (Where) -> Unit, section: String?, onSection: (String?) -> Unit, plant: String, species: Species?, onPlant: () -> Unit) {
    val sections = snapshot.garden.sections
    val possible = options.filter { it != Where.Section || sections.isNotEmpty() }
    if (possible.size > 1) Chips("Gdzie", possible.map { it to it.label }, where) { if (it != null) onWhere(it) }
    when (where) {
        Where.Plant -> WithCorrection(species) { OutlinedButton(onPlant, Modifier.weight(1f)) { Text(plant) } }
        Where.Section -> Pick("Wybierz strefę", null, sections.map { it.id to it.title }, section, { id -> snapshot.section(id)?.let { SectionDot(it) } }, onSection)
        Where.Garden -> {}
    }
}

/** Where a problem is chosen, stands for one that is not on the list yet. */
private const val NEW = "new"

@Composable
private fun NoticedSheet(snapshot: Snapshot, form: HealthForm.Noticed) {
    val ui = LocalUi.current
    val health = snapshot.health
    val old = form.editing
    var subject by remember { mutableStateOf(old?.subject ?: form.subject) }
    var problem by remember { mutableStateOf(old?.problemId ?: form.problemId) }
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(ProblemKind.Pest) }
    var sure by remember { mutableStateOf(old?.diagnosis?.takeIf { old.problemId != null } ?: Diagnosis.Suspected) }
    var where by remember { mutableStateOf(if ((old?.sectionId ?: form.sectionId) != null) Where.Section else Where.Plant) }
    var section by remember { mutableStateOf(old?.sectionId ?: form.sectionId) }
    val today = LocalDate.now()
    var known by remember {
        mutableStateOf(if (old == null || old.noticedOn != null) Known.Day else if (old.noticedMonth != null) Known.Month else if (old.noticedYear != null) Known.Year else Known.Nothing)
    }
    var day by remember { mutableStateOf(old?.noticedOn ?: form.day ?: today) }
    var year by remember { mutableStateOf(old?.noticedYear ?: day.year) }
    var month by remember { mutableStateOf(old?.noticedMonth ?: day.monthValue) }
    var status by remember { mutableStateOf(old?.status ?: OccurrenceStatus.Active) }
    var symptoms by remember { mutableStateOf(old?.symptoms.orEmpty()) }
    var severity by remember { mutableStateOf(old?.severity ?: form.severity) }
    var choosing by remember { mutableStateOf(false) }

    suspend fun save(): Next {
        val gardens = ui.app.gardens
        val problemId = if (problem == NEW) {
            // Also there after saving the rest failed.
            gardens.state.value.snapshot?.health?.problems?.firstOrNull { it.name.lowercase(POLISH) == name.trim().lowercase(POLISH) }?.id
                ?: gardens.saveRecord("problems", null, body("name" to name.trim(), "kind" to kind.name.lowercase()))
        } else {
            problem
        }
        val plant = subject?.plantId
        val id = gardens.saveRecord(
            "occurrences", old?.id,
            body(
                "problem_id" to problemId, "diagnosis" to (if (problemId == null) Diagnosis.Undetermined else sure).name.lowercase(), "status" to status.name.lowercase(),
                "noticed_on" to day.takeIf { known == Known.Day },
                "noticed_year" to year.takeIf { known == Known.Year || known == Known.Month }, "noticed_month" to month.takeIf { known == Known.Month },
                "symptoms" to text(symptoms), "severity" to severity?.name?.lowercase(),
                *when {
                    where == Where.Section -> if (section != old?.sectionId) arrayOf("section_id" to section) else emptyArray()
                    plant != null && plant != old?.plantId -> arrayOf("plant_id" to plant)
                    else -> emptyArray()
                },
            ),
        )
        return Next(if (where == Where.Section) Subject("") else subject, About(occurrenceId = id)) { if (old == null) ui.nav.open(Screen.Occurrence(id)) }
    }
    FormSheet(
        if (old == null) "Szkodnik lub choroba" else "Zmień wpis", (if (where == Where.Section) section != null else subject?.plantId != null || old?.speciesId?.isNotEmpty() == true) && (problem != NEW || name.isNotBlank()), ::save,
        listOf(subject, problem, name, kind, sure, where, section, known, day, year, month, status, symptoms, severity),
        photo = if (old == null) "Zapisz i dodaj zdjęcie objawów" else null,
        deletion = old?.let { Deletion("Usuń wpis", "Usunąć wpis?", "Razem z zabiegami i kontrolami. Zdjęcia zostaną w galerii. Tego nie da się cofnąć.", "occurrences", it.id) },
    ) {
        val plant = subject?.takeIf { it.plantId != null || old != null && it.speciesId.isNotEmpty() }?.let(snapshot::plantName) ?: "Wybierz roślinę z planu"
        WhereFields(snapshot, listOf(Where.Plant, Where.Section), where, { where = it }, section, { section = it }, plant, snapshot.species[subject?.speciesId].takeIf { snapshot.plants[subject?.plantId]?.toIdentify != true }) { choosing = true }
        Lacking(where != Where.Section && subject?.plantId == null && old?.speciesId?.isNotEmpty() != true, "Wskaż roślinę.")
        Lacking(where == Where.Section && section == null, "Wskaż strefę.")
        Column {
            Text("Co to jest", color = Muted, style = MaterialTheme.typography.bodyMedium)
            Pick("Jeszcze nie wiem", "Jeszcze nie wiem", health.problems.map { it.id to "${it.kind.icon} ${it.name}" } + (NEW to "Nowy na liście…"), problem) { problem = it }
        }
        if (problem == NEW) {
            TextField(name, { name = it }, "Nazwa", 100, "np. Mszyce", needed = "Podaj nazwę.")
            KindChips(kind) { kind = it }
        }
        if (problem != null) Chips("Rozpoznanie", listOf(Diagnosis.Suspected, Diagnosis.Confirmed).map { it to it.label }, sure) { if (it != null) sure = it }
        Chips("Kiedy zauważono", Known.entries.map { it to it.label }, known) { if (it != null) known = it }
        if (known == Known.Day) DayButton(day, "Kiedy", pastOnly = true) { if (it != null) day = it }
        if (known == Known.Month || known == Known.Year) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (known == Known.Month) Pick("Miesiąc", null, MONTHS.mapIndexed { i, name -> i + 1 to name }, month) { if (it != null) month = it }
            Pick("Rok", null, (today.year downTo today.year - 30).map { it to "$it" }, year) { if (it != null) year = it }
        }
        Chips("Status", OccurrenceStatus.entries.map { it to it.label }, status) { if (it != null) status = it }
        SeverityChips(severity) { severity = it }
        TextField(symptoms, { symptoms = it }, "Objawy", 4000, "np. zwinięte liście, lepki nalot od spodu", lines = 2)
    }
    if (choosing) {
        SubjectPicker(snapshot, "Na której roślinie?", { choosing = false }, onePlant = true, first = subject?.takeIf { it.plantId == null && it.speciesId.isNotEmpty() }?.let { snapshot.species[it.speciesId] }) {
            subject = it
            choosing = false
        }
    }
}

@Composable
fun Labelled(label: String, content: @Composable () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(label, color = Muted, style = MaterialTheme.typography.bodyMedium)
    content()
}

@Composable
private fun TreatedSheet(snapshot: Snapshot, form: HealthForm.Treated) {
    val ui = LocalUi.current
    val old = form.editing
    val today = LocalDate.now()
    var day by remember { mutableStateOf(old?.doneOn ?: today) }
    var product by remember { mutableStateOf(old?.productId) }
    var method by remember { mutableStateOf(old?.method.orEmpty()) }
    var dose by remember { mutableStateOf(old?.dose.orEmpty()) }
    var notes by remember { mutableStateOf(old?.notes.orEmpty()) }
    var effect by remember { mutableStateOf(old?.effect) }
    val (available, others) = snapshot.health.products.partition { it.available(today) }
    FormSheet(
        if (old == null) "Zapisz zabieg" else "Zmień zabieg", product != null || method.isNotBlank(),
        {
            val about = if (old == null) arrayOf("occurrence_id" to form.occurrence.id) else emptyArray()
            ui.app.gardens.saveRecord(
                "treatments", old?.id,
                body(*about, "done_on" to day, "product_id" to product, "method" to text(method), "dose" to text(dose).takeIf { product != null }, "effect" to effect?.id, "notes" to text(notes)),
            )
            Next()
        },
        listOf(day, product, method, dose, notes, effect),
        deletion = old?.let { Deletion("Usuń zabieg", "Usunąć zabieg?", "Tego nie da się cofnąć.", "treatments", it.id) },
        info = "Zapisz to, co naprawdę zostało zrobione. Plany dodawaj jako pracę w kalendarzu.",
    ) {
        Labelled("Kiedy") { DayButton(day, "Kiedy", pastOnly = true) { if (it != null) day = it } }
        if (snapshot.health.products.isNotEmpty()) {
            Labelled("Środek") {
                Pick("Bez środka", "Bez środka", available.map { it.id to it.name } + others.map { it.id to "${it.name} (${if (it.usedUpOn != null) "zużyty" else "po terminie"})" }, product) { product = it }
            }
        }
        TextField(method, { method = it }, if (product == null) "Co zrobiono" else "Sposób (opcjonalnie)", 500, if (product == null) "np. spłukanie wodą, usunięcie liści" else "np. oprysk od spodu liści", needed = if (product == null) "Napisz, co zrobiono, albo wybierz środek." else null)
        if (product != null) TextField(dose, { dose = it }, "Użyta dawka", 200, "np. 2 ml na 1 l wody")
        EffectChips(effect) { effect = it }
        TextField(notes, { notes = it }, "Uwagi", 4000, lines = 2)
    }
}

/** Whether something helped: usually known only later. */
@Composable
fun EffectChips(chosen: TreatmentEffect?, onPick: (TreatmentEffect?) -> Unit) =
    Chips("Skuteczność (możesz ocenić później)", TreatmentEffect.entries.map { it to it.label }, chosen, clearable = true, onPick = onPick)

@Composable
private fun CheckedSheet(snapshot: Snapshot, form: HealthForm.Checked) {
    val ui = LocalUi.current
    val old = form.editing
    val preventive = form.occurrenceId == null
    var day by remember { mutableStateOf(old?.checkedOn ?: LocalDate.now()) }
    var result by remember { mutableStateOf(old?.result) }
    var severity by remember { mutableStateOf(old?.severity) }
    var notes by remember { mutableStateOf(old?.notes.orEmpty()) }
    val clean = result == CheckResult.Resolved || result == CheckResult.NoSymptoms
    // The problem is back, so what comes next is describing it as a new occurrence.
    val back = old == null && result == CheckResult.Symptoms
    FormSheet(
        "Kontrola: ${snapshot.health.problemName(form.problemId)}", result != null,
        {
            val about: Array<Pair<String, Any?>> = when {
                old != null -> emptyArray()
                form.occurrenceId != null -> arrayOf("occurrence_id" to form.occurrenceId, "task_id" to form.task?.id)
                else -> arrayOf("plant_id" to form.subject.plantId, "problem_id" to form.problemId, "task_id" to form.task?.id)
            }
            val id = ui.app.gardens.saveRecord(
                "checks", old?.id,
                body(*about, "checked_on" to day, "result" to result!!.id, "severity" to severity?.name?.lowercase().takeIf { !clean }, "notes" to text(notes)),
            )
            Next(form.subject, About(form.occurrenceId, id)) {
                if (back) ui.form = HealthForm.Noticed(subject = form.subject, problemId = form.problemId, day = day, severity = severity)
                else ui.say("Kontrola zapisana.")
            }
        },
        listOf(day, result, severity, notes),
        button = if (back) "Zapisz i opisz objawy" else "Zapisz",
        photo = if (back) null else if (old == null) "Zapisz i dodaj zdjęcie" else "Zapisz i dodaj kolejne zdjęcie",
        deletion = old?.let { Deletion("Usuń kontrolę", "Usunąć kontrolę?", "Zdjęcia zostaną przy roślinie. Tego nie da się cofnąć.", "checks", it.id) },
    ) {
        Text(snapshot.health.occurrence(form.occurrenceId)?.let(snapshot::placeOf) ?: snapshot.plantName(form.subject), color = Muted)
        Chips("Co widać", CheckResult.entries.filter { it.preventive == preventive }.map { it to it.label }, result) { result = it }
        Lacking(result == null, "Wybierz, co widać.")
        Labelled("Dzień kontroli") { DayButton(day, "Kiedy", pastOnly = true) { if (it != null) day = it } }
        if (!clean) SeverityChips(severity) { severity = it }
        TextField(notes, { notes = it }, "Uwagi", 4000, lines = 2)
    }
}

@Composable
private fun PlannedSheet(snapshot: Snapshot, o: Occurrence) {
    val ui = LocalUi.current
    var day by remember { mutableStateOf(LocalDate.now().plusDays(7)) }
    FormSheet(
        "Zaplanuj kontrolę", true,
        {
            ui.app.gardens.saveTask(
                null,
                body(
                    "kind" to "other", "notes" to "Kontrola (${snapshot.health.problemName(o.problemId)}).", "due_on" to day, "occurrence_id" to o.id,
                    if (o.plantId != null) "plant_id" to o.plantId else "species_id" to o.speciesId.ifEmpty { null },
                ),
            )
            Next { ui.say("Kontrola jest w kalendarzu.") }
        },
        listOf(day),
        button = "Dodaj do kalendarza",
        info = "W kalendarzu pojawi się przypomnienie, żeby to obejrzeć.",
    ) {
        Labelled("Dzień") { DayButton(day, "Kiedy") { if (it != null) day = it } }
    }
}

@Composable
private fun ProblemSheet(snapshot: Snapshot, old: Problem?) {
    val ui = LocalUi.current
    var name by remember { mutableStateOf(old?.name.orEmpty()) }
    var kind by remember { mutableStateOf(old?.kind ?: ProblemKind.Pest) }
    var notes by remember { mutableStateOf(old?.notes.orEmpty()) }
    FormSheet(
        old?.name ?: "Nowy szkodnik lub choroba", name.isNotBlank(),
        {
            ui.app.gardens.saveRecord("problems", old?.id, body("name" to name.trim(), "kind" to kind.name.lowercase(), "notes" to text(notes)))
            Next()
        },
        listOf(name, kind, notes),
        deletion = old?.takeIf { !snapshot.health.inHistory(it.id) }?.let { Deletion("Usuń z listy", "Usunąć z listy?", "Tego nie da się cofnąć.", "problems", it.id) },
    ) {
        TextField(name, { name = it }, "Nazwa", 100, needed = "Podaj nazwę.")
        KindChips(kind) { kind = it }
        TextField(notes, { notes = it }, "Jak rozpoznać i co pomaga", 4000, lines = 3)
    }
}
