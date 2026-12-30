package com.mwalczak.garden.notices

import com.mwalczak.garden.data.MowerReading
import com.mwalczak.garden.data.RainBirdReading
import com.mwalczak.garden.data.json
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.serializer

/** What was told already, and what was seen last, so that nobody is told twice. */
@Serializable
data class Told(
    /** The ids of notices, each with when it was told. */
    val sent: Map<String, Long> = emptyMap(),
    /** Those put off, to be told again at the given moment. */
    val later: Map<String, Long> = emptyMap(),
    val controllers: Map<String, RainBirdReading> = emptyMap(),
    val mowers: Map<String, MowerReading> = emptyMap(),
    /** Devices that refused the password, and when: asking again and again would lock them. */
    val refused: Map<String, Long> = emptyMap(),
)

/** A value kept in a file, which is written whole or not at all. */
private class Kept<T : Any>(private val file: File, private val shape: KSerializer<T>, private val first: T) {
    private val _value = MutableStateFlow(runCatching { json.decodeFromString(shape, file.readText()) }.getOrNull() ?: first)
    val value: StateFlow<T> = _value

    @Synchronized
    fun change(update: (T) -> T) {
        val new = update(_value.value)
        if (new == _value.value) return
        file.parentFile?.mkdirs()
        val beside = File(file.path + ".new")
        beside.writeText(json.encodeToString(shape, new))
        beside.renameTo(file)
        _value.value = new
    }
}

/** Notices of one user of the phone. Everything is kept only here; it isn't sent anywhere. */
class NoticeStore(dir: File, val user: String) {
    private val _settings = Kept(File(dir, "$user-settings.json"), serializer<NoticeSettings>(), NoticeSettings())
    private val _reminders = Kept(File(dir, "$user-reminders.json"), ListSerializer(Reminder.serializer()), emptyList())
    private val _history = Kept(File(dir, "$user-history.json"), ListSerializer(Notice.serializer()), emptyList())
    private val _told = Kept(File(dir, "$user-told.json"), serializer<Told>(), Told())
    val settings: StateFlow<NoticeSettings> = _settings.value
    val reminders: StateFlow<List<Reminder>> = _reminders.value
    /** What was told, the latest first. */
    val history: StateFlow<List<Notice>> = _history.value
    val told: StateFlow<Told> = _told.value

    fun settle(update: (NoticeSettings) -> NoticeSettings) = _settings.change(update)
    fun remember(update: (Told) -> Told) = _told.change(update)

    fun save(reminder: Reminder) = _reminders.change { all -> if (all.any { it.id == reminder.id }) all.map { if (it.id == reminder.id) reminder else it } else all + reminder }
    fun change(reminder: String, update: (Reminder) -> Reminder) = _reminders.change { all -> all.map { if (it.id == reminder) update(it).tidy(LocalDate.now()) else it } }
    fun delete(reminder: String) = _reminders.change { all -> all.filter { it.id != reminder } }

    fun add(notice: Notice) = _history.change { all -> (listOf(notice) + all.filter { it.id != notice.id }).take(LONGEST) }
    fun read(which: (Notice) -> Boolean) = _history.change { all -> all.map { if (!it.read && which(it)) it.copy(read = true) else it } }
    fun clear() = _history.change { emptyList() }

    /** What it says of the garden goes with the user; what they chose and wrote down themselves waits for them. */
    fun signedOut() {
        clear()
        _told.change { it.copy(controllers = emptyMap(), mowers = emptyMap(), later = emptyMap()) }
    }

    private companion object {
        const val LONGEST = 200
    }
}
