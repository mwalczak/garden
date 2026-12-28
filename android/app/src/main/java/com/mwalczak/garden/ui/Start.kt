package com.mwalczak.garden.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mwalczak.garden.data.Agenda
import com.mwalczak.garden.data.HistoryFilter
import com.mwalczak.garden.data.OccurrenceStatus
import com.mwalczak.garden.data.PhotoFilter
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.StartLayout
import com.mwalczak.garden.data.StartPart
import com.mwalczak.garden.data.photosOf

/** The garden at a glance: how much there is to do or to look after, in the order of `parts`. */
@Composable
fun StartCounters(snapshot: Snapshot, plan: Agenda, parts: List<StartPart>, onWorks: () -> Unit) {
    val ui = LocalUi.current
    Row(Modifier.padding(top = 10.dp).height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) {
        for (part in parts) if (part == StartPart.Today) {
            val late = plan.overdue.count { it.doneOn == null }
            val todo = late + plan.today.count { it.doneOn == null }
            Counter(todo, "Prace na dziś", if (late > 0) "w tym zaległe: $late" else null, Modifier.weight(1f), onWorks)
        } else {
            val problems = snapshot.health.occurrences.count { it.status == OccurrenceStatus.Active }
            Counter(problems, "Aktywne problemy", null, Modifier.weight(1f), { ui.nav.open(Screen.History(HistoryFilter(status = OccurrenceStatus.Active))) }, bad = problems > 0)
        }
    }
}

/** What can be added at once. New work has its button above. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StartAdding() {
    val ui = LocalUi.current
    Column(Modifier.padding(top = 10.dp)) {
        Text("Dodaj", color = Muted, style = MaterialTheme.typography.labelLarge)
        // A chip is 32 dp tall in room for a finger, so with this the gaps are the same between chips and between rows.
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip({ ui.nav.open(Screen.Camera(null)) }, { Text("📷 Zdjęcie") })
                AssistChip(ui.nav::addPlant, { Text("🌱 Roślina") })
                AssistChip({ ui.form = HealthForm.Noticed() }, { Text("🐛 Problem") })
            }
        }
    }
}

/** How many there are of something; it leads to their list. */
@Composable
private fun Counter(n: Int, name: String, more: String?, modifier: Modifier, onClick: () -> Unit, bad: Boolean = false) = Column(
    modifier.fillMaxHeight().clip(MaterialTheme.shapes.medium).background(if (bad) MaterialTheme.colorScheme.errorContainer else GreenSoft)
        .clickable(role = Role.Button, onClick = onClick).padding(14.dp, 10.dp)
        .clearAndSetSemantics { contentDescription = listOfNotNull("$name: $n", more).joinToString() },
) {
    val color = if (bad) MaterialTheme.colorScheme.onErrorContainer else Ink
    Text("$n", style = MaterialTheme.typography.headlineMedium, color = color)
    Text(name, color = color)
    if (more != null) Text(more, color = color, style = MaterialTheme.typography.bodySmall)
}

/** The last photos of the garden; nothing when there are none. */
@Composable
fun LatestPhotos(snapshot: Snapshot, all: List<ShownPhoto>) {
    val ui = LocalUi.current
    val photos = remember(snapshot, all) { snapshot.photosOf(all, PhotoFilter()).takeLast(LATEST).asReversed() }
    if (photos.isEmpty()) return
    Column {
        Section("Ostatnie zdjęcia") { TextButton({ ui.nav.home(Tab.Gallery) }) { Text("Wszystkie") } }
        PhotoRow(photos)
    }
}

private const val LATEST = 12

/** Which parts the first screen has, and in what order; every change is kept at once, for this user. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StartSheet(onClose: () -> Unit) {
    val session = LocalUi.current.app.session
    val layout by session.start.collectAsStateWithLifecycle()
    val phases by session.phases.collectAsStateWithLifecycle()
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Widok Start", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClose) { Text("Gotowe") }
            }
            Text("Wybierz sekcje i ich kolejność. Data, ostrzeżenia o terminach i wpisy z dziś są zawsze widoczne.", Modifier.padding(bottom = 8.dp), color = Muted)
            for ((i, part) in layout.order.withIndex()) {
                val shown = layout.shows(part)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).toggleable(shown, role = Role.Checkbox) { session.arrange(layout.show(part, it)) }.heightIn(min = 52.dp),
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        Checkbox(shown, null)
                        Column {
                            Text(part.label, color = if (shown) Color.Unspecified else Muted, style = MaterialTheme.typography.titleMedium)
                            part.about?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                    IconButton({ session.arrange(layout.move(part, -1)) }, enabled = i > 0) { Icon(Icons.Rounded.KeyboardArrowUp, "Wyżej: ${part.label}") }
                    IconButton({ session.arrange(layout.move(part, 1)) }, enabled = i < layout.order.lastIndex) { Icon(Icons.Rounded.KeyboardArrowDown, "Niżej: ${part.label}") }
                }
                // The same choice as the pin beside the phases; the calendar follows it too.
                if (part == StartPart.Sky && shown) Row(
                    Modifier.fillMaxWidth().toggleable(phases, role = Role.Switch) { session.pinPhases(it) }.heightIn(min = 48.dp).padding(start = 36.dp, end = 8.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Fazy Księżyca")
                        Text("Z dniami odpoczynku, także w kalendarzu", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(phases, null)
                }
            }
            TextButton({ session.arrange(StartLayout()) }, Modifier.padding(top = 8.dp), enabled = layout != StartLayout()) { Text("Przywróć domyślny układ") }
        }
    }
}
