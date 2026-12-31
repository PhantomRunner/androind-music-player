package dev.violet.music.core.download

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Names neither the phone nor the listener. Some sites refuse requests without a browser-like name. */
internal const val DOWNLOAD_AGENT = "Mozilla/5.0 (Android) MusicPlayer"
private const val TIMEOUT_MS = 20_000
private const val MAX_REDIRECTS = 10
private val REDIRECTS = setOf(301, 302, 303, 307, 308)

/** Asks the server for the first bytes of a file to tell what the link leads to. */
class LinkInspector internal constructor(private val open: (String) -> HttpURLConnection) {
    @Inject constructor() : this({ URL(it).openConnection() as HttpURLConnection })

    /** Throws [DownloadException] when there is nothing to download. */
    suspend fun inspect(link: String): LinkPreview = withContext(Dispatchers.IO) {
        var url = link
        var insecure = false
        repeat(MAX_REDIRECTS) {
            currentCoroutineContext().ensureActive()
            val connection = open(url)
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.setRequestProperty("User-Agent", DOWNLOAD_AGENT)
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("Range", "bytes=0-${HEAD_BYTES - 1}")
                val code = connection.responseCode
                val next = if (code in REDIRECTS) connection.getHeaderField("Location") else null
                if (next != null) {
                    val target = URL(URL(url), next).toString()
                    if (target.startsWith("http://", ignoreCase = true)) insecure = true
                    url = secureLink(target) ?: throw DownloadException(DownloadProblem.REFUSED)
                    return@repeat
                }
                problemOf(code)?.let { throw DownloadException(it) }
                // The system follows redirects by itself but stops at plain HTTP, so then it gets the last address.
                return@withContext preview(connection, if (insecure) url else link, url)
            } catch (error: DownloadException) {
                throw error
            } catch (error: IOException) {
                throw DownloadException(DownloadProblem.NO_CONNECTION, error)
            } finally {
                connection.disconnect()
            }
        }
        throw DownloadException(DownloadProblem.REFUSED)
    }

    private fun preview(connection: HttpURLConnection, url: String, lastUrl: String): LinkPreview {
        val name = announcedName(connection.getHeaderField("Content-Disposition"), lastUrl)
        val kind = kindOf(connection.inputStream.use { it.readHead() }, name, connection.contentType)
        if (kind == FileKind.WEB_PAGE) throw DownloadException(DownloadProblem.WEB_PAGE)
        if (kind == FileKind.OTHER) throw DownloadException(DownloadProblem.UNSUPPORTED)
        val size =
            if (connection.responseCode == HttpURLConnection.HTTP_PARTIAL)
                connection.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
            else connection.contentLengthLong
        return LinkPreview(url, fileName(name, kind), kind, size?.takeIf { it > 0 })
    }
}

/** Null when the server agreed to send the file. */
internal fun problemOf(code: Int): DownloadProblem? = when (code) {
    HttpURLConnection.HTTP_OK, HttpURLConnection.HTTP_PARTIAL -> null
    HttpURLConnection.HTTP_NOT_FOUND, HttpURLConnection.HTTP_GONE -> DownloadProblem.NOT_FOUND
    HttpURLConnection.HTTP_UNAUTHORIZED, HttpURLConnection.HTTP_FORBIDDEN -> DownloadProblem.FORBIDDEN
    else -> DownloadProblem.REFUSED
}
