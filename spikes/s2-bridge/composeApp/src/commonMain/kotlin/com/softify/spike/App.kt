package com.softify.spike

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.StateFlow

interface SpikeBridge {
    val lastEvent: StateFlow<String>
    fun ping(input: String): String
    fun startTicker()
}

@Composable
fun App(bridge: SpikeBridge) {
    var pingResult by remember { mutableStateOf("Not pinged yet") }
    var lastEvent by remember { mutableStateOf("Waiting...") }
    var fps by remember { mutableStateOf(0) }
    var jankFrames by remember { mutableStateOf(0) }

    LaunchedEffect(bridge) {
        bridge.lastEvent.collect { lastEvent = it }
    }

    // S5 frame-time & FPS meter
    LaunchedEffect(Unit) {
        var frames = 0
        var lastNs = 0L
        var windowStart = 0L
        while (true) {
            withFrameNanos { now ->
                if (windowStart == 0L) {
                    windowStart = now
                    lastNs = now
                } else {
                    val dtMs = (now - lastNs) / 1_000_000.0
                    if (dtMs > 20.0) jankFrames++
                    lastNs = now
                    frames++
                    if (now - windowStart >= 1_000_000_000L) {
                        fps = frames
                        frames = 0
                        windowStart = now
                    }
                }
            }
        }
    }

    val infiniteTransition = rememberInfiniteTransition()
    val shineProgress by infiniteTransition.animateFloat(
        initialValue = -0.3f,
        targetValue = 1.3f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )

    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0B0D12)) {
            Box(modifier = Modifier.fillMaxSize()) {
                // S5 Blurred album-art backdrop
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .blur(48.dp)
                ) {
                    drawCircle(
                        color = Color(0xFF1DB954).copy(alpha = 0.35f),
                        radius = size.minDimension * 0.65f,
                        center = Offset(size.width * 0.25f, size.height * 0.4f)
                    )
                    drawCircle(
                        color = Color(0xFF6C5CE7).copy(alpha = 0.35f),
                        radius = size.minDimension * 0.7f,
                        center = Offset(size.width * 0.75f, size.height * 0.6f)
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    // Header: S2 UniFFI + S5 FPS Diagnostics
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "Softify Phase 0 Spike",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                "FPS: $fps | Jank(>20ms): $jankFrames",
                                fontSize = 12.sp,
                                color = Color(0xFF1DB954)
                            )
                        }
                        Button(onClick = {
                            pingResult = bridge.ping("compose")
                            bridge.startTicker()
                        }) {
                            Text("Test Rust FFI")
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("Ping: $pingResult | Event: $lastEvent", fontSize = 12.sp, color = Color(0xFFB3B8C4))

                    Spacer(Modifier.height(12.dp))
                    // S5 Animated lyric line with shine highlight
                    val shineBrush = Brush.linearGradient(
                        colors = listOf(Color(0xFF8892A0), Color.White, Color(0xFF8892A0)),
                        start = Offset(shineProgress * 600f - 120f, 0f),
                        end = Offset(shineProgress * 600f + 120f, 0f)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .padding(14.dp)
                    ) {
                        Text(
                            text = "Sample synced lyric line with shine sweep...",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.bodyLarge.copy(brush = shineBrush)
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Text("500-Tile Artwork Stress Grid", fontSize = 13.sp, color = Color(0xFFB3B8C4))
                    Spacer(Modifier.height(8.dp))

                    // S5 500-tile artwork grid
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 96.dp),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(500, key = { it }) { idx ->
                            val hue = (idx * 37) % 360
                            val c1 = Color.hsl(hue.toFloat(), 0.65f, 0.42f)
                            val c2 = Color.hsl(((hue + 60) % 360).toFloat(), 0.70f, 0.25f)
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Brush.linearGradient(listOf(c1, c2)))
                                    .padding(8.dp),
                                contentAlignment = Alignment.BottomStart
                            ) {
                                Text("#${idx + 1}", fontSize = 11.sp, color = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
}
