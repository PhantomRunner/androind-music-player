package dev.violet.music.core.transfer

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import dev.violet.music.TestAudio
import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.database.RoomCatalogueWriter
import dev.violet.music.core.media.DeviceAudio
import dev.violet.music.core.playback.LocalPlayableSourceResolver
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
@OptIn(UnstableApi::class)
class OfflineAcceptanceTest {
    @Test
    fun localCsvBuildsAReadableQueueAndConnectsAFileAddedLater() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val permission = if (Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_AUDIO"
        else "android.permission.READ_EXTERNAL_STORAGE"
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, permission)

        val fixtures = mutableListOf<Uri>()
        val database = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).build()
        try {
            val first = TestAudio.create(context, seconds = 3).also(fixtures::add)
            val source = createCsv(
                context, "title,artist\nFirst track,Test band\nAbsent track,Test band\nFirst track,Test band",
            ).also(fixtures::add)
            val writer = RoomCatalogueWriter(database)
            writer.importBatch(listOf(audio(first, "First track")), "transfer-fixtures")
            val importer = PlaylistImportRepository(context, database)

            val preview = importer.readPreview(listOf(source))
            assertEquals(2, preview.single().matchedCount)
            assertEquals(1, preview.single().missingCount)
            val playlist = importer.commit(preview).single()
            assertEquals(listOf(playlist), importer.commit(importer.readPreview(listOf(source))))

            val dao = database.collectionDao()
            val resolver = LocalPlayableSourceResolver(context, database)
            val original = dao.queue(playlist)
            val ready = resolver.resolve(original.map { it.trackId })
            assertEquals(listOf(first, first), ready.map { it.localConfiguration?.uri })
            ready.forEach { resolver.verifyReadable(it) }

            val missing = dao.unlinkedEntries(playlist).single()
            assertEquals(1, missing.position)
            val later = TestAudio.create(context, seconds = 3).also(fixtures::add)
            writer.importBatch(listOf(audio(later, "Absent track")), "transfer-fixtures")
            val laterId = requireNotNull(database.libraryDao().findAsset(
                MediaStore.VOLUME_EXTERNAL_PRIMARY, ContentUris.parseId(later),
            )).trackId
            assertTrue(importer.reconnect(playlist, missing.id, laterId))

            val finalQueue = dao.queue(playlist)
            assertEquals(listOf(original[0].entryId, missing.id, original[1].entryId), finalQueue.map { it.entryId })
            val playable = resolver.resolve(finalQueue.map { it.trackId })
            assertEquals(listOf(first, later, first), playable.map { it.localConfiguration?.uri })
            playable.forEach { resolver.verifyReadable(it) }
        } finally {
            database.close()
            fixtures.forEach { context.contentResolver.delete(it, null, null) }
        }
    }

    private fun audio(uri: Uri, title: String) = DeviceAudio(
        volume = MediaStore.VOLUME_EXTERNAL_PRIMARY, mediaId = ContentUris.parseId(uri),
        contentUri = uri.toString(), title = title, artist = "Test band", album = "Test album",
        albumKey = "test album", artworkUri = null, durationMs = 3_000,
        dateAdded = 1, lastModified = 1, sizeBytes = 48_044, mimeType = "audio/wav",
    )

    private fun createCsv(context: Context, text: String): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "Violet transfer fixture " + UUID.randomUUID() + ".csv")
            put(MediaStore.Downloads.MIME_TYPE, "text/csv")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/VioletTestFixtures")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = requireNotNull(resolver.insert(collection, values))
        try {
            requireNotNull(resolver.openOutputStream(uri)).use { it.write(text.toByteArray()) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            return uri
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            throw error
        }
    }
}
