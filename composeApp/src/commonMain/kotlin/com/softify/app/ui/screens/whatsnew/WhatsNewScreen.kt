package com.softify.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class WhatsNewFeature(
    val icon: SoftifyIcon,
    val accent: Color,
    val title: String,
    val description: String,
)

private val WhatsNewFeatures = listOf(
    WhatsNewFeature(
        icon = SoftifyIcon.Equalizer,
        accent = Color(0xFF818CF8),
        title = "Audio Lab",
        description = "10-band Parametric EQ, Spatial 3D, 8D Audio, Reverb, and AutoEQ profiles powered by the Rust DSP engine.",
    ),
    WhatsNewFeature(
        icon = SoftifyIcon.Heart,
        accent = Color(0xFFA78BFA),
        title = "Moods, Genres & Taste Engine",
        description = "Explore live mood and genre shelves paired with an adaptive taste engine that learns your listening flow.",
    ),
    WhatsNewFeature(
        icon = SoftifyIcon.Lyrics,
        accent = Color(0xFF60A5FA),
        title = "Apple Music Live Lyrics",
        description = "Time-synced lyrics with line-by-line focus, smooth auto-scroll, and instant tap-to-seek.",
    ),
    WhatsNewFeature(
        icon = SoftifyIcon.Library,
        accent = Color(0xFF34D399),
        title = "Importers, Playlists & Offline Cache",
        description = "Bring playlists from Spotify, Apple Music, or YouTube and keep your favorites ready offline.",
    ),
)

@Composable
fun WhatsNewScreen(
    version: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = Color(0xFF0B0B10)
    val cardBg = Color(0xFF151620)
    val cardBorder = Color(0xFF262838)
    val textPrimary = Color(0xFFF4F5FA)
    val textSecondary = Color(0xFF9CA0B5)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0x555B4BFF),
                            Color(0x2A7C3AED),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.08f),
                        radius = size.maxDimension * 0.65f,
                    ),
                )
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(12.dp))

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0x246366F1),
                border = BorderStroke(1.dp, Color(0x55818CF8)),
            ) {
                Text(
                    text = "v$version • WHAT'S NEW",
                    color = Color(0xFFC7D2FE),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }

            Spacer(Modifier.height(18.dp))

            Text(
                text = "A whole new Softify",
                color = textPrimary,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.6).sp,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = "Rebuilt from the ground up for lossless sound, effortless discovery, and speed.",
                color = textSecondary,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(26.dp))

            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                WhatsNewFeatures.forEach { feature ->
                    WhatsNewFeatureCard(
                        feature = feature,
                        cardBg = cardBg,
                        cardBorder = cardBorder,
                        textPrimary = textPrimary,
                        textSecondary = textSecondary,
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0x18818CF8),
                border = BorderStroke(1.dp, Color(0x336366F1)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Fresh start in v$version: previous library, history, and cache data were cleared once to migrate cleanly to the new engine.",
                    color = Color(0xFFB4B9D4),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                )
            }

            Spacer(Modifier.weight(1f, fill = true))
            Spacer(Modifier.height(24.dp))

            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = Color(0xFF0B0B10),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Text(
                    text = "Start Listening",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun WhatsNewFeatureCard(
    feature: WhatsNewFeature,
    cardBg: Color,
    cardBorder: Color,
    textPrimary: Color,
    textSecondary: Color,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = cardBg,
        border = BorderStroke(1.dp, cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(feature.accent.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                FlaticonIcon(
                    icon = feature.icon,
                    contentDescription = null,
                    size = 20.dp,
                    tint = feature.accent,
                )
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = feature.title,
                    color = textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = feature.description,
                    color = textSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
            }
        }
    }
}
