package com.softify.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.mochyy.mochymusic.module.ResolveResult
import com.mochyy.mochymusic.module.SourceStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.imageio.ImageIO
import androidx.compose.ui.graphics.toPainter

private enum class MochyTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    Home("Home", Icons.Filled.Home, Icons.Outlined.Home),
    Search("Search", Icons.Filled.Search, Icons.Outlined.Search),
    Library("Library", Icons.Filled.LibraryMusic, Icons.Outlined.LibraryMusic),
    Settings("Softify", Icons.Filled.Settings, Icons.Outlined.Settings),
}

private data class ImportedPlaylistEntry(
    val title: String,
    val tracks: List<DesktopImportedTrack>,
)

fun launchSoftifyComposeApp(engine: SoftifyLinuxEngine) = application {
    val windowState = rememberWindowState(width = 1040.dp, height = 700.dp)
    val iconPainter = remember {
        listOf(
            File(System.getProperty("user.home"), ".local/share/icons/hicolor/512x512/apps/softify.png"),
            File("assets/icon.png"),
        ).firstOrNull { it.exists() }?.let { file ->
            runCatching { ImageIO.read(file)?.toPainter() }.getOrNull()
        }
    }

    Window(
        onCloseRequest = {
            engine.stop()
            exitApplication()
        },
        state = windowState,
        title = "Softify",
        icon = iconPainter,
    ) {
        SoftifyMochyTheme {
            SoftifyMochyRoot(engine)
        }
    }
}

@Composable
private fun SoftifyMochyRoot(engine: SoftifyLinuxEngine) {
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableStateOf(MochyTab.Home) }
    var searchQuery by remember { mutableStateOf("") }
    var spotifyUrl by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf("Ready · AAC 320 kbps") }
    var isLoading by remember { mutableStateOf(false) }
    var nowPlaying by remember { mutableStateOf<SourceStream?>(null) }
    var fullPlayerOpen by remember { mutableStateOf(false) }
    var prefer320 by remember { mutableStateOf(true) }

    val quickPicks = remember {
        mutableStateListOf(
            DesktopImportedTrack("Blinding Lights", listOf("The Weeknd"), "After Hours"),
            DesktopImportedTrack("Kesariya", listOf("Arijit Singh", "Pritam"), "Brahmastra"),
            DesktopImportedTrack("Starboy", listOf("The Weeknd", "Daft Punk"), "Starboy"),
            DesktopImportedTrack("Apna Bana Le", listOf("Arijit Singh"), "Bhediya"),
            DesktopImportedTrack("Midnight City", listOf("M83"), "Hurry Up, We're Dreaming"),
            DesktopImportedTrack("Chaleya", listOf("Arijit Singh", "Shilpa Rao"), "Jawan"),
        )
    }
    val recentStreams = remember { mutableStateListOf<SourceStream>() }
    val playlists = remember { mutableStateListOf<ImportedPlaylistEntry>() }

    fun playTrack(title: String, artists: List<String>) {
        if (title.isBlank()) return
        isLoading = true
        statusText = "Resolving \"$title\"..."
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { engine.resolve320(title, artists) }
            }
            isLoading = false
            res.onSuccess { result ->
                when (result) {
                    is ResolveResult.Found -> {
                        val s = result.stream
                        nowPlaying = s
                        recentStreams.removeAll { it.matched.title == s.matched.title && it.matched.artist == s.matched.artist }
                        recentStreams.add(0, s)
                        val started = withContext(Dispatchers.IO) { engine.playStream(s) }
                        statusText = if (started) {
                            "Playing ${s.sourceLabel} · ${s.qualityLabel}"
                        } else {
                            "Resolved (${s.qualityLabel}) — install mpv or ffplay for audio output"
                        }
                    }
                    is ResolveResult.NotFound -> statusText = "Not found: ${result.reason}"
                    is ResolveResult.Unavailable -> statusText = "Unavailable: ${result.reason}"
                }
            }.onFailure {
                statusText = "Error: ${it.message}"
            }
        }
    }

    fun importSpotifyPlaylist(url: String) {
        if (url.isBlank()) return
        isLoading = true
        statusText = "Importing Spotify playlist (>100 tracks)..."
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { DesktopSpotifyImporter.fetchPlaylist(url.trim()) }
            }
            isLoading = false
            res.onSuccess { (title, tracks) ->
                playlists.add(0, ImportedPlaylistEntry(title, tracks))
                statusText = "Imported \"$title\" (${tracks.size} tracks)"
                activeTab = MochyTab.Library
            }.onFailure {
                statusText = "Import failed: ${it.message}"
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Mochy Header Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SoftifySoundwaveMark(modifier = Modifier.size(width = 34.dp, height = 22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = when (activeTab) {
                            MochyTab.Home -> "SOFTIFY"
                            MochyTab.Search -> "Search"
                            MochyTab.Library -> "Your Library"
                            MochyTab.Settings -> "Settings"
                        },
                        style = MaterialTheme.typography.headlineLarge,
                        color = Color.White,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                    }
                    Surface(
                        color = MochyCard,
                        shape = CircleShape,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MochyGlassBorder),
                    ) {
                        Text(
                            text = if (prefer320) "AAC 320 kbps" else "Auto",
                            color = Color(0xFFE0E0E0),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            // Main Content Area
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when (activeTab) {
                    MochyTab.Home -> MochyHomeTab(
                        quickPicks = quickPicks,
                        recentStreams = recentStreams,
                        playlists = playlists,
                        onPlayTrack = ::playTrack,
                        onOpenSearch = { activeTab = MochyTab.Search },
                    )
                    MochyTab.Search -> MochySearchTab(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        recentStreams = recentStreams,
                        statusText = statusText,
                        onSearchPlay = { q ->
                            val parts = q.split(" - ", limit = 2)
                            val artists = parts.getOrNull(1)?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                            playTrack(parts[0].trim(), artists)
                        },
                        onPlayStreamTrack = { s ->
                            playTrack(s.matched.title, listOf(s.matched.artist))
                        },
                    )
                    MochyTab.Library -> MochyLibraryTab(
                        spotifyUrl = spotifyUrl,
                        onSpotifyUrlChange = { spotifyUrl = it },
                        playlists = playlists,
                        onImportClick = { importSpotifyPlaylist(spotifyUrl) },
                        onPlayTrack = ::playTrack,
                    )
                    MochyTab.Settings -> MochySettingsTab(
                        prefer320 = prefer320,
                        onToggle320 = { prefer320 = it },
                        statusText = statusText,
                    )
                }
            }

            // Bottom spacing for floating MiniPlayer + Nav Pill
            Spacer(Modifier.height(if (nowPlaying != null) 144.dp else 82.dp))
        }

        // Bottom Mochy Floating MiniPlayer + Pill Navigation
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f), Color.Black),
                    ),
                )
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AnimatedVisibility(visible = nowPlaying != null, enter = fadeIn(), exit = fadeOut()) {
                nowPlaying?.let { stream ->
                    MochyMiniPlayer(
                        stream = stream,
                        onOpen = { fullPlayerOpen = true },
                        onStop = {
                            engine.stop()
                            nowPlaying = null
                            statusText = "Playback stopped"
                        },
                    )
                }
            }

            MochyFloatingNavPill(
                activeTab = activeTab,
                onSelect = { activeTab = it },
            )
        }

        // Fullscreen Mochy Player Overlay
        AnimatedVisibility(visible = fullPlayerOpen && nowPlaying != null, enter = fadeIn(), exit = fadeOut()) {
            nowPlaying?.let { stream ->
                MochyFullPlayerOverlay(
                    stream = stream,
                    statusText = statusText,
                    onClose = { fullPlayerOpen = false },
                    onStop = {
                        engine.stop()
                        nowPlaying = null
                        fullPlayerOpen = false
                        statusText = "Playback stopped"
                    },
                )
            }
        }
    }
}

@Composable
private fun MochyHomeTab(
    quickPicks: List<DesktopImportedTrack>,
    recentStreams: List<SourceStream>,
    playlists: List<ImportedPlaylistEntry>,
    onPlayTrack: (String, List<String>) -> Unit,
    onOpenSearch: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Quick Picks", style = MaterialTheme.typography.titleLarge, color = Color.White)
                Text(
                    "Search any song",
                    color = MochyMuted,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onOpenSearch)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(quickPicks) { track ->
                    MochySquareCard(
                        title = track.title,
                        subtitle = track.artists.joinToString(", "),
                        badge = "320 kbps",
                        onClick = { onPlayTrack(track.title, track.artists) },
                    )
                }
            }
        }

        if (recentStreams.isNotEmpty()) {
            item {
                Text("Recently Played", style = MaterialTheme.typography.titleLarge, color = Color.White)
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    recentStreams.take(8).forEach { s ->
                        MochyTrackRow(
                            title = s.matched.title,
                            subtitle = "${s.matched.artist} · ${s.sourceLabel}",
                            badge = s.qualityLabel,
                            onClick = { onPlayTrack(s.matched.title, listOf(s.matched.artist)) },
                        )
                    }
                }
            }
        }

        if (playlists.isNotEmpty()) {
            item {
                Text("Imported Playlists", style = MaterialTheme.typography.titleLarge, color = Color.White)
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(playlists) { pl ->
                        MochySquareCard(
                            title = pl.title,
                            subtitle = "${pl.tracks.size} tracks",
                            badge = "Spotify",
                            onClick = {
                                pl.tracks.firstOrNull()?.let { onPlayTrack(it.title, it.artists) }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MochySearchTab(
    query: String,
    onQueryChange: (String) -> Unit,
    recentStreams: List<SourceStream>,
    statusText: String,
    onSearchPlay: (String) -> Unit,
    onPlayStreamTrack: (SourceStream) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MochyCard)
                .border(1.dp, MochyGlassBorder, RoundedCornerShape(18.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Outlined.Search, contentDescription = null, tint = MochyMuted)
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                cursorBrush = SolidColor(Color.White),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    if (query.isEmpty()) {
                        Text("Song title or Title - Artist (320 kbps AAC)", color = MochyMuted, fontSize = 15.sp)
                    }
                    inner()
                },
            )
            Button(
                onClick = { onSearchPlay(query) },
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                shape = CircleShape,
            ) {
                Text("Play 320", fontWeight = FontWeight.Bold)
            }
        }

        Text(statusText, color = MochyMuted, fontSize = 13.sp)

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(recentStreams) { s ->
                MochyTrackRow(
                    title = s.matched.title,
                    subtitle = "${s.matched.artist} · ${s.sourceLabel}",
                    badge = "${s.codec ?: "AAC"} ${s.qualityLabel}",
                    onClick = { onPlayStreamTrack(s) },
                )
            }
        }
    }
}

@Composable
private fun MochyLibraryTab(
    spotifyUrl: String,
    onSpotifyUrlChange: (String) -> Unit,
    playlists: List<ImportedPlaylistEntry>,
    onImportClick: () -> Unit,
    onPlayTrack: (String, List<String>) -> Unit,
) {
    var selectedPlaylist by remember(playlists.size) { mutableStateOf(playlists.firstOrNull()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Spotify >100 Playlist Importer card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MochyCard)
                .border(1.dp, MochyGlassBorder, RoundedCornerShape(18.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = MochyMuted)
            BasicTextField(
                value = spotifyUrl,
                onValueChange = onSpotifyUrlChange,
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                cursorBrush = SolidColor(Color.White),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    if (spotifyUrl.isEmpty()) {
                        Text("Paste Spotify playlist URL (>100 tracks supported)", color = MochyMuted, fontSize = 14.sp)
                    }
                    inner()
                },
            )
            Button(
                onClick = onImportClick,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                shape = CircleShape,
            ) {
                Text("Import", fontWeight = FontWeight.Bold)
            }
        }

        if (playlists.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Paste a Spotify playlist URL above to import up to 5,000 tracks",
                    color = MochyMuted,
                )
            }
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(playlists) { pl ->
                    val selected = selectedPlaylist == pl
                    Surface(
                        color = if (selected) Color.White else MochyCard,
                        shape = CircleShape,
                        modifier = Modifier.clickable { selectedPlaylist = pl },
                    ) {
                        Text(
                            text = "${pl.title} (${pl.tracks.size})",
                            color = if (selected) Color.Black else Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val tracks = selectedPlaylist?.tracks.orEmpty()
                itemsIndexed(tracks) { idx, t ->
                    MochyTrackRow(
                        title = "${idx + 1}. ${t.title}",
                        subtitle = t.artists.joinToString(", ").ifBlank { "Unknown Artist" },
                        badge = "320 kbps",
                        onClick = { onPlayTrack(t.title, t.artists) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MochySettingsTab(
    prefer320: Boolean,
    onToggle320: (Boolean) -> Unit,
    statusText: String,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            MochySettingCard(
                title = "Audio Quality",
                subtitle = if (prefer320) "High · JioSaavn AAC 320 kbps (Monochrome fallback)" else "Auto",
                onClick = { onToggle320(!prefer320) },
            )
        }
        item {
            MochySettingCard(
                title = "Updates",
                subtitle = "GitHub Releases: Sarthak-Cyb3r/softify (v5.0.0)",
                onClick = {},
            )
        }
        item {
            MochySettingCard(
                title = "Spotify Imports",
                subtitle = "Pathfinder TOTP v61 enabled (imports >100 tracks, up to 5,000)",
                onClick = {},
            )
        }
        item {
            MochySettingCard(
                title = "Credits",
                subtitle = "Built on Mochy-Music by Roo (github.com/realidkroo/Mochy-Music)",
                onClick = {},
            )
        }
        item {
            Text("Engine status: $statusText", color = MochyMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun MochySquareCard(
    title: String,
    subtitle: String,
    badge: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(164.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MochyCard)
            .border(1.dp, MochyDivider, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(126.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.linearGradient(listOf(Color(0xFF282832), Color(0xFF141418))),
                ),
            contentAlignment = Alignment.Center,
        ) {
            SoftifySoundwaveMark(modifier = Modifier.size(width = 58.dp, height = 36.dp), color = Color(0xFFE0E0E0))
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp),
            ) {
                Text(
                    badge,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, color = MochyMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MochyTrackRow(
    title: String,
    subtitle: String,
    badge: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MochyCard)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF26262E)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Medium, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = MochyMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Surface(color = Color(0xFF2A2A32), shape = CircleShape) {
            Text(
                badge,
                color = Color(0xFFE0E0E0),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun MochySettingCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MochyCard)
            .border(1.dp, MochyDivider, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, color = MochyMuted, fontSize = 13.sp)
    }
}

@Composable
private fun MochyMiniPlayer(
    stream: SourceStream,
    onOpen: () -> Unit,
    onStop: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(MochyGlass)
            .border(1.dp, MochyGlassBorder, RoundedCornerShape(22.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF2A2A34)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(stream.matched.title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${stream.matched.artist} · ${stream.sourceLabel} ${stream.qualityLabel}", color = MochyMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onStop) {
            Icon(Icons.Filled.Stop, contentDescription = "Stop", tint = Color.White)
        }
    }
}

@Composable
private fun MochyFloatingNavPill(
    activeTab: MochyTab,
    onSelect: (MochyTab) -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(MochyGlass)
            .border(1.dp, MochyGlassBorder, CircleShape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MochyTab.entries.forEach { tab ->
            val selected = tab == activeTab
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (selected) Color(0xFF2C2C34) else Color.Transparent)
                    .clickable { onSelect(tab) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                    contentDescription = tab.label,
                    tint = if (selected) Color.White else MochyMuted,
                    modifier = Modifier.size(20.dp),
                )
                if (selected) {
                    Text(tab.label, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun MochyFullPlayerOverlay(
    stream: SourceStream,
    statusText: String,
    onClose: () -> Unit,
    onStop: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(Color(0xFF202028), Color.Black)),
            )
            .padding(28.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Collapse", tint = Color.White)
            }
            Text("NOW PLAYING", color = MochyMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White)
            }
        }

        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(240.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(MochyCard)
                    .border(1.dp, MochyGlassBorder, RoundedCornerShape(28.dp)),
                contentAlignment = Alignment.Center,
            ) {
                SoftifySoundwaveMark(modifier = Modifier.size(width = 110.dp, height = 68.dp))
            }
            Text(stream.matched.title, color = Color.White, style = MaterialTheme.typography.headlineLarge)
            Text(stream.matched.artist, color = MochyMuted, fontSize = 16.sp)
            Surface(color = Color(0xFF2A2A32), shape = CircleShape) {
                Text(
                    "${stream.sourceLabel} · ${stream.codec ?: "AAC"} ${stream.qualityLabel}",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
            Text(statusText, color = MochyMuted, fontSize = 12.sp)
            Button(
                onClick = onStop,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                shape = CircleShape,
            ) {
                Icon(Icons.Filled.Stop, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Stop Playback", fontWeight = FontWeight.Bold)
            }
        }
    }
}
