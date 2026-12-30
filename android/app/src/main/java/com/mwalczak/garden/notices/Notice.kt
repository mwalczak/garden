package com.mwalczak.garden.notices

import com.mwalczak.garden.data.Day
import kotlinx.serialization.Serializable

/** Where a notice leads. */
@Serializable
enum class Where { Start, /** Start on `day`. */ Day, Task, Tool, Irrigation, Version, Reminders }

/** Something the user was told, or is just being told. */
@Serializable
data class Notice(
    /** What it is about, the same each time it is worked out, so that nobody is told twice. */
    val id: String,
    val kind: NoticeKind,
    /** Null for the app itself. */
    val garden: String?,
    val title: String,
    val text: String,
    val where: Where = Where.Start,
    val day: Day? = null,
    /** The task, tool or reminder it is about. */
    val about: String? = null,
    /** When it was told, in milliseconds. */
    val at: Long = 0,
    val read: Boolean = false,
    /** What else is told with it, and so not again. */
    val with: List<String> = emptyList(),
) {
    val ids get() = with + id
    /** It can be marked done, or put off. */
    val canBeDone get() = where == Where.Task || where == Where.Reminders && about != null
}

/** A notice and when it is due. Without a notice there was nothing to say, and that is settled too. */
data class Planned(val ids: List<String>, /** In milliseconds. */ val at: Long, /** It makes no sense later. */ val until: Long, val notice: Notice?)
