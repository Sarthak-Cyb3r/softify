package com.softify.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.softify.app.theme.MdSpacing
import com.softify.shared.domain.AudioQualityPreset
import com.softify.shared.domain.LyricLine
import com.softify.shared.domain.RepeatMode
import com.softify.shared.state.SoftifyAppController
import com.softify.shared.state.SoftifyUiState
import kotlin.math.abs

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
    controller: SoftifyAppController? = null,
    modifier: Modifier = Modifier,
) {
    val track = state.queue.currentTrack
    var showFullLyrics by remember { mutableStateOf(false) }
    var showActionSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showLyricsToolsSheet by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }

    AnimatedContent(
        targetState = showFullLyrics && track != null,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "FullScreenPlayerMode",
        modifier = modifier.fillMaxSize(),
    ) { isLyricsMode ->
        if (isLyricsMode && track != null) {
            AppleMusicLyricsScreen(
                state = state,
                onExitLyrics = { showFullLyrics = false },
                onMinimize = onDismiss,
                onTogglePlayPause = onTogglePlayPause,
                onNext = onNext,
                onPrev = onPrev,
                onSeek = onSeek,
                onCycleRepeat = onCycleRepeat,
                onToggleLike = onToggleLike,
                onOpenSettings = onOpenSettings,
                onOpenQueue = { showFullLyrics = false },
            )
            return@AnimatedContent
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            modifier = Modifier.fillMaxSize(),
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
                            FilledTonalButton(
                                onClick = { showFullLyrics = true },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                FlaticonIcon(
                                    icon = SoftifyIcon.Lyrics,
                                    contentDescription = "Full-Screen Lyrics",
                                    size = 16.dp,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Lyrics", style = MaterialTheme.typography.labelLarge)
                            }
                            val codecBadge = state.activeStreamCodecLabel
                                ?: if (state.qualityPreset == com.softify.shared.domain.AudioQualityPreset.LOW) "96K" else "320K AAC"
                            val provBadge = state.activeStreamProvider ?: "JioSaavn"
                            AssistChip(
                                onClick = onOpenSettings,
                                label = {
                                    Text("$codecBadge · $provBadge", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                            )
                            IconButton(onClick = { showActionSheet = true }) {
                                Text(
                                    text = "•••",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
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
    if (showActionSheet && track != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showActionSheet = false },
            containerColor = Color(0xFF141416),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TrackArtwork(
                        coverUrl = track.coverUrl,
                        title = track.title,
                        size = 44.dp,
                        shape = RoundedCornerShape(10.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "by ${track.artist}",
                            color = Color(0xFF98989F),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = {
                                showActionSheet = false
                                controller?.startRadioFromTrack(track)
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Start radio", maxLines = 1) }
                        FilledTonalButton(
                            onClick = {
                                showActionSheet = false
                                controller?.downloadTrack(track)
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Download", maxLines = 1) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = {
                                showActionSheet = false
                                showLyricsToolsSheet = true
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Lyrics tools", maxLines = 1) }
                        FilledTonalButton(
                            onClick = {
                                showActionSheet = false
                                showShareSheet = true
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Share card", maxLines = 1) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = {
                                showActionSheet = false
                                showSleepTimerSheet = true
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            val tLabel = when {
                                state.sleepTimerAfterTrack -> "Timer: End"
                                state.sleepTimerRemainingSec != null -> "Timer: ${(state.sleepTimerRemainingSec!! / 60) + 1}m"
                                else -> "Sleep timer"
                            }
                            Text(tLabel, maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = {
                                showActionSheet = false
                                onOpenSettings()
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Audio Lab", maxLines = 1) }
                    }
                    FilledTonalButton(
                        onClick = {
                            onToggleLike(track.id)
                            showActionSheet = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (track.isLiked) "Remove from liked" else "Add to liked")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showActionSheet = false }) { Text("Close") }
            },
        )
    }

    if (showSleepTimerSheet) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showSleepTimerSheet = false },
            containerColor = Color(0xFF141416),
            title = { Text("Sleep timer", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15, 30, 45, 60).forEach { mins ->
                        FilledTonalButton(
                            onClick = {
                                controller?.startSleepTimer(mins)
                                showSleepTimerSheet = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("$mins minutes") }
                    }
                    FilledTonalButton(
                        onClick = {
                            controller?.setSleepTimerAfterTrack()
                            showSleepTimerSheet = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("End of current track") }
                    if (state.sleepTimerRemainingSec != null || state.sleepTimerAfterTrack) {
                        TextButton(
                            onClick = {
                                controller?.cancelSleepTimer()
                                showSleepTimerSheet = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Turn off timer", color = Color(0xFFFF6B6B)) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSleepTimerSheet = false }) { Text("Close") }
            },
        )
    }

    if (showLyricsToolsSheet) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showLyricsToolsSheet = false },
            containerColor = Color(0xFF141416),
            title = { Text("Lyrics offset & providers", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Offset: ${state.lyricsOffsetMs} ms",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Slider(
                        value = state.lyricsOffsetMs.toFloat(),
                        onValueChange = { controller?.setLyricsOffsetMs(it.toLong()) },
                        valueRange = -2000f..2000f,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = { controller?.setLyricsOffsetMs(state.lyricsOffsetMs - 250L) },
                            modifier = Modifier.weight(1f),
                        ) { Text("-250ms") }
                        FilledTonalButton(
                            onClick = { controller?.setLyricsOffsetMs(0L) },
                            modifier = Modifier.weight(1f),
                        ) { Text("Reset") }
                        FilledTonalButton(
                            onClick = { controller?.setLyricsOffsetMs(state.lyricsOffsetMs + 250L) },
                            modifier = Modifier.weight(1f),
                        ) { Text("+250ms") }
                    }
                    Text(
                        text = "Active providers: LrcLib · YouTube Music · NetEase",
                        color = Color(0xFF98989F),
                        fontSize = 12.sp,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLyricsToolsSheet = false }) { Text("Done") }
            },
        )
    }

    if (showShareSheet && track != null) {
        val clipboard = LocalClipboardManager.current
        var cardBg by remember { mutableStateOf(Color(0xFF1B4B91)) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showShareSheet = false },
            containerColor = Color(0xFF141416),
            title = { Text("Share music card", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        color = cardBg,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(18.dp),
                        ) {
                            TrackArtwork(
                                coverUrl = track.coverUrl,
                                title = track.title,
                                size = 120.dp,
                                shape = RoundedCornerShape(12.dp),
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = track.title,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = track.artist,
                                color = Color.White.copy(alpha = 0.8f),
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "▶ Softify · ${state.activeStreamCodecLabel ?: "320K AAC"}",
                                color = Color.White.copy(alpha = 0.7f),
                                fontSize = 11.sp,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            Color(0xFF1B4B91),
                            Color(0xFF6A1B4D),
                            Color(0xFF1B5E3A),
                            Color(0xFF232327),
                        ).forEach { c ->
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .background(c, CircleShape)
                                    .clickable { cardBg = c },
                            )
                        }
                    }
                    FilledTonalButton(
                        onClick = {
                            val ytId = track.sourceId.removePrefix("yt_")
                            val link = if (track.sourceId.startsWith("yt_")) {
                                "https://music.youtube.com/watch?v=$ytId"
                            } else {
                                "${track.title} - ${track.artist}"
                            }
                            clipboard.setText(AnnotatedString(link))
                            showShareSheet = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Copy link & close") }
                }
            },
            confirmButton = {
                TextButton(onClick = { showShareSheet = false }) { Text("Close") }
            },
        )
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
            PlayerStatusPills(
                state = state,
                showCrossmixChip = false,
                modifier = Modifier.padding(top = 6.dp),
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
    onPlayQueueIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(MdSpacing.sm),
    ) {
        Text(
            text = "Up Next Queue (${state.queue.tracks.size})",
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

            PlayerStatusPills(
                state = state,
                showCrossmixChip = true,
            )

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
                onPlayQueueIndex = onPlayQueueIndex,
                modifier = Modifier.weight(1f),
            )
        }
    }
}


private fun activeLyricIndex(lines: List<LyricLine>, positionMs: Long): Int {
    if (lines.isEmpty()) return -1
    var active = -1
    for (i in lines.indices) {
        if (lines[i].timestampMs <= positionMs) {
            active = i
        } else {
            break
        }
    }
    return active
}

private fun formatPaddedMmSs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    val minPadded = if (min < 10) "0$min" else "$min"
    val secPadded = if (sec < 10) "0$sec" else "$sec"
    return "$minPadded:$secPadded"
}

private fun audioQualityLabel(preset: AudioQualityPreset): String = when (preset) {
    AudioQualityPreset.LOW -> "128 kbps · 44.1 kHz"
    AudioQualityPreset.STANDARD -> "256 kbps · 44.1 kHz"
    AudioQualityPreset.HIGH -> "320 kbps · 48 kHz"
    AudioQualityPreset.LOSSLESS -> "Lossless"
}

@Composable
private fun PlayerStatusPills(
    state: SoftifyUiState,
    showCrossmixChip: Boolean,
    modifier: Modifier = Modifier,
) {
    val hasCanvas = state.activeCanvasUrl != null
    val hasScrobbling = state.scrobblingEnabled
    val hasCrossmix = showCrossmixChip && state.autoCrossfadeEnabled
    if (!hasCanvas && !hasScrobbling && !hasCrossmix) return

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier,
    ) {
        if (hasCanvas) {
            PlayerStatusPill(label = "Canvas")
        }
        if (hasScrobbling) {
            PlayerStatusPill(label = "Scrobbling")
        }
        if (hasCrossmix) {
            PlayerStatusPill(label = "DSP • ${state.crossmixStyle.displayName}")
        }
    }
}

@Composable
private fun PlayerStatusPill(label: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun AppleMusicLyricsScreen(
    state: SoftifyUiState,
    onExitLyrics: () -> Unit,
    onMinimize: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onSeek: (Long) -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleLike: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenQueue: () -> Unit,
) {
    val track = state.queue.currentTrack ?: return
    val totalMs = track.durationMs.coerceAtLeast(1L)
    var isScrubbing by remember(track.id) { mutableStateOf(false) }
    var scrubMs by remember(track.id) { mutableFloatStateOf(0f) }
    val displayPos = if (isScrubbing) scrubMs else state.queue.positionMs.coerceIn(0L, totalMs).toFloat()
    val remainingMs = (totalMs - displayPos.toLong()).coerceAtLeast(0L)

    var volume by remember { mutableFloatStateOf(state.audioState.volume.coerceIn(0f, 1f)) }
    var translationEnabled by remember { mutableStateOf(false) }
    var showTimerInfo by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    val clipboardManager = LocalClipboardManager.current
    val syncedLines = state.activeLyrics?.lines.orEmpty()
    val fallbackLines = remember(state.activeLyrics?.plainLyrics) {
        state.activeLyrics?.plainLyrics
            ?.lines()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
    }
    val activeIdx = remember(syncedLines, state.queue.positionMs) {
        activeLyricIndex(syncedLines, state.queue.positionMs)
    }
    val listState = rememberLazyListState()

    LaunchedEffect(activeIdx) {
        if (activeIdx >= 0 && syncedLines.isNotEmpty() && !listState.isScrollInProgress) {
            listState.animateScrollToItem((activeIdx - 1).coerceAtLeast(0))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF09090D)),
    ) {
        // Blurred & tinted album-art backdrop
        TrackArtwork(
            coverUrl = track.coverUrl,
            title = track.title,
            shape = RectangleShape,
            containerColor = Color(0xFF1B1628),
            iconTint = Color.White.copy(alpha = 0.16f),
            fallbackIconSize = 140.dp,
            modifier = Modifier
                .fillMaxSize()
                .blur(48.dp),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xC809090E),
                            Color(0x9612101C),
                            Color(0xE007070A),
                        ),
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = MdSpacing.md, vertical = MdSpacing.sm),
        ) {
            // Compact top bar: small square artwork + uppercase title + artist + ★ + ⋮
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
                modifier = Modifier.fillMaxWidth(),
            ) {
                TrackArtwork(
                    coverUrl = track.coverUrl,
                    title = track.title,
                    size = 44.dp,
                    shape = RoundedCornerShape(8.dp),
                    containerColor = Color.White.copy(alpha = 0.12f),
                    iconTint = Color.White.copy(alpha = 0.8f),
                    fallbackIconSize = 20.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title.uppercase(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { onToggleLike(track.id) }) {
                    Text(
                        text = if (track.isLiked) "★" else "☆",
                        fontSize = 20.sp,
                        color = if (track.isLiked) Color(0xFFFFD166) else Color.White.copy(alpha = 0.85f),
                    )
                }
                Box {
                    IconButton(onClick = { showMoreMenu = true }) {
                        Text(
                            text = "⋮",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White.copy(alpha = 0.9f),
                        )
                    }
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Exit Lyrics") },
                            onClick = {
                                showMoreMenu = false
                                onExitLyrics()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Audio & DSP Settings") },
                            onClick = {
                                showMoreMenu = false
                                onOpenSettings()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Minimize Player") },
                            onClick = {
                                showMoreMenu = false
                                onMinimize()
                            },
                        )
                    }
                }
            }

            if (statusBanner != null || showTimerInfo) {
                Spacer(modifier = Modifier.height(MdSpacing.xs))
                Surface(
                    color = Color.White.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = statusBanner ?: "Sleep timer: Off",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.92f),
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "✕",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier
                                .clickable {
                                    statusBanner = null
                                    showTimerInfo = false
                                }
                                .padding(start = 8.dp),
                        )
                    }
                }
            }

            // Scrollable synced lyrics + floating right-side circular action pills
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = MdSpacing.sm),
            ) {
                when {
                    syncedLines.isNotEmpty() -> {
                        LazyColumn(
                            state = listState,
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            contentPadding = PaddingValues(
                                top = MdSpacing.md,
                                bottom = MdSpacing.xl,
                                end = 56.dp,
                            ),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            itemsIndexed(syncedLines) { idx, line ->
                                val isActive = idx == activeIdx
                                val isPast = activeIdx >= 0 && idx < activeIdx
                                val blurRadius = when (abs(idx - activeIdx)) {
                                    0 -> 0.dp
                                    1 -> 1.8.dp
                                    else -> 3.2.dp
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSeek(line.timestampMs) }
                                        .then(if (blurRadius > 0.dp) Modifier.blur(blurRadius) else Modifier)
                                        .padding(vertical = 2.dp),
                                ) {
                                    Text(
                                        text = line.text,
                                        fontSize = if (isActive) 28.sp else 22.sp,
                                        lineHeight = if (isActive) 36.sp else 29.sp,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                        color = when {
                                            isActive -> Color.White
                                            isPast -> Color.White.copy(alpha = 0.34f)
                                            else -> Color.White.copy(alpha = 0.56f)
                                        },
                                    )
                                    if (translationEnabled && isActive) {
                                        Text(
                                            text = "EN · ${line.text}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFFB8C0FF).copy(alpha = 0.85f),
                                            modifier = Modifier.padding(top = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    fallbackLines.isNotEmpty() -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(
                                top = MdSpacing.md,
                                bottom = MdSpacing.xl,
                                end = 56.dp,
                            ),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(fallbackLines) { text ->
                                Text(
                                    text = text,
                                    fontSize = 22.sp,
                                    lineHeight = 29.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White.copy(alpha = 0.82f),
                                )
                            }
                        }
                    }

                    else -> {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(end = 48.dp),
                        ) {
                            Text(
                                text = if (state.activeLyrics == null) {
                                    "Loading Lyrics"
                                } else {
                                    "Lyrics unavailable"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White.copy(alpha = 0.65f),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                // Floating right-side circular action pills: EN, ⏱, Share, ⤢
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 2.dp),
                ) {
                    LyricsActionPill(
                        label = "EN",
                        active = translationEnabled,
                        onClick = {
                            translationEnabled = !translationEnabled
                            statusBanner = if (translationEnabled) {
                                "Translation / EN overlay enabled"
                            } else {
                                "Showing original lyrics"
                            }
                        },
                    )
                    LyricsActionPill(
                        label = "⏱",
                        active = showTimerInfo,
                        onClick = { showTimerInfo = !showTimerInfo },
                    )
                    LyricsActionPill(
                        label = "Share",
                        active = false,
                        isCompactText = true,
                        onClick = {
                            val activeLine = syncedLines.getOrNull(activeIdx)?.text
                                ?: fallbackLines.firstOrNull()
                                ?: track.title
                            val quote = "\"$activeLine\" — ${track.title} (${track.artist})"
                            clipboardManager.setText(AnnotatedString(quote))
                            statusBanner = "Copied lyric quote: \"$activeLine\""
                        },
                    )
                    LyricsActionPill(
                        label = "⤢",
                        active = false,
                        onClick = onExitLyrics,
                    )
                }
            }

            // Seek bar + 00:24 / 320 kbps · 48 kHz / -03:52 audio quality row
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
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = formatPaddedMmSs(displayPos.toLong()),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.78f),
                )
                Text(
                    text = audioQualityLabel(state.qualityPreset),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.65f),
                )
                Text(
                    text = "-${formatPaddedMmSs(remainingMs)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.78f),
                )
            }

            Spacer(modifier = Modifier.height(MdSpacing.xs))

            // Prev / Pause / Next
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth(),
            ) {
                IconButton(onClick = onPrev) {
                    FlaticonIcon(
                        icon = SoftifyIcon.Prev,
                        contentDescription = "Previous",
                        size = 26.dp,
                        tint = Color.White,
                    )
                }
                Surface(
                    onClick = onTogglePlayPause,
                    shape = CircleShape,
                    color = Color.White,
                    modifier = Modifier.size(58.dp),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        FlaticonIcon(
                            icon = if (state.isPlaying) SoftifyIcon.Pause else SoftifyIcon.Play,
                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                            size = 26.dp,
                            tint = Color(0xFF0A0A0E),
                        )
                    }
                }
                IconButton(onClick = onNext) {
                    FlaticonIcon(
                        icon = SoftifyIcon.Next,
                        contentDescription = "Next",
                        size = 26.dp,
                        tint = Color.White,
                    )
                }
            }

            // Volume slider
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "🔈",
                    fontSize = 14.sp,
                    color = Color.White.copy(alpha = 0.72f),
                )
                Slider(
                    value = volume,
                    onValueChange = { volume = it },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White.copy(alpha = 0.9f),
                        inactiveTrackColor = Color.White.copy(alpha = 0.22f),
                    ),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "🔊",
                    fontSize = 14.sp,
                    color = Color.White.copy(alpha = 0.72f),
                )
            }

            Spacer(modifier = Modifier.height(MdSpacing.xs))

            // Bottom floating pill dock (Lyrics, Audio, Repeat, Queue)
            Surface(
                color = Color.Transparent,
                shape = CircleShape,
                border = BorderStroke(1.dp, LiquidGlassBorderBrush),
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .widthIn(max = 420.dp)
                    .fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier
                        .background(liquidGlassFill(), CircleShape)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    LyricsDockItem(
                        label = "Lyrics",
                        selected = true,
                        onClick = onExitLyrics,
                    )
                    LyricsDockItem(
                        label = "Audio",
                        selected = false,
                        onClick = onOpenSettings,
                    )
                    LyricsDockItem(
                        label = when (state.repeatMode) {
                            RepeatMode.OFF -> "Repeat"
                            RepeatMode.ALL -> "Repeat All"
                            RepeatMode.ONE -> "Repeat 1"
                        },
                        selected = state.repeatMode != RepeatMode.OFF,
                        onClick = onCycleRepeat,
                    )
                    LyricsDockItem(
                        label = "Queue",
                        selected = false,
                        onClick = onOpenQueue,
                    )
                }
            }
        }
    }
}

private val LiquidGlassBorderBrush = Brush.verticalGradient(
    colors = listOf(
        Color.White.copy(alpha = 0.28f),
        Color.White.copy(alpha = 0.06f),
    ),
)

private val LiquidGlassActiveBorderBrush = Brush.verticalGradient(
    colors = listOf(
        Color.White.copy(alpha = 0.55f),
        Color.White.copy(alpha = 0.18f),
    ),
)

private fun liquidGlassFill(active: Boolean = false): Brush = Brush.verticalGradient(
    colors = if (active) {
        listOf(
            Color.White.copy(alpha = 0.32f),
            Color.White.copy(alpha = 0.18f),
        )
    } else {
        listOf(
            Color.White.copy(alpha = 0.18f),
            Color.White.copy(alpha = 0.07f),
        )
    },
)

@Composable
private fun LyricsActionPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    isCompactText: Boolean = false,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            if (active) LiquidGlassActiveBorderBrush else LiquidGlassBorderBrush,
        ),
        modifier = Modifier.size(40.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(liquidGlassFill(active), CircleShape),
        ) {
            Text(
                text = label,
                fontSize = if (isCompactText) 10.sp else 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun LyricsDockItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) Color.White.copy(alpha = 0.22f) else Color.Transparent,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.72f),
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}
