package com.softify.playback

import com.softify.core.model.Track
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * In-flight-safe autoplay coordinator: awaits existing fetch instead of racing or stopping playback.
 */
class AutoplayCoordinator(
    private val fetchRelated: suspend (Track) -> List<Track>,
    private val fetchArtistFallback: suspend (Track) -> List<Track>,
) {
    private var inFlightSeedId: String? = null
    private var inFlight: Deferred<List<Track>>? = null

    suspend fun fetchNextTracks(seed: Track, existingQueue: List<Track>): List<Track> = coroutineScope {
        if (seed.isPodcast) return@coroutineScope emptyList()
        val existingIds = buildSet {
            for (t in existingQueue) {
                add(t.id)
                add(t.sourceId)
            }
            add(seed.id)
            add(seed.sourceId)
        }
        val currentJob = inFlight
        val raw = if (currentJob != null && inFlightSeedId == seed.id && currentJob.isActive) {
            runCatching { currentJob.await() }.getOrDefault(emptyList())
        } else {
            val job = async {
                val related = runCatching { fetchRelated(seed) }.getOrDefault(emptyList())
                    .filter { it.id !in existingIds && it.sourceId !in existingIds }
                if (related.isNotEmpty()) {
                    related
                } else {
                    runCatching { fetchArtistFallback(seed) }.getOrDefault(emptyList())
                        .filter { it.id !in existingIds && it.sourceId !in existingIds }
                }
            }
            inFlightSeedId = seed.id
            inFlight = job
            try {
                job.await()
            } finally {
                if (inFlight === job) {
                    inFlight = null
                    inFlightSeedId = null
                }
            }
        }
        raw.filter { it.id !in existingIds && it.sourceId !in existingIds }
    }
}
