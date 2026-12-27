package dev.violet.music.core.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface UpdateInstaller {
    /** Whether Android can install without asking, once the app is allowed to install at all. */
    val unattended: Boolean

    /** Whether the file is a later build of this app by the same author. */
    suspend fun accepts(apk: File): Boolean

    /** The outcome arrives at [UpdateReceiver]. A successful update ends this process. */
    suspend fun install(apk: File)
}

class PackageUpdateInstaller @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : UpdateInstaller {
    override val unattended = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    override suspend fun accepts(apk: File): Boolean = withContext(Dispatchers.IO) {
        val candidate = context.packageManager.getPackageArchiveInfo(apk.path, SIGNERS) ?: return@withContext false
        val installed = context.packageManager.getPackageInfo(context.packageName, SIGNERS)
        val signers = candidate.signers()
        candidate.packageName == context.packageName &&
            PackageInfoCompat.getLongVersionCode(candidate) > PackageInfoCompat.getLongVersionCode(installed) &&
            // Some devices cannot read the signers of a file. Android checks them again during installation.
            (signers.isEmpty() || signers.containsAll(installed.signers()))
    }

    override suspend fun install(apk: File) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        for (old in installer.mySessions) runCatching { installer.abandonSession(old.sessionId) }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { output ->
                    apk.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                // Android adds the outcome to this intent, so it has to be mutable. It names its receiver.
                val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val status = Intent(context, UpdateReceiver::class.java).setAction(UpdateReceiver.ACTION_STATUS)
                session.commit(
                    PendingIntent.getBroadcast(context, id, status, PendingIntent.FLAG_UPDATE_CURRENT or mutable).intentSender
                )
            }
        } catch (error: Exception) {
            runCatching { installer.abandonSession(id) }
            throw error
        }
    }

    private companion object {
        // Before Android 13 a file's certificates are read only when the older flag is present too.
        @Suppress("DEPRECATION")
        val SIGNERS = PackageManager.GET_SIGNATURES or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0
    }
}

@Suppress("DEPRECATION")
private fun PackageInfo.signers(): Set<Signature> {
    val current = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) signingInfo?.apkContentsSigners else null
    return (current ?: signatures).orEmpty().toSet()
}
