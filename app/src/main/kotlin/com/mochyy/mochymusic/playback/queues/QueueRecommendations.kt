// fills up next from the app graph's queue stack: the catalog's radio, a service's stations, or mochy's own picks from your library; the first with songs wins

package com.mochyy.mochymusic.playback.queues

import android.content.Context
import androidx.media3.common.MediaItem
import com.mochyy.mochymusic.backend.CatalogBackend
import com.mochyy.mochymusic.backend.ServiceIntegrationBackend
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.extensions.toMediaItem
import com.mochyy.mochymusic.importer.ImportMatches
import com.mochyy.mochymusic.importer.ImportSource
import com.mochyy.mochymusic.importer.TrackMatcher
import com.mochyy.mochymusic.models.MediaMetadata
import com.mochyy.mochymusic.module.ServiceIds
import com.mochyy.mochymusic.modules.graph.AppRoutes
import com.mochyy.mochymusic.modules.graph.ProviderStats
import com.mochyy.mochymusic.modules.graph.Slot
import com.mochyy.mochymusic.modules.graph.SlotItems
import com.mochyy.mochymusic.viewmodels.ServiceHomeProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import timber.log.Timber

object QueueRecommendations {

    /** [keep] drops songs already queued or unwanted; [catalog] is the catalog's own radio, only run when it's the catalog's turn */
    suspend fun next(
        context: Context,
        database: MusicDatabase,
        seed: MediaMetadata?,
        keep: (List<MediaItem>) -> List<MediaItem>,
        catalog: suspend () -> List<MediaItem>,
    ): List<MediaItem> {
        for (source in AppRoutes.queueSources()) {
            val found = runCatching {
                when (source) {
                    SlotItems.Catalog -> catalog()
                    SlotItems.Local -> keep(fromLibrary(database, seed))
                    else -> keep(fromService(context, source, seed))
                }
            }.onFailure { Timber.tag(Tag).w(it, "%s had nothing for up next", source) }.getOrDefault(emptyList())
            ProviderStats.record(Slot.Queue, source, found.isNotEmpty())
            if (found.isNotEmpty()) return found
        }
        return emptyList()
    }

    // songs by the same artists you keep in your library, then what you've been playing lately, in a light shuffle so it doesn't loop the same order
    private suspend fun fromLibrary(database: MusicDatabase, seed: MediaMetadata?): List<MediaItem> = withContext(Dispatchers.IO) {
        val byArtist = seed?.artists.orEmpty().mapNotNull { it.id }.take(2).flatMap { id ->
            runCatching { database.artistSongsByPlayTimeAsc(id).first() }.getOrDefault(emptyList())
        }
        val recent = runCatching { database.quickPicks().first() }.getOrDefault(emptyList())
        (byArtist.shuffled() + recent.shuffled())
            .filter { it.id != seed?.id }
            .distinctBy { it.id }
            .take(LocalBatch)
            .map { it.toMediaItem() }
    }

    // the service's own radio seeded by the song playing, matched back to songs mochy can play
    private suspend fun fromService(context: Context, serviceId: String, seed: MediaMetadata?): List<MediaItem> = withContext(Dispatchers.IO) {
        val module = ServiceIntegrationBackend.module(serviceId) ?: return@withContext emptyList()
        val song = seed ?: return@withContext emptyList()
        val link = runCatching {
            module.matchTrackLink(
                title = song.title,
                artists = song.artists.map { it.name },
                album = song.album?.title,
                durationMs = song.duration.takeIf { it > 0 }?.times(1000L),
            )
        }.getOrNull()
        val seedId = link?.let(com.mochyy.mochymusic.backend.ServiceLinkResolver::trackIdOf)
        val tracks = runCatching { module.recommendations(seedTracks = listOfNotNull(seedId), limit = ServiceBatch) }.getOrDefault(emptyList())
        if (tracks.isEmpty()) return@withContext emptyList()
        val matcher = if (CatalogBackend.isAvailable.value) TrackMatcher(ImportMatches.get(context), importSourceOf(serviceId)) else null
        val gate = Semaphore(4)
        coroutineScope {
            tracks.map { track ->
                async { gate.withPermit { runCatching { ServiceHomeProvider.toPlayableSongItem(track, serviceId, matcher) }.getOrNull() } }
            }.awaitAll()
        }.filterNotNull().distinctBy { it.id }.map { it.toMediaItem() }
    }

    private fun importSourceOf(serviceId: String): ImportSource = when (serviceId) {
        ServiceIds.SPOTIFY -> ImportSource.SPOTIFY
        ServiceIds.APPLE_MUSIC -> ImportSource.APPLE_MUSIC
        ServiceIds.NAVIDROME -> ImportSource.NAVIDROME
        else -> ImportSource.OTHER
    }

    private const val Tag = "QueueRecommendations"
    private const val LocalBatch = 25
    private const val ServiceBatch = 20
}
