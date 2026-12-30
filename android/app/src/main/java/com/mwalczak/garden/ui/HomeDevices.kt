package com.mwalczak.garden.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.mwalczak.garden.data.Equipment
import com.mwalczak.garden.data.EquipmentCategory
import com.mwalczak.garden.data.HomeDevice
import com.mwalczak.garden.data.HomeReading
import com.mwalczak.garden.data.HomeState
import com.mwalczak.garden.data.MowerState
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.isSetupAddress
import com.mwalczak.garden.data.namesOf
import com.mwalczak.garden.data.relative
import com.mwalczak.garden.data.waterings
import com.mwalczak.garden.notices.Blades
import com.mwalczak.garden.notices.NoticeKind
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The words that differ between devices when one is connected. */
private class HomeWords(val title: String, val where: String, val password: String, val info: String, val none: String)

private val RAIN_BIRD = HomeWords(
    "Sterownik Rain Bird", "Adres sterownika", "Hasło sterownika",
    "Hasło to to samo, które ustawiono w aplikacji Rain Bird dla tego sterownika. Zostaje zaszyfrowane na tym telefonie i nie trafia na serwer ogrodu. Sterownik rozmawia z jedną aplikacją naraz, więc zamknij aplikację Rain Bird.",
    "Nie znaleziono sterownika. Wpisz jego adres IP, widoczny w aplikacji Rain Bird albo w routerze.",
)
private val GATEWAY = HomeWords(
    "Brama GARDENA", "Adres bramy", "Hasło bramy",
    "Najpierw włącz „Local API”: otwórz w przeglądarce adres bramy, zaloguj się i wejdź w ustawienia zaawansowane. Hasło to pierwsze 8 znaków identyfikatora z naklejki na bramie. Zostaje zaszyfrowane na tym telefonie i nie trafia na serwer ogrodu.",
    "Nie znaleziono bramy. Wpisz jej adres IP, widoczny w aplikacji GARDENA smart system albo w routerze. W tymczasowej sieci konfiguracyjnej bramy jest to 10.0.0.1.",
)

private const val ONLY_READ = "Aplikacja tylko odczytuje stan. Niczego nie uruchamia, nie zatrzymuje i nie zmienia harmonogramów. Odczyt działa tylko w domowym Wi-Fi."

/** Reads a device when its screen opens, unless that would only lock it. */
@Composable
private fun <R : HomeReading> readOnce(device: HomeDevice<R>): HomeState<R> {
    val state by device.state.collectAsState()
    LaunchedEffect(device, state.connected) { if (state.connected && !state.refused && !state.asking && System.currentTimeMillis() - (state.reading?.at ?: 0) > 15_000) device.read() }
    return state
}

private val HOUR = DateTimeFormatter.ofPattern("H:mm")

/** E.g. "dziś o 7:05". */
private fun moment(millis: Long): String = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).let { "${it.toLocalDate().relative()} o ${it.format(HOUR)}" }

/** When it was read, and why not now. */
@Composable
private fun <R : HomeReading> ReadingLine(state: HomeState<R>) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(NEAR)) {
    if (state.asking) LinearProgressIndicator(Modifier.fillMaxWidth())
    state.problem?.let { Mistake(it) }
    state.reading?.let { Text((if (state.problem == null) "Odczyt: " else "Ostatni udany odczyt: ") + moment(it.at), color = Muted, style = MaterialTheme.typography.bodyMedium) }
}

/** The controller of the watering, read straight from the phone. */
@Composable
fun IrrigationScreen(snapshot: Snapshot) {
    val ui = LocalUi.current
    val home = ui.app.home
    val garden = snapshot.garden.id
    val device = home.rainBird(garden)
    val state = readOnce(device)
    val scope = rememberCoroutineScope()
    var connecting by rememberSaveable { mutableStateOf(false) }
    var linking by rememberSaveable { mutableStateOf<Int?>(null) }
    var links by remember(garden) { mutableStateOf(home.store.links(garden)) }
    Scaffold(
        containerColor = Paper, snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = {
            PageBar("Nawadnianie", ui.nav::back) {
                if (state.connected) {
                    IconButton({ connecting = true }) { Icon(Icons.Rounded.Edit, "Zmień połączenie") }
                    IconButton({ scope.launch { device.read() } }, enabled = !state.asking) { Icon(Icons.Rounded.Refresh, "Odczytaj teraz") }
                }
            }
        },
    ) { inside ->
        LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp)) {
            if (!state.connected) {
                item("nothing") { Empty("Połącz aplikację ze sterownikiem Rain Bird w domowym Wi-Fi, a zobaczysz jego sekcje i to, co teraz podlewa. $ONLY_READ") { Button({ connecting = true }) { Text("Połącz sterownik") } } }
                return@LazyColumn
            }
            val reading = state.reading
            item("state") {
                Section(reading?.model ?: "Sterownik", first = true, info = ONLY_READ)
                ReadingLine(state)
                if (reading != null) Column(Modifier.padding(top = BESIDE), Arrangement.spacedBy(NEAR)) {
                    Fact("Pauza deszczowa", reading.delayDays?.let { if (it == 0) "nie" else "jeszcze ${if (it == 1) "1 dzień" else "$it dni"}" } ?: "nieznane")
                    Fact("Czujnik deszczu", reading.rain?.let { if (it) "mokro" else "sucho lub brak czujnika" } ?: "nieznany")
                    Fact("Oprogramowanie", reading.firmware)
                }
            }
            if (reading == null) return@LazyColumn
            item("stations") { Section("Sekcje sterownika", info = "Numer sekcji to numer w sterowniku. Nie musi być taki sam jak numer obiegu na planie, dlatego przypisujesz je tutaj ręcznie. Przypisanie zostaje na tym telefonie.") }
            if (reading.stations.isEmpty()) item("no stations") { EmptyList("Sterownik nie ma żadnej podłączonej sekcji.") }
            // What was read before may not be true any more.
            val now = state.problem == null
            items(reading.stations, { "station $it" }) { station ->
                val names = snapshot.namesOf(links[station].orEmpty())
                val waters = reading.active?.let { station in it }
                Line(
                    "🚿", "Sekcja $station", listOf(names.joinToString(", ").ifEmpty { "Nieprzypisana. Dotknij, aby wskazać obieg." }), Modifier.clickable { linking = station },
                    end = { Badge(when { waters == null -> "stan nieznany"; now -> if (waters) "podlewa" else "nie podlewa"; else -> if (waters) "podlewała" else "nie podlewała" }) },
                )
            }
        }
    }
    if (connecting) ConnectSheet(RAIN_BIRD, state, { home.findRainBird() }, { host, password -> device.connect(host, password) }, device::forget) { connecting = false }
    linking?.let { station ->
        LinkSheet(snapshot, station, links[station].orEmpty(), { linking = null }) {
            home.store.link(garden, station, it)
            links = home.store.links(garden)
            linking = null
        }
    }
}

@Composable
private fun LinkSheet(snapshot: Snapshot, station: Int, old: List<String>, onClose: () -> Unit, onSave: (List<String>) -> Unit) {
    val all = remember(snapshot) { snapshot.waterings() }
    var chosen by remember { mutableStateOf(old.filter { id -> all.any { it.first == id } }) }
    EditSheet("Sekcja $station", chosen, onClose, Saving(true) { onSave(chosen) }) {
        if (all.isEmpty()) Text("Na planie nie ma jeszcze obiegów ani zraszaczy. Dodasz je na planie, na warstwie „Woda i prąd”.", color = Muted)
        else Text("Co podlewa ta sekcja? Sprawdź to w ogrodzie, bo numery nie muszą się zgadzać. Możesz też nic nie wybrać.", color = Muted)
        Column {
            for ((id, name) in all) Row(
                Modifier.fillMaxWidth().toggleable(id in chosen, role = Role.Checkbox) { chosen = if (it) chosen + id else chosen - id }.heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Checkbox(id in chosen, null)
                Text(name, Modifier.weight(1f))
            }
        }
    }
}

/** Where the device is and its password. It is saved only once the device has answered, so saving is the test too. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectSheet(words: HomeWords, state: HomeState<*>, onFind: suspend () -> List<String>, onConnect: suspend (String, String) -> Unit, onForget: () -> Unit, onClose: () -> Unit) {
    val ui = LocalUi.current
    var host by rememberSaveable { mutableStateOf(state.host.orEmpty()) }
    // Not among what survives the app being closed, as that is written down unencrypted.
    var password by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<String>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var forgetting by remember { mutableStateOf(false) }
    val ready = host.isNotBlank() && (password.isNotEmpty() || state.connected)
    val saving = Saving(ready, "Połącz", problem, deletion = if (state.connected) "Rozłącz" to { forgetting = true } else null) {
        problem = null
        ui.act({ onClose(); ui.say("Połączono.") }, { problem = it }) { onConnect(host, password) }
    }
    EditSheet(words.title, listOf(host, password), onClose, saving) {
        Text(words.info, color = Muted, style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            host, { host = it.take(200) }, Modifier.fillMaxWidth(), label = { Text(words.where) }, placeholder = { Text("np. 192.168.1.20") }, singleLine = true, isError = host.isBlank() && LocalTried.current,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
            OutlinedButton({
                found = null
                problem = null
                var all = emptyList<String>()
                ui.act({ found = all; all.singleOrNull()?.let { host = it } }, { problem = it }) { all = onFind() }
            }, enabled = !ui.busy) { Text("Znajdź w sieci") }
            found?.takeIf { it.size > 1 }?.forEach { one -> FilterChip(host == one, { host = one }, { Text(one) }) }
        }
        if (found?.isEmpty() == true) Text(words.none, color = Muted)
        OutlinedTextField(
            password, { password = it.take(200) }, Modifier.fillMaxWidth(), label = { Text(words.password) }, singleLine = true, isError = !ready && password.isEmpty() && LocalTried.current,
            supportingText = if (state.connected) ({ Text("Zostaw puste, aby użyć dotychczasowego.") }) else null,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if (forgetting) Confirm("Rozłączyć?", "Adres, hasło i ostatni odczyt znikną z tego telefonu. Samo urządzenie działa dalej.", "Rozłącz", { forgetting = false }, lost = false) { onForget(); onClose() }
}

/** How often a mower or its gateway that is away is looked for, in milliseconds. */
private const val AGAIN = 30_000L

/** Whether a gateway can know this machine, so that others aren't offered a connection. */
private val Equipment.mayBeSmartMower get() = category == EquipmentCategory.Machine && listOf("gardena", "sileno", "robot").any { it in words.lowercase() }

/** On the card of a mower: what its gateway says about it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MowerPart(garden: String, equipment: Equipment) {
    val ui = LocalUi.current
    val device = ui.app.home.mower(garden, equipment.id)
    val state = readOnce(device)
    // Until all of it is there, it is looked for again as long as the card is seen.
    val missing = state.connected && !state.refused && (state.problem != null || state.reading?.one?.online != true)
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(device, missing) {
        if (missing) owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(AGAIN)
                device.read()
            }
        }
    }
    if (!state.connected && !equipment.mayBeSmartMower) return
    val scope = rememberCoroutineScope()
    var connecting by rememberSaveable { mutableStateOf(false) }
    Section("Stan kosiarki", info = "$ONLY_READ „Local API” bramy to funkcja, którą GARDENA nazywa wersją próbną.") {
        if (state.connected) {
            IconButton({ connecting = true }) { Icon(Icons.Rounded.Edit, "Zmień połączenie") }
            IconButton({ scope.launch { device.read() } }, enabled = !state.asking) { Icon(Icons.Rounded.Refresh, "Odczytaj teraz") }
        }
    }
    if (state.connected) {
        ReadingLine(state)
        val reading = state.reading
        val mower = reading?.one
        val known = reading?.known
        Column(Modifier.padding(top = BESIDE), Arrangement.spacedBy(NEAR)) {
            Fact("Brama", if (state.problem == null) "dostępna" else "niedostępna")
            Fact("Adres bramy", state.host + if (isSetupAddress(state.host)) " (sieć konfiguracyjna)" else "")
            Fact(
                "Kosiarka",
                when {
                    reading == null -> null
                    mower == null && reading.all.size > 1 -> "nie wybrano"
                    mower == null -> "brama jej teraz nie wykrywa"
                    mower.online == true -> "w zasięgu bramy"
                    mower.online == false -> "offline, czyli wyłączona lub poza zasięgiem bramy"
                    else -> "nie wiadomo, czy w zasięgu"
                },
            )
            if (known != null) {
                if (mower == null) Fact("Ostatnio wykryta", moment(known.at))
                Fact(if (mower == null) "Ostatni stan" else "Stan", known.state.label)
                Fact("Bateria", known.battery?.let { "$it%" })
                if (known.state == MowerState.Failed) Fact("Kod błędu", known.lastError?.let { "$it (znaczenie w instrukcji)" })
                Fact("Stan zgłoszony", known.toldAt?.let { moment(it * 1000) })
                Fact("Czas koszenia", known.cuttingHours?.let { "$it godz." })
                Fact("Ładowania", known.charges?.toString())
                known.cuttingHours?.let { BladesPart(garden, equipment.id, it) }
            }
            if (reading != null && mower == null && reading.all.isEmpty()) Text("Brama jest zapisana. Kosiarka pojawi się tu sama, gdy brama ją wykryje, na przykład po włączeniu na wiosnę.", color = Muted)
            if (isSetupAddress(state.host)) Text("To tymczasowa sieć, którą brama otwiera tylko na czas konfiguracji. Połącz bramę z domowym Wi-Fi na jej stronie. Aplikacja sama znajdzie ją tam przy następnym odczycie.", color = Muted)
            if (reading != null && mower == null && reading.all.isNotEmpty()) {
                Text(if (reading.all.size > 1) "Brama zna kilka kosiarek. Która to ta?" else "Brama zna inną kosiarkę. Czy to ta?")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(BESIDE)) {
                    for (one in reading.all) FilterChip(false, { scope.launch { device.choose(one.id) } }, { Text("Nr seryjny ${one.serial ?: one.id}") })
                }
            }
        }
    } else TextButton({ connecting = true }, contentPadding = PaddingValues(end = 12.dp), shape = MaterialTheme.shapes.small) { Text("Połącz przez bramę GARDENA") }
    if (connecting) ConnectSheet(GATEWAY, state, { ui.app.home.findGateways() }, { host, password -> device.connect(host, password) }, device::forget) { connecting = false }
}

/** When the blades of a mower are to be changed, counted by its own clock. */
@Composable
private fun BladesPart(garden: String, id: String, hours: Int) {
    val ui = LocalUi.current
    val rule = ui.notices.settings.collectAsState().value.of(garden).blades[id]
    val permission = rememberPermission()
    var editing by rememberSaveable { mutableStateOf(false) }
    val left = rule?.let { it.every - (hours - it.from) }
    Fact("Wymiana ostrzy", left?.let { if (it > 0) "za $it godz. koszenia" else "pora wymienić" })
    TextButton({ editing = true }, contentPadding = PaddingValues(end = 12.dp), shape = MaterialTheme.shapes.small) { Text(if (rule == null) "Przypominaj o wymianie ostrzy" else "Zmień przypomnienie o ostrzach") }
    if (!editing) return
    var every by remember { mutableStateOf("${rule?.every ?: 100}") }
    /** They were changed now, so it is counted from now on. */
    var changed by remember { mutableStateOf(rule == null) }
    val number = every.toIntOrNull()?.takeIf { it in 1..2000 }
    fun keep(new: Blades?) = ui.notices.settle { old -> old.change(garden) { g -> g.copy(blades = if (new == null) g.blades - id else g.blades + (id to new)) } }
    val saving = Saving(number != null, deletion = if (rule != null) "Nie przypominaj" to { keep(null); editing = false } else null) {
        keep(Blades(number!!, if (changed) hours else rule?.from ?: hours))
        ui.wants(garden, NoticeKind.Blades)
        permission.ask()
        editing = false
    }
    EditSheet("Wymiana ostrzy", listOf(every, changed), { editing = false }, saving) {
        Text("Kosiarka kosiła dotąd $hours godz. Po ilu godzinach koszenia przypomnieć o nowych ostrzach?", color = Muted)
        OutlinedTextField(
            every, { every = it.filter(Char::isDigit).take(4) }, Modifier.fillMaxWidth(), label = { Text("Co ile godzin koszenia") }, singleLine = true, isError = number == null && LocalTried.current,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        if (rule != null) SwitchRow("Ostrza właśnie wymieniono", "Licznik zacznie od nowa", changed) { changed = it }
    }
}
