package com.mwalczak.garden.ui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.long
import java.time.LocalDate

/** The day whose work is listed, between arrows to the days beside it. Below it are the way back to today and `actions`. */
@Composable
fun DayHeader(day: LocalDate, today: LocalDate, onDay: (LocalDate) -> Unit, modifier: Modifier = Modifier, actions: @Composable () -> Unit) = Column(modifier.padding(top = 8.dp)) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ onDay(day.minusDays(1)) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Poprzedni dzień") }
        val year = if (day.year == today.year) "" else " ${day.year}"
        Text(day.long().replaceFirstChar { it.uppercase() } + year, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
        IconButton({ onDay(day.plusDays(1)) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Następny dzień") }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
        if (day != today) TextButton({ onDay(today) }) { Text("Dzisiaj") }
        actions()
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
