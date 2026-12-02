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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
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
import androidx.compose.ui.unit.dp
import com.softify.app.theme.MdSpacing
import com.softify.shared.domain.Track
import com.softify.shared.state.SoftifyUiState

@Composable
fun LibraryScreen(
    state: SoftifyUiState,
    onPlayTrack: (Track) -> Unit,
    onExportM3u8: (String) -> String,
    onScanFolder: (String) -> Int,
    onImportSpotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var tabIndex by remember { mutableIntStateOf(0) }
    var exportedM3u8 by remember { mutableStateOf<String?>(null) }
    var showScanDialog by remember { mutableStateOf(false) }
    var showSpotifyDialog by remember { mutableStateOf(false) }
    var folderPath by remember { mutableStateOf("/home/sarthak/Music") }
    var spotifyUrl by remember { mutableStateOf("") }
    val tabs = listOf("Tracks", "Liked", "Playlists")

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = MdSpacing.sm),
    ) {
        Spacer(modifier = Modifier.height(MdSpacing.sm))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Library",
                style = MaterialTheme.typography.headlineMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs)) {
                OutlinedButton(onClick = { showScanDialog = true }) {
                    Text("Scan")
                }
                OutlinedButton(onClick = { showSpotifyDialog = true }) {
                    Text("Spotify")
                }
                FilledTonalButton(onClick = { exportedM3u8 = onExportM3u8("Softify Library") }) {
                    Text("M3U8")
                }
            }
        }
        Spacer(modifier = Modifier.height(MdSpacing.xs))

        PrimaryTabRow(selectedTabIndex = tabIndex) {
            tabs.forEachIndexed { idx, label ->
                Tab(
                    selected = tabIndex == idx,
                    onClick = { tabIndex = idx },
                    text = { Text(label) },
                )
            }
        }

        when (tabIndex) {
            0, 1 -> {
                val itemsList = if (tabIndex == 1) {
                    state.libraryTracks.filter { it.isLiked }
                } else {
                    state.libraryTracks
                }
                LazyColumn(
                    contentPadding = PaddingValues(bottom = MdSpacing.xl),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(itemsList, key = { it.id }) { track ->
                        ListItem(
                            headlineContent = { Text(track.title) },
                            supportingContent = { Text(track.artist) },
                            leadingContent = {
                                FlaticonIcon(
                                    icon = SoftifyIcon.Music,
                                    contentDescription = track.title,
                                    size = 24.dp,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            trailingContent = {
                                Text(
                                    text = formatDurationMs(track.durationMs),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                            modifier = Modifier.clickable { onPlayTrack(track) },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = MdSpacing.xl),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.playlists, key = { it.id }) { pl ->
                        ListItem(
                            headlineContent = { Text(pl.name) },
                            supportingContent = { Text(pl.description ?: "${pl.trackCount} tracks") },
                            leadingContent = {
                                FlaticonIcon(
                                    icon = SoftifyIcon.Library,
                                    contentDescription = pl.name,
                                    size = 24.dp,
                                    tint = MaterialTheme.colorScheme.secondary,
                                )
                            },
                            trailingContent = {
                                Text(
                                    text = "${pl.trackCount} tracks",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }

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
                TextButton(onClick = {
                    onScanFolder(folderPath)
                    showScanDialog = false
                }) { Text("Scan (Rust)") }
            },
            dismissButton = {
                TextButton(onClick = { showScanDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showSpotifyDialog) {
        AlertDialog(
            onDismissRequest = { showSpotifyDialog = false },
            title = { Text("Import Spotify Playlist") },
            text = {
                OutlinedTextField(
                    value = spotifyUrl,
                    onValueChange = { spotifyUrl = it },
                    label = { Text("https://open.spotify.com/playlist/...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (spotifyUrl.isNotBlank()) onImportSpotify(spotifyUrl.trim())
                    showSpotifyDialog = false
                }) { Text("Import") }
            },
            dismissButton = {
                TextButton(onClick = { showSpotifyDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (exportedM3u8 != null) {
        AlertDialog(
            onDismissRequest = { exportedM3u8 = null },
            title = { Text("Exported M3U8 (Rust)") },
            text = {
                Text(
                    text = exportedM3u8.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(onClick = { exportedM3u8 = null }) {
                    Text("Close")
                }
            },
        )
    }
}
