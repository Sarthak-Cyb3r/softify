package com.softify.app

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Stitch "Softify — Design System" tokens + Hallmark Floor refinements:
 * - Off-black obsidian canvas (#0B0D12), never pure #000000
 * - Alabaster platinum primary (#F4F6FA) + cool slate surfaces (#131722 -> #1B202E)
 * - Strict radius lock: 16dp artwork/cards, 12dp tiles/inputs, full pill CTAs/badges
 * - Zero middle-dot meta strings, zero card-inside-card nesting, zero emojis
 */
object SoftifyTokens {
    val Surface = Color(0xFF0B0D12)
    val SurfaceContainer = Color(0xFF131722)
    val SurfaceContainerHigh = Color(0xFF1B202E)
    val Primary = Color(0xFFF4F6FA)
    val OnPrimary = Color(0xFF0B0D12)
    val PrimaryContainer = Color(0xFF1F2536)
    val OnPrimaryContainer = Color(0xFFE2E8F5)
    val OnSurface = Color(0xFFF4F6FA)
    val OnSurfaceVariant = Color(0xFF9BA3B4)
    val OnSurfaceMuted = Color(0xFF6E7687)
    val Outline = Color(0xFF262C3D)
    val OutlineVariant = Color(0xFF1D2230)
    val Error = Color(0xFFFF5449)

    val RadiusLg = 16.dp
    val RadiusMd = 12.dp
    val RadiusFull = 9999.dp
}

private val SoftifyDarkScheme = darkColorScheme(
    primary = SoftifyTokens.Primary,
    onPrimary = SoftifyTokens.OnPrimary,
    primaryContainer = SoftifyTokens.PrimaryContainer,
    onPrimaryContainer = SoftifyTokens.OnPrimaryContainer,
    background = SoftifyTokens.Surface,
    onBackground = SoftifyTokens.OnSurface,
    surface = SoftifyTokens.Surface,
    onSurface = SoftifyTokens.OnSurface,
    surfaceVariant = SoftifyTokens.SurfaceContainer,
    onSurfaceVariant = SoftifyTokens.OnSurfaceVariant,
    outline = SoftifyTokens.Outline,
    outlineVariant = SoftifyTokens.OutlineVariant,
    error = SoftifyTokens.Error,
    onError = SoftifyTokens.OnPrimary,
)

private val SoftifyShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(SoftifyTokens.RadiusMd),
    large = RoundedCornerShape(SoftifyTokens.RadiusLg),
    extraLarge = RoundedCornerShape(24.dp),
)

private val SoftifyTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.3).sp,
    ),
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
        letterSpacing = (-0.1).sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontFeatureSettings = "tnum",
    ),
)

@Composable
fun SoftifyTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SoftifyDarkScheme,
        shapes = SoftifyShapes,
        typography = SoftifyTypography,
        content = content,
    )
}
