package dev.violet.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.violet.music.feature.player.MiniPlayer
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.violet.music.core.model.ArtistCredit
import dev.violet.music.core.model.TrackFilter
import dev.violet.music.core.playback.PlaybackController
import dev.violet.music.core.playback.PlaybackError
import dev.violet.music.core.playback.PlaybackUiState
import dev.violet.music.core.playback.QueueItem
import dev.violet.music.core.playback.RepeatMode
import dev.violet.music.core.ui.theme.VioletTheme
import dev.violet.music.feature.player.NOW_PLAYING_ARTWORK_TAG
import dev.violet.music.feature.player.NowPlayingScreen
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerArtworkSwipeUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun miniPlayerSwipeChangesOccurrenceAndTapOpensPlayer() {
        val controller = RecordingPlayback(1, RepeatMode.OFF)
        var opened = 0
        compose.setContent {
            val state by controller.state.collectAsState()
            VioletTheme { MiniPlayer(state, controller, 0) { opened++ } }
        }
        compose.onNodeWithText("Middle track").performTouchInput {
            swipe(center + Offset(width * 0.21f, 0f), center - Offset(width * 0.36f, 0f))
        }
        compose.runOnIdle {
            assertEquals(listOf("next"), controller.actions)
            assertEquals(0, opened)
        }
        compose.onNodeWithText("Second occurrence").performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun horizontalSwipesMoveOneOccurrenceAndPreservePause() {
        val controller = RecordingPlayback(1, RepeatMode.OFF)
        showPlayer(controller)
        swipeArtwork(towardsLeft = true)
        compose.runOnIdle {
            assertEquals(listOf("next"), controller.actions)
            assertEquals("duplicate-two", controller.state.value.current?.occurrenceId)
            assertFalse(controller.state.value.playWhenReady)
        }
        swipeArtwork(towardsLeft = true)
        swipeArtwork(towardsLeft = false)
        compose.runOnIdle {
            assertEquals(listOf("next", "previousTrack"), controller.actions)
            assertEquals("middle", controller.state.value.current?.occurrenceId)
            assertFalse(controller.state.value.playWhenReady)
        }
    }

    @Test
    fun rtlReversesSwipeDirectionsAndRepeatAllWraps() {
        val controller = RecordingPlayback(0, RepeatMode.ALL)
        showPlayer(controller, LayoutDirection.Rtl)
        swipeArtwork(towardsLeft = true)
        compose.runOnIdle {
            assertEquals(listOf("previousTrack"), controller.actions)
            assertEquals("duplicate-two", controller.state.value.current?.occurrenceId)
        }
        swipeArtwork(towardsLeft = false)
        compose.runOnIdle {
            assertEquals(listOf("previousTrack", "next"), controller.actions)
            assertEquals("duplicate-one", controller.state.value.current?.occurrenceId)
        }
    }

    @Test
    fun shortCancelledAndVerticalDragsLeaveTrackUnchanged() {
        val controller = RecordingPlayback(1, RepeatMode.OFF)
        showPlayer(controller)
        val artwork = compose.onNodeWithTag(NOW_PLAYING_ARTWORK_TAG).assertIsDisplayed()
        artwork.performTouchInput {
            swipe(center, center + Offset(-width * 0.07f, 0f))
        }
        artwork.performTouchInput {
            down(center)
            moveTo(center + Offset(-width * 0.36f, 0f))
            cancel()
        }
        artwork.performTouchInput {
            swipe(center, center + Offset(0f, -height * 0.3f))
        }
        compose.runOnIdle {
            assertEquals(emptyList<String>(), controller.actions)
            assertEquals("middle", controller.state.value.current?.occurrenceId)
        }
    }

    @Test
    fun longDownwardSwipeClosesPlayerOnceAndKeepsTrack() {
        val controller = RecordingPlayback(1, RepeatMode.OFF)
        showPlayer(controller)
        pullArtwork(160.dp, 600)
        compose.runOnIdle { assertEquals(1, closed) }
        pullArtwork(160.dp, 600)
        compose.runOnIdle {
            assertEquals(1, closed)
            assertEquals(emptyList<String>(), controller.actions)
        }
    }

    @Test
    fun quickDownwardFlingClosesPlayer() {
        showPlayer(RecordingPlayback(1, RepeatMode.OFF))
        pullArtwork(72.dp, 48)
        compose.runOnIdle { assertEquals(1, closed) }
    }

    @Test
    fun shortUpwardAndCancelledPullsReturnPlayerToItsPlace() {
        showPlayer(RecordingPlayback(1, RepeatMode.OFF))
        val artwork = compose.onNodeWithTag(NOW_PLAYING_ARTWORK_TAG)
        val top = artwork.fetchSemanticsNode().positionInRoot.y
        pullArtwork(48.dp, 600)
        artwork.performTouchInput {
            down(center)
            repeat(8) { moveBy(Offset(0f, 20.dp.toPx())) }
        }
        compose.waitForIdle()
        assertTrue(artwork.fetchSemanticsNode().positionInRoot.y > top + 50)
        artwork.performTouchInput { cancel() }
        compose.waitForIdle()
        assertEquals(top, artwork.fetchSemanticsNode().positionInRoot.y, 1f)
        pullArtwork((-160).dp, 600)
        compose.runOnIdle { assertEquals(0, closed) }
    }

    @Test
    fun scrolledPlayerScrollsBackBeforeItCanBeClosed() {
        showPlayer(RecordingPlayback(1, RepeatMode.OFF), height = 280.dp)
        val artwork = compose.onNodeWithTag(NOW_PLAYING_ARTWORK_TAG)
        val top = artwork.fetchSemanticsNode().positionInRoot.y
        pullArtwork((-60).dp, 600)
        compose.waitForIdle()
        assertTrue(artwork.fetchSemanticsNode().positionInRoot.y < top)
        pullArtwork(160.dp, 600)
        compose.waitForIdle()
        assertEquals(top, artwork.fetchSemanticsNode().positionInRoot.y, 1f)
        assertEquals(0, closed)
        pullArtwork(160.dp, 600)
        compose.runOnIdle { assertEquals(1, closed) }
    }

    private var closed = 0

    private fun pullArtwork(distance: Dp, durationMillis: Long) {
        compose.onNodeWithTag(NOW_PLAYING_ARTWORK_TAG).performTouchInput {
            swipe(center, center + Offset(0f, distance.toPx()), durationMillis)
        }
    }

    private fun showPlayer(
        controller: RecordingPlayback,
        direction: LayoutDirection = LayoutDirection.Ltr,
        height: Dp = Dp.Unspecified,
    ) {
        val credits = MutableStateFlow(emptyList<ArtistCredit>())
        compose.setContent {
            val state by controller.state.collectAsState()
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                VioletTheme { Box(Modifier.height(height)) {
                    NowPlayingScreen(
                        state = state,
                        controller = controller,
                        track = null,
                        onMenu = {},
                        onFavourite = {},
                        onBack = { closed++ },
                        onArtist = {},
                        credits = credits,
                        tint = 0xFF101116.toInt(),
                        onLyrics = {},
                        onQueue = {},
                    )
                } }
            }
        }
    }

    private fun swipeArtwork(towardsLeft: Boolean) {
        compose.onNodeWithTag(NOW_PLAYING_ARTWORK_TAG).performTouchInput {
            val offset = Offset(width * 0.3f, 0f)
            if (towardsLeft) swipe(center + offset, center - offset)
            else swipe(center - offset, center + offset)
        }
    }

    private class RecordingPlayback(startIndex: Int, repeat: RepeatMode) : PlaybackController {
        private val queue = listOf(
            QueueItem("duplicate", "First occurrence", "Artist", null, occurrenceId = "duplicate-one"),
            QueueItem("middle", "Middle track", "Artist", null, occurrenceId = "middle"),
            QueueItem("duplicate", "Second occurrence", "Artist", null, occurrenceId = "duplicate-two"),
        )
        override val state = MutableStateFlow(
            PlaybackUiState(connected = true, current = queue[startIndex], queue = queue, currentIndex = startIndex, repeat = repeat),
        )
        val actions = mutableListOf<String>()

        override fun previousTrack() = move("previousTrack", -1)
        override fun next() = move("next", 1)
        override fun previous() { actions += "previous" }

        private fun move(action: String, offset: Int) {
            actions += action
            val index = (state.value.currentIndex + offset).mod(queue.size)
            state.value = state.value.copy(current = queue[index], currentIndex = index)
        }

        override fun acquire() = Unit
        override fun release() = Unit
        override fun reconnect() = Unit
        override suspend fun play(filter: TrackFilter, trackId: String?, shuffle: Boolean) = Unit
        override suspend fun playIds(ids: List<String>, startIndex: Int?, shuffle: Boolean) = Unit
        override fun togglePlay() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun playQueueItem(index: Int) = Unit
        override fun removeQueueItem(index: Int) = Unit
        override fun playOccurrence(id: String) = Unit
        override fun removeOccurrence(id: String) = Unit
        override fun moveOccurrence(id: String, target: String) = Unit
        override suspend fun enqueue(ids: List<String>, next: Boolean) = 0
        override fun sleepTimer(minutes: Int?) = Unit
        override fun toggleShuffle() = Unit
        override fun cycleRepeat() = Unit
        override fun stop() = Unit
        override fun dismissError() = Unit
        override fun reportError(error: PlaybackError) = Unit
    }
}
