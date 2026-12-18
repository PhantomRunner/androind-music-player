package dev.violet.music.core.database

import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import dev.violet.music.TestAudio
import dev.violet.music.core.data.trackQuery
import dev.violet.music.core.media.DeviceAudio
import dev.violet.music.core.media.DeviceScanner
import dev.violet.music.core.media.LibraryIndexer
import dev.violet.music.core.media.ScanStatus
import dev.violet.music.core.model.TrackFilter
import dev.violet.music.core.playback.LocalPlayableSourceResolver
import dev.violet.music.core.playback.PlaybackQueuePreparation
import dev.violet.music.core.playback.QueueStartRequests
import dev.violet.music.core.playback.playbackOrder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@LargeTest
@SdkSuppress(minSdkVersion = 29)
@OptIn(UnstableApi::class)
class CataloguePerformanceTest {
    @Test
    fun measureIndexSearchFirstOutputAndQueueProjection() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("violetBenchmark") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val permission = if (Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_AUDIO"
        else "android.permission.READ_EXTERNAL_STORAGE"
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, permission)

        val fixture = TestAudio.create(context, seconds = 15)
        try {
            for (size in listOf(1_000, 10_000, 50_000)) {
                val database = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).build()
                try {
                    val scanner = DeviceScanner { emit ->
                        for (start in 0 until size step 128) {
                            emit((start until minOf(start + 128, size)).map { i ->
                                val artist = i % 200
                                val album = i % 50
                                DeviceAudio(
                                    volume = "benchmark", mediaId = i.toLong(),
                                    contentUri = fixture.toString(), title = "Benchmark track $i",
                                    artist = "Artist $artist", album = "Album $album",
                                    albumKey = "album-$album", artworkUri = null, durationMs = 15_000,
                                    dateAdded = 1, lastModified = 1, sizeBytes = 240_044, mimeType = "audio/wav",
                                )
                            })
                        }
                    }
                    val indexer = LibraryIndexer(scanner, RoomCatalogueWriter(database))
                    val indexStart = now()
                    indexer.refresh()
                    val indexTime = elapsed(indexStart)
                    assertEquals(ScanStatus.Complete(size), indexer.status.value)

                    val searchStart = now()
                    val search = database.libraryDao()
                        .queryCatalogue(trackQuery(TrackFilter(query = "Benchmark track", relevance = true)))
                        .load(PagingSource.LoadParams.Refresh(null, 50, false))
                    val searchTime = elapsed(searchStart)
                    assertEquals(50, (search as PagingSource.LoadResult.Page).data.size)

                    val resolver = LocalPlayableSourceResolver(context, database)
                    val playback = measurePlayback(resolver, size)
                    // Measure the old duplicate resolution after the player is released. Holding
                    // two copies during player setup biases both the playback and heap measurements.
                    val duplicateResolveStart = now()
                    assertEquals(size, resolver.resolve(playback.ids).size)
                    val duplicateResolveTime = elapsed(duplicateResolveStart)
                    val (individualLookupTime, batchLookupTime) = compareAssetLookups(database, size)
                    val timings = mapOf(
                        "generatedIndexMs" to indexTime, "searchFirstPageMs" to searchTime,
                        "firstAudioOutputMs" to playback.outputMs, "queueProjectionMs" to playback.projectionMs,
                        "fullTimelineMs" to playback.resolveMs, "repeatedResolveMs" to duplicateResolveTime,
                        "individualAssetLookupMs" to individualLookupTime,
                        "batchAssetLookupMs" to batchLookupTime,
                    )
                    assertTrue(timings.values.all { it.isFinite() && it >= 0 })
                    val report = Bundle().apply {
                        putInt("catalogueSize", size)
                        timings.forEach { (name, value) -> putDouble(name, value) }
                    }
                    instrumentation.sendStatus(2, report)
                    Log.i("VioletBenchmark", "catalogueSize=$size $timings")
                } finally {
                    database.close()
                }
            }
        } finally {
            context.contentResolver.delete(fixture, null, null)
        }
    }

    private data class PlaybackTimes(
        val ids: List<String>,
        val resolveMs: Double,
        val outputMs: Double,
        val projectionMs: Double,
    )

    private suspend fun measurePlayback(
        resolver: LocalPlayableSourceResolver, size: Int,
    ): PlaybackTimes {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val playbackStart = now()
        val ids = resolver.queueIds(TrackFilter())
        assertEquals(size, ids.size)
        val output = CompletableDeferred<Double>()
        val player = withContext(Dispatchers.Main) {
            ExoPlayer.Builder(context).build().apply {
                addAnalyticsListener(object : AnalyticsListener {
                    override fun onAudioPositionAdvancing(
                        eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long,
                    ) {
                        output.complete(elapsed(playbackStart))
                    }
                })
            }
        }
        try {
            val resolveStart = now()
            val prepared = withContext(Dispatchers.Main) {
                requireNotNull(PlaybackQueuePreparation(resolver).play(
                    player, QueueStartRequests.Request(ids, startIndex = null, shuffle = false),
                    valid = { true },
                ))
            }
            val resolveTime = elapsed(resolveStart)
            assertEquals(size, prepared.items.size)
            val outputTime = withTimeout(30_000) { output.await() }
            val queueTime = withContext(Dispatchers.Main) {
                val started = now()
                val queue = playbackOrder(player).map { player.getMediaItemAt(it).mediaId }
                elapsed(started).also { assertEquals(size, queue.size) }
            }
            return PlaybackTimes(ids, resolveTime, outputTime, queueTime)
        } finally {
            withContext(Dispatchers.Main) { player.release() }
        }
    }

    private suspend fun compareAssetLookups(database: MusicDatabase, size: Int): Pair<Double, Double> {
        val dao = database.libraryDao()
        val lookupStart = now()
        var individualCount = 0
        for (index in 0 until size) {
            if (dao.findAsset("benchmark", index.toLong()) != null) individualCount++
        }
        val individualMs = elapsed(lookupStart)
        val batchStart = now()
        val batchCount = (0 until size).chunked(128).sumOf { batch ->
            dao.findAssets("benchmark", batch.map(Int::toLong)).size
        }
        val batchMs = elapsed(batchStart)
        assertEquals(size, individualCount)
        assertEquals(size, batchCount)
        return individualMs to batchMs
    }

    private fun now(): Long = SystemClock.elapsedRealtimeNanos()

    private fun elapsed(start: Long): Double = (now() - start) / 1_000_000.0
}
