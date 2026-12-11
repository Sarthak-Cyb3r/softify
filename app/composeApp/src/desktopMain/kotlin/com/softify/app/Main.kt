package com.softify.app

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import java.io.File
import uniffi.softify_core.CoreConfig
import uniffi.softify_core.CoreEventListener
import uniffi.softify_core.FfiStateSnapshot
import uniffi.softify_core.FfiTrack
import uniffi.softify_core.SoftifyCore

class DesktopCoreBridge : CoreBridge {
    private val dataDir = File(System.getProperty("user.home"), ".local/share/softify").apply { mkdirs() }
    private val cacheDir = File(System.getProperty("user.home"), ".cache/softify").apply { mkdirs() }
    private val core = SoftifyCore(
        CoreConfig(
            dataDir = dataDir.absolutePath,
            cacheDir = cacheDir.absolutePath,
            ytmCookie = null,
            pipedInstances = emptyList()
        )
    )

    override fun subscribe(onState: (UiState) -> Unit, onError: (String) -> Unit) {
        core.setListener(object : CoreEventListener {
            override fun onStateChanged(snapshot: FfiStateSnapshot) = onState(snapshot.toUiState())
            override fun onError(message: String) = onError(message)
        })
    }

    override fun search(query: String, limit: Int): List<UiTrack> =
        core.search(query, limit.toUInt()).map { it.toUiTrack() }

    override fun playTrack(track: UiTrack) = core.playTrack(track.toFfiTrack())
    override fun enqueue(track: UiTrack) = core.enqueue(track.toFfiTrack())
    override fun playNext(track: UiTrack) = core.playNext(track.toFfiTrack())
    override fun clearQueue() = core.clearQueue()
    override fun pause() = core.pause()
    override fun resume() = core.resume()
    override fun seek(positionMs: Long) = core.seek(positionMs.toULong())
    override fun next() = core.next()
    override fun prev() = core.prev()
    override fun setQualityMode(mode: String) = core.setQualityMode(mode)
    override fun toggleFavorite(track: UiTrack): Boolean = core.toggleFavorite(track.toFfiTrack())
    override fun createPlaylist(name: String): String = core.createPlaylist(name)
    override fun addToPlaylist(playlistId: String, track: UiTrack) = core.addToPlaylist(playlistId, track.toFfiTrack())
    override fun playlistTracks(playlistId: String): List<UiTrack> = core.playlistTracks(playlistId).map { it.toUiTrack() }
    override fun toggleShuffle() = core.toggleShuffle()
    override fun cycleRepeat() = core.cycleRepeat()
    override fun setReduceEffects(enabled: Boolean) = core.setReduceEffects(enabled)
    override fun adjustLyricsOffset(deltaMs: Long) = core.adjustLyricsOffset(deltaMs)
    override fun saveUserLyrics(syncedLrc: String?, plainText: String?) = core.saveUserLyrics(syncedLrc, plainText)
}

private fun FfiTrack.toUiTrack() = UiTrack(
    provider = provider,
    id = id,
    title = title,
    artist = artist,
    album = album,
    durationMs = durationMs?.toLong(),
    artworkUrl = artworkUrl,
)

private fun UiTrack.toFfiTrack() = FfiTrack(
    provider = provider,
    id = id,
    title = title,
    artist = artist,
    album = album,
    durationMs = durationMs?.toULong(),
    artworkUrl = artworkUrl,
)

private fun FfiStateSnapshot.toUiState() = UiState(
    status = status,
    positionMs = positionMs.toLong(),
    durationMs = durationMs?.toLong(),
    currentTrack = currentTrack?.toUiTrack(),
    activeProvider = activeProvider,
    format = format?.let {
        UiFormatInfo(it.codec, it.bitrateKbps?.toInt(), it.bitrateSource, it.sourceSampleRateHz.toInt(), it.outputSampleRateHz.toInt(), it.outputDevice, it.resampled)
    },
    lastError = lastError,
    providerDiagnostics = providerDiagnostics.map { UiProviderDiag(it.providerId, it.status, it.resultCount.toInt(), it.error) },
    logs = logs,
    restoredFromBackup = restoredFromBackup,
    repeatMode = repeatMode,
    shuffle = shuffle,
    reduceEffects = reduceEffects,
    queue = queue.map { it.toUiTrack() },
    queueIndex = queueIndex?.toInt(),
    favorites = favorites.map { it.toUiTrack() },
    history = history.map { it.toUiTrack() },
    playlists = playlists.map { UiPlaylistSummary(it.id, it.name, it.trackCount.toInt()) },
    lyrics = lyrics?.let { l ->
        UiLyrics(
            source = l.source,
            isSynced = l.isSynced,
            offsetMs = l.offsetMs,
            userCorrected = l.userCorrected,
            lines = l.lines.map { UiLyricsLine(it.startMs.toLong(), it.endMs?.toLong(), it.text) },
            plainText = l.plainText,
        )
    },
)

fun main() = application {
    val client = CoreClient(DesktopCoreBridge())
    Window(onCloseRequest = ::exitApplication, title = "Softify") {
        SoftifyUi(client)
    }
}
