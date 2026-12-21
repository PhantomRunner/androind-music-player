package dev.violet.music.feature.transfer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.violet.music.R
import dev.violet.music.core.ui.CatalogueSearchField
import dev.violet.music.core.ui.LoadingState

@Composable
fun ReconnectTrackDialog(viewModel: PlaylistImportViewModel, playlistId: String) {
    val state by viewModel.reconnectState.collectAsStateWithLifecycle()
    val current = state?.takeIf { it.playlistId == playlistId } ?: return
    AlertDialog(
        onDismissRequest = viewModel::closeReconnect,
        title = { Text(stringResource(R.string.transfer_reconnect)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.transfer_reconnect_help))
                if (!current.saving)
                    CatalogueSearchField(
                        current.query, { viewModel.updateReconnectQuery(it) },
                        stringResource(R.string.transfer_reconnect_search),
                    )
                if (current.loading || current.saving) LoadingState()
                if (current.error) Text(
                    stringResource(R.string.transfer_reconnect_error),
                    color = MaterialTheme.colorScheme.error,
                )
                if (!current.loading && !current.saving && current.candidates.isEmpty() && !current.error)
                    Text(stringResource(R.string.transfer_no_candidates))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 230.dp)) {
                    items(current.candidates, key = { it.id }) { candidate ->
                        val selected = current.selected?.id == candidate.id
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(
                                selected = selected,
                                enabled = !current.saving,
                                role = Role.RadioButton,
                                onClick = { viewModel.selectReconnect(candidate) },
                            ).padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(selected, onClick = null)
                            Column { CandidateLabel(candidate) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = viewModel::confirmReconnect,
                enabled = current.selected != null && !current.saving,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.transfer_link)) }
        },
        dismissButton = {
            TextButton(
                onClick = viewModel::closeReconnect,
                enabled = !current.saving,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.cancel)) }
        },
    )
}
