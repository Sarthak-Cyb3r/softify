package com.mochyy.mochymusic.importer

import com.mochyy.mochymusic.module.catalog.CatalogArtistRef
import com.mochyy.mochymusic.module.catalog.SongItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackMatcherTest {

    @Test
    fun titleNoiseIsStripped() {
        assertEquals("yesterday", TrackMatcher.normalizeTitle("Yesterday - Remastered 2009"))
        assertEquals("solar eclipse", TrackMatcher.normalizeTitle("Solar Eclipse (feat. Don Toliver)"))
        assertEquals("song", TrackMatcher.normalizeTitle("Song [Official Music Video]"))
        assertEquals("song", TrackMatcher.normalizeTitle("Song feat. Someone"))
        // a remix is a different song, so it must survive cleaning
        assertEquals("song remix", TrackMatcher.normalizeTitle("Song (Remix)"))
        assertEquals("cafe", TrackMatcher.normalizeText("Café"))
    }

    @Test
    fun artistsSplitOnCommonSeparators() {
        assertEquals(listOf("Pitbull", "Sensato"), TrackMatcher.splitArtists("Pitbull, Sensato"))
        assertEquals(listOf("Drake", "Don Toliver"), TrackMatcher.splitArtists("Drake & Don Toliver"))
        assertEquals(listOf("A", "B", "C"), TrackMatcher.splitArtists("A feat. B, C"))
    }

    @Test
    fun similarityHandlesScriptsWithoutSpaces() {
        assertEquals(1.0, TrackMatcher.similarity("夜に駆ける", "夜に駆ける"), 0.0)
        assertTrue(TrackMatcher.similarity("夜に駆ける", "夜に駆けるyoasobi") >= 0.8)
        assertTrue(TrackMatcher.similarity("blinding lights", "lights blinding") >= 0.99)
        assertTrue(TrackMatcher.similarity("blinding lights", "save your tears") < 0.4)
    }

    @Test
    fun rejectsSameTitleFromDifferentArtist() {
        val target = ImportedTrack(
            title = "Lost Umbrella",
            artist = "INABAKUMORI",
            album = null,
            durationMs = 200_000L,
        )
        val wrongArtist = SongItem(
            id = "wrong1",
            title = "Lost Umbrella",
            artists = listOf(CatalogArtistRef(name = "hrstnk", id = null)),
            album = null,
            duration = 200,
            thumbnail = "",
            explicit = false,
        )
        val rightArtist = SongItem(
            id = "right1",
            title = "Lost Umbrella",
            artists = listOf(CatalogArtistRef(name = "INABAKUMORI", id = null)),
            album = null,
            duration = 200,
            thumbnail = "",
            explicit = false,
        )

        val matcher = TrackMatcher()
        val wrongScore = matcher.score(target, wrongArtist)
        val rightScore = matcher.score(target, rightArtist)
        assertTrue("Expected wrongScore < 0.5 but was $wrongScore", wrongScore < 0.5)
        assertTrue("Expected rightScore >= 0.8 but was $rightScore", rightScore >= 0.8)
        assertNull(matcher.pick(target, listOf(wrongArtist to wrongScore)))
        assertEquals(rightArtist, matcher.pick(target, listOf(wrongArtist to wrongScore, rightArtist to rightScore)))
    }
}
