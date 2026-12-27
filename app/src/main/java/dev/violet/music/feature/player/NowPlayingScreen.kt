package dev.violet.music.feature.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.violet.music.R
import dev.violet.music.core.ui.displayMetadata
import dev.violet.music.core.model.ArtistCredit
import dev.violet.music.core.model.Track
import dev.violet.music.core.playback.PlaybackController
import dev.violet.music.core.playback.PlaybackUiState
import dev.violet.music.core.playback.RepeatMode
import dev.violet.music.core.ui.Artwork
import dev.violet.music.core.ui.MessageCard
import dev.violet.music.core.ui.PlaybackIcons
import dev.violet.music.core.ui.VioletIcons
import dev.violet.music.core.ui.formatDuration
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

internal const val NOW_PLAYING_ARTWORK_TAG = "now-playing-artwork"

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun NowPlayingScreen(
    state: PlaybackUiState,
    controller: PlaybackController,
    track: Track?,
    onMenu: (Track) -> Unit,
    onFavourite: (Track) -> Unit,
    onBack: () -> Unit,
    onArtist: (String) -> Unit,
    credits: StateFlow<List<ArtistCredit>>,
    tint: Int,
    onLyrics: () -> Unit,
    onSound: () -> Unit = {},
    onQueue: () -> Unit,
) {
    val current = state.current
    val artworkCanSkip = state.connected && state.currentIndex in state.queue.indices
    val wrapQueue = state.repeat == RepeatMode.ALL && state.queue.size > 1
    val canSwipePrevious = artworkCanSkip && (state.currentIndex > 0 || wrapQueue)
    val canSwipeNext = artworkCanSkip && (state.currentIndex < state.queue.lastIndex || wrapQueue)
    val layoutDirection = LocalLayoutDirection.current
    val details = track?.takeIf { it.id == current?.id }
    val creditsState by credits.collectAsStateWithLifecycle()
    val artists = creditsState.filter { it.role == "TRACK" }
    val colors = MaterialTheme.colorScheme
    val background = if (tint == 0) colors.surface else lerp(colors.surface, Color(tint), 0.32f)
    val availableHeight = with(androidx.compose.ui.platform.LocalDensity.current) {
        androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp()
    }
    val coverSize = (availableHeight - 410.dp).coerceIn(144.dp, 420.dp)
    val color by animateColorAsState(background, label = "Artwork background")
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val close by rememberUpdatedState(onBack)
    var pulled by remember { mutableFloatStateOf(0f) }
    var closing by remember { mutableStateOf(false) }
    var settling by remember { mutableStateOf<Job?>(null) }
    Column(
        modifier = Modifier.fillMaxSize().graphicsLayer {
            translationY = pulled
            alpha = 1f - 0.5f * (pulled / size.height).coerceIn(0f, 1f)
        }.background(
            Brush.verticalGradient(listOf(color, colors.background))
        ),
    ) {
        Box(Modifier.padding(horizontal = 12.dp)) {
            PlayerHeader(
                stringResource(R.string.now_playing),
                onBack,
                onOptions = details?.let { item -> { onMenu(item) } },
                optionsLabel = details?.let { stringResource(R.string.track_options, it.title) },
            )
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = list,
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!state.connected) {
                item("connection") {
                    MessageCard(
                        stringResource(R.string.player_unavailable),
                        stringResource(R.string.connection_error),
                        stringResource(R.string.retry),
                        controller::reconnect,
                    )
                }
            }
            if (current == null) {
                item("empty") {
                    MessageCard(stringResource(R.string.nothing_playing), stringResource(R.string.choose_track))
                }
            } else {
                item("artwork") {
                    Artwork(
                        current.artworkUri,
                        modifier = Modifier.widthIn(max = coverSize).fillMaxWidth().aspectRatio(1f)
                            .testTag(NOW_PLAYING_ARTWORK_TAG)
                            .swipeTracks(current.occurrenceId, canSwipePrevious, canSwipeNext, layoutDirection, controller)
                            .swipeDown(
                                canStart = { !closing && !list.canScrollBackward },
                                onPull = {
                                    settling?.cancel()
                                    pulled = it
                                },
                                onRelease = { dismissed ->
                                    if (dismissed) {
                                        // The exit transition continues from where the finger left the screen.
                                        closing = true
                                        close()
                                    } else {
                                        settling = scope.launch { animate(pulled, 0f) { value, _ -> pulled = value } }
                                    }
                                },
                            ),
                        revision = current.artworkVersion,
                    )
                }
                item("track") {
                    Row(
                        Modifier.widthIn(max = 440.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(current.title.displayMetadata(), style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            if (artists.isEmpty() || details == null) {
                                Text(current.artist.displayMetadata(), color = colors.onSurfaceVariant)
                            } else {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    for (artist in artists) {
                                        TextButton(
                                            onClick = { onArtist(artist.id) },
                                            contentPadding = PaddingValues(end = 8.dp),
                                        ) {
                                            Text(artist.name.displayMetadata(), color = colors.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }
                        if (details != null) {
                            IconToggleButton(
                                checked = details.isFavourite,
                                onCheckedChange = { onFavourite(details) },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    PlaybackIcons.Heart,
                                    stringResource(
                                        if (details.isFavourite) R.string.remove_favourite else R.string.add_favourite
                                    ),
                                    tint = if (details.isFavourite) colors.primary else colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                if (state.buffering || state.loading) {
                    item("buffering") { LinearProgressIndicator(Modifier.widthIn(max = 440.dp).fillMaxWidth()) }
                }
                item("seek") { PlayerSeekBar(state, current.occurrenceId, controller::seekTo) }
                item("transport") {
                    Box(Modifier.widthIn(max = 440.dp).fillMaxWidth()) { TransportControls(state, controller) }
                }
                item("actions") {
                    FlowRow(
                        Modifier.widthIn(max = 440.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(onClick = onQueue) {
                            Icon(PlaybackIcons.Queue, stringResource(R.string.queue))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.queue))
                        }
                        TextButton(onClick = onLyrics) { Text(stringResource(R.string.local_lyrics)) }
                        TextButton(onClick = onSound) { Text(stringResource(R.string.sound_button)) }
                        SleepButton(state, controller)
                    }
                }
            }
        }
    }
}

internal fun Modifier.swipeTracks(
    occurrenceId: String,
    canSwipePrevious: Boolean,
    canSwipeNext: Boolean,
    layoutDirection: LayoutDirection,
    controller: PlaybackController,
): Modifier {
    if (!canSwipePrevious && !canSwipeNext) return this
    return pointerInput(occurrenceId, canSwipePrevious, canSwipeNext, layoutDirection, controller) {
        val minimumDistance = 56.dp.toPx()
        var distance = 0f
        detectHorizontalDragGestures(
            onDragStart = { distance = 0f },
            onDragCancel = { distance = 0f },
            onDragEnd = {
                val logicalDistance = if (layoutDirection == LayoutDirection.Ltr) distance else -distance
                when {
                    canSwipeNext && logicalDistance <= -minimumDistance -> controller.next()
                    canSwipePrevious && logicalDistance >= minimumDistance -> controller.previousTrack()
                }
            },
        ) { _, delta -> distance += delta }
    }
}

/** Reports a downward drag. An upward one stays with the list, as does every drag while [canStart] is false. */
private fun Modifier.swipeDown(
    canStart: () -> Boolean,
    onPull: (Float) -> Unit,
    onRelease: (dismissed: Boolean) -> Unit,
) = pointerInput(Unit) {
    val minimumDistance = 96.dp.toPx()
    val flingVelocity = 800.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (!canStart()) return@awaitEachGesture
        var distance = 0f
        val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
            if (overSlop > 0f) {
                change.consume()
                distance = overSlop
            }
        } ?: return@awaitEachGesture
        // The artwork moves with the finger, so speed is measured on the distance and not on its own coordinates.
        val tracker = VelocityTracker()
        var dismissed = false
        try {
            tracker.addPosition(start.uptimeMillis, Offset(0f, distance))
            onPull(distance)
            val finished = verticalDrag(start.id) { change ->
                distance = (distance + change.positionChange().y).coerceAtLeast(0f)
                change.consume()
                tracker.addPosition(change.uptimeMillis, Offset(0f, distance))
                onPull(distance)
            }
            val velocity = tracker.calculateVelocity().y
            dismissed = finished && (velocity >= flingVelocity || distance >= minimumDistance && velocity > -flingVelocity)
        } finally {
            onRelease(dismissed)
        }
    }
}

@Composable
internal fun PlayerHeader(
    title: String,
    onBack: () -> Unit,
    close: Boolean = false,
    onOptions: (() -> Unit)? = null,
    optionsLabel: String? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(
                if (close) VioletIcons.Close else VioletIcons.Back,
                stringResource(R.string.back),
                modifier = if (close) Modifier else Modifier.rotate(-90f),
            )
        }
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        if (onOptions == null) {
            Spacer(Modifier.width(48.dp))
        } else {
            IconButton(onClick = onOptions, modifier = Modifier.size(48.dp)) {
                Icon(PlaybackIcons.More, optionsLabel)
            }
        }
    }
}

@Composable
private fun PlayerSeekBar(state: PlaybackUiState, occurrenceId: String, onSeek: (Long) -> Unit) {
    var drag by remember(occurrenceId) { mutableFloatStateOf(-1f) }
    val seekLabel = stringResource(R.string.seek)
    val position = if (drag >= 0f) (drag * state.durationMs).toLong() else state.positionMs
    Column(Modifier.widthIn(max = 440.dp).fillMaxWidth()) {
        Slider(
            value = if (state.durationMs > 0) {
                (position.toFloat() / state.durationMs).coerceIn(0f, 1f)
            } else 0f,
            onValueChange = { drag = it },
            onValueChangeFinished = {
                if (drag >= 0f) onSeek((drag * state.durationMs).toLong())
                drag = -1f
            },
            enabled = state.connected && state.durationMs > 0,
            modifier = Modifier.semantics { contentDescription = seekLabel },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatDuration(position), style = MaterialTheme.typography.labelMedium)
            Text(formatDuration(state.durationMs), style = MaterialTheme.typography.labelMedium)
        }
    }
}
