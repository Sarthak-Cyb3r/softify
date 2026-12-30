package com.softify.data.lyrics

import com.softify.core.model.LyricLine
import com.softify.core.model.SyncedLyrics
import com.softify.core.model.Track

/**
 * Fetches genuine time-synced lyrics first; never lets plain-only lyrics shadow synced results.
 */
class CompositeLyricsProvider(
    private val providers: List<suspend (Track) -> SyncedLyrics?>,
) {
    suspend fun getLyrics(track: Track): SyncedLyrics? {
        var plainFallback: SyncedLyrics? = null
        val targetSec = track.durationMs / 1000L
        for (provider in providers) {
            val res = runCatching { provider(track) }.getOrNull() ?: continue
            if (res.isSynced && res.lines.isNotEmpty()) {
                val lastSec = res.lines.last().timestampMs / 1000L
                if (targetSec > 60L && (lastSec > targetSec + 45L || lastSec < 20L)) {
                    continue
                }
                return res
            }
            if (plainFallback == null && !res.plainLyrics.isNullOrBlank()) {
                plainFallback = res
            }
        }
        val plain = plainFallback ?: return null
        return synthesizePacedFallback(plain, track.durationMs)
    }

    private fun synthesizePacedFallback(lyrics: SyncedLyrics, durationMs: Long): SyncedLyrics {
        val rawLines = lyrics.plainLyrics.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (rawLines.isEmpty() || durationMs <= 10_000L) return lyrics
        val step = (durationMs - 4_000L).coerceAtLeast(1_000L) / rawLines.size
        val paced = rawLines.mapIndexed { idx, txt ->
            LyricLine(timestampMs = idx * step, text = txt)
        }
        return lyrics.copy(
            lines = paced,
            isSynced = true,
            providerName = "${lyrics.providerName} (Kinetic Paced)",
        )
    }
}
