package com.softify

import com.softify.core.model.StreamInfo
import com.softify.core.model.Track
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StreamInfoTest {
    @Test
    fun detectsExpiredStreamsWithSafetyMargin() {
        val expired = StreamInfo("https://a", "m4a", "aac", 320_000, "test", expiresAtEpochMs = System.currentTimeMillis() + 10_000L)
        val fresh = StreamInfo("https://b", "m4a", "aac", 320_000, "test", expiresAtEpochMs = System.currentTimeMillis() + 3600_000L)
        assertTrue(expired.isExpired)
        assertFalse(fresh.isExpired)
    }

    @Test
    fun extractsVideoIdFromYtAndYtmPrefixes() {
        assertEquals("abc123", Track("ytm_abc123", "ytm_abc123", "T", "A").videoId)
        assertEquals("xyz789", Track("x", "yt_xyz789", "T", "A").videoId)
        assertEquals(null, Track("s1", "s1", "T", "A").videoId)
    }
}
