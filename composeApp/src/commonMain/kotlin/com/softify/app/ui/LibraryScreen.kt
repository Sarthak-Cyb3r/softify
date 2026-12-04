package com.softify.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.softify.app.theme.MdSpacing
import com.softify.shared.domain.Playlist
import com.softify.shared.domain.Track
import com.softify.shared.network.AuthService
import com.softify.shared.state.SoftifyUiState

private enum class LibraryFilter(val label: String) {
    All("All"),
    Local("Local"),
    Cached("Cached"),
    Imported("Imported"),
}

private enum class MusicProvider(
    val displayName: String,
    val bannerLabel: String,
    val accentColor: Color,
) {
    Spotify("Spotify", "Spotify", Color(0xFF1DB954)),
    YouTube("YouTube", "YouTube Music", Color(0xFFFF0000)),
    AppleMusic("Apple Music", "Apple Music", Color(0xFFFA243C)),
    Tidal("Tidal", "TIDAL", Color(0xFFFFFFFF)),
}

private enum class ImportDialogMode(val label: String) {
    PlaylistUrl("Playlist URL"),
    LocalFolder("Local Folder"),
}

private fun isLocalTrack(track: Track): Boolean =
    track.id.startsWith("local_", ignoreCase = true) ||
        track.sourceId.startsWith("/") ||
        track.sourceId.contains(":\\")

private fun detectTrackProvider(track: Track): MusicProvider? {
    val id = track.id.lowercase()
    val source = track.sourceId.lowercase()
    return when {
        id.startsWith("sp_") || source.contains("spotify") -> MusicProvider.Spotify
        id.startsWith("yt_") || source.contains("youtube") || source.contains("youtu.be") -> MusicProvider.YouTube
        id.startsWith("am_") || source.contains("apple") -> MusicProvider.AppleMusic
        id.startsWith("td_") || source.contains("tidal") -> MusicProvider.Tidal
        else -> null
    }
}

private fun detectPlaylistProvider(playlist: Playlist): MusicProvider? {
    val id = playlist.id.lowercase()
    val url = playlist.sourceUrl.orEmpty().lowercase()
    val name = playlist.name.lowercase()
    return when {
        id.startsWith("sp_") || url.contains("spotify") -> MusicProvider.Spotify
        id.startsWith("yt_") || url.contains("youtube") || url.contains("youtu.be") -> MusicProvider.YouTube
        id.startsWith("am_") || url.contains("apple") -> MusicProvider.AppleMusic
        id.startsWith("td_") || url.contains("tidal") -> MusicProvider.Tidal
        playlist.isImported && name.contains("spotify") -> MusicProvider.Spotify
        else -> null
    }
}

private fun isImportedTrack(track: Track): Boolean = detectTrackProvider(track) != null

private fun MusicProvider.toAuthService(): AuthService = when (this) {
    MusicProvider.Spotify -> AuthService.SPOTIFY
    MusicProvider.YouTube -> AuthService.YOUTUBE_MUSIC
    MusicProvider.AppleMusic -> AuthService.APPLE_MUSIC
    MusicProvider.Tidal -> AuthService.TIDAL
}

private fun formatCacheBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "${kb.toInt()} KB"
    val mb = kb / 1024.0
    val tenths = ((mb * 10.0).toInt() / 10.0)
    return "$tenths MB"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: SoftifyUiState,
    onPlayTrack: (Track) -> Unit,
    onExportM3u8: (String) -> String,
    onScanFolder: (String) -> Int,
    onImportSpotify: (String) -> Unit,
    onDownloadTrack: (Track) -> Unit = {},
    onRemoveDownload: (String) -> Unit = {},
    onImportPlaylistUrl: (String) -> Unit = onImportSpotify,
    onCreatePlaylist: (String) -> Unit = {},
    onAddToPlaylist: (String, Track) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf(LibraryFilter.All) }
    var selectedProvider by remember { mutableStateOf<MusicProvider?>(null) }

    var showProfileSheet by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var importDialogMode by remember { mutableStateOf(ImportDialogMode.PlaylistUrl) }
    var importProviderHint by remember { mutableStateOf<MusicProvider?>(null) }
    var showScanDialog by remember { mutableStateOf(false) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by rememberSaveable { mutableStateOf("") }
    var exportedM3u8 by remember { mutableStateOf<String?>(null) }

    var folderPath by rememberSaveable { mutableStateOf("/home/sarthak/Music") }
    var playlistUrl by rememberSaveable { mutableStateOf("") }

    val trackCountsByProvider = remember(state.libraryTracks) {
        MusicProvider.entries.associateWith { provider ->
            state.libraryTracks.count { detectTrackProvider(it) == provider }
        }
    }

    val playlistCountsByProvider = remember(state.playlists) {
        MusicProvider.entries.associateWith { provider ->
            state.playlists.count { detectPlaylistProvider(it) == provider }
        }
    }

    val filteredTracks = remember(
        state.libraryTracks,
        state.cacheState.downloadedTrackIds,
        searchQuery,
        selectedFilter,
        selectedProvider,
    ) {
        val query = searchQuery.trim()
        state.libraryTracks.filter { track ->
            val matchesFilter = when (selectedFilter) {
                LibraryFilter.All -> true
                LibraryFilter.Local -> isLocalTrack(track)
                LibraryFilter.Cached -> track.id in state.cacheState.downloadedTrackIds
                LibraryFilter.Imported -> isImportedTrack(track)
            }
            val matchesProvider = selectedProvider == null || detectTrackProvider(track) == selectedProvider
            val matchesQuery = query.isEmpty() ||
                track.title.contains(query, ignoreCase = true) ||
                track.artist.contains(query, ignoreCase = true) ||
                (track.album?.contains(query, ignoreCase = true) == true)
            matchesFilter && matchesProvider && matchesQuery
        }
    }

    val filteredPlaylists = remember(
        state.playlists,
        searchQuery,
        selectedFilter,
        selectedProvider,
    ) {
        val query = searchQuery.trim()
        state.playlists.filter { playlist ->
            val matchesFilter = when (selectedFilter) {
                LibraryFilter.All -> true
                LibraryFilter.Local -> !playlist.isImported
                LibraryFilter.Cached -> true
                LibraryFilter.Imported -> playlist.isImported
            }
            val matchesProvider = selectedProvider == null || detectPlaylistProvider(playlist) == selectedProvider
            val matchesQuery = query.isEmpty() ||
                playlist.name.contains(query, ignoreCase = true) ||
                (playlist.description?.contains(query, ignoreCase = true) == true)
            matchesFilter && matchesProvider && matchesQuery
        }
    }

    val isFilterOrSearchActive = searchQuery.isNotBlank() ||
        selectedFilter != LibraryFilter.All ||
        selectedProvider != null

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = MdSpacing.sm,
            end = MdSpacing.sm,
            top = MdSpacing.sm,
            bottom = MdSpacing.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(MdSpacing.sm),
    ) {
        // 1. Top Header: Bold "Library" + circular profile avatar button
        item(key = "header") {
            LibraryTopHeader(
                username = state.username,
                onAvatarClick = { showProfileSheet = true },
            )
        }

        // 2. Pill search bar + filter chips
        item(key = "search_and_filters") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LibrarySearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(LibraryFilter.entries) { filter ->
                        val chipLabel = if (
                            filter == LibraryFilter.Cached &&
                            (state.cacheState.playerCacheBytes > 0L || state.cacheState.downloadedTrackIds.isNotEmpty())
                        ) {
                            "Cached (${formatCacheBytes(state.cacheState.playerCacheBytes)})"
                        } else {
                            filter.label
                        }
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            shape = CircleShape,
                            label = {
                                Text(
                                    text = chipLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            },
                        )
                    }
                    if (selectedProvider != null) {
                        item(key = "active_provider_chip") {
                            FilterChip(
                                selected = true,
                                onClick = { selectedProvider = null },
                                shape = CircleShape,
                                label = {
                                    Text(
                                        text = "${selectedProvider?.displayName} ✕",
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        // 3. "Import your music here!" dark rounded banner card (#14151B)
        item(key = "import_banner") {
            ImportMusicBannerCard(
                onBannerClick = {
                    importProviderHint = null
                    importDialogMode = ImportDialogMode.PlaylistUrl
                    showImportDialog = true
                },
                onProviderTileClick = { provider ->
                    importProviderHint = provider
                    importDialogMode = ImportDialogMode.PlaylistUrl
                    showImportDialog = true
                },
            )
        }

        // 4a. ALL MUSIC 2x2 provider count grid
        item(key = "all_music_section") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionOverlineHeader(title = "ALL MUSIC")
                ProviderCountGrid(
                    counts = trackCountsByProvider,
                    unitSingular = "track",
                    unitPlural = "tracks",
                    selectedProvider = selectedProvider,
                    connectedServices = state.connectedServices,
                    onProviderClick = { provider ->
                        selectedProvider = if (selectedProvider == provider) null else provider
                    },
                )
            }
        }

        // 4b. PLAYLISTS 2x2 provider count grid
        item(key = "playlists_section") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    SectionOverlineHeader(title = "PLAYLISTS")
                    FilledTonalButton(
                        onClick = { showNewPlaylistDialog = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "+ New Playlist",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                ProviderCountGrid(
                    counts = playlistCountsByProvider,
                    unitSingular = "playlist",
                    unitPlural = "playlists",
                    selectedProvider = selectedProvider,
                    connectedServices = state.connectedServices,
                    onProviderClick = { provider ->
                        selectedProvider = if (selectedProvider == provider) null else provider
                    },
                )
            }
        }

        // Filtered track & playlist results when filter/search/provider is active
        if (isFilterOrSearchActive) {
            item(key = "filtered_tracks_header") {
                SectionOverlineHeader(
                    title = "MATCHING TRACKS (${filteredTracks.size})",
                )
            }

            if (filteredTracks.isEmpty() && filteredPlaylists.isEmpty()) {
                item(key = "empty_filtered") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(MdSpacing.md),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(MdSpacing.xs),
                        ) {
                            Text(
                                text = "No tracks or playlists match your filter",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Try clearing the search query or switching filters.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(
                                onClick = {
                                    searchQuery = ""
                                    selectedFilter = LibraryFilter.All
                                    selectedProvider = null
                                },
                            ) {
                                Text("Reset filters")
                            }
                        }
                    }
                }
            } else {
                items(filteredTracks, key = { "track_${it.id}" }) { track ->
                    val isDownloaded = track.id in state.cacheState.downloadedTrackIds
                    LibraryTrackRow(
                        track = track,
                        isDownloaded = isDownloaded,
                        playlists = state.playlists,
                        onClick = { onPlayTrack(track) },
                        onToggleDownload = {
                            if (isDownloaded) {
                                onRemoveDownload(track.id)
                            } else {
                                onDownloadTrack(track)
                            }
                        },
                        onAddToPlaylist = onAddToPlaylist,
                    )
                }

                if (filteredPlaylists.isNotEmpty()) {
                    item(key = "filtered_playlists_header") {
                        Spacer(modifier = Modifier.height(MdSpacing.xxs))
                        SectionOverlineHeader(
                            title = "MATCHING PLAYLISTS (${filteredPlaylists.size})",
                        )
                    }
                    items(filteredPlaylists, key = { "pl_${it.id}" }) { playlist ->
                        LibraryPlaylistRow(playlist = playlist)
                    }
                }
            }
        }

        // Quick actions footer for local folder scan & M3U8 export
        item(key = "library_actions_footer") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = MdSpacing.xs),
                horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
            ) {
                OutlinedButton(
                    onClick = { showScanDialog = true },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Scan Folder")
                }
                FilledTonalButton(
                    onClick = { exportedM3u8 = onExportM3u8("Softify Library") },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Export M3U8")
                }
            }
        }
    }

    // Profile & Quick Import Sheet
    if (showProfileSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showProfileSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            ProfileQuickSheetContent(
                state = state,
                onOpenImport = {
                    showProfileSheet = false
                    importProviderHint = null
                    importDialogMode = ImportDialogMode.PlaylistUrl
                    showImportDialog = true
                },
                onOpenScan = {
                    showProfileSheet = false
                    showScanDialog = true
                },
                onExportM3u8 = {
                    showProfileSheet = false
                    exportedM3u8 = onExportM3u8("Softify Library")
                },
            )
        }
    }

    // Unified Import / Scan Dialog (opened from Banner or Brand Tiles)
    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = {
                Text(
                    text = when (importDialogMode) {
                        ImportDialogMode.PlaylistUrl -> {
                            val providerName = importProviderHint?.bannerLabel
                                ?: "Spotify, Apple Music, or YouTube Music"
                            "Import from $providerName"
                        }
                        ImportDialogMode.LocalFolder -> "Scan Local Music Folder"
                    },
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        ImportDialogMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = importDialogMode == mode,
                                onClick = { importDialogMode = mode },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = ImportDialogMode.entries.size,
                                ),
                                label = { Text(mode.label) },
                            )
                        }
                    }

                    when (importDialogMode) {
                        ImportDialogMode.PlaylistUrl -> {
                            Text(
                                text = "Paste a Spotify, Apple Music, or YouTube Music playlist URL.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedTextField(
                                value = playlistUrl,
                                onValueChange = { playlistUrl = it },
                                label = { Text("Playlist URL (Spotify / Apple Music / YT Music)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        ImportDialogMode.LocalFolder -> {
                            OutlinedTextField(
                                value = folderPath,
                                onValueChange = { folderPath = it },
                                label = { Text("Directory path") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                when (importDialogMode) {
                    ImportDialogMode.PlaylistUrl -> {
                        TextButton(
                            onClick = {
                                if (playlistUrl.isNotBlank()) onImportPlaylistUrl(playlistUrl.trim())
                                showImportDialog = false
                            },
                        ) { Text("Import") }
                    }
                    ImportDialogMode.LocalFolder -> {
                        TextButton(
                            onClick = {
                                onScanFolder(folderPath)
                                showImportDialog = false
                            },
                        ) { Text("Scan (Rust)") }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Cancel") }
            },
        )
    }

    // Create New Playlist Dialog
    if (showNewPlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showNewPlaylistDialog = false },
            title = { Text("New Playlist") },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    label = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newPlaylistName.isNotBlank(),
                    onClick = {
                        val trimmed = newPlaylistName.trim()
                        if (trimmed.isNotEmpty()) {
                            onCreatePlaylist(trimmed)
                        }
                        newPlaylistName = ""
                        showNewPlaylistDialog = false
                    },
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewPlaylistDialog = false }) { Text("Cancel") }
            },
        )
    }

    // Direct Local Folder Scan Dialog
    if (showScanDialog) {
        AlertDialog(
            onDismissRequest = { showScanDialog = false },
            title = { Text("Scan Local Music Folder") },
            text = {
                OutlinedTextField(
                    value = folderPath,
                    onValueChange = { folderPath = it },
                    label = { Text("Directory path") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onScanFolder(folderPath)
                        showScanDialog = false
                    },
                ) { Text("Scan (Rust)") }
            },
            dismissButton = {
                TextButton(onClick = { showScanDialog = false }) { Text("Cancel") }
            },
        )
    }

    // Exported M3U8 Dialog
    if (exportedM3u8 != null) {
        val m3u8Scroll = rememberScrollState()
        AlertDialog(
            onDismissRequest = { exportedM3u8 = null },
            title = { Text("Exported M3U8 (Rust)") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(m3u8Scroll),
                ) {
                    Text(
                        text = exportedM3u8.orEmpty().ifBlank { "#EXTM3U\n# No tracks in library yet" },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { exportedM3u8 = null }) {
                    Text("Close")
                }
            },
        )
    }
}

@Composable
private fun LibraryTopHeader(
    username: String,
    onAvatarClick: () -> Unit,
) {
    val initials = remember(username) {
        username
            .trim()
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifBlank { "S" }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "Library",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(onClick = onAvatarClick),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

@Composable
private fun LibrarySearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FlaticonIcon(
                icon = SoftifyIcon.Search,
                contentDescription = "Search library",
                size = 18.dp,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search anything on your library",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                Text(
                    text = "✕",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onQueryChange("") }
                        .padding(4.dp),
                )
            }
        }
    }
}

@Composable
private fun ImportMusicBannerCard(
    onBannerClick: () -> Unit,
    onProviderTileClick: (MusicProvider) -> Unit,
) {
    val bannerBackground = Color(0xFF14151B)
    val bannerBorder = Color(0xFF262834)
    val bannerOrder = remember {
        listOf(
            MusicProvider.Spotify,
            MusicProvider.AppleMusic,
            MusicProvider.Tidal,
            MusicProvider.YouTube,
        )
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = bannerBackground,
        border = BorderStroke(1.dp, bannerBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onBannerClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "Import your music here!",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        text = "Sync playlists or scan local audio folders",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF9EA2B3),
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = Color(0xFF222430),
                ) {
                    Text(
                        text = "Import ›",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFE4E6F0),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                bannerOrder.forEach { provider ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onProviderTileClick(provider) }
                            .padding(vertical = 4.dp),
                    ) {
                        ProviderBrandIcon(
                            provider = provider,
                            size = 48.dp,
                        )
                        Text(
                            text = provider.bannerLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFD6D8E2),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionOverlineHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.2.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 2.dp),
    )
}

@Composable
private fun ProviderCountGrid(
    counts: Map<MusicProvider, Int>,
    unitSingular: String,
    unitPlural: String,
    selectedProvider: MusicProvider?,
    connectedServices: Set<AuthService>,
    onProviderClick: (MusicProvider) -> Unit,
) {
    val rows = remember {
        listOf(
            MusicProvider.Spotify to MusicProvider.YouTube,
            MusicProvider.AppleMusic to MusicProvider.Tidal,
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { (left, right) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ProviderCountCard(
                    provider = left,
                    count = counts[left] ?: 0,
                    unitSingular = unitSingular,
                    unitPlural = unitPlural,
                    isSelected = selectedProvider == left,
                    isConnected = left.toAuthService() in connectedServices,
                    onClick = { onProviderClick(left) },
                    modifier = Modifier.weight(1f),
                )
                ProviderCountCard(
                    provider = right,
                    count = counts[right] ?: 0,
                    unitSingular = unitSingular,
                    unitPlural = unitPlural,
                    isSelected = selectedProvider == right,
                    isConnected = right.toAuthService() in connectedServices,
                    onClick = { onProviderClick(right) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ProviderCountCard(
    provider: MusicProvider,
    count: Int,
    unitSingular: String,
    unitPlural: String,
    isSelected: Boolean,
    isConnected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderColor = if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    }
    val unit = if (count == 1) unitSingular else unitPlural

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ProviderBrandIcon(
                provider = provider,
                size = 36.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = provider.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isConnected) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF22C55E)),
                        )
                    }
                }
                Text(
                    text = if (isConnected) "$count $unit • Connected" else "$count $unit",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ProviderBrandIcon(
    provider: MusicProvider,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val corner = w * 0.28f

        when (provider) {
            MusicProvider.Spotify -> {
                drawRoundRect(
                    color = Color(0xFF1DB954),
                    cornerRadius = CornerRadius(corner, corner),
                )
                val strokeColor = Color(0xFF0B1F11)
                // Three curved Spotify sound waves
                val waveSpecs = listOf(
                    Triple(0.36f, 0.24f, 0.085f),
                    Triple(0.50f, 0.28f, 0.072f),
                    Triple(0.64f, 0.32f, 0.060f),
                )
                waveSpecs.forEach { (yFrac, xInset, strokeFrac) ->
                    val y = h * yFrac
                    val path = Path().apply {
                        moveTo(w * xInset, y)
                        quadraticTo(
                            w * 0.50f,
                            y - h * 0.11f,
                            w * (1f - xInset + 0.02f),
                            y + h * 0.02f,
                        )
                    }
                    drawPath(
                        path = path,
                        color = strokeColor,
                        style = Stroke(width = w * strokeFrac, cap = StrokeCap.Round),
                    )
                }
            }

            MusicProvider.AppleMusic -> {
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFFFB5C74), Color(0xFFFA243C)),
                    ),
                    cornerRadius = CornerRadius(corner, corner),
                )
                val noteColor = Color.White
                // Beamed eighth-note
                val stemWidth = w * 0.075f
                val beamPath = Path().apply {
                    moveTo(w * 0.41f, h * 0.27f)
                    lineTo(w * 0.72f, h * 0.21f)
                    lineTo(w * 0.72f, h * 0.31f)
                    lineTo(w * 0.41f, h * 0.37f)
                    close()
                }
                drawPath(path = beamPath, color = noteColor)
                // Left stem
                drawLine(
                    color = noteColor,
                    start = Offset(w * 0.44f, h * 0.32f),
                    end = Offset(w * 0.44f, h * 0.67f),
                    strokeWidth = stemWidth,
                    cap = StrokeCap.Round,
                )
                // Right stem
                drawLine(
                    color = noteColor,
                    start = Offset(w * 0.69f, h * 0.26f),
                    end = Offset(w * 0.69f, h * 0.61f),
                    strokeWidth = stemWidth,
                    cap = StrokeCap.Round,
                )
                // Noteheads
                drawOval(
                    color = noteColor,
                    topLeft = Offset(w * 0.27f, h * 0.59f),
                    size = Size(w * 0.21f, h * 0.16f),
                )
                drawOval(
                    color = noteColor,
                    topLeft = Offset(w * 0.52f, h * 0.53f),
                    size = Size(w * 0.21f, h * 0.16f),
                )
            }

            MusicProvider.Tidal -> {
                drawRoundRect(
                    color = Color(0xFF0E1015),
                    cornerRadius = CornerRadius(corner, corner),
                )
                drawRoundRect(
                    color = Color(0xFF2E3242),
                    cornerRadius = CornerRadius(corner, corner),
                    style = Stroke(width = w * 0.035f),
                )
                val r = w * 0.095f
                val centers = listOf(
                    Offset(w * 0.28f, h * 0.39f),
                    Offset(w * 0.50f, h * 0.39f),
                    Offset(w * 0.72f, h * 0.39f),
                    Offset(w * 0.50f, h * 0.61f),
                )
                centers.forEach { c ->
                    val diamond = Path().apply {
                        moveTo(c.x, c.y - r)
                        lineTo(c.x + r, c.y)
                        lineTo(c.x, c.y + r)
                        lineTo(c.x - r, c.y)
                        close()
                    }
                    drawPath(path = diamond, color = Color.White)
                }
            }

            MusicProvider.YouTube -> {
                drawRoundRect(
                    color = Color(0xFFFF0000),
                    cornerRadius = CornerRadius(corner, corner),
                )
                // White inner ring
                drawCircle(
                    color = Color.White,
                    radius = w * 0.29f,
                    center = Offset(w * 0.5f, h * 0.5f),
                    style = Stroke(width = w * 0.06f),
                )
                // Centered play triangle
                val play = Path().apply {
                    moveTo(w * 0.43f, h * 0.37f)
                    lineTo(w * 0.63f, h * 0.50f)
                    lineTo(w * 0.43f, h * 0.63f)
                    close()
                }
                drawPath(path = play, color = Color.White)
            }
        }
    }
}

@Composable
private fun LibraryTrackRow(
    track: Track,
    isDownloaded: Boolean,
    playlists: List<Playlist>,
    onClick: () -> Unit,
    onToggleDownload: () -> Unit,
    onAddToPlaylist: (String, Track) -> Unit,
) {
    var showPlaylistMenu by remember { mutableStateOf(false) }
    val provider = remember(track.id, track.sourceId) { detectTrackProvider(track) }
    val sourceTag = when {
        isLocalTrack(track) -> "Local"
        isDownloaded && provider != null -> "${provider.displayName} • Cached"
        isDownloaded -> "Cached"
        provider != null -> provider.displayName
        else -> "Stream"
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TrackArtwork(
                coverUrl = track.coverUrl,
                title = track.title,
                size = 44.dp,
                shape = RoundedCornerShape(10.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${track.artist} • $sourceTag",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { showPlaylistMenu = true },
                ) {
                    Text(
                        text = "+ Playlist",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
                DropdownMenu(
                    expanded = showPlaylistMenu,
                    onDismissRequest = { showPlaylistMenu = false },
                ) {
                    if (playlists.isEmpty()) {
                        DropdownMenuItem(
                            text = { Text("No playlists yet") },
                            onClick = { showPlaylistMenu = false },
                            enabled = false,
                        )
                    } else {
                        playlists.forEach { playlist ->
                            DropdownMenuItem(
                                text = { Text("${playlist.name} (${playlist.trackCount})") },
                                onClick = {
                                    onAddToPlaylist(playlist.id, track)
                                    showPlaylistMenu = false
                                },
                            )
                        }
                    }
                }
            }
            if (!isLocalTrack(track)) {
                Surface(
                    shape = CircleShape,
                    color = if (isDownloaded) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onToggleDownload),
                ) {
                    Text(
                        text = if (isDownloaded) "✓ Saved" else "↓ Save",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = if (isDownloaded) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
            Text(
                text = formatDurationMs(track.durationMs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LibraryPlaylistRow(playlist: Playlist) {
    val provider = remember(playlist.id, playlist.sourceUrl) { detectPlaylistProvider(playlist) }
    val subtitle = buildString {
        if (!playlist.description.isNullOrBlank()) {
            append(playlist.description)
            append(" • ")
        }
        append("${playlist.trackCount} tracks")
        if (provider != null) {
            append(" • ${provider.displayName}")
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
            ) {
                if (provider != null) {
                    ProviderBrandIcon(provider = provider, size = 28.dp)
                } else {
                    FlaticonIcon(
                        icon = SoftifyIcon.Library,
                        contentDescription = playlist.name,
                        size = 22.dp,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ProfileQuickSheetContent(
    state: SoftifyUiState,
    onOpenImport: () -> Unit,
    onOpenScan: () -> Unit,
    onExportM3u8: () -> Unit,
) {
    val totalTracks = state.libraryTracks.size
    val likedTracks = remember(state.libraryTracks) { state.libraryTracks.count { it.isLiked } }
    val localTracks = remember(state.libraryTracks) { state.libraryTracks.count { isLocalTrack(it) } }
    val initials = remember(state.username) {
        state.username
            .trim()
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifBlank { "S" }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MdSpacing.md, vertical = MdSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(MdSpacing.sm),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(52.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = initials,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Column {
                Text(
                    text = state.username,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "USR#${state.profileCardNumber}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ProfileStatPill(label = "Tracks", value = "$totalTracks", modifier = Modifier.weight(1f))
            ProfileStatPill(label = "Liked", value = "$likedTracks", modifier = Modifier.weight(1f))
            ProfileStatPill(label = "Local", value = "$localTracks", modifier = Modifier.weight(1f))
            ProfileStatPill(label = "Playlists", value = "${state.playlists.size}", modifier = Modifier.weight(1f))
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = onOpenImport,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Import Playlist URL")
            }
            OutlinedButton(
                onClick = onOpenScan,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Scan Local Music Folder")
            }
            OutlinedButton(
                onClick = onExportM3u8,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Export Library as M3U8")
            }
        }

        Spacer(modifier = Modifier.height(MdSpacing.sm))
    }
}

@Composable
private fun ProfileStatPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
