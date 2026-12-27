package com.mwalczak.garden.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable
enum class TrashKind { @SerialName("plant") Plant, @SerialName("photo") Photo }

/** A deleted plant or photo that can still be brought back. */
@Serializable
data class TrashItem(
    val id: String,
    val kind: TrashKind,
    /** What the plant is or was called, also the one in a photo. */
    val name: String? = null,
    val emoji: String? = null,
    /** Where the plant stood. */
    val area: String? = null,
    /** It was in the archive, and comes back there. */
    val archived: Boolean = false,
    val takenOn: Day? = null,
    val notes: String? = null,
    @Serializable(MomentAsDay::class) val deletedAt: LocalDate,
    /** The day it goes for good. */
    @Serializable(MomentAsDay::class) val goneAt: LocalDate,
)
