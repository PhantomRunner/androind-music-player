package dev.violet.music.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.violet.music.BuildConfig
import dev.violet.music.R
import dev.violet.music.core.media.ScanStatus
import dev.violet.music.core.model.AppTheme
import dev.violet.music.core.model.HistoryPeriod
import dev.violet.music.core.model.LibraryPreferences
import dev.violet.music.core.ui.LibraryNotices
import dev.violet.music.core.ui.PeriodPicker
import dev.violet.music.core.ui.SectionTitle
import dev.violet.music.core.ui.SwitchSetting
import dev.violet.music.core.ui.VioletIcons
import dev.violet.music.core.ui.label
import dev.violet.music.core.ui.theme.AboutSignature
import dev.violet.music.core.ui.theme.VioletLayout
import dev.violet.music.core.ui.trackCountLabel
import dev.violet.music.feature.library.LibraryUiState
import java.text.DateFormat
import java.util.Date

private enum class Section { THEME, PLAYBACK, LIBRARY, HISTORY, UPDATES, ABOUT }

@Composable
fun SettingsScreen(
    state: LibraryUiState,
    onPermission: () -> Unit,
    onSettings: () -> Unit,
    onRefresh: () -> Unit,
    onPeriod: (HistoryPeriod) -> Unit = {},
    onBackup: () -> Unit = {},
    onNormalizeLoudness: (Boolean) -> Unit = {},
    onTheme: (AppTheme) -> Unit = {},
    onSoftTransitionsEnabled: (Boolean) -> Unit = {},
    onImport: () -> Unit = {},
    onAutoplay: (Boolean) -> Unit = {},
    onSound: () -> Unit = {},
    onDownloads: () -> Unit = {},
    updateReady: Boolean = false,
    updateStatus: String = "",
    updates: (@Composable () -> Unit)? = null,
    onStats: () -> Unit = {},
) {
    val preferences = state.preferences
    val scroll = rememberScrollState()
    var open by rememberSaveable { mutableStateOf<Section?>(null) }
    var touched by rememberSaveable { mutableStateOf(false) }
    var updateFirst by rememberSaveable { mutableStateOf(false) }
    // A waiting update opens on top, but only until the listener picks something. After that nothing moves by itself.
    if (updateReady && !touched && !updateFirst) {
        updateFirst = true
        open = Section.UPDATES
    }
    val order = Section.entries.filter { it != Section.UPDATES || updates != null }
        .sortedByDescending { updateFirst && it == Section.UPDATES }

    Box(Modifier.fillMaxSize().verticalScroll(scroll), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(VioletLayout.itemSpacing),
        ) {
            SectionTitle(stringResource(R.string.settings))
            LibraryNotices(state, onPermission, onSettings, onRefresh)
            for (section in order) key(section) {
                SettingsSection(
                    title = stringResource(
                        when (section) {
                            Section.THEME -> R.string.theme_title
                            Section.PLAYBACK -> R.string.playback_settings
                            Section.LIBRARY -> R.string.collection_settings
                            Section.HISTORY -> R.string.history_settings
                            Section.UPDATES -> R.string.updates
                            Section.ABOUT -> R.string.about_app
                        }
                    ),
                    summary = when (section) {
                        Section.THEME -> stringResource(preferences.theme.label())
                        Section.PLAYBACK -> playbackSummary(preferences)
                        Section.LIBRARY ->
                            if (state.hasPermission) trackCountLabel(state.stats.trackCount)
                            else stringResource(R.string.permission_denied)
                        Section.HISTORY -> stringResource(preferences.period.label())
                        Section.UPDATES -> updateStatus
                        Section.ABOUT -> stringResource(R.string.app_name) + " " + BuildConfig.VERSION_NAME
                    },
                    icon = when (section) {
                        Section.THEME -> VioletIcons.Theme
                        Section.PLAYBACK -> VioletIcons.Music
                        Section.LIBRARY -> VioletIcons.Library
                        Section.HISTORY -> VioletIcons.Stats
                        Section.UPDATES -> VioletIcons.Update
                        Section.ABOUT -> VioletIcons.Info
                    },
                    open = open == section,
                    scroll = scroll,
                    onToggle = {
                        touched = true
                        open = if (open == section) null else section
                    },
                    announceSummary = section == Section.UPDATES,
                ) {
                    when (section) {
                        Section.THEME -> ThemePicker(preferences.theme, onTheme)
                        Section.PLAYBACK -> {
                            SettingsAction(stringResource(R.string.sound_title), stringResource(R.string.sound_description), onClick = onSound)
                            SwitchSetting(stringResource(R.string.auto_continue), stringResource(R.string.auto_description),
                                preferences.autoplay, onAutoplay, Color.Transparent)
                            SwitchSetting(stringResource(R.string.normalize_loudness), stringResource(R.string.normalize_loudness_description),
                                preferences.normalizeLoudness, onNormalizeLoudness, Color.Transparent)
                            SwitchSetting(stringResource(R.string.soft_transitions), stringResource(R.string.soft_transitions_description),
                                preferences.softTransitionsEnabled, onSoftTransitionsEnabled, Color.Transparent)
                        }
                        Section.LIBRARY -> {
                            SettingsAction(
                                stringResource(R.string.scan_library),
                                scanSummary(state),
                                enabled = state.hasPermission && state.scanStatus !is ScanStatus.Running,
                                onClick = onRefresh,
                            )
                            SettingsAction(stringResource(R.string.downloads), stringResource(R.string.downloads_summary), onClick = onDownloads)
                            SettingsAction(stringResource(R.string.home_import_playlists), onClick = onImport)
                            SettingsAction(stringResource(R.string.backup_title), onClick = onBackup)
                        }
                        Section.HISTORY -> {
                            Note(stringResource(R.string.history_period_description))
                            PeriodPicker(preferences.period, Modifier.padding(horizontal = VioletLayout.contentPadding), onPeriod)
                            SettingsAction(stringResource(R.string.listening_stats), onClick = onStats)
                        }
                        Section.UPDATES -> updates?.invoke()
                        Section.ABOUT -> {
                            Note(stringResource(R.string.about_description))
                            Note(stringResource(R.string.privacy_description))
                            AboutSignature()
                        }
                    }
                }
            }
            Box(Modifier.padding(bottom = 12.dp))
        }
    }
}

@Composable
private fun playbackSummary(preferences: LibraryPreferences): String {
    val enabled = listOfNotNull(
        stringResource(R.string.auto_continue).takeIf { preferences.autoplay },
        stringResource(R.string.normalize_loudness).takeIf { preferences.normalizeLoudness },
        stringResource(R.string.soft_transitions).takeIf { preferences.softTransitionsEnabled },
    )
    return enabled.joinToString().ifEmpty { stringResource(R.string.sound_title) }
}

@Composable
private fun scanSummary(state: LibraryUiState): String {
    val scan = state.scanStatus
    val result = when {
        scan is ScanStatus.Complete -> stringResource(R.string.scan_complete, trackCountLabel(scan.processed))
        else -> state.lastScan?.let {
            stringResource(R.string.last_scan, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)))
        } ?: stringResource(R.string.never_scanned)
    }
    val missing = state.stats.unavailableCount
    return if (missing == 0) result else result + "\n" + pluralStringResource(R.plurals.saved_unavailable, missing, missing)
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = VioletLayout.contentPadding, vertical = 4.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
