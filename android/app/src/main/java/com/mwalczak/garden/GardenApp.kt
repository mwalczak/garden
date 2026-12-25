package com.mwalczak.garden

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.mwalczak.garden.data.Api
import com.mwalczak.garden.data.GardenStore
import com.mwalczak.garden.data.PendingPhoto
import com.mwalczak.garden.data.Pictures
import com.mwalczak.garden.data.Session
import com.mwalczak.garden.data.UploadWorker
import com.mwalczak.garden.data.Uploads
import com.mwalczak.garden.update.News
import com.mwalczak.garden.update.Releases
import com.mwalczak.garden.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** Holds what lives as long as the app. */
open class GardenApp : Application(), SingletonImageLoader.Factory {
    /** Tests put their own server here. */
    protected open val apiUrl: String = BuildConfig.API_URL
    protected open val build: Int = BuildConfig.BUILD
    protected open val latestReleaseUrl: String = Releases.LATEST
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val http = OkHttpClient.Builder().writeTimeout(60, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    lateinit var session: Session private set
    lateinit var api: Api private set
    lateinit var gardens: GardenStore private set
    lateinit var uploads: Uploads private set
    lateinit var updater: Updater private set
    lateinit var news: News private set

    override fun onCreate() {
        super.onCreate()
        session = Session(this)
        api = Api(apiUrl, http, session)
        gardens = GardenStore(filesDir, api)
        uploads = Uploads(File(filesDir, "uploads"), api::createPhoto) { waiting, photo -> gardens.photoSent(waiting.gardenId, photo) }
        updater = Updater(this, http, scope, build, latestReleaseUrl)
        news = News(this)
        scope.launch(Dispatchers.IO) { Pictures.clearOld(this@GardenApp) }
    }

    /** Sends waiting photos now, and has Android do it later if that fails or the app is closed. */
    fun sendPhotos() {
        if (uploads.pending.value.none { it.problem == null } || session.token == null) return
        UploadWorker.schedule(this)
        scope.launch { uploads.sendAll() }
    }

    fun savePhotos(photos: List<Pair<PendingPhoto, File>>) {
        photos.forEach { (photo, file) -> uploads.add(photo, file) }
        sendPhotos()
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
