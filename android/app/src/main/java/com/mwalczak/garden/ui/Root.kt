package com.mwalczak.garden.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.LocalFlorist
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mwalczak.garden.BuildConfig
import com.mwalczak.garden.GardenApp
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.ofPlant
import com.mwalczak.garden.data.photoCount
import com.mwalczak.garden.data.shownPhotos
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
    BackHandler(nav.stack.size > 1) { nav.back() }
    BackHandler(nav.stack.size == 1 && nav.current == Screen.Home && nav.tab != Tab.Today) { nav.tab = Tab.Today }

    val kept = rememberSaveableStateHolder()
    val screen = nav.current
    val snapshot = remember(state.snapshot, pending) { state.snapshot?.with(pending) }
    // The depth tells apart the same screen opened twice.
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
                is Screen.Seasons -> SeasonsScreen(snapshot, screen)
                is Screen.BedHistory -> BedScreen(snapshot, screen.id)
                Screen.Sightings -> SightingsScreen(snapshot)
                is Screen.SightingForm -> SightingFormScreen(snapshot, screen)
                Screen.Home, Screen.Gardens -> Unit
            }
        }
    }
    if (snapshot != null) ui.form?.let { key(it) { HealthSheet(snapshot, all, it) } }
    if (snapshot != null) ui.event?.let { key(it.id) { EventSheet(snapshot, it) { ui.event = null } } }
    ui.yearlyDate?.let { key(it.id) { YearlyDateSheet(it) { ui.yearlyDate = null } } }
    if (snapshot != null) ui.bed?.let { key(it.id) { BedSheet(snapshot, it) { ui.bed = null } } }
    if (snapshot != null) ui.crop?.let { key(it.id) { CropSheet(snapshot, it) { ui.crop = null } } }
    if (snapshot != null) ui.note?.let { key(it.id) { NoteSheet(snapshot, it) { ui.note = null } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(snapshot: Snapshot?, photos: List<ShownPhoto>, all: List<ShownPhoto>) {
    val ui = LocalUi.current
    val nav = ui.nav
    val state by ui.app.gardens.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(ui.snackbar) },
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        TextButton({ nav.open(Screen.Gardens) }) {
                            Text(
                                snapshot?.garden?.name ?: "Ogród", style = MaterialTheme.typography.titleLarge, color = Ink,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(Icons.Rounded.ArrowDropDown, "Zmień ogród", tint = Ink)
                        }
                    },
                    actions = {
                        // The garden's name gives way to it on a narrow screen.
                        FilledTonalButton({ nav.open(Screen.Photos()) }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Galeria", maxLines = 1) }
                        MainMenu()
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
        bottomBar = {
            NavigationBar(containerColor = Card) {
                for (tab in Tab.entries) {
                    NavigationBarItem(
                        selected = nav.tab == tab,
                        onClick = { nav.tab = tab },
                        label = { Text(tab.label) },
                        icon = {
                            Icon(
                                when (tab) {
                                    Tab.Today -> Icons.Outlined.Checklist
                                    Tab.Plants -> Icons.Outlined.LocalFlorist
                                    Tab.Plan -> Icons.Outlined.Map
                                    Tab.Health -> Icons.Outlined.HealthAndSafety
                                },
                                null,
                            )
                        },
                    )
                }
                Box(Modifier.weight(1f).align(Alignment.CenterVertically), Alignment.Center) {
                    FloatingActionButton(
                        { if (snapshot != null) nav.open(Screen.Camera(null)) },
                        containerColor = Green, contentColor = Card,
                    ) { Icon(Icons.Rounded.PhotoCamera, "Zrób zdjęcie rośliny") }
                }
            }
        },
    ) { inside ->
        val modifier = Modifier.padding(inside).consumeWindowInsets(inside)
        when {
            snapshot == null -> if (state.loading) Loading(modifier) else Empty("Nie udało się wczytać ogrodu.", modifier)
            // The plan is moved with a finger, so pulling must not refresh it.
            nav.tab == Tab.Plan -> PlanTab(snapshot, photos, all, modifier)
            else -> PullToRefreshBox(state.loading, { scope.launch { ui.app.gardens.refresh() } }, modifier.fillMaxSize()) {
                when (nav.tab) {
                    Tab.Today -> TodayTab(snapshot, photos)
                    Tab.Health -> HealthTab(snapshot, all)
                    else -> PlantsTab(snapshot, photos)
                }
            }
        }
    }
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

@Composable
private fun MainMenu() {
    val ui = LocalUi.current
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var news by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(Icons.Rounded.MoreVert, "Menu") }
        DropdownMenu(open, { open = false }, containerColor = Card) {
            fun item(action: () -> Unit) = { open = false; action() }
            DropdownMenuItem({ Text("Importuj zdjęcia z telefonu") }, item { ui.nav.open(Screen.Import(null)) })
            DropdownMenuItem({ Text("Sezony") }, item { ui.nav.open(Screen.Seasons()) })
            DropdownMenuItem({ Text("Mieszkańcy i goście") }, item { ui.nav.open(Screen.Sightings) })
            DropdownMenuItem({ Text("Moje ogrody") }, item { ui.nav.open(Screen.Gardens) })
            DropdownMenuItem({ Text("Otwórz w przeglądarce") }, item { browse(context, BuildConfig.WEB_URL) })
            DropdownMenuItem({ Text("Zgłoś błąd lub pomysł") }, item { browse(context, "${BuildConfig.WEB_URL}/zglos?platform=android") })
            DropdownMenuItem({ Text("Co nowego") }, item { news = true })
            DropdownMenuItem({ Text("Wyloguj") }, item { leaving = true })
            HorizontalDivider()
            Text(
                "Wersja ${BuildConfig.VERSION_NAME}", Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                color = Muted, style = MaterialTheme.typography.bodySmall,
            )
        }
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
                coil3.SingletonImageLoader.get(context).run { memoryCache?.clear(); diskCache?.clear() }
                forgetGoogle(context)
                ui.app.api.signOut()
            }
        }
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
