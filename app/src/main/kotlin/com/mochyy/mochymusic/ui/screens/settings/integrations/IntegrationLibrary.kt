// a signed-in service's library on its manage page: playlists, albums and all-time history, each one previewed and imported from here

package com.mochyy.mochymusic.ui.screens.settings.integrations

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.importer.ServiceHistoryArchive
import com.mochyy.mochymusic.module.IntegrationAlbum
import com.mochyy.mochymusic.module.IntegrationPlaylist
import com.mochyy.mochymusic.module.IntegrationTrack
import com.mochyy.mochymusic.ui.component.DefaultDialog
import com.mochyy.mochymusic.ui.screens.settings.integrations.discord.DiscordCard
import com.mochyy.mochymusic.ui.screens.settings.integrations.discord.DiscordColors
import com.mochyy.mochymusic.ui.theme.RoundedCornerShape
import com.mochyy.mochymusic.viewmodels.CollectionPreview

@Composable
internal fun PlaylistsSection(
    playlists: List<IntegrationPlaylist>,
    preparingImport: Boolean,
    onOpen: (IntegrationPlaylist) -> Unit,
    onCopyLink: (String, String) -> Unit,
    onImport: (IntegrationPlaylist) -> Unit,
) {
    if (playlists.isEmpty()) {
        EmptyStateCard(stringResource(R.string.svc_integration_empty_playlists))
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        playlists.forEach { playlist ->
            val sub = listOfNotNull(
                playlist.trackCount?.let { stringResource(R.string.svc_integration_tracks_count, it) },
                playlist.ownerName?.let { "by $it" },
                playlist.description?.takeIf { playlist.isLibrary },
            ).joinToString(" · ").ifBlank { null }

            CollectionItemCard(
                title = playlist.name,
                subtitle = sub,
                artworkUrl = playlist.artworkUrl,
                fallbackIcon = when {
                    playlist.isLiked -> R.drawable.favorite
                    playlist.isLibrary -> R.drawable.library_music
                    else -> R.drawable.playlist_play
                },
                shareUrl = playlist.shareUrl,
                importEnabled = !preparingImport,
                onClick = { onOpen(playlist) },
                onCopyLink = { url -> onCopyLink(url, playlist.name) },
                onImport = { onImport(playlist) },
            )
        }
    }
}

@Composable
internal fun AlbumsSection(
    albums: List<IntegrationAlbum>,
    preparingImport: Boolean,
    onOpen: (IntegrationAlbum) -> Unit,
    onCopyLink: (String, String) -> Unit,
    onImport: (IntegrationAlbum) -> Unit,
) {
    if (albums.isEmpty()) {
        EmptyStateCard(stringResource(R.string.svc_integration_empty_albums))
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        albums.forEach { album ->
            val sub = listOfNotNull(
                album.artist.takeIf { it.isNotBlank() },
                album.releaseYear,
                album.trackCount?.let { stringResource(R.string.svc_integration_tracks_count, it) },
            ).joinToString(" · ").ifBlank { null }

            CollectionItemCard(
                title = album.name,
                subtitle = sub,
                artworkUrl = album.artworkUrl,
                fallbackIcon = R.drawable.album,
                shareUrl = album.shareUrl,
                importEnabled = !preparingImport,
                onClick = { onOpen(album) },
                onCopyLink = { url -> onCopyLink(url, album.name) },
                onImport = { onImport(album) },
            )
        }
    }
}

@Composable
internal fun AllTimeHistorySection(
    archived: List<ServiceHistoryArchive.ArchivedEntry>,
    syncing: Boolean,
    supportsRadio: Boolean,
    busyTrackKey: String?,
    trackBusyKey: (IntegrationTrack) -> String,
    onSyncHistory: () -> Unit,
    onPlayTrack: (IntegrationTrack) -> Unit,
    onSmartRadio: (IntegrationTrack) -> Unit,
    onCopyLink: (String, String) -> Unit,
    onImportAll: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            CompactPillAction(
                text = stringResource(R.string.svc_integration_sync_history_now),
                loading = syncing,
                onClick = onSyncHistory,
                modifier = Modifier.weight(1f),
            )
            if (archived.isNotEmpty()) {
                CompactPillAction(
                    text = stringResource(R.string.svc_integration_import_all_history),
                    onClick = onImportAll,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (archived.isEmpty()) {
            EmptyStateCard(stringResource(R.string.svc_integration_empty_history))
            return
        }

        val localTag = stringResource(R.string.svc_integration_local_play_tag)
        archived.take(200).forEach { entry ->
            val track = entry.track
            val relTime = remember(entry.playedAtMs) {
                DateUtils.getRelativeTimeSpanString(
                    entry.playedAtMs,
                    System.currentTimeMillis(),
                    DateUtils.MINUTE_IN_MILLIS,
                    DateUtils.FORMAT_ABBREV_RELATIVE,
                ).toString()
            }
            val sub = listOfNotNull(
                track.artist.takeIf { it.isNotBlank() },
                relTime,
                if (entry.origin == "mochy") localTag else entry.contextName,
            ).joinToString(" · ")
            val busy = busyTrackKey == trackBusyKey(track)

            DiscordCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !busy, onClick = { onPlayTrack(track) }),
                ) {
                    ArtworkTile(url = track.artworkUrl, fallbackIcon = R.drawable.music_note, sizeDp = 44)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            color = if (busy) DiscordColors.Secondary else DiscordColors.Primary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (sub.isNotBlank()) {
                            Text(
                                text = sub,
                                color = DiscordColors.Secondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                    if (supportsRadio && track.id != null) {
                        IconButton(onClick = { onSmartRadio(track) }, enabled = !busy, modifier = Modifier.size(34.dp)) {
                            Icon(
                                painter = painterResource(R.drawable.radio),
                                contentDescription = stringResource(R.string.svc_integration_smart_radio),
                                tint = DiscordColors.Secondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    track.shareUrl?.let { url ->
                        IconButton(onClick = { onCopyLink(url, track.title) }, modifier = Modifier.size(34.dp)) {
                            Icon(
                                painter = painterResource(R.drawable.link),
                                contentDescription = stringResource(R.string.svc_integration_copy_link),
                                tint = DiscordColors.Secondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CollectionItemCard(
    title: String,
    subtitle: String?,
    artworkUrl: String?,
    @DrawableRes fallbackIcon: Int,
    shareUrl: String?,
    importEnabled: Boolean,
    onClick: () -> Unit,
    onCopyLink: (String) -> Unit,
    onImport: () -> Unit,
) {
    DiscordCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
        ) {
            ArtworkTile(url = artworkUrl, fallbackIcon = fallbackIcon, sizeDp = 48)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = DiscordColors.Primary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = DiscordColors.Secondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (!shareUrl.isNullOrBlank()) {
                IconButton(
                    onClick = { onCopyLink(shareUrl) },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.link),
                        contentDescription = stringResource(R.string.svc_integration_copy_link),
                        tint = DiscordColors.Secondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            IconButton(
                onClick = onImport,
                enabled = importEnabled,
                modifier = Modifier
                    .size(36.dp)
                    .graphicsLayer { alpha = if (importEnabled) 1f else 0.4f },
            ) {
                Icon(
                    painter = painterResource(R.drawable.playlist_add),
                    contentDescription = stringResource(R.string.svc_integration_import_playlist),
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
internal fun ArtworkTile(
    url: String?,
    @DrawableRes fallbackIcon: Int,
    sizeDp: Int,
) {
    if (!url.isNullOrBlank()) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(DiscordColors.Field),
        )
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(DiscordColors.Field),
        ) {
            Icon(
                painter = painterResource(fallbackIcon),
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.75f),
                modifier = Modifier.size((sizeDp * 0.45f).dp),
            )
        }
    }
}

@Composable
internal fun EmptyStateCard(message: String) {
    DiscordCard {
        Text(
            text = message,
            color = DiscordColors.Secondary,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
        )
    }
}

@Composable
internal fun CollectionPreviewDialog(
    preview: CollectionPreview,
    preparingImport: Boolean,
    onDismiss: () -> Unit,
    onPlayTrack: (IntegrationTrack) -> Unit,
    onCopyLink: (String, String) -> Unit,
    onImportCollection: () -> Unit,
) {
    DefaultDialog(
        onDismiss = onDismiss,
        horizontalAlignment = Alignment.Start,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtworkTile(
                    url = preview.artworkUrl,
                    fallbackIcon = if (preview.album != null) R.drawable.album else R.drawable.playlist_play,
                    sizeDp = 42,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = preview.title,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    preview.subtitle?.takeIf { it.isNotBlank() }?.let { sub ->
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        buttons = {
            preview.shareUrl?.let { url ->
                TextButton(onClick = { onCopyLink(url, preview.title) }) {
                    Text(stringResource(R.string.svc_integration_copy_link))
                }
            }
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.yt_sync_cancel))
            }
            TextButton(
                enabled = !preview.loading && preview.tracks.isNotEmpty() && !preparingImport,
                onClick = onImportCollection,
            ) {
                Text(stringResource(R.string.svc_integration_import_playlist))
            }
        },
    ) {
        when {
            preview.loading -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 16.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.svc_integration_loading_tracks), style = MaterialTheme.typography.bodyMedium)
                }
            }

            preview.error != null -> {
                Text(preview.error, style = MaterialTheme.typography.bodyMedium, color = DangerRed)
            }

            preview.tracks.isEmpty() -> {
                Text(stringResource(R.string.svc_integration_no_tracks), style = MaterialTheme.typography.bodyMedium)
            }

            else -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(preview.tracks) { index, track ->
                        PreviewTrackRow(
                            index = index + 1,
                            track = track,
                            onPlay = { onPlayTrack(track) },
                            onCopyLink = { url -> onCopyLink(url, track.title) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PreviewTrackRow(
    index: Int,
    track: IntegrationTrack,
    onPlay: () -> Unit,
    onCopyLink: (String) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onPlay)
            .padding(vertical = 4.dp),
    ) {
        Text(
            text = "$index",
            color = DiscordColors.Secondary,
            fontSize = 11.sp,
            modifier = Modifier.width(24.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = listOfNotNull(
                track.artist.takeIf { it.isNotBlank() },
                track.album?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (sub.isNotBlank()) {
                Text(
                    text = sub,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        track.shareUrl?.let { url ->
            IconButton(
                onClick = { onCopyLink(url) },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.link),
                    contentDescription = stringResource(R.string.svc_integration_copy_link),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
