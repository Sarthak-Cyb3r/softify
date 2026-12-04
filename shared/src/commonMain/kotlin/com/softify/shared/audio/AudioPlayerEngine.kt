package com.softify.shared.audio

import kotlinx.coroutines.flow.StateFlow

enum class PlaybackStatus {
    IDLE,
    BUFFERING,
    READY,
    ENDED,
    ERROR,
}

data class AudioEngineState(
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Float = 1.0f,
    val speed: Float = 1.0f,
    val currentUri: String? = null,
    val errorMessage: String? = null,
)

interface AudioPlayerEngine {
    val state: StateFlow<AudioEngineState>

    fun playUri(uri: String, headers: Map<String, String> = emptyMap())
    fun pause()
    fun resume()
    fun seekTo(positionMs: Long)
    fun stop()
    fun setVolume(volume: Float)
    fun setPlaybackSpeed(speed: Float)
    fun crossfadeGain(gain: Float) {
        setVolume(gain.coerceIn(0f, 1f))
    }
    fun release()
}

expect fun createAudioPlayerEngine(): AudioPlayerEngine
