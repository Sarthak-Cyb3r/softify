package com.softify.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.softify.app.theme.MdSpacing
import com.softify.shared.domain.Track
import com.softify.shared.state.SoftifyUiState

@Composable
fun HomeScreen(
    state: SoftifyUiState,
    columns: Int,
    onPlayTrack: (Track) -> Unit,
    onToggleLike: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val filters = listOf("All", "Liked", "Synthwave", "Vocals")
    var selectedFilter by remember { mutableStateOf("All") }

    val displayedTracks = remember(state.libraryTracks, selectedFilter) {
        when (selectedFilter) {
            "Liked" -> state.libraryTracks.filter { it.isLiked }
            "Synthwave" -> state.libraryTracks.filter {
                it.artist.contains("Kavinsky", ignoreCase = true) ||
                    it.artist.contains("HOME", ignoreCase = true) ||
                    it.artist.contains("M83", ignoreCase = true)
            }
            "Vocals" -> state.libraryTracks.filter {
                it.artist.contains("Arijit", ignoreCase = true) ||
                    it.artist.contains("Weeknd", ignoreCase = true)
            }
            else -> state.libraryTracks
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = MdSpacing.sm),
    ) {
        Spacer(modifier = Modifier.height(MdSpacing.sm))
        Text(
            text = "For You",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "Rust DSP • ${state.qualityPreset.name.lowercase().replaceFirstChar { it.uppercase() }} • ${state.loudnessProfile.name.lowercase().replaceFirstChar { it.uppercase() }} LUFS",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(MdSpacing.xs))

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
        ) {
            items(filters) { filter ->
                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = { selectedFilter = filter },
                    label = { Text(filter) },
                )
            }
        }

        Spacer(modifier = Modifier.height(MdSpacing.sm))

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns.coerceAtLeast(1)),
            contentPadding = PaddingValues(bottom = MdSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(MdSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(displayedTracks, key = { it.id }) { track ->
                val isCurrent = state.queue.currentTrack?.id == track.id
                TrackFeedCard(
                    track = track,
                    isCurrent = isCurrent,
                    isPlaying = isCurrent && state.isPlaying,
                    onPlay = { onPlayTrack(track) },
                    onToggleLike = { onToggleLike(track.id) },
                )
            }
        }
    }
}

@Composable
private fun TrackFeedCard(
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onToggleLike: () -> Unit,
) {
    ElevatedCard(
        onClick = onPlay,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (isCurrent) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(MdSpacing.sm)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (isCurrent) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        FlaticonIcon(
                            icon = SoftifyIcon.Music,
                            contentDescription = track.title,
                            size = 24.dp,
                            tint = if (isCurrent) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        )
                    }
                }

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
            }

            Spacer(modifier = Modifier.height(MdSpacing.xs))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = listOfNotNull(track.album, formatDurationMs(track.durationMs)).joinToString(" • "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onToggleLike) {
                        FlaticonIcon(
                            icon = SoftifyIcon.Heart,
                            contentDescription = if (track.isLiked) "Unlike" else "Like",
                            size = 20.dp,
                            tint = if (track.isLiked) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    FilledTonalIconButton(onClick = onPlay) {
                        FlaticonIcon(
                            icon = if (isPlaying) SoftifyIcon.Pause else SoftifyIcon.Play,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            size = 18.dp,
                        )
                    }
                }
            }
        }
    }
}
