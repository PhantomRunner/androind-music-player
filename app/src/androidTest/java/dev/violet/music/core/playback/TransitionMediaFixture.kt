package dev.violet.music.core.playback

import android.app.Instrumentation
import android.content.ContentValues
import android.media.MediaCodecList
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout

internal class TransitionMediaFixture private constructor(
    val uri: Uri,
    private val remove: () -> Unit,
) : AutoCloseable {
    override fun close() = remove()

    companion object {
        val volume: String
            get() = if (Build.VERSION.SDK_INT >= 29) MediaStore.VOLUME_EXTERNAL_PRIMARY else "external"

        suspend fun publish(instrumentation: Instrumentation, name: String): TransitionMediaFixture {
            val format = if (hasPlatformFlacDecoder()) FixtureFormat("flac", "audio/flac")
                else FixtureFormat("mp3", "audio/mpeg")
            return if (Build.VERSION.SDK_INT >= 29) publishScoped(instrumentation, name, format)
            else publishLegacy(instrumentation, name, format)
        }

        @androidx.annotation.RequiresApi(29)
        private fun publishScoped(
            instrumentation: Instrumentation, name: String, format: FixtureFormat,
        ): TransitionMediaFixture {
            val resolver = instrumentation.targetContext.contentResolver
            val collection = MediaStore.Audio.Media.getContentUri(volume)
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, "Violet transition fixture ${UUID.randomUUID()}.${format.extension}")
                put(MediaStore.Audio.Media.MIME_TYPE, format.mime)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/VioletTestFixtures")
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = requireNotNull(resolver.insert(collection, values))
            val fixture = TransitionMediaFixture(uri) { resolver.delete(uri, null, null) }
            try {
                requireNotNull(resolver.openOutputStream(uri)).use {
                    instrumentation.context.assets.open("soft-transition/$name.${format.extension}").use { source -> source.copyTo(it) }
                }
                resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
                return fixture
            } catch (error: Exception) {
                fixture.close()
                throw error
            }
        }

        @Suppress("DEPRECATION")
        private suspend fun publishLegacy(
            instrumentation: Instrumentation, name: String, format: FixtureFormat,
        ): TransitionMediaFixture {
            val context = instrumentation.targetContext
            val storage = requireNotNull(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC))
            val music = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
            val staging = File.createTempFile("violet-tone-", ".${format.extension}", storage)
            val destination = File(music, "violet-transition-${UUID.randomUUID()}.${format.extension}")
            // Before scoped storage the shell can copy precisely this fixture into Music.
            // The application still needs only its normal media read permission.
            val directory = music.shellPath()
            val source = staging.shellPath()
            val target = destination.shellPath()
            try {
                instrumentation.context.assets.open("soft-transition/$name.${format.extension}").use { source ->
                    staging.outputStream().use { destination -> source.copyTo(destination) }
                }
                instrumentation.runShell("mkdir -p $directory")
                instrumentation.runShell("cp $source $target")
                check(destination.isFile && destination.length() == staging.length()) {
                    "Could not publish the legacy audio fixture"
                }
                val uri = requireNotNull(withTimeout(15_000) {
                    suspendCancellableCoroutine<Uri?> { result ->
                        MediaScannerConnection.scanFile(
                            context, arrayOf(destination.absolutePath), arrayOf(format.mime),
                        ) { _, uri -> result.resume(uri) }
                    }
                }) { "MediaStore did not index the legacy audio fixture" }
                return TransitionMediaFixture(uri) {
                    instrumentation.runShell("content delete --uri $uri")
                    instrumentation.runShell("rm -f $target")
                }
            } catch (error: Exception) {
                instrumentation.runShell("rm -f $target")
                throw error
            } finally {
                staging.delete()
            }
        }

        private fun File.shellPath(): String =
            absolutePath.also { require(it.none(Char::isWhitespace)) }

        private data class FixtureFormat(val extension: String, val mime: String)
    }
}

internal fun hasPlatformFlacDecoder(): Boolean =
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { codec ->
        !codec.isEncoder && codec.supportedTypes.any { it.equals("audio/flac", ignoreCase = true) }
    }

internal fun Instrumentation.runShell(command: String) {
    ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand(command)).use { it.readBytes() }
}
