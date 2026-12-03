package com.softify.shared.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class AudioQualityPreset {
    @SerialName("low") LOW,
    @SerialName("standard") STANDARD,
    @SerialName("high") HIGH,
    @SerialName("lossless") LOSSLESS,
}

@Serializable
enum class RepeatMode {
    @SerialName("off") OFF,
    @SerialName("all") ALL,
    @SerialName("one") ONE,
}

@Serializable
enum class LoudnessProfile(val wireName: String) {
    @SerialName("normal") NORMAL("normal"),
    @SerialName("loud") LOUD("loud"),
    @SerialName("quiet") QUIET("quiet"),
    @SerialName("off") OFF("off"),
}

@Serializable
data class Track(
    val id: String,
    @SerialName("source_id") val sourceId: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    @SerialName("duration_ms") val durationMs: Long = 0L,
    @SerialName("cover_url") val coverUrl: String? = null,
    @SerialName("match_confidence") val matchConfidence: Double? = null,
    @SerialName("is_liked") val isLiked: Boolean = false,
    @SerialName("is_unavailable") val isUnavailable: Boolean = false,
    @SerialName("is_lyrics_match") val isLyricsMatch: Boolean = false,
    @SerialName("matched_lyric_snippet") val matchedLyricSnippet: String? = null,
)

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val description: String? = null,
    @SerialName("is_imported") val isImported: Boolean = false,
    @SerialName("source_url") val sourceUrl: String? = null,
    @SerialName("created_at_ms") val createdAtMs: Long = 0L,
    @SerialName("track_count") val trackCount: Int = 0,
)

@Serializable
data class QueueState(
    val tracks: List<Track> = emptyList(),
    @SerialName("current_index") val currentIndex: Int = 0,
    @SerialName("position_ms") val positionMs: Long = 0L,
) {
    val currentTrack: Track?
        get() = tracks.getOrNull(currentIndex)
}

@Serializable
data class EqualizerPreset(
    val name: String,
    val gains: List<Double>,
)

@Serializable
data class EqualizerState(
    val enabled: Boolean = true,
    val currentPreset: String = "Flat",
    val bandGains: List<Double> = List(10) { 0.0 },
    val bandFrequencies: List<Double> = listOf(
        31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0,
    ),
    val bassBoost: Double = 0.0,
    val loudnessGain: Double = 0.0,
    val loudnessNormalization: Boolean = false,
    val isBypassed: Boolean = false,
)

@Serializable
data class LyricWord(
    @SerialName("start_ms") val startMs: Long,
    @SerialName("duration_ms") val durationMs: Long? = null,
    val text: String,
)

@Serializable
data class LyricLine(
    @SerialName("timestamp_ms") val timestampMs: Long,
    val text: String,
    val words: List<LyricWord>? = null,
    val agent: String? = null,
    @SerialName("is_background") val isBackground: Boolean = false,
)

@Serializable
data class SyncedLyrics(
    @SerialName("track_id") val trackId: String,
    val lines: List<LyricLine>,
    @SerialName("raw_lrc") val rawLrc: String,
    @SerialName("plain_lyrics") val plainLyrics: String,
    @SerialName("sync_type") val syncType: String,
    @SerialName("provider_name") val providerName: String,
)

@Serializable
enum class SearchIntent {
    @SerialName("song") SONG,
    @SerialName("artist") ARTIST,
    @SerialName("mood") MOOD,
    @SerialName("genre") GENRE,
    @SerialName("mixed") MIXED,
}

@Serializable
data class SearchCandidate(
    val track: Track,
    val features: Map<String, Double> = emptyMap(),
    val score: Double = 0.0,
)

@Serializable
data class RecommendationCandidate(
    val track: Track,
    val features: Map<String, Double> = emptyMap(),
    val score: Double = 0.0,
)

@Serializable
data class ScannedAudioTrack(
    val path: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    @SerialName("file_size_bytes") val fileSizeBytes: Long,
    @SerialName("duration_seconds") val durationSeconds: Int,
    val extension: String,
)

@Serializable
data class StreamInfo(
    val url: String,
    val container: String = "mp4",
    val bitrate: Int = 320_000,
    val codec: String = "mp4a.40.2",
    @SerialName("expires_at_ms") val expiresAtMs: Long,
    @SerialName("provider_name") val providerName: String,
    val headers: Map<String, String> = emptyMap(),
)

@Serializable
data class ImportedPlaylistData(
    val title: String,
    val description: String? = null,
    val tracks: List<Track>,
    @SerialName("source_url") val sourceUrl: String,
)

@Serializable
data class DeviceSyncResult(
    val allowed: Boolean = true,
    val status: String = "allowed",
    val reason: String? = null,
    val banner: String? = null,
    val commands: List<String> = emptyList(),
)

@Serializable
data class ReleaseInfo(
    val tag: String,
    val name: String,
    val body: String,
    val downloadUrl: String?,
)
