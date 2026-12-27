package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** What a draft of the plan was before each of its changes, and on which area each was made. A whole gesture is one change. */
class Steps<T> {
    private var past by mutableStateOf(emptyList<Pair<T, String>>())

    /** To be called just before a change. */
    fun keep(state: T, areaId: String) {
        past = past + (state to areaId)
    }

    /** Whether there is anything to take back; a gesture can end where it began. */
    fun any(now: T) = past.any { it.first != now }

    /** The state before the last change, and its area. */
    fun back(now: T): Pair<T, String>? {
        val rest = past.dropLastWhile { it.first == now }
        past = rest.dropLast(1)
        return rest.lastOrNull()
    }

    fun clear() {
        past = emptyList()
    }
}

@Composable
fun UndoButton(enabled: Boolean, onClick: () -> Unit) = OutlinedButton(onClick, enabled = enabled) {
    Icon(Icons.AutoMirrored.Rounded.Undo, null, Modifier.size(18.dp))
    Spacer(Modifier.width(6.dp))
    Text("Cofnij")
}
