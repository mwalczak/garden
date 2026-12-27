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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.Agenda
import com.mwalczak.garden.data.HistoryFilter
import com.mwalczak.garden.data.OccurrenceStatus
import com.mwalczak.garden.data.PhotoFilter
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.photosOf

/** The garden at a glance: how much there is to do, and what can be added. New work has its button above. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StartOverview(snapshot: Snapshot, plan: Agenda, onWorks: () -> Unit) {
    val ui = LocalUi.current
    Column(Modifier.padding(top = 4.dp), Arrangement.spacedBy(10.dp)) {
        val late = plan.overdue.count { it.doneOn == null }
        val todo = late + plan.today.count { it.doneOn == null }
        val problems = snapshot.health.occurrences.count { it.status == OccurrenceStatus.Active }
        Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) {
            Counter(todo, "Prace na dziś", if (late > 0) "w tym zaległe: $late" else null, Modifier.weight(1f), onWorks)
            Counter(problems, "Aktywne problemy", null, Modifier.weight(1f), { ui.nav.open(Screen.History(HistoryFilter(status = OccurrenceStatus.Active))) }, bad = problems > 0)
        }
        Column {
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
