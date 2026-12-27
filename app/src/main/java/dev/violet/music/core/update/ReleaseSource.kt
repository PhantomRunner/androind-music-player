package dev.violet.music.core.update

import dev.violet.music.BuildConfig
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val TIMEOUT_MS = 20_000
private const val MAX_RESPONSE_BYTES = 2L * 1024 * 1024

interface ReleaseSource {
    /** Null when nothing suitable has been published yet. */
    suspend fun latest(): AppRelease?

    /** Leaves [target] complete and checked, or throws [IOException]. */
    suspend fun download(release: AppRelease, target: File)
}

/** GitHub was reached but refused to answer, so the connection of the phone is fine. */
class ReleasesUnavailableException(code: Int) : IOException("HTTP $code")

/** The only code in the app that uses the network. It sends nothing about the listener. */
class GitHubReleases internal constructor(private val site: String, private val api: String) : ReleaseSource {
    @Inject constructor() : this("https://github.com", "https://api.github.com")

    /**
     * The API answers 60 times an hour per address, and a mobile network shares one address between many people.
     * Release files have no such limit, so the description attached to the release comes first.
     * A release made by hand has none and is looked up through the API.
     */
    override suspend fun latest(): AppRelease? {
        val repository = BuildConfig.UPDATE_REPOSITORY
        val json = read("$site/$repository/releases/latest/download/update.json")
            ?: read("$api/repos/$repository/releases/latest")
            ?: return null
        return try {
            parseRelease(json, repository, BuildConfig.FLAVOR)
        } catch (error: org.json.JSONException) {
            throw IOException(error)
        }
    }

    /** Null when there is no such page. */
    private suspend fun read(url: String): String? = withContext(Dispatchers.IO) {
        val connection = open(url)
        try {
            if (connection.responseCode == HttpURLConnection.HTTP_NOT_FOUND) return@withContext null
            connection.requireSuccess()
            val body = java.io.ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    body.write(buffer, 0, count)
                    if (body.size() > MAX_RESPONSE_BYTES) throw IOException("Response is too large")
                }
            }
            body.toString("UTF-8")
        } finally {
            connection.disconnect()
        }
    }

    override suspend fun download(release: AppRelease, target: File) = withContext(Dispatchers.IO) {
        val partial = File(target.parentFile, "${target.name}.part")
        val connection = open(release.url)
        try {
            connection.requireSuccess()
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            connection.inputStream.use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > release.size) throw IOException("File is larger than announced")
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (total != release.size || (release.sha256 != null && hash != release.sha256))
                throw IOException("File is damaged")
            if (!partial.renameTo(target)) throw IOException("Cannot save the update")
        } finally {
            partial.delete()
            connection.disconnect()
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = TIMEOUT_MS
        readTimeout = TIMEOUT_MS
        // GitHub rejects requests without this header.
        setRequestProperty("User-Agent", "android-app-updater")
    }

    private fun HttpURLConnection.requireSuccess() {
        if (responseCode != HttpURLConnection.HTTP_OK) throw ReleasesUnavailableException(responseCode)
    }
}
