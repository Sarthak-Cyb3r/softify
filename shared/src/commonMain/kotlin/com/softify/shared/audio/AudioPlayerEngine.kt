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
    fun setEq10Band(enabled: Boolean, gainsDb: DoubleArray, preampDb: Double = 0.0) {}
    fun setReverb(
        enabled: Boolean,
        mix: Float = 0.5f,
        roomSize: Float = 0.55f,
        damping: Float = 0.45f,
        wet: Float = 0.6f,
        dry: Float = 1.0f,
        width: Float = 1.0f,
        preDelayMs: Float = 12.0f,
    ) {}
    fun setSpatialStage(
        enabled: Boolean,
        roomSize: Float,
        walls: Int,
        nodesFlat: FloatArray,
    ) {}
    fun setAudioModes(
        eightDEnabled: Boolean,
        eightDRateHz: Float,
        monoEnabled: Boolean,
        atmosEnabled: Boolean,
    ) {}
    fun release()
}

expect fun createAudioPlayerEngine(): AudioPlayerEngine
