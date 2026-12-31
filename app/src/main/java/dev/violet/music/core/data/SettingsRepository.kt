package dev.violet.music.core.data

import androidx.room.withTransaction
import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.database.PreferenceEntity
import dev.violet.music.core.model.AppTheme
import dev.violet.music.core.model.DisplayMode
import dev.violet.music.core.model.HistoryPeriod
import dev.violet.music.core.model.LibraryCategory
import dev.violet.music.core.model.LibraryPreferences
import dev.violet.music.core.model.SoundSettings
import dev.violet.music.core.model.decodeBands
import dev.violet.music.core.model.encodeBands
import dev.violet.music.core.model.pitchSemitones
import dev.violet.music.core.model.playbackSpeed
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.json.JSONArray

private const val RECENT_SEARCHES = "search.recentQueries"
private const val SEARCH_HISTORY_LIMIT = 10
// Retain the original key so existing choices and backups remain readable.
private const val SOFT_TRANSITIONS = "playback.crossfade"
private const val EQUALIZER_ENABLED = "sound.equalizer"
private const val EQUALIZER_BANDS = "sound.bands"
private const val SPEED = "sound.speed"
private const val PITCH = "sound.pitch"
private const val AUTO_UPDATE = "updates.automatic"
private const val WIFI_ONLY_DOWNLOADS = "downloads.wifiOnly"
private const val SKIP_SILENCE = "sound.skipSilence"

@Singleton
class SettingsRepository @Inject constructor(private val database: MusicDatabase) {
    val recentSearches = database.experienceDao().observePreference(RECENT_SEARCHES).map(::decodeSearches)
    val softTransitionsEnabled = database.experienceDao().observePreference(SOFT_TRANSITIONS)
        .map { it == "true" }
        .distinctUntilChanged()

    val preferences =
        database.experienceDao().preferences().map { rows ->
            val values = rows.associate { it.key to it.value }
            LibraryPreferences(
                period =
                    values["history.period"]?.let {
                        runCatching { HistoryPeriod.valueOf(it) }.getOrNull()
                    } ?: HistoryPeriod.MONTH,
                modes =
                    LibraryCategory.entries
                        .mapNotNull { category ->
                            values["mode.${category.name}"]?.let { value ->
                                runCatching { category to DisplayMode.valueOf(value) }.getOrNull()
                            }
                        }
                        .toMap(),
                sorts =
                    LibraryCategory.entries
                        .mapNotNull { category ->
                            values["sort.${category.name}"]?.let { category to it }
                        }
                        .toMap(),
                normalizeLoudness = values["playback.replayGain"] == "true",
                theme = AppTheme.entries.firstOrNull { it.name == values["appearance.theme"] }
                    ?: AppTheme.Default,
                softTransitionsEnabled = values[SOFT_TRANSITIONS] == "true",
                autoplay = values["playback.autoplay"] != "false",
            )
        }

    val sound = database.experienceDao().preferences().map { rows ->
        val values = rows.associate { it.key to it.value }
        SoundSettings(
            equalizerEnabled = values[EQUALIZER_ENABLED] == "true",
            bands = decodeBands(values[EQUALIZER_BANDS]),
            speed = playbackSpeed(values[SPEED]?.toFloatOrNull()),
            pitchSemitones = pitchSemitones(values[PITCH]?.toIntOrNull()),
            skipSilence = values[SKIP_SILENCE] == "true",
        )
    }.distinctUntilChanged()

    suspend fun sound(value: SoundSettings) = database.withTransaction {
        save(EQUALIZER_ENABLED, value.equalizerEnabled.toString())
        save(EQUALIZER_BANDS, encodeBands(value.bands))
        save(SPEED, value.speed.toString())
        save(PITCH, value.pitchSemitones.toString())
        save(SKIP_SILENCE, value.skipSilence.toString())
    }

    val autoUpdate = database.experienceDao().observePreference(AUTO_UPDATE).map { it != "false" }.distinctUntilChanged()

    suspend fun autoUpdate(enabled: Boolean) = save(AUTO_UPDATE, enabled.toString())

    val wifiOnlyDownloads = database.experienceDao().observePreference(WIFI_ONLY_DOWNLOADS).map { it == "true" }.distinctUntilChanged()

    suspend fun wifiOnlyDownloads(enabled: Boolean) = save(WIFI_ONLY_DOWNLOADS, enabled.toString())

    suspend fun autoplay(enabled: Boolean) = save("playback.autoplay", enabled.toString())

    suspend fun normalizeLoudness(enabled: Boolean) = save("playback.replayGain", enabled.toString())

    suspend fun setSoftTransitionsEnabled(enabled: Boolean) = save(SOFT_TRANSITIONS, enabled.toString())

    suspend fun theme(value: AppTheme) = save("appearance.theme", value.name)

    suspend fun period(value: HistoryPeriod) = save("history.period", value.name)

    suspend fun mode(category: LibraryCategory, value: DisplayMode) =
        save("mode.${category.name}", value.name)

    suspend fun sort(category: LibraryCategory, value: String) =
        save("sort.${category.name}", value)

    suspend fun recordSearch(query: String) {
        val text = query.trim()
        if (text.isEmpty()) return
        updateSearches { existing ->
            (listOf(text) + existing.filterNot { it.equals(text, ignoreCase = true) })
                .take(SEARCH_HISTORY_LIMIT)
        }
    }

    suspend fun removeSearch(query: String) = updateSearches { existing ->
        existing.filterNot { it.equals(query, ignoreCase = true) }
    }

    suspend fun clearSearches() = updateSearches { emptyList() }

    private suspend fun updateSearches(edit: (List<String>) -> List<String>) {
        database.withTransaction {
            val current = decodeSearches(database.experienceDao().readPreference(RECENT_SEARCHES))
            val updated = edit(current)
            if (updated != current) save(RECENT_SEARCHES, JSONArray(updated).toString())
        }
    }

    private suspend fun save(key: String, value: String) =
        database.experienceDao().preference(PreferenceEntity(key, value))
}

private fun decodeSearches(value: String?): List<String> {
    if (value == null) return emptyList()
    val values = runCatching { JSONArray(value) }.getOrNull() ?: return emptyList()
    return List(minOf(values.length(), SEARCH_HISTORY_LIMIT)) { values.optString(it) }
        .filter(String::isNotBlank)
}
