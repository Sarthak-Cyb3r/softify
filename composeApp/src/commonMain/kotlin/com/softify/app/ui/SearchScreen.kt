package com.softify.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.softify.app.theme.MdSpacing
import com.softify.shared.domain.Track
import com.softify.shared.state.SoftifyUiState

@Composable
fun SearchScreen(
    state: SoftifyUiState,
    onQueryChange: (String) -> Unit,
    onToggleShowVariants: (Boolean) -> Unit,
    onPlayTrack: (Track) -> Unit,
    onToggleLike: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val results = if (state.searchQuery.isBlank()) {
        if (state.recommendations.isNotEmpty()) state.recommendations else state.libraryTracks
    } else {
        state.searchResults.map { it.track }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = MdSpacing.sm),
    ) {
        Spacer(modifier = Modifier.height(MdSpacing.sm))
        Text(
            text = "Search",
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(modifier = Modifier.height(MdSpacing.xs))

        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onQueryChange,
            singleLine = true,
            label = { Text("Songs, artists, moods, or genres") },
            leadingIcon = {
                FlaticonIcon(
                    icon = SoftifyIcon.Search,
                    contentDescription = "Search",
                    size = 20.dp,
                )
            },
            trailingIcon = {
                if (state.searchQuery.isNotEmpty()) {
                    TextButton(onClick = { onQueryChange("") }) {
                        Text("Clear")
                    }
                }
            },
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(MdSpacing.xs))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
            modifier = Modifier.fillMaxWidth(),
        ) {
            AssistChip(
                onClick = {},
                label = {
                    Text("Intent: ${state.searchIntent.name.lowercase().replaceFirstChar { it.uppercase() }}")
                },
            )
            FilterChip(
                selected = !state.showSearchVariants,
                onClick = { onToggleShowVariants(!state.showSearchVariants) },
                label = {
                    Text(if (state.showSearchVariants) "All Versions" else "Originals Only")
                },
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "${results.size} tracks",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(modifier = Modifier.height(MdSpacing.xs))

        if (state.isSearchingOnline) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Spacer(modifier = Modifier.height(MdSpacing.xs))
        }

        LazyColumn(
            contentPadding = PaddingValues(bottom = MdSpacing.xl),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(results, key = { it.id }) { track ->
                val isCurrent = state.queue.currentTrack?.id == track.id
                ListItem(
                    headlineContent = {
                        Text(
                            text = track.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = listOfNotNull(track.artist, track.album).joinToString(" • "),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingContent = {
                        TrackArtwork(
                            coverUrl = track.coverUrl,
                            title = track.title,
                            size = 44.dp,
                            shape = MaterialTheme.shapes.small,
                        )
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = formatDurationMs(track.durationMs),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            IconButton(onClick = { onToggleLike(track.id) }) {
                                FlaticonIcon(
                                    icon = SoftifyIcon.Heart,
                                    contentDescription = "Toggle Favorite",
                                    size = 18.dp,
                                    tint = if (track.isLiked) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    },
                    modifier = Modifier.clickable { onPlayTrack(track) },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}
