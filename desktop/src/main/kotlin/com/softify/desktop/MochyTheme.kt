package com.softify.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Exact Mochy-Music dark palette from app/ui/theme/Theme.kt */
val MochyColorScheme = darkColorScheme(
    primary = Color(0xFFE0E0E0),
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF333333),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFFB0B0B0),
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF2C2C2C),
    onSecondaryContainer = Color.White,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1A1A1A),
    onSurfaceVariant = Color(0xFFB8B8C2),
    surfaceTint = Color.Black,
)

val MochyGlass = Color(0xFF141418)
val MochyGlassBorder = Color(0x28FFFFFF)
val MochyCard = Color(0xFF1A1A1A)
val MochyDivider = Color(0x18FFFFFF)
val MochyMuted = Color(0xFF8E8E8E)

val MochyShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

val MochyTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 30.sp,
        letterSpacing = (-0.5).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
    ),
)

@Composable
fun SoftifyMochyTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MochyColorScheme,
        shapes = MochyShapes,
        typography = MochyTypography,
        content = content,
    )
}

/** Softify's 13-bar soundwave logo rendered natively in Compose Canvas. */
@Composable
fun SoftifySoundwaveMark(
    modifier: Modifier = Modifier,
    color: Color = Color.White,
) {
    Canvas(modifier = modifier) {
        val barRatios = floatArrayOf(
            0.22f, 0.36f, 0.56f, 0.30f, 0.72f, 0.90f, 0.50f,
            0.96f, 0.66f, 0.80f, 0.42f, 0.54f, 0.24f,
        )
        val count = barRatios.size
        val step = size.width / count
        val barWidth = step * 0.56f
        val radius = CornerRadius(barWidth / 2f, barWidth / 2f)
        barRatios.forEachIndexed { index, ratio ->
            val barH = (size.height * ratio).coerceAtLeast(barWidth)
            val x = index * step + (step - barWidth) / 2f
            val y = (size.height - barH) / 2f
            drawRoundRect(
                color = color,
                topLeft = Offset(x, y),
                size = Size(barWidth, barH),
                cornerRadius = radius,
            )
        }
    }
}
