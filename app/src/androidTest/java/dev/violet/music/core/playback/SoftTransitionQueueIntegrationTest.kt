package dev.violet.music.core.playback

import android.content.ComponentName
import android.content.ContentUris
import android.content.Intent
import android.media.session.MediaController as PlatformMediaController
import android.media.session.MediaSession as PlatformMediaSession
import android.media.session.MediaSessionManager
import android.os.Build
import android.os.Bundle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.violet.music.MainActivity
import dev.violet.music.core.data.SettingsRepository
import dev.violet.music.core.database.ALL_MIGRATIONS
import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.database.RoomCatalogueWriter
import dev.violet.music.core.media.MediaStoreScanner
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class SoftTransitionQueueIntegrationTest {
    @Test
    fun softTransitionsPreserveSystemTransportAndDuplicateShuffledQueue() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val permission = if (Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_AUDIO"
            else "android.permission.READ_EXTERNAL_STORAGE"
        instrumentation.runShell("pm grant ${context.packageName} $permission")

        val database = Room.databaseBuilder(context, MusicDatabase::class.java, "violet-catalogue.db")
            .addMigrations(*ALL_MIGRATIONS)
            .build()
        val settings = SettingsRepository(database)
        val originalSetting = settings.softTransitionsEnabled.first()
        val fixtures = mutableListOf<TransitionMediaFixture>()
        var scenario: ActivityScenario<MainActivity>? = null
        var facade: Media3PlaybackController? = null
        var sessionController: MediaController? = null
        try {
            settings.setSoftTransitionsEnabled(true)
            withContext(Dispatchers.IO) {
                listOf("first", "second", "second").forEach { name ->
                    fixtures += TransitionMediaFixture.publish(instrumentation, name)
                }
            }
            val mediaIds = fixtures.map { ContentUris.parseId(it.uri) }.toSet()
            val fixtureAlbums = mutableMapOf<Long, String>()
            val writer = RoomCatalogueWriter(database)
            MediaStoreScanner(context).scan { tracks ->
                val scannedFixtures = tracks.filter {
                    it.mediaId in mediaIds && it.volume == TransitionMediaFixture.volume
                }
                scannedFixtures.forEach { fixtureAlbums[it.mediaId] = it.albumKey }
                writer.importBatch(scannedFixtures, "soft-transition-queue-fixture")
            }
            assertEquals("MediaStore indexed the tagged pair as distinct albums", 2, fixtureAlbums.values.toSet().size)
            val ids = fixtures.map { fixture ->
                requireNotNull(database.libraryDao().findAsset(
                    TransitionMediaFixture.volume, ContentUris.parseId(fixture.uri),
                )).trackId
            }
            scenario = ActivityScenario.launch(MainActivity::class.java)
            val playback = withContext(Dispatchers.Main) {
                Media3PlaybackController(context, LocalPlayableSourceResolver(context, database))
                    .also { it.acquire() }
            }.also { facade = it }
            val controller = withContext(Dispatchers.Main) {
                val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
                MediaController.Builder(context, token).buildAsync().await()
            }.also { sessionController = it }

            val order = listOf(ids[0], ids[1], ids[0], ids[2])
            withContext(Dispatchers.Main) { playback.playIds(order) }
            playback.await("first track is playing") {
                it.isPlaying && it.current?.id == ids[0] && it.positionMs >= 300 &&
                    it.queue.map(QueueItem::id) == order
            }
            val initialQueue = playback.state.value.queue.map(QueueItem::occurrenceId)
            assertEquals(4, initialQueue.toSet().size)

            if (Build.VERSION.SDK_INT >= 29) {
                instrumentation.uiAutomation.adoptShellPermissionIdentity("android.permission.MEDIA_CONTENT_CONTROL")
            }
            try {
                val manager = context.getSystemService(MediaSessionManager::class.java)
                val system = if (Build.VERSION.SDK_INT >= 29) {
                    withTimeout(7_000) {
                        var match: PlatformMediaController? = null
                        while (match == null) {
                            match = manager.getActiveSessions(null).singleOrNull {
                                it.packageName == context.packageName
                            }
                            if (match == null) delay(50)
                        }
                        match
                    }
                } else withContext(Dispatchers.Main) {
                    // Android 8–9 cannot adopt the shell permission for active session
                    // enumeration. Use this service's platform token from Media3 instead.
                    PlatformMediaController(context, controller.requirePlatformToken())
                }
                system.transportControls.seekTo(10_000)
                playback.await("seek near queued transition") { it.isPlaying && it.positionMs >= 9_900 }
                system.transportControls.pause()
                playback.await("system pause") { !it.playWhenReady && !it.isPlaying }
                val paused = withContext(Dispatchers.Main) { controller.currentPosition }
                delay(400)
                assertTrue(abs(withContext(Dispatchers.Main) { controller.currentPosition } - paused) < 100)
                assertEquals(initialQueue, playback.state.value.queue.map(QueueItem::occurrenceId))

                system.transportControls.seekTo(1_000)
                playback.await("system seek while paused") { !it.playWhenReady && it.positionMs in 900..1_100 }
                system.transportControls.play()
                playback.await("system resume") { it.isPlaying && it.positionMs >= 1_000 }
                system.transportControls.seekTo(10_000)
                playback.await("second seek near queued transition") {
                    it.isPlaying && it.current?.occurrenceId == initialQueue.first() && it.positionMs >= 9_900
                }

                withContext(Dispatchers.Main) {
                    controller.repeatMode = Player.REPEAT_MODE_ALL
                    playback.toggleShuffle()
                }
                playback.await("shuffle while the next track is queued") { it.shuffle && it.repeat == RepeatMode.ALL }
                val shuffledState = playback.state.value
                val shuffled = shuffledState.queue.map(QueueItem::occurrenceId)
                assertEquals(initialQueue.toSet(), shuffled.toSet())
                assertEquals(initialQueue.first(), shuffledState.current?.occurrenceId)
                val next = shuffled[(shuffledState.currentIndex + 1) % shuffled.size]
                system.transportControls.skipToNext()
                playback.await("system skip starts the chosen track from the beginning") {
                    it.isPlaying && it.current?.occurrenceId == next && it.positionMs < 1_500
                }

                withContext(Dispatchers.Main) { playback.playOccurrence(shuffled.first()) }
                playback.await("select first occurrence") { it.current?.occurrenceId == shuffled.first() }
                withContext(Dispatchers.Main) { playback.moveOccurrence(shuffled.last(), shuffled[1]) }
                val reordered = listOf(shuffled[0], shuffled[3], shuffled[1], shuffled[2])
                playback.await("reorder occurrences during shuffle") {
                    it.queue.map(QueueItem::occurrenceId) == reordered
                }

                system.transportControls.skipToNext()
                playback.await("system skip follows queue order") {
                    it.isPlaying && it.current?.occurrenceId == reordered[1]
                }
                system.transportControls.pause()
                playback.await("system pause before strict previous track") { !it.playWhenReady && !it.isPlaying }
                system.transportControls.seekTo(4_000)
                playback.await("paused after the previous-button restart threshold") {
                    !it.playWhenReady && it.current?.occurrenceId == reordered[1] && it.positionMs in 3_950..4_050
                }
                withContext(Dispatchers.Main) { playback.previousTrack() }
                playback.await("strict previous selects the previous shuffled occurrence and stays paused") {
                    !it.playWhenReady && !it.isPlaying && it.current?.occurrenceId == reordered.first() &&
                        it.positionMs < 1_000
                }
                val activeToken = if (Build.VERSION.SDK_INT >= 29) {
                    manager.getActiveSessions(null).single { it.packageName == context.packageName }.sessionToken
                } else withContext(Dispatchers.Main) { controller.requirePlatformToken() }
                assertEquals(system.sessionToken, activeToken)
                assertNull(withContext(Dispatchers.Main) { controller.playerError })
            } finally {
                if (Build.VERSION.SDK_INT >= 29) instrumentation.uiAutomation.dropShellPermissionIdentity()
            }
            withContext(Dispatchers.Main) { playback.stop() }
            playback.await("stop clears queue") { it.queue.isEmpty() && !it.isPlaying }
        } finally {
            withContext(Dispatchers.Main) {
                sessionController?.release()
                facade?.release()
            }
            scenario?.close()
            context.stopService(Intent(context, PlaybackService::class.java))
            settings.setSoftTransitionsEnabled(originalSetting)
            database.close()
            withContext(Dispatchers.IO) { fixtures.forEach(TransitionMediaFixture::close) }
        }
    }

    private fun MediaController.requirePlatformToken(): PlatformMediaSession.Token =
        requireNotNull(connectedToken?.toBundle()?.findPlatformToken()) { "Connected session has no platform token" }

    @Suppress("DEPRECATION")
    private fun Bundle.findPlatformToken(): PlatformMediaSession.Token? = keySet().firstNotNullOfOrNull { key ->
        when (val value = get(key)) {
            is PlatformMediaSession.Token -> value
            is Bundle -> value.findPlatformToken()
            else -> null
        }
    }

    private suspend fun Media3PlaybackController.await(label: String, condition: (PlaybackUiState) -> Boolean) {
        try {
            withTimeout(15_000) { state.first(condition) }
        } catch (error: kotlinx.coroutines.TimeoutCancellationException) {
            val playback = state.value
            throw AssertionError(
                "Timed out waiting for $label. Playing=${playback.isPlaying}, " +
                    "position=${playback.positionMs}, queue size=${playback.queue.size}, error=${playback.error}",
                error,
            )
        }
    }
}
