package dev.violet.music.core.download

import android.app.DownloadManager
import android.content.Context
import android.database.Cursor
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject

private const val DIRECTORY = "downloads"

/** Moves the bytes. Goes on while the app is closed and shows the progress in a notification. */
interface SystemDownloads {
    data class Progress(
        val step: DownloadStep,
        val received: Long = 0,
        val total: Long? = null,
        val problem: DownloadProblem? = null,
    )

    /** Holds unfinished files. No player or gallery looks here. */
    val directory: File

    fun start(url: String, title: String, file: String, wifiOnly: Boolean): Long

    /** [DownloadStep.SAVING] means that every byte has arrived. A number that is missing was cancelled outside the app. */
    fun progress(): Map<Long, Progress>

    fun remove(id: Long)
}

class AndroidDownloads @Inject constructor(@param:ApplicationContext private val context: Context) : SystemDownloads {
    private val manager get() = context.getSystemService(DownloadManager::class.java)

    override val directory: File
        get() = context.getExternalFilesDir(DIRECTORY) ?: throw IOException("Storage is not available")

    override fun start(url: String, title: String, file: String, wifiOnly: Boolean): Long =
        manager.enqueue(
            DownloadManager.Request(url.toUri())
                .setTitle(title)
                .addRequestHeader("User-Agent", DOWNLOAD_AGENT)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .setAllowedOverMetered(!wifiOnly)
                .setDestinationInExternalFilesDir(context, DIRECTORY, file)
        )

    override fun progress(): Map<Long, SystemDownloads.Progress> {
        val cursor = manager.query(DownloadManager.Query()) ?: throw IOException("Downloads are not available")
        return cursor.use {
            buildMap { while (it.moveToNext()) put(it.number(DownloadManager.COLUMN_ID), it.progress()) }
        }
    }

    private fun Cursor.progress(): SystemDownloads.Progress {
        val step = when (number(DownloadManager.COLUMN_STATUS).toInt()) {
            DownloadManager.STATUS_RUNNING -> DownloadStep.LOADING
            DownloadManager.STATUS_SUCCESSFUL -> DownloadStep.SAVING
            DownloadManager.STATUS_FAILED -> DownloadStep.FAILED
            else -> DownloadStep.WAITING
        }
        return SystemDownloads.Progress(
            step,
            number(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR),
            number(DownloadManager.COLUMN_TOTAL_SIZE_BYTES).takeIf { it > 0 },
            if (step == DownloadStep.FAILED) systemProblem(number(DownloadManager.COLUMN_REASON).toInt()) else null,
        )
    }

    private fun Cursor.number(column: String) = getLong(getColumnIndexOrThrow(column))

    override fun remove(id: Long) {
        manager.remove(id)
    }
}

/** The reason is either an HTTP answer or a constant of [DownloadManager]. */
internal fun systemProblem(reason: Int): DownloadProblem = when (reason) {
    in 400..599 -> problemOf(reason) ?: DownloadProblem.REFUSED
    DownloadManager.ERROR_CANNOT_RESUME -> DownloadProblem.INTERRUPTED
    DownloadManager.ERROR_HTTP_DATA_ERROR -> DownloadProblem.NO_CONNECTION
    DownloadManager.ERROR_INSUFFICIENT_SPACE -> DownloadProblem.NO_SPACE
    DownloadManager.ERROR_TOO_MANY_REDIRECTS, DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> DownloadProblem.REFUSED
    else -> DownloadProblem.FAILED
}
