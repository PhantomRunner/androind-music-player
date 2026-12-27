package dev.violet.music.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import dev.violet.music.core.model.AppTheme

private val Crimson = darkColorScheme(
    primary = Color(0xFFFF4658),
    onPrimary = Color(0xFF090402),
    primaryContainer = Color(0xFF940217),
    onPrimaryContainer = Color(0xFFF2E3DB),
    inversePrimary = Color(0xFF940217),
    secondary = Color(0xFFF2E3DB),
    onSecondary = Color(0xFF250A0E),
    secondaryContainer = Color(0xFF46040E),
    onSecondaryContainer = Color(0xFFF2E3DB),
    tertiary = Color(0xFFFFB691),
    onTertiary = Color(0xFF250A0E),
    tertiaryContainer = Color(0xFF46040E),
    onTertiaryContainer = Color(0xFFF2E3DB),
    background = Color(0xFF090402),
    onBackground = Color(0xFFF2E3DB),
    surface = Color(0xFF250A0E),
    onSurface = Color(0xFFF2E3DB),
    surfaceVariant = Color(0xFF46040E),
    onSurfaceVariant = Color(0xFFB47E77),
    surfaceTint = Color(0xFF940217),
    surfaceDim = Color(0xFF100607),
    surfaceBright = Color(0xFF46040E),
    surfaceContainerLowest = Color(0xFF090402),
    surfaceContainerLow = Color(0xFF19090B),
    surfaceContainer = Color(0xFF250A0E),
    surfaceContainerHigh = Color(0xFF2C1014),
    surfaceContainerHighest = Color(0xFF381318),
    inverseSurface = Color(0xFFF2E3DB),
    inverseOnSurface = Color(0xFF250A0E),
    outline = Color(0xFFB47E77),
    outlineVariant = Color(0xFF593137),
    error = Color(0xFFFFB691),
    onError = Color(0xFF250A0E),
    errorContainer = Color(0xFF46040E),
    onErrorContainer = Color(0xFFF2E3DB),
)

private val MidnightViolet = darkColorScheme(
    primary = Color(0xFFA78BFA),
    onPrimary = Color(0xFF21143F),
    primaryContainer = Color(0xFF7764D8),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFFA78BFA),
    background = Color(0xFF101116),
    onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF1D1F29),
    onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF292B39),
    onSurfaceVariant = Color(0xFFA9ABBA),
    outline = Color(0xFF555767),
    error = Color(0xFFEF7777),
    onError = Color(0xFF310D0D),
)

private val CopperDusk = darkColorScheme(
    primary = Color(0xFFF2B785),
    onPrimary = Color(0xFF21120A),
    primaryContainer = Color(0xFF512D1C),
    onPrimaryContainer = Color(0xFFFFE2CD),
    inversePrimary = Color(0xFF804725),
    secondary = Color(0xFF98CEC5),
    onSecondary = Color(0xFF112B28),
    secondaryContainer = Color(0xFF25443F),
    onSecondaryContainer = Color(0xFFBEE9E1),
    tertiary = Color(0xFFDBC5A0),
    onTertiary = Color(0xFF312612),
    tertiaryContainer = Color(0xFF4B3A23),
    onTertiaryContainer = Color(0xFFF0D9B0),
    background = Color(0xFF101819),
    onBackground = Color(0xFFF1EFEB),
    surface = Color(0xFF172526),
    onSurface = Color(0xFFF1EFEB),
    surfaceVariant = Color(0xFF26393A),
    onSurfaceVariant = Color(0xFFB5C6C2),
    surfaceContainerLowest = Color(0xFF0C1415),
    surfaceContainerLow = Color(0xFF141F20),
    surfaceContainer = Color(0xFF1B2B2C),
    surfaceContainerHigh = Color(0xFF223334),
    surfaceContainerHighest = Color(0xFF2B3D3E),
    inverseSurface = Color(0xFFE1EBE8),
    inverseOnSurface = Color(0xFF213030),
    outline = Color(0xFF78928E),
    outlineVariant = Color(0xFF425653),
    error = Color(0xFFFFB8AC),
    onError = Color(0xFF451810),
    errorContainer = Color(0xFF662C22),
    onErrorContainer = Color(0xFFFFDAD4),
)

/** Fills every role, so no part of the screen falls back to the default Material colours. */
private fun darkPalette(
    primary: Color,
    onPrimary: Color,
    primaryContainer: Color,
    onPrimaryContainer: Color,
    secondary: Color,
    secondaryContainer: Color,
    tertiary: Color,
    background: Color,
    surface: Color,
    surfaceVariant: Color,
    text: Color,
    secondaryText: Color,
    divider: Color,
) = darkColorScheme(
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    inversePrimary = primaryContainer,
    secondary = secondary,
    onSecondary = background,
    secondaryContainer = secondaryContainer,
    onSecondaryContainer = text,
    tertiary = tertiary,
    onTertiary = background,
    tertiaryContainer = secondaryContainer,
    onTertiaryContainer = text,
    background = background,
    onBackground = text,
    surface = surface,
    onSurface = text,
    surfaceVariant = surfaceVariant,
    onSurfaceVariant = secondaryText,
    surfaceTint = primaryContainer,
    surfaceDim = background,
    surfaceBright = surfaceVariant,
    surfaceContainerLowest = background,
    surfaceContainerLow = lerp(background, surface, 0.5f),
    surfaceContainer = surface,
    surfaceContainerHigh = lerp(surface, surfaceVariant, 0.4f),
    surfaceContainerHighest = lerp(surface, surfaceVariant, 0.8f),
    inverseSurface = text,
    inverseOnSurface = background,
    outline = lerp(secondaryText, surface, 0.25f),
    outlineVariant = divider,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF3B0907),
    errorContainer = Color(0xFF6B2420),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val Ocean = darkPalette(
    primary = Color(0xFF5CC8F5),
    onPrimary = Color(0xFF04202E),
    primaryContainer = Color(0xFF0B5C7D),
    onPrimaryContainer = Color(0xFFDDF4FF),
    secondary = Color(0xFF8FD6C8),
    secondaryContainer = Color(0xFF123A4A),
    tertiary = Color(0xFFC3C8F2),
    background = Color(0xFF07131A),
    surface = Color(0xFF0F222C),
    surfaceVariant = Color(0xFF183441),
    text = Color(0xFFEAF4F8),
    secondaryText = Color(0xFF9DB8C4),
    divider = Color(0xFF2C4A58),
)

private val Forest = darkPalette(
    primary = Color(0xFF7FD69A),
    onPrimary = Color(0xFF08210F),
    primaryContainer = Color(0xFF1F6A3A),
    onPrimaryContainer = Color(0xFFDFF7E5),
    secondary = Color(0xFFD6D08A),
    secondaryContainer = Color(0xFF23402C),
    tertiary = Color(0xFF9AD3D0),
    background = Color(0xFF0A140D),
    surface = Color(0xFF142419),
    surfaceVariant = Color(0xFF1F3626),
    text = Color(0xFFECF4ED),
    secondaryText = Color(0xFFA3BBA8),
    divider = Color(0xFF34503C),
)

private val Rose = darkPalette(
    primary = Color(0xFFF59AC0),
    onPrimary = Color(0xFF330B1D),
    primaryContainer = Color(0xFF8E3560),
    onPrimaryContainer = Color(0xFFFFE3EE),
    secondary = Color(0xFFD9B8F0),
    secondaryContainer = Color(0xFF47243A),
    tertiary = Color(0xFFF2C3A4),
    background = Color(0xFF150C12),
    surface = Color(0xFF26161F),
    surfaceVariant = Color(0xFF392230),
    text = Color(0xFFF8EDF2),
    secondaryText = Color(0xFFC8A9B8),
    divider = Color(0xFF573A4A),
)

private val Black = darkPalette(
    primary = Color(0xFFE6E6E6),
    onPrimary = Color(0xFF111111),
    primaryContainer = Color(0xFF3A3A3A),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFFBDBDBD),
    secondaryContainer = Color(0xFF2A2A2A),
    tertiary = Color(0xFFC9C9C9),
    background = Color(0xFF000000),
    surface = Color(0xFF121212),
    surfaceVariant = Color(0xFF1F1F1F),
    text = Color(0xFFF2F2F2),
    secondaryText = Color(0xFFA6A6A6),
    divider = Color(0xFF333333),
)

fun appPalette(theme: AppTheme) = when (theme) {
    AppTheme.CRIMSON -> Crimson
    AppTheme.MIDNIGHT_VIOLET -> MidnightViolet
    AppTheme.COPPER_DUSK -> CopperDusk
    AppTheme.OCEAN -> Ocean
    AppTheme.FOREST -> Forest
    AppTheme.ROSE -> Rose
    AppTheme.BLACK -> Black
}

@Composable
fun actionButtonColors() = androidx.compose.material3.ButtonDefaults.buttonColors(
    containerColor = MaterialTheme.colorScheme.primaryContainer,
    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
)

@Composable
fun VioletTheme(theme: AppTheme = AppTheme.Default, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = appPalette(theme), typography = BrandTypography, content = content)
}
