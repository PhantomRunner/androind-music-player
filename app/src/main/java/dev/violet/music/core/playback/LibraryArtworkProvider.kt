package dev.violet.music.core.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.FileNotFoundException

/** Lends album covers to an approved media browser, which cannot read MediaStore itself. */
class LibraryArtworkProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val (volume, album) = uri.pathSegments.takeIf { mode == "r" && it.size == 2 } ?: throw FileNotFoundException()
        val id = album.toLongOrNull() ?: throw FileNotFoundException()
        val source = Uri.Builder().scheme("content").authority("media")
            .appendPath(volume).appendPath("audio").appendPath("albumart").appendPath(id.toString()).build()
        return try {
            requireNotNull(context).contentResolver.openFileDescriptor(source, "r")
        } catch (_: SecurityException) {
            throw FileNotFoundException("Audio permission required")
        }
    }

    override fun getType(uri: Uri) = "image/*"
    override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0

    companion object {
        fun uriFor(context: Context, artwork: Uri?): Uri? {
            val path = artwork?.takeIf { it.scheme == "content" && it.authority == "media" }?.pathSegments ?: return null
            if (path.size != 4 || path[1] != "audio" || path[2] != "albumart") return null
            return Uri.Builder().scheme("content").authority("${context.packageName}.artwork")
                .appendPath(path[0]).appendPath(path[3]).build()
        }
    }
}
