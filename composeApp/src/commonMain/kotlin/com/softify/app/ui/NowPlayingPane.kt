package com.softify.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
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
    val progress = if (track.durationMs > 0L) {
        (state.queue.positionMs.toFloat() / track.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Surface(
        onClick = onOpenFullPlayer,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        tonalElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = MdSpacing.xs, vertical = MdSpacing.xxs),
    ) {
        Column {
            if (state.isResolvingStream) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
                modifier = Modifier.padding(horizontal = MdSpacing.sm, vertical = MdSpacing.xs),
            ) {
                TrackArtwork(
                    coverUrl = track.coverUrl,
                    title = track.title,
                    size = 44.dp,
                    shape = MaterialTheme.shapes.small,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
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
}

@Composable
fun FullScreenPlayerScreen(
    state: SoftifyUiState,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleLike: (String) -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.queue.currentTrack
    var panelTab by remember { mutableIntStateOf(0) } // 0 = Lyrics, 1 = Up Next Queue

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f),
                            MaterialTheme.colorScheme.surfaceContainerLowest,
                            MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ),
                )
                .statusBarsPadding()
                .padding(horizontal = MdSpacing.md, vertical = MdSpacing.sm),
        ) {
            if (track == null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Text("No active track", style = MaterialTheme.typography.titleLarge)
                    Spacer(modifier = Modifier.height(MdSpacing.sm))
                    FilledTonalButton(onClick = onDismiss) {
                        Text("Back to Browse")
                    }
                }
                return@Box
            }

            Column(modifier = Modifier.fillMaxSize()) {
                // Full-screen player top bar
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("▼  Minimize")
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
                    ) {
                        AssistChip(
                            onClick = onOpenSettings,
                            label = {
                                Text("DSP • ${state.qualityPreset.name.lowercase().replaceFirstChar { it.uppercase() }}")
                            },
                        )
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
                }

                Spacer(modifier = Modifier.height(MdSpacing.sm))

                BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    val isWide = maxWidth >= 820.dp
                    if (isWide) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(MdSpacing.lg),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            PlayerControlsColumn(
                                state = state,
                                artworkSize = 280.dp,
                                onTogglePlayPause = onTogglePlayPause,
                                onNext = onNext,
                                onPrev = onPrev,
                                onSeek = onSeek,
                                onToggleShuffle = onToggleShuffle,
                                onCycleRepeat = onCycleRepeat,
                                modifier = Modifier
                                    .weight(1f)
                                    .widthIn(max = 460.dp),
                            )

                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            ) {
                                PlayerSecondaryPanel(
                                    state = state,
                                    selectedTab = panelTab,
                                    onSelectTab = { panelTab = it },
                                    onPlayQueueIndex = onPlayQueueIndex,
                                    modifier = Modifier.padding(MdSpacing.md),
                                )
                            }
                        }
                    } else {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(MdSpacing.sm),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            PlayerControlsColumn(
                                state = state,
                                artworkSize = 220.dp,
                                onTogglePlayPause = onTogglePlayPause,
                                onNext = onNext,
                                onPrev = onPrev,
                                onSeek = onSeek,
                                onToggleShuffle = onToggleShuffle,
                                onCycleRepeat = onCycleRepeat,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                            ) {
                                PlayerSecondaryPanel(
                                    state = state,
                                    selectedTab = panelTab,
                                    onSelectTab = { panelTab = it },
                                    onPlayQueueIndex = onPlayQueueIndex,
                                    modifier = Modifier.padding(MdSpacing.sm),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerControlsColumn(
    state: SoftifyUiState,
    artworkSize: androidx.compose.ui.unit.Dp,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.queue.currentTrack ?: return
    val totalMs = track.durationMs.coerceAtLeast(1L)
    var isScrubbing by remember(track.id) { mutableStateOf(false) }
    var scrubMs by remember(track.id) { mutableStateOf(0f) }
    val displayPos = if (isScrubbing) scrubMs else state.queue.positionMs.coerceIn(0L, totalMs).toFloat()

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MdSpacing.sm),
        modifier = modifier,
    ) {
        TrackArtwork(
            coverUrl = track.coverUrl,
            title = track.title,
            size = artworkSize,
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            fallbackIconSize = 84.dp,
        )

        Spacer(modifier = Modifier.height(MdSpacing.xxs))

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOfNotNull(track.artist, track.album).joinToString(" • "),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            Slider(
                value = displayPos.coerceIn(0f, totalMs.toFloat()),
                onValueChange = {
                    isScrubbing = true
                    scrubMs = it
                },
                onValueChangeFinished = {
                    isScrubbing = false
                    onSeek(scrubMs.toLong())
                },
                valueRange = 0f..totalMs.toFloat(),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = formatDurationMs(displayPos.toLong()),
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
                    size = 22.dp,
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
                    size = 26.dp,
                )
            }
            FilledIconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier.size(64.dp),
            ) {
                FlaticonIcon(
                    icon = if (state.isPlaying) SoftifyIcon.Pause else SoftifyIcon.Play,
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    size = 28.dp,
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
            IconButton(onClick = onNext) {
                FlaticonIcon(
                    icon = SoftifyIcon.Next,
                    contentDescription = "Next",
                    size = 26.dp,
                )
            }
            IconButton(onClick = onCycleRepeat) {
                FlaticonIcon(
                    icon = SoftifyIcon.Repeat,
                    contentDescription = "Repeat: ${state.repeatMode.name}",
                    size = 22.dp,
                    tint = if (state.repeatMode != RepeatMode.OFF) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun PlayerSecondaryPanel(
    state: SoftifyUiState,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = listOf("Lyrics", "Up Next (${state.queue.tracks.size})")

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(MdSpacing.sm),
    ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            tabs.forEachIndexed { idx, label ->
                SegmentedButton(
                    selected = selectedTab == idx,
                    onClick = { onSelectTab(idx) },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = tabs.size),
                    label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }

        if (selectedTab == 0) {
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
                contentPadding = PaddingValues(bottom = MdSpacing.md),
                modifier = Modifier.weight(1f),
            ) {
                val lines = state.activeLyrics?.lines.orEmpty()
                items(lines) { line ->
                    val isActive = state.queue.positionMs >= line.timestampMs
                    Text(
                        text = line.text,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        } else {
            Text(
                text = "Recommended Radio Queue",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyColumn(
                contentPadding = PaddingValues(bottom = MdSpacing.md),
                modifier = Modifier.weight(1f),
            ) {
                itemsIndexed(state.queue.tracks, key = { idx, t -> "${t.id}_$idx" }) { idx, item ->
                    val isCurrent = idx == state.queue.currentIndex
                    ListItem(
                        headlineContent = {
                            Text(
                                text = item.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        },
                        supportingContent = {
                            Text(
                                text = item.artist,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingContent = {
                            TrackArtwork(
                                coverUrl = item.coverUrl,
                                title = item.title,
                                size = 40.dp,
                                shape = MaterialTheme.shapes.small,
                            )
                        },
                        trailingContent = {
                            Text(
                                text = if (isCurrent) "Playing" else formatDurationMs(item.durationMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        },
                        modifier = Modifier.clickable { onPlayQueueIndex(idx) },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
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
    onPlayQueueIndex: (Int) -> Unit,
    onOpenFullPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.queue.currentTrack
    var panelTab by remember { mutableIntStateOf(0) }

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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Now Playing",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onOpenFullPlayer) {
                    Text("Full Screen ↗")
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
                modifier = Modifier.fillMaxWidth(),
            ) {
                TrackArtwork(
                    coverUrl = track.coverUrl,
                    title = track.title,
                    size = 76.dp,
                    shape = MaterialTheme.shapes.medium,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                    fallbackIconSize = 36.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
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
                IconButton(onClick = { onToggleLike(track.id) }) {
                    FlaticonIcon(
                        icon = SoftifyIcon.Heart,
                        contentDescription = "Favorite",
                        size = 20.dp,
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
                        size = 18.dp,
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
                        size = 20.dp,
                    )
                }
                FilledIconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(48.dp),
                ) {
                    FlaticonIcon(
                        icon = if (state.isPlaying) SoftifyIcon.Pause else SoftifyIcon.Play,
                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                        size = 22.dp,
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
                IconButton(onClick = onNext) {
                    FlaticonIcon(
                        icon = SoftifyIcon.Next,
                        contentDescription = "Next",
                        size = 20.dp,
                    )
                }
                IconButton(onClick = onCycleRepeat) {
                    FlaticonIcon(
                        icon = SoftifyIcon.Repeat,
                        contentDescription = "Repeat: ${state.repeatMode.name}",
                        size = 18.dp,
                        tint = if (state.repeatMode != RepeatMode.OFF) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            PlayerSecondaryPanel(
                state = state,
                selectedTab = panelTab,
                onSelectTab = { panelTab = it },
                onPlayQueueIndex = onPlayQueueIndex,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
