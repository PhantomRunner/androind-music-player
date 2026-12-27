package dev.violet.music.core.playback

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession

private val carPackages = setOf(
    "com.google.android.projection.gearhead",
    "com.android.car.media",
    "com.android.car.carlauncher",
)

internal enum class PlaybackAccess {
    /** This app: everything, including the private queue protocol. */
    OWNER,

    /** Android itself, notification listeners such as watches, and car displays. */
    LIBRARY,

    /** Android 8 does not say which app sent a transport command. */
    PLAYBACK,
    NONE,
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun playbackAccess(context: Context, controller: MediaSession.ControllerInfo): PlaybackAccess = when {
    controller.uid == context.applicationInfo.uid && controller.packageName == context.packageName -> PlaybackAccess.OWNER
    controller.isTrusted -> PlaybackAccess.LIBRARY
    // The caller chooses the name it reports, so confirm that the name belongs to its process.
    controller.packageName in carPackages &&
        context.packageManager.getPackagesForUid(controller.uid)?.contains(controller.packageName) == true ->
        PlaybackAccess.LIBRARY
    controller.uid < 0 && controller.packageName == MediaSession.ControllerInfo.LEGACY_CONTROLLER_PACKAGE_NAME ->
        PlaybackAccess.PLAYBACK
    else -> PlaybackAccess.NONE
}
