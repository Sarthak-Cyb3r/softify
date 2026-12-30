package com.softify.data.resolvers

import com.softify.core.model.StreamInfo
import com.softify.core.model.Track
import java.util.concurrent.ConcurrentHashMap

/**
 * Priority: Monochrome Lossless FLAC -> JioSaavn 320 kbps AAC -> YouTube Music.
 */
class HybridStreamResolver(
    private val monochrome: MonochromeResolver,
    private val saavn: SaavnResolver,
    private val ytMusic: YtMusicResolver,
) {
    private val cache = ConcurrentHashMap<String, StreamInfo>()

    suspend fun resolve(track: Track, forceFresh: Boolean = false): StreamInfo? {
        if (!forceFresh) {
            cache[track.id]?.takeUnless { it.isExpired }?.let { return it }
        }
        val info = monochrome.resolve(track)
            ?: (if (!track.isYoutube) saavn.resolve(track) else null)
            ?: ytMusic.resolveStream(track)
        if (info != null) cache[track.id] = info
        return info
    }
}
