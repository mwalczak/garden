package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.FAVOURITES
import com.mwalczak.garden.data.Marked
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Tag
import com.mwalczak.garden.data.count
import com.mwalczak.garden.data.isFavourite
import com.mwalczak.garden.data.matches
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.tagsOf
import com.mwalczak.garden.data.uses

private val Gold = Color(0xFFE0A100)

/** The user's own star. */
@Composable
fun StarButton(snapshot: Snapshot, of: Marked, modifier: Modifier = Modifier, icon: Modifier = Modifier, off: Color = Muted) {
    val ui = LocalUi.current
    val on = snapshot.isFavourite(of)
    IconButton({ ui.act { ui.app.gardens.star(of, !on) } }, modifier) {
        if (on) Icon(Icons.Rounded.Star, "Usuń z ulubionych", icon, tint = Gold) else Icon(Icons.Rounded.StarBorder, "Dodaj do ulubionych", icon, tint = off)
    }
}

/** For the panel of filters: favourites, unless `favourite` is null, and tags, of which all are needed. */
@Composable
fun MarkFilters(snapshot: Snapshot, favourite: Boolean?, onFavourite: (Boolean) -> Unit, chosen: List<String>, onTags: (List<String>) -> Unit) {
    if (favourite != null) FilterChip(favourite, { onFavourite(!favourite) }, { Text(FAVOURITES) })
    if (snapshot.tags.isNotEmpty()) Column {
        Text("Tagi", color = Muted, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (tag in snapshot.tags) FilterChip(tag.id in chosen, { onTags(if (tag.id in chosen) chosen - tag.id else chosen + tag.id) }, { Text("#${tag.name}") })
        }
    }
}

/** "#do przycięcia #obserwować", or null. */
fun Snapshot.tagLine(of: Marked): String? = tagsOf(of).takeIf { it.isNotEmpty() }?.joinToString(" ") { "#${it.name}" }

/** The tags of a plant, with a way to change them. */
@Composable
fun TagRow(snapshot: Snapshot, of: Marked) {
    var changing by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (tag in snapshot.tagsOf(of)) AssistChip({ changing = true }, { Text("#${tag.name}") })
        AssistChip({ changing = true }, { Text("Tagi") }, leadingIcon = { Icon(Icons.Rounded.Add, null) })
    }
    if (changing) TagSheet(snapshot, of) { changing = false }
}

/** Changes the tags of something small, such as an entry of the journal. */
@Composable
fun TagButton(snapshot: Snapshot, of: Marked, description: String = "Tagi", tint: Color = Muted) {
    var changing by remember { mutableStateOf(false) }
    IconButton({ changing = true }) { Icon(Icons.AutoMirrored.Rounded.Label, description, tint = tint) }
    if (changing) TagSheet(snapshot, of) { changing = false }
}

private val NAME = KeyboardOptions(capitalization = KeyboardCapitalization.None)
private const val LONGEST = 40

/** Chooses tags, suggesting those already used, or makes new ones. */
@Composable
private fun TagSheet(snapshot: Snapshot, of: Marked, onClose: () -> Unit) {
    val ui = LocalUi.current
    var chosen by remember { mutableStateOf(snapshot.tagsOf(of).map { it.name }) }
    var typed by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    val name = typed.trim().removePrefix("#").trim()
    val known = remember(snapshot.tags, chosen) { (snapshot.tags.map { it.name } + chosen).distinctBy { it.lowercase() } }
    fun List<String>.has(one: String) = any { it.equals(one, ignoreCase = true) }
    fun add(one: String) {
        if (!chosen.has(one)) chosen = chosen + (known.firstOrNull { it.equals(one, ignoreCase = true) } ?: one)
        typed = ""
    }
    val saving = Saving(true, problem = problem) {
        problem = null
        // What was typed and not added yet was meant too.
        val names = if (name.isEmpty() || chosen.has(name)) chosen else chosen + name
        ui.act(onClose, { problem = it }) { ui.app.gardens.tag(of, names) }
    }
    EditSheet("Tagi", listOf(chosen, typed), onClose, saving) {
        OutlinedTextField(typed, { typed = it.take(LONGEST) }, Modifier.fillMaxWidth(), label = { Text("Nowy tag lub szukaj") }, placeholder = { Text("Np. do przesadzenia") }, singleLine = true, keyboardOptions = NAME)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (name.isNotEmpty() && !known.has(name)) AssistChip({ add(name) }, { Text("Dodaj „$name”") }, leadingIcon = { Icon(Icons.Rounded.Add, null) })
            for (one in known.filter { chosen.has(it) || matches(it, name) }) FilterChip(chosen.has(one), { if (chosen.has(one)) chosen = chosen.filterNot { it.equals(one, ignoreCase = true) } else add(one) }, { Text("#$one") })
        }
        if (snapshot.tags.isNotEmpty()) TextButton({ onClose(); ui.nav.open(Screen.Tags) }) { Text("Zmień nazwy lub usuń tagi") }
    }
}

/** All tags of the garden, to rename and delete them. */
@Composable
fun TagsScreen(snapshot: Snapshot) {
    val ui = LocalUi.current
    var editing by remember { mutableStateOf<Tag?>(null) }
    Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, topBar = { PageBar("Tagi", ui.nav::back) }) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            item { Text("Tagi widzą wszyscy, którzy prowadzą ten ogród. Dodasz je na karcie rośliny, przy zdjęciu i przy wpisie w Dzienniku.", Modifier.padding(bottom = 8.dp), color = Muted) }
            if (snapshot.tags.isEmpty()) item { EmptyList("Nie ma jeszcze żadnego tagu.") }
            items(snapshot.tags, { it.id }) { tag ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val (plants, photos, entries) = remember(snapshot, tag) { snapshot.uses(tag) }
                    Column(Modifier.weight(1f)) {
                        Text("#${tag.name}", style = MaterialTheme.typography.titleMedium)
                        val on = listOfNotNull(
                            count(plants, "roślina", "rośliny", "roślin").takeIf { plants > 0 }, photoCount(photos).takeIf { photos > 0 }, count(entries, "wpis", "wpisy", "wpisów").takeIf { entries > 0 },
                        )
                        Text(if (on.isEmpty()) "Nieużywany" else on.joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
                    }
                    IconButton({ editing = tag }) { Icon(Icons.Rounded.Edit, "Zmień tag ${tag.name}", tint = Muted) }
                }
            }
        }
    }
    editing?.let { EditTag(it) { editing = null } }
}

@Composable
private fun EditTag(tag: Tag, onClose: () -> Unit) {
    val ui = LocalUi.current
    var name by remember { mutableStateOf(tag.name) }
    var problem by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val wanted = name.trim().removePrefix("#").trim()
    val saving = Saving(wanted.isNotEmpty(), problem = problem, deletion = "Usuń tag" to { deleting = true }) {
        problem = null
        ui.act(onClose, { problem = it }) { ui.app.gardens.renameTag(tag.id, wanted) }
    }
    EditSheet("Zmień tag", name, onClose, saving) {
        TextField(name, { name = it }, "Nazwa", LONGEST, needed = "Podaj nazwę tagu.")
        Text("Nowa nazwa pojawi się przy wszystkim, co ma ten tag.", color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
    if (deleting) Confirm("Usunąć tag?", "„${tag.name}” zniknie, a oznaczone nim rośliny, zdjęcia i wpisy zostaną.", "Usuń", { deleting = false }) { ui.act(onClose) { ui.app.gardens.deleteTag(tag.id) } }
}
