package com.softify.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.softify.app.theme.MdSpacing
import com.softify.app.ui.onboarding.ProfileIdCard
import com.softify.shared.domain.Track
import com.softify.shared.state.SoftifyUiState

private data class AlbumGroup(
    val id: String,
    val title: String,
    val artist: String,
    val coverUrl: String?,
    val tracks: List<Track>,
    val isMix: Boolean,
)

@Composable
fun HomeScreen(
    state: SoftifyUiState,
    columns: Int,
    onPlayTrack: (Track) -> Unit,
    onToggleLike: (String) -> Unit,
    onRefreshRecommendations: () -> Unit,
    onOpenArtistAlbums: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val allCombined = remember(state.recommendations, state.libraryTracks) {
        (state.recommendations + state.libraryTracks).distinctBy { it.id }
    }
    val topArtists = remember(allCombined) {
        allCombined
            .map { it.artist.substringBefore(',').substringBefore('&').trim() }
            .filter { it.isNotBlank() && it != "Unknown Artist" }
            .distinct()
            .take(3)
    }
    val filters = remember(topArtists) {
        listOf("All", "Speed dial", "Liked") + topArtists
    }
    var selectedFilter by remember { mutableStateOf("All") }
    var selectedAlbumId by remember { mutableStateOf<String?>(null) }
    var showArtistAlbums by remember { mutableStateOf(false) }
    var requestedArtistName by remember { mutableStateOf<String?>(null) }
    var showProfileModal by remember { mutableStateOf(false) }

    val openArtist: (String) -> Unit = { rawArtist ->
        val clean = rawArtist.substringBefore(',').substringBefore('&').trim()
        if (clean.isNotBlank() && clean != "Unknown Artist" && clean != "Various Artists") {
            requestedArtistName = clean
            showArtistAlbums = true
            onOpenArtistAlbums(clean)
        }
    }

    val displayedTracks = remember(state.recommendations, allCombined, selectedFilter) {
        when (selectedFilter) {
            "All" -> allCombined
            "Speed dial" -> state.recommendations.ifEmpty { allCombined }
            "Liked" -> allCombined.filter { it.isLiked }
            else -> allCombined.filter { it.artist.contains(selectedFilter, ignoreCase = true) }
        }
    }

    val speedDialTracks = remember(state.recommendations, displayedTracks, selectedFilter) {
        when (selectedFilter) {
            "All" -> (state.recommendations.ifEmpty { allCombined }).take(10)
            else -> displayedTracks.take(10)
        }
    }

    val albumGroups = remember(displayedTracks, state.recommendations, selectedFilter) {
        buildAlbumGroups(
            tracks = displayedTracks,
            recommendations = state.recommendations,
            includeDailyMix = selectedFilter == "All" || selectedFilter == "Speed dial",
        )
    }

    val activeAlbum = remember(selectedAlbumId, albumGroups) {
        selectedAlbumId?.let { id -> albumGroups.firstOrNull { it.id == id } }
    }

    if (showArtistAlbums) {
        val activeArtist = state.selectedArtistName ?: requestedArtistName.orEmpty()
        val artistTracks = if (state.selectedArtistName != null) {
            state.artistAlbums
        } else {
            allCombined.filter { it.artist.contains(activeArtist, ignoreCase = true) }
        }
        ArtistAlbumsView(
            artistName = activeArtist,
            tracks = artistTracks,
            currentTrackId = state.queue.currentTrack?.id,
            isPlaying = state.isPlaying,
            onBack = {
                showArtistAlbums = false
                requestedArtistName = null
            },
            onPlayTrack = onPlayTrack,
            onToggleLike = onToggleLike,
            modifier = modifier,
        )
    } else if (activeAlbum != null) {
        AlbumDetailView(
            album = activeAlbum,
            currentTrackId = state.queue.currentTrack?.id,
            isPlaying = state.isPlaying,
            onBack = { selectedAlbumId = null },
            onPlayTrack = onPlayTrack,
            onToggleLike = onToggleLike,
            onOpenArtist = openArtist,
            modifier = modifier,
        )
    } else {
        ListenHomeView(
            state = state,
            columns = columns,
            filters = filters,
            topArtists = topArtists,
            selectedFilter = selectedFilter,
            speedDialTracks = speedDialTracks,
            albumGroups = albumGroups,
            totalTrackCount = allCombined.size,
            onSelectFilter = { selectedFilter = it },
            onOpenProfile = { showProfileModal = true },
            onRefreshRecommendations = onRefreshRecommendations,
            onPlayTrack = onPlayTrack,
            onToggleLike = onToggleLike,
            onOpenAlbum = { selectedAlbumId = it.id },
            onOpenArtist = openArtist,
            modifier = modifier,
        )
    }

    if (showProfileModal) {
        ProfileOverviewDialog(
            state = state,
            totalTracks = allCombined.size,
            likedCount = allCombined.count { it.isLiked },
            onDismiss = { showProfileModal = false },
        )
    }
}

private fun buildAlbumGroups(
    tracks: List<Track>,
    recommendations: List<Track>,
    includeDailyMix: Boolean,
): List<AlbumGroup> {
    if (tracks.isEmpty()) return emptyList()

    val groups = mutableListOf<AlbumGroup>()
    if (includeDailyMix && recommendations.isNotEmpty()) {
        val mixTracks = recommendations.take(8)
        groups += AlbumGroup(
            id = "mix_daily",
            title = "Daily Mix",
            artist = mixTracks
                .map { it.artist.substringBefore(',').trim() }
                .distinct()
                .take(3)
                .joinToString(", "),
            coverUrl = mixTracks.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl,
            tracks = mixTracks,
            isMix = true,
        )
    }

    val groupedByAlbum = tracks.groupBy { track ->
        val albumName = track.album?.trim().orEmpty()
        if (albumName.isNotEmpty()) {
            albumName
        } else {
            val primaryArtist = track.artist.substringBefore(',').substringBefore('&').trim()
            if (primaryArtist.isNotEmpty()) "$primaryArtist Mix" else "Quick Mix"
        }
    }

    groupedByAlbum.forEach { (title, albumTracks) ->
        val isMix = albumTracks.all { it.album.isNullOrBlank() }
        val primaryArtist = albumTracks
            .map { it.artist.substringBefore(',').trim() }
            .distinct()
            .take(2)
            .joinToString(", ")
            .ifBlank { "Various Artists" }
        groups += AlbumGroup(
            id = "album_${title.lowercase().replace(Regex("[^a-z0-9]+"), "_")}",
            title = title,
            artist = primaryArtist,
            coverUrl = albumTracks.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl,
            tracks = albumTracks,
            isMix = isMix,
        )
    }

    return groups
}

@Composable
private fun ListenHomeView(
    state: SoftifyUiState,
    columns: Int,
    filters: List<String>,
    topArtists: List<String>,
    selectedFilter: String,
    speedDialTracks: List<Track>,
    albumGroups: List<AlbumGroup>,
    totalTrackCount: Int,
    onSelectFilter: (String) -> Unit,
    onOpenProfile: () -> Unit,
    onRefreshRecommendations: () -> Unit,
    onPlayTrack: (Track) -> Unit,
    onToggleLike: (String) -> Unit,
    onOpenAlbum: (AlbumGroup) -> Unit,
    onOpenArtist: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val gridColumns = columns.coerceAtLeast(2)

    LazyVerticalGrid(
        columns = GridCells.Fixed(gridColumns),
        contentPadding = PaddingValues(
            start = MdSpacing.sm,
            end = MdSpacing.sm,
            top = MdSpacing.sm,
            bottom = MdSpacing.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(MdSpacing.sm),
        horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
        modifier = modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            ListenHeader(
                username = state.username,
                subtitle = "$totalTrackCount tracks • ${
                    state.qualityPreset.name.lowercase().replaceFirstChar { it.uppercase() }
                } • ${
                    state.loudnessProfile.name.lowercase().replaceFirstChar { it.uppercase() }
                }",
                isRefreshing = state.isRefreshingRecommendations,
                onRefresh = onRefreshRecommendations,
                onOpenProfile = onOpenProfile,
            )
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
            ) {
                items(filters) { filter ->
                    val isArtistChip = filter in topArtists
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = {
                            onSelectFilter(filter)
                            if (isArtistChip) {
                                onOpenArtist(filter)
                            }
                        },
                        label = { Text(filter) },
                    )
                }
            }
        }

        if (speedDialTracks.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(MdSpacing.xs)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Speed dial",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Quick picks",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
                    ) {
                        items(speedDialTracks, key = { "sd_${it.id}" }) { track ->
                            val isCurrent = state.queue.currentTrack?.id == track.id
                            SpeedDialCard(
                                track = track,
                                isCurrent = isCurrent,
                                isPlaying = isCurrent && state.isPlaying,
                                onPlay = { onPlayTrack(track) },
                                onToggleLike = { onToggleLike(track.id) },
                                onOpenArtist = { onOpenArtist(track.artist) },
                            )
                        }
                    }
                }
            }
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = MdSpacing.xs),
            ) {
                Text(
                    text = "Albums & Mixes",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${albumGroups.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (albumGroups.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = MdSpacing.xl),
                ) {
                    Text(
                        text = "No matching tracks yet — search or scan your library.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(albumGroups, key = { it.id }) { album ->
                AlbumGridCard(
                    album = album,
                    isActive = album.tracks.any { it.id == state.queue.currentTrack?.id },
                    onClick = { onOpenAlbum(album) },
                    onOpenArtist = { onOpenArtist(album.artist) },
                )
            }
        }
    }
}

@Composable
private fun ListenHeader(
    username: String,
    subtitle: String,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onOpenProfile: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Listen",
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
            ) {
                OutlinedButton(
                    onClick = onRefresh,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text("Refresh")
                }

                val initial = username
                    .trim()
                    .firstOrNull { it.isLetterOrDigit() }
                    ?.uppercaseChar()
                    ?.toString()
                    ?: "S"

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .clickable(onClick = onOpenProfile),
                ) {
                    Text(
                        text = initial,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }

        if (isRefreshing) {
            Spacer(modifier = Modifier.height(MdSpacing.xs))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SpeedDialCard(
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onToggleLike: () -> Unit,
    onOpenArtist: () -> Unit,
) {
    ElevatedCard(
        onClick = onPlay,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (isCurrent) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        modifier = Modifier.width(164.dp),
    ) {
        Column(modifier = Modifier.padding(MdSpacing.xs)) {
            Box(modifier = Modifier.fillMaxWidth()) {
                TrackArtwork(
                    coverUrl = track.coverUrl,
                    title = track.title,
                    shape = MaterialTheme.shapes.medium,
                    containerColor = if (isCurrent) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    iconTint = if (isCurrent) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f),
                )

                FilledTonalIconButton(
                    onClick = onPlay,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(32.dp),
                ) {
                    FlaticonIcon(
                        icon = if (isPlaying) SoftifyIcon.Pause else SoftifyIcon.Play,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        size = 14.dp,
                    )
                }
            }

            Spacer(modifier = Modifier.height(MdSpacing.xs))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(onClick = onOpenArtist),
                    )
                }
                IconButton(
                    onClick = onToggleLike,
                    modifier = Modifier.size(30.dp),
                ) {
                    FlaticonIcon(
                        icon = SoftifyIcon.Heart,
                        contentDescription = if (track.isLiked) "Unlike" else "Like",
                        size = 15.dp,
                        tint = if (track.isLiked) {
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

@Composable
private fun AlbumGridCard(
    album: AlbumGroup,
    isActive: Boolean,
    onClick: () -> Unit,
    onOpenArtist: () -> Unit,
) {
    ElevatedCard(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (isActive) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(MdSpacing.xs)) {
            Box(modifier = Modifier.fillMaxWidth()) {
                TrackArtwork(
                    coverUrl = album.coverUrl,
                    title = album.title,
                    shape = MaterialTheme.shapes.medium,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    iconTint = MaterialTheme.colorScheme.primary,
                    fallbackIconSize = 36.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f),
                )
                if (album.isMix) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f),
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp),
                    ) {
                        Text(
                            text = "MIX",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(MdSpacing.xs))

            Text(
                text = album.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${album.artist} • ${album.tracks.size} tracks",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable(onClick = onOpenArtist),
            )
        }
    }
}

@Composable
private fun AlbumDetailView(
    album: AlbumGroup,
    currentTrackId: String?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onPlayTrack: (Track) -> Unit,
    onToggleLike: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val totalDurationMs = remember(album.tracks) {
        album.tracks.sumOf { it.durationMs }
    }

    LazyColumn(
        contentPadding = PaddingValues(
            start = MdSpacing.sm,
            end = MdSpacing.sm,
            top = MdSpacing.sm,
            bottom = MdSpacing.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(MdSpacing.xs),
        modifier = modifier.fillMaxSize(),
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilledTonalIconButton(onClick = onBack) {
                    Text(
                        text = "←",
                        style = MaterialTheme.typography.titleLarge,
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = CircleShape,
                ) {
                    Text(
                        text = if (album.isMix) "MIX" else "ALBUM",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }

        item {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = MdSpacing.sm),
            ) {
                TrackArtwork(
                    coverUrl = album.coverUrl,
                    title = album.title,
                    size = 210.dp,
                    shape = RoundedCornerShape(20.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    iconTint = MaterialTheme.colorScheme.primary,
                    fallbackIconSize = 56.dp,
                )

                Spacer(modifier = Modifier.height(MdSpacing.sm))

                Text(
                    text = album.title,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(modifier = Modifier.height(MdSpacing.xxs))

                Text(
                    text = album.artist,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { onOpenArtist(album.artist) },
                )

                Spacer(modifier = Modifier.height(MdSpacing.xxs))

                Text(
                    text = "${album.tracks.size} tracks • ${formatDurationMs(totalDurationMs)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(modifier = Modifier.height(MdSpacing.sm))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = { album.tracks.firstOrNull()?.let(onPlayTrack) },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                    ) {
                        FlaticonIcon(
                            icon = SoftifyIcon.Play,
                            contentDescription = null,
                            size = 16.dp,
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.width(MdSpacing.xs))
                        Text("Play")
                    }

                    FilledTonalButton(
                        onClick = { album.tracks.randomOrNull()?.let(onPlayTrack) },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
                    ) {
                        FlaticonIcon(
                            icon = SoftifyIcon.Shuffle,
                            contentDescription = null,
                            size = 16.dp,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Spacer(modifier = Modifier.width(MdSpacing.xs))
                        Text("Shuffle")
                    }
                }
            }
        }

        itemsIndexed(album.tracks, key = { _, track -> "alb_${track.id}" }) { index, track ->
            val isCurrent = track.id == currentTrackId
            Surface(
                onClick = { onPlayTrack(track) },
                shape = MaterialTheme.shapes.medium,
                color = if (isCurrent) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
                    modifier = Modifier.padding(horizontal = MdSpacing.sm, vertical = MdSpacing.xs),
                ) {
                    Text(
                        text = "${index + 1}",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.width(22.dp),
                    )

                    TrackArtwork(
                        coverUrl = track.coverUrl,
                        title = track.title,
                        size = 44.dp,
                        shape = MaterialTheme.shapes.small,
                    )

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${track.artist} • ${formatDurationMs(track.durationMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    IconButton(onClick = { onToggleLike(track.id) }) {
                        FlaticonIcon(
                            icon = SoftifyIcon.Heart,
                            contentDescription = if (track.isLiked) "Unlike" else "Like",
                            size = 18.dp,
                            tint = if (track.isLiked) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }

                    FilledTonalIconButton(
                        onClick = { onPlayTrack(track) },
                        modifier = Modifier.size(34.dp),
                    ) {
                        FlaticonIcon(
                            icon = if (isCurrent && isPlaying) SoftifyIcon.Pause else SoftifyIcon.Play,
                            contentDescription = if (isCurrent && isPlaying) "Pause" else "Play",
                            size = 14.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistAlbumsView(
    artistName: String,
    tracks: List<Track>,
    currentTrackId: String?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onPlayTrack: (Track) -> Unit,
    onToggleLike: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val groupedAlbums = remember(tracks) {
        tracks.groupBy { track ->
            track.album?.trim()?.takeIf { it.isNotEmpty() } ?: "Singles & Tracks"
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(
            start = MdSpacing.sm,
            end = MdSpacing.sm,
            top = MdSpacing.sm,
            bottom = MdSpacing.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(MdSpacing.xs),
        modifier = modifier.fillMaxSize(),
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilledTonalIconButton(onClick = onBack) {
                    Text(
                        text = "←",
                        style = MaterialTheme.typography.titleLarge,
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = CircleShape,
                ) {
                    Text(
                        text = "ARTIST DISCOGRAPHY",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = MdSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(MdSpacing.xxs),
            ) {
                Text(
                    text = artistName.ifBlank { "Artist" },
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${groupedAlbums.size} albums • ${tracks.size} tracks",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (tracks.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(MdSpacing.xs))
                    Button(
                        onClick = { tracks.firstOrNull()?.let(onPlayTrack) },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                    ) {
                        FlaticonIcon(
                            icon = SoftifyIcon.Play,
                            contentDescription = null,
                            size = 15.dp,
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.width(MdSpacing.xs))
                        Text("Play All")
                    }
                }
            }
        }

        if (tracks.isEmpty()) {
            item {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = MdSpacing.xl),
                ) {
                    Text(
                        text = "No albums or tracks found for $artistName.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            groupedAlbums.forEach { (albumTitle, albumTracks) ->
                item(key = "artist_alb_hdr_$albumTitle") {
                    Text(
                        text = "$albumTitle (${albumTracks.size})",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = MdSpacing.xs, bottom = MdSpacing.xxs),
                    )
                }
                items(albumTracks, key = { "artist_trk_${albumTitle}_${it.id}" }) { track ->
                    val isCurrent = track.id == currentTrackId
                    Surface(
                        onClick = { onPlayTrack(track) },
                        shape = MaterialTheme.shapes.medium,
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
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
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${track.artist} • ${formatDurationMs(track.durationMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { onToggleLike(track.id) }) {
                                FlaticonIcon(
                                    icon = SoftifyIcon.Heart,
                                    contentDescription = if (track.isLiked) "Unlike" else "Like",
                                    size = 18.dp,
                                    tint = if (track.isLiked) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                            FilledTonalIconButton(
                                onClick = { onPlayTrack(track) },
                                modifier = Modifier.size(34.dp),
                            ) {
                                FlaticonIcon(
                                    icon = if (isCurrent && isPlaying) SoftifyIcon.Pause else SoftifyIcon.Play,
                                    contentDescription = if (isCurrent && isPlaying) "Pause" else "Play",
                                    size = 14.dp,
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
private fun ProfileOverviewDialog(
    state: SoftifyUiState,
    totalTracks: Int,
    likedCount: Int,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(MdSpacing.sm),
                modifier = Modifier.padding(MdSpacing.md),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Profile",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    TextButton(onClick = onDismiss) {
                        Text("Close")
                    }
                }

                ProfileIdCard(
                    username = state.username,
                    cardNumber = state.profileCardNumber,
                    joinedText = "SOFTIFY LISTENER",
                    silver = true,
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ProfileStatTile(
                        label = "Library",
                        value = "$totalTracks",
                        modifier = Modifier.weight(1f),
                    )
                    ProfileStatTile(
                        label = "Liked",
                        value = "$likedCount",
                        modifier = Modifier.weight(1f),
                    )
                    ProfileStatTile(
                        label = "Playlists",
                        value = "${state.playlists.size}",
                        modifier = Modifier.weight(1f),
                    )
                }

                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(MdSpacing.xxs),
                        modifier = Modifier.padding(MdSpacing.sm),
                    ) {
                        Text(
                            text = "Playback & Audio",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Quality: ${state.qualityPreset.name.lowercase().replaceFirstChar { it.uppercase() }} • Loudness: ${state.loudnessProfile.name.lowercase().replaceFirstChar { it.uppercase() }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "EQ: ${if (state.equalizer.enabled) state.equalizer.currentPreset else "Bypassed"} • Crossfade: ${if (state.autoCrossfadeEnabled) "On" else "Off"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        state.queue.currentTrack?.let { current ->
                            Text(
                                text = "Now: ${current.title} — ${current.artist}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = MdSpacing.sm, horizontal = MdSpacing.xs),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
