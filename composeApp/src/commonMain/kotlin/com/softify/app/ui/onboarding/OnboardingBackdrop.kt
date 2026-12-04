package com.softify.app.ui.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

internal object OnbColors {
    val WelcomePage = Color(0xFF141418)
    val Page = Color(0xFF0E0E12)
    val Card = Color(0xFF1A1B22)
    val CardBorder = Color(0xFF2B2D3A)
    val Subtitle = Color(0xFFD2D4DE)
    val Muted = Color(0xFF8E92A4)
    val Badge = Color(0xFFE6E8F0)
    val Dot = Color(0xFF282A36)
    val Outline = Color(0xFF2D3042)
    val Accent = Color(0xFF4F5BFF)
    val CurtainFill = Color(0xFFDCDDE6)
    val CurtainOutline = Color(0xFFB3B5C4)
}

internal const val CurtainSpan = 1.45f
internal const val CurtainTravel = 1f + CurtainSpan
private const val CurtainWord = "SOFTIFYSOFTIFYSOFTIFY"

private val WelcomeWordsList = listOf(
    "WELCOME",
    "BIENVENIDO",
    "NAMASTE",
    "BONJOUR",
    "SOFTIFY",
    "WILLKOMMEN",
    "BENVENUTO",
    "BEM-VINDO",
    "HOŞ GELDİN",
    "CHÀO MỪNG",
)

@Composable
internal fun WelcomeDots(spacing: Dp, modifier: Modifier = Modifier) {
    Spacer(
        modifier
            .fillMaxSize()
            .drawWithCache {
                val step = spacing.toPx()
                val dot = 1.6.dp.toPx()
                val width = size.width
                val height = size.height
                val points = buildList {
                    var y = step / 2f
                    while (y < height) {
                        var x = step / 2f
                        while (x < width) {
                            add(Offset(x, y))
                            x += step
                        }
                        y += step
                    }
                }
                onDrawBehind {
                    drawPoints(points, PointMode.Points, OnbColors.Dot, strokeWidth = dot, cap = StrokeCap.Round)
                }
            },
    )
}

@Composable
internal fun WelcomeWords(
    seconds: FloatState,
    fontSize: Dp,
    firstRowTop: Dp,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val resolver = LocalFontFamilyResolver.current
    val layouts by produceState<List<TextLayoutResult>?>(null, fontSize, density) {
        value = withContext(Dispatchers.Default) {
            val measurer = TextMeasurer(resolver, density, LayoutDirection.Ltr, 0)
            val style = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Bold,
                fontSize = with(density) { fontSize.toSp() },
                letterSpacing = (-0.02).em,
            )
            WelcomeWordsList.map {
                measurer.measure(it, style, TextOverflow.Clip, softWrap = false, maxLines = 1)
            }
        }
    }
    val fade = remember { Animatable(0f) }
    LaunchedEffect(layouts != null) {
        if (layouts != null) fade.animateTo(1f, tween(700))
    }

    Spacer(
        modifier
            .fillMaxSize()
            .graphicsLayer { alpha = fade.value }
            .drawWithCache {
                val list = layouts
                val font = fontSize.toPx()
                val gap = font * 0.45f
                val pitch = font * 0.92f
                val top = firstRowTop.toPx()
                val outline = Stroke(width = 1.dp.toPx())
                val rows = if (list == null) 0 else ceil((size.height - top) / pitch).toInt().coerceAtLeast(1)
                val order = Array(rows) { row -> IntArray(WelcomeWordsList.size) { (it + row * 7) % WelcomeWordsList.size } }
                val starts = Array(rows) { FloatArray(WelcomeWordsList.size) }
                var length = 0f
                if (list != null) {
                    for (row in 0 until rows) {
                        var x = 0f
                        for (i in order[row].indices) {
                            starts[row][i] = x
                            x += list[order[row][i]].size.width + gap
                        }
                        length = x
                    }
                }
                val speed = font * 0.18f
                onDrawBehind {
                    val t = seconds.floatValue
                    if (list == null || length <= 0f) return@onDrawBehind
                    for (row in 0 until rows) {
                        val direction = if (row % 2 == 0) 1f else -1f
                        val shift = ((t * speed * direction + row * length * 0.37f) % length + length) % length
                        val y = top + row * pitch
                        for (i in order[row].indices) {
                            val layout = list[order[row][i]]
                            val w = layout.size.width
                            val home = starts[row][i] - shift
                            for (loop in -1..1) {
                                val x = home + loop * length
                                if (x > size.width || x + w < 0f) continue
                                drawText(layout, color = OnbColors.Outline, topLeft = Offset(x, y), drawStyle = outline)
                            }
                        }
                    }
                }
            },
    )
}

@Composable
internal fun WipeCurtain(progress: () -> Float, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val resolver = LocalFontFamilyResolver.current
    val measurer = remember(density, resolver) { TextMeasurer(resolver, density, LayoutDirection.Ltr, 0) }
    Spacer(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val style = TextStyle(
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Bold,
                    fontSize = (size.width * 0.38f).toSp(),
                    letterSpacing = (-0.03).em,
                )
                val word = measurer.measure(CurtainWord, style, softWrap = false)
                val outline = Stroke(width = 1.6.dp.toPx())
                onDrawBehind {
                    val p = progress()
                    if (p <= 0f || p >= CurtainTravel) return@onDrawBehind
                    val right = size.width * p
                    val left = right - size.width * CurtainSpan
                    clipRect(left = left.coerceAtLeast(0f), right = right.coerceAtMost(size.width)) {
                        drawRect(OnbColors.CurtainFill)
                        val drift = p / CurtainTravel * size.height * 0.12f
                        val edge = right - word.size.height - size.width * 0.06f
                        translate(left = edge, top = size.height + word.size.width * 0.04f - drift) {
                            rotate(degrees = -90f, pivot = Offset.Zero) {
                                drawText(word, color = OnbColors.CurtainOutline, drawStyle = outline)
                            }
                        }
                    }
                }
            },
    )
}

/**
 * Floating 3D-tilted Softify Now-Playing glass card, spinning vinyl disc,
 * harmonic spectrum bars, and orbital feature pills shown on the Welcome screen.
 */
@Composable
internal fun SoftifyHeroShowcase(
    seconds: FloatState,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val t = seconds.floatValue
        val cx = size.width * 0.52f
        val cy = size.height * 0.50f + sin(t * 1.3f) * 7.dp.toPx()
        val pulse = 0.88f + 0.12f * sin(t * 1.8f)

        // Dual-layer pulsing ambient aura
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    OnbColors.Accent.copy(alpha = 0.34f * pulse),
                    Color(0xFF8B5CF6).copy(alpha = 0.16f * pulse),
                    Color.Transparent,
                ),
                center = Offset(cx, cy),
                radius = size.minDimension * 0.54f,
            ),
            radius = size.minDimension * 0.54f,
            center = Offset(cx, cy),
        )

        // Two staggered harmonic ripple rings
        for (phase in listOf(0f, 0.5f)) {
            val ripple = ((t * 0.36f) + phase) % 1f
            drawCircle(
                color = Color(0xFFA5B4FC).copy(alpha = (1f - ripple) * 0.18f),
                radius = size.minDimension * (0.26f + 0.30f * ripple),
                center = Offset(cx, cy),
                style = Stroke(width = 1.6.dp.toPx()),
            )
        }

        val tilt = -6f + cos(t * 0.9f) * 2.2f
        val cardW = size.minDimension * 0.58f
        val cardH = cardW * 1.38f
        val topLeft = Offset(cx - cardW / 2f, cy - cardH / 2f)

        rotate(degrees = tilt, pivot = Offset(cx, cy)) {
            // Glassmorphic card body
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xF5212430), Color(0xFA12131B)),
                    start = topLeft,
                    end = Offset(topLeft.x + cardW, topLeft.y + cardH),
                ),
                topLeft = topLeft,
                size = Size(cardW, cardH),
                cornerRadius = CornerRadius(24.dp.toPx()),
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.20f),
                topLeft = topLeft,
                size = Size(cardW, cardH),
                cornerRadius = CornerRadius(24.dp.toPx()),
                style = Stroke(width = 1.4.dp.toPx()),
            )

            // Spinning vinyl / album disc in upper half
            val discRadius = cardW * 0.27f
            val discCenter = Offset(cx, topLeft.y + cardH * 0.34f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF2B2F45), Color(0xFF13141D), Color(0xFF0A0A0F)),
                    center = discCenter,
                    radius = discRadius,
                ),
                radius = discRadius,
                center = discCenter,
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.16f),
                radius = discRadius,
                center = discCenter,
                style = Stroke(width = 1.2.dp.toPx()),
            )
            for (ringFrac in listOf(0.78f, 0.62f, 0.46f)) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.08f),
                    radius = discRadius * ringFrac,
                    center = discCenter,
                    style = Stroke(width = 0.9.dp.toPx()),
                )
            }
            // Rotating specular sheen on vinyl
            rotate(degrees = t * 32f, pivot = discCenter) {
                drawArc(
                    color = Color.White.copy(alpha = 0.22f),
                    startAngle = -35f,
                    sweepAngle = 55f,
                    useCenter = false,
                    topLeft = Offset(discCenter.x - discRadius * 0.82f, discCenter.y - discRadius * 0.82f),
                    size = Size(discRadius * 1.64f, discRadius * 1.64f),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                )
            }
            // Indigo/violet center label + spindle
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(OnbColors.Accent, Color(0xFF9B6BFF)),
                    start = Offset(discCenter.x - discRadius * 0.34f, discCenter.y - discRadius * 0.34f),
                    end = Offset(discCenter.x + discRadius * 0.34f, discCenter.y + discRadius * 0.34f),
                ),
                radius = discRadius * 0.34f,
                center = discCenter,
            )
            drawCircle(
                color = Color(0xFF0E0E14),
                radius = discRadius * 0.09f,
                center = discCenter,
            )

            // 13-bar live harmonic spectrum
            val barCount = 13
            val barW = cardW * 0.028f
            val gap = cardW * 0.036f
            val totalBarsW = barCount * barW + (barCount - 1) * gap
            val startX = cx - totalBarsW / 2f
            val barsCenterY = topLeft.y + cardH * 0.75f
            for (i in 0 until barCount) {
                val amp = 0.28f + 0.72f * abs(sin(t * 3.1f + i * 0.55f))
                val barH = cardH * 0.14f * amp
                val isCenterAccent = i in 4..8
                drawRoundRect(
                    color = if (isCenterAccent) Color(0xFF5A68FF) else Color(0xFFEAEBF5),
                    topLeft = Offset(startX + i * (barW + gap), barsCenterY - barH / 2f),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(barW / 2f),
                )
            }

            // Animated mini progress bar
            val progY = topLeft.y + cardH * 0.90f
            val progW = cardW * 0.78f
            val progX = cx - progW / 2f
            val progFrac = 0.25f + 0.65f * (0.5f + 0.5f * sin(t * 0.55f))
            drawRoundRect(
                color = Color.White.copy(alpha = 0.12f),
                topLeft = Offset(progX, progY),
                size = Size(progW, 3.dp.toPx()),
                cornerRadius = CornerRadius(2.dp.toPx()),
            )
            drawRoundRect(
                color = OnbColors.Accent,
                topLeft = Offset(progX, progY),
                size = Size(progW * progFrac, 3.dp.toPx()),
                cornerRadius = CornerRadius(2.dp.toPx()),
            )
        }
    }
}
