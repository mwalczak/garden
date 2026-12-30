package com.mwalczak.garden

import com.mwalczak.garden.data.ApiException
import com.mwalczak.garden.data.GardenEvent
import com.mwalczak.garden.data.OfflineException
import com.mwalczak.garden.data.PendingPhoto
import com.mwalczak.garden.data.Uploads
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

class UploadsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val sent = ArrayList<PendingPhoto>()
    private var answer: (PendingPhoto) -> Unit = {}

    private fun uploads(dir: File = File(folder.root, "uploads")) =
        Uploads(dir, { photo, file -> check(file.exists()); answer(photo); sent += photo; photo.asPhoto() }, { _, _ -> })

    private fun photo(id: String) = PendingPhoto(id, "g1", "s1", "p1", LocalDate.parse("2025-05-01"), null)
    private fun Uploads.take(id: String) = add(photo(id), folder.newFile("$id-taken.jpg"))

    @Test
    fun `without a signal photos wait, also when the app restarts`() = runBlocking {
        uploads().take("a")
        answer = { throw OfflineException() }
        assertFalse(uploads().sendAll())
        val restarted = uploads()
        assertEquals(listOf("a"), restarted.pending.value.map { it.id })
        answer = {}
        assertTrue(restarted.sendAll())
        assertEquals(listOf("a"), sent.map { it.id })
        assertEquals(0, File(folder.root, "uploads").list()!!.size)
    }

    @Test
    fun `a photo of a removed plant goes to its species`() = runBlocking {
        val uploads = uploads().apply { take("a") }
        answer = { if (it.plantId != null) throw ApiException(404, "nie ma") }
        assertTrue(uploads.sendAll())
        assertEquals(listOf(null), sent.map { it.plantId })
    }

    @Test
    fun `a photo of a deleted check stays with the plant`() = runBlocking {
        val uploads = uploads()
        uploads.add(photo("a").copy(occurrenceId = "o", checkId = "c"), folder.newFile("a-taken.jpg"))
        answer = { if (it.checkId != null) throw ApiException(404, "nie ma") }
        assertTrue(uploads.sendAll())
        assertEquals(listOf("p1" to null), sent.map { it.plantId to it.occurrenceId })
    }

    @Test
    fun `a photo of deleted work stays with the plant`() = runBlocking {
        val uploads = uploads()
        uploads.add(photo("a").copy(taskId = "t"), folder.newFile("a-taken.jpg"))
        answer = { if (it.taskId != null) throw ApiException(404, "nie ma", "task not found") }
        assertTrue(uploads.sendAll())
        assertEquals(listOf("p1" to null), sent.map { it.plantId to it.taskId })
    }

    @Test
    fun `a photo of a deleted harvest stays with the plant`() = runBlocking {
        val uploads = uploads()
        uploads.add(photo("a").copy(harvestId = "h"), folder.newFile("a-taken.jpg"))
        answer = { if (it.harvestId != null) throw ApiException(404, "nie ma", "harvest not found") }
        assertTrue(uploads.sendAll())
        assertEquals(listOf("p1" to null), sent.map { it.plantId to it.harvestId })
    }

    @Test
    fun `photos of a new event bring it along`() = runBlocking {
        val uploads = uploads()
        val event = GardenEvent("e", "Pierwszy śnieg", LocalDate.parse("2025-05-01"))
        uploads.add(photo("a").copy(eventId = "e", event = event), folder.newFile("a-taken.jpg"))
        uploads.add(photo("b").copy(eventId = "e"), folder.newFile("b-taken.jpg"))
        assertEquals(listOf(event, event), uploads.pending.value.map { it.event })
        // Deleted in the meantime.
        answer = { if (it.eventId != null) throw ApiException(404, "nie ma", "event not found") }
        assertTrue(uploads.sendAll())
        assertEquals(listOf("p1" to null, "p1" to null), sent.map { it.plantId to it.eventId })
    }

    @Test
    fun `a refused photo doesn't hold up the others`() = runBlocking {
        val uploads = uploads().apply { take("a"); take("b") }
        answer = { if (it.id == "a") throw ApiException(400, "złe") }
        assertTrue(uploads.sendAll())
        assertEquals("złe", uploads.pending.value.single().problem)
        answer = {}
        uploads.retry("a")
        assertTrue(uploads.sendAll())
        assertEquals(listOf("b", "a"), sent.map { it.id })
    }

    @Test
    fun `signed out, photos wait for the next sign-in`() = runBlocking {
        val uploads = uploads().apply { take("a") }
        answer = { throw ApiException(401, "wygasła") }
        assertTrue(uploads.sendAll())
        assertEquals(listOf(null), uploads.pending.value.map { it.problem })
    }
}
