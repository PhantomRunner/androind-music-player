package dev.violet.music.feature.player

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import dev.violet.music.R
import dev.violet.music.core.playback.*
import dev.violet.music.core.ui.formatDuration
import dev.violet.music.feature.collection.CollectionViewModel
import dev.violet.music.feature.collection.PlaylistNameDialog
import dev.violet.music.feature.collection.PlaylistPicker
import kotlinx.coroutines.delay

@Composable
internal fun SleepButton(state: PlaybackUiState, controller: PlaybackController) {
    var open by rememberSaveable { mutableStateOf(false) }
    val deadline = state.sleepDeadlineMs
    val remaining by produceState(0L, deadline) {
        while (deadline > 0) {
            value = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0)
            if (value == 0L) break
            delay(1_000)
        }
    }
    val label = when {
        state.sleepAfterTrack -> stringResource(R.string.sleep_end)
        deadline > 0 -> stringResource(R.string.sleep_left, formatDuration(remaining))
        else -> stringResource(R.string.sleep_timer)
    }
    TextButton(onClick = { open = true }, enabled = state.connected) { Text(label) }
    if (open) {
        fun choose(minutes: Int?) {
            controller.sleepTimer(minutes)
            open = false
        }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(stringResource(R.string.sleep_timer)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (interval in sleepIntervals) {
                        TextButton(onClick = { choose(interval) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.sleep_interval, interval))
                        }
                    }
                    TextButton(onClick = { choose(0) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.sleep_end))
                    }
                }
            },
            confirmButton = {
                if (state.sleepAfterTrack || deadline > 0)
                    TextButton(onClick = { choose(null) }) { Text(stringResource(R.string.sleep_disable)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QueueTools(
    state: PlaybackUiState,
    controller: PlaybackController,
    collections: CollectionViewModel,
    autoplay: Boolean,
    onAutoplay: (Boolean) -> Unit,
) {
    var snapshot by remember { mutableStateOf<List<QueueItem>?>(null) }
    var creating by remember { mutableStateOf(false) }
    var clearing by rememberSaveable { mutableStateOf(false) }
    val adding by collections.addition.collectAsStateWithLifecycle()
    Column {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(
                onClick = { snapshot = state.queue },
                enabled = state.connected && !state.loading && !adding.pending,
            ) { Text(stringResource(R.string.save_queue)) }
            SleepButton(state, controller)
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(autoplay, role = Role.Switch, onValueChange = onAutoplay).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.auto_continue), Modifier.weight(1f))
            Switch(checked = autoplay, onCheckedChange = null)
        }
        TextButton(onClick = { clearing = true }, enabled = state.connected) {
            Text(stringResource(R.string.stop_playback), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false },
        title = { Text(stringResource(R.string.stop_confirm)) },
        confirmButton = {
            TextButton(onClick = { clearing = false; controller.stop() }) { Text(stringResource(R.string.stop_playback)) }
        },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text(stringResource(R.string.cancel)) } },
    )
    snapshot?.let { saved ->
        fun dismiss() { snapshot = null; creating = false }
        if (creating) PlaylistNameDialog(onDismiss = ::dismiss, onSave = {
            collections.saveQueue(saved, null, it)
            dismiss()
        })
        else PlaylistPicker(
            collections.playlists.collectAsLazyPagingItems(),
            onDismiss = ::dismiss,
            onSelect = { collections.saveQueue(saved, it); dismiss() },
            onCreate = { creating = true },
        )
    }
}
