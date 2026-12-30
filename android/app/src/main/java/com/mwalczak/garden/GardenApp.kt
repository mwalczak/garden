package com.mwalczak.garden

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.toBitmap
import com.mwalczak.garden.data.Api
import com.mwalczak.garden.data.Documents
import com.mwalczak.garden.data.GardenCopy
import com.mwalczak.garden.data.GardenStore
import com.mwalczak.garden.data.HomeDevices
import com.mwalczak.garden.data.IconStore
import com.mwalczak.garden.data.LookAlikes
import com.mwalczak.garden.data.PendingPhoto
import com.mwalczak.garden.data.PhotoImport
import com.mwalczak.garden.data.Pictures
import com.mwalczak.garden.data.Session
import com.mwalczak.garden.data.ShownPhoto
import com.mwalczak.garden.data.UploadWorker
import com.mwalczak.garden.data.Uploads
import com.mwalczak.garden.data.WeatherStore
import com.mwalczak.garden.data.shownPhotos
import com.mwalczak.garden.data.wifiOf
import com.mwalczak.garden.notices.Notifier
import com.mwalczak.garden.update.News
import com.mwalczak.garden.update.Releases
import com.mwalczak.garden.update.Updater
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** Holds what lives as long as the app. */
open class GardenApp : Application(), SingletonImageLoader.Factory {
    /** Tests put their own server here. */
    protected open val apiUrl: String = BuildConfig.API_URL
    protected open val build: Int = BuildConfig.BUILD
    protected open val latestReleaseUrl: String = Releases.LATEST
    protected open fun newsUrl(build: Int): String = Releases.newsOf(build)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** For what isn't tied to a screen. */
    val background: CoroutineScope get() = scope
    private val http = OkHttpClient.Builder().writeTimeout(60, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    /** Photos shared from another app, until the import takes them. */
    val shared = MutableStateFlow<List<Uri>>(emptyList())

    lateinit var session: Session private set
    lateinit var api: Api private set
    lateinit var gardens: GardenStore private set
    lateinit var icons: IconStore private set
    lateinit var uploads: Uploads private set
    lateinit var lookAlikes: LookAlikes private set
    lateinit var photoImport: PhotoImport private set
    lateinit var updater: Updater private set
    lateinit var news: News private set
    lateinit var weather: WeatherStore private set
    lateinit var copy: GardenCopy private set
    lateinit var home: HomeDevices private set
    lateinit var notifier: Notifier private set
    /** The id of the notification that was touched, until its screen opens. */
    val touched = MutableStateFlow<String?>(null)

    protected open fun homeDevices() = HomeDevices(this, { wifiOf(this) })

    override fun onCreate() {
        super.onCreate()
        session = Session(this)
        api = Api(apiUrl, http, session)
        gardens = GardenStore(filesDir, api, ::sendWaiting)
        icons = IconStore(File(filesDir, "icons"), api)
        // After every loading of the garden, so that what failed is tried again.
        scope.launch { gardens.state.map { Triple(it.id, it.at, it.snapshot?.icons) }.distinctUntilChanged().collectLatest { (id, _, all) -> if (id != null && all != null) icons.fetch(id, all) } }
        uploads = Uploads(File(filesDir, "uploads"), api::createPhoto, { waiting, photo -> gardens.photoSent(waiting.gardenId, photo, waiting.event) }) { photo ->
            listOfNotNull(photo.taskId, photo.eventId, photo.occurrenceId, photo.harvestId).any { gardens.changes.new(it) != null }
        }
        lookAlikes = LookAlikes(File(cacheDir, "looks"), { gardens.state.value.snapshot?.let { shownPhotos(it, uploads.pending.value) }.orEmpty() }, ::thumbnail)
        photoImport = PhotoImport(this, scope, lookAlikes, save = uploads::add, send = ::sendWaiting)
        updater = Updater(this, http, scope, build, latestReleaseUrl, ::newsUrl)
        news = News(this)
        weather = WeatherStore(filesDir, api)
        copy = GardenCopy(this, scope, api)
        home = homeDevices()
        notifier = Notifier(this)
        // Work may have been done or moved, here or by others; a moment later, as changes come together.
        scope.launch { combine(gardens.state.map { it.snapshot }, gardens.changes.waiting, session.user) { a, b, c -> Triple(a, b, c) }.distinctUntilChanged().collectLatest { delay(2_000); notifier.run() } }
        scope.launch(Dispatchers.IO) { Pictures.clearOld(this@GardenApp); Documents.forget(this@GardenApp) }
        // What was fetched for a copy that the app was closed in the middle of.
        copy.stop()
        watchConnection()
    }

    /** Sends waiting changes and photos now, and has Android do it later if that fails or the app is closed. */
    fun sendWaiting() {
        if (uploads.pending.value.none { it.problem == null } && gardens.changes.waiting.value.none { it.problem == null } || session.token == null) return
        UploadWorker.schedule(this)
        scope.launch { sync() }
    }

    /** False: something is left because of the connection. Records go first, as photos may be of them. */
    suspend fun sync(): Boolean {
        val before = gardens.changes.waiting.value.size
        val all = gardens.changes.sendAll()
        // The server may have added to them, e.g. the next work of a repeating one.
        if (gardens.changes.waiting.value.size < before) gardens.refresh()
        return uploads.sendAll() && all
    }

    /** Catches up as soon as the phone has a connection again. */
    private fun watchConnection() {
        getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (gardens.state.value.problem != null) scope.launch { gardens.refresh() } else sendWaiting()
            }
        })
    }

    /** A small picture of a photo, whose pixels can be read; null when it can't be loaded. */
    private suspend fun thumbnail(shown: ShownPhoto): Bitmap? {
        val source: Any = if (shown.pending != null) uploads.file(shown.photo.id) else api.photoUrl(gardens.state.value.id.orEmpty(), shown.photo.id, small = true)
        val request = ImageRequest.Builder(this).data(source).size(320).allowHardware(false).build()
        return SingletonImageLoader.get(this).execute(request).image?.toBitmap()
    }

    fun savePhotos(photos: List<Pair<PendingPhoto, File>>) {
        photos.forEach { (photo, file) -> uploads.add(photo, file) }
        sendWaiting()
    }

    override fun newImageLoader(context: Context): ImageLoader {
        val pictures = http.newBuilder().addInterceptor { chain ->
            val request = chain.request()
            val token = session.token
            chain.proceed(
                if (token != null && api.owns(request.url.host)) {
                    request.newBuilder().header("Authorization", "Bearer $token").build()
                } else {
                    request
                },
            )
        }.build()
        return ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { pictures })) }
            .crossfade(true)
            .build()
    }
}
