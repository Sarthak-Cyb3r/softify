package com.softify.desktop

import com.mochyy.mochymusic.module.jiosaavn.JioSaavnModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SoftifyDesktopTest {
    @Test
    fun jiosaavnDefaultsTo320KbpsFirstOption() {
        val module = JioSaavnModule()
        val qualityChoice = module.choices.first { it.id == JioSaavnModule.ChoiceQuality }
        assertEquals(JioSaavnModule.Option320, qualityChoice.options.first().id)
    }

    @Test
    fun spotifyPlaylistIdExtractionWorks() {
        val id = DesktopSpotifyImporter.extractPlaylistId(
            "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc123"
        )
        assertEquals("37i9dQZF1DXcBWIGoYBM5M", id)
    }

    @Test
    fun spotifyTotpGeneratesSixDigits() {
        val totp = DesktopSpotifyImporter.generateTotp(",7/*F(\"rLJ2oxaKL^f+E1xvP@N", 1_700_000_000_000L)
        assertEquals(6, totp.length)
        assertTrue(totp.all { it.isDigit() })
    }
}
