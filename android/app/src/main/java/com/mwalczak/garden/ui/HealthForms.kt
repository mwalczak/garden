package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.About
import com.mwalczak.garden.data.CheckResult
import com.mwalczak.garden.data.Diagnosis
import com.mwalczak.garden.data.Occurrence
import com.mwalczak.garden.data.POLISH
import com.mwalczak.garden.data.PlantCheck
import com.mwalczak.garden.data.Problem
import com.mwalczak.garden.data.ProblemKind
import com.mwalczak.garden.data.Product
import com.mwalczak.garden.data.Severity
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.Task
import com.mwalczak.garden.data.Treatment
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.of
import com.mwalczak.garden.data.plantName
import java.time.LocalDate

/** What is being recorded about plant health; with `editing`, changed. */
sealed interface HealthForm {
    data class Noticed(
        val editing: Occurrence? = null, val subject: Subject? = null, val problemId: String? = null, val day: LocalDate? = null, val severity: Severity? = null,
    ) : HealthForm
    data class Treated(val occurrence: Occurrence, val editing: Treatment? = null) : HealthForm
    /** Without an occurrence, a preventive check. It completes `task`, its reminder. */
    data class Checked(
        val subject: Subject, val occurrenceId: String?, val problemId: String?, val task: Task? = null, val editing: PlantCheck? = null,
    ) : HealthForm
    /** A reminder in the calendar. */
    data class Planned(val occurrence: Occurrence) : HealthForm
    data class OfProduct(val editing: Product? = null) : HealthForm
    data class OfProblem(val editing: Problem? = null) : HealthForm
}

/** The form with the result of a planned check; null for other work, and when its plant is gone. */
fun Snapshot.checkOf(task: Task): HealthForm.Checked? {
    val seen = health.occurrence(task.occurrenceId)
    if (seen != null) return HealthForm.Checked(seen.subject, seen.id, seen.problemId, task)
    val plant = plants[task.plantId] ?: return null
    return task.problemId?.let { HealthForm.Checked(Subject(plant.speciesId, plant.id), null, it, task) }
}

@Composable
fun HealthSheet(snapshot: Snapshot, photos: List<ShownPhoto>, form: HealthForm) = when (form) {
    is HealthForm.Noticed -> NoticedSheet(snapshot, form)
    is HealthForm.Treated -> TreatedSheet(snapshot, form)
    is HealthForm.Checked -> CheckedSheet(snapshot, form)
    is HealthForm.Planned -> PlannedSheet(snapshot, form.occurrence)
    is HealthForm.OfProduct -> ProductSheet(snapshot, photos, form.editing)
    is HealthForm.OfProblem -> ProblemSheet(snapshot, form.editing)
}

private class Deletion(val button: String, val question: String, val text: String, val list: String, val id: String)

/**
 * A form at the bottom of the screen. `save` saves it and tells what to do next. With `photo`, a second button saves
 * and then `takes` a photo of what was saved.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FormSheet(
    title: String, ready: Boolean, save: suspend () -> Next, button: String = "Zapisz", photo: String? = null, deletion: Deletion? = null, content: @Composable ColumnScope.() -> Unit,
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
                if (withPhoto && about != null) ui.nav.open(Screen.Camera(subject, about))
            }
        }, { problem = it }) { next = save() }
    }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding(), Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (photo != null) {
                OutlinedButton({ submit(true) }, Modifier.fillMaxWidth(), enabled = ready && !ui.busy) {
                    Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(20.dp))
                    Text(photo, Modifier.padding(start = 8.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), Arrangement.SpaceBetween) {
                Button({ submit(false) }, enabled = ready && !ui.busy) { Text(button) }
                if (deletion != null) TextButton({ deleting = true }) { Text(deletion.button, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (deleting && deletion != null) {
        Confirm(deletion.question, deletion.text, "Usuń", { deleting = false }) {
            ui.act(close, { problem = it }) { ui.app.gardens.deleteRecord(deletion.list, deletion.id) }
        }
    }
}

/** After saving a form. `subject` and `about` say what a photo of it is of. */
private class Next(val subject: Subject? = null, val about: About? = null, val then: () -> Unit = {})

private fun text(value: String) = value.trim().ifEmpty { null }

@Composable
private fun TextField(value: String, onChange: (String) -> Unit, label: String, limit: Int, example: String? = null, lines: Int = 1) = OutlinedTextField(
    value, { onChange(it.take(limit)) }, Modifier.fillMaxWidth(), label = { Text(label) }, placeholder = example?.let { { Text(it) } },
    singleLine = lines == 1, minLines = lines, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
)

/** One of a few; touching the chosen one again takes the choice back when `clearable`. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T : Any> Chips(label: String, options: List<Pair<T, String>>, chosen: T?, clearable: Boolean = false, onPick: (T?) -> Unit) = Column {
    Text(label, color = Muted, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((value, name) in options) FilterChip(value == chosen, { onPick(value.takeUnless { clearable && it == chosen }) }, { Text(name) })
    }
}

@Composable
private fun SeverityChips(chosen: Severity?, onPick: (Severity?) -> Unit) = Chips("Nasilenie", Severity.entries.map { it to it.label }, chosen, clearable = true, onPick = onPick)

@Composable
private fun KindChips(chosen: ProblemKind, onPick: (ProblemKind) -> Unit) =
    Chips("Rodzaj", ProblemKind.entries.map { it to "${it.icon} ${it.label}" }, chosen) { if (it != null) onPick(it) }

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
    var day by remember { mutableStateOf(old?.noticedOn ?: form.day ?: LocalDate.now()) }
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
                "problem_id" to problemId, "diagnosis" to (if (problemId == null) Diagnosis.Undetermined else sure).name.lowercase(), "noticed_on" to day,
                "symptoms" to text(symptoms), "severity" to severity?.name?.lowercase(),
                *(if (plant != null && plant != old?.plantId) arrayOf("plant_id" to plant) else emptyArray()),
            ),
        )
        return Next(subject, About(occurrenceId = id)) { if (old == null) ui.nav.open(Screen.Occurrence(id)) }
    }
    FormSheet(
        if (old == null) "Szkodnik lub choroba" else "Zmień wpis", (subject?.plantId != null || old != null) && (problem != NEW || name.isNotBlank()), ::save,
        photo = if (old == null) "Zapisz i dodaj zdjęcie objawów" else null,
        deletion = old?.let { Deletion("Usuń wpis", "Usunąć wpis?", "Razem z zabiegami i kontrolami. Zdjęcia zostaną przy roślinie. Tego nie da się cofnąć.", "occurrences", it.id) },
    ) {
        OutlinedButton({ choosing = true }, Modifier.fillMaxWidth()) {
            Text(subject?.takeIf { it.plantId != null || old != null }?.let(snapshot::plantName) ?: "Wybierz roślinę z planu")
        }
        Column {
            Text("Co to jest", color = Muted, style = MaterialTheme.typography.labelLarge)
            Pick("Jeszcze nie wiem", "Jeszcze nie wiem", health.problems.map { it.id to "${it.kind.icon} ${it.name}" } + (NEW to "Nowy na liście…"), problem) { problem = it }
        }
        if (problem == NEW) {
            TextField(name, { name = it }, "Nazwa", 100, "np. Mszyce")
            KindChips(kind) { kind = it }
        }
        if (problem != null) Chips("Rozpoznanie", listOf(Diagnosis.Suspected, Diagnosis.Confirmed).map { it to it.label }, sure) { if (it != null) sure = it }
        Labelled("Zauważone") { DayButton(day, "Kiedy", pastOnly = true) { if (it != null) day = it } }
        SeverityChips(severity) { severity = it }
        TextField(symptoms, { symptoms = it }, "Objawy", 4000, "np. zwinięte liście, lepki nalot od spodu", lines = 2)
    }
    if (choosing) {
        SubjectPicker(snapshot, "Na której roślinie?", { choosing = false }, onePlant = true, first = subject?.takeIf { it.plantId == null }?.let { snapshot.species[it.speciesId] }) {
            subject = it
            choosing = false
        }
    }
}

@Composable
private fun Labelled(label: String, content: @Composable () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(label, color = Muted, style = MaterialTheme.typography.labelLarge)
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
    val (available, others) = snapshot.health.products.partition { it.available(today) }
    FormSheet(
        if (old == null) "Zapisz zabieg" else "Zmień zabieg", product != null || method.isNotBlank(),
        {
            val about = if (old == null) arrayOf("occurrence_id" to form.occurrence.id) else emptyArray()
            ui.app.gardens.saveRecord(
                "treatments", old?.id,
                body(*about, "done_on" to day, "product_id" to product, "method" to text(method), "dose" to text(dose).takeIf { product != null }, "notes" to text(notes)),
            )
            Next()
        },
        deletion = old?.let { Deletion("Usuń zabieg", "Usunąć zabieg?", "Tego nie da się cofnąć.", "treatments", it.id) },
    ) {
        Text("Zapisz to, co naprawdę zostało zrobione. Plany dodawaj jako pracę w kalendarzu.", color = Muted)
        Labelled("Kiedy") { DayButton(day, "Kiedy", pastOnly = true) { if (it != null) day = it } }
        if (snapshot.health.products.isNotEmpty()) {
            Labelled("Środek") {
                Pick("Bez środka", "Bez środka", available.map { it.id to it.name } + others.map { it.id to "${it.name} (${if (it.usedUpOn != null) "zużyty" else "po terminie"})" }, product) { product = it }
            }
        }
        TextField(method, { method = it }, if (product == null) "Co zrobiono" else "Sposób (opcjonalnie)", 500, if (product == null) "np. spłukanie wodą, usunięcie liści" else "np. oprysk od spodu liści")
        if (product != null) TextField(dose, { dose = it }, "Użyta dawka", 200, "np. 2 ml na 1 l wody")
        TextField(notes, { notes = it }, "Uwagi", 4000, lines = 2)
    }
}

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
        button = if (back) "Zapisz i opisz objawy" else "Zapisz",
        photo = if (back) null else if (old == null) "Zapisz i dodaj zdjęcie" else "Zapisz i dodaj kolejne zdjęcie",
        deletion = old?.let { Deletion("Usuń kontrolę", "Usunąć kontrolę?", "Zdjęcia zostaną przy roślinie. Tego nie da się cofnąć.", "checks", it.id) },
    ) {
        Text(snapshot.plantName(form.subject), color = Muted)
        Chips("Co widać", CheckResult.entries.filter { it.preventive == preventive }.map { it to it.label }, result) { result = it }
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
                    if (o.plantId != null) "plant_id" to o.plantId else "species_id" to o.speciesId,
                ),
            )
            Next { ui.say("Kontrola jest w kalendarzu.") }
        },
        button = "Dodaj do kalendarza",
    ) {
        Text("W kalendarzu pojawi się przypomnienie, żeby obejrzeć roślinę.", color = Muted)
        Labelled("Dzień") { DayButton(day, "Kiedy") { if (it != null) day = it } }
    }
}

@Composable
private fun ProductSheet(snapshot: Snapshot, photos: List<ShownPhoto>, old: Product?) {
    val ui = LocalUi.current
    var name by remember { mutableStateOf(old?.name.orEmpty()) }
    var substance by remember { mutableStateOf(old?.activeSubstance.orEmpty()) }
    var purpose by remember { mutableStateOf(old?.purpose.orEmpty()) }
    var amount by remember { mutableStateOf(old?.amount?.toBigDecimal()?.stripTrailingZeros()?.toPlainString()?.replace('.', ',').orEmpty()) }
    var unit by remember { mutableStateOf(old?.unit ?: "ml") }
    var expiresOn by remember { mutableStateOf(old?.expiresOn) }
    var usedUpOn by remember { mutableStateOf(old?.usedUpOn) }
    var notes by remember { mutableStateOf(old?.notes.orEmpty()) }
    val number = amount.trim().replace(',', '.').toDoubleOrNull()
    val labels = remember(photos, old) { if (old == null) emptyList() else photos.of(Subject(""), About(productId = old.id)) }
    FormSheet(
        old?.name ?: "Nowy środek", name.isNotBlank() && (amount.isBlank() || (number != null && number >= 0)),
        {
            val id = ui.app.gardens.saveRecord(
                "products", old?.id,
                body(
                    "name" to name.trim(), "active_substance" to text(substance), "purpose" to text(purpose), "amount" to number,
                    "unit" to text(unit).takeIf { number != null }, "expires_on" to expiresOn, "used_up_on" to usedUpOn, "notes" to text(notes),
                ),
            )
            Next(Subject(""), About(productId = id))
        },
        photo = "Zapisz i dodaj zdjęcie etykiety",
        // One used in a treatment stays in the history.
        deletion = old?.takeIf { snapshot.health.uses(it.id) == 0 }?.let { Deletion("Usuń środek", "Usunąć środek?", "Razem ze zdjęciami etykiety. Tego nie da się cofnąć.", "products", it.id) },
    ) {
        if (old != null && labels.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(labels, { it.photo.id }) { label ->
                    Thumb(label, Modifier.size(84.dp, 108.dp)) {
                        ui.form = null
                        ui.nav.open(Screen.Viewer(Subject(""), label.photo.id, About(productId = old.id)))
                    }
                }
            }
        }
        TextField(name, { name = it }, "Nazwa", 200)
        TextField(purpose, { purpose = it }, "Zastosowanie", 1000, "np. mszyce, choroby grzybowe")
        TextField(substance, { substance = it }, "Substancja czynna", 300)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                amount, { amount = it.take(12) }, Modifier.weight(1f), label = { Text("Ilość") }, singleLine = true, isError = amount.isNotBlank() && number == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            OutlinedTextField(unit, { unit = it.take(20) }, Modifier.weight(1f), label = { Text("Jednostka") }, singleLine = true)
        }
        Labelled("Ważny do") { DayButton(expiresOn, "Ustaw datę", clearable = true) { expiresOn = it } }
        TextField(notes, { notes = it }, "Notatki", 4000, lines = 2)
        FilterChip(usedUpOn != null, { usedUpOn = if (usedUpOn != null) null else old?.usedUpOn ?: LocalDate.now() }, { Text("Zużyty (zostaje w historii zabiegów)") })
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
        deletion = old?.takeIf { !snapshot.health.inHistory(it.id) }?.let { Deletion("Usuń z listy", "Usunąć z listy?", "Tego nie da się cofnąć.", "problems", it.id) },
    ) {
        TextField(name, { name = it }, "Nazwa", 100)
        KindChips(kind) { kind = it }
        TextField(notes, { notes = it }, "Jak rozpoznać i co pomaga", 4000, lines = 3)
    }
}
