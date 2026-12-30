package com.mwalczak.garden.notices

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mwalczak.garden.GardenApp
import com.mwalczak.garden.MainActivity
import com.mwalczak.garden.R
import com.mwalczak.garden.data.HomeDevice
import com.mwalczak.garden.data.HomeReading
import com.mwalczak.garden.data.MowerReading
import com.mwalczak.garden.data.Snapshot
import com.mwalczak.garden.data.namesOf
import com.mwalczak.garden.data.withAll
import com.mwalczak.garden.data.withoutReminders
import com.mwalczak.garden.data.withoutSky
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tells the user what they asked for, also when the app is closed. Everything is worked out on the phone: an alarm wakes it when the
 * next notice is due, and from time to time it asks for what may have changed on the server, in the forecast and at home.
 */
class Notifier(private val app: GardenApp) {
    private val one = Mutex()
    /** Devices are read by one at a time, so that nothing is told twice. */
    private val home = Mutex()
    private var kept: NoticeStore? = null
    private val phone = app.getSharedPreferences("notices", Context.MODE_PRIVATE)
    private val system = NotificationManagerCompat.from(app)

    /** Of the user of the phone; null when nobody is signed in. */
    val store: NoticeStore?
        @Synchronized get() = app.session.owner?.let { user -> kept?.takeIf { it.user == user } ?: NoticeStore(File(app.filesDir, "notices"), user).also { kept = it } }

    /** Android lets it show them. */
    val allowed get() = system.areNotificationsEnabled()

    /** Tells what is due, takes back what is no longer true, and sets the alarm for what comes next. */
    suspend fun run(now: Long = System.currentTimeMillis()): Unit = one.withLock {
        val store = store
        val settings = store?.settings?.value
        if (store == null || settings?.on != true) {
            setAlarm(null)
            schedule(null)
            if (store == null) system.cancelAll()
            return
        }
        val zone = ZoneId.systemDefault()
        var next = Long.MAX_VALUE
        val known = gardens(store).associateWith { knownOf(it) }
        for ((garden, facts) in known) {
            val planner = Planner(settings, facts, store.reminders.value, store.told.value.sent.keys, now, zone)
            val (due, ahead) = planner.all().partition { it.at <= now }
            for (planned in due) {
                planned.notice?.let { tell(store, it.copy(at = now)) }
                store.remember { told -> told.copy(sent = told.sent + planned.ids.associateWith { now }) }
            }
            next = minOf(next, ahead.minOfOrNull { it.at } ?: Long.MAX_VALUE, planner.looks().minOrNull() ?: Long.MAX_VALUE)
        }
        for ((id, at) in store.told.value.later) {
            val notice = store.history.value.firstOrNull { it.id == id }
            if (at > now && notice != null) {
                next = minOf(next, at)
                continue
            }
            store.remember { it.copy(later = it.later - id) }
            if (notice != null && holds(notice, known[notice.garden]?.snapshot, store)) tell(store, notice.copy(at = now, read = false))
        }
        // What was done or given up in the meantime isn't left hanging.
        for (shown in system.activeNotifications) {
            val notice = store.history.value.firstOrNull { it.id == shown.tag } ?: continue
            if (!holds(notice, known[notice.garden]?.snapshot, store)) system.cancel(shown.tag, ID)
        }
        store.remember { told -> told.copy(sent = told.sent.filterValues { now - it < Duration.ofDays(400).toMillis() }) }
        setAlarm(next.takeIf { it != Long.MAX_VALUE })
        schedule(settings)
    }

    private fun gardens(store: NoticeStore): Set<String> = store.settings.value.gardens.keys + store.reminders.value.map { it.garden }

    private suspend fun knownOf(garden: String): Known {
        val snapshot = app.gardens.known(garden)?.withAll(app.gardens.changes.waiting.value)?.withoutReminders()?.withoutSky()
        val weather = snapshot?.garden?.location?.let { app.weather.known(garden, it) }
        val hours = snapshot?.equipment.orEmpty().mapNotNull { one -> app.home.mower(garden, one.id).state.value.reading?.known?.cuttingHours?.let { one.id to it } }.toMap()
        return Known(garden, snapshot, weather, hours)
    }

    /** Whether it is still to be done. */
    private fun holds(notice: Notice, snapshot: Snapshot?, store: NoticeStore): Boolean = when (notice.where) {
        Where.Task -> snapshot == null || snapshot.tasks.any { it.id == notice.about && it.doneOn == null && it.dueOn == notice.day }
        Where.Reminders -> store.reminders.value.any { it.id == notice.about && !it.paused && notice.day !in it.done && notice.day !in it.skipped }
        else -> true
    }

    private fun tell(store: NoticeStore, notice: Notice) {
        store.add(notice)
        show(notice, store)
    }

    /** Told at once, or after the quiet hours. */
    private fun tellHeard(store: NoticeStore, notice: Notice, choice: Choice) {
        val time = Instant.ofEpochMilli(notice.at).atZone(ZoneId.systemDefault())
        val quiet = if (choice.loud) 0 else store.settings.value.quietFor(time.hour * 60 + time.minute)
        if (quiet == 0) return tell(store, notice)
        store.add(notice)
        store.remember { it.copy(later = it.later + (notice.id to time.plusMinutes(quiet.toLong()).toInstant().toEpochMilli())) }
    }

    private fun show(notice: Notice, store: NoticeStore) {
        if (!allowed) return
        channels()
        val open = Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(uriOf(notice.id)).putExtra(NOTICE, notice.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val built = NotificationCompat.Builder(app, notice.kind.group.name)
            .setSmallIcon(R.drawable.ic_notice).setColor(GREEN).setContentTitle(notice.title).setContentText(notice.text).setStyle(NotificationCompat.BigTextStyle().bigText(notice.text))
            .setContentIntent(PendingIntent.getActivity(app, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true).setWhen(notice.at).setShowWhen(true)
            .setCategory(if (notice.kind == NoticeKind.Own || notice.where == Where.Task) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS)
        // Which garden, only where there is more than one.
        if (gardens(store).size > 1) notice.garden?.let { names[it] }?.let(built::setSubText)
        if (notice.canBeDone) {
            built.addAction(0, "Wykonano", action(DONE, notice.id))
            built.addAction(0, "Przypomnij za godzinę", action(LATER, notice.id))
        }
        try {
            system.notify(notice.id, ID, built.build())
        } catch (_: SecurityException) {
            // Forbidden a moment ago; it stays in the history.
        }
    }

    /** The names of gardens, as they were last seen. */
    private val names get() = app.gardens.state.value.snapshot?.garden?.let { mapOf(it.id to it.name) }.orEmpty() + heard
    private val heard = HashMap<String, String>()

    private fun uriOf(id: String) = "garden-notice:${android.net.Uri.encode(id)}".toUri()

    private fun action(what: String, id: String): PendingIntent =
        PendingIntent.getBroadcast(app, 0, Intent(app, NoticeReceiver::class.java).setAction(what).setData(uriOf(id)).putExtra(NOTICE, id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun channels() = system.createNotificationChannelsCompat(
        NoticeGroup.entries.map { group ->
            // Warnings and what has its hour may also appear over other apps.
            val high = group == NoticeGroup.Own || group == NoticeGroup.Weather
            NotificationChannelCompat.Builder(group.name, if (high) NotificationManagerCompat.IMPORTANCE_HIGH else NotificationManagerCompat.IMPORTANCE_DEFAULT).setName(group.label).build()
        },
    )

    /** Done, from the notification or from the app: only this day of it. */
    suspend fun done(id: String) {
        val store = store ?: return
        val notice = store.history.value.firstOrNull { it.id == id } ?: return
        val about = notice.about ?: return
        if (notice.where == Where.Task) app.gardens.completeIn(notice.garden ?: return, about) else notice.day?.let { day -> store.change(about) { it.copy(done = it.done + day) } }
        gone(store, id)
        run()
    }

    /** Told again in an hour; the other days of it stay as they were. */
    suspend fun later(id: String, now: Long = System.currentTimeMillis()) {
        val store = store ?: return
        val notice = store.history.value.firstOrNull { it.id == id } ?: return
        val at = now + Duration.ofHours(1).toMillis()
        if (notice.where == Where.Reminders) notice.day?.let { day -> store.change(notice.about ?: return) { it.copy(moved = it.moved + (day to at)) } }
        else store.remember { it.copy(later = it.later + (id to at)) }
        gone(store, id)
        run()
    }

    private fun gone(store: NoticeStore, id: String) {
        store.read { it.id == id }
        system.cancel(id, ID)
    }

    /** Seen by the user in the app. */
    fun read(which: (Notice) -> Boolean) {
        val store = store ?: return
        store.history.value.filter { !it.read && which(it) }.forEach { system.cancel(it.id, ID) }
        store.read(which)
    }

    /** Nothing about the garden stays on the phone, nor among its notifications. */
    suspend fun signedOut() {
        store?.signedOut()
        system.cancelAll()
    }

    // ---- What may have changed elsewhere.

    /** Asks for what is needed and old by now. */
    suspend fun refresh() {
        val store = store ?: return
        val settings = store.settings.value
        if (!settings.on) return
        if (settings.wants { it == NoticeKind.Version }) checkVersion(store)
        for (garden in gardens(store)) {
            val wanted = settings.of(garden).choices.filterValues { it.mode != Mode.Off }.keys
            try {
                if (wanted.any { it.group == NoticeGroup.Work || it.group == NoticeGroup.Equipment || it.group == NoticeGroup.Calendar }) app.gardens.freshen(garden, GARDEN_AGE)
            } catch (e: Exception) {
                // What is known of it is still told.
                if (e is CancellationException) throw e
            }
            app.gardens.known(garden)?.let { heard[garden] = it.garden.name }
            refreshWeather(garden, settings)
        }
    }

    private suspend fun refreshWeather(garden: String, settings: NoticeSettings) {
        if (settings.of(garden).choices.any { (kind, choice) -> kind.group == NoticeGroup.Weather && choice.mode != Mode.Off }) app.gardens.known(garden)?.garden?.location?.let { app.weather.known(garden, it, WEATHER_AGE) }
    }

    /** Before something is told at its hour, the forecast is looked at again, if it can be quickly. */
    suspend fun wake() {
        val store = store ?: return
        withTimeoutOrNull(6.seconds) { gardens(store).forEach { refreshWeather(it, store.settings.value) } }
        run()
    }

    private suspend fun checkVersion(store: NoticeStore) {
        val new = try {
            app.updater.look() ?: return
        } catch (_: IOException) {
            return
        }
        // Once for the phone, whoever uses it.
        if (phone.getInt(VERSION, 0) >= new.build) return
        val news = app.updater.newsOf(new.build, app.news.entries.first().id)
        phone.edit { putInt(VERSION, new.build) }
        val notice = Notice("version ${new.build}", NoticeKind.Version, null, "📦 Nowa wersja aplikacji: 1.${new.build}", news.joinToString("\n") { "• ${it.title}" }.ifEmpty { "Dotknij, aby zobaczyć, co się zmieniło." }, Where.Version, about = "${new.build}", at = System.currentTimeMillis())
        one.withLock { tellHeard(store, notice, store.settings.value.choice("", NoticeKind.Version)) }
    }

    /** Reads the devices at home, when the phone is there, and tells what changed since the last time. */
    suspend fun lookHome(): Unit = home.withLock {
        val store = store ?: return
        val settings = store.settings.value
        if (!atHome(settings)) return
        for (garden in gardens(store)) {
            val wanted = settings.of(garden).choices.filter { (kind, choice) -> kind.atHome && choice.mode != Mode.Off }
            val snapshot = app.gardens.known(garden) ?: continue
            if (wanted.keys.any { it.group == NoticeGroup.Watering }) readAtHome(store, app.home.rainBird(garden), "rainbird $garden")?.let { now -> one.withLock {
                val before = store.told.value.controllers[garden]
                val links = app.home.store.links(garden)
                fun stations(of: List<Int>?) = of.orEmpty().joinToString(", ") { station -> snapshot.namesOf(links[station].orEmpty()).joinToString(", ").ifEmpty { "sekcja $station" } }
                for (kind in changes(before, now).filter { it in wanted }) {
                    val text = when (kind) {
                        NoticeKind.WateringStarted -> stations(now.active)
                        NoticeKind.WateringEnded -> stations(before?.active)
                        else -> now.delayDays?.takeIf { it > 0 }?.let { "Jeszcze ${if (it == 1) "1 dzień" else "$it dni"}" } ?: "Czujnik deszczu jest mokry"
                    }
                    tellHome(store, garden, kind, text, now.at, wanted.getValue(kind), Where.Irrigation)
                }
                // Only after it was told, as Android may stop this at any moment.
                store.remember { it.copy(controllers = it.controllers + (garden to now)) }
            } }
            val mowers = wanted.keys.any { it.group == NoticeGroup.Mower }
            for (tool in snapshot.equipment) if (mowers || tool.id in bladesOf(settings, garden)) {
                val key = "mower $garden ${tool.id}"
                val now: MowerReading = readAtHome(store, app.home.mower(garden, tool.id), key)?.one ?: continue
                one.withLock {
                    val new = changes(store.told.value.mowers[key], now).filter { it in wanted }
                    // One way back to the station is one message.
                    for (kind in new) if (kind != NoticeKind.Docked || NoticeKind.MowingEnded !in new) {
                        tellHome(store, garden, kind, listOfNotNull(tool.name, now.state.label, now.battery?.let { "bateria $it%" }).joinToString(" · "), now.at, wanted.getValue(kind), Where.Tool, tool.id)
                    }
                    if (now.sure) store.remember { it.copy(mowers = it.mowers + (key to now)) }
                }
            }
        }
    }

    /** Mowers whose blades are counted by their hours, which only they know. */
    private fun bladesOf(settings: NoticeSettings, garden: String) = if (settings.choice(garden, NoticeKind.Blades).mode == Mode.Off) emptySet() else settings.of(garden).blades.keys
    private fun atHome(settings: NoticeSettings) = settings.wants { it.atHome } || settings.on && settings.gardens.keys.any { bladesOf(settings, it).isNotEmpty() }

    private fun tellHome(store: NoticeStore, garden: String, kind: NoticeKind, text: String, at: Long, choice: Choice, where: Where, about: String? = null) {
        val time = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
        tellHeard(store, Notice("${kind.name} $garden ${about.orEmpty()} $at", kind, garden, "${kind.icon} ${kind.label}", "$text · odczyt ${clock(time.hour * 60 + time.minute)}", where, LocalDate.from(time), about, at), choice)
    }

    /** A new reading, or null when there is none now. */
    private suspend fun <R : HomeReading> readAtHome(store: NoticeStore, device: HomeDevice<R>, key: String): R? {
        val before = device.state.value
        if (!before.connected || before.refused || (before.reading?.at ?: 0) < (store.told.value.refused[key] ?: 0)) return null
        device.read()
        val state = device.state.value
        if (state.refused) store.remember { it.copy(refused = it.refused + (key to System.currentTimeMillis())) }
        return state.reading?.takeIf { state.problem == null && it.at != before.reading?.at }
    }

    // ---- When to wake.

    private fun setAlarm(at: Long?) {
        val alarms = app.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(app, 0, Intent(app, NoticeReceiver::class.java).setAction(CHECK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        when {
            at == null -> alarms.cancel(intent)
            Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms() -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
            else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        }
    }

    private fun schedule(settings: NoticeSettings?) {
        val online = settings?.wants { it != NoticeKind.Own && !it.atHome } == true
        val home = settings != null && atHome(settings)
        // Most of the time there is nothing to take back, and this runs after every change in the garden.
        if (!online && !home && !phone.getBoolean(SCHEDULED, false)) return
        phone.edit { putBoolean(SCHEDULED, online || home) }
        val work = WorkManager.getInstance(app)
        fun every(minutes: Long, name: String, network: NetworkType, wanted: Boolean) {
            if (!wanted) work.cancelUniqueWork(name) else work.enqueueUniquePeriodicWork(
                name, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<NoticeWorker>(minutes, TimeUnit.MINUTES).setConstraints(Constraints.Builder().setRequiredNetworkType(network).build()).addTag(name).build(),
            )
        }
        every(60, ONLINE, NetworkType.CONNECTED, online)
        // As often as Android lets.
        every(15, HOME, NetworkType.UNMETERED, home)
    }

    companion object {
        /** The id of the notice that was touched. */
        const val NOTICE = "notice"
        const val CHECK = "com.mwalczak.garden.CHECK_NOTICES"
        const val DONE = "com.mwalczak.garden.NOTICE_DONE"
        const val LATER = "com.mwalczak.garden.NOTICE_LATER"
        const val HOME = "notices at home"
        const val ONLINE = "notices"
        private const val VERSION = "version"
        private const val SCHEDULED = "scheduled"
        /** They are told apart by their tags. */
        private const val ID = 1
        private const val GREEN = 0xFF24432F.toInt()
        private val GARDEN_AGE = Duration.ofHours(3).toMillis()
        private val WEATHER_AGE = Duration.ofHours(1)
    }
}

/** Wakes at the time of the next notice, after the phone was restarted or its clock changed, and when something is touched in a notification. */
class NoticeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as GardenApp
        val id = intent.getStringExtra(Notifier.NOTICE)
        val result = goAsync()
        app.background.launch {
            try {
                when (intent.action) {
                    Notifier.DONE -> id?.let { app.notifier.done(it) }
                    Notifier.LATER -> id?.let { app.notifier.later(it) }
                    else -> app.notifier.wake()
                }
            } finally {
                result?.finish()
            }
        }
    }
}

/** Asks from time to time for what may have changed. */
class NoticeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val notifier = (applicationContext as GardenApp).notifier
        if (Notifier.HOME in tags) notifier.lookHome() else notifier.refresh()
        notifier.run()
        return Result.success()
    }
}
