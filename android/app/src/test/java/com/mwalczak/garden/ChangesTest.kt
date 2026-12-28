package com.mwalczak.garden

import com.mwalczak.garden.data.ApiException
import com.mwalczak.garden.data.Change
import com.mwalczak.garden.data.Changes
import com.mwalczak.garden.data.OfflineException
import com.mwalczak.garden.data.body
import com.mwalczak.garden.data.monthWork
import com.mwalczak.garden.data.withAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

class ChangesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val sent = ArrayList<Change>()
    private var answer: (Change) -> Unit = {}
    private val today = LocalDate.parse("2026-12-27")

    private fun changes() = Changes(File(folder.root, "changes"), { answer(it); sent += it }, {})

    private fun work(id: String, at: Long = 1) =
        Change(id, "g1", Change.Kind.Task, body("kind" to "watering", "due_on" to today, "plant_id" to "p1", "notes" to null), at)

    private fun done(id: String, at: Long = 2) = Change(id, "g1", Change.Kind.Done, body("done_on" to today), at, SAMPLE.tasks.first { it.id == id })

    @Test
    fun `without a signal changes wait in their order, also when the app restarts`() = runBlocking {
        changes().apply { add(done("t2")); add(work("a")) }
        answer = { throw OfflineException() }
        assertFalse(changes().sendAll())
        val restarted = changes()
        assertEquals(listOf("a", "t2"), restarted.waiting.value.map { it.id })
        answer = {}
        assertTrue(restarted.sendAll())
        assertEquals(listOf("a", "t2"), sent.map { it.id })
        assertEquals(0, File(folder.root, "changes").list()!!.size)
    }

    @Test
    fun `a change the server refuses waits for the user and the others go on`() = runBlocking {
        val changes = changes().apply { add(work("a", 1)); add(work("b", 2)) }
        answer = { if (it.id == "a" && it["plant_id"] != null) throw ApiException(404, "Nie ma takiej rośliny.") }
        assertTrue(changes.sendAll())
        assertEquals(listOf("b"), sent.map { it.id })
        val refused = changes.waiting.value.single()
        assertEquals("Nie ma takiej rośliny.", refused.problem)
        assertTrue(refused.canBeFree)
        changes.edit(refused.key) { it.free() }
        assertTrue(changes.sendAll())
        assertNull(sent.last()["plant_id"])
        assertTrue(changes.waiting.value.isEmpty())
    }

    @Test
    fun `work done elsewhere on another day isn't overwritten`() = runBlocking {
        val changes = changes().apply { add(done("t2")) }
        answer = { throw Changes.Conflict("Inna data.", today.minusDays(1)) }
        assertTrue(changes.sendAll())
        val conflict = changes().waiting.value.single()
        assertEquals(today.minusDays(1), conflict.doneOn)
        assertFalse(conflict.gone)
        // It isn't tried again by itself.
        answer = {}
        assertTrue(changes.sendAll())
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `a busy server and an ended session keep the changes`() = runBlocking {
        val changes = changes().apply { add(work("a")) }
        answer = { throw ApiException(503, "zajęty") }
        assertFalse(changes.sendAll())
        answer = { throw ApiException(401, "sesja") }
        assertTrue(changes.sendAll())
        assertNull(changes.waiting.value.single().problem)
    }

    @Test
    fun `the garden shows what waits, once`() {
        val works = SAMPLE.months.single()
        val year = today.year
        val waiting = listOf(work("a"), done("t2"), monthWork("g1", YearMonth.of(year, works.month), works.entries[1], 3), work("x").copy(gardenId = "g2"))
        val shown = SAMPLE.withAll(waiting).withAll(waiting)
        assertEquals(SAMPLE.tasks.size + 1, shown.tasks.size)
        assertEquals(today, shown.tasks.first { it.id == "t2" }.doneOn)
        assertEquals("p1", shown.tasks.last().plantId)
        assertEquals(listOf(emptyList(), listOf(year), emptyList()), shown.months.single().entries.map { it.done })
        // One kept by an older version of the app knows only the text.
        val old = Change("o", "g1", Change.Kind.MonthWork, body("year" to year, "month" to works.month, "work" to works.entries[2].work), 4)
        assertEquals(listOf(year), SAMPLE.withAll(listOf(old)).months.single().entries[2].done)
    }
}
