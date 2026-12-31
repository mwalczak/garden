package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/** How much of the screen a sheet with a list takes, so that it doesn't jump while the list gets shorter. */
private const val TALL = 0.92f

/**
 * What comes up from the bottom of the screen, the same everywhere: its title, `info` for those who ask, a button to close it, and
 * the content below. With a list inside it is `tall`, and the list scrolls; otherwise all of it does.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(
    title: String, onClose: () -> Unit, info: String? = null, gap: Dp = 8.dp, tall: Boolean = false, /** Beside the title. */ menu: @Composable () -> Unit = {},
    state: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    /** Closed without its button: slid down, touched beside, or left by going back. */ onSlid: () -> Unit = onClose, content: @Composable ColumnScope.() -> Unit,
) = ModalBottomSheet(onSlid, sheetState = state, containerColor = Card) {
    Column(
        (if (tall) Modifier.fillMaxHeight(TALL) else Modifier.verticalScroll(rememberScrollState()).imePadding().padding(bottom = 16.dp)).padding(horizontal = 16.dp).navigationBarsPadding(),
        Arrangement.spacedBy(gap),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (info != null) InfoButton(info)
            menu()
            IconButton(onClose) { Icon(Icons.Rounded.Close, "Zamknij") }
        }
        content()
    }
}

/** How something works, told in a bubble only when asked. */
@Composable
fun InfoButton(text: String) {
    var told by remember { mutableStateOf(false) }
    Box {
        IconButton({ told = true }) { Icon(Icons.Outlined.Info, "Informacja", Modifier.size(22.dp), tint = Green) }
        if (told) Bubble(text) { told = false }
    }
}

/** Below what was touched, over what is there. Touching anything while it is open, also what opened it, closes it. */
@Composable
fun Bubble(text: String, onClose: () -> Unit) = Popup(remember { BelowInside() }, onClose, PopupProperties(focusable = true)) {
    Surface(Modifier.padding(12.dp, 4.dp).widthIn(max = 360.dp), MaterialTheme.shapes.medium, Ink, Card, shadowElevation = 6.dp) {
        Text(text, Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(16.dp, 12.dp))
    }
}

/** Below what was touched, or above it where there is more room, and never past the edges of the screen. */
private class BelowInside : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = anchorBounds.center.x - popupContentSize.width / 2
        val below = anchorBounds.bottom + popupContentSize.height <= windowSize.height
        val y = if (below) anchorBounds.bottom else anchorBounds.top - popupContentSize.height
        return IntOffset(x.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width)), y.coerceIn(0, maxOf(0, windowSize.height - popupContentSize.height)))
    }
}
