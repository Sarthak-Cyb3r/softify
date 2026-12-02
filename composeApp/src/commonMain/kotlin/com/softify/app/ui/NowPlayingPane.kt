package com.softify.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.softify.app.theme.MdSpacing
import com.softify.shared.domain.RepeatMode
import com.softify.shared.state.SoftifyUiState

@Composable
fun MiniPlayerBar(
    state: SoftifyUiState,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onOpenFullPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.queue.currentTrack ?: return
    Surface(
        onClick = onOpenFullPlayer,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        tonalElevation = 3.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = MdSpacing.xs, vertical = MdSpacing.xxs),
    ) {
        if (state.isResolvingStream) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
            modifier = Modifier.padding(horizontal = MdSpacing.sm, vertical = MdSpacing.xs),
        ) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    FlaticonIcon(
                        icon = SoftifyIcon.Music,
                        contentDescription = track.title,
                        size = 20.dp,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FilledTonalIconButton(onClick = onTogglePlayPause) {
                FlaticonIcon(
                    icon = if (state.isPlaying) SoftifyIcon.Pause else SoftifyIcon.Play,
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    size = 18.dp,
                )
            }
            IconButton(onClick = onNext) {
                FlaticonIcon(
                    icon = SoftifyIcon.Next,
                    contentDescription = "Next Track",
                    size = 18.dp,
                )
            }
        }
    }
}

@Composable
fun NowPlayingPane(
    state: SoftifyUiState,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleLike: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.queue.currentTrack
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxSize(),
    ) {
        if (track == null) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Text(
                    text = "Select a track to play",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Surface
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(MdSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(MdSpacing.sm),
        ) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    FlaticonIcon(
                        icon = SoftifyIcon.Music,
                        contentDescription = track.title,
                        size = 64.dp,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { onToggleLike(track.id) }) {
                    FlaticonIcon(
                        icon = SoftifyIcon.Heart,
                        contentDescription = "Favorite",
                        size = 22.dp,
                        tint = if (track.isLiked) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            val total = track.durationMs.coerceAtLeast(1L).toFloat()
            val pos = state.queue.positionMs.coerceIn(0L, track.durationMs.coerceAtLeast(1L)).toFloat()
            Column {
                Slider(
                    value = pos,
                    onValueChange = { onSeek(it.toLong()) },
                    valueRange = 0f..total,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = formatDurationMs(state.queue.positionMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = formatDurationMs(track.durationMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth(),
            ) {
                IconButton(onClick = onToggleShuffle) {
                    FlaticonIcon(
                        icon = SoftifyIcon.Shuffle,
                        contentDescription = "Shuffle",
                        size = 20.dp,
                        tint = if (state.shuffleEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                IconButton(onClick = onPrev) {
                    FlaticonIcon(
                        icon = SoftifyIcon.Prev,
                        contentDescription = "Previous",
                        size = 22.dp,
                    )
                }
                FilledIconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(56.dp),
                ) {
                    FlaticonIcon(
                        icon = if (state.isPlaying) SoftifyIcon.Pause else SoftifyIcon.Play,
                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                        size = 24.dp,
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
                IconButton(onClick = onNext) {
                    FlaticonIcon(
                        icon = SoftifyIcon.Next,
                        contentDescription = "Next",
                        size = 22.dp,
                    )
                }
                IconButton(onClick = onCycleRepeat) {
                    FlaticonIcon(
                        icon = SoftifyIcon.Repeat,
                        contentDescription = "Repeat: ${state.repeatMode.name}",
                        size = 20.dp,
                        tint = if (state.repeatMode != RepeatMode.OFF) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
            ) {
                FlaticonIcon(
                    icon = SoftifyIcon.Lyrics,
                    contentDescription = "Lyrics",
                    size = 18.dp,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Synced Lyrics (${state.activeLyrics?.providerName ?: "Ready"})",
                    style = MaterialTheme.typography.titleSmall,
                )
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(MdSpacing.xs),
                modifier = Modifier.weight(1f),
            ) {
                val lines = state.activeLyrics?.lines.orEmpty()
                items(lines) { line ->
                    val isActive = state.queue.positionMs >= line.timestampMs
                    Text(
                        text = line.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (isActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}
