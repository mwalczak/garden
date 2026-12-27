package com.mwalczak.garden.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Help
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocalFlorist
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Yard
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.mwalczak.garden.BuildConfig
import com.mwalczak.garden.GardenApp
import com.mwalczak.garden.data.Documents
import com.mwalczak.garden.data.Garden
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.ofPlant
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.shownPhotos
import java.time.LocalDate
import kotlinx.coroutines.launch

@Composable
fun Root(app: GardenApp) {
    val user by app.session.user.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // A new person starts from the beginning.
    key(user?.id) {
        val nav = rememberSaveable(saver = Nav.Saver) {
            Nav(listOf(if (app.session.gardenId == null) Screen.Gardens else Screen.Home))
        }
        val ui = remember(nav) { Ui(app, nav, snackbar, scope) }
        CompositionLocalProvider(LocalUi provides ui) {
            Surface(color = Paper) {
                if (user == null) SignInScreen() else SignedIn()
            }
        }
    }
    NewsAfterUpdate(app.news)
}

@Composable
private fun SignedIn() {
    val ui = LocalUi.current
    val nav = ui.nav
    val app = ui.app
    val state by app.gardens.state.collectAsStateWithLifecycle()
    val pending by app.uploads.pending.collectAsStateWithLifecycle()
    val all = remember(state.snapshot, pending) { state.snapshot?.let { shownPhotos(it, pending) }.orEmpty() }
    val photos = remember(all) { all.filter { it.photo.ofPlant } }

    LaunchedEffect(Unit) {
        app.session.gardenId?.let { app.gardens.open(it) }
        app.sendPhotos()
    }
    state.snapshot?.garden?.let { garden ->
        val place = garden.location
        val lifecycle = LocalLifecycleOwner.current
        LaunchedEffect(garden.id, place, lifecycle) { if (place != null) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { app.weather.keepFresh(garden.id, place) } }
    }
    BackHandler(nav.stack.size > 1) { nav.back() }
    BackHandler(nav.stack.size == 1 && nav.current == Screen.Home && nav.tab != Tab.Start) { nav.tab = Tab.Start }

    val kept = rememberSaveableStateHolder()
    val screen = nav.current
    val snapshot = remember(state.snapshot, pending) { state.snapshot?.with(pending) }
    Scaffold(
        containerColor = Paper,
        // The screens leave room for the system's bars themselves.
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (!screen.alone && screen != Screen.Gardens && !nav.planAlone) TabBar()
        },
    ) { inside ->
        // The depth tells apart the same screen opened twice.
        Box(Modifier.padding(inside).consumeWindowInsets(inside)) {
            kept.SaveableStateProvider("${nav.stack.size} $screen") {
                when {
                    screen == Screen.Gardens -> GardensScreen()
                    screen == Screen.Home -> HomeScreen(snapshot, photos, all)
                    snapshot == null -> Loading()
                    else -> when (screen) {
                        is Screen.Page -> SubjectScreen(snapshot, photos, screen.subject, screen.gallery)
                        is Screen.Viewer -> ViewerScreen(snapshot, all, screen)
                        is Screen.Compare -> CompareScreen(snapshot, all, screen)
                        is Screen.Camera -> CameraScreen(snapshot, all, screen)
                        is Screen.Save -> SaveScreen(snapshot, all, screen)
                        is Screen.Occurrence -> OccurrenceScreen(snapshot, all, screen.id)
                        is Screen.History -> HistoryScreen(snapshot, all, screen.filter)
                        is Screen.Photos -> GardenPhotosScreen(snapshot, all, screen.section)
                        is Screen.Month -> MonthScreen(snapshot, screen.first)
                        is Screen.Import -> ImportScreen(snapshot, all, screen.subject)
                        Screen.Health -> HealthScreen(snapshot, all)
                        is Screen.ProductCard -> ProductScreen(snapshot, all, screen.id)
                        Screen.Journal -> JournalScreen(snapshot, all)
                        Screen.Shopping -> ShoppingScreen(snapshot)
                        Screen.Equipment -> EquipmentScreen(snapshot, all)
                        is Screen.EquipmentCard -> EquipmentCardScreen(snapshot, all, screen.id)
                        Screen.Search -> SearchScreen(snapshot, all)
                        is Screen.SectionCard -> SectionCardScreen(snapshot, all, screen.id)
                        Screen.Tags -> TagsScreen(snapshot)
                        Screen.Copy -> GardenCopyScreen(snapshot.garden)
                        Screen.Trash -> TrashScreen(snapshot)
                        Screen.ToIdentify -> ToIdentifyScreen(snapshot, all)
                        Screen.PlanHistory -> PlanHistoryScreen(snapshot)
                        is Screen.ComparePlans -> ComparePlansScreen(snapshot, screen.version)
                        is Screen.Seasons -> SeasonsScreen(snapshot, screen)
                        is Screen.BedHistory -> BedScreen(snapshot, screen.id)
                        Screen.Sightings -> SightingsScreen(snapshot)
                        is Screen.SightingForm -> SightingFormScreen(snapshot, screen)
                        Screen.Home, Screen.Gardens -> Unit
                    }
                }
            }
        }
    }
    if (snapshot != null) ui.form?.let { key(it) { HealthSheet(snapshot, it) } }
    if (snapshot != null) ui.event?.let { key(it.id) { EventSheet(snapshot, it) { ui.event = null } } }
    ui.shopping?.let { key(it.id) { ShoppingSheet(it) { ui.shopping = null } } }
    ui.yearlyDate?.let { key(it.id) { YearlyDateSheet(it) { ui.yearlyDate = null } } }
    if (snapshot != null) ui.bed?.let { key(it.id) { BedSheet(snapshot, it) { ui.bed = null } } }
    if (snapshot != null) ui.crop?.let { key(it.id) { CropSheet(snapshot, it) { ui.crop = null } } }
    if (snapshot != null) ui.note?.let { key(it.id) { NoteSheet(snapshot, it) { ui.note = null } } }
}

/** The five main places of the app. From a screen opened over them, a touch leads back to them. */
@Composable
private fun TabBar() {
    val nav = LocalUi.current.nav
    NavigationBar(containerColor = Card) {
        for (tab in Tab.entries) {
            val here = nav.tab == tab
            NavigationBarItem(
                selected = here,
                onClick = { nav.home(tab) },
                label = { Text(tab.label, maxLines = shortText, overflow = TextOverflow.Ellipsis) },
                icon = {
                    Icon(
                        when (tab) {
                            Tab.Start -> if (here) Icons.Rounded.Home else Icons.Outlined.Home
                            Tab.Plan -> if (here) Icons.Rounded.Map else Icons.Outlined.Map
                            Tab.Plants -> if (here) Icons.Rounded.LocalFlorist else Icons.Outlined.LocalFlorist
                            Tab.Gallery -> if (here) Icons.Rounded.PhotoLibrary else Icons.Outlined.PhotoLibrary
                            Tab.More -> Icons.Rounded.MoreHoriz
                        },
                        null,
                    )
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(snapshot: Snapshot?, photos: List<ShownPhoto>, all: List<ShownPhoto>) {
    val ui = LocalUi.current
    val nav = ui.nav
    val state by ui.app.gardens.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val kept = rememberSaveableStateHolder()
    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = {
            if (!nav.planAlone) Column {
                TopAppBar(
                    title = {
                        TextButton({ nav.open(Screen.Gardens) }) {
                            Text(
                                snapshot?.garden?.name ?: "Ogród", style = MaterialTheme.typography.titleLarge, color = Ink,
                                maxLines = shortText, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(Icons.Rounded.ArrowDropDown, "Zmień ogród", tint = Ink)
                        }
                    },
                    actions = {
                        FilledIconButton({ if (snapshot != null) nav.open(Screen.Search) }) { Icon(Icons.Rounded.Search, "Szukaj w ogrodzie") }
                        FilledIconButton({ if (snapshot != null) nav.open(Screen.Journal) }) { Icon(Icons.Rounded.AutoStories, "Dziennik ogrodu") }
                        // Here it covers nothing.
                        FilledIconButton({ if (snapshot != null) nav.open(Screen.Camera(null)) }, Modifier.padding(end = 8.dp)) { Icon(Icons.Rounded.PhotoCamera, "Zrób zdjęcie rośliny") }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper),
                )
                UpdateBanner()
                Waiting()
                if (state.problem != null) {
                    Notice(if (snapshot == null) state.problem!! else "Bez połączenia. Widzisz ogród z ostatniej wizyty.") {
                        TextButton({ scope.launch { ui.app.gardens.refresh() } }) { Text("Odśwież") }
                    }
                }
            }
        },
    ) { inside ->
        val modifier = Modifier.padding(inside).consumeWindowInsets(inside)
        // Each tab is found as it was left, also scrolled as far.
        kept.SaveableStateProvider("${state.id} ${nav.tab}") {
            when {
                nav.tab == Tab.More -> MoreTab(snapshot?.garden, modifier)
                snapshot == null -> if (state.loading) Loading(modifier) else Empty("Nie udało się wczytać ogrodu.", modifier)
                // The plan is moved with a finger, so pulling must not refresh it.
                nav.tab == Tab.Plan -> PlanTab(snapshot, photos, all, modifier)
                nav.tab == Tab.Gallery -> GalleryTab(snapshot, all, modifier)
                else -> PullToRefreshBox(state.loading, { scope.launch { ui.app.gardens.refresh() } }, modifier.fillMaxSize()) {
                    if (nav.tab == Tab.Start) TodayTab(snapshot, photos) else PlantsTab(snapshot, photos)
                }
            }
        }
    }
}

/** The screen is made anew in its other size, and opens where it was. */
private fun turnOutdoor(ui: Ui, activity: Activity?) {
    ui.app.session.outdoor = !outdoor
    activity?.recreate()
}

@Composable
private fun Notice(text: String, action: @Composable () -> Unit = {}) = Surface(color = GreenSoft) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        action()
    }
}

@Composable
fun UpdateBanner() {
    val ui = LocalUi.current
    val state by ui.app.updater.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    if (!state.available) return
    Column {
        Notice(state.message ?: if (state.progress != null) "Pobieram nową wersję…" else "Jest nowa wersja aplikacji.") {
            if (state.progress == null) Button({ activity?.let(ui.app.updater::install) }) { Text("Aktualizuj") }
        }
        state.progress?.let { LinearProgressIndicator({ it }, Modifier.fillMaxWidth()) }
    }
}

/** Photos not sent yet. */
@Composable
private fun Waiting() {
    val ui = LocalUi.current
    val pending by ui.app.uploads.pending.collectAsStateWithLifecycle()
    val refused = pending.filter { it.problem != null }
    when {
        refused.isNotEmpty() -> Notice("Nie wysłano: ${photoCount(refused.size)}. ${refused[0].problem}") {
            Column {
                TextButton({ refused.forEach { ui.app.uploads.retry(it.id) }; ui.app.sendPhotos() }) { Text("Ponów") }
                TextButton({ refused.forEach { ui.app.uploads.discard(it.id) } }) { Text("Usuń") }
            }
        }
        pending.isNotEmpty() -> Notice("Do wysłania: ${photoCount(pending.size)}. Wyślą się same, gdy będzie zasięg.")
    }
}

/** The rest of the app; without the garden only what doesn't need it. */
@Composable
private fun MoreTab(garden: Garden?, modifier: Modifier) {
    val ui = LocalUi.current
    val context = LocalContext.current
    val activity = LocalActivity.current
    var leaving by remember { mutableStateOf(false) }
    var news by remember { mutableStateOf(false) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (garden != null) {
            item { MoreItem(Icons.Rounded.CalendarMonth, "Kalendarz", "Prace, zdarzenia i zdjęcia miesiąc po miesiącu") { ui.nav.open(Screen.Month(LocalDate.now().withDayOfMonth(1))) } }
            item { MoreItem(Icons.AutoMirrored.Rounded.Help, "Do identyfikacji", "Rośliny, których jeszcze nie rozpoznano") { ui.nav.open(Screen.ToIdentify) } }
            item { MoreItem(Icons.Rounded.History, "Historia planu", "Porównaj ogród w dwóch latach") { ui.nav.open(Screen.PlanHistory) } }
            item { MoreItem(Icons.Rounded.HealthAndSafety, "Zdrowie", "Choroby, szkodniki, środki i zabiegi") { ui.nav.open(Screen.Health) } }
            item { MoreItem(Icons.Rounded.ShoppingCart, "Lista zakupów", "Rośliny, środki i akcesoria do kupienia") { ui.nav.open(Screen.Shopping) } }
            item { MoreItem(Icons.Rounded.Handyman, "Sprzęt i narzędzia", "Gwarancje, dokumenty, serwis i naprawy") { ui.nav.open(Screen.Equipment) } }
            item { MoreItem(Icons.Rounded.Eco, "Sezony", "Podsumowanie roku, pierwsze oznaki, wnioski i płodozmian") { ui.nav.open(Screen.Seasons()) } }
            item { MoreItem(Icons.Rounded.Pets, "Mieszkańcy i goście", "Zwierzęta widziane w ogrodzie") { ui.nav.open(Screen.Sightings) } }
            item { MoreItem(Icons.Rounded.AddPhotoAlternate, "Importuj zdjęcia z telefonu") { ui.nav.open(Screen.Import(null)) } }
            item { MoreItem(Icons.AutoMirrored.Rounded.Label, "Tagi", "Własne oznaczenia roślin, zdjęć i wpisów") { ui.nav.open(Screen.Tags) } }
            item { MoreItem(Icons.Rounded.Delete, "Kosz", "Przywróć usunięte rośliny i zdjęcia") { ui.nav.open(Screen.Trash) } }
        }
        item { Section("Ustawienia", Modifier.padding(horizontal = 16.dp)) }
        ui.app.session.gardenId?.let { id ->
            item { MoreItem(Icons.Rounded.Settings, "Ustawienia ogrodu", "Części ogrodu, lista roślin i położenie, w przeglądarce") { browse(context, "${BuildConfig.WEB_URL}/ogrod/$id/ustawienia") } }
        }
        if (garden?.role == "owner") item { MoreItem(Icons.Rounded.SaveAlt, "Kopia ogrodu", "Dane i zdjęcia w pliku na telefonie") { ui.nav.open(Screen.Copy) } }
        item {
            MoreItem(Icons.Rounded.WbSunny, "Tryb ogrodowy: ${if (outdoor) "włączony" else "wyłączony"}", "Większy kontrast i większe przyciski w pełnym słońcu") { turnOutdoor(ui, activity) }
        }
        item { MoreItem(Icons.Rounded.Yard, "Moje ogrody") { ui.nav.open(Screen.Gardens) } }
        item { MoreItem(Icons.Rounded.Language, "Otwórz w przeglądarce") { browse(context, BuildConfig.WEB_URL) } }
        item { MoreItem(Icons.Rounded.Lightbulb, "Zgłoś błąd lub pomysł") { browse(context, "${BuildConfig.WEB_URL}/zglos?platform=android") } }
        item { MoreItem(Icons.Rounded.NewReleases, "Co nowego", "Wersja ${BuildConfig.VERSION_NAME}") { news = true } }
        item { MoreItem(Icons.AutoMirrored.Rounded.Logout, "Wyloguj") { leaving = true } }
    }
    if (news) NewsDialog(ui.app.news.entries) { news = false }
    if (leaving) {
        val waiting = ui.app.uploads.pending.value.size
        Confirm(
            "Wylogować?",
            if (waiting > 0) "Niewysłane zdjęcia (${photoCount(waiting)}) zostaną usunięte z telefonu." else "Zdjęcia i ogród zostają na serwerze.",
            "Wyloguj", { leaving = false },
        ) {
            ui.act {
                ui.app.photoImport.clear()
                ui.app.uploads.discardAll()
                ui.app.gardens.forgetAll()
                ui.app.weather.forget()
                ui.app.copy.stop()
                Documents.forget(context)
                coil3.SingletonImageLoader.get(context).run { memoryCache?.clear(); diskCache?.clear() }
                forgetGoogle(context)
                ui.app.api.signOut()
            }
        }
    }
}

@Composable
private fun MoreItem(icon: ImageVector, title: String, about: String? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(16.dp, 8.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Icon(icon, null, tint = Green)
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (about != null) Text(about, color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Opens a page in the browser, where the user may be signed in already. */
fun browse(context: Context, url: String) {
    try {
        CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, url.toUri())
    } catch (_: ActivityNotFoundException) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
    }
}
