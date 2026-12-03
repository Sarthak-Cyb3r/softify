package com.softify.app.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 8dp Material Design 3 spacing scale tokens.
 */
object MdSpacing {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 16.dp
    val md = 24.dp
    val lg = 32.dp
    val xl = 48.dp
}

private val SoftifyDarkColorScheme = darkColorScheme(
    primary = Color(0xFF8F9EFF),
    onPrimary = Color(0xFF0F1336),
    primaryContainer = Color(0xFF262B5C),
    onPrimaryContainer = Color(0xFFE0E3FF),
    secondary = Color(0xFFA0A0B0),
    onSecondary = Color(0xFF1D1D26),
    secondaryContainer = Color(0xFF272731),
    onSecondaryContainer = Color(0xFFE2E2EC),
    tertiary = Color(0xFFE08C9D),
    onTertiary = Color(0xFF3B0E18),
    tertiaryContainer = Color(0xFF53222D),
    onTertiaryContainer = Color(0xFFFFD9E0),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0C0C0F),
    onBackground = Color(0xFFF1F1F5),
    surface = Color(0xFF0C0C0F),
    onSurface = Color(0xFFF1F1F5),
    surfaceVariant = Color(0xFF2C2C36),
    onSurfaceVariant = Color(0xFFA4A4B3),
    surfaceContainerLowest = Color(0xFF08080A),
    surfaceContainerLow = Color(0xFF131318),
    surfaceContainer = Color(0xFF18181E),
    surfaceContainerHigh = Color(0xFF212128),
    surfaceContainerHighest = Color(0xFF2B2B34),
    surfaceTint = Color.Transparent,
    outline = Color(0xFF585866),
    outlineVariant = Color(0xFF2A2A34),
)

private val SoftifyLightColorScheme = lightColorScheme(
    primary = Color(0xFF4653D6),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0E3FF),
    onPrimaryContainer = Color(0xFF0D1458),
    secondary = Color(0xFF5A5B6B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE4E4EE),
    onSecondaryContainer = Color(0xFF181822),
    tertiary = Color(0xFFB33D58),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFD9E0),
    onTertiaryContainer = Color(0xFF3E0014),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFAFAFC),
    onBackground = Color(0xFF131318),
    surface = Color(0xFFFAFAFC),
    onSurface = Color(0xFF131318),
    surfaceVariant = Color(0xFFE6E6EE),
    onSurfaceVariant = Color(0xFF525260),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3F3F7),
    surfaceContainer = Color(0xFFECECF2),
    surfaceContainerHigh = Color(0xFFE4E4EC),
    surfaceContainerHighest = Color(0xFFDDDDE6),
    surfaceTint = Color.Transparent,
    outline = Color(0xFF747482),
    outlineVariant = Color(0xFFD2D2DC),
)

private val SoftifyShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val SoftifyTypography = Typography(
    displaySmall = TextStyle(fontSize = 36.sp, lineHeight = 44.sp, fontWeight = FontWeight.SemiBold),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.15.sp),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
)

@Composable
expect fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme?

@Composable
fun SoftifyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dynamicScheme = if (dynamicColor) platformDynamicColorScheme(darkTheme) else null
    val colorScheme = dynamicScheme ?: if (darkTheme) SoftifyDarkColorScheme else SoftifyLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = SoftifyTypography,
        shapes = SoftifyShapes,
        content = content,
    )
}
