package dev.violet.music.feature.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.violet.music.core.ui.VioletIcons
import dev.violet.music.core.ui.theme.VioletLayout

/**
 * One row of the settings screen. It shows the current value and opens in place.
 *
 * The header stays still while the content grows under it. While the section opens, [scroll] follows it so that the
 * header never leaves the screen and the content comes into view.
 */
@Composable
internal fun SettingsSection(
    title: String,
    summary: String,
    icon: ImageVector,
    open: Boolean,
    scroll: ScrollState,
    onToggle: () -> Unit,
    announceSummary: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val visible = remember { MutableTransitionState(open) }
    visible.targetState = open
    val transition = rememberTransition(visible, label = "Settings section")
    val turn by transition.animateFloat({ settle() }, label = "Chevron") { if (it) 90f else 0f }
    val container by transition.animateColor({ settle() }, label = "Container") {
        if (it) colors.surface else colors.surface.copy(alpha = 0.6f)
    }
    var top by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableIntStateOf(0) }
    val margin = with(LocalDensity.current) { VioletLayout.itemSpacing.toPx() }
    LaunchedEffect(open) {
        if (!open || visible.isIdle) return@LaunchedEffect
        // Raw steps instead of scroll.scroll: a scroll in progress would swallow the next tap on a header.
        do {
            val last = visible.isIdle
            withFrameNanos {}
            // The listener has started to drag, and the finger wins.
            if (scroll.isScrollInProgress) break
            val above = top - margin - scroll.value
            val below = top + height + margin - (scroll.value + scroll.viewportSize)
            scroll.dispatchRawDelta(if (above < 0f) above else below.coerceIn(0f, above))
        } while (!last)
    }
    Surface(
        Modifier.fillMaxWidth().onGloballyPositioned {
            top = it.positionInParent().y
            height = it.size.height
        },
        shape = RoundedCornerShape(20.dp),
        color = container,
        contentColor = colors.onSurface,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 72.dp)
                    .clickable(role = Role.Button, onClick = onToggle)
                    .semantics(mergeDescendants = true) {
                        heading()
                        if (announceSummary) liveRegion = LiveRegionMode.Polite
                        if (open) collapse { onToggle(); true } else expand { onToggle(); true }
                    }
                    .padding(horizontal = VioletLayout.contentPadding, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(VioletLayout.contentPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, null, Modifier.size(22.dp), tint = colors.primary)
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(summary, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                Icon(VioletIcons.Chevron, null, Modifier.size(18.dp).rotate(turn), tint = colors.onSurfaceVariant)
            }
            // Old text is gone before new text appears, so two sections never show through each other.
            transition.AnimatedVisibility(
                visible = { it },
                enter = expandVertically(settle(), expandFrom = Alignment.Top) + fadeIn(tween(160, delayMillis = 60)),
                exit = shrinkVertically(settle(), shrinkTowards = Alignment.Top) + fadeOut(tween(80)),
            ) {
                Column(Modifier.fillMaxWidth().padding(bottom = VioletLayout.itemSpacing)) { content() }
            }
        }
    }
}

/** Settles in about 0.3 s without overshoot. Compose finishes it at once when animations are off in Android. */
private fun <T> settle() = spring<T>(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)

/** An action or a way to another screen inside a section. */
@Composable
internal fun SettingsAction(title: String, description: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.5f),
        headlineContent = { Text(title) },
        supportingContent = description?.let { { Text(it) } },
        trailingContent = {
            Icon(VioletIcons.Chevron, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
