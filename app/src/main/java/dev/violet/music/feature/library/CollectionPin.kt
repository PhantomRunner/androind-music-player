package dev.violet.music.feature.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.violet.music.R
import dev.violet.music.core.ui.VioletIcons

@Composable
internal fun CollectionPin(
    name: String,
    pinned: Boolean,
    grid: Boolean,
    onPin: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    val toggle: @Composable () -> Unit = {
        IconToggleButton(checked = pinned, onCheckedChange = onPin) {
            Icon(
                VioletIcons.Pin,
                stringResource(if (pinned) R.string.unpin_collection else R.string.pin_collection, name),
                tint = if (pinned) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (grid) {
        Box(Modifier.fillMaxWidth()) {
            content()
            Box(Modifier.align(Alignment.TopEnd).background(
                MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), CircleShape,
            )) { toggle() }
        }
    } else {
        Row(Modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { content() }
            toggle()
        }
    }
}
