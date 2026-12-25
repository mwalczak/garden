package com.mwalczak.garden.ui

import android.graphics.Paint
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.DaySign

/** The shovel came with Unicode 16 (2024), so phones before Android 16 can't draw it and get an older tool. */
private val shovel by lazy { if (Paint().hasGlyph("🪏")) "🪏" else "⛏️" }
val DaySign.drawable get() = if (icon == "🪏") shovel else icon

/** What the moon and tradition say about a day, in words. */
@Composable
fun DaySigns(signs: List<DaySign>, modifier: Modifier = Modifier) =
    Column(modifier.padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
        for (sign in signs) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(sign.drawable, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleMedium)
                Column {
                    Text(sign.name, style = MaterialTheme.typography.titleMedium)
                    Text(sign.about, color = Muted, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
