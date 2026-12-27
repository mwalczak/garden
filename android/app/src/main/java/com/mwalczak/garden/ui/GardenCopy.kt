package com.mwalczak.garden.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mwalczak.garden.data.Garden
import java.time.LocalDate

/** Lets the owner keep a copy of the garden's data in a file on the phone. */
@Composable
fun GardenCopyScreen(garden: Garden) {
    val ui = LocalUi.current
    val state by ui.app.copy.state.collectAsStateWithLifecycle()
    val copying = state?.takeIf { it.garden == garden.id }
    var photos by rememberSaveable { mutableStateOf(true) }
    val place = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> if (uri != null) ui.app.copy.start(garden.id, uri, photos) }
    fun choosePlace() = place.launch("ogrod-${LocalDate.now()}.zip")

    Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) }, topBar = { PageBar("Kopia ogrodu", ui.nav::back) }) { inside ->
        Column(Modifier.padding(inside).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 32.dp), Arrangement.spacedBy(12.dp)) {
            Text("Plan, strefy, rośliny, prace, dziennik, zdrowie, preparaty i sprzęt w tabelach, które otworzysz w arkuszu kalkulacyjnym, a razem z powiązaniami w pliku dla programów. Wszystko w jednym pliku ZIP.")
            Text("Kopia trafia tylko do miejsca, które wybierzesz. Nie zmienia ogrodu i nie ma w niej kluczy dostępu ani adresów innych osób.", color = Muted)
            when {
                copying == null || copying.ready -> {
                    if (copying != null) Text(
                        "Kopia gotowa, zapisana w wybranym miejscu." + if (copying.gone > 0) " Pominięte pliki, których już nie ma w ogrodzie: ${copying.gone}." else "",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(photos, role = Role.Checkbox) { photos = it }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        Checkbox(photos, null)
                        Text("Dołącz zdjęcia i dokumenty")
                    }
                    Button(::choosePlace) { Text(if (copying == null) "Wybierz miejsce i zapisz" else "Zapisz nową kopię") }
                }
                copying.running -> {
                    val all = copying.all
                    Text(
                        when {
                            all == null -> "Przygotowuję dane…"
                            copying.done < all -> "Pobrane pliki: ${copying.done} z $all"
                            else -> "Zapisuję kopię…"
                        },
                    )
                    if (all == null || all == 0 || copying.done == all) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator({ copying.done / all.toFloat() }, Modifier.fillMaxWidth())
                    Text("Możesz przejść do innych ekranów, ale nie zamykaj aplikacji.", color = Muted, style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton({ ui.app.copy.stop() }) { Text("Przerwij") }
                }
                else -> {
                    Text("Nie udało się zrobić kopii. ${copying.problem}", color = MaterialTheme.colorScheme.error)
                    if (copying.done > 0) Text("Pobrane pliki (${copying.done}) czekają, więc ponowienie zacznie od następnych.", color = Muted, style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ ui.app.copy.retry() }) { Text("Ponów") }
                        OutlinedButton({ ui.app.copy.stop() }) { Text("Zrezygnuj") }
                    }
                }
            }
        }
    }
}
