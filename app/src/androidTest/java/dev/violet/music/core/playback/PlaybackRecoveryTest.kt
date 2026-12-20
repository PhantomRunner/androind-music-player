package dev.violet.music.core.playback

import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.MediaStore
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import dev.violet.music.MainActivity
import dev.violet.music.TestAudio
import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.database.RoomCatalogueWriter
import dev.violet.music.core.media.MediaStoreScanner
import dev.violet.music.core.media.ScanStatus
import dev.violet.music.feature.library.LibraryViewModel
import java.io.FileInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class PlaybackRecoveryTest {
    @Test
    fun duplicateSelectionMissingMiddleAndAllMissingRepeatQueueRecoverSafely() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val permission =
            if (Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_AUDIO"
            else "android.permission.READ_EXTERNAL_STORAGE"
        instrumentation.uiAutomation
            .executeShellCommand("pm grant ${context.packageName} $permission")
            .use { FileInputStream(it.fileDescriptor).use { stream -> stream.readBytes() } }
        val fixtures = List(3) { TestAudio.create(context, seconds = 60) }
        val remaining = fixtures.toMutableSet()
        val database =
            Room.databaseBuilder(context, MusicDatabase::class.java, "violet-catalogue.db")
                .addMigrations(*dev.violet.music.core.database.ALL_MIGRATIONS)
                .build()
        var scenario: ActivityScenario<MainActivity>? = null
        var facade: PlaybackController? = null
        var transport: MediaController? = null
        try {
            val writer = RoomCatalogueWriter(database)
            MediaStoreScanner(context).scan { writer.importBatch(it, "recovery-fixture-scan") }
            val ids =
                fixtures.map {
                    requireNotNull(
                            database
                                .libraryDao()
                                .findAsset(
                                    MediaStore.VOLUME_EXTERNAL_PRIMARY,
                                    ContentUris.parseId(it),
                                )
                        )
                        .trackId
                }
            scenario = ActivityScenario.launch(MainActivity::class.java)
            lateinit var library: LibraryViewModel
            scenario.onActivity { library = ViewModelProvider(it)[LibraryViewModel::class.java] }
            withTimeout(20_000) { library.uiState.first { it.scanStatus is ScanStatus.Complete } }
            val player =
                withContext(Dispatchers.Main) {
                    Media3PlaybackController(
                            context,
                            LocalPlayableSourceResolver(context, database),
                        )
                        .also { it.acquire() }
                }
            facade = player
            val transportController = withContext(Dispatchers.Main) {
                val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
                MediaController.Builder(context, token).buildAsync().await()
            }
            transport = transportController
            withContext(Dispatchers.Main) { player.playIds(listOf(ids[0], ids[1], ids[0], ids[2]), shuffle = true) }
            await(player, "shuffled start") { it.isPlaying && it.shuffle && it.currentIndex == 0 && it.queue.size == 4 }
            val shuffled = player.state.value.queue
            assertEquals(4, shuffled.map { it.occurrenceId }.toSet().size)
            assertEquals(2, shuffled.count { it.id == ids[0] })
            shuffled.drop(1).forEach { occurrence ->
                withContext(Dispatchers.Main) { player.next() }
                await(player, "next shuffled occurrence") { it.current?.occurrenceId == occurrence.occurrenceId }
            }
            withContext(Dispatchers.Main) { player.playIds(listOf(ids[0], ids[2], ids[0]), 2) }
            await(player, "exact duplicate occurrence") { it.isPlaying && it.currentIndex == 2 }
            assertEquals(listOf(ids[0], ids[2], ids[0]), player.state.value.queue.map { it.id })

            withContext(Dispatchers.Main) { player.playIds(ids) }
            await(player, "start ordered queue") { it.isPlaying && it.current?.id == ids[0] }
            withContext(Dispatchers.Main) { player.cycleRepeat() }
            await(player, "enable repeat all") { it.repeat == RepeatMode.ALL }
            withContext(Dispatchers.Main) { player.cycleRepeat() }
            await(player, "enable repeat one") { it.repeat == RepeatMode.ONE }
            stopWithoutClearingQueue(context, transportController)
            assertEquals(1, context.contentResolver.delete(fixtures[1], null, null))
            remaining.remove(fixtures[1])
            withContext(Dispatchers.Main) { player.playQueueItem(1) }
            await(player, "recover after losing middle source") { it.isPlaying && it.current?.id == ids[2] }
            assertEquals(RepeatMode.ONE, player.state.value.repeat)

            val priorQueue = player.state.value.queue.map { it.occurrenceId }
            withContext(Dispatchers.Main) { player.playIds(listOf(ids[1], ids[2]), startIndex = 0) }
            await(player, "reject missing explicit source") { it.error == PlaybackError.UNAVAILABLE && !it.loading }
            assertEquals(priorQueue, player.state.value.queue.map { it.occurrenceId })
            withContext(Dispatchers.Main) { player.playIds(listOf(ids[1], ids[2])) }
            await(player, "start group after missing first source") {
                it.isPlaying && it.queue.size == 1 && it.error == PlaybackError.UNAVAILABLE
            }
            assertEquals(ids[2], player.state.value.current?.id)
            // Use the two fixtures that still exist regardless of when MediaStore rescans the deletion.
            withContext(Dispatchers.Main) { player.playIds(listOf(ids[0], ids[2]), startIndex = 1) }
            await(player, "start from remaining fixtures") {
                it.isPlaying && it.current?.id == ids[2] && it.queue.size == 2
            }
            val remainingQueue = player.state.value.queue.map { it.occurrenceId }

            stopWithoutClearingQueue(context, transportController)
            assertEquals(1, context.contentResolver.delete(fixtures[0], null, null))
            remaining.remove(fixtures[0])
            assertEquals(1, context.contentResolver.delete(fixtures[2], null, null))
            remaining.remove(fixtures[2])
            withContext(Dispatchers.Main) { player.cycleRepeat() }
            await(player, "disable repeat one") { it.repeat == RepeatMode.OFF }
            withContext(Dispatchers.Main) { player.cycleRepeat() }
            await(player, "repeat unavailable queue") { it.repeat == RepeatMode.ALL }
            withContext(Dispatchers.Main) { player.playQueueItem(0) }
            await(player, "stop when the whole queue is unavailable") {
                it.error == PlaybackError.PLAYBACK && !it.playWhenReady
            }
            delay(700)
            assertFalse(player.state.value.isPlaying)
            assertEquals(remainingQueue, player.state.value.queue.map { it.occurrenceId })
            ids.forEach { assertNotNull(database.libraryDao().findTrack(it)) }
        } finally {
            withContext(Dispatchers.Main) {
                facade?.stop()
                transport?.release()
                facade?.release()
            }
            scenario?.close()
            context.stopService(Intent(context, PlaybackService::class.java))
            database.close()
            remaining.forEach { context.contentResolver.delete(it, null, null) }
        }
    }

    private suspend fun stopWithoutClearingQueue(context: Context, controller: MediaController) =
        withContext(Dispatchers.Main) {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            val observer = withTimeout(10_000) { MediaController.Builder(context, token).buildAsync().await() }
            try {
                // The sending controller masks stop immediately. Wait for the service to
                // apply it before deleting a file and selecting it from another controller.
                assertTrue(controller.isCommandAvailable(Player.COMMAND_STOP))
                controller.pause()
                controller.stop()
                withTimeout(10_000) {
                    while (observer.playWhenReady || observer.playbackState != Player.STATE_IDLE) delay(10)
                }
            } finally {
                observer.release()
            }
        }

    private suspend fun await(
        player: PlaybackController,
        label: String,
        predicate: (PlaybackUiState) -> Boolean,
    ) {
        try {
            withTimeout(20_000) { player.state.first(predicate) }
        } catch (timeout: TimeoutCancellationException) {
            val state = player.state.value
            throw AssertionError(
                "$label timed out: size=${state.queue.size}, index=${state.currentIndex}, " +
                    "playing=${state.isPlaying}, playWhenReady=${state.playWhenReady}, " +
                    "repeat=${state.repeat}, error=${state.error}",
                timeout,
            )
        }
    }
}
