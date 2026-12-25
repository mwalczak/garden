package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mwalczak.garden.data.full
import com.mwalczak.garden.update.News
import com.mwalczak.garden.update.NewsEntry

@Composable
fun NewsDialog(entries: List<NewsEntry>, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Co nowego") },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(20.dp)) {
            for (entry in entries) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(entry.title, color = Ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                    Text(entry.date.full(), color = Muted, style = MaterialTheme.typography.bodySmall)
                    for (item in entry.items) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("•", color = Ink)
                            Text(item, color = Ink)
                        }
                    }
                }
            }
        }
    },
    confirmButton = { TextButton(onDismiss) { Text("OK") } },
)

/** After an update, says what it changed, until the user closes it. */
@Composable
fun NewsAfterUpdate(news: News) {
    var unseen by remember { mutableStateOf(news.unseen()) }
    if (unseen.isNotEmpty()) {
        NewsDialog(unseen) {
            news.markSeen()
            unseen = emptyList()
        }
    }
}
