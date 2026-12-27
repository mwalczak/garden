package com.mwalczak.garden.ui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mwalczak.garden.data.Sign
import com.mwalczak.garden.data.long
import java.time.LocalDate

/** The day whose work is listed, with the icon of a `sign`, between arrows to the days beside it. */
@Composable
fun DayHeader(day: LocalDate, today: LocalDate, onDay: (LocalDate) -> Unit, modifier: Modifier = Modifier, sign: Sign? = null) =
    Row(modifier.padding(top = 8.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ onDay(day.minusDays(1)) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Poprzedni dzień") }
        BoxWithConstraints(Modifier.weight(1f), Alignment.Center) {
            val year = if (day.year == today.year) "" else " ${day.year}"
            // The longest one there is, so that the letters are the same on every day.
            // In the garden mode the letters stay large, in two lines if they have to be.
            val longest = "Poniedziałek, 28 października$year" + if (sign == null) "" else " 🍎"
            val style = if (outdoor) MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, lineHeight = 23.sp) else fitting(listOf(longest), constraints.maxWidth)
            Text(
                day.long().replaceFirstChar { it.uppercase() } + year + sign?.let { " ${it.drawable}" }.orEmpty(),
                sign?.let { s -> Modifier.semantics { contentDescription = "${day.long()}$year, ${s.name}" } } ?: Modifier,
                textAlign = TextAlign.Center, style = style,
            )
        }
        IconButton({ onDay(day.plusDays(1)) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Następny dzień") }
    }

/** The style of titles, in letters small enough for each of the `texts` to fit in one line. */
@Composable
fun fitting(texts: List<String>, room: Int): TextStyle {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.titleLarge
    return remember(texts, room, style) {
        val sizes = (style.fontSize.value.toInt() downTo 12).map { style.copy(fontSize = it.sp) }
        sizes.firstOrNull { fits -> texts.all { measurer.measure(it, fits, maxLines = 1, softWrap = false).size.width <= room } } ?: sizes.last()
    }
}

/** A finger moved to the left asks for the next day (1), to the right for the previous one (-1). */
@Composable
fun Modifier.onDaySwipe(onSwipe: (Long) -> Unit): Modifier {
    val latest by rememberUpdatedState(onSwipe)
    return pointerInput(Unit) {
        var moved = 0f
        detectHorizontalDragGestures(
            onDragStart = { moved = 0f },
            onDragEnd = { if (kotlin.math.abs(moved) > 48.dp.toPx()) latest(if (moved < 0) 1 else -1) },
        ) { change, by ->
            change.consume()
            moved += by
        }
    }
}
