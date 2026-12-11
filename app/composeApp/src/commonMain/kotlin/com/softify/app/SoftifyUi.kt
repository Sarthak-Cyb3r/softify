package com.softify.app

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueuePlayNext
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class NavRoute(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Default.Home),
    Search("Search", Icons.Default.Search),
    Library("Library", Icons.Default.LibraryMusic),
    Diagnostics("Diagnostics", Icons.Default.BugReport),
    Settings("Settings", Icons.Default.Settings),
}

@Composable
fun SoftifyUi(client: CoreClient) {
    val state by client.state.collectAsState()
    var route by remember { mutableStateOf(NavRoute.Home) }
    var selectedPlaylist by remember { mutableStateOf<UiPlaylistSummary?>(null) }
    var showNowPlaying by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }

    SoftifyTheme {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(SoftifyTokens.Surface)
        ) {
            val isDesktop = maxWidth >= 840.dp

            if (isDesktop) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        DesktopSidebar(
                            active = route,
                            state = state,
                            onSelect = {
                                selectedPlaylist = null
                                route = it
                            }
                        )
                        Box(modifier = Modifier.weight(1f).fillMaxHeight().padding(24.dp)) {
                            MainContentRouter(
                                route = route,
                                state = state,
                                client = client,
                                selectedPlaylist = selectedPlaylist,
                                onOpenPlaylist = { selectedPlaylist = it },
                                onClosePlaylist = { selectedPlaylist = null },
                                onOpenDiagnostics = { route = NavRoute.Diagnostics },
                                onOpenQueue = { showQueueSheet = true },
                                onOpenLyrics = { showLyrics = true },
                            )
                        }
                    }
                    DesktopPlayerBar(
                        state = state,
                        client = client,
                        onOpenNowPlaying = { showNowPlaying = true },
                        onOpenQueue = { showQueueSheet = true },
                        onOpenLyrics = { showLyrics = true },
                    )
                }
            } else {
                Scaffold(
                    containerColor = SoftifyTokens.Surface,
                    bottomBar = {
                        Column {
                            MobileFloatingMiniPlayer(
                                state = state,
                                client = client,
                                onClick = { showNowPlaying = true },
                            )
                            NavigationBar(containerColor = SoftifyTokens.SurfaceContainer) {
                                listOf(NavRoute.Home, NavRoute.Search, NavRoute.Library, NavRoute.Settings).forEach { item ->
                                    NavigationBarItem(
                                        selected = route == item,
                                        onClick = {
                                            selectedPlaylist = null
                                            route = item
                                        },
                                        icon = { Icon(item.icon, contentDescription = item.label) },
                                        label = { Text(item.label) }
                                    )
                                }
                            }
                        }
                    }
                ) { padding ->
                    Box(modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp, vertical = 16.dp)) {
                        MainContentRouter(
                            route = route,
                            state = state,
                            client = client,
                            selectedPlaylist = selectedPlaylist,
                            onOpenPlaylist = { selectedPlaylist = it },
                            onClosePlaylist = { selectedPlaylist = null },
                            onOpenDiagnostics = { route = NavRoute.Diagnostics },
                            onOpenQueue = { showQueueSheet = true },
                            onOpenLyrics = { showLyrics = true },
                        )
                    }
                }
            }

            if (showNowPlaying) {
                NowPlayingOverlay(
                    state = state,
                    client = client,
                    onDismiss = { showNowPlaying = false },
                    onOpenQueue = { showQueueSheet = true },
                    onOpenLyrics = { showLyrics = true },
                )
            }

            if (showLyrics) {
                LyricsOverlay(
                    state = state,
                    client = client,
                    onDismiss = { showLyrics = false },
                )
            }

            if (showQueueSheet) {
                QueueOverlay(
                    state = state,
                    client = client,
                    onDismiss = { showQueueSheet = false },
                )
            }
        }
    }
}

@Composable
private fun DesktopSidebar(active: NavRoute, state: UiState, onSelect: (NavRoute) -> Unit) {
    Column(
        modifier = Modifier
            .width(240.dp)
            .fillMaxHeight()
            .background(SoftifyTokens.SurfaceContainer)
            .border(1.dp, SoftifyTokens.OutlineVariant)
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
            ) {
                Surface(
                    color = SoftifyTokens.Primary,
                    shape = CircleShape,
                    modifier = Modifier.size(32.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = SoftifyTokens.OnPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Text(
                    "Softify",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = SoftifyTokens.OnSurface,
                )
            }
            Spacer(Modifier.height(16.dp))
            NavRoute.entries.forEachIndexed { index, item ->
                if (index == 3) {
                    HorizontalDivider(color = SoftifyTokens.OutlineVariant, modifier = Modifier.padding(vertical = 8.dp))
                }
                val selected = active == item
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(SoftifyTokens.RadiusMd))
                        .background(if (selected) SoftifyTokens.SurfaceContainerHigh else Color.Transparent)
                        .clickable { onSelect(item) }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Icon(
                        item.icon,
                        contentDescription = item.label,
                        tint = if (selected) SoftifyTokens.Primary else SoftifyTokens.OnSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        item.label,
                        color = if (selected) SoftifyTokens.OnSurface else SoftifyTokens.OnSurfaceVariant,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        fontSize = 14.sp
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
        }

        Surface(
            color = SoftifyTokens.SurfaceContainerHigh,
            shape = RoundedCornerShape(SoftifyTokens.RadiusMd),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, SoftifyTokens.OutlineVariant, RoundedCornerShape(SoftifyTokens.RadiusMd))
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val f = state.format
                Text(
                    text = if (f != null) {
                        "${f.outputDevice.uppercase()} · ${f.outputSampleRateHz / 1000.0} kHz"
                    } else {
                        "AUDIO ENGINE · READY"
                    },
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = SoftifyTokens.OnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (f != null) {
                        "f32 PCM · ${f.codec.uppercase()} ${f.bitrateKbps ?: 0} kbps"
                    } else {
                        "f32 PCM · Low Latency"
                    },
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = SoftifyTokens.OnSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MainContentRouter(
    route: NavRoute,
    state: UiState,
    client: CoreClient,
    selectedPlaylist: UiPlaylistSummary?,
    onOpenPlaylist: (UiPlaylistSummary) -> Unit,
    onClosePlaylist: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenLyrics: () -> Unit,
) {
    if (selectedPlaylist != null) {
        PlaylistDetailScreen(
            playlist = selectedPlaylist,
            client = client,
            onBack = onClosePlaylist,
        )
        return
    }

    when (route) {
        NavRoute.Home -> HomeScreen(
            state = state,
            client = client,
            onOpenQueue = onOpenQueue,
            onOpenLyrics = onOpenLyrics,
        )
        NavRoute.Search -> SearchScreen(state = state, client = client)
        NavRoute.Library -> LibraryScreen(state = state, client = client, onOpenPlaylist = onOpenPlaylist)
        NavRoute.Settings -> SettingsScreen(state = state, client = client, onOpenDiagnostics = onOpenDiagnostics)
        NavRoute.Diagnostics -> DiagnosticsScreen(state = state)
    }
}

@Composable
private fun HomeScreen(
    state: UiState,
    client: CoreClient,
    onOpenQueue: () -> Unit,
    onOpenLyrics: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var homeFilter by remember { mutableStateOf("All") }
    val heroTrack = state.currentTrack ?: state.history.firstOrNull() ?: state.favorites.firstOrNull()
    val upcoming = state.queue.drop((state.queueIndex ?: -1) + 1)
    val recommended = remember(upcoming, state.favorites, state.history) {
        (upcoming + state.favorites + state.history)
            .distinctBy { "${it.provider}:${it.id}" }
            .take(12)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Listen Now", style = MaterialTheme.typography.headlineLarge, color = SoftifyTokens.OnSurface)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("All", "Recent", "Favorites", "Queue").forEach { chip ->
                        FilterChip(
                            selected = homeFilter == chip,
                            onClick = { homeFilter = chip },
                            shape = CircleShape,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SoftifyTokens.Primary,
                                selectedLabelColor = SoftifyTokens.OnPrimary,
                                containerColor = SoftifyTokens.SurfaceContainerHigh,
                                labelColor = SoftifyTokens.OnSurfaceVariant
                            ),
                            label = { Text(chip) }
                        )
                    }
                }
            }
        }

        item {
            Surface(
                color = SoftifyTokens.SurfaceContainer,
                shape = RoundedCornerShape(SoftifyTokens.RadiusLg),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, SoftifyTokens.OutlineVariant, RoundedCornerShape(SoftifyTokens.RadiusLg))
            ) {
                Row(
                    modifier = Modifier.padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    ArtworkImage(
                        url = heroTrack?.artworkUrl,
                        seed = heroTrack?.title ?: "Softify",
                        size = 132.dp,
                        cornerRadius = SoftifyTokens.RadiusLg
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                color = SoftifyTokens.PrimaryContainer,
                                shape = CircleShape,
                                modifier = Modifier.border(1.dp, SoftifyTokens.OutlineVariant, CircleShape)
                            ) {
                                Text(
                                    "QUICK PICK",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SoftifyTokens.OnPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            heroTrack?.durationMs?.let { dur ->
                                Text(
                                    formatMs(dur),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = SoftifyTokens.OnSurfaceVariant
                                )
                            }
                        }
                        Text(
                            heroTrack?.title ?: "Ready to stream",
                            style = MaterialTheme.typography.headlineMedium,
                            color = SoftifyTokens.OnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            if (heroTrack != null) {
                                listOfNotNull(heroTrack.artist, heroTrack.album).joinToString(" · ")
                            } else {
                                "Search JioSaavn or YouTube Music to start playback"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = SoftifyTokens.OnSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (heroTrack != null) {
                            Spacer(Modifier.height(2.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Button(
                                    onClick = { scope.launch(Dispatchers.IO) { client.play(heroTrack) } },
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SoftifyTokens.Primary,
                                        contentColor = SoftifyTokens.OnPrimary
                                    )
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Play Now", fontWeight = FontWeight.SemiBold)
                                }
                                OutlinedButton(
                                    onClick = onOpenQueue,
                                    shape = CircleShape,
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, modifier = Modifier.size(16.dp), tint = SoftifyTokens.OnSurface)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Queue", color = SoftifyTokens.OnSurface)
                                }
                                IconButton(onClick = onOpenLyrics, enabled = state.currentTrack != null) {
                                    Icon(Icons.Default.Lyrics, contentDescription = "Lyrics", tint = SoftifyTokens.OnSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }

        if ((homeFilter == "All" || homeFilter == "Recent") && state.history.isNotEmpty()) {
            item {
                Text("Recently Played", style = MaterialTheme.typography.titleLarge, color = SoftifyTokens.OnSurface)
                Spacer(Modifier.height(12.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(
                        state.history.distinctBy { "${it.provider}:${it.id}" }.take(12),
                        key = { idx, t -> "hist-$idx-${t.provider}-${t.id}" }
                    ) { _, track ->
                        Column(
                            modifier = Modifier
                                .width(148.dp)
                                .clip(RoundedCornerShape(SoftifyTokens.RadiusLg))
                                .background(SoftifyTokens.SurfaceContainer)
                                .border(1.dp, SoftifyTokens.OutlineVariant, RoundedCornerShape(SoftifyTokens.RadiusLg))
                                .clickable { scope.launch(Dispatchers.IO) { client.play(track) } }
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ArtworkImage(
                                url = track.artworkUrl,
                                seed = track.title,
                                size = 124.dp,
                                cornerRadius = SoftifyTokens.RadiusMd
                            )
                            Text(track.title, style = MaterialTheme.typography.titleMedium, color = SoftifyTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, style = MaterialTheme.typography.bodySmall, color = SoftifyTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        if (recommended.isNotEmpty()) {
            item {
                Text("Recommended For You", style = MaterialTheme.typography.titleLarge, color = SoftifyTokens.OnSurface)
                Spacer(Modifier.height(12.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(recommended, key = { "rec-${it.provider}-${it.id}" }) { track ->
                        Column(
                            modifier = Modifier
                                .width(148.dp)
                                .clip(RoundedCornerShape(SoftifyTokens.RadiusLg))
                                .background(SoftifyTokens.SurfaceContainer)
                                .border(1.dp, SoftifyTokens.OutlineVariant, RoundedCornerShape(SoftifyTokens.RadiusLg))
                                .clickable { scope.launch(Dispatchers.IO) { client.play(track) } }
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ArtworkImage(
                                url = track.artworkUrl,
                                seed = track.title,
                                size = 124.dp,
                                cornerRadius = SoftifyTokens.RadiusMd
                            )
                            Text(track.title, style = MaterialTheme.typography.titleMedium, color = SoftifyTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, style = MaterialTheme.typography.bodySmall, color = SoftifyTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        if (state.favorites.isNotEmpty()) {
            item {
                Text("Favorites", style = MaterialTheme.typography.titleLarge, color = SoftifyTokens.OnSurface)
            }
            items(state.favorites.take(10), key = { "fav-home-${it.provider}-${it.id}" }) { track ->
                TrackRow(track = track, isFavorite = true, client = client)
                HorizontalDivider(color = SoftifyTokens.OutlineVariant)
            }
        }
    }
}

@Composable
private fun SearchScreen(state: UiState, client: CoreClient) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<UiTrack>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("All") }
    val scope = rememberCoroutineScope()
    val favIds = remember(state.favorites) { state.favorites.map { "${it.provider}:${it.id}" }.toSet() }

    Column(modifier = Modifier.fillMaxSize()) {
        Text("Search", style = MaterialTheme.typography.headlineLarge, color = SoftifyTokens.OnSurface)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Tracks, artists, albums") },
                singleLine = true,
                shape = RoundedCornerShape(SoftifyTokens.RadiusMd),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(10.dp))
            Button(
                enabled = !searching && query.isNotBlank(),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = SoftifyTokens.Primary,
                    contentColor = SoftifyTokens.OnPrimary
                ),
                onClick = {
                    searching = true
                    scope.launch {
                        results = withContext(Dispatchers.IO) { client.search(query, 25) }
                        searching = false
                    }
                }
            ) {
                Text(if (searching) "Searching" else "Search", fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("All", "JioSaavn", "YT Music").forEach { chip ->
                val selected = filter == chip
                FilterChip(
                    selected = selected,
                    onClick = { filter = chip },
                    shape = CircleShape,
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SoftifyTokens.Primary,
                        selectedLabelColor = SoftifyTokens.OnPrimary,
                        containerColor = SoftifyTokens.SurfaceContainerHigh,
                        labelColor = SoftifyTokens.OnSurfaceVariant
                    ),
                    label = { Text(chip) }
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        val filtered = remember(results, filter) {
            when (filter) {
                "JioSaavn" -> results.filter { it.provider == "jiosaavn" }
                "YT Music" -> results.filter { it.provider == "ytmusic" }
                else -> results
            }
        }

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            itemsIndexed(filtered, key = { idx, t -> "sr-$idx-${t.provider}:${t.id}" }) { _, track ->
                TrackRow(
                    track = track,
                    isFavorite = "${track.provider}:${track.id}" in favIds,
                    client = client
                )
                HorizontalDivider(color = SoftifyTokens.OutlineVariant)
            }
        }
    }
}

@Composable
private fun LibraryScreen(
    state: UiState,
    client: CoreClient,
    onOpenPlaylist: (UiPlaylistSummary) -> Unit,
) {
    var tab by remember { mutableStateOf(0) }
    var newPlaylistName by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val favIds = remember(state.favorites) { state.favorites.map { "${it.provider}:${it.id}" }.toSet() }

    Column(modifier = Modifier.fillMaxSize()) {
        Text("Library", style = MaterialTheme.typography.headlineLarge, color = SoftifyTokens.OnSurface)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Playlists", "Likes", "History").forEachIndexed { idx, label ->
                FilterChip(
                    selected = tab == idx,
                    onClick = { tab = idx },
                    shape = CircleShape,
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SoftifyTokens.Primary,
                        selectedLabelColor = SoftifyTokens.OnPrimary,
                        containerColor = SoftifyTokens.SurfaceContainerHigh,
                        labelColor = SoftifyTokens.OnSurfaceVariant
                    ),
                    label = { Text(label) }
                )
            }
        }
        Spacer(Modifier.height(16.dp))

        when (tab) {
            0 -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newPlaylistName,
                        onValueChange = { newPlaylistName = it },
                        placeholder = { Text("New playlist name") },
                        singleLine = true,
                        shape = RoundedCornerShape(SoftifyTokens.RadiusMd),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = newPlaylistName.isNotBlank(),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SoftifyTokens.Primary,
                            contentColor = SoftifyTokens.OnPrimary
                        ),
                        onClick = {
                            val name = newPlaylistName.trim()
                            newPlaylistName = ""
                            scope.launch(Dispatchers.IO) { client.createPlaylist(name) }
                        }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Create")
                    }
                }
                Spacer(Modifier.height(12.dp))
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(state.playlists, key = { it.id }) { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenPlaylist(pl) }
                                .padding(vertical = 12.dp, horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(pl.name, style = MaterialTheme.typography.titleMedium, color = SoftifyTokens.OnSurface)
                                Text("${pl.trackCount} tracks", style = MaterialTheme.typography.bodySmall, color = SoftifyTokens.OnSurfaceVariant)
                            }
                        }
                        HorizontalDivider(color = SoftifyTokens.OutlineVariant)
                    }
                }
            }
            1 -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(state.favorites, key = { "fav-${it.provider}:${it.id}" }) { track ->
                        TrackRow(track = track, isFavorite = true, client = client)
                        HorizontalDivider(color = SoftifyTokens.OutlineVariant)
                    }
                }
            }
            else -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(state.history, key = { idx, t -> "h-$idx-${t.provider}:${t.id}" }) { _, track ->
                        TrackRow(
                            track = track,
                            isFavorite = "${track.provider}:${track.id}" in favIds,
                            client = client
                        )
                        HorizontalDivider(color = SoftifyTokens.OutlineVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistDetailScreen(
    playlist: UiPlaylistSummary,
    client: CoreClient,
    onBack: () -> Unit,
) {
    val tracks = remember(playlist.id, playlist.trackCount) { client.playlistTracks(playlist.id) }
    val scope = rememberCoroutineScope()

    Column(modifier = Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = SoftifyTokens.OnSurface)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(playlist.name, style = MaterialTheme.typography.headlineMedium, color = SoftifyTokens.OnSurface)
                Text("${tracks.size} tracks", style = MaterialTheme.typography.bodySmall, color = SoftifyTokens.OnSurfaceVariant)
            }
            if (tracks.isNotEmpty()) {
                Button(
                    onClick = { scope.launch(Dispatchers.IO) { client.play(tracks.first()) } },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = SoftifyTokens.Primary, contentColor = SoftifyTokens.OnPrimary)
                ) {
                    Text("Play")
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            itemsIndexed(tracks, key = { i, t -> "pl-$i-${t.provider}:${t.id}" }) { _, t ->
                TrackRow(track = t, isFavorite = false, client = client)
                HorizontalDivider(color = SoftifyTokens.OutlineVariant)
            }
        }
    }
}

@Composable
private fun TrackRow(track: UiTrack, isFavorite: Boolean, client: CoreClient) {
    val scope = rememberCoroutineScope()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { scope.launch(Dispatchers.IO) { client.play(track) } }
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ArtworkImage(url = track.artworkUrl, seed = track.title, size = 44.dp, cornerRadius = SoftifyTokens.RadiusMd)
        Column(modifier = Modifier.weight(1f)) {
            Text(track.title, style = MaterialTheme.typography.titleMedium, color = SoftifyTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, style = MaterialTheme.typography.bodySmall, color = SoftifyTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Surface(
            color = SoftifyTokens.PrimaryContainer,
            shape = CircleShape,
            modifier = Modifier.border(1.dp, SoftifyTokens.OutlineVariant, CircleShape)
        ) {
            Text(
                track.provider.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = SoftifyTokens.OnPrimaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        IconButton(onClick = { scope.launch(Dispatchers.IO) { client.playNext(track) } }) {
            Icon(
                Icons.Default.QueuePlayNext,
                contentDescription = "Play Next",
                tint = SoftifyTokens.OnSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
        IconButton(onClick = { scope.launch(Dispatchers.IO) { client.enqueue(track) } }) {
            Icon(
                Icons.Default.PlaylistAdd,
                contentDescription = "Add to Queue",
                tint = SoftifyTokens.OnSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
        IconButton(onClick = { scope.launch(Dispatchers.IO) { client.toggleFavorite(track) } }) {
            Icon(
                if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = "Favorite",
                tint = if (isFavorite) SoftifyTokens.Primary else SoftifyTokens.OnSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun MobileFloatingMiniPlayer(state: UiState, client: CoreClient, onClick: () -> Unit) {
    val track = state.currentTrack ?: return
    val scope = rememberCoroutineScope()
    Surface(
        color = SoftifyTokens.SurfaceContainerHigh,
        shape = RoundedCornerShape(SoftifyTokens.RadiusMd),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .border(1.dp, SoftifyTokens.Outline, RoundedCornerShape(SoftifyTokens.RadiusMd))
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ArtworkImage(url = track.artworkUrl, seed = track.title, size = 40.dp, cornerRadius = SoftifyTokens.RadiusMd)
            Column(modifier = Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.titleMedium, color = SoftifyTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = MaterialTheme.typography.bodySmall, color = SoftifyTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = {
                scope.launch(Dispatchers.IO) {
                    if (state.status == "Playing") client.pause() else client.resume()
                }
            }) {
                Icon(
                    if (state.status == "Playing") Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play or Pause",
                    tint = SoftifyTokens.Primary
                )
            }
        }
    }
}

@Composable
private fun DesktopPlayerBar(
    state: UiState,
    client: CoreClient,
    onOpenNowPlaying: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenLyrics: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val track = state.currentTrack

    Surface(
        color = SoftifyTokens.SurfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, SoftifyTokens.OutlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.width(280.dp).clickable(enabled = track != null) { onOpenNowPlaying() }
            ) {
                ArtworkImage(url = track?.artworkUrl, seed = track?.title ?: "Softify", size = 48.dp, cornerRadius = SoftifyTokens.RadiusMd)
                Column(modifier = Modifier.weight(1f)) {
                    Text(track?.title ?: "Nothing playing", style = MaterialTheme.typography.titleMedium, color = SoftifyTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track?.artist ?: state.status, style = MaterialTheme.typography.bodySmall, color = SoftifyTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = { scope.launch(Dispatchers.IO) { client.prev() } }) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = SoftifyTokens.OnSurface)
                    }
                    Surface(
                        color = SoftifyTokens.Primary,
                        shape = CircleShape,
                        modifier = Modifier.size(38.dp).clickable {
                            scope.launch(Dispatchers.IO) {
                                if (state.status == "Playing") client.pause() else client.resume()
                            }
                        }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                if (state.status == "Playing") Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play or Pause",
                                tint = SoftifyTokens.OnPrimary
                            )
                        }
                    }
                    IconButton(onClick = { scope.launch(Dispatchers.IO) { client.next() } }) {
                        Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = SoftifyTokens.OnSurface)
                    }
                }
                val dur = (state.durationMs ?: 0L).coerceAtLeast(1L).toFloat()
                Slider(
                    value = state.positionMs.toFloat().coerceIn(0f, dur),
                    valueRange = 0f..dur,
                    onValueChange = { pos -> scope.launch(Dispatchers.IO) { client.seek(pos.toLong()) } },
                    colors = SliderDefaults.colors(
                        thumbColor = SoftifyTokens.Primary,
                        activeTrackColor = SoftifyTokens.Primary,
                        inactiveTrackColor = SoftifyTokens.Outline
                    ),
                    modifier = Modifier.height(18.dp).fillMaxWidth(0.75f)
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.format?.let { f ->
                    val badge = "${f.bitrateKbps ?: 0} ${f.codec.uppercase()}"
                    Surface(
                        color = SoftifyTokens.PrimaryContainer,
                        shape = CircleShape,
                        modifier = Modifier.border(1.dp, SoftifyTokens.OutlineVariant, CircleShape)
                    ) {
                        Text(badge, style = MaterialTheme.typography.labelMedium, color = SoftifyTokens.OnPrimaryContainer, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                    }
                }
                IconButton(onClick = onOpenLyrics, enabled = track != null) {
                    Icon(
                        Icons.Default.Lyrics,
                        contentDescription = "Lyrics",
                        tint = if (state.lyrics != null) SoftifyTokens.Primary else SoftifyTokens.OnSurfaceVariant
                    )
                }
                IconButton(onClick = onOpenQueue) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Queue", tint = SoftifyTokens.OnSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun NowPlayingOverlay(
    state: UiState,
    client: CoreClient,
    onDismiss: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenLyrics: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val track = state.currentTrack
    var skin by remember { mutableStateOf("Flagship") }
    val favIds = remember(state.favorites) { state.favorites.map { "${it.provider}:${it.id}" }.toSet() }
    val isFav = track != null && "${track.provider}:${track.id}" in favIds
    val upNext = state.queue.getOrNull((state.queueIndex ?: -1) + 1)

    Surface(color = SoftifyTokens.Surface, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isDesktop = maxWidth >= 840.dp
            ArtworkBackdrop(
                url = track?.artworkUrl,
                seed = track?.title ?: "Softify",
                reduceEffects = state.reduceEffects,
                modifier = Modifier.fillMaxSize()
            )

            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(
                            color = SoftifyTokens.SurfaceContainer.copy(alpha = 0.85f),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(40.dp)
                                .border(1.dp, SoftifyTokens.OutlineVariant, CircleShape)
                                .clickable { onDismiss() }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Close", tint = SoftifyTokens.OnSurface)
                            }
                        }

                        if (isDesktop) {
                            Surface(
                                color = SoftifyTokens.SurfaceContainer.copy(alpha = 0.85f),
                                shape = CircleShape,
                                modifier = Modifier.border(1.dp, SoftifyTokens.OutlineVariant, CircleShape)
                            ) {
                                Row(
                                    modifier = Modifier.padding(4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    listOf("Flagship", "Turntable", "Cassette", "Click-Wheel", "Minimal").forEach { mode ->
                                        val selected = skin == mode
                                        Surface(
                                            color = if (selected) SoftifyTokens.Primary else Color.Transparent,
                                            shape = CircleShape,
                                            modifier = Modifier.clickable { skin = mode }
                                        ) {
                                            Text(
                                                mode,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (selected) SoftifyTokens.OnPrimary else SoftifyTokens.OnSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.format?.let { f ->
                            Surface(
                                color = SoftifyTokens.PrimaryContainer,
                                shape = CircleShape,
                                modifier = Modifier.border(1.dp, SoftifyTokens.Outline, CircleShape)
                            ) {
                                Text(
                                    "${f.bitrateKbps ?: 0} kbps ${f.codec.uppercase()}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SoftifyTokens.OnPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                        IconButton(onClick = onOpenLyrics, enabled = track != null) {
                            Icon(
                                Icons.Default.Lyrics,
                                contentDescription = "Lyrics",
                                tint = if (state.lyrics != null) SoftifyTokens.Primary else SoftifyTokens.OnSurface
                            )
                        }
                        IconButton(onClick = onOpenQueue) {
                            Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Queue", tint = SoftifyTokens.OnSurface)
                        }
                    }
                }

                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(32.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        PlayerSkinStage(
                            skin = skin,
                            track = track,
                            status = state.status,
                            positionMs = state.positionMs,
                            reduceEffects = state.reduceEffects,
                            onPrev = { scope.launch(Dispatchers.IO) { client.prev() } },
                            onNext = { scope.launch(Dispatchers.IO) { client.next() } },
                            onPlayPause = {
                                scope.launch(Dispatchers.IO) {
                                    if (state.status == "Playing") client.pause() else client.resume()
                                }
                            }
                        )

                        Spacer(Modifier.height(24.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(0.88f),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    track?.title ?: "Nothing playing",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = SoftifyTokens.OnSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    track?.artist ?: "-",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SoftifyTokens.OnSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (track != null) {
                                IconButton(onClick = { scope.launch(Dispatchers.IO) { client.toggleFavorite(track) } }) {
                                    Icon(
                                        if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                        contentDescription = "Favorite",
                                        tint = if (isFav) SoftifyTokens.Primary else SoftifyTokens.OnSurfaceVariant
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        val dur = (state.durationMs ?: 0L).coerceAtLeast(1L).toFloat()
                        Slider(
                            value = state.positionMs.toFloat().coerceIn(0f, dur),
                            valueRange = 0f..dur,
                            onValueChange = { pos -> scope.launch(Dispatchers.IO) { client.seek(pos.toLong()) } },
                            colors = SliderDefaults.colors(
                                thumbColor = SoftifyTokens.Primary,
                                activeTrackColor = SoftifyTokens.Primary,
                                inactiveTrackColor = SoftifyTokens.Outline
                            ),
                            modifier = Modifier.fillMaxWidth(0.88f)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(0.88f),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(formatMs(state.positionMs), style = MaterialTheme.typography.labelMedium, color = SoftifyTokens.OnSurfaceVariant)
                            Text(formatMs(state.durationMs ?: 0L), style = MaterialTheme.typography.labelMedium, color = SoftifyTokens.OnSurfaceVariant)
                        }

                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(0.88f),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { scope.launch(Dispatchers.IO) { client.toggleShuffle() } }) {
                                Icon(Icons.Default.Shuffle, contentDescription = "Shuffle", tint = if (state.shuffle) SoftifyTokens.Primary else SoftifyTokens.OnSurfaceMuted)
                            }
                            IconButton(onClick = { scope.launch(Dispatchers.IO) { client.prev() } }) {
                                Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = SoftifyTokens.OnSurface, modifier = Modifier.size(32.dp))
                            }
                            Surface(
                                color = SoftifyTokens.Primary,
                                shape = CircleShape,
                                modifier = Modifier.size(64.dp).clickable {
                                    scope.launch(Dispatchers.IO) {
                                        if (state.status == "Playing") client.pause() else client.resume()
                                    }
                                }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        if (state.status == "Playing") Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = "Play or Pause",
                                        tint = SoftifyTokens.OnPrimary,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                            IconButton(onClick = { scope.launch(Dispatchers.IO) { client.next() } }) {
                                Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = SoftifyTokens.OnSurface, modifier = Modifier.size(32.dp))
                            }
                            IconButton(onClick = { scope.launch(Dispatchers.IO) { client.cycleRepeat() } }) {
                                Icon(
                                    if (state.repeatMode == "one") Icons.Default.RepeatOne else Icons.Default.Repeat,
                                    contentDescription = "Repeat",
                                    tint = if (state.repeatMode != "off") SoftifyTokens.Primary else SoftifyTokens.OnSurfaceMuted
                                )
                            }
                        }
                    }

                    if (isDesktop) {
                        Surface(
                            color = SoftifyTokens.SurfaceContainer.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(SoftifyTokens.RadiusLg),
                            modifier = Modifier
                                .weight(0.92f)
                                .fillMaxHeight(0.86f)
                                .border(1.dp, SoftifyTokens.OutlineVariant, RoundedCornerShape(SoftifyTokens.RadiusLg))
                        ) {
                            Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Synced Lyrics", style = MaterialTheme.typography.titleMedium, color = SoftifyTokens.OnSurface)
                                    if (upNext != null) {
                                        Surface(
                                            color = SoftifyTokens.SurfaceContainerHigh,
                                            shape = CircleShape,
                                            modifier = Modifier.border(1.dp, SoftifyTokens.OutlineVariant, CircleShape)
                                        ) {
                                            Text(
                                                "Up Next: ${upNext.title}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = SoftifyTokens.OnSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(16.dp))
                                val lyr = state.lyrics
                                if (lyr == null || lyr.lines.isEmpty()) {
                                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        OutlinedButton(onClick = onOpenLyrics, shape = CircleShape, enabled = track != null) {
                                            Text("Open Lyrics View", color = SoftifyTokens.OnSurface)
                                        }
                                    }
                                } else {
                                    val panelState = rememberLazyListState()
                                    val activeIdx = remember(lyr, state.positionMs) {
                                        if (!lyr.isSynced) -1 else {
                                            val eff = (state.positionMs + lyr.offsetMs).coerceAtLeast(0L)
                                            lyr.lines.indexOfLast { it.startMs <= eff }
                                        }
                                    }
                                    LaunchedEffect(activeIdx) {
                                        if (activeIdx >= 0) {
                                            panelState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0))
                                        }
                                    }
                                    LazyColumn(
                                        state = panelState,
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        itemsIndexed(lyr.lines, key = { idx, ln -> "np-lyr-$idx-${ln.startMs}" }) { idx, ln ->
                                            val active = lyr.isSynced && idx == activeIdx
                                            Text(
                                                text = ln.text.ifBlank { "..." },
                                                fontSize = if (active) 22.sp else 17.sp,
                                                lineHeight = if (active) 30.sp else 24.sp,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                color = if (active) SoftifyTokens.OnSurface else SoftifyTokens.OnSurfaceMuted,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable(enabled = lyr.isSynced) {
                                                        scope.launch(Dispatchers.IO) { client.seek(ln.startMs) }
                                                    }
                                                    .padding(vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerSkinStage(
    skin: String,
    track: UiTrack?,
    status: String,
    positionMs: Long,
    reduceEffects: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onPlayPause: () -> Unit,
) {
    when (skin) {
        "Turntable" -> {
            val angle = if (status == "Playing" && !reduceEffects) {
                val inf = rememberInfiniteTransition()
                val rot by inf.animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart)
                )
                rot
            } else 0f
            Box(
                modifier = Modifier.size(260.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize().graphicsLayer { rotationZ = angle }) {
                    drawCircle(color = Color(0xFF0E1118))
                    listOf(0.45f, 0.39f, 0.33f, 0.27f).forEach { r ->
                        drawCircle(
                            color = Color(0x28F4F6FA),
                            radius = size.minDimension * r,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f)
                        )
                    }
                }
                ArtworkImage(
                    url = track?.artworkUrl,
                    seed = track?.title ?: "Softify",
                    size = 104.dp,
                    cornerRadius = 52.dp,
                    modifier = Modifier.graphicsLayer { rotationZ = angle }
                )
            }
        }
        "Cassette" -> {
            Surface(
                color = SoftifyTokens.SurfaceContainerHigh,
                shape = RoundedCornerShape(SoftifyTokens.RadiusLg),
                modifier = Modifier
                    .width(300.dp)
                    .height(190.dp)
                    .border(1.dp, SoftifyTokens.Outline, RoundedCornerShape(SoftifyTokens.RadiusLg))
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("SIDE A · SOFTIFY C-90", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = SoftifyTokens.OnSurfaceVariant)
                        Text("TYPE IV METAL", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = SoftifyTokens.Primary)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(SoftifyTokens.RadiusMd))
                            .background(SoftifyTokens.Surface)
                            .border(1.dp, SoftifyTokens.OutlineVariant, RoundedCornerShape(SoftifyTokens.RadiusMd))
                            .padding(horizontal = 24.dp, vertical = 18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.size(34.dp).clip(CircleShape).border(3.dp, SoftifyTokens.OnSurfaceVariant, CircleShape))
                        Text(formatMs(positionMs), fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = SoftifyTokens.OnSurface)
                        Box(modifier = Modifier.size(34.dp).clip(CircleShape).border(3.dp, SoftifyTokens.OnSurfaceVariant, CircleShape))
                    }
                    Text(
                        track?.title ?: "No Tape Loaded",
                        style = MaterialTheme.typography.titleMedium,
                        color = SoftifyTokens.OnSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        "Click-Wheel" -> {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Surface(
                    color = SoftifyTokens.SurfaceContainer,
                    shape = RoundedCornerShape(SoftifyTokens.RadiusMd),
                    modifier = Modifier.width(230.dp).border(1.dp, SoftifyTokens.Outline, RoundedCornerShape(SoftifyTokens.RadiusMd))
                ) {
                    Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        ArtworkImage(url = track?.artworkUrl, seed = track?.title ?: "Softify", size = 56.dp, cornerRadius = 8.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("NOW PLAYING", fontFamily = FontFamily.Monospace, fontSize = 9.sp, color = SoftifyTokens.Primary)
                            Text(track?.title ?: "-", style = MaterialTheme.typography.labelLarge, color = SoftifyTokens.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track?.artist ?: "-", style = MaterialTheme.typography.bodySmall, color = SoftifyTokens.OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .size(164.dp)
                        .clip(CircleShape)
                        .background(SoftifyTokens.SurfaceContainerHigh)
                        .border(1.dp, SoftifyTokens.Outline, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text("MENU", fontSize = 10.sp, color = SoftifyTokens.OnSurfaceVariant, modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
                    IconButton(onClick = onPrev, modifier = Modifier.align(Alignment.CenterStart).padding(start = 6.dp)) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "Prev", tint = SoftifyTokens.OnSurface)
                    }
                    IconButton(onClick = onNext, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp)) {
                        Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = SoftifyTokens.OnSurface)
                    }
                    IconButton(onClick = onPlayPause, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)) {
                        Icon(if (status == "Playing") Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = "Play/Pause", tint = SoftifyTokens.OnSurface)
                    }
                    Box(modifier = Modifier.size(56.dp).clip(CircleShape).background(SoftifyTokens.SurfaceContainer).border(1.dp, SoftifyTokens.OutlineVariant, CircleShape))
                }
            }
        }
        "Minimal" -> {
            Column(
                modifier = Modifier.width(280.dp).padding(vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    track?.album ?: "SOFTIFY AUDIO",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = SoftifyTokens.OnSurfaceVariant
                )
                ArtworkImage(url = track?.artworkUrl, seed = track?.title ?: "Softify", size = 140.dp, cornerRadius = SoftifyTokens.RadiusMd)
            }
        }
        else -> {
            ArtworkImage(url = track?.artworkUrl, seed = track?.title ?: "Softify", size = 260.dp, cornerRadius = SoftifyTokens.RadiusLg)
        }
    }
}

@Composable
private fun QueueOverlay(state: UiState, client: CoreClient, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    Surface(color = SoftifyTokens.Surface, modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Queue (${state.queue.size})", style = MaterialTheme.typography.headlineMedium, color = SoftifyTokens.OnSurface)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { scope.launch(Dispatchers.IO) { client.clearQueue() } },
                        shape = CircleShape
                    ) {
                        Text("Clear")
                    }
                    OutlinedButton(onClick = onDismiss, shape = CircleShape) {
                        Text("Close")
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                itemsIndexed(state.queue, key = { i, t -> "q-$i-${t.provider}:${t.id}" }) { idx, track ->
                    val isCurrent = state.queueIndex == idx
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(SoftifyTokens.RadiusMd))
                            .background(if (isCurrent) SoftifyTokens.SurfaceContainerHigh else Color.Transparent)
                            .clickable { scope.launch(Dispatchers.IO) { client.play(track) } }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ArtworkImage(
                            url = track.artworkUrl,
                            seed = track.title,
                            size = 44.dp,
                            cornerRadius = SoftifyTokens.RadiusMd
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                track.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (isCurrent) SoftifyTokens.Primary else SoftifyTokens.OnSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                track.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = SoftifyTokens.OnSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isCurrent) {
                            Surface(
                                color = SoftifyTokens.PrimaryContainer,
                                shape = CircleShape,
                                modifier = Modifier.border(1.dp, SoftifyTokens.Outline, CircleShape)
                            ) {
                                Text(
                                    "NOW PLAYING",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SoftifyTokens.OnPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        } else if (state.queueIndex != null && idx > state.queueIndex) {
                            Text(
                                "#${idx - state.queueIndex}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = SoftifyTokens.OnSurfaceMuted
                            )
                        }
                    }
                    HorizontalDivider(color = SoftifyTokens.OutlineVariant)
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(state: UiState, client: CoreClient, onOpenDiagnostics: () -> Unit) {
    var qualityMode by remember { mutableStateOf("320") }
    val scope = rememberCoroutineScope()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text("Settings", style = MaterialTheme.typography.headlineLarge, color = SoftifyTokens.OnSurface)
        }
        item {
            Text("Audio Quality", style = MaterialTheme.typography.titleMedium, color = SoftifyTokens.OnSurface)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("max" to "Max Quality", "320" to "320 Preferred", "saver" to "Data Saver").forEach { (id, label) ->
                    FilterChip(
                        selected = qualityMode == id,
                        onClick = {
                            qualityMode = id
                            client.setQualityMode(id)
                        },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SoftifyTokens.Primary,
                            selectedLabelColor = SoftifyTokens.OnPrimary,
                            containerColor = SoftifyTokens.SurfaceContainerHigh,
                            labelColor = SoftifyTokens.OnSurfaceVariant
                        ),
                        label = { Text(label) }
                    )
                }
            }
            HorizontalDivider(color = SoftifyTokens.OutlineVariant, modifier = Modifier.padding(top = 12.dp))
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Reduce Effects", style = MaterialTheme.typography.titleMedium, color = SoftifyTokens.OnSurface)
                    Text("Disables ambient player backdrop blur", style = MaterialTheme.typography.bodySmall, color = SoftifyTokens.OnSurfaceVariant)
                }
                Switch(
                    checked = state.reduceEffects,
                    onCheckedChange = { enabled ->
                        scope.launch(Dispatchers.IO) { client.setReduceEffects(enabled) }
                    }
                )
            }
            HorizontalDivider(color = SoftifyTokens.OutlineVariant, modifier = Modifier.padding(top = 12.dp))
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onOpenDiagnostics() }.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Diagnostics", style = MaterialTheme.typography.titleMedium, color = SoftifyTokens.OnSurface)
                    Text("Stream telemetry, provider status, and live core logs", style = MaterialTheme.typography.bodySmall, color = SoftifyTokens.OnSurfaceVariant)
                }
                Icon(Icons.Default.BugReport, contentDescription = "Diagnostics", tint = SoftifyTokens.OnSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DiagnosticsScreen(state: UiState) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Diagnostics", style = MaterialTheme.typography.headlineLarge, color = SoftifyTokens.OnSurface)
            if (state.restoredFromBackup) {
                Text("Database restored from backup", color = SoftifyTokens.Primary, style = MaterialTheme.typography.bodySmall)
            }
            state.lastError?.let {
                Text("Last error: $it", color = SoftifyTokens.Error, style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            Surface(
                color = SoftifyTokens.SurfaceContainer,
                shape = RoundedCornerShape(SoftifyTokens.RadiusLg),
                modifier = Modifier.fillMaxWidth().border(1.dp, SoftifyTokens.OutlineVariant, RoundedCornerShape(SoftifyTokens.RadiusLg))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Stream Truthfulness", style = MaterialTheme.typography.titleMedium, color = SoftifyTokens.OnSurface)
                    val f = state.format
                    if (f == null) {
                        Text("No active stream format", style = MaterialTheme.typography.bodySmall, color = SoftifyTokens.OnSurfaceVariant)
                    } else {
                        Text("Source: ${f.codec} ${f.bitrateKbps ?: 0} kbps (${f.bitrateSource})", style = MaterialTheme.typography.labelMedium, color = SoftifyTokens.Primary)
                        Text("Sample Rate: ${f.sourceSampleRateHz} Hz -> ${f.outputSampleRateHz} Hz (resampled=${f.resampled})", style = MaterialTheme.typography.labelMedium, color = SoftifyTokens.OnSurfaceVariant)
                        Text("Decoded: f32 interleaved PCM", style = MaterialTheme.typography.labelMedium, color = SoftifyTokens.OnSurfaceVariant)
                        Text("Device: ${f.outputDevice}", style = MaterialTheme.typography.labelMedium, color = SoftifyTokens.OnSurfaceVariant)
                    }
                }
            }
        }
        item {
            Surface(
                color = SoftifyTokens.SurfaceContainer,
                shape = RoundedCornerShape(SoftifyTokens.RadiusLg),
                modifier = Modifier.fillMaxWidth().border(1.dp, SoftifyTokens.OutlineVariant, RoundedCornerShape(SoftifyTokens.RadiusLg))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Provider Results", style = MaterialTheme.typography.titleMedium, color = SoftifyTokens.OnSurface)
                    state.providerDiagnostics.forEach { d ->
                        Text(
                            "${d.providerId}: ${d.status} (${d.resultCount})${d.error?.let { " - $it" } ?: ""}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (d.error == null) SoftifyTokens.OnPrimaryContainer else SoftifyTokens.Error
                        )
                    }
                }
            }
        }
        item {
            Text("Live Core Logs", style = MaterialTheme.typography.titleMedium, color = SoftifyTokens.OnSurface)
        }
        items(state.logs.reversed()) { line ->
            Text(
                text = line,
                color = SoftifyTokens.OnSurfaceVariant,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SoftifyTokens.SurfaceContainer, RoundedCornerShape(SoftifyTokens.RadiusMd))
                    .padding(8.dp)
            )
        }
    }
}

@Composable
private fun LyricsOverlay(
    state: UiState,
    client: CoreClient,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val track = state.currentTrack
    val lyrics = state.lyrics
    val listState = rememberLazyListState()
    var showEditor by remember { mutableStateOf(false) }

    val activeIndex = remember(lyrics, state.positionMs) {
        if (lyrics == null || !lyrics.isSynced || lyrics.lines.isEmpty()) {
            -1
        } else {
            val effective = (state.positionMs + lyrics.offsetMs).coerceAtLeast(0L)
            var idx = -1
            for (i in lyrics.lines.indices) {
                if (lyrics.lines[i].startMs <= effective) {
                    idx = i
                } else {
                    break
                }
            }
            idx
        }
    }

    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0) {
            listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
        }
    }

    val shineProgress = if (!state.reduceEffects) {
        val transition = rememberInfiniteTransition()
        val anim by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            )
        )
        anim
    } else {
        0f
    }

    Surface(color = SoftifyTokens.Surface, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isDesktop = maxWidth >= 840.dp
            ArtworkBackdrop(
                url = track?.artworkUrl,
                seed = track?.title ?: "Softify",
                reduceEffects = state.reduceEffects,
                modifier = Modifier.fillMaxSize()
            )

            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        val activeSource = lyrics?.source?.lowercase() ?: ""
                        listOf("lrclib" to "LRCLIB", "betterlyrics" to "Better Lyrics", "user" to "User").forEach { (id, label) ->
                            val selected = activeSource == id
                            Surface(
                                color = if (selected) SoftifyTokens.Primary else SoftifyTokens.SurfaceContainer.copy(alpha = 0.8f),
                                shape = CircleShape,
                                modifier = Modifier.border(1.dp, SoftifyTokens.OutlineVariant, CircleShape)
                            ) {
                                Text(
                                    label,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = if (selected) SoftifyTokens.OnPrimary else SoftifyTokens.OnSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconButton(onClick = { showEditor = true }, enabled = track != null) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Lyrics", tint = SoftifyTokens.OnSurfaceVariant)
                        }
                        Surface(
                            color = SoftifyTokens.SurfaceContainer.copy(alpha = 0.85f),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(40.dp)
                                .border(1.dp, SoftifyTokens.OutlineVariant, CircleShape)
                                .clickable { onDismiss() }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Close, contentDescription = "Close Lyrics", tint = SoftifyTokens.OnSurface)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(40.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isDesktop) {
                        Column(
                            modifier = Modifier.width(280.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            ArtworkImage(
                                url = track?.artworkUrl,
                                seed = track?.title ?: "Softify",
                                size = 280.dp,
                                cornerRadius = SoftifyTokens.RadiusLg
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    track?.title ?: "Lyrics",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = SoftifyTokens.OnSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    listOfNotNull(track?.artist, track?.album).joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SoftifyTokens.OnSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                IconButton(onClick = { scope.launch(Dispatchers.IO) { client.prev() } }) {
                                    Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = SoftifyTokens.OnSurface)
                                }
                                Surface(
                                    color = SoftifyTokens.Primary,
                                    shape = CircleShape,
                                    modifier = Modifier.size(44.dp).clickable {
                                        scope.launch(Dispatchers.IO) {
                                            if (state.status == "Playing") client.pause() else client.resume()
                                        }
                                    }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            if (state.status == "Playing") Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = "Play or Pause",
                                            tint = SoftifyTokens.OnPrimary
                                        )
                                    }
                                }
                                IconButton(onClick = { scope.launch(Dispatchers.IO) { client.next() } }) {
                                    Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = SoftifyTokens.OnSurface)
                                }
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        if (lyrics == null || lyrics.lines.isEmpty()) {
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    "No lyrics found for this track",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = SoftifyTokens.OnSurfaceVariant
                                )
                                OutlinedButton(
                                    onClick = { showEditor = true },
                                    shape = CircleShape,
                                    enabled = track != null
                                ) {
                                    Text("Add or Paste Lyrics", color = SoftifyTokens.OnSurface)
                                }
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(vertical = 48.dp),
                                verticalArrangement = Arrangement.spacedBy(18.dp)
                            ) {
                                itemsIndexed(lyrics.lines, key = { i, line -> "lyr-$i-${line.startMs}" }) { index, line ->
                                    val isActive = lyrics.isSynced && index == activeIndex
                                    val scale by animateFloatAsState(
                                        targetValue = if (isActive) 1.03f else 1.0f,
                                        animationSpec = tween(durationMillis = 220)
                                    )
                                    val textColor = when {
                                        !lyrics.isSynced -> SoftifyTokens.OnSurface.copy(alpha = 0.9f)
                                        isActive -> SoftifyTokens.OnSurface
                                        else -> SoftifyTokens.OnSurfaceMuted
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(SoftifyTokens.RadiusMd))
                                            .clickable(enabled = lyrics.isSynced) {
                                                scope.launch(Dispatchers.IO) { client.seek(line.startMs) }
                                            }
                                            .padding(horizontal = 8.dp, vertical = 6.dp)
                                            .graphicsLayer {
                                                scaleX = scale
                                                scaleY = scale
                                            }
                                    ) {
                                        if (isActive && !state.reduceEffects) {
                                            val sweepX = shineProgress * 900f
                                            Box(
                                                modifier = Modifier
                                                    .matchParentSize()
                                                    .clip(RoundedCornerShape(SoftifyTokens.RadiusMd))
                                                    .background(
                                                        Brush.linearGradient(
                                                            colors = listOf(
                                                                Color.Transparent,
                                                                SoftifyTokens.Primary.copy(alpha = 0.14f),
                                                                Color.Transparent
                                                            ),
                                                            start = Offset(sweepX - 240f, 0f),
                                                            end = Offset(sweepX, 80f)
                                                        )
                                                    )
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment.Top,
                                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                                        ) {
                                            if (lyrics.isSynced) {
                                                Text(
                                                    text = formatMs(line.startMs),
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.sp,
                                                    color = if (isActive) SoftifyTokens.Primary else SoftifyTokens.OnSurfaceMuted,
                                                    modifier = Modifier.padding(top = 8.dp)
                                                )
                                            }
                                            Text(
                                                text = line.text.ifBlank { "..." },
                                                fontSize = if (isActive) 26.sp else 21.sp,
                                                lineHeight = if (isActive) 34.sp else 29.sp,
                                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                                color = textColor,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = SoftifyTokens.SurfaceContainerHigh,
                        shape = CircleShape,
                        modifier = Modifier.border(1.dp, SoftifyTokens.Outline, CircleShape)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            TextButton(
                                onClick = { scope.launch(Dispatchers.IO) { client.adjustLyricsOffset(-500L) } },
                                enabled = lyrics != null
                            ) {
                                Text("-0.5s", color = SoftifyTokens.OnSurface, style = MaterialTheme.typography.labelMedium)
                            }
                            val offsetSec = (lyrics?.offsetMs ?: 0L) / 1000.0
                            Text(
                                text = if (offsetSec >= 0) "+${offsetSec}s" else "${offsetSec}s",
                                style = MaterialTheme.typography.labelMedium,
                                color = SoftifyTokens.Primary,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                            TextButton(
                                onClick = { scope.launch(Dispatchers.IO) { client.adjustLyricsOffset(500L) } },
                                enabled = lyrics != null
                            ) {
                                Text("+0.5s", color = SoftifyTokens.OnSurface, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    Surface(
                        color = SoftifyTokens.PrimaryContainer,
                        shape = CircleShape,
                        modifier = Modifier.border(1.dp, SoftifyTokens.OutlineVariant, CircleShape)
                    ) {
                        Text(
                            if (lyrics?.isSynced == true) "Line Sync" else "Plain Text",
                            style = MaterialTheme.typography.labelMedium,
                            color = SoftifyTokens.OnPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }

    if (showEditor) {
        var draft by remember(lyrics) {
            mutableStateOf(
                lyrics?.plainText
                    ?: lyrics?.lines?.joinToString("\n") { it.text }
                    ?: ""
            )
        }
        AlertDialog(
            onDismissRequest = { showEditor = false },
            containerColor = SoftifyTokens.SurfaceContainer,
            title = { Text("Edit Lyrics", color = SoftifyTokens.OnSurface) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text("Paste LRC ([00:12.00] Line) or plain lyrics") },
                    modifier = Modifier.fillMaxWidth().height(220.dp)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = draft.trim()
                        val hasLrc = trimmed.contains(Regex("""\[\d{1,2}:\d{2}"""))
                        scope.launch(Dispatchers.IO) {
                            client.saveUserLyrics(
                                syncedLrc = if (hasLrc) trimmed else null,
                                plainText = if (hasLrc) null else trimmed,
                            )
                        }
                        showEditor = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SoftifyTokens.Primary, contentColor = SoftifyTokens.OnPrimary)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditor = false }) {
                    Text("Cancel", color = SoftifyTokens.OnSurfaceVariant)
                }
            }
        )
    }
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "$mins:${secs.toString().padStart(2, '0')}"
}
