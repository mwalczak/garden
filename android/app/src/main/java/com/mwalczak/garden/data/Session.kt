package com.mwalczak.garden.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Who is signed in, and which garden they looked at last. Kept in the app's private storage, left out of backups. */
class Session(context: Context) {
    private val store = context.getSharedPreferences("session", Context.MODE_PRIVATE)
    private val _user = MutableStateFlow(
        store.getString("user", null)?.takeIf { store.contains("token") }
            ?.let { runCatching { json.decodeFromString<User>(it) }.getOrNull() },
    )
    val user: StateFlow<User?> = _user

    val token: String? get() = store.getString("token", null)

    var gardenId: String?
        get() = store.getString("garden", null)
        set(value) = store.edit { putString("garden", value) }

    /** Whose notices are told: the user's, also when they have to sign in again, but not after they signed out. */
    val owner: String? get() = _user.value?.id ?: store.getString("last_user", null)?.takeIf { gardenId != null }

    /** Work is shown as a calendar rather than a list. */
    var calendar: Boolean
        get() = store.getBoolean("calendar", false)
        set(value) = store.edit { putBoolean("calendar", value) }

    /** Only the title of a month's works is shown in the calendar. */
    var worksFolded: Boolean
        get() = store.getBoolean("works_folded", false)
        set(value) = store.edit { putBoolean("works_folded", value) }

    /** The same for its work with a day, and for what happens in the sky. */
    var plannedFolded: Boolean
        get() = store.getBoolean("planned_folded", false)
        set(value) = store.edit { putBoolean("planned_folded", value) }
    var skyFolded: Boolean
        get() = store.getBoolean("sky_folded", false)
        set(value) = store.edit { putBoolean("sky_folded", value) }

    /** The species chosen last on this phone in a garden, the newest first. */
    fun recentSpecies(garden: String): List<String> = store.getString("recent_species_$garden", null).orEmpty().split(' ').filter { it.isNotEmpty() }
    fun usedSpecies(garden: String, id: String) = store.edit { putString("recent_species_$garden", (listOf(id) + (recentSpecies(garden) - id)).take(10).joinToString(" ")) }

    /** The plan is shown without the garden's sections. */
    var sectionsHidden: Boolean
        get() = store.getBoolean("sections_hidden", false)
        set(value) = store.edit { putBoolean("sections_hidden", value) }

    /** How many photos of the gallery are side by side. */
    var columns: Int
        get() = store.getInt("columns", 3)
        set(value) = store.edit { putInt("columns", value) }

    /** More contrast and larger buttons, for full sun. */
    var outdoor: Boolean
        get() = store.getBoolean("outdoor", false)
        set(value) = store.edit { putBoolean("outdoor", value) }

    private val _phases = MutableStateFlow(store.getBoolean("phases", true))
    /** The moon's phases are shown with the days, and not only where the town is chosen. */
    val phases: StateFlow<Boolean> = _phases

    fun pinPhases(on: Boolean) {
        store.edit { putBoolean("phases", on) }
        _phases.value = on
    }

    private val _start = MutableStateFlow(startOf(_user.value))
    /** How the user arranged the first screen; each user of the phone has their own. */
    val start: StateFlow<StartLayout> = _start

    private fun startOf(user: User?): StartLayout =
        user?.let { store.getString("start ${it.id}", null) }?.let { runCatching { json.decodeFromString<StartLayout>(it) }.getOrNull() }?.whole ?: StartLayout()

    fun arrange(layout: StartLayout) {
        val user = _user.value ?: return
        store.edit { if (layout == StartLayout()) remove("start ${user.id}") else putString("start ${user.id}", json.encodeToString(layout)) }
        _start.value = layout
    }

    /** Towns whose weather, sun and moon are looked at often, besides the garden's own. */
    var places: List<Place>
        get() = store.getString("places", null)?.let { runCatching { json.decodeFromString<List<Place>>(it) }.getOrNull() }.orEmpty()
        set(value) = store.edit { putString("places", json.encodeToString(value)) }

    fun start(token: String, user: User) {
        // Someone else's last garden is not theirs.
        val same = store.getString("last_user", null) == user.id
        store.edit {
            putString("token", token)
            putString("user", json.encodeToString(User.serializer(), user))
            putString("last_user", user.id)
            if (!same) remove("garden").remove("places")
        }
        _user.value = user
        _start.value = startOf(user)
    }

    fun end() {
        store.edit { remove("token").remove("user").remove("garden") }
        _user.value = null
    }

    /** The API no longer accepts `token`; the garden and the photos waiting to be sent stay for the next sign-in. */
    fun expired(token: String) {
        if (this.token != token) return
        store.edit { remove("token").remove("user") }
        _user.value = null
    }
}
