package dev.violet.music.core.update

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.violet.music.BuildConfig
import dev.violet.music.MainActivity
import dev.violet.music.R
import dev.violet.music.core.data.SettingsRepository
import dev.violet.music.core.playback.PlaybackCommands
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

private const val CHANNEL = "updates"
private const val NOTIFICATION_ID = 2001
private const val LAST_CHECK = "lastCheck"
private const val REJECTED = "rejected"
private const val NOTIFIED = "notified"
private const val CHECK_ON_OPEN_AFTER_MS = 12L * 60 * 60 * 1000

enum class UpdateStep { IDLE, CHECKING, CURRENT, DOWNLOADING, READY, INSTALLING, NO_CONNECTION, UNAVAILABLE, REJECTED, FAILED }

data class UpdateState(val step: UpdateStep = UpdateStep.IDLE, val version: String? = null) {
    val busy get() = step == UpdateStep.CHECKING || step == UpdateStep.DOWNLOADING || step == UpdateStep.INSTALLING
}

enum class UpdateRequest {
    /** Installs by itself, but never interrupts music or an open app. */
    BACKGROUND,

    /** Downloads and lets the listener choose when to install. */
    CHECK,
    INSTALL,
}

/** Finds, downloads and installs newer releases of this app. */
@Singleton
class AppUpdater @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val releases: ReleaseSource,
    private val installer: UpdateInstaller,
    private val settings: SettingsRepository,
) {
    private val mutableState = MutableStateFlow(UpdateState())
    val state = mutableState.asStateFlow()
    private val running = Mutex()
    private val memory = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val directory = File(context.cacheDir, "updates")

    /** Set by the activity. */
    @Volatile var appVisible = false

    /** Call when the app opens or was just replaced. */
    suspend fun start() {
        // A development build is signed with another key and could never be updated this way.
        if (BuildConfig.DEBUG) return
        withContext(Dispatchers.IO) { restore() }
        schedule(settings.autoUpdate.first())
    }

    suspend fun automatic(enabled: Boolean) {
        settings.autoUpdate(enabled)
        if (!BuildConfig.DEBUG) schedule(enabled)
    }

    private fun schedule(enabled: Boolean) {
        val overdue = System.currentTimeMillis() - memory.getLong(LAST_CHECK, 0) > CHECK_ON_OPEN_AFTER_MS
        if (enabled) UpdateJobService.schedule(context, now = overdue) else UpdateJobService.cancel(context)
    }

    /** Remembers a finished download across restarts and removes the ones already installed. */
    internal fun restore() {
        val files = directory.listFiles().orEmpty()
        val ready = files.filter { it.extension == "apk" && isNewerVersion(it.nameWithoutExtension, BuildConfig.VERSION_NAME) }
        if (!running.isLocked) (files.toList() - ready.toSet()).forEach { it.delete() }
        val version = ready.firstOrNull()?.nameWithoutExtension ?: return
        mutableState.compareAndSet(UpdateState(), UpdateState(UpdateStep.READY, version))
    }

    /** Returns true if a background request should be repeated soon. */
    suspend fun update(request: UpdateRequest): Boolean {
        if (!running.tryLock()) return false
        val before = mutableState.value
        try {
            mutableState.value = UpdateState(UpdateStep.CHECKING, before.version)
            return run(request)
        } catch (cancelled: CancellationException) {
            mutableState.value = before
            throw cancelled
        } catch (error: IOException) {
            val refused = error is ReleasesUnavailableException
            mutableState.value = UpdateState(if (refused) UpdateStep.UNAVAILABLE else UpdateStep.NO_CONNECTION)
            return request == UpdateRequest.BACKGROUND
        } catch (_: Exception) {
            mutableState.value = UpdateState(UpdateStep.FAILED)
            return false
        } finally {
            running.unlock()
        }
    }

    private suspend fun run(request: UpdateRequest): Boolean {
        val release = releases.latest()
        memory.edit().putLong(LAST_CHECK, System.currentTimeMillis()).apply()
        if (release == null || !isNewerVersion(release.version, BuildConfig.VERSION_NAME)) {
            withContext(Dispatchers.IO) { directory.deleteRecursively() }
            mutableState.value = UpdateState(UpdateStep.CURRENT)
            return false
        }
        val rejected = UpdateState(UpdateStep.REJECTED, release.version)
        if (request == UpdateRequest.BACKGROUND && memory.getString(REJECTED, null) == release.fileKey) {
            // The same file would only be downloaded and refused again.
            mutableState.value = rejected
            return false
        }
        val apk = File(directory, "${release.version}.apk")
        if (apk.length() != release.size) {
            mutableState.value = UpdateState(UpdateStep.DOWNLOADING, release.version)
            withContext(Dispatchers.IO) {
                directory.deleteRecursively()
                if (!directory.mkdirs()) throw IOException("Cannot save the update")
            }
            releases.download(release, apk)
        }
        if (!installer.accepts(apk)) {
            withContext(Dispatchers.IO) { apk.delete() }
            memory.edit().putString(REJECTED, release.fileKey).apply()
            mutableState.value = rejected
            return false
        }
        val ready = UpdateState(UpdateStep.READY, release.version)
        mutableState.value = ready
        when (request) {
            UpdateRequest.CHECK -> return false
            UpdateRequest.INSTALL -> Unit
            UpdateRequest.BACKGROUND -> {
                if (!installer.unattended) {
                    notifyReady(release.version)
                    return false
                }
                if (appVisible || withContext(Dispatchers.Main.immediate) { PlaybackCommands.playing() }) return true
            }
        }
        mutableState.value = ready.copy(step = UpdateStep.INSTALLING)
        installer.install(apk)
        return false
    }

    internal fun onInstallStatus(status: Intent) {
        val version = mutableState.value.version
        when (status.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                mutableState.value = UpdateState(UpdateStep.READY, version)
                val confirm = IntentCompat.getParcelableExtra(status, Intent.EXTRA_INTENT, Intent::class.java)
                if (appVisible && confirm != null) context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                else notifyReady(version)
            }
            PackageInstaller.STATUS_SUCCESS -> mutableState.value = UpdateState(UpdateStep.CURRENT)
            PackageInstaller.STATUS_FAILURE_ABORTED -> mutableState.value = UpdateState(UpdateStep.READY, version)
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                mutableState.value = UpdateState(UpdateStep.REJECTED, version)
            else -> mutableState.value = UpdateState(UpdateStep.FAILED, version)
        }
    }

    // Since Android 13 this shows only if notifications are allowed. Settings always show the update.
    @SuppressLint("NotificationPermission")
    private fun notifyReady(version: String?) {
        if (version == null || memory.getString(NOTIFIED, null) == version) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.updates), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).setAction("dev.violet.music.action.UPDATE"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        manager.notify(
            NOTIFICATION_ID,
            Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_mono)
                .setContentTitle(context.getString(R.string.update_ready, version))
                .setContentText(context.getString(R.string.update_notification))
                .setContentIntent(open).setAutoCancel(true).build(),
        )
        memory.edit().putString(NOTIFIED, version).apply()
    }
}
