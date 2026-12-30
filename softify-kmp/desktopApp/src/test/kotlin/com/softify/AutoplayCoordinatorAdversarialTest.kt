package com.softify

import com.softify.core.model.Track
import com.softify.playback.AutoplayCoordinator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AutoplayCoordinatorAdversarialTest {
    private val t1 = Track("1", "s1", "Seed", "A", durationMs = 200_000)
    private val t2 = Track("2", "s2", "Next", "B", durationMs = 210_000)
    private val pod = Track("podcast_1", "podcast_1", "Episode", "Host", durationMs = 1_800_000)

    @Test
    fun awaitsInFlightFetchInsteadOfDuplicateRequest() = runTest {
        val calls = AtomicInteger(0)
        val gate = CompletableDeferred<List<Track>>()
        val coord = AutoplayCoordinator(
            fetchRelated = {
                calls.incrementAndGet()
                gate.await()
            },
            fetchArtistFallback = { emptyList() },
        )

        val a = async { coord.fetchNextTracks(t1, listOf(t1)) }
        val b = async { coord.fetchNextTracks(t1, listOf(t1)) }
        gate.complete(listOf(t2))

        assertEquals(listOf("2"), a.await().map { it.id })
        assertEquals(listOf("2"), b.await().map { it.id })
        assertEquals(1, calls.get())
    }

    @Test
    fun fallsBackToArtistSearchWhenRelatedThrows() = runTest {
        val coord = AutoplayCoordinator(
            fetchRelated = { error("503 upstream") },
            fetchArtistFallback = { listOf(t1, t2) },
        )
        val out = coord.fetchNextTracks(t1, listOf(t1))
        assertEquals(listOf("2"), out.map { it.id })
    }

    @Test
    fun podcastNeverTriggersMusicAutoplay() = runTest {
        val calls = AtomicInteger(0)
        val coord = AutoplayCoordinator(
            fetchRelated = {
                calls.incrementAndGet()
                listOf(t2)
            },
            fetchArtistFallback = { listOf(t2) },
        )
        assertTrue(coord.fetchNextTracks(pod, listOf(pod)).isEmpty())
        assertEquals(0, calls.get())
    }
}
