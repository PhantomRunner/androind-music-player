package dev.violet.music.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.violet.music.R
import dev.violet.music.core.media.ScanStatus
import dev.violet.music.core.model.AppTheme
import dev.violet.music.core.ui.MessageCard
import dev.violet.music.core.ui.SectionTitle
import dev.violet.music.core.ui.SwitchSetting
import dev.violet.music.core.ui.libraryNotices
import dev.violet.music.core.ui.trackCountLabel
import dev.violet.music.feature.library.LibraryUiState
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsScreen(
    state: LibraryUiState,
    onPermission: () -> Unit,
    onSettings: () -> Unit,
    onRefresh: () -> Unit,
    onPeriod: (dev.violet.music.core.model.HistoryPeriod) -> Unit = {},
    onBackup: () -> Unit = {},
    onNormalizeLoudness: (Boolean) -> Unit = {},
    onTheme: (AppTheme) -> Unit = {},
    onSoftTransitionsEnabled: (Boolean) -> Unit = {},
    onImport: () -> Unit = {},
    onAutoplay: (Boolean) -> Unit = {},
    onSound: () -> Unit = {},
    updateReady: Boolean = false,
    updates: (@Composable () -> Unit)? = null,
    onStats: () -> Unit = {},
) {
    LazyColumn(
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item("title") { SectionTitle(stringResource(R.string.settings)) }
        // An update that waits for the listener goes first. Otherwise the section stays near the end.
        if (updateReady && updates != null) item("updates") { updates() }
        libraryNotices(state, onPermission, onSettings, onRefresh)
        item("device") {
            MessageCard(
                stringResource(R.string.indexing_title),
                stringResource(R.string.indexing_description),
            )
        }
        item("access") {
            Text(
                stringResource(
                    if (state.hasPermission) R.string.permission_granted
                    else R.string.permission_denied
                )
            )
        }
        item("scan") {
            Button(
                onClick = onRefresh,
                enabled = state.hasPermission && state.scanStatus !is ScanStatus.Running,
            ) {
                Text(stringResource(R.string.scan_library))
            }
        }
        item("last-scan") {
            Text(
                state.lastScan?.let {
                    stringResource(
                        R.string.last_scan,
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                            .format(Date(it)),
                    )
                } ?: stringResource(R.string.never_scanned)
            )
        }
        if (state.scanStatus is ScanStatus.Complete)
            item("complete") {
                Text(
                    stringResource(
                        R.string.scan_complete,
                        trackCountLabel(state.scanStatus.processed),
                    )
                )
            }
        if (state.stats.unavailableCount > 0)
            item("unavailable") {
                Text(
                    pluralStringResource(
                        R.plurals.saved_unavailable,
                        state.stats.unavailableCount,
                        state.stats.unavailableCount,
                    )
                )
            }
        item("collection") { SectionTitle(stringResource(R.string.collection_settings)) }
        item("import") { androidx.compose.material3.OutlinedButton(onClick = onImport) {
            Text(stringResource(R.string.home_import_playlists))
        } }
        item("backup") {
            Button(onClick = onBackup) { Text(stringResource(R.string.backup_title)) }
        }
        item("theme") {
            ThemePicker(state.preferences.theme, onTheme)
        }
        item("history-title") {
            dev.violet.music.core.ui.SectionTitle(stringResource(R.string.history_period))
            Text(stringResource(R.string.history_period_description))
        }
        item("history-period") {
            dev.violet.music.core.ui.PeriodSelector(state.preferences.period, onPeriod)
        }
        item("stats") {
            Button(onClick = onStats) { Text(stringResource(R.string.listening_stats)) }
        }
        item("playback") { SectionTitle(stringResource(R.string.playback_settings)) }
        item("sound") {
            ListItem(
                modifier = Modifier.clickable(role = Role.Button, onClick = onSound),
                headlineContent = { Text(stringResource(R.string.sound_title)) },
                supportingContent = { Text(stringResource(R.string.sound_description)) },
            )
        }
        item("autoplay") {
            SwitchSetting(stringResource(R.string.auto_continue), stringResource(R.string.auto_description),
                state.preferences.autoplay, onAutoplay)
        }
        item("loudness") {
            SwitchSetting(
                title = stringResource(R.string.normalize_loudness),
                description = stringResource(R.string.normalize_loudness_description),
                enabled = state.preferences.normalizeLoudness,
                onChange = onNormalizeLoudness,
            )
        }
        item("soft-transitions") {
            SwitchSetting(
                title = stringResource(R.string.soft_transitions),
                description = stringResource(R.string.soft_transitions_description),
                enabled = state.preferences.softTransitionsEnabled,
                onChange = onSoftTransitionsEnabled,
            )
        }
        if (!updateReady && updates != null) item("updates") { updates() }
        item("privacy") {
            MessageCard(
                stringResource(R.string.privacy_title),
                stringResource(R.string.privacy_description),
            )
        }
        item("about") {
            MessageCard(
                stringResource(R.string.about_title),
                stringResource(R.string.app_name) + " " + dev.violet.music.BuildConfig.VERSION_NAME + " · " + stringResource(R.string.observer_edition) + "\n\n" +
                    stringResource(R.string.about_description),
            )
        }
    }
}
