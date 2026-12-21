package dev.violet.music.feature.backup

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.violet.music.R
import dev.violet.music.core.ui.SectionTitle

@Composable
fun BackupScreen(viewModel: BackupViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val restore = rememberLauncherForActivityResult(remember { ChooseLocalBackup() }) {
        it?.let(viewModel::preview)
    }
    val save = rememberLauncherForActivityResult(remember { SaveLocalBackup() }) {
        it?.let(viewModel::export)
    }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
        SectionTitle(stringResource(R.string.backup_title))
        Text(stringResource(R.string.backup_description))
        Button(onClick = { save.launch("crimson-music.zip") }, enabled = !state.busy) {
            Text(stringResource(R.string.backup_save))
        }
        Button(
            onClick = { restore.launch(arrayOf("application/zip", "application/octet-stream")) },
            enabled = !state.busy,
        ) {
            Text(stringResource(R.string.backup_open))
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.preview?.let { preview ->
            Text(stringResource(R.string.backup_summary, preview.playlists, preview.favourites, preview.missingTracks))
            Text(stringResource(R.string.backup_merge))
            Button(onClick = viewModel::restore, enabled = !state.busy) {
                Text(stringResource(R.string.backup_restore))
            }
            TextButton(onClick = viewModel::dismissPreview, enabled = !state.busy) {
                Text(stringResource(R.string.cancel))
            }
        }
        state.message?.let { message ->
            Text(stringResource(when (message) {
                BackupMessage.SAVED -> R.string.backup_saved
                BackupMessage.RESTORED -> R.string.backup_restored
                BackupMessage.READ_FAILED -> R.string.backup_read_error
                BackupMessage.SAVE_FAILED -> R.string.backup_write_error
                BackupMessage.RESTORE_FAILED -> R.string.backup_restore_error
            }))
        }
    }
}

private class ChooseLocalBackup : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

private class SaveLocalBackup : ActivityResultContracts.CreateDocument("application/zip") {
    override fun createIntent(context: Context, input: String): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}
