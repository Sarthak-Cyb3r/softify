package com.softify.feature.player

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.softify.core.design.SoftifyTokens
import com.softify.core.model.SyncedLyrics

@Composable
fun LyricsCanvas(
    lyrics: SyncedLyrics?,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = SoftifyTokens.current
    if (lyrics == null || lyrics.lines.isEmpty()) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = lyrics?.plainLyrics?.take(300) ?: "No lyrics available",
                color = tokens.textSecondary,
                fontSize = 15.sp,
            )
        }
        return
    }

    val activeIdx = lyrics.lines.indexOfLast { it.timestampMs <= positionMs + 150L }.coerceAtLeast(0)
    val listState = rememberLazyListState()
    LaunchedEffect(activeIdx) {
        listState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0))
    }

    // Detect instrumental gap before first lyric or long (> 8s) gap between active and next line
    val nextLineTs = lyrics.lines.getOrNull(activeIdx + 1)?.timestampMs
    val curLineTs = lyrics.lines[activeIdx].timestampMs
    val inInstrumentalGap = positionMs < lyrics.lines.first().timestampMs - 1500L ||
        (nextLineTs != null && nextLineTs - curLineTs > 8_000L && positionMs - curLineTs > 5_000L)

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (inInstrumentalGap && positionMs < lyrics.lines.first().timestampMs) {
            item(key = "intro_dots") { InstrumentalDots() }
        }
        itemsIndexed(lyrics.lines) { idx, line ->
            val isActive = idx == activeIdx
            Text(
                text = line.text,
                color = if (isActive) Color.White else tokens.textSecondary.copy(alpha = 0.55f),
                fontSize = if (isActive) 24.sp else 19.sp,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSeek(line.timestampMs) }
                    .padding(vertical = 2.dp),
            )
            if (isActive && inInstrumentalGap && positionMs >= lyrics.lines.first().timestampMs) {
                InstrumentalDots()
            }
        }
    }
}

@Composable
private fun InstrumentalDots() {
    val transition = rememberInfiniteTransition()
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(vertical = 6.dp),
    ) {
        repeat(3) { idx ->
            val alpha by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(650, delayMillis = idx * 180),
                    repeatMode = RepeatMode.Reverse,
                ),
            )
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .alpha(alpha)
                    .clip(CircleShape)
                    .background(Color.White),
            )
        }
    }
}
