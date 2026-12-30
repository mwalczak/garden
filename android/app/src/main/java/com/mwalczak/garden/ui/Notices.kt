package com.mwalczak.garden.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mwalczak.garden.BuildConfig
import com.mwalczak.garden.data.EquipmentStatus
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.notices.Choice
import com.mwalczak.garden.notices.Mode
import com.mwalczak.garden.notices.Notice
import com.mwalczak.garden.notices.NoticeGroup
import com.mwalczak.garden.notices.NoticeKind
import com.mwalczak.garden.notices.NoticeStore
import com.mwalczak.garden.notices.Where
import com.mwalczak.garden.notices.clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
@Composable
private fun <T> whole(flow: StateFlow<T>): T = flow.collectAsStateWithLifecycle().value

/** Notices of the signed-in user; screens that use them are shown only to one. */
val Ui.notices: NoticeStore get() = checkNotNull(app.notifier.store)

/** Works out anew what to tell and when. */
private fun Ui.plan() = app.background.launch { app.notifier.run() }

/** Turns a kind on because of something the user has just asked for with it. */
fun Ui.wants(garden: String, kind: NoticeKind) {
    notices.settle { old ->
        val choice = old.choice(garden, kind)
        if (old.on && choice.mode != Mode.Off) old
        else old.copy(on = true).let { if (choice.mode != Mode.Off) it else it.choose(garden, kind, choice.copy(mode = if (Mode.At in kind.modes) Mode.At else kind.modes.first(), since = System.currentTimeMillis())) }
    }
    plan()
}

/** Asks Android for the permission to show notifications, where it has to be asked; `allowed` tells how it is now. */
class Permission(val allowed: Boolean, val ask: () -> Unit)

@Composable
fun rememberPermission(): Permission {
    val ui = LocalUi.current
    var allowed by remember { mutableStateOf(ui.app.notifier.allowed) }
    // It may be changed in the phone's settings.
    LifecycleResumeEffect(Unit) {
        allowed = ui.app.notifier.allowed
        onPauseOrDispose {}
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = ui.app.notifier.allowed }
    return Permission(allowed) { if (Build.VERSION.SDK_INT >= 33 && !ui.app.notifier.allowed) launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
}

/** Leads to what a notice is about. */
fun Ui.open(notice: Notice) {
    app.notifier.read { it.id == notice.id }
    when (notice.where) {
        Where.Start -> nav.home(Tab.Start)
        Where.Day, Where.Task -> {
            nav.home(Tab.Start)
            nav.dayToShow = notice.day
            nav.workToShow = notice.where == Where.Task || notice.kind == NoticeKind.Overdue
        }
        Where.Tool -> nav.open(Screen.EquipmentCard(notice.about ?: return))
        Where.Irrigation -> nav.open(Screen.Irrigation)
        Where.Version -> updating = true
        Where.Reminders -> {
            val one = notices.reminders.value.firstOrNull { it.id == notice.about }
            nav.open(
                when {
                    one?.speciesId != null || one?.plantId != null -> Screen.Page(Subject(one.speciesId.orEmpty(), one.plantId))
                    one?.sectionId != null -> Screen.SectionCard(one.sectionId)
                    one?.equipmentId != null -> Screen.EquipmentCard(one.equipmentId)
                    else -> Screen.Reminders
                },
            )
        }
    }
}

/** Opens the screen and the garden of the notification that was touched. */
@Composable
fun OpenTouched() {
    val ui = LocalUi.current
    val touched = whole(ui.app.touched) ?: return
    LaunchedEffect(touched) {
        ui.app.touched.value = null
        val notice = ui.notices.history.value.firstOrNull { it.id == touched } ?: return@LaunchedEffect
        if (notice.garden != null && notice.garden != ui.app.session.gardenId) {
            ui.app.session.gardenId = notice.garden
            ui.act { ui.app.gardens.open(notice.garden) }
        }
        ui.nav.home(Tab.Start)
        ui.open(notice)
    }
}

/** How many notices wait to be seen, on the bell. */
@Composable
fun Bell(modifier: Modifier, colors: IconButtonColors) {
    val ui = LocalUi.current
    val unread = whole(ui.notices.history).count { !it.read }
    BadgedBox({ if (unread > 0) Badge(containerColor = Clay, contentColor = Card) { Text(if (unread > 99) "99+" else "$unread", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelSmall) } }) {
        OutlinedIconButton({ ui.nav.open(Screen.Notices) }, modifier, colors = colors) { Icon(Icons.Rounded.Notifications, if (unread == 0) "Powiadomienia" else "Powiadomienia, nieprzeczytane: $unread") }
    }
}

/** What the user was told, the latest first. */
@Composable
fun NoticesScreen() {
    val ui = LocalUi.current
    val all = whole(ui.notices.history)
    val on = whole(ui.notices.settings).on
    val zone = ZoneId.systemDefault()
    fun momentOf(notice: Notice) = Instant.ofEpochMilli(notice.at).atZone(zone)
    Scaffold(
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = {
            PageBar("Powiadomienia", ui.nav::back) {
                IconButton({ ui.nav.open(Screen.Reminders) }) { Icon(Icons.Rounded.Alarm, "Moje przypomnienia") }
                IconButton({ ui.nav.open(Screen.NoticeSettings) }) { Icon(Icons.Rounded.Settings, "Ustawienia powiadomień") }
            }
        },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            if (all.isEmpty()) {
                item("nothing") {
                    Empty(if (on) "Nie ma jeszcze żadnych powiadomień. Znajdziesz tu wszystkie, które przyjdą." else "Powiadomienia są wyłączone. Wybierz, o czym chcesz wiedzieć: o przymrozkach, pracach na dziś, nowej wersji aplikacji i nie tylko.") {
                        Button({ ui.nav.open(Screen.NoticeSettings) }) { Text(if (on) "Zmień wybór" else "Wybierz powiadomienia") }
                    }
                }
                return@LazyColumn
            }
            if (all.any { !it.read }) item("read") { TextButton({ ui.app.notifier.read { true } }) { Text("Oznacz wszystkie jako przeczytane") } }
            for ((day, notices) in all.groupBy { momentOf(it).toLocalDate() }) {
                item("day $day") { Text(day.relative().replaceFirstChar { it.uppercase() }, Modifier.padding(top = GROUPS, bottom = NEAR).semantics { heading() }, color = Muted, style = MaterialTheme.typography.titleMedium) }
                items(notices, { it.id }) { notice ->
                    Row(
                        Modifier.fillMaxWidth().animateItem().clickable(role = Role.Button) { ui.open(notice) }.semantics { stateDescription = if (notice.read) "przeczytane" else "nieprzeczytane" }.padding(vertical = BESIDE),
                        Arrangement.spacedBy(BESIDE),
                    ) {
                        // A dot and bold letters, so that it isn't told by colour alone.
                        Box(Modifier.padding(top = 7.dp).size(8.dp).background(if (notice.read) Color.Transparent else Clay, CircleShape))
                        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                            Text(notice.title, style = if (notice.read) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleMedium)
                            if (notice.text.isNotEmpty()) Text(notice.text, color = Muted, style = MaterialTheme.typography.bodyMedium)
                        }
                        Text(clock(momentOf(notice).run { hour * 60 + minute }), color = Muted, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

private val WEEKDAYS = listOf("poniedziałki", "wtorki", "środy", "czwartki", "piątki", "soboty", "niedziele")

private fun daysBefore(days: Int) = when (days) {
    0 -> "tego dnia"
    1 -> "dzień wcześniej"
    7 -> "tydzień wcześniej"
    14 -> "2 tygodnie wcześniej"
    else -> "$days dni wcześniej"
}

private fun NoticeKind.nameOf(mode: Mode) = when (mode) {
    Mode.Off -> "Wyłączone"
    Mode.Now -> if (modes.size == 1) "Włączone" else "Od razu, gdy pojawi się w prognozie"
    Mode.At -> if (this == NoticeKind.Overdue) "Codziennie o wybranej godzinie" else "O wybranej godzinie"
    Mode.Report -> "W porannym raporcie"
    Mode.Weekly -> "Raz w tygodniu"
}

/** E.g. "Minimum poniżej 3 °C · dzień wcześniej o 18:00". */
private fun NoticeKind.describe(choice: Choice): String = if (choice.mode == Mode.Off) "Wyłączone" else listOfNotNull(
    limit?.let { "${it.label} ${choice.limit.signed()} ${it.unit}" },
    when (choice.mode) {
        Mode.Now -> if (modes.size == 1) "Włączone" else "od razu"
        Mode.At -> if (before.isEmpty()) "o ${clock(choice.at)}" else "${daysBefore(choice.before)} o ${clock(choice.at)}"
        Mode.Report -> "w porannym raporcie"
        Mode.Weekly -> "w ${WEEKDAYS[choice.weekday - 1]} o ${clock(choice.at)}"
        Mode.Off -> null
    },
    "także w ciszy nocnej".takeIf { choice.loud && this != NoticeKind.Own },
).joinToString(" · ").replaceFirstChar { it.uppercase() }

private fun Int.signed() = toString().replace('-', '−')

private const val AT_HOME = "Telefon odczytuje urządzenie mniej więcej co 15 minut i tylko w domowym Wi-Fi, więc wiadomość może przyjść później, a poza domem nie przyjdzie wcale. Brak połączenia nigdy nie jest traktowany jak zakończenie pracy."

/** What to be told about, when, and when not to be disturbed. */
@Composable
fun NoticeSettingsScreen(snapshot: Snapshot) {
    val ui = LocalUi.current
    val garden = snapshot.garden.id
    val settings = whole(ui.notices.settings)
    val permission = rememberPermission()
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf<NoticeKind?>(null) }
    fun change(update: (com.mwalczak.garden.notices.NoticeSettings) -> com.mwalczak.garden.notices.NoticeSettings) {
        ui.notices.settle(update)
        ui.plan()
    }
    Scaffold(
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = { PageBar("Ustawienia powiadomień", ui.nav::back) { InfoButton("Wybór dotyczy tego ogrodu i tego telefonu. Powiadomienia przygotowuje sam telefon, także przy zamkniętej aplikacji. Gdy telefon oszczędza baterię, mogą się trochę spóźnić.") } },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            item("main") {
                SwitchRow("Powiadomienia", if (settings.on) "Przychodzą tylko te, które wybierzesz niżej" else "Wszystkie wyłączone", settings.on) { on ->
                    change { it.copy(on = on) }
                    if (on) permission.ask()
                }
            }
            if (!settings.on) return@LazyColumn
            if (!permission.allowed) item("forbidden") {
                Surface(Modifier.padding(vertical = BESIDE), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.errorContainer) {
                    Column(Modifier.fillMaxWidth().padding(16.dp, 12.dp), Arrangement.spacedBy(BESIDE)) {
                        Text("Telefon nie pozwala tej aplikacji pokazywać powiadomień. Trafiają tylko do historii pod dzwonkiem. Włącz je w ustawieniach telefonu.")
                        Button({ context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }) { Text("Otwórz ustawienia telefonu") }
                    }
                }
            }
            item("quiet") {
                Section("Kiedy")
                SwitchRow("Cisza nocna", "Powiadomienia z tych godzin przyjdą po jej zakończeniu", settings.quiet) { on -> change { it.copy(quiet = on) } }
                if (settings.quiet) Row(Modifier.padding(bottom = BESIDE), Arrangement.spacedBy(BESIDE)) {
                    TimeField("Od", settings.quietFrom, Modifier.weight(1f)) { at -> change { it.copy(quietFrom = at) } }
                    TimeField("Do", settings.quietTo, Modifier.weight(1f)) { at -> change { it.copy(quietTo = at) } }
                }
                TimeField("Poranny raport", settings.of(garden).reportAt) { at -> change { it.change(garden) { g -> g.copy(reportAt = at, reportSince = System.currentTimeMillis()) } } }
            }
            for (group in NoticeGroup.entries) {
                val kinds = NoticeKind.entries.filter { it.group == group && it.modes.isNotEmpty() }
                item(group.name) {
                    val info = when (group) {
                        NoticeGroup.Weather -> "Ostrzeżenia powstają z prognozy dla położenia ogrodu. To samo zjawisko danego dnia jest zgłaszane raz. Temperatura powyżej zera nie oznacza przymrozku, tylko zimną noc."
                        NoticeGroup.Work -> "Każda praca należy do jednego rodzaju, więc nie przychodzi dwa razy. Prace przy sprzęcie są niżej, w części „Sprzęt”."
                        NoticeGroup.Watering -> "$AT_HOME O awariach sterownik w domowej sieci nie informuje."
                        NoticeGroup.Mower -> AT_HOME
                        else -> null
                    }
                    Section(group.label, info = info)
                    val lacks: Pair<String, () -> Unit>? = when {
                        group == NoticeGroup.Weather && snapshot.garden.location == null -> "Najpierw podaj położenie ogrodu na karcie pogody." to { ui.nav.home(Tab.Start) }
                        group == NoticeGroup.Watering && !ui.app.home.rainBird(garden).state.value.connected -> "Najpierw połącz sterownik Rain Bird." to { ui.nav.open(Screen.Irrigation) }
                        group == NoticeGroup.Mower && snapshot.equipment.none { ui.app.home.mower(garden, it.id).state.value.connected } -> "Najpierw połącz kosiarkę na jej karcie w sprzęcie." to { ui.nav.open(Screen.Equipment) }
                        else -> null
                    }
                    if (lacks != null) Link(lacks.first, lacks.second)
                }
                items(kinds, { "kind ${it.name}" }) { kind ->
                    val choice = settings.choice(garden, kind)
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Button) { open = kind }.heightIn(min = 56.dp).padding(vertical = NEAR), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        Text(kind.icon, Modifier.widthIn(min = 28.dp), fontSize = 22.sp)
                        Column(Modifier.weight(1f)) {
                            Text(kind.label, style = MaterialTheme.typography.titleMedium)
                            Text(kind.describe(choice), color = if (choice.mode == Mode.Off) Muted else Green, style = MaterialTheme.typography.bodyMedium)
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Muted)
                    }
                }
                if (group == NoticeGroup.Own) item("reminders") { TextButton({ ui.nav.open(Screen.Reminders) }) { Text("Moje przypomnienia") } }
            }
        }
    }
    open?.let { kind ->
        KindSheet(snapshot, kind, settings.choice(garden, kind), settings.of(garden).silentTools, { silent -> change { it.change(garden) { g -> g.copy(silentTools = silent) } } }, { open = null }) { choice ->
            change { old ->
                val new = old.choose(garden, kind, choice.copy(since = System.currentTimeMillis()))
                // The first thing chosen for the report begins it.
                if (choice.mode == Mode.Report && old.of(garden).choices.values.none { it.mode == Mode.Report }) new.change(garden) { it.copy(reportSince = System.currentTimeMillis()) } else new
            }
        }
    }
}

/** How to be told about one kind; every touch is kept at once. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun KindSheet(snapshot: Snapshot, kind: NoticeKind, choice: Choice, silent: Set<String>, onSilent: (Set<String>) -> Unit, onClose: () -> Unit, onChange: (Choice) -> Unit) = Sheet("${kind.icon} ${kind.label}", onClose, gap = BESIDE) {
    kind.about?.let { Text(it, color = Muted) }
    Column(Modifier.selectableGroup()) {
        for (mode in listOf(Mode.Off) + kind.modes) Row(
            Modifier.fillMaxWidth().selectable(choice.mode == mode, role = Role.RadioButton) { onChange(choice.copy(mode = mode)) }.heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            RadioButton(choice.mode == mode, null)
            Text(kind.nameOf(mode), Modifier.weight(1f))
        }
    }
    if (choice.mode == Mode.Off) return@Sheet
    kind.limit?.let { limit -> Stepper(limit.label, "${choice.limit.signed()} ${limit.unit}", choice.limit > limit.range.first, choice.limit < limit.range.last) { onChange(choice.copy(limit = (choice.limit + it * limit.step).coerceIn(limit.range))) } }
    if (choice.mode == Mode.Weekly) FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
        for ((i, name) in listOf("pon.", "wt.", "śr.", "czw.", "pt.", "sob.", "niedz.").withIndex()) FilterChip(choice.weekday == i + 1, { onChange(choice.copy(weekday = i + 1)) }, { Text(name) })
    }
    if (choice.mode == Mode.At && kind.before.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
        for (days in kind.before.sorted()) FilterChip(choice.before == days, { onChange(choice.copy(before = days)) }, { Text(daysBefore(days)) })
    }
    if (choice.mode == Mode.At || choice.mode == Mode.Weekly) TimeField("Godzina", choice.at) { onChange(choice.copy(at = it)) }
    if (choice.mode != Mode.Report) SwitchRow("Także w ciszy nocnej", null, choice.loud) { onChange(choice.copy(loud = it)) }
    val tools = snapshot.equipment.filter { it.status != EquipmentStatus.Retired }
    if (kind.group == NoticeGroup.Equipment && tools.isNotEmpty()) {
        Text("Sprzęt, o którym przypominać", Modifier.padding(top = BESIDE), style = MaterialTheme.typography.titleMedium)
        Column {
            for (tool in tools) Row(
                Modifier.fillMaxWidth().toggleable(tool.id !in silent, role = Role.Checkbox) { onSilent(if (it) silent - tool.id else silent + tool.id) }.heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Checkbox(tool.id !in silent, null)
                Text(tool.title, Modifier.weight(1f))
            }
        }
        Text("Termin i powtarzanie ustawisz na karcie sprzętu, przyciskiem „Zaplanuj serwis”.", color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun SwitchRow(title: String, about: String?, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 56.dp).padding(vertical = NEAR), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (about != null) Text(about, color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
    Switch(on, null)
}

/** A number made greater or smaller by touching. */
@Composable
private fun Stepper(label: String, value: String, less: Boolean, more: Boolean, onStep: (Int) -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f))
    IconButton({ onStep(-1) }, enabled = less) { Icon(Icons.Rounded.Remove, "Mniej") }
    Text(value, Modifier.widthIn(min = 64.dp).semantics { liveRegion = LiveRegionMode.Polite }, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
    IconButton({ onStep(1) }, enabled = more) { Icon(Icons.Rounded.Add, "Więcej") }
}

/** An hour, typed or chosen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeField(label: String, minutes: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    ChoiceField(label, clock(minutes), Icons.Rounded.Schedule, modifier) { picking = true }
    if (!picking) return
    val state = rememberTimePickerState(minutes / 60, minutes % 60, is24Hour = true)
    AlertDialog(
        { picking = false }, title = { Text(label) }, text = { TimeInput(state) }, containerColor = Card,
        confirmButton = { Button({ picking = false; onPick(state.hour * 60 + state.minute) }) { Text("Ustaw") } }, dismissButton = { TextButton({ picking = false }) { Text("Anuluj") } },
    )
}

/** What a newer version changes, and the way to it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateSheet(onClose: () -> Unit) {
    val ui = LocalUi.current
    val state = whole(ui.app.updater.state)
    val activity = LocalActivity.current
    val news = ask(state.latestBuild) { if (state.available) ui.app.updater.newsOf(state.latestBuild, ui.app.news.entries.first().id) else emptyList() }
    Sheet(if (state.available) "Nowa wersja 1.${state.latestBuild}" else "Aplikacja jest aktualna", onClose, gap = 12.dp) {
        if (!state.available) {
            Text("Masz wersję ${BuildConfig.VERSION_NAME}. Co zmieniły ostatnie aktualizacje, przeczytasz w „Więcej”, w pozycji „Co nowego”.")
            return@Sheet
        }
        Text("Masz wersję ${BuildConfig.VERSION_NAME}.", color = Muted)
        for (entry in news.answer.orEmpty()) NewsText(entry)
        state.message?.let { Text(it) }
        if (state.progress != null) LinearProgressIndicator({ state.progress }, Modifier.fillMaxWidth())
        Button({ activity?.let(ui.app.updater::install) }, enabled = state.progress == null) { Text(if (state.progress == null) "Aktualizuj" else "Pobieram…") }
    }
}
