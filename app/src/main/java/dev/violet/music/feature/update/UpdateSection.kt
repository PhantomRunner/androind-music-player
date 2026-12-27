package dev.violet.music.feature.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.violet.music.BuildConfig
import dev.violet.music.R
import dev.violet.music.core.ui.SwitchSetting
import dev.violet.music.core.update.UpdateState
import dev.violet.music.core.update.UpdateStep

@Composable
fun updateStatus(state: UpdateState): String {
    val version = state.version.orEmpty()
    return when (state.step) {
        UpdateStep.IDLE -> stringResource(R.string.update_installed, BuildConfig.VERSION_NAME)
        UpdateStep.CHECKING -> stringResource(R.string.update_checking)
        UpdateStep.CURRENT -> stringResource(R.string.update_current, BuildConfig.VERSION_NAME)
        UpdateStep.DOWNLOADING -> stringResource(R.string.update_downloading, version)
        UpdateStep.READY -> stringResource(R.string.update_ready, version)
        UpdateStep.INSTALLING -> stringResource(R.string.update_installing, version)
        UpdateStep.NO_CONNECTION -> stringResource(R.string.update_no_connection)
        UpdateStep.UNAVAILABLE -> stringResource(R.string.update_unavailable)
        UpdateStep.REJECTED -> stringResource(R.string.update_rejected, version)
        UpdateStep.FAILED -> stringResource(R.string.update_failed)
    }
}

/** Controls only. The status is the summary of the settings row that holds them. */
@Composable
fun UpdateSection(state: UpdateState, automatic: Boolean, onAutomatic: (Boolean) -> Unit, onUpdate: () -> Unit) {
    Column {
        Button(onClick = onUpdate, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), enabled = !state.busy) {
            Text(stringResource(if (state.step == UpdateStep.READY) R.string.update_install else R.string.update_check))
        }
        SwitchSetting(stringResource(R.string.update_automatic), stringResource(R.string.update_automatic_description),
            automatic, onAutomatic, Color.Transparent)
    }
}
