package dev.violet.music.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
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

fun appPalette(theme: AppTheme) = when (theme) {
    AppTheme.CRIMSON -> Crimson
    AppTheme.MIDNIGHT_VIOLET -> MidnightViolet
    AppTheme.COPPER_DUSK -> CopperDusk
}

@Composable
fun actionButtonColors() = androidx.compose.material3.ButtonDefaults.buttonColors(
    containerColor = MaterialTheme.colorScheme.primaryContainer,
    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
)

private val VioletTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
        fontSize = 32.sp, lineHeight = 38.sp,
    ),
    headlineMedium = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.5).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 28.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
)

@Composable
fun VioletTheme(theme: AppTheme = AppTheme.CRIMSON, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = appPalette(theme), typography = VioletTypography, content = content)
}
