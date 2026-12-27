package dev.violet.music.feature.sound

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.violet.music.R
import dev.violet.music.core.model.EqualizerPreset
import dev.violet.music.core.model.MAX_BAND_GAIN_DB
import dev.violet.music.core.model.MAX_PITCH_SEMITONES
import dev.violet.music.core.model.MAX_PLAYBACK_SPEED
import dev.violet.music.core.model.MIN_PLAYBACK_SPEED
import dev.violet.music.core.model.SoundSettings
import dev.violet.music.core.model.equalizerFrequencies
import dev.violet.music.core.model.playbackSpeed
import dev.violet.music.core.playback.equalizerCurve
import dev.violet.music.core.ui.LoadingState
import dev.violet.music.core.ui.SectionTitle
import dev.violet.music.core.ui.SwitchSetting
import kotlin.math.roundToInt

internal const val BAND_SLIDER_TAG = "equalizer-band-"

@Composable
fun SoundScreen(viewModel: SoundViewModel) {
    val sound by viewModel.state.collectAsStateWithLifecycle()
    val failed by viewModel.failed.collectAsStateWithLifecycle()
    val current = sound
    if (current == null) LoadingState() else SoundSettingsContent(current, failed, viewModel::edit)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SoundSettingsContent(
    sound: SoundSettings,
    failed: Boolean = false,
    onEdit: ((SoundSettings) -> SoundSettings) -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item("title") { SectionTitle(stringResource(R.string.sound_title)) }
        if (failed) {
            item("error") { Text(stringResource(R.string.settings_error), color = MaterialTheme.colorScheme.error) }
        }
        item("equalizer") {
            SwitchSetting(
                title = stringResource(R.string.sound_equalizer),
                description = stringResource(R.string.sound_equalizer_description),
                enabled = sound.equalizerEnabled,
                onChange = { enabled -> onEdit { it.copy(equalizerEnabled = enabled) } },
            )
        }
        item("curve") { EqualizerCurve(sound) }
        item("presets") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (preset in EqualizerPreset.entries) {
                    FilterChip(
                        selected = sound.preset == preset,
                        // Choosing a curve is a request to hear it.
                        onClick = { onEdit { it.copy(equalizerEnabled = true, bands = preset.bands) } },
                        label = { Text(stringResource(preset.label)) },
                    )
                }
            }
        }
        itemsIndexed(sound.bands, key = { index, _ -> "band-$index" }) { index, gain ->
            val frequency = frequencyLabel(equalizerFrequencies[index])
            val value = if (gain == 0f) stringResource(R.string.sound_gain_zero) else stringResource(R.string.sound_gain, gain)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    frequency,
                    Modifier.width(68.dp).clearAndSetSemantics {},
                    style = MaterialTheme.typography.labelLarge,
                )
                Slider(
                    value = gain,
                    onValueChange = { level -> onEdit { it.withBand(index, level) } },
                    valueRange = -MAX_BAND_GAIN_DB..MAX_BAND_GAIN_DB,
                    enabled = sound.equalizerEnabled,
                    modifier = Modifier.weight(1f).testTag(BAND_SLIDER_TAG + index).semantics {
                        contentDescription = frequency
                        stateDescription = value
                    },
                )
                Text(
                    value,
                    Modifier.width(76.dp).clearAndSetSemantics {},
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.End,
                )
            }
        }
        item("tempo-title") { SectionTitle(stringResource(R.string.sound_tempo)) }
        item("speed") {
            ValueSlider(
                label = stringResource(R.string.sound_speed),
                value = stringResource(R.string.sound_speed_value, sound.speed),
                position = sound.speed,
                range = MIN_PLAYBACK_SPEED..MAX_PLAYBACK_SPEED,
                onChange = { speed ->
                    onEdit { it.copy(speed = playbackSpeed((speed * 20).roundToInt() / 20f)) }
                },
            )
        }
        item("pitch") {
            ValueSlider(
                label = stringResource(R.string.sound_pitch),
                value = if (sound.pitchSemitones == 0) stringResource(R.string.sound_pitch_zero)
                else stringResource(R.string.sound_pitch_value, sound.pitchSemitones),
                position = sound.pitchSemitones.toFloat(),
                range = -MAX_PITCH_SEMITONES.toFloat()..MAX_PITCH_SEMITONES.toFloat(),
                onChange = { pitch -> onEdit { it.copy(pitchSemitones = pitch.roundToInt()) } },
            )
        }
        item("tempo-note") {
            Text(
                stringResource(R.string.sound_tempo_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item("silence") {
            SwitchSetting(
                title = stringResource(R.string.sound_skip_silence),
                description = stringResource(R.string.sound_skip_silence_description),
                enabled = sound.skipSilence,
                onChange = { enabled -> onEdit { it.copy(skipSilence = enabled) } },
            )
        }
        item("reset") {
            OutlinedButton(onClick = { onEdit { SoundSettings() } }, enabled = sound != SoundSettings()) {
                Text(stringResource(R.string.sound_reset))
            }
        }
    }
}

@Composable
private fun ValueSlider(
    label: String,
    value: String,
    position: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().heightIn(min = 72.dp)) {
        Row(Modifier.clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(value, style = MaterialTheme.typography.labelLarge)
        }
        Slider(
            value = position,
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.semantics {
                contentDescription = label
                stateDescription = value
            },
        )
    }
}

/** The audible result, including the headroom that protects boosted music from clipping. */
@Composable
private fun EqualizerCurve(sound: SoundSettings) {
    val points = remember(sound.activeBands) { equalizerCurve(sound.activeBands, CURVE_POINTS) }
    val colors = MaterialTheme.colorScheme
    val line = if (sound.equalizerEnabled) colors.primary else colors.outline
    val grid = colors.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(96.dp).clearAndSetSemantics {}) {
        fun y(gainDb: Float) = size.height * (CURVE_TOP_DB - gainDb) / (CURVE_TOP_DB - CURVE_BOTTOM_DB)
        drawLine(grid, Offset(0f, y(0f)), Offset(size.width, y(0f)), 1.dp.toPx())
        val path = Path()
        points.forEachIndexed { index, gain ->
            val x = size.width * index / (points.size - 1)
            val level = y(gain.coerceIn(CURVE_BOTTOM_DB, CURVE_TOP_DB))
            if (index == 0) path.moveTo(x, level) else path.lineTo(x, level)
        }
        drawPath(path, line, style = Stroke(3.dp.toPx()))
    }
}

private const val CURVE_POINTS = 96
private const val CURVE_TOP_DB = 6f
private const val CURVE_BOTTOM_DB = -24f

@Composable
private fun frequencyLabel(frequency: Double): String =
    if (frequency >= 1_000) stringResource(R.string.sound_kilohertz, (frequency / 1_000).roundToInt())
    else stringResource(R.string.sound_hertz, frequency.roundToInt())

private val EqualizerPreset.label: Int
    get() = when (this) {
        EqualizerPreset.FLAT -> R.string.preset_flat
        EqualizerPreset.BASS -> R.string.preset_bass
        EqualizerPreset.TREBLE -> R.string.preset_treble
        EqualizerPreset.VOCAL -> R.string.preset_vocal
        EqualizerPreset.ROCK -> R.string.preset_rock
        EqualizerPreset.ELECTRONIC -> R.string.preset_electronic
        EqualizerPreset.ACOUSTIC -> R.string.preset_acoustic
        EqualizerPreset.CLASSICAL -> R.string.preset_classical
        EqualizerPreset.QUIET -> R.string.preset_quiet
    }
