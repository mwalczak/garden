package com.mwalczak.garden.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.MONTHS
import com.mwalczak.garden.data.title
import java.time.YearMonth
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val BUBBLE = 40.dp

/**
 * Time from top to bottom beside a grid of photos, while it is scrolled and a moment longer: the years, and the month that is on
 * screen in a bubble, which can be dragged, or touched to choose another. `starts`: where in the grid each month begins.
 */
@Composable
fun Timeline(state: LazyGridState, starts: List<Pair<YearMonth, Int>>, modifier: Modifier = Modifier, onChoose: () -> Unit) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    var shown by remember { mutableStateOf(false) }
    val moving = state.isScrollInProgress || dragged != null
    LaunchedEffect(moving) {
        if (!moving) delay(2500)
        shown = moving
    }
    val scope = rememberCoroutineScope()
    val months by rememberUpdatedState(starts)
    val last by remember(state) { derivedStateOf { state.layoutInfo.run { totalItemsCount - visibleItemsInfo.size }.coerceAtLeast(1) } }
    val month by remember(state) { derivedStateOf { (months.lastOrNull { it.second <= state.firstVisibleItemIndex } ?: months.firstOrNull())?.first } }
    if (starts.size < 2) return
    AnimatedVisibility(shown, modifier, enter = fadeIn(), exit = fadeOut()) {
        BoxWithConstraints(Modifier.fillMaxHeight().padding(vertical = 8.dp), Alignment.TopEnd) {
            val room = constraints.maxHeight - with(LocalDensity.current) { BUBBLE.roundToPx() }
            fun at(index: Int) = (index.toFloat() / last).coerceIn(0f, 1f)
            Box(Modifier.padding(end = 6.dp).width(3.dp).fillMaxHeight().background(Ink.copy(alpha = 0.35f), CircleShape))
            var free = -1f
            for ((_, first) in starts.groupBy { it.first.year }.map { it.key to it.value.first() }) {
                val y = at(first.second)
                // Years with few photos would cover one another.
                if (y < free) continue
                free = y + 0.06f
                Surface(Modifier.offset { IntOffset(0, (y * room).roundToInt()) }.padding(end = 12.dp), CircleShape, Card.copy(alpha = 0.85f)) {
                    Text("${first.first.year}", Modifier.padding(6.dp, 1.dp), color = Ink, style = MaterialTheme.typography.labelSmall)
                }
            }
            val y = dragged ?: at(state.firstVisibleItemIndex)
            Surface(
                onChoose,
                Modifier.offset { IntOffset(0, (y * room).roundToInt()) }.padding(end = 2.dp).pointerInput(room) {
                    detectVerticalDragGestures({ dragged = at(state.firstVisibleItemIndex) }, { dragged = null }, { dragged = null }) { change, by ->
                        change.consume()
                        val to = ((dragged ?: 0f) + by / room).coerceIn(0f, 1f)
                        dragged = to
                        scope.launch { state.scrollToItem((to * last).roundToInt()) }
                    }
                }.semantics { contentDescription = "Oś czasu: ${month?.title()}. Dotknij, aby wybrać miesiąc." },
                shape = CircleShape, color = Ink, contentColor = Paper, shadowElevation = 4.dp,
            ) { Box(Modifier.heightIn(min = BUBBLE).padding(horizontal = 14.dp), Alignment.Center) { Text(month?.title().orEmpty(), maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge) } }
        }
    }
}

/** Chooses one of the months that have photos, with how many. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthSheet(years: Map<Int, Map<YearMonth, Int>>, onClose: () -> Unit, onPick: (YearMonth) -> Unit) = ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Card) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp), Arrangement.spacedBy(4.dp)) {
        Text("Przejdź do miesiąca", style = MaterialTheme.typography.titleLarge)
        for ((year, months) in years) {
            Text("$year", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((month, photos) in months) AssistChip({ onPick(month) }, { Text("${MONTHS[month.monthValue - 1]} ($photos)") }, Modifier.says("${month.title()}, zdjęć: $photos"))
            }
        }
    }
}

/** Two fingers moved apart ask for one column less, and together for one more. One finger is left to scrolling. */
@Composable
fun Modifier.pinched(onColumns: (Int) -> Unit): Modifier {
    val latest by rememberUpdatedState(onColumns)
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var zoom = 1f
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } > 1) {
                    zoom *= event.calculateZoom()
                    if (zoom > 1.3f || zoom < 1 / 1.3f) {
                        latest(if (zoom > 1) -1 else 1)
                        zoom = 1f
                    }
                    event.changes.forEach { it.consume() }
                }
            } while (event.changes.any { it.pressed })
        }
    }
}
