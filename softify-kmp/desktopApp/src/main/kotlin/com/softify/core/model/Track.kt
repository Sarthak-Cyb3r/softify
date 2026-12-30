package com.softify.core.model

import kotlinx.serialization.Serializable

@Serializable
data class Track(
    val id: String,
    val sourceId: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long = 0L,
    val coverUrl: String? = null,
    val isLiked: Boolean = false,
) {
    val isPodcast: Boolean
        get() = id.startsWith("podcast_") || sourceId.startsWith("podcast_")

    val isYoutube: Boolean
        get() = id.startsWith("yt_") || id.startsWith("ytm_") ||
            sourceId.startsWith("yt_") || sourceId.startsWith("ytm_")

    val videoId: String?
        get() = when {
            sourceId.startsWith("ytm_") -> sourceId.removePrefix("ytm_")
            sourceId.startsWith("yt_") -> sourceId.removePrefix("yt_")
            id.startsWith("ytm_") -> id.removePrefix("ytm_")
            id.startsWith("yt_") -> id.removePrefix("yt_")
            else -> null
        }
}
