package dev.violet.music.core.update

import org.json.JSONObject

private val versionPattern = Regex("""v?(\d{1,6}(?:\.\d{1,6}){0,3})""")
private const val MAX_APK_BYTES = 200L * 1024 * 1024

/** A published build. [sha256] is null for files that GitHub has no checksum for. */
data class AppRelease(val version: String, val url: String, val size: Long, val sha256: String?) {
    /** Changes when the author replaces the file inside the same release. */
    val fileKey get() = "$version:$size:$sha256"
}

/**
 * Null when the release has no APK of this [edition] or its tag is not a plain version.
 * The file name must contain the edition as a word, as in local-music-standard-v1.3.0.apk.
 */
internal fun parseRelease(json: String, repository: String, edition: String): AppRelease? {
    val release = JSONObject(json)
    if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null
    val version = versionPattern.matchEntire(release.optString("tag_name"))?.groupValues?.get(1) ?: return null
    val assets = release.optJSONArray("assets") ?: return null
    return (0 until assets.length()).map(assets::getJSONObject).firstNotNullOfOrNull { asset ->
        val url = asset.optString("browser_download_url")
        val name = asset.optString("name")
        val size = asset.optLong("size")
        // Only a file of this repository, whatever the response says.
        if (!url.startsWith("https://github.com/$repository/releases/download/") ||
            !name.endsWith(".apk") || edition !in name.split('-', '.') || size !in 1..MAX_APK_BYTES
        ) null
        else AppRelease(version, url, size, asset.optString("digest").takeIf { it.startsWith("sha256:") }?.drop(7)?.lowercase())
    }
}

internal fun isNewerVersion(candidate: String, installed: String): Boolean {
    fun parts(value: String) = versionPattern.matchEntire(value)?.groupValues?.get(1)?.split('.')?.map(String::toInt)
    val new = parts(candidate) ?: return false
    val old = parts(installed) ?: return false
    for (index in 0 until maxOf(new.size, old.size)) {
        val difference = new.getOrElse(index) { 0 } - old.getOrElse(index) { 0 }
        if (difference != 0) return difference > 0
    }
    return false
}
