package com.mwalczak.garden.ui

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
import com.mwalczak.garden.data.Draft
import com.mwalczak.garden.data.Subject
import com.mwalczak.garden.data.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
sealed interface Screen {
    /** Today, plants and the plan, behind the bottom bar. */
    @Serializable data object Home : Screen
    @Serializable data object Gardens : Screen
    /** A plant or a species, with its photos through the years. */
    @Serializable data class Page(val subject: Subject) : Screen
    @Serializable data class Viewer(val subject: Subject, val photoId: String) : Screen
    @Serializable data class Compare(val subject: Subject) : Screen
    /** Without a subject, the plant is chosen after taking the photo. */
    @Serializable data class Camera(val subject: Subject?) : Screen
    @Serializable data class Save(val drafts: List<Draft>, val subject: Subject?) : Screen
}

enum class Tab(val label: String) { Today("Dziś"), Plants("Rośliny"), Plan("Plan") }

/** The screens open one over another. Survives Android closing the app in the background. */
class Nav(start: List<Screen> = listOf(Screen.Home), tab: Tab = Tab.Today) {
    val stack = mutableStateListOf<Screen>().apply { addAll(start) }
    var tab by mutableStateOf(tab)
    /** The plant to show on the plan when it opens. */
    var pointed by mutableStateOf<Subject?>(null)
    val current get() = stack.last()

    fun open(screen: Screen) {
        stack += screen
    }

    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    /** Takes the current screen's place. */
    fun replace(screen: Screen) {
        stack[stack.lastIndex] = screen
    }

    fun home(tab: Tab = this.tab) {
        stack.clear()
        stack += Screen.Home
        this.tab = tab
    }

    fun showOnPlan(subject: Subject) {
        pointed = subject
        home(Tab.Plan)
    }

    @Serializable
    private data class Saved(val stack: List<Screen>, val tab: Tab)

    companion object {
        val Saver = Saver<Nav, String>(
            save = { json.encodeToString(Saved.serializer(), Saved(it.stack.toList(), it.tab)) },
            restore = { text -> json.decodeFromString(Saved.serializer(), text).let { Nav(it.stack, it.tab) } },
        )
    }
}

/** What screens use to reach the rest of the app. */
class Ui(val app: GardenApp, val nav: Nav, val snackbar: SnackbarHostState, private val scope: CoroutineScope) {
    private var running by mutableIntStateOf(0)
    /** A change is being saved. */
    val busy get() = running > 0

    /** Runs a change and says when it failed, by default at the bottom of the screen. `then` runs only after a success. */
    fun act(then: () -> Unit = {}, onProblem: suspend (String) -> Unit = { snackbar.showSnackbar(it) }, change: suspend () -> Unit) {
        scope.launch {
            running++
            val problem = try {
                change()
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.message ?: "Coś poszło nie tak. Spróbuj ponownie."
            } finally {
                running--
            }
            if (problem == null) then() else onProblem(problem)
        }
    }

    fun say(message: String, action: String? = null, onAction: () -> Unit = {}) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val length = if (action == null) SnackbarDuration.Short else SnackbarDuration.Long
            if (snackbar.showSnackbar(message, action, duration = length) == SnackbarResult.ActionPerformed) onAction()
        }
    }
}

val LocalUi = staticCompositionLocalOf<Ui> { error("no Ui") }
