package com.mwalczak.garden.notices

import com.mwalczak.garden.data.MowerReading
import com.mwalczak.garden.data.MowerState
import com.mwalczak.garden.data.RainBirdReading

// What happened between two readings of a device. Only what the device itself says counts: neither silence nor time tells that
// something has ended.

/** After a longer break it isn't known when it happened, so nothing is told. */
private const val BREAK = 3 * 60 * 60 * 1000L

fun changes(before: RainBirdReading?, now: RainBirdReading): Set<NoticeKind> {
    if (before == null || now.at - before.at !in 0..BREAK) return emptySet()
    val (then, active) = before.active to now.active
    return buildSet {
        if (then != null && active != null) {
            if (then.isEmpty() && active.isNotEmpty()) add(NoticeKind.WateringStarted)
            // From one station to the next, the cycle goes on.
            if (then.isNotEmpty() && active.isEmpty()) add(NoticeKind.WateringEnded)
        }
        if (before.delayDays == 0 && (now.delayDays ?: 0) > 0 || before.rain == false && now.rain == true) add(NoticeKind.RainHold)
    }
}

private val AWAY = setOf(MowerState.Mowing, MowerState.Returning, MowerState.Leaving, MowerState.Stopped, MowerState.Failed)
private val WAITING = setOf(MowerState.Scheduled, MowerState.Parked, MowerState.Rested, MowerState.Limit, MowerState.Frost)

/** Whether the gateway hears the mower, so that its state is of now. */
val MowerReading.sure get() = online != false && state != MowerState.Unknown

fun changes(before: MowerReading?, now: MowerReading): Set<NoticeKind> {
    if (before == null || !now.sure || now.at - before.at !in 0..BREAK || before.state == now.state) return emptySet()
    return buildSet {
        if (before.state in AWAY && (now.state in WAITING || now.state == MowerState.Charging)) add(NoticeKind.Docked)
        // After charging it either goes out again or waits, and only then its work is done.
        if ((before.state in AWAY || before.state == MowerState.Charging) && now.state in WAITING) add(NoticeKind.MowingEnded)
        if (now.state == MowerState.Stopped) add(NoticeKind.MowerStuck)
        if (now.state == MowerState.Failed) add(NoticeKind.MowerFailed)
    }
}
