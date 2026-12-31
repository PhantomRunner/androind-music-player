package dev.violet.music.core.download

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.violet.music.R
import java.io.File
import java.io.IOException
import java.io.OutputStream
import javax.inject.Inject

/** The folder in Music where downloads end up. They are ordinary files that every player can see. */
interface MusicFolder {
    /** True if a file with this name and size is already on the phone, in any folder. */
    fun has(name: String, size: Long): Boolean

    /** Leaves no file behind if [write] fails. [folders] are created inside the folder of the app. */
    suspend fun save(folders: List<String>, name: String, kind: FileKind, write: suspend (OutputStream) -> Unit)
}

/** Android 8 and 9 let an app save music only with this permission. Later versions do not need it. */
object SavePermission {
    const val NAME = Manifest.permission.WRITE_EXTERNAL_STORAGE

    fun isGranted(context: Context) = Build.VERSION.SDK_INT >= 29 ||
        ContextCompat.checkSelfPermission(context, NAME) == PackageManager.PERMISSION_GRANTED
}

class PublicMusicFolder @Inject constructor(@param:ApplicationContext private val context: Context) : MusicFolder {
    private val resolver get() = context.contentResolver

    override fun has(name: String, size: Long): Boolean = try {
        resolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Media._ID),
            "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND ${MediaStore.Audio.Media.SIZE} = ?",
            arrayOf(name, size.toString()),
            null,
        )?.use { it.moveToFirst() } == true
    } catch (_: SecurityException) {
        false
    }

    override suspend fun save(folders: List<String>, name: String, kind: FileKind, write: suspend (OutputStream) -> Unit) {
        val path = (listOf(Environment.DIRECTORY_MUSIC, context.getString(R.string.download_folder)) + folders).joinToString("/")
        if (Build.VERSION.SDK_INT >= 29) saveToCatalogue(path, name, kind, write) else saveToFile(path, name, write)
    }

    @RequiresApi(29)
    private suspend fun saveToCatalogue(path: String, name: String, kind: FileKind, write: suspend (OutputStream) -> Unit) {
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.RELATIVE_PATH, "$path/")
            // Android adds a second extension to the name if it expects another type for the first one.
            put(MediaStore.Audio.Media.MIME_TYPE, MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.')) ?: kind.mime)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IOException("Cannot create $name")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("Cannot write $name")).use { write(it) }
            // Other apps see the file from here on, and Android reads its tags.
            values.clear()
            values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            if (resolver.update(uri, values, null, null) == 0) throw IOException("Cannot publish $name")
        } catch (error: Throwable) {
            resolver.delete(uri, null, null)
            throw error
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun saveToFile(path: String, name: String, write: suspend (OutputStream) -> Unit) {
        val directory = File(Environment.getExternalStorageDirectory(), path)
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create $path")
        val base = name.substringBeforeLast('.')
        val extension = name.substringAfterLast('.')
        val file = generateSequence(1) { it + 1 }
            .map { File(directory, if (it == 1) name else "$base ($it).$extension") }
            .first { it.createNewFile() }
        try {
            file.outputStream().use { write(it) }
        } catch (error: Throwable) {
            file.delete()
            throw error
        }
        MediaScannerConnection.scanFile(context, arrayOf(file.path), null, null)
    }
}
