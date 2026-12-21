package pro.edgevision.lab.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class EdgeVisionColors(
    val canvas: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceRecessed: Color,
    val surfaceOverlay: Color,
    val border: Color,
    val borderStrong: Color,
    val gridLine: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentMuted: Color,
    val accentBorder: Color,
    val success: Color,
    val successMuted: Color,
    val warning: Color,
    val warningMuted: Color,
    val danger: Color,
    val dangerMuted: Color,
)

@Immutable
data class EdgeVisionSpacing(
    val xxs: Dp = 4.dp,
    val xs: Dp = 6.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 20.dp,
    val xxl: Dp = 24.dp,
)

@Immutable
data class EdgeVisionMonoTypography(
    val metricHero: TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum",
    ),
    val metricLarge: TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.3).sp,
        fontFeatureSettings = "tnum",
    ),
    val metricMedium: TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontFeatureSettings = "tnum",
    ),
    val metricSmall: TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum",
    ),
    val micro: TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.6.sp,
        fontFeatureSettings = "tnum",
    ),
)

val DarkConsoleColors = EdgeVisionColors(
    canvas = Color(0xFF0B0F14),
    surface = Color(0xFF121820),
    surfaceElevated = Color(0xFF18202B),
    surfaceRecessed = Color(0xFF0E131A),
    surfaceOverlay = Color(0xD90B0F14),
    border = Color(0xFF232D3B),
    borderStrong = Color(0xFF334257),
    gridLine = Color(0xFF1A222E),
    textPrimary = Color(0xFFE6EDF5),
    textSecondary = Color(0xFF93A3B8),
    textMuted = Color(0xFF607086),
    accent = Color(0xFF38BDF8),
    accentMuted = Color(0x1E38BDF8),
    accentBorder = Color(0x5238BDF8),
    success = Color(0xFF34D399),
    successMuted = Color(0x1E34D399),
    warning = Color(0xFFFBBF24),
    warningMuted = Color(0x1EFBBF24),
    danger = Color(0xFFF87171),
    dangerMuted = Color(0x1EF87171),
)

val LocalEdgeVisionColors = staticCompositionLocalOf { DarkConsoleColors }
val LocalEdgeVisionSpacing = staticCompositionLocalOf { EdgeVisionSpacing() }
val LocalEdgeVisionMono = staticCompositionLocalOf { EdgeVisionMonoTypography() }

private val MaterialDarkColorScheme = darkColorScheme(
    primary = DarkConsoleColors.accent,
    onPrimary = Color(0xFF05131C),
    primaryContainer = Color(0xFF103347),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = DarkConsoleColors.success,
    onSecondary = Color(0xFF042016),
    secondaryContainer = Color(0xFF103126),
    onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = DarkConsoleColors.warning,
    onTertiary = Color(0xFF241700),
    error = DarkConsoleColors.danger,
    onError = Color(0xFF2B0909),
    errorContainer = Color(0xFF3A1416),
    onErrorContainer = Color(0xFFFECACA),
    background = DarkConsoleColors.canvas,
    onBackground = DarkConsoleColors.textPrimary,
    surface = DarkConsoleColors.surface,
    onSurface = DarkConsoleColors.textPrimary,
    surfaceVariant = DarkConsoleColors.surfaceElevated,
    onSurfaceVariant = DarkConsoleColors.textSecondary,
    outline = DarkConsoleColors.borderStrong,
    outlineVariant = DarkConsoleColors.border,
)

private val ConsoleTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.2.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.4.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 12.sp,
        letterSpacing = 0.7.sp,
    ),
)

val ConsoleShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(10.dp),
    extraLarge = RoundedCornerShape(12.dp),
)

object EdgeVisionThemeTokens {
    val colors: EdgeVisionColors
        @Composable get() = LocalEdgeVisionColors.current

    val spacing: EdgeVisionSpacing
        @Composable get() = LocalEdgeVisionSpacing.current

    val mono: EdgeVisionMonoTypography
        @Composable get() = LocalEdgeVisionMono.current
}

@Composable
fun EdgeVisionTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalEdgeVisionColors provides DarkConsoleColors,
        LocalEdgeVisionSpacing provides EdgeVisionSpacing(),
        LocalEdgeVisionMono provides EdgeVisionMonoTypography(),
    ) {
        MaterialTheme(
            colorScheme = MaterialDarkColorScheme,
            typography = ConsoleTypography,
            shapes = ConsoleShapes,
            content = content,
        )
    }
}
