package com.mwalczak.garden.update

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import com.mwalczak.garden.data.json
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Keeps the app up to date from GitHub Releases, like the player app: it looks for a newer build while it is on the
 * screen, and a tap streams the APK straight into Android's installer. Android installs it only when it is signed with
 * the same key; from Android 12 on, usually without asking again.
 */
class Updater(
    private val context: Context,
    private val http: OkHttpClient,
    private val scope: CoroutineScope,
    build: Int,
    private val latestUrl: String,
    private val newsUrl: (build: Int) -> String = Releases::newsOf,
) {
    private val _state = MutableStateFlow(UpdateState(build))
    val state: StateFlow<UpdateState> = _state

    private var checkedAt: Long? = null
    private var release: Release? = null

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = onStatus(intent)
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(STATUS), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** Looks for a newer build now, and then every few minutes, until cancelled. */
    suspend fun watch() {
        while (true) {
            check()
            delay(CHECK_EVERY_MS)
        }
    }

    /** Asks GitHub for the newest build, unless it was asked a moment ago: it answers 60 times an hour. */
    private fun check() {
        val now = SystemClock.elapsedRealtime()
        val state = _state.value
        if (state.currentBuild == 0 || state.progress != null || checkedAt?.let { now - it < CHECK_AGAIN_MS } == true) return
        checkedAt = now
        scope.launch(Dispatchers.IO) {
            try {
                look()
            } catch (_: IOException) {
                // The next check need not wait.
                checkedAt = null
            }
        }
    }

    /** The newest build that can be downloaded, when it is newer than this app. */
    suspend fun look(): Release? = withContext(Dispatchers.IO) {
        if (_state.value.currentBuild == 0) return@withContext null
        val request = Request.Builder().url(latestUrl).header("Accept", "application/vnd.github+json").build()
        val latest = http.newCall(request).execute().use { if (it.isSuccessful) Releases.parse(it.body.string()) else null }
            ?: throw IOException("no release")
        release = latest
        _state.update { it.copy(latestBuild = latest.build) }
        latest.takeIf { it.build > _state.value.currentBuild }
    }

    /** What a newer build changes since the entry `known`, the latest first; empty when it can't be read. */
    suspend fun newsOf(build: Int, known: Int): List<NewsEntry> = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url(newsUrl(build)).build()).execute().use { json.decodeFromString<List<NewsEntry>>(it.body.string()) }.filter { it.id > known }.sortedByDescending { it.id }
        }.getOrDefault(emptyList())
    }

    fun install(activity: Activity) {
        val state = _state.value
        val target = release ?: return
        if (!state.available || state.progress != null) return
        if (!activity.packageManager.canRequestPackageInstalls()) {
            // Asked once, in the system's settings.
            _state.update { it.copy(message = "Zezwól na instalowanie z tej aplikacji, wróć tu i dotknij Aktualizuj jeszcze raz.") }
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${activity.packageName}".toUri()))
            return
        }
        _state.update { it.copy(message = null, progress = 0f) }
        scope.launch(Dispatchers.IO) { download(target) }
    }

    private fun failed(why: String?) = _state.update {
        it.copy(progress = null, message = "Aktualizacja się nie udała (${why ?: "nieznany błąd"}). Spróbuj ponownie.")
    }

    private fun download(target: Release) {
        val installer = context.packageManager.packageInstaller
        var sessionId = -1
        try {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(context.packageName)
            if (target.size > 0) params.setSize(target.size)
            if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                http.newCall(Request.Builder().url(target.apkUrl).build()).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val total = response.body.contentLength().takeIf { it > 0 } ?: target.size
                    session.openWrite(Releases.APK, 0, total).use { out ->
                        val input = response.body.byteStream()
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            done += n
                            if (total > 0) {
                                // Whole percents, so the screen isn't redrawn for every block.
                                _state.update { it.copy(progress = (done * 100 / total) / 100f) }
                            }
                        }
                        session.fsync(out)
                    }
                }
                val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val status = PendingIntent.getBroadcast(
                    context, sessionId, Intent(STATUS).setPackage(context.packageName), PendingIntent.FLAG_UPDATE_CURRENT or mutable,
                )
                session.commit(status.intentSender)
            }
        } catch (e: Exception) {
            if (sessionId >= 0) runCatching { installer.abandonSession(sessionId) }
            failed(e.message)
        }
    }

    private fun onStatus(intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (confirm != null) context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            // Android restarts the app as the new version.
            PackageInstaller.STATUS_SUCCESS -> _state.update { it.copy(message = "Zaktualizowano.") }
            // "Cancel": offer it again.
            PackageInstaller.STATUS_FAILURE_ABORTED -> _state.update { it.copy(progress = null, message = null) }
            else -> failed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
        }
    }

    private companion object {
        const val STATUS = "com.mwalczak.garden.INSTALL_STATUS"
        const val CHECK_EVERY_MS = 5 * 60 * 1000L
        const val CHECK_AGAIN_MS = 60 * 1000L
    }
}
