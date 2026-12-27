package dev.violet.music.core.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.toUpperCase
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.violet.music.R

// The 1AM look: a light serif for titles, a monospace for service labels, the system font for lists and long text.
// Both fonts have one weight. Letters they lack, such as Japanese, come from the system font.
private val Serif = FontFamily(Font(R.font.forum))
private val Mono = FontFamily(Font(R.font.plex_mono))

private fun serif(size: Int, line: Int) =
    TextStyle(fontFamily = Serif, fontWeight = FontWeight.Normal, fontSize = size.sp, lineHeight = line.sp)

private val Label = TextStyle(fontFamily = Mono, fontSize = 11.sp, lineHeight = 16.sp)

internal val BrandTypography = Typography(
    headlineLarge = serif(36, 42),
    headlineMedium = serif(31, 37),
    headlineSmall = serif(27, 34),
    titleLarge = serif(24, 30),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
    labelMedium = TextStyle(fontFamily = Mono, fontSize = 12.sp, lineHeight = 16.sp),
)

@Composable
internal fun TabLabel(text: String, color: Color) {
    // Wide letters would not fit next to each other once the listener enlarges text.
    if (LocalDensity.current.fontScale > 1.3f)
        Text(text, color = color, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
    else Text(
        text.toUpperCase(Locale.current),
        // Screen readers may spell out capitals.
        Modifier.clearAndSetSemantics { this.text = AnnotatedString(text) },
        color = color,
        style = Label.copy(letterSpacing = 0.5.sp),
        textAlign = TextAlign.Center,
        maxLines = 1,
    )
}

@Composable
internal fun WelcomeSignature() = Signature(Modifier.padding(bottom = 12.dp))

@Composable
internal fun AboutSignature() {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val line = MaterialTheme.colorScheme.primary
        Box(
            Modifier.fillMaxWidth().height(1.dp)
                .background(Brush.horizontalGradient(listOf(Color.Transparent, line, Color.Transparent)))
        )
        Signature(Modifier)
        Text(
            stringResource(R.string.edition_label),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = Label.copy(letterSpacing = 1.5.sp),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Signature(modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(R.string.brand_phrase),
            style = serif(24, 30).copy(letterSpacing = 3.sp),
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.brand_motto),
            color = MaterialTheme.colorScheme.primary,
            style = Label.copy(letterSpacing = 1.5.sp),
            textAlign = TextAlign.Center,
        )
    }
}
