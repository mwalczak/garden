package com.mwalczak.garden.ui

import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.mwalczak.garden.GardenApp
import com.mwalczak.garden.data.About
import com.mwalczak.garden.data.ApiException
import com.mwalczak.garden.data.Bed
import com.mwalczak.garden.data.Crop
import com.mwalczak.garden.data.Day
import com.mwalczak.garden.data.Draft
import com.mwalczak.garden.data.GardenEvent
import com.mwalczak.garden.data.HistoryFilter
import com.mwalczak.garden.data.PhotoFilter
import com.mwalczak.garden.data.SeasonNote
import com.mwalczak.garden.data.ShoppingItem
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.YearlyDate
import com.mwalczak.garden.data.json
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

@Serializable
sealed interface Screen {
    /** What the tabs of the bottom bar show. */
    @Serializable data object Home : Screen
    @Serializable data object Gardens : Screen
    /** A plant or a species, with its photos through the years. */
    @Serializable data class Page(val subject: Subject, val gallery: Boolean = false) : Screen
    /** The photos of a plant, or those about something in its health; `Compare` shows two of them. */
    @Serializable data class Viewer(val subject: Subject, val photoId: String, val about: About? = null, /** Among the photos of the garden that fit it. */ val filter: PhotoFilter? = null, /** The ids of those to go through, when not all of the subject's. */ val only: List<String>? = null) : Screen
    @Serializable data class Compare(val subject: Subject, val about: About? = null, /** These two; without a subject and `about`, of all photos of the garden. */ val chosen: List<String>? = null) : Screen
    /** One plant from the day it was planted, photo by photo. */
    @Serializable data class Growth(val plant: String) : Screen
    /** Without a subject, the plant is chosen after taking the photo. With `forForm`, the photo goes back to the form of an animal or of a document. */
    @Serializable data class Camera(val subject: Subject?, val about: About? = null, val forForm: Boolean = false, /** The photo's description, to begin with. */ val note: String = "") : Screen
    @Serializable data class Save(val drafts: List<Draft>, val subject: Subject?, val about: About? = null, val note: String = "") : Screen
    /** The photos of a section by year and month; the gallery of the whole garden is a tab. */
    @Serializable data class Photos(val section: String) : Screen
    /** The photos of the garden, to choose those that show a tool. */
    @Serializable data class PhotosFor(val equipmentId: String) : Screen
    /** The calendar at the month that begins on `first`. */
    @Serializable data class Month(val first: Day) : Screen
    /** Many photos from the phone at once, at first of the given plant. When `shared` by another app, it goes back there. */
    @Serializable data class Import(val subject: Subject?, val shared: Boolean = false) : Screen
    /** One occurrence of a pest or disease. */
    @Serializable data class Occurrence(val id: String) : Screen
    /** The history of a plant, a problem or a product. */
    @Serializable data class History(val filter: HistoryFilter) : Screen
    /** Pests, diseases and what there is to use against them. */
    @Serializable data class Health(/** 0 for the history, 1 for the products, 2 for the list of problems. */ val part: Int = 0) : Screen
    /** Something for plants the user has or had: its label or recipe, how much is left, and what it was used on. */
    @Serializable data class ProductCard(val id: String) : Screen
    /** What was done, seen and photographed in the garden, day by day. */
    @Serializable data object Journal : Screen
    /** The whole garden searched from one field. */
    @Serializable data object Search : Screen
    /** What grows in a section, and its photos. */
    @Serializable data class SectionCard(val id: String) : Screen
    /** All sections of the garden. */
    @Serializable data object Sections : Screen
    /** The papers of all tools and machines. */
    @Serializable data object Papers : Screen
    /** The garden's own tags. */
    @Serializable data object Tags : Screen
    @Serializable data object Copy : Screen
    @Serializable data object Waiting : Screen
    /** Deleted plants and photos, to bring them back. */
    @Serializable data object Trash : Screen
    /** Plants nobody has recognised yet. */
    @Serializable data object ToIdentify : Screen
    /** Photos that lack a section or a plant. */
    @Serializable data object Sorting : Screen
    /** The plan as it was on other days. */
    @Serializable data object PlanHistory : Screen
    /** The version with this id, or the last one of an earlier year, next to the plan of today. */
    @Serializable data class ComparePlans(val version: String? = null) : Screen
    /** Tools and machines. */
    @Serializable data object Equipment : Screen
    /** One of them, with its papers and history. */
    @Serializable data class EquipmentCard(val id: String) : Screen
    /** The controller of the watering. */
    @Serializable data object Irrigation : Screen
    /** What the user was told. */
    @Serializable data object Notices : Screen
    /** What they want to be told about. */
    @Serializable data object NoticeSettings : Screen
    /** What they wrote down to be reminded of. */
    @Serializable data object Reminders : Screen
    /** Packets of seeds, and seeds of the garden's own. */
    @Serializable data object Seeds : Screen
    /** What was picked, by variety. */
    @Serializable data object Harvests : Screen
    /** What was spent on it, month by month. */
    @Serializable data object Costs : Screen
    /** What to buy for the garden. */
    @Serializable data object Shopping : Screen
    @Serializable data class Seasons(val part: SeasonsPart = SeasonsPart.Year) : Screen
    /** What grew in a bed by year. */
    @Serializable data class BedHistory(val id: String) : Screen
    /** Animals seen in the garden. */
    @Serializable data object Sightings : Screen
    /** Adds an animal, or changes the one with `id`. `opening` keeps what was typed in one form out of the next. */
    @Serializable data class SightingForm(val id: String?, val opening: String = UUID.randomUUID().toString()) : Screen
}

/** A year in numbers, first signs compared between years, conclusions for the next season, and what grew in the beds. */
enum class SeasonsPart(val label: String, val add: String? = null) { Year("Rok"), Signs("Oznaki", "Dodaj oznakę"), Notes("Wnioski", "Dodaj wniosek"), Crops("Płodozmian", "Dodaj miejsce") }

enum class Tab(val label: String) { Start("Start"), Plan("Plan"), Plants("Rośliny"), Gallery("Galeria"), More("Więcej") }

/** Screens that need all the room, or are left only by finishing or giving up; the others keep the bottom bar. */
val Screen.alone get() = this is Screen.Viewer || this is Screen.Compare || this is Screen.Growth || this is Screen.Camera || this is Screen.Save || this is Screen.Import || this is Screen.SightingForm

/** The screens open one over another. Survives Android closing the app in the background. */
class Nav(start: List<Screen> = listOf(Screen.Home), tab: Tab = Tab.Start, before: Before? = null) {
    /** What was open before something was shown on the plan, to come back to it. */
    @Serializable data class Before(val stack: List<Screen>, val tab: Tab)

    val stack = mutableStateListOf<Screen>().apply { addAll(start) }
    private var shownTab by mutableStateOf(tab)
    var tab
        get() = shownTab
        set(tab) {
            if (tab != shownTab) onLeave()
            shownTab = tab
        }
    /** Called just before another screen is shown, but for `leave`. */
    var onLeave: () -> Unit = {}
    /** The plan fills the screen. */
    var wholePlan by mutableStateOf(false)
    /** Plants are being moved on the plan, until that is saved or given up. */
    var editingPlan by mutableStateOf(false)
    /** The plan has the screen for itself, without the bars. */
    val planAlone get() = current == Screen.Home && tab == Tab.Plan && (wholePlan || editingPlan)
    /** The plant to show on the plan when it opens. */
    var pointed by mutableStateOf<Subject?>(null)
    /** The section to show on the plan when it opens. */
    var pointedSection by mutableStateOf<String?>(null)
    /** A plant is to be chosen to put on the plan when it opens. */
    var plantToAdd by mutableStateOf(false)
    /** The same with a plant nobody has recognised. */
    var unknownToAdd by mutableStateOf(false)
    /** The day to show when Start opens. */
    var dayToShow by mutableStateOf<LocalDate?>(null)
    /** Its work is what Start is opened for, so it is brought into view. */
    var workToShow by mutableStateOf(false)
    /** The bed that is to get its place when the plan opens. */
    var bedToPlace by mutableStateOf<String?>(null)
    /** The species whose places are to be pointed out when the plan opens, and the section to point them out in. */
    var speciesToPlace by mutableStateOf<Pair<String, String?>?>(null)
    val current get() = stack.last()
    /** Where the way back from the plan leads, until another tab is chosen. */
    var before by mutableStateOf(before)
        private set

    fun open(screen: Screen) {
        onLeave()
        stack += screen
    }

    fun back() {
        onLeave()
        leave()
    }

    /** Back from what isn't there any more. What was just said about it is still to be read. */
    fun leave() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    /** Takes the current screen's place. */
    fun replace(screen: Screen) {
        onLeave()
        renew(screen)
    }

    /** The same after what is shown became something else. What was just said about it is still to be read. */
    fun renew(screen: Screen) {
        stack[stack.lastIndex] = screen
    }

    fun home(tab: Tab = this.tab) {
        onLeave()
        stack.clear()
        stack += Screen.Home
        this.tab = tab
        wholePlan = false
        editingPlan = false
        before = null
    }

    /** Opens the plan over the screen it was asked for on, which stays as it is. */
    private fun plan() {
        val now = Before(stack.toList(), tab).takeIf { stack.size > 1 }
        home(Tab.Plan)
        before = now
    }

    /** From the plan to the screen something on it was shown from. */
    fun backFromPlan() {
        val (screens, tab) = before ?: return
        home(tab)
        stack += screens.drop(1)
    }

    fun addPlant() {
        plantToAdd = true
        home(Tab.Plan)
    }

    fun addUnknown() {
        unknownToAdd = true
        home(Tab.Plan)
    }

    fun placeBed(id: String) {
        bedToPlace = id
        home(Tab.Plan)
    }

    fun placeSpecies(id: String, section: String?) {
        speciesToPlace = id to section
        home(Tab.Plan)
    }

    fun showSection(id: String) {
        pointedSection = id
        plan()
    }

    fun showOnPlan(subject: Subject) {
        pointed = subject
        plan()
    }

    @Serializable
    private data class Saved(val stack: List<Screen>, val tab: Tab, val before: Before? = null)

    companion object {
        val Saver = Saver<Nav, String>(
            save = { json.encodeToString(Saved.serializer(), Saved(it.stack.toList(), it.tab, it.before)) },
            // What an older version of the app left may not be understood any more.
            restore = { text -> runCatching { json.decodeFromString(Saved.serializer(), text).let { Nav(it.stack, it.tab, it.before) } }.getOrElse { Nav() } },
        )
    }
}

/** What screens use to reach the rest of the app. */
class Ui(val app: GardenApp, val nav: Nav, val snackbar: SnackbarHostState, private val scope: CoroutineScope) {
    private var running by mutableIntStateOf(0)
    /** The form of plant health that is open, over any screen. */
    var form by mutableStateOf<HealthForm?>(null)
    /** The event of the calendar that is open, over any screen. */
    var event by mutableStateOf<GardenEvent?>(null)
    /** The date of every year that is open, over any screen. */
    var yearlyDate by mutableStateOf<YearlyDate?>(null)
    /** The conclusion for the next season that is open, over any screen. */
    var note by mutableStateOf<SeasonNote?>(null)
    /** The id of the species whose name, kind or icon is being corrected, over any screen, which stays as it is. */
    var correcting by mutableStateOf<String?>(null)
    /** The bed whose name is being given or changed, over any screen. */
    var bed by mutableStateOf<Bed?>(null)
    /** The crop that is open, over any screen. */
    var crop by mutableStateOf<Crop?>(null)
    /** The item of the shopping list that is open, over any screen; without an id, a new one. */
    var shopping by mutableStateOf<ShoppingItem?>(null)
    /** The photo just taken for the form of an animal or of a document, until the form takes it. */
    var taken by mutableStateOf<Draft?>(null)
    /** What a newer version changes is shown, over any screen. */
    var updating by mutableStateOf(false)
    /** A change is being saved. */
    val busy get() = running > 0

    /**
     * Runs a change and says when it failed, by default at the bottom of the screen, where it can be tried again when it was only
     * the connection. `then` runs only after a success.
     */
    fun act(then: () -> Unit = {}, onProblem: (suspend (String) -> Unit)? = null, change: suspend () -> Unit) {
        scope.launch {
            running++
            var again = false
            val problem = try {
                change()
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                again = e is IOException || e is ApiException && e.status >= 500
                e.message ?: "Coś poszło nie tak. Spróbuj ponownie."
            } finally {
                running--
            }
            when {
                problem == null -> then()
                onProblem != null -> onProblem(problem)
                again -> say(problem, "Ponów", stays = true) { act(then, null, change) }
                else -> say(problem, stays = true)
            }
        }
    }

    /** Says what was just saved, with a way to take it back. */
    fun undoable(message: String, undo: suspend () -> Unit) = say(message, "Cofnij") { act(change = undo) }

    private var saying: Job? = null
    private var staying = false

    init {
        nav.onLeave = { if (!staying) saying?.cancel() }
    }

    /**
     * Shows a message in place of the one before, for a moment or until another screen is opened. One that `stays`, such as that
     * something wasn't saved, is shown longer and over any screen.
     */
    fun say(message: String, action: String? = null, stays: Boolean = false, onAction: () -> Unit = {}) {
        saying?.cancel()
        staying = stays
        // The time is counted here, because the bars of different screens would each count it from the beginning.
        val time = if (stays) if (action == null) 6_000 else 10_000 else if (action == null) 4_000 else 3_000
        // As long as the phone is set to give for reading or for reaching a button.
        val what = AccessibilityManager.FLAG_CONTENT_TEXT or if (action == null) 0 else AccessibilityManager.FLAG_CONTENT_CONTROLS
        val longer = if (Build.VERSION.SDK_INT < 29) time else app.getSystemService(AccessibilityManager::class.java).getRecommendedTimeoutMillis(time, what)
        saying = scope.launch {
            if (withTimeoutOrNull(longer.toLong()) { snackbar.showSnackbar(message, action, duration = SnackbarDuration.Indefinite) } == SnackbarResult.ActionPerformed) onAction()
        }
    }
}

val LocalUi = staticCompositionLocalOf<Ui> { error("no Ui") }
