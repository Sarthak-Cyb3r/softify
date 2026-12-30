package com.softify

import com.softify.core.model.RepeatMode
import com.softify.core.model.Track
import com.softify.playback.QueueManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class QueueManagerAdversarialTest {
    private val t1 = Track("1", "s1", "One", "A", durationMs = 180_000)
    private val t2 = Track("2", "s2", "Two", "B", durationMs = 180_000)
    private val t3 = Track("3", "s3", "Three", "C", durationMs = 180_000)

    @Test
    fun playSingleResetsUnshuffledQueueSoShuffleNeverResurrectsOldTracks() {
        val qm = QueueManager()
        qm.setQueue(listOf(t1, t2, t3), 0)
        qm.playSingle(t2)
        qm.toggleShuffle()
        qm.toggleShuffle()
        assertEquals(listOf("2"), qm.queue.map { it.id })
    }

    @Test
    fun duplicateTrackIdsSurviveShuffleToggle() {
        val qm = QueueManager()
        qm.setQueue(listOf(t1, t2, t1), 0)
        qm.toggleShuffle()
        assertEquals(3, qm.queue.size)
        assertEquals("1", qm.currentTrack?.id)
        qm.toggleShuffle()
        assertEquals(3, qm.queue.size)
    }

    @Test
    fun addToQueueReportsWhenNewTrackIsImmediateNext() {
        val qm = QueueManager()
        qm.setQueue(listOf(t1, t2), startIndex = 1)
        assertTrue(qm.addToQueue(t3))
        assertFalse(qm.addToQueue(t1.copy(id = "4", sourceId = "s4")))
    }

    @Test
    fun repeatAllWrapsAndRepeatOneHoldsCurrent() {
        val qm = QueueManager()
        qm.setQueue(listOf(t1, t2), startIndex = 1)
        qm.repeatMode = RepeatMode.ALL
        assertEquals("1", qm.advanceNext()?.id)
        qm.repeatMode = RepeatMode.ONE
        assertEquals("1", qm.advanceNext()?.id)
    }
}
