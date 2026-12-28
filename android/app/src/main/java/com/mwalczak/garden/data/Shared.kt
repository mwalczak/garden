package com.mwalczak.garden.data

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat

/** The photos another app shares with this one; none when it is about something else. Files of this app aren't taken from others. */
fun sharedPhotos(intent: Intent, own: String): List<Uri> {
    // Opened from the list of recent apps, it is the same intent again.
    if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return emptyList()
    val sent = when (intent.action) {
        Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> emptyList()
    }
    return sent.filter { it.scheme == ContentResolver.SCHEME_CONTENT && it.authority?.startsWith(own) == false }.distinct()
}
