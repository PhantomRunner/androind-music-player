package dev.violet.music.feature.player

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.violet.music.R
import dev.violet.music.core.ui.displayMetadata
import dev.violet.music.core.playback.PlaybackUiState
import dev.violet.music.core.ui.LoadingState
import dev.violet.music.core.ui.MessageCard

private class ChooseLyrics : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LyricsScreen(
    state: PlaybackUiState,
    lyrics: LyricsViewModel,
    onBack: () -> Unit,
    onSeek: (Long) -> Unit,
) {
    val current = state.current
    val trackId = current?.id
    val result by lyrics.state.collectAsStateWithLifecycle()
    val chooser = remember { ChooseLyrics() }
    val picker = rememberLauncherForActivityResult(chooser, lyrics::picked)
    LaunchedEffect(trackId) { lyrics.show(trackId) }
    Column(Modifier.fillMaxSize()) {
        PlayerHeader(stringResource(R.string.local_lyrics), onBack)
        if (current == null) {
            MessageCard(stringResource(R.string.nothing_playing), stringResource(R.string.choose_track))
            return@Column
        }
        val document = result.lyrics.takeIf { result.trackId == trackId }
        val active = document?.lineAt(state.positionMs) ?: -1
        key(current.occurrenceId) {
            val scroll = rememberLazyListState()
            LaunchedEffect(active, document) {
                if (active >= 0) scroll.animateScrollToItem(active + 1)
                else if (!document?.lines.isNullOrEmpty()) scroll.animateScrollToItem(0)
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                state = scroll,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item("controls") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(current.title.displayMetadata(), style = MaterialTheme.typography.titleLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                enabled = !result.saving,
                                onClick = {
                                    lyrics.pickFor(current.id)
                                    picker.launch(arrayOf("text/*", "application/octet-stream", "application/x-lrc"))
                                },
                            ) { Text(stringResource(R.string.choose_lyrics_file)) }
                            if (document != null && !result.embedded) {
                                TextButton(enabled = !result.saving, onClick = { lyrics.remove(current.id) }) {
                                    Text(stringResource(R.string.remove_lyrics_file))
                                }
                            }
                        }
                        when {
                            result.loading || result.saving || result.trackId != trackId -> LoadingState()
                            result.error ->
                                Text(stringResource(R.string.lyrics_open_error), color = MaterialTheme.colorScheme.error)
                            result.embedded -> Text(
                                stringResource(R.string.lyrics_embedded),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            document == null ->
                                Text(stringResource(R.string.lyrics_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (document?.plainText?.isNotBlank() == true) {
                    item("text") { Text(document.plainText, style = MaterialTheme.typography.bodyLarge) }
                } else if (document != null) {
                    itemsIndexed(document.lines, key = { _, entry -> entry.positionMs }) { index, line ->
                        if (line.text.isEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            return@itemsIndexed
                        }
                        val colors = MaterialTheme.colorScheme
                        val selectedLine = active == index
                        Surface(
                            onClick = { onSeek(line.positionMs) },
                            enabled = state.connected,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .semantics { selected = selectedLine },
                            color = if (selectedLine) colors.primaryContainer else colors.background,
                            contentColor = if (selectedLine) colors.onPrimaryContainer else colors.onSurfaceVariant,
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Text(line.text, Modifier.padding(12.dp), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }
}
