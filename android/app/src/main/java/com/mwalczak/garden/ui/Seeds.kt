package com.mwalczak.garden.ui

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.About
import com.mwalczak.garden.data.SeedPacket
import com.mwalczak.garden.data.SeedStock
import com.mwalczak.garden.data.ShoppingItem
import com.mwalczak.garden.data.ShoppingKind
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.id
import com.mwalczak.garden.data.of
import com.mwalczak.garden.data.seedsLike
import com.mwalczak.garden.data.short
import com.mwalczak.garden.data.titleOf
import java.time.LocalDate
const val PACKET_FRONT = "Przód opakowania"
const val PACKET_BACK = "Tył opakowania"

/** The seeds the user has. Having them plants nothing. */
@Composable
fun SeedsScreen(snapshot: Snapshot, photos: List<ShownPhoto>, today: LocalDate = LocalDate.now()) {
    val ui = LocalUi.current
    var search by rememberSaveable { mutableStateOf("") }
    var stock by rememberSaveable { mutableStateOf<SeedStock?>(null) }
    var own by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var sowing by remember { mutableStateOf<TaskEdit?>(null) }
    val shown = remember(snapshot, search, stock, own) { snapshot.seedsLike(search, stock, own) }
    Scaffold(
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = { PageBar("Bank nasion", ui.nav::back) { BarAction("Dodaj nasiona") { ui.form = HealthForm.OfSeeds() } } },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            if (snapshot.seeds.isEmpty()) {
                item("nothing") { EmptyList("Zapisz, jakie masz nasiona. Wystarczy gatunek, a odmianę, termin i zdjęcia opakowania dodasz, kiedy zechcesz. Zapisanie nasion niczego nie sadzi.") }
                return@LazyColumn
            }
            item("filters") {
                val criteria = listOfNotNull(stock?.let { Criterion(it.label) { stock = null } }, if (own) Criterion("Własne") { own = false } else null)
                fun clear(words: Boolean) {
                    stock = null
                    own = false
                    if (words) search = ""
                }
                FilterBar(search, { search = it.take(100) }, criteria, ::clear, shown.size, title = "Filtry nasion") {
                    Chips("Stan", SeedStock.entries.map { it to it.label }, stock, clearable = true) { stock = it }
                    FilterChip(own, { own = !own }, { Text("Z własnych zbiorów") })
                }
                if (shown.isEmpty()) NothingFits({ clear(true) })
            }
            items(shown, { it.id }) { SeedsRow(snapshot, it, photos, today, Modifier.animateItem()) { open = it.id } }
        }
    }
    snapshot.seeds.firstOrNull { it.id == open }?.let { SeedsCard(snapshot, it, photos, today, { open = null }) { edit -> open = null; sowing = edit } }
    sowing?.let { TaskSheet(snapshot, it) { sowing = null } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeedsRow(snapshot: Snapshot, seeds: SeedPacket, photos: List<ShownPhoto>, today: LocalDate, modifier: Modifier, onClick: () -> Unit) {
    val cover = remember(photos, seeds.id) { photos.of(Subject(""), About(seedId = seeds.id)).let { all -> all.firstOrNull { it.photo.notes.orEmpty().startsWith(PACKET_FRONT) } ?: all.firstOrNull() } }
    val used = seeds.stock == SeedStock.UsedUp
    Row(modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = BESIDE), Arrangement.spacedBy(12.dp)) {
        if (cover != null) Thumb(cover, Modifier.size(56.dp))
        else Box(Modifier.size(56.dp).background(GreenSoft, MaterialTheme.shapes.small), Alignment.Center) { Text(snapshot.species[seeds.speciesId]?.emoji ?: "🌱", fontSize = 24.sp) }
        Column(Modifier.weight(1f)) {
            Text(snapshot.titleOf(seeds), color = if (used) Muted else Ink, style = MaterialTheme.typography.titleMedium)
            Text(listOfNotNull(seeds.stock.label, "własne".takeIf { seeds.own }, seeds.expiresOn?.takeIf { !seeds.expired(today) && !seeds.expires(today) }?.let { "do ${it.short()}" }).joinToString(" · "), color = Muted, style = MaterialTheme.typography.bodyMedium)
            if (seeds.expired(today) || seeds.expires(today)) Expiry(seeds, today)
        }
    }
}

@Composable
private fun Expiry(seeds: SeedPacket, today: LocalDate) = Box(Modifier.padding(top = NEAR)) {
    if (seeds.expired(today)) Badge("Po terminie: ${seeds.expiresOn!!.short()}", bad = true) else Badge("Ważne do ${seeds.expiresOn!!.short()}")
}

/** One packet, with what can be done with it. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SeedsCard(snapshot: Snapshot, seeds: SeedPacket, photos: List<ShownPhoto>, today: LocalDate, onClose: () -> Unit, onSow: (TaskEdit) -> Unit) {
    val ui = LocalUi.current
    val species = snapshot.species[seeds.speciesId]
    val about = About(seedId = seeds.id)
    Sheet("${species?.emoji ?: "🌱"} ${snapshot.titleOf(seeds)}", onClose, gap = 12.dp) {
        PhotoStrip(photos, Subject(""), about)
        if (seeds.own || seeds.expiresOn != null) Column(verticalArrangement = Arrangement.spacedBy(NEAR)) {
            if (seeds.own) Text("Z własnych zbiorów")
            if (seeds.expired(today) || seeds.expires(today)) Expiry(seeds, today) else seeds.expiresOn?.let { Text("Ważne do ${it.short()}") }
        }
        seeds.notes?.let { Text(it) }
        Chips("Stan", SeedStock.entries.map { it to it.label }, seeds.stock) { new ->
            if (new != null && new != seeds.stock && !ui.busy) ui.act({ ui.undoable("Stan: ${new.label.lowercase()}.") { ui.app.gardens.saveRecord("seeds", seeds.id, body("stock" to seeds.stock.id())) } }) {
                ui.app.gardens.saveRecord("seeds", seeds.id, body("stock" to new.id()))
            }
        }
        Button({ onSow(TaskEdit(null, Subject(seeds.speciesId), notes = "Siew" + seeds.variety?.let { ": $it" }.orEmpty())) }, Modifier.fillMaxWidth()) { Text("Zaplanuj siew") }
        OutlinedButton({
            onClose()
            ui.shopping = ShoppingItem("", "Nasiona: ${snapshot.titleOf(seeds)}", ShoppingKind.Plant)
        }, Modifier.fillMaxWidth()) { Text("Dodaj do listy zakupów") }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
            for (side in listOf(PACKET_FRONT, PACKET_BACK)) if (photos.none { it.photo.seedId == seeds.id && it.photo.notes.orEmpty().startsWith(side) }) PhotoButton(side) { onClose(); ui.nav.open(Screen.Camera(Subject(""), about, note = side)) }
            TextButton({ onClose(); ui.form = HealthForm.OfSeeds(seeds) }) {
                Icon(Icons.Rounded.Edit, null, Modifier.size(20.dp))
                Text("Zmień dane", Modifier.padding(start = BESIDE))
            }
        }
    }
}

/** Seeds the user has: the species is enough. */
@Composable
fun SeedsSheet(snapshot: Snapshot, old: SeedPacket?) {
    val ui = LocalUi.current
    var species by remember { mutableStateOf(old?.speciesId) }
    var variety by remember { mutableStateOf(old?.variety.orEmpty()) }
    var stock by remember { mutableStateOf(old?.stock ?: SeedStock.Full) }
    var own by remember { mutableStateOf(old?.own ?: false) }
    var expires by remember { mutableStateOf(old?.expiresOn) }
    var notes by remember { mutableStateOf(old?.notes.orEmpty()) }
    var choosing by remember { mutableStateOf(false) }
    FormSheet(
        if (old == null) "Nowe nasiona" else "Zmień nasiona", species != null,
        {
            val id = ui.app.gardens.saveRecord(
                "seeds", old?.id, body("species_id" to species, "variety" to text(variety), "stock" to stock.id(), "own" to own, "expires_on" to expires, "notes" to text(notes)),
            )
            Next(Subject(""), About(seedId = id), PACKET_FRONT) { ui.say("Nasiona zapisane.") }
        },
        listOf(species, variety, stock, own, expires, notes),
        photo = if (old == null && !own) "Zapisz i zrób zdjęcie opakowania" else null,
        deletion = old?.let { Deletion("Usuń nasiona", "Usunąć nasiona?", "Razem ze zdjęciami opakowania. Tego nie da się cofnąć. Jeśli się skończyły, możesz ustawić stan „Zużyte”.", "seeds", it.id) },
        info = "Zapisanie nasion niczego nie sadzi ani nie dodaje do kalendarza.",
    ) {
        SubjectField(snapshot, "Gatunek", Subject(species.orEmpty()), empty = "Wybierz roślinę") { choosing = true }
        Lacking(species == null, "Wybierz roślinę.")
        TextField(variety, { variety = it }, "Odmiana (opcjonalnie)", 200, "np. Malinowy Ożarowski")
        Chips("Stan", SeedStock.entries.map { it to it.label }, stock) { if (it != null) stock = it }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(own, role = Role.Checkbox) { own = it }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Checkbox(own, null)
            Text("Z własnych zbiorów")
        }
        Details("Termin i notatka", listOf(expires?.let { "do ${it.short()}" }, notes.lineSequence().first())) {
            Labelled("Ważne do") { DayButton(expires, "Ustaw datę", clearable = true) { expires = it } }
            TextField(notes, { notes = it }, "Notatka", 4000, "np. siać do gruntu od maja")
        }
    }
    if (choosing) SpeciesPicker(snapshot, { choosing = false }, title = "Jakie to nasiona?") { species = it.id; choosing = false }
}
