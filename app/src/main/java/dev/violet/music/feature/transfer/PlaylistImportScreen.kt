package dev.violet.music.feature.transfer

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.violet.music.R
import dev.violet.music.core.transfer.ImportCandidate
import dev.violet.music.core.transfer.ImportMatch
import dev.violet.music.core.transfer.ImportedTrack
import dev.violet.music.core.ui.LoadingState
import dev.violet.music.core.ui.formatDuration
import dev.violet.music.core.ui.theme.VioletLayout

@Composable
fun PlaylistImportScreen(
    viewModel: PlaylistImportViewModel,
    onOpenPlaylist: (String) -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val filePicker = rememberLauncherForActivityResult(remember { LocalPlaylistDocuments() }, viewModel::open)
    val leave = {
        if (!state.saving) {
            viewModel.reset()
            onBack()
        }
    }
    BackHandler(onBack = leave)
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(VioletLayout.contentPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("heading") {
            Text(
                stringResource(R.string.transfer_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
        }
        item("actions") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (state.completed.isEmpty()) {
                    Text(stringResource(R.string.transfer_help))
                    OutlinedButton(
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        enabled = !state.reading && !state.saving,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.transfer_pick)) }
                }
                if (state.preview.isNotEmpty() && state.completed.isEmpty())
                    Button(
                        onClick = viewModel::confirm,
                        enabled = !state.saving,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.transfer_save)) }
                TextButton(
                    onClick = leave,
                    enabled = !state.saving,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(if (state.completed.isEmpty()) R.string.cancel else R.string.transfer_done)) }
            }
        }
        if (state.reading || state.saving) item("progress") { LoadingState() }
        state.error?.let { error ->
            item("error") { Text(stringResource(error), color = MaterialTheme.colorScheme.error) }
        }
        if (state.completed.isNotEmpty()) {
            item("saved") { Text(stringResource(R.string.transfer_saved)) }
            state.completed.forEach { (id, name) ->
                item("playlist:$id") {
                    OutlinedButton(
                        onClick = {
                            viewModel.reset()
                            onOpenPlaylist(id)
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(name) }
                }
            }
        } else {
            state.preview.forEachIndexed { playlist, preview ->
                item("summary:$playlist") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            preview.playlist.name,
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            stringResource(
                                R.string.transfer_summary,
                                preview.matchedCount,
                                preview.reviewCount,
                                preview.missingCount,
                            )
                        )
                    }
                }
                items(preview.playlist.tracks.size, key = { "entry:$playlist:$it" }) { position ->
                    PreviewTrack(
                        preview.playlist.tracks[position],
                        preview.matches[position],
                        preview.chosenAt(position),
                        state.saving,
                        onChoose = { viewModel.choose(playlist, position, it) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewTrack(
    track: ImportedTrack,
    match: ImportMatch,
    chosen: ImportCandidate?,
    saving: Boolean,
    onChoose: (ImportCandidate?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            track.title ?: track.reference ?: stringResource(R.string.transfer_unknown_track),
            style = MaterialTheme.typography.titleMedium,
        )
        val details = listOfNotNull(track.artist, track.album).joinToString(" · ")
        if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodyMedium)
        if (match is ImportMatch.Review) {
            TextButton(
                onClick = { expanded = true },
                enabled = !saving,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    if (chosen == null) stringResource(R.string.transfer_review)
                    else stringResource(R.string.transfer_chosen, chosen.albumTitle.ifBlank { chosen.title })
                )
            }
            DropdownMenu(expanded && !saving, onDismissRequest = { expanded = false }) {
                match.candidates.forEach { candidate ->
                    DropdownMenuItem(
                        text = { CandidateLabel(candidate) },
                        onClick = {
                            expanded = false
                            onChoose(candidate)
                        },
                    )
                }
                if (chosen != null) DropdownMenuItem(
                    text = { Text(stringResource(R.string.transfer_choose_later)) },
                    onClick = {
                        expanded = false
                        onChoose(null)
                    },
                )
            }
        } else {
            Text(
                stringResource(
                    if (match is ImportMatch.Matched) R.string.transfer_ready else R.string.transfer_missing
                ),
                style = MaterialTheme.typography.bodySmall,
                color = if (match is ImportMatch.Matched) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun CandidateLabel(candidate: ImportCandidate) {
    Column {
        Text(candidate.title, style = MaterialTheme.typography.titleSmall)
        val duration = formatDuration(candidate.durationMs).takeIf { candidate.durationMs > 0 }.orEmpty()
        val details = listOf(candidate.artistName, candidate.albumTitle, duration)
            .filter(String::isNotBlank).joinToString(" · ")
        if (details.isNotBlank()) Text(details, style = MaterialTheme.typography.bodySmall)
    }
}

private class LocalPlaylistDocuments : ActivityResultContracts.OpenMultipleDocuments() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}
