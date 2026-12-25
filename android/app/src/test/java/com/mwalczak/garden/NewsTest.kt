package com.mwalczak.garden

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.mwalczak.garden.update.News
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class NewsTest {
    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun updated() {
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).apply {
            firstInstallTime = 1
            lastUpdateTime = 2
        }
    }

    @Test
    fun `entries are numbered one by one`() {
        val ids = News(context).entries.map { it.id }
        // Two changes made at the same time must not take the same number: the later one would not be shown.
        assertEquals((ids.size downTo 1).toList(), ids)
        assertTrue(News(context).entries.all { it.title.isNotBlank() && it.items.isNotEmpty() })
    }

    @Test
    fun `nothing is new right after installing`() {
        assertEquals(emptyList<Int>(), News(context).unseen().map { it.id })
        // Nor later, until an update brings something.
        updated()
        assertEquals(emptyList<Int>(), News(context).unseen().map { it.id })
    }

    @Test
    fun `an update from before the log shows all but the first version`() {
        updated()
        val news = News(context)
        assertEquals(news.entries.dropLast(1), news.unseen())
    }

    @Test
    fun `an update shows what was not seen yet, until it is closed`() {
        val newest = News(context).entries.first()
        context.getSharedPreferences("news", 0).edit().putInt("seen", newest.id - 1).commit()
        assertEquals(listOf(newest), News(context).unseen())
        assertEquals(listOf(newest), News(context).unseen())
        News(context).markSeen()
        assertEquals(emptyList<Int>(), News(context).unseen().map { it.id })
    }
}
