package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.GardenSummary
import com.mwalczak.garden.data.markCount

@Composable
fun GardensScreen() {
    val ui = LocalUi.current
    val app = ui.app
    var gardens by remember { mutableStateOf<List<GardenSummary>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var creating by rememberSaveable { mutableStateOf(false) }

    fun open(id: String) {
        app.session.gardenId = id
        ui.nav.home(Tab.Start)
        ui.act { app.gardens.open(id) }
    }
    LaunchedEffect(attempt) {
        problem = null
        try {
            val found = app.api.gardens()
            // The first time, with one garden there is nothing to choose.
            if (app.session.gardenId == null && found.size == 1) open(found[0].id) else gardens = found
        } catch (e: Exception) {
            problem = e.message
        }
    }

    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = { if (ui.nav.stack.size > 1) PageBar("Moje ogrody", ui.nav::back) },
    ) { inside ->
        val list = gardens
        if (list == null) {
            problem?.let { Empty(it, Modifier.padding(inside)) { Button({ attempt++ }) { Text("Spróbuj ponownie") } } }
                ?: Loading(Modifier.padding(inside))
            return@Scaffold
        }
        LazyColumn(
            Modifier.padding(inside).imePadding(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (list.isEmpty()) {
                item {
                    Text("Załóż swój ogród", style = MaterialTheme.typography.headlineMedium)
                    Text("Nazwij go i podaj wymiary pierwszej części. Resztę dodasz później w przeglądarce.", color = Muted)
                }
            }
            items(list, { it.id }) { garden ->
                OutlinedCard(
                    { open(garden.id) }, Modifier.fillMaxWidth(),
                    colors = CardDefaults.outlinedCardColors(containerColor = if (garden.id == app.session.gardenId) GreenSoft else Card),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(garden.name, style = MaterialTheme.typography.titleLarge)
                        val owner = if (garden.role == "member") garden.ownerName?.let { " · właściciel: $it" }.orEmpty() else ""
                        Text(markCount(garden.plants) + " na planie" + owner, color = Muted)
                    }
                }
            }
            item {
                if (creating || list.isEmpty()) NewGarden(::open)
                else OutlinedButton({ creating = true }) { Text("Załóż nowy ogród") }
            }
        }
    }
}

@Composable
private fun NewGarden(onCreated: (String) -> Unit) {
    val ui = LocalUi.current
    var name by rememberSaveable { mutableStateOf("") }
    var area by rememberSaveable { mutableStateOf("Ogród") }
    var width by rememberSaveable { mutableStateOf("") }
    var height by rememberSaveable { mutableStateOf("") }
    fun metres(text: String) = text.toIntOrNull()?.takeIf { it in 1..200 }
    val ready = name.isNotBlank() && area.isNotBlank() && metres(width) != null && metres(height) != null
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Nazwa ogrodu") }, singleLine = true)
        OutlinedTextField(area, { area = it }, Modifier.fillMaxWidth(), label = { Text("Część, np. Przed domem") }, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val digits = KeyboardOptions(keyboardType = KeyboardType.Number)
            OutlinedTextField(width, { width = it }, Modifier.weight(1f), label = { Text("Szerokość (m)") }, singleLine = true, keyboardOptions = digits)
            OutlinedTextField(height, { height = it }, Modifier.weight(1f), label = { Text("Długość (m)") }, singleLine = true, keyboardOptions = digits)
        }
        Button(
            {
                var id = ""
                ui.act({ onCreated(id) }) { id = ui.app.api.createGarden(name.trim(), area.trim(), metres(width)!!, metres(height)!!).id }
            },
            enabled = ready && !ui.busy,
        ) { Text("Załóż ogród") }
    }
}
