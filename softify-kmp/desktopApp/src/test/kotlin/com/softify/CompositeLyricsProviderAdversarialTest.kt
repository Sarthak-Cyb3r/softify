package com.softify

import com.softify.core.model.LyricLine
import com.softify.core.model.SyncedLyrics
import com.softify.core.model.Track
import com.softify.data.lyrics.CompositeLyricsProvider
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CompositeLyricsProviderAdversarialTest {
    private val prince = Track("p1", "p1", "Tere Liye", "Atif Aslam", "Prince", 279_826L)

    @Test
    fun plainLyricsNeverShadowRealSyncedLyrics() = runTest {
        val provider = CompositeLyricsProvider(
            listOf(
                { SyncedLyrics("p1", emptyList(), "plain only", isSynced = false, providerName = "Plain") },
                {
                    SyncedLyrics(
                        "p1",
                        listOf(
                            LyricLine(12_000, "Line 1"),
                            LyricLine(260_000, "Outro"),
                        ),
                        isSynced = true,
                        providerName = "Synced",
                    )
                },
            ),
        )
        val res = provider.getLyrics(prince)
        assertNotNull(res)
        assertEquals("Synced", res.providerName)
        assertTrue(res.isSynced)
    }

    @Test
    fun rejectsMismatchedDurationSyncedLyrics() = runTest {
        val provider = CompositeLyricsProvider(
            listOf(
                {
                    SyncedLyrics(
                        "p1",
                        listOf(
                            LyricLine(5_000, "Veer-Zaara"),
                            LyricLine(340_000, "Too long"),
                        ),
                        isSynced = true,
                        providerName = "Wrong",
                    )
                },
            ),
        )
        assertNull(provider.getLyrics(prince))
    }

    @Test
    fun synthesizesKineticPacedFallbackOnlyWhenNoSyncedExists() = runTest {
        val provider = CompositeLyricsProvider(
            listOf(
                { SyncedLyrics("p1", emptyList(), "Line A\nLine B\nLine C", isSynced = false, providerName = "Saavn") },
            ),
        )
        val res = provider.getLyrics(prince)
        assertNotNull(res)
        assertTrue(res.providerName.contains("Kinetic Paced"))
        assertEquals(3, res.lines.size)
    }
}
