package com.softify.app

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

data class UiTrack(
    val provider: String,
    val id: String,
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long?,
    val artworkUrl: String?,
)

data class UiPlaylistSummary(
    val id: String,
    val name: String,
    val trackCount: Int,
)

data class UiProviderDiag(
    val providerId: String,
    val status: String,
    val resultCount: Int,
    val error: String?,
)

data class UiFormatInfo(
    val codec: String,
    val bitrateKbps: Int?,
    val bitrateSource: String,
    val sourceSampleRateHz: Int,
    val outputSampleRateHz: Int,
    val outputDevice: String,
    val resampled: Boolean,
)

data class UiLyricsLine(
    val startMs: Long,
    val endMs: Long?,
    val text: String,
)

data class UiLyrics(
    val source: String,
    val isSynced: Boolean,
    val offsetMs: Long,
    val userCorrected: Boolean,
    val lines: List<UiLyricsLine>,
    val plainText: String?,
)

data class UiState(
    val status: String = "Stopped",
    val positionMs: Long = 0L,
    val durationMs: Long? = null,
    val currentTrack: UiTrack? = null,
    val activeProvider: String? = null,
    val format: UiFormatInfo? = null,
    val lastError: String? = null,
    val providerDiagnostics: List<UiProviderDiag> = emptyList(),
    val logs: List<String> = emptyList(),
    val restoredFromBackup: Boolean = false,
    val repeatMode: String = "off",
    val shuffle: Boolean = false,
    val reduceEffects: Boolean = false,
    val queue: List<UiTrack> = emptyList(),
    val queueIndex: Int? = null,
    val favorites: List<UiTrack> = emptyList(),
    val history: List<UiTrack> = emptyList(),
    val playlists: List<UiPlaylistSummary> = emptyList(),
    val lyrics: UiLyrics? = null,
)

interface CoreBridge {
    fun subscribe(onState: (UiState) -> Unit, onError: (String) -> Unit)
    fun search(query: String, limit: Int): List<UiTrack>
    fun playTrack(track: UiTrack)
    fun enqueue(track: UiTrack)
    fun playNext(track: UiTrack)
    fun clearQueue()
    fun pause()
    fun resume()
    fun seek(positionMs: Long)
    fun next()
    fun prev()
    fun setQualityMode(mode: String)
    fun toggleFavorite(track: UiTrack): Boolean
    fun createPlaylist(name: String): String
    fun addToPlaylist(playlistId: String, track: UiTrack)
    fun playlistTracks(playlistId: String): List<UiTrack>
    fun toggleShuffle()
    fun cycleRepeat()
    fun setReduceEffects(enabled: Boolean)
    fun adjustLyricsOffset(deltaMs: Long)
    fun saveUserLyrics(syncedLrc: String?, plainText: String?)
}

class CoreClient(private val bridge: CoreBridge) {
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val errors: SharedFlow<String> = _errors

    init {
        bridge.subscribe(
            onState = { _state.value = it },
            onError = { _errors.tryEmit(it) }
        )
    }

    fun search(query: String, limit: Int = 20): List<UiTrack> = bridge.search(query, limit)
    fun play(track: UiTrack) = bridge.playTrack(track)
    fun enqueue(track: UiTrack) = bridge.enqueue(track)
    fun playNext(track: UiTrack) = bridge.playNext(track)
    fun clearQueue() = bridge.clearQueue()
    fun pause() = bridge.pause()
    fun resume() = bridge.resume()
    fun seek(ms: Long) = bridge.seek(ms)
    fun next() = bridge.next()
    fun prev() = bridge.prev()
    fun setQualityMode(mode: String) = bridge.setQualityMode(mode)
    fun toggleFavorite(track: UiTrack): Boolean = bridge.toggleFavorite(track)
    fun createPlaylist(name: String): String = bridge.createPlaylist(name)
    fun addToPlaylist(playlistId: String, track: UiTrack) = bridge.addToPlaylist(playlistId, track)
    fun playlistTracks(playlistId: String): List<UiTrack> = bridge.playlistTracks(playlistId)
    fun toggleShuffle() = bridge.toggleShuffle()
    fun cycleRepeat() = bridge.cycleRepeat()
    fun setReduceEffects(enabled: Boolean) = bridge.setReduceEffects(enabled)
    fun adjustLyricsOffset(deltaMs: Long) = bridge.adjustLyricsOffset(deltaMs)
    fun saveUserLyrics(syncedLrc: String?, plainText: String?) = bridge.saveUserLyrics(syncedLrc, plainText)
}
