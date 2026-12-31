package dev.violet.music.feature.download

import android.content.ClipboardManager
import android.content.Context
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.violet.music.R
import dev.violet.music.core.download.Download
import dev.violet.music.core.download.DownloadProblem
import dev.violet.music.core.download.DownloadStep
import dev.violet.music.core.download.FileKind
import dev.violet.music.core.download.LinkPreview
import dev.violet.music.core.download.SavePermission
import dev.violet.music.core.ui.SectionTitle
import dev.violet.music.core.ui.SwitchSetting
import dev.violet.music.core.ui.VioletIcons
import dev.violet.music.core.ui.theme.VioletLayout

@Composable
fun DownloadScreen(viewModel: DownloadViewModel) {
    val link by viewModel.link.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val wifiOnly by viewModel.wifiOnly.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.watch() }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.download()
    }
    DownloadContent(
        link, downloads, wifiOnly,
        onEdit = viewModel::edit,
        onPaste = { copiedText(context)?.let(viewModel::check) },
        onCheck = { viewModel.check() },
        onDownload = {
            if (SavePermission.isGranted(context)) viewModel.download() else permission.launch(SavePermission.NAME)
        },
        onWifiOnly = viewModel::wifiOnly,
        onRetry = viewModel::retry,
        onRemove = viewModel::remove,
        onForgetFinished = viewModel::forgetFinished,
    )
}

private fun copiedText(context: Context): String? =
    context.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }
        ?.getItemAt(0)?.coerceToText(context)?.toString()

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DownloadContent(
    link: LinkUiState,
    downloads: List<Download>,
    wifiOnly: Boolean,
    onEdit: (String) -> Unit = {},
    onPaste: () -> Unit = {},
    onCheck: () -> Unit = {},
    onDownload: () -> Unit = {},
    onWifiOnly: (Boolean) -> Unit = {},
    onRetry: (String) -> Unit = {},
    onRemove: (String) -> Unit = {},
    onForgetFinished: () -> Unit = {},
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(VioletLayout.itemSpacing),
    ) {
        item("title") {
            SectionTitle(stringResource(R.string.downloads))
            Text(
                stringResource(R.string.downloads_help),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item("link") {
            Column(verticalArrangement = Arrangement.spacedBy(VioletLayout.itemSpacing)) {
                OutlinedTextField(
                    link.text,
                    onEdit,
                    Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.download_link)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { onCheck() }),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(VioletLayout.itemSpacing)) {
                    OutlinedButton(onClick = onPaste, enabled = !link.checking) { Text(stringResource(R.string.download_paste)) }
                    Button(onClick = onCheck, enabled = link.text.isNotBlank() && !link.checking && link.preview == null) {
                        Text(stringResource(R.string.download_check))
                    }
                }
                if (link.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                link.problem?.let {
                    Text(
                        stringResource(it.message()),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                link.preview?.let { Preview(it, onDownload, onCancel = { onEdit("") }) }
            }
        }
        item("wifi") {
            SwitchSetting(
                stringResource(R.string.download_wifi_only), stringResource(R.string.download_wifi_only_description),
                wifiOnly, onWifiOnly, Color.Transparent,
            )
        }
        items(downloads, key = { it.key }) { DownloadRow(it, onRetry, onRemove) }
        if (downloads.any { it.finished }) item("forget") {
            TextButton(onClick = onForgetFinished) { Text(stringResource(R.string.download_forget_finished)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Preview(preview: LinkPreview, onDownload: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.padding(VioletLayout.contentPadding).semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(VioletLayout.itemSpacing),
        ) {
            Text(preview.name, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val size = preview.size?.let { Formatter.formatShortFileSize(context, it) } ?: stringResource(R.string.download_size_unknown)
            val kind = if (preview.kind == FileKind.ZIP) stringResource(R.string.download_archive) else preview.name.substringAfterLast('.').uppercase()
            Text("$kind · $size", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (preview.exists) Text(stringResource(R.string.download_exists))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(VioletLayout.itemSpacing)) {
                if (!preview.exists) Button(onClick = onDownload) { Text(stringResource(R.string.download_start)) }
                TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

@Composable
private fun DownloadRow(download: Download, onRetry: (String) -> Unit, onRemove: (String) -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)) {
        Row(
            Modifier.padding(start = VioletLayout.contentPadding, top = 8.dp, end = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(download.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    status(download),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (download.step == DownloadStep.FAILED) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val total = download.total
                if (download.step == DownloadStep.LOADING && total != null)
                    LinearProgressIndicator({ (download.received.toFloat() / total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                else if (download.step == DownloadStep.LOADING || download.step == DownloadStep.SAVING)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                if (download.step == DownloadStep.FAILED)
                    TextButton(onClick = { onRetry(download.key) }, contentPadding = PaddingValues(0.dp)) {
                        Text(stringResource(R.string.retry))
                    }
            }
            if (download.step != DownloadStep.SAVING) IconButton(onClick = { onRemove(download.key) }) {
                Icon(
                    VioletIcons.Close,
                    stringResource(if (download.finished) R.string.download_forget else R.string.download_cancel, download.name),
                    Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun status(download: Download): String {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    @Composable
    fun progress() = download.total?.let { stringResource(R.string.download_progress, size(download.received), size(it)) }
        ?: size(download.received)
    return when (download.step) {
        DownloadStep.WAITING -> {
            val reason = stringResource(if (download.wifiOnly) R.string.download_waiting_wifi else R.string.download_waiting)
            // The connection broke. What has arrived is kept.
            if (download.received > 0) reason + "\n" + progress() else reason
        }
        DownloadStep.LOADING -> progress()
        DownloadStep.SAVING -> stringResource(R.string.download_saving)
        DownloadStep.DONE -> listOfNotNull(
            download.saved.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.download_saved, it, it) },
            download.alreadyThere.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.download_already_there, it, it) },
        ).joinToString(". ")
        DownloadStep.FAILED -> stringResource((download.problem ?: DownloadProblem.FAILED).message())
    }
}

private fun DownloadProblem.message() = when (this) {
    DownloadProblem.NO_LINK -> R.string.download_no_link
    DownloadProblem.WEB_PAGE -> R.string.download_web_page
    DownloadProblem.UNSUPPORTED -> R.string.download_unsupported
    DownloadProblem.NOT_FOUND -> R.string.download_not_found
    DownloadProblem.FORBIDDEN -> R.string.download_forbidden
    DownloadProblem.REFUSED -> R.string.download_refused
    DownloadProblem.NO_CONNECTION -> R.string.download_no_connection
    DownloadProblem.INTERRUPTED -> R.string.download_interrupted
    DownloadProblem.NO_SPACE -> R.string.download_no_space
    DownloadProblem.DAMAGED -> R.string.download_damaged
    DownloadProblem.EMPTY_ARCHIVE -> R.string.download_empty_archive
    DownloadProblem.FAILED -> R.string.download_failed
}
