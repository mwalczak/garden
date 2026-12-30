package com.mwalczak.garden.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.ApiException
import com.mwalczak.garden.data.Icon
import com.mwalczak.garden.data.IconFile
import com.mwalczak.garden.data.PlantKind
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Species
import com.mwalczak.garden.data.matches
import com.mwalczak.garden.data.sameName

/** How a species looks: its kind, and its emoji or the key of an icon in place of it. */
data class Look(val kind: PlantKind, val emoji: String, val icon: String? = null)

/** An icon's picture as a letter, or the emoji of its kind until it is on the phone. */
@Composable
private fun letterOf(snapshot: Snapshot, icon: Icon): String = LocalUi.current.app.icons.letter(snapshot.garden.id, icon, icon.kind.emoji)?.letter ?: icon.kind.emoji

/** The kind and the icon of a species called `name`. With another kind an emoji that only stood for the former one changes too. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KindAndIcon(snapshot: Snapshot, name: String, look: Look, onChange: (Look) -> Unit) {
    val kind = look.kind
    var choosing by rememberSaveable { mutableStateOf(false) }
    Chips("Rodzaj", PlantKind.entries.map { it to "${it.emoji} ${it.label}" }, kind) { if (it != null) onChange(look.copy(kind = it, emoji = if (look.emoji == kind.emoji) it.emoji else look.emoji)) }
    val icon = snapshot.icons.byKey[look.icon]
    val below = shortText > 1
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        SpeciesMark(Species("", name, if (icon != null) letterOf(snapshot, icon) else look.emoji, kind), null, 60.dp)
        Column(Modifier.weight(1f)) {
            Text("Ikona", color = Muted, style = MaterialTheme.typography.bodyMedium)
            Text(icon?.name ?: "Emotikon", maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            // Beside it larger letters would leave no room for the name.
            if (below) OutlinedButton({ choosing = true }) { Text("Zmień ikonę") }
        }
        if (!below) OutlinedButton({ choosing = true }) { Text("Zmień ikonę") }
    }
    val fitting = remember(snapshot.icons, name, kind) { snapshot.icons.suggested(name, kind) }.filter { it.key != look.icon }
    if (fitting.isNotEmpty()) Column {
        Text("Pasują do nazwy", color = Muted, style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
            for (one in fitting) FilterChip(false, { onChange(look.copy(icon = one.key)) }, { Text("${letterOf(snapshot, one)} ${one.name}") })
        }
    }
    if (choosing) IconPicker(snapshot, name, look, { choosing = false }) { choosing = false; onChange(it) }
}

/** Chooses from all icons of the garden and from emoji, or adds an icon from a file. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IconPicker(snapshot: Snapshot, name: String, look: Look, onClose: () -> Unit, onPick: (Look) -> Unit) {
    val all = snapshot.icons.icons
    var search by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf<PlantKind?>(null) }
    var importing by rememberSaveable { mutableStateOf(false) }
    var typed by rememberSaveable { mutableStateOf("") }
    val found = remember(all, search, kind) { all.filter { (kind == null || it.kind == kind) && matches("${it.name} ${it.keywords.joinToString(" ")}", search) } }
    val fitting = remember(snapshot.icons, name, look.kind) { snapshot.icons.suggested(name, look.kind) }
    val emoji = remember(kind, look) { (listOf(look.emoji) + (kind?.let(::listOf) ?: (listOf(look.kind) + PlantKind.entries)).flatMap { it.icons }).distinct() }
    Sheet("Wybierz ikonę", onClose, tall = true) {
        if (all.isNotEmpty()) SearchField(search, { search = it }, hint = "Szukaj ikony")
        LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
            item { FilterChip(kind == null, { kind = null }, { Text("Wszystkie") }) }
            items(PlantKind.entries, { it }) { FilterChip(kind == it, { kind = if (kind == it) null else it }, { Text(it.label) }) }
        }
        OutlinedButton({ importing = true }, Modifier.fillMaxWidth()) { Text("Importuj ikonę") }
        LazyVerticalGrid(
            GridCells.Adaptive(if (shortText > 1) 132.dp else 84.dp), Modifier.weight(1f).imePadding(), contentPadding = PaddingValues(bottom = GROUPS),
            horizontalArrangement = Arrangement.spacedBy(BESIDE), verticalArrangement = Arrangement.spacedBy(BESIDE),
        ) {
            fun wide(key: String, content: @Composable () -> Unit) = item(key, { GridItemSpan(maxLineSpan) }) { content() }
            fun LazyGridScope.icons(icons: List<Icon>, key: String) = items(icons, { key + it.key }) { icon ->
                Choice(look.icon == icon.key, icon.name, { onPick(look.copy(icon = icon.key)) }) { Pictured(letterOf(snapshot, icon), 48.dp) }
            }
            if (search.isBlank() && kind == null && fitting.isNotEmpty()) {
                wide("fitting") { Section("Pasują do nazwy", first = true) }
                icons(fitting, "fitting ")
                wide("library") { Section("Wszystkie ikony") }
            }
            icons(found, "")
            if (all.isEmpty()) wide("empty") { EmptyList("Biblioteka ikon jest jeszcze pusta. Możesz dodać własną z pliku albo wybrać emotikon.") }
            else if (found.isEmpty()) wide("none") { EmptyList(if (search.isBlank()) "W tej kategorii nie ma jeszcze ikon." else "Nie ma ikony „${search.trim()}”.") }
            if (search.isBlank()) {
                wide("emoji") { Section("Emotikony") }
                items(emoji, { "emoji $it" }) { one -> Choice(look.icon == null && look.emoji == one, null, { onPick(look.copy(emoji = one, icon = null)) }) { Text(one, fontSize = 30.sp) } }
                wide("typed") {
                    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(BESIDE)) {
                        TextField(typed, { typed = it }, "Inny emotikon z klawiatury", 16)
                        if (typed.isNotBlank()) OutlinedButton({ onPick(look.copy(emoji = typed.trim(), icon = null)) }) { Text("Wybierz ${typed.trim()}") }
                    }
                }
            }
        }
    }
    if (importing) ImportIcon(snapshot, name, kind ?: look.kind, { importing = false }) { importing = false; onPick(look.copy(icon = it.key)) }
}

/** One of what can be chosen, with its name below. */
@Composable
private fun Choice(chosen: Boolean, name: String?, onClick: () -> Unit, picture: @Composable () -> Unit) = Column(
    Modifier.clip(MaterialTheme.shapes.medium).then(if (chosen) Modifier.background(GreenSoft).border(2.dp, Green, MaterialTheme.shapes.medium) else Modifier)
        .selectable(chosen, role = Role.RadioButton, onClick = onClick).fillMaxWidth().heightIn(min = 56.dp).padding(NEAR),
    Arrangement.spacedBy(NEAR), Alignment.CenterHorizontally,
) {
    Box(Modifier.size(52.dp), Alignment.Center) { picture() }
    if (name != null) Text(name, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
}

/** Adds a picture from the phone to the garden's own icons. It is shown as the server will keep it. */
@Composable
private fun ImportIcon(snapshot: Snapshot, name: String, kind: PlantKind, onClose: () -> Unit, onDone: (Icon) -> Unit) {
    val ui = LocalUi.current
    val context = LocalContext.current
    val garden = snapshot.garden.id
    var text by remember { mutableStateOf(name.trim()) }
    var group by remember { mutableStateOf(kind) }
    var file by remember { mutableStateOf<IconFile?>(null) }
    var drawn by remember { mutableStateOf<Pair<ByteArray, Bitmap>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        problem = null
        file = null
        drawn = null
        ui.act({}, { problem = it }) {
            val read = IconFile.read(context, uri)
            val picture = try {
                ui.app.api.previewIcon(garden, read)
            } catch (e: ApiException) {
                if (e.status != 400) throw e
                error("Z tego pliku nie da się zrobić ikony. Najlepszy jest prosty rysunek bez napisów, skryptów, zdjęć i odnośników do innych plików.")
            }
            drawn = picture to checkNotNull(BitmapFactory.decodeByteArray(picture, 0, picture.size)) { "Nie udało się pokazać tej ikony." }
            file = read
            if (text.isBlank()) text = read.name.orEmpty()
        }
    }
    val saving = Saving(text.isNotBlank() && file != null, "Dodaj", problem) {
        problem = null
        var added: Icon? = null
        ui.act({ added?.let(onDone) }, { problem = it }) {
            val icon = ui.app.gardens.addIcon(text.trim(), group, file!!)
            ui.app.icons.keep(garden, icon, drawn!!.first)
            // The server gives back the one with the same picture.
            if (snapshot.icons.byKey[icon.key] != null) ui.say("Ta ikona była już w bibliotece: ${icon.name}.")
            added = icon
        }
    }
    EditSheet("Importuj ikonę", listOf(text, file), onClose, saving, "Plik SVG do 256 kB albo PNG do 1 MB, najlepiej kwadratowy i z przezroczystym tłem. Ikona będzie widoczna tylko w tym ogrodzie.") {
        drawn?.second?.let { bitmap ->
            val picture = remember(bitmap) { bitmap.asImageBitmap() }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(GROUPS), Alignment.CenterVertically) {
                Image(picture, "Podgląd ikony", Modifier.size(96.dp).background(Paper, MaterialTheme.shapes.medium).padding(BESIDE))
                // As small as on the plan.
                Box(Modifier.size(36.dp).background(Card, CircleShape).border(1.5.dp, Color(group.color), CircleShape), Alignment.Center) { Image(picture, null, Modifier.size(24.dp)) }
                Text("Tak będzie wyglądać z bliska i na planie.", Modifier.weight(1f), color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        OutlinedButton({ picker.launch(FILES) }, Modifier.fillMaxWidth(), enabled = !ui.busy) { Text(if (file == null) "Wybierz plik SVG lub PNG" else "Wybierz inny plik") }
        Lacking(file == null, "Wybierz plik z ikoną.")
        TextField(text, { text = it }, "Nazwa ikony", 100, needed = "Podaj nazwę.")
        if (file != null && snapshot.icons.icons.any { sameName(it.name, text) }) Text("W bibliotece jest już ikona o tej nazwie. Nowa zostanie dodana obok niej.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        Chips("Kategoria", PlantKind.entries.map { it to it.label }, group) { if (it != null) group = it }
    }
}

/** Some phones don't know what an SVG is, so what was chosen is checked again. */
private val FILES = arrayOf("image/svg+xml", "image/png", "text/xml", "application/xml", "application/octet-stream")

@Composable
private fun Pictured(letter: String, size: Dp) {
    val picture = pictureOf(letter)
    if (picture != null) Image(picture, null, Modifier.size(size)) else Text(letter, fontSize = 30.sp)
}

private val PlantKind.icons get() = when (this) {
    PlantKind.Flower -> "🌸 🌷 🌹 🌺 🌻 🌼 🪻 🪷 💐"
    PlantKind.Tree -> "🌳 🌲 🌴 🍎 🍐 🍒 🍑 🌰"
    PlantKind.Shrub -> "🌿 🌳 🌹 🫐 🍇 🍃"
    PlantKind.Vegetable -> "🥬 🧅 🧄 🥕 🍅 🥒 🫑 🌶️ 🥔 🌽 🥦 🍆 🎃 🫛 🫘 🍠"
    PlantKind.Fruit -> "🍓 🫐 🍇 🍒 🍎 🍐 🍑 🍉 🍈 🥝"
    PlantKind.Herb -> "🌱 🌿 🍃 ☘️ 🪴 🌼"
    PlantKind.Grass -> "🌾 🌿 🎋 🍀"
    PlantKind.Fungus -> "🍄 🪵 🍂"
    PlantKind.Structure -> "🪨 🏡 🛖 🪵 🪑 ⛲ 🚿 💡 🪣 🗑️ 🐝 🐦"
}.split(' ').filter(Paint()::hasGlyph) // An older phone lacks the newest ones.
