package com.mwalczak.garden.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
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
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.Grass
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.Healing
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Yard
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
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
import com.mwalczak.garden.data.HistoryFilter
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.ofPlant
import com.mwalczak.garden.data.shownPhotos
import com.mwalczak.garden.data.withAll
import com.mwalczak.garden.data.withIcons
import com.mwalczak.garden.data.withoutReminders
import com.mwalczak.garden.data.withoutSky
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
        app.sendWaiting()
    }
    state.snapshot?.garden?.let { garden ->
        val place = garden.location
        val lifecycle = LocalLifecycleOwner.current
        LaunchedEffect(garden.id, place, lifecycle) { if (place != null) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { app.weather.keepFresh(garden.id, place) } }
    }
    val shared by app.shared.collectAsStateWithLifecycle()
    val garden = state.snapshot?.garden?.id
    LaunchedEffect(shared, garden) {
        if (shared.isEmpty()) return@LaunchedEffect
        if (garden == null) {
            if (app.session.gardenId == null) ui.say("Wybierz ogród, do którego trafią zdjęcia.")
            return@LaunchedEffect
        }
        // Those being looked through already stay with them.
        app.photoImport.add(garden, shared)
        app.shared.value = emptyList()
        val open = nav.current
        if (open is Screen.Import) nav.replace(open.copy(shared = true)) else nav.open(Screen.Import(null, shared = true))
    }
    BackHandler(nav.stack.size > 1) { nav.back() }
    BackHandler(nav.stack.size == 1 && nav.current == Screen.Home && nav.tab != Tab.Start) { nav.tab = Tab.Start }

    val kept = rememberSaveableStateHolder()
    val screen = nav.current
    val changes by app.gardens.changes.waiting.collectAsStateWithLifecycle()
    val icons by app.icons.onPhone.collectAsStateWithLifecycle()
    val snapshot = remember(state.snapshot, pending, changes, icons) { state.snapshot?.with(pending)?.withAll(changes)?.withoutReminders()?.withoutSky()?.withIcons(app.icons, icons) }
    Scaffold(
        containerColor = Paper,
        // The screens leave room for the system's bars themselves.
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (!screen.alone && screen != Screen.Gardens && !nav.planAlone) TabBar()
        },
    ) { inside ->
        // Above the keyboard, so that the last row of what is searched can be reached. The depth tells apart the same screen opened twice.
        Box(Modifier.padding(inside).consumeWindowInsets(inside).imePadding()) {
            kept.SaveableStateProvider("${nav.stack.size} $screen") {
                when {
                    screen == Screen.Gardens -> GardensScreen()
                    screen == Screen.Home -> HomeScreen(snapshot, photos, all)
                    snapshot == null -> Loading()
                    else -> when (screen) {
                        is Screen.Page -> SubjectScreen(snapshot, photos, screen.subject, screen.gallery)
                        is Screen.Viewer -> ViewerScreen(snapshot, all, screen)
                        is Screen.Growth -> GrowthScreen(snapshot, all, screen.plant)
                        is Screen.Compare -> CompareScreen(snapshot, all, screen)
                        is Screen.Camera -> CameraScreen(snapshot, all, screen)
                        is Screen.Save -> SaveScreen(snapshot, all, screen)
                        is Screen.Occurrence -> OccurrenceScreen(snapshot, all, screen.id)
                        is Screen.History -> HistoryScreen(snapshot, all, screen.filter)
                        is Screen.Photos -> GardenPhotosScreen(snapshot, all, screen.section)
                        is Screen.PhotosFor -> PhotosOfEquipmentScreen(snapshot, all, screen.equipmentId)
                        is Screen.Month -> MonthScreen(snapshot, screen.first)
                        is Screen.Import -> ImportScreen(snapshot, all, screen.subject, screen.shared)
                        is Screen.Health -> HealthScreen(snapshot, all, screen.part)
                        is Screen.ProductCard -> ProductScreen(snapshot, all, screen.id)
                        Screen.Journal -> JournalScreen(snapshot, all)
                        Screen.Shopping -> ShoppingScreen(snapshot)
                        Screen.Costs -> CostsScreen(snapshot)
                        Screen.Seeds -> SeedsScreen(snapshot, all)
                        Screen.Harvests -> HarvestsScreen(snapshot, all)
                        Screen.Equipment -> EquipmentScreen(snapshot, all)
                        is Screen.EquipmentCard -> EquipmentCardScreen(snapshot, all, screen.id)
                        Screen.Irrigation -> IrrigationScreen(snapshot)
                        Screen.Notices -> NoticesScreen()
                        Screen.NoticeSettings -> NoticeSettingsScreen(snapshot)
                        Screen.Reminders -> RemindersScreen(snapshot)
                        Screen.Search -> SearchScreen(snapshot, all)
                        is Screen.SectionCard -> SectionCardScreen(snapshot, all, screen.id)
                        Screen.Sections -> SectionsScreen(snapshot)
                        Screen.Papers -> PapersScreen(snapshot)
                        Screen.Tags -> TagsScreen(snapshot)
                        Screen.Waiting -> WaitingScreen(snapshot)
                        Screen.Copy -> GardenCopyScreen(snapshot.garden)
                        Screen.Trash -> TrashScreen(snapshot)
                        Screen.Sorting -> SortingScreen(snapshot, all)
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
    OpenTouched()
    if (ui.updating) UpdateSheet { ui.updating = false }
    if (snapshot != null) ui.form?.let { key(it) { HealthSheet(snapshot, it) } }
    if (snapshot != null) ui.event?.let { key(it.id) { EventSheet(snapshot, it) { ui.event = null } } }
    ui.shopping?.let { key(it.id) { ShoppingSheet(it) { ui.shopping = null } } }
    ui.yearlyDate?.let { key(it.id) { YearlyDateSheet(it) { ui.yearlyDate = null } } }
    snapshot?.species?.get(ui.correcting)?.let { key(it.id) { EditSpeciesSheet(snapshot, it) { ui.correcting = null } } }
    if (snapshot != null) ui.bed?.let { key(it.id) { BedSheet(snapshot, it) { ui.bed = null } } }
    if (snapshot != null) ui.crop?.let { key(it.id) { CropSheet(snapshot, it) { ui.crop = null } } }
    if (snapshot != null) ui.note?.let { key(it.id) { NoteSheet(snapshot, it) { ui.note = null } } }
}

/**
 * The garden's name, in one line wherever it can be, and what can be done from every tab. Where the name needs the room, the
 * buttons stand closer and are smaller, though not the place to touch; a name still too long takes two lines.
 */
@Composable
private fun HomeBar(snapshot: Snapshot?) {
    val nav = LocalUi.current.nav
    val name = snapshot?.garden?.name ?: "Ogród"
    val style = MaterialTheme.typography.titleLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val wide = LocalMinimumInteractiveComponentSize.current
    BoxWithConstraints(Modifier.fillMaxWidth().background(Paper).windowInsetsPadding(TopAppBarDefaults.windowInsets)) {
        val forBoth = maxWidth - 16.dp - ARROW - 8.dp
        val line = remember(name, style, density) { with(density) { measurer.measure(name, style, maxLines = 1, softWrap = false).size.width.toDp() } }
        val button = ((forBoth - line) / BUTTONS).coerceIn(40.dp, wide)
        // As wide as its longer line, so that the arrow is next to it.
        val width = remember(name, style, density, forBoth, button) {
            with(density) {
                val lines = measurer.measure(name, style, overflow = TextOverflow.Ellipsis, maxLines = 2, constraints = Constraints(maxWidth = (forBoth - button * BUTTONS).roundToPx()))
                (0 until lines.lineCount).maxOf { lines.getLineRight(it) }.toDp() + 1.dp
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Row(
                    Modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { nav.open(Screen.Gardens) }.heightIn(min = wide).padding(start = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(name, Modifier.widthIn(max = width), color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis, style = style)
                    Icon(Icons.Rounded.ArrowDropDown, "Zmień ogród", Modifier.size(ARROW), tint = Ink)
                }
            }
            // Each has its own `button` of room; a finger beside the circle counts too.
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                val circle = Modifier.width(button).wrapContentWidth().size(if (button < 46.dp) 36.dp else 40.dp)
                // Only the main one is filled.
                val beside = IconButtonDefaults.outlinedIconButtonColors(containerColor = Card, contentColor = Green)
                val plan = nav.tab == Tab.Plan && snapshot?.garden?.areas?.isNotEmpty() == true
                // The plan has its own, which leads here too.
                if (!plan) OutlinedIconButton({ if (snapshot != null) nav.open(Screen.Search) }, circle, colors = beside) { Icon(Icons.Rounded.Search, "Szukaj w ogrodzie") }
                OutlinedIconButton({ if (snapshot != null) nav.open(Screen.Journal) }, circle, colors = beside) { Icon(Icons.Rounded.AutoStories, "Dziennik ogrodu") }
                Bell(circle, beside)
                // Here it covers nothing.
                FilledIconButton({ if (snapshot != null) nav.open(Screen.Camera(null)) }, circle) { Icon(Icons.Rounded.PhotoCamera, "Zrób zdjęcie rośliny") }
            }
        }
    }
}

private val ARROW = 20.dp
/** So many stand beside the name. */
private const val BUTTONS = 4

/** Bars at the top and bottom can't grow, so their labels grow only a little with the letters of the phone. */
@Composable
private fun LimitedLetters(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.15f)), content = content)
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
                label = { LimitedLetters { Text(tab.label, maxLines = 1, softWrap = false) } },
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
        // The plan has its own, above the panel at its bottom.
        snackbarHost = { if (nav.tab != Tab.Plan || snapshot == null) SnackbarHost(ui.snackbar) },
        topBar = {
            if (!nav.planAlone) Column {
                HomeBar(snapshot)
                UpdateBanner()
                ConnectionNotice(snapshot != null)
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
fun Notice(text: String, action: @Composable () -> Unit = {}) = Surface(color = GreenSoft) {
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

/** The rest of the app; without the garden only what doesn't need it. */
@Composable
private fun MoreTab(garden: Garden?, modifier: Modifier) {
    val ui = LocalUi.current
    val context = LocalContext.current
    val activity = LocalActivity.current
    var leaving by remember { mutableStateOf(false) }
    var news by remember { mutableStateOf(false) }
    var arranging by remember { mutableStateOf(false) }
    if (arranging) StartSheet { arranging = false }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { TabTitle("Więcej", Modifier.padding(horizontal = 16.dp)) }
        fun part(title: String, first: Boolean = false) = item(title) { Section(title, Modifier.padding(horizontal = 16.dp), first = first) }
        fun open(icon: ImageVector, title: String, about: String, screen: Screen) = item(title) { MoreItem(icon, title, about) { ui.nav.open(screen) } }
        if (garden != null) {
            part("Mój ogród", first = true)
            open(Icons.Rounded.Dashboard, "Strefy", "Co w nich rośnie i ich zdjęcia", Screen.Sections)
            open(Icons.Rounded.Grass, "Grządki i skrzynie", "Uprawy w kolejnych latach, czyli płodozmian", Screen.Seasons(SeasonsPart.Crops))
            open(Icons.Rounded.Spa, "Bank nasion", "Jakie masz nasiona, ile i do kiedy", Screen.Seeds)
            open(Icons.Rounded.ShoppingBasket, "Zbiory i smaki", "Co zebrano, jak smakowało i czy sadzić znowu", Screen.Harvests)
            open(Icons.Rounded.History, "Historia planu", "Porównaj ogród w dwóch latach", Screen.PlanHistory)
            open(Icons.AutoMirrored.Rounded.Help, "Do identyfikacji", "Rośliny, których jeszcze nie rozpoznano", Screen.ToIdentify)
            part("Pielęgnacja")
            open(Icons.Rounded.HealthAndSafety, "Zdrowie", "Choroby, szkodniki i kontrole", Screen.Health())
            open(Icons.Rounded.Science, "Preparaty", "Środki i domowe przepisy: ile zostało i do kiedy są ważne", Screen.Health(PRODUCTS))
            open(Icons.Rounded.Healing, "Zabiegi", "Co i kiedy zastosowano", Screen.History(HistoryFilter(treated = true)))
            open(Icons.Rounded.WaterDrop, "Nawadnianie", "Stan sterownika Rain Bird w domowym Wi-Fi", Screen.Irrigation)
            part("Organizacja")
            open(Icons.Rounded.CalendarMonth, "Kalendarz", "Prace, zdarzenia i zdjęcia miesiąc po miesiącu", Screen.Month(LocalDate.now().withDayOfMonth(1)))
            open(Icons.Rounded.Alarm, "Moje przypomnienia", "Własne, jednorazowe i powtarzane", Screen.Reminders)
            open(Icons.Rounded.ShoppingCart, "Lista zakupów", "Rośliny, środki i akcesoria do kupienia", Screen.Shopping)
            open(Icons.Rounded.Payments, "Koszty ogrodu", "Drobne zakupy i sumy miesiąca i roku", Screen.Costs)
            open(Icons.Rounded.Handyman, "Sprzęt i narzędzia", "Gwarancje, serwis i naprawy", Screen.Equipment)
            open(Icons.Rounded.Description, "Dokumenty", "Paragony, gwarancje i instrukcje sprzętu", Screen.Papers)
            open(Icons.AutoMirrored.Rounded.Label, "Tagi", "Własne oznaczenia roślin, zdjęć i wpisów", Screen.Tags)
            part("Obserwacje")
            open(Icons.Rounded.AutoStories, "Dziennik ogrodu", "Co się działo, dzień po dniu", Screen.Journal)
            open(Icons.Rounded.Eco, "Sezony", "Podsumowanie roku, pierwsze oznaki i wnioski", Screen.Seasons())
            open(Icons.Rounded.Pets, "Mieszkańcy i goście", "Zwierzęta widziane w ogrodzie", Screen.Sightings)
            open(Icons.Rounded.AddPhotoAlternate, "Importuj zdjęcia z telefonu", "Dawne zdjęcia trafią do swoich dni", Screen.Import(null))
        }
        part("Ustawienia")
        if (garden != null) open(Icons.Rounded.Notifications, "Powiadomienia", "Co, kiedy i o której godzinie", Screen.NoticeSettings)
        if (garden != null) item { MoreItem(Icons.Rounded.DashboardCustomize, "Widok Start", "Sekcje pierwszego ekranu i ich kolejność") { arranging = true } }
        item {
            MoreItem(Icons.Rounded.WbSunny, "Tryb ogrodowy: ${if (outdoor) "włączony" else "wyłączony"}", "Większy kontrast i większe przyciski w pełnym słońcu") { turnOutdoor(ui, activity) }
        }
        ui.app.session.gardenId?.let { id ->
            item { MoreItem(Icons.Rounded.Settings, "Ustawienia ogrodu", "Części ogrodu, lista roślin i położenie, w przeglądarce") { browse(context, "${BuildConfig.WEB_URL}/ogrod/$id/ustawienia") } }
        }
        if (garden?.role == "owner") item { MoreItem(Icons.Rounded.SaveAlt, "Kopia ogrodu", "Dane i zdjęcia w pliku na telefonie") { ui.nav.open(Screen.Copy) } }
        if (garden != null) open(Icons.Rounded.Delete, "Kosz", "Przywróć usunięte rośliny i zdjęcia", Screen.Trash)
        item { MoreItem(Icons.Rounded.Yard, "Moje ogrody") { ui.nav.open(Screen.Gardens) } }
        item { MoreItem(Icons.Rounded.Language, "Otwórz w przeglądarce") { browse(context, BuildConfig.WEB_URL) } }
        item { MoreItem(Icons.Rounded.Lightbulb, "Zgłoś błąd lub pomysł") { browse(context, "${BuildConfig.WEB_URL}/zglos?platform=android") } }
        item { MoreItem(Icons.Rounded.NewReleases, "Co nowego", "Wersja ${BuildConfig.VERSION_NAME}") { news = true } }
        item { MoreItem(Icons.AutoMirrored.Rounded.Logout, "Wyloguj") { leaving = true } }
    }
    if (news) NewsDialog(ui.app.news.entries) { news = false }
    if (leaving) {
        val waiting = ui.app.uploads.pending.value.size + ui.app.gardens.changes.waiting.value.size
        Confirm(
            "Wylogować?",
            if (waiting > 0) "Niewysłane zmiany i zdjęcia ($waiting) zostaną usunięte z telefonu." else "Zdjęcia i ogród zostają na serwerze.",
            "Wyloguj", { leaving = false }, lost = waiting > 0,
        ) {
            ui.act {
                ui.app.photoImport.clear()
                ui.app.uploads.discardAll()
                ui.app.gardens.changes.discardAll()
                ui.app.gardens.forgetAll()
                ui.app.icons.forgetAll()
                ui.app.home.forgetAll()
                ui.app.notifier.signedOut()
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
