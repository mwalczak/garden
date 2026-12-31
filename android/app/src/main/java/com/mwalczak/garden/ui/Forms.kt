package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Whether saving was tried: from then on the fields say what they lack. */
val LocalTried = compositionLocalOf { false }

/** What stands at the end of every form, always in the same order. */
class Saving(
    val ready: Boolean, val button: String = "Zapisz", /** Why it wasn't saved. */ val problem: String? = null,
    /** Another way to save, above the buttons. */ val other: (@Composable (submit: (() -> Unit) -> Unit) -> Unit)? = null,
    val deletion: Pair<String, () -> Unit>? = null, val save: () -> Unit,
)

/**
 * A form at the bottom of the screen. When what is `typed` differs from what it opened with, it asks before giving it up.
 * Saving is always possible to try; when it isn't `ready`, the fields say why. With `slideSaves`, sliding it down (or
 * touching beside it, or going back) saves instead of asking, and it comes back when that didn't work.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditSheet(title: String, typed: Any?, onClose: () -> Unit, saving: Saving, /** How it works, for those who ask. */ info: String? = null, slideSaves: Boolean = false, menu: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val leaving = rememberLeaving(typed, onClose)
    val latest by rememberUpdatedState(leaving)
    // The state is made anew with another function, so it must stay the same one.
    // It is also asked while a finger still holds the sheet, so nothing is saved here.
    val allow = remember { { to: SheetValue -> to != SheetValue.Hidden || slideSaves || latest.free() } }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = allow)
    val tried = remember { mutableStateOf(false) }
    var slides by remember { mutableIntStateOf(0) }
    // The sheet keeps the first function it got, which would save what the form opened with.
    val slid by rememberUpdatedState {
        if (leaving.changed()) {
            slides++
            if (saving.ready) saving.save() else tried.value = true
        } else {
            onClose()
        }
    }
    LaunchedEffect(slides, saving.problem, saving.ready) { if (slides > 0 && (saving.problem != null || !saving.ready)) state.show() }
    Sheet(title, leaving::ask, info, 12.dp, menu = menu, state = state, onSlid = if (slideSaves) ({ slid() }) else leaving::ask) { FormContent(saving, leaving::ask, tried) { content() } }
    leaving.Question()
}

/** The fields of a form and its buttons. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnScope.FormContent(saving: Saving, onCancel: () -> Unit, trying: MutableState<Boolean> = remember { mutableStateOf(false) }, content: @Composable ColumnScope.() -> Unit) {
    val ui = LocalUi.current
    var tried by trying
    CompositionLocalProvider(LocalTried provides tried) { content() }
    val submit = { save: () -> Unit -> if (saving.ready) save() else tried = true }
    if (tried && !saving.ready) Mistake("Uzupełnij pola oznaczone na czerwono.")
    saving.problem?.let { Mistake(it) }
    saving.other?.invoke(submit)
    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ submit(saving.save) }, enabled = !ui.busy) { Text(saving.button) }
            TextButton(onCancel) { Text("Anuluj") }
        }
        saving.deletion?.let { (text, delete) -> TextButton(delete, enabled = !ui.busy) { Text(text, color = MaterialTheme.colorScheme.error) } }
    }
}

@Composable
fun Mistake(text: String) = Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)

/** Under a field without a place for messages, after saving was tried. */
@Composable
fun Lacking(lacks: Boolean, text: String) {
    if (lacks && LocalTried.current) Mistake(text)
}

/** What to say under a field with something else than a year. */
fun notYear(year: Int?): (@Composable () -> Unit)? = if (year != null) null else ({ Text("Wpisz rok, np. 2026.") })

/** Leaving a form: at once when nothing changed, otherwise after a question. */
class Leaving(val changed: () -> Boolean, private val onLeave: () -> Unit) {
    private var asking by mutableStateOf(false)

    /** Whether it can be left at once; if not, it asks. */
    fun free(): Boolean = !changed().also { if (it) asking = true }

    fun ask() {
        if (free()) onLeave()
    }

    @Composable
    fun Question(lost: String = "To, co wpisano w formularzu, nie zostanie zapisane.") {
        if (asking) Confirm("Porzucić zmiany?", lost, "Porzuć", { asking = false }, cancel = "Wróć do formularza", onConfirm = onLeave)
    }
}

@Composable
fun rememberLeaving(typed: Any?, onLeave: () -> Unit, first: Any? = remember { typed }): Leaving {
    val now by rememberUpdatedState(typed)
    val before by rememberUpdatedState(first)
    val leave by rememberUpdatedState(onLeave)
    return remember { Leaving({ now != before }) { leave() } }
}

/**
 * A list chosen by touching: every touch is saved at once, and after closing all of them can be taken back. What could not be
 * saved stays chosen, to be tried again.
 */
class AtOnce(private val ui: Ui, private val first: List<String>, private val said: String, private val save: suspend (List<String>) -> Unit) {
    var chosen by mutableStateOf(first)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    private var saved = first

    fun choose(next: List<String>) {
        chosen = next
        send()
    }

    fun send() {
        val sent = chosen
        problem = null
        ui.act({ saved = sent }, { problem = it }) { save(sent) }
    }

    fun close() {
        val last = chosen
        fun tell() {
            if (last.toSet() != first.toSet()) ui.undoable(said) { save(first) }
        }
        if (last == saved) tell() else ui.act(::tell) { save(last) }
    }
}

/** What went wrong with it, a way to try again, and a button for those who don't trust that it is saved. */
@Composable
fun AtOnceEnd(at: AtOnce, onClose: () -> Unit) {
    val ui = LocalUi.current
    at.problem?.let {
        Mistake(it)
        TextButton(at::send, enabled = !ui.busy) { Text("Spróbuj ponownie") }
    }
    Button(onClose) { Text("Gotowe") }
}

/** What an empty list is for, near its header. */
@Composable
fun EmptyList(text: String, modifier: Modifier = Modifier) = Text(text, modifier.padding(vertical = 8.dp), color = Muted)
