package com.mwalczak.garden.update

import com.mwalczak.garden.data.json
import kotlinx.serialization.Serializable

/** Whether a newer build is on GitHub, and how installing it is going. */
data class UpdateState(
    /** Build number of this app; 0 for local builds, which never update. */
    val currentBuild: Int,
    /** Build number of the newest release; 0 when unknown. */
    val latestBuild: Int = 0,
    /** 0 to 1 while downloading. */
    val progress: Float? = null,
    /** Shown instead of the usual text, e.g. after an error. */
    val message: String? = null,
) {
    val available get() = currentBuild > 0 && latestBuild > currentBuild
}

data class Release(val build: Int, val apkUrl: String, val size: Long)

object Releases {
    const val LATEST = "https://api.github.com/repos/mwalczak/garden/releases/latest"
    const val APK = "garden.apk"

    /** The log of changes as it was in a build. */
    fun newsOf(build: Int) = "https://raw.githubusercontent.com/mwalczak/garden/build-$build/android/app/src/main/assets/changelog.json"

    @Serializable
    private data class Asset(val name: String, val browserDownloadUrl: String, val size: Long = -1)

    @Serializable
    private data class Answer(val tagName: String = "", val assets: List<Asset> = emptyList())

    /** "build-12" → 12, anything else → 0. */
    fun buildOf(tag: String): Int = if (tag.startsWith("build-")) tag.removePrefix("build-").toIntOrNull() ?: 0 else 0

    /** Reads GitHub's "latest release" answer; null when it has no APK for us. */
    fun parse(answer: String): Release? {
        val release = runCatching { json.decodeFromString<Answer>(answer) }.getOrNull() ?: return null
        val build = buildOf(release.tagName)
        val apk = release.assets.firstOrNull { it.name == APK }
        return if (build == 0 || apk == null) null else Release(build, apk.browserDownloadUrl, apk.size)
    }
}
