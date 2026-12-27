package dev.violet.music.feature.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.violet.music.BuildConfig
import dev.violet.music.R
import dev.violet.music.core.ui.SectionTitle
import dev.violet.music.core.ui.SwitchSetting
import dev.violet.music.core.update.UpdateState
import dev.violet.music.core.update.UpdateStep

@Composable
fun UpdateSection(state: UpdateState, automatic: Boolean, onAutomatic: (Boolean) -> Unit, onUpdate: () -> Unit) {
    val version = state.version.orEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(stringResource(R.string.updates))
        SwitchSetting(stringResource(R.string.update_automatic), stringResource(R.string.update_automatic_description),
            automatic, onAutomatic)
        Text(
            when (state.step) {
                UpdateStep.IDLE -> stringResource(R.string.update_installed, BuildConfig.VERSION_NAME)
                UpdateStep.CHECKING -> stringResource(R.string.update_checking)
                UpdateStep.CURRENT -> stringResource(R.string.update_current, BuildConfig.VERSION_NAME)
                UpdateStep.DOWNLOADING -> stringResource(R.string.update_downloading, version)
                UpdateStep.READY -> stringResource(R.string.update_ready, version)
                UpdateStep.INSTALLING -> stringResource(R.string.update_installing, version)
                UpdateStep.NO_CONNECTION -> stringResource(R.string.update_no_connection)
                UpdateStep.REJECTED -> stringResource(R.string.update_rejected, version)
                UpdateStep.FAILED -> stringResource(R.string.update_failed)
            },
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        Button(onClick = onUpdate, enabled = !state.busy) {
            Text(stringResource(if (state.step == UpdateStep.READY) R.string.update_install else R.string.update_check))
        }
    }
}
