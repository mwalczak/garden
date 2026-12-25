package com.mwalczak.garden.update

import android.content.Context
import androidx.core.content.edit
import com.mwalczak.garden.data.Day
import com.mwalczak.garden.data.json
import kotlinx.serialization.Serializable

/** What one update changed, in the user's words. A higher `id` is newer. */
@Serializable
data class NewsEntry(val id: Int, val date: Day, val title: String, val items: List<String>)

/** The log of changes from assets/changelog.json, and how much of it was shown on this phone. */
class News(context: Context) {
    private val store = context.getSharedPreferences("news", Context.MODE_PRIVATE)

    /** Newest first. */
    val entries: List<NewsEntry> by lazy {
        context.assets.open("changelog.json").bufferedReader().use { json.decodeFromString<List<NewsEntry>>(it.readText()) }
            .sortedByDescending { it.id }
    }

    init {
        if (!store.contains(SEEN)) {
            val app = context.packageManager.getPackageInfo(context.packageName, 0)
            // To someone who has just installed the app, nothing is new. The versions before this log had only what its
            // first entry says.
            val installed = app.firstInstallTime == app.lastUpdateTime
            store.edit { putInt(SEEN, if (installed) entries.first().id else 1) }
        }
    }

    /** What came with updates since the user last closed the news. */
    fun unseen(): List<NewsEntry> = store.getInt(SEEN, 0).let { seen -> entries.filter { it.id > seen } }

    fun markSeen() = store.edit { putInt(SEEN, entries.first().id) }

    private companion object {
        const val SEEN = "seen"
    }
}
