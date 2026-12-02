package com.softify.shared.state

import com.softify.shared.audio.AudioEngineState
import com.softify.shared.audio.AudioPlayerEngine
import com.softify.shared.audio.PlaybackStatus
import com.softify.shared.audio.createAudioPlayerEngine
import com.softify.shared.db.SoftifyLibraryRepository
import com.softify.shared.db.currentTimeMs
import com.softify.shared.domain.AudioQualityPreset
import com.softify.shared.domain.EqualizerPreset
import com.softify.shared.domain.EqualizerState
import com.softify.shared.domain.LoudnessProfile
import com.softify.shared.domain.Playlist
import com.softify.shared.domain.QueueState
import com.softify.shared.domain.RepeatMode
import com.softify.shared.domain.SearchCandidate
import com.softify.shared.domain.SearchIntent
import com.softify.shared.domain.SyncedLyrics
import com.softify.shared.domain.Track
import com.softify.shared.engine.SoftifyCoreService
import com.softify.shared.network.CompositeLyricsProvider
import com.softify.shared.network.HybridStreamResolver
import com.softify.shared.network.SaavnStreamResolver
import com.softify.shared.network.SoftifyConnectClient
import com.softify.shared.network.SpotifyImporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SoftifyUiState(
    val queue: QueueState = QueueState(),
    val isPlaying: Boolean = false,
    val isResolvingStream: Boolean = false,
    val isSearchingOnline: Boolean = false,
    val statusMessage: String? = null,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val shuffleEnabled: Boolean = false,
    val qualityPreset: AudioQualityPreset = AudioQualityPreset.STANDARD,
    val loudnessProfile: LoudnessProfile = LoudnessProfile.NORMAL,
    val computedGainMultiplier: Double = 1.0,
    val equalizer: EqualizerState = EqualizerState(),
    val presets: List<EqualizerPreset> = emptyList(),
    val libraryTracks: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val searchQuery: String = "",
    val searchIntent: SearchIntent = SearchIntent.SONG,
    val searchResults: List<SearchCandidate> = emptyList(),
    val activeLyrics: SyncedLyrics? = null,
    val darkThemeOverride: Boolean? = null,
    val dynamicColorEnabled: Boolean = true,
    val serverUrl: String = "http://localhost:3000",
    val fleetAllowed: Boolean? = null,
    val audioState: AudioEngineState = AudioEngineState(),
    val material3UiReady: Boolean = true,
)

private fun defaultCatalogTracks(): List<Track> = listOf(
    Track(
        id = "saavn_demo_1",
        sourceId = "Nightcall Kavinsky",
        title = "Nightcall",
        artist = "Kavinsky",
        album = "OutRun",
        durationMs = 258_000L,
        isLiked = true,
    ),
    Track(
        id = "saavn_demo_2",
        sourceId = "Midnight City M83",
        title = "Midnight City",
        artist = "M83",
        album = "Hurry Up, We're Dreaming",
        durationMs = 243_000L,
        isLiked = true,
    ),
    Track(
        id = "saavn_demo_3",
        sourceId = "Tum Hi Ho Arijit Singh",
        title = "Tum Hi Ho",
        artist = "Arijit Singh",
        album = "Aashiqui 2",
        durationMs = 262_000L,
    ),
    Track(
        id = "saavn_demo_4",
        sourceId = "Blinding Lights The Weeknd",
        title = "Blinding Lights",
        artist = "The Weeknd",
        album = "After Hours",
        durationMs = 200_000L,
    ),
    Track(
        id = "saavn_demo_5",
        sourceId = "Starboy The Weeknd",
        title = "Starboy",
        artist = "The Weeknd",
        album = "Starboy",
        durationMs = 230_000L,
    ),
    Track(
        id = "saavn_demo_6",
        sourceId = "Resonance HOME",
        title = "Resonance",
        artist = "HOME",
        album = "Odyssey",
        durationMs = 212_000L,
    ),
)

private fun defaultPlaylists(): List<Playlist> = listOf(
    Playlist(
        id = "pl_favorites",
        name = "Late Night Synth",
        description = "Analog synthwave and atmospheric drives",
        createdAtMs = 1_700_000_000_000L,
        trackCount = 4,
    ),
    Playlist(
        id = "pl_hindi",
        name = "Acoustic Essentials",
        description = "Warm vocals and lossless masters",
        createdAtMs = 1_700_100_000_000L,
        trackCount = 2,
    ),
)

private const val FALLBACK_LRC = """
[00:05.00] Softify lossless engine initialized
[00:12.00] Streaming through Rust DSP pipeline
[00:20.00] Parametric EQ and true-peak limiter active
[00:28.00] Synchronized lyrics ready across platforms
"""

/**
 * Full runtime application controller wiring Rust DSP/search/lyrics/scanner (`SoftifyCoreService`),
 * SQLite persistence (`SoftifyLibraryRepository`), live JioSaavn/Piped resolution (`HybridStreamResolver`),
 * multi-source lyrics (`CompositeLyricsProvider`), Spotify playlist imports, and platform audio playback.
 */
class SoftifyAppController(
    private val core: SoftifyCoreService = SoftifyCoreService(),
    private val audioEngine: AudioPlayerEngine? = null,
    private val repository: SoftifyLibraryRepository? = null,
    private val streamResolver: HybridStreamResolver? = null,
    private val lyricsProvider: CompositeLyricsProvider? = null,
    private val spotifyImporter: SpotifyImporter? = null,
    private val enableRemoteCalls: Boolean = false,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<SoftifyUiState> = _state.asStateFlow()

    private var playJob: Job? = null
    private var searchJob: Job? = null
    private var lastObservedStatus: PlaybackStatus = PlaybackStatus.IDLE

    init {
        if (audioEngine != null) {
            scope.launch {
                audioEngine.state.collect { eng ->
                    _state.update { s ->
                        val cur = s.queue.currentTrack
                        val updatedQueue = if (cur != null && eng.durationMs > 0 && cur.durationMs == 0L) {
                            val list = s.queue.tracks.toMutableList()
                            list[s.queue.currentIndex] = cur.copy(durationMs = eng.durationMs)
                            s.queue.copy(tracks = list, positionMs = eng.positionMs)
                        } else {
                            s.queue.copy(positionMs = eng.positionMs)
                        }
                        s.copy(
                            audioState = eng,
                            isPlaying = eng.isPlaying || s.isResolvingStream,
                            queue = updatedQueue,
                            statusMessage = eng.errorMessage ?: s.statusMessage,
                        )
                    }
                    if (eng.status == PlaybackStatus.ENDED && lastObservedStatus != PlaybackStatus.ENDED) {
                        handleTrackEnded()
                    }
                    lastObservedStatus = eng.status
                }
            }
        }
    }

    private fun initialState(): SoftifyUiState {
        val presets = runCatching { core.getEqualizerPresets() }.getOrDefault(emptyList())
        val persistedTracks = repository?.getAllTracks().orEmpty()
        val catalog = if (persistedTracks.isNotEmpty()) {
            persistedTracks
        } else {
            defaultCatalogTracks().also { seeds ->
                seeds.forEach { repository?.saveTrack(it) }
            }
        }
        val persistedPlaylists = repository?.getPlaylists().orEmpty()
        val playlists = if (persistedPlaylists.isNotEmpty()) {
            persistedPlaylists
        } else {
            defaultPlaylists().also { pls ->
                pls.forEach { repository?.savePlaylist(it) }
            }
        }
        val savedQuality = repository?.getSetting("audio_quality")?.let { name ->
            runCatching { AudioQualityPreset.valueOf(name) }.getOrNull()
        } ?: AudioQualityPreset.STANDARD
        val savedLoudness = repository?.getSetting("loudness_profile")?.let { name ->
            runCatching { LoudnessProfile.valueOf(name) }.getOrNull()
        } ?: LoudnessProfile.NORMAL

        val demoLyrics = catalog.firstOrNull()?.let { first ->
            runCatching { core.parseLrcLyrics(first.id, FALLBACK_LRC) }.getOrNull()
        }
        val gain = runCatching {
            core.computeLoudnessGain(savedLoudness, -10.5, 0.95, 0.0)
        }.getOrDefault(1.0)

        return SoftifyUiState(
            queue = QueueState(tracks = catalog, currentIndex = 0, positionMs = 0L),
            qualityPreset = savedQuality,
            loudnessProfile = savedLoudness,
            presets = presets,
            libraryTracks = catalog,
            playlists = playlists,
            activeLyrics = demoLyrics,
            computedGainMultiplier = gain,
        )
    }

    fun setQueue(tracks: List<Track>, startIndex: Int = 0) {
        val clamped = if (tracks.isEmpty()) 0 else startIndex.coerceIn(0, tracks.lastIndex)
        val current = tracks.getOrNull(clamped)
        _state.update { s ->
            s.copy(
                queue = QueueState(tracks = tracks, currentIndex = clamped, positionMs = 0L),
                isPlaying = tracks.isNotEmpty(),
                statusMessage = null,
            )
        }
        if (current != null) {
            resolveAndStartTrack(current)
        }
    }

    fun playTrack(track: Track) {
        val list = _state.value.libraryTracks
        val idx = list.indexOfFirst { it.id == track.id }
        if (idx >= 0) {
            setQueue(list, idx)
        } else {
            val updated = listOf(track) + list
            repository?.saveTrack(track)
            _state.update { it.copy(libraryTracks = updated) }
            setQueue(updated, 0)
        }
    }

    private fun resolveAndStartTrack(track: Track) {
        playJob?.cancel()
        playJob = scope.launch {
            runCatching { repository?.recordPlay(track) }
            val fallbackLyrics = runCatching { core.parseLrcLyrics(track.id, FALLBACK_LRC) }.getOrNull()
            _state.update {
                it.copy(
                    isResolvingStream = enableRemoteCalls && !track.sourceId.startsWith("/"),
                    activeLyrics = fallbackLyrics,
                    statusMessage = null,
                )
            }

            // Fetch synced lyrics in parallel
            if (enableRemoteCalls && lyricsProvider != null) {
                launch {
                    val fetched = runCatching { lyricsProvider.fetchLyrics(track) }.getOrNull()
                    if (fetched != null && _state.value.queue.currentTrack?.id == track.id) {
                        _state.update { it.copy(activeLyrics = fetched) }
                    }
                }
            }

            // Play local file directly, or resolve remote JioSaavn / Piped stream
            if (track.sourceId.startsWith("/") || track.sourceId.startsWith("http")) {
                audioEngine?.playUri(track.sourceId)
                _state.update { it.copy(isResolvingStream = false) }
                return@launch
            }

            if (!enableRemoteCalls || streamResolver == null) {
                _state.update { it.copy(isResolvingStream = false) }
                return@launch
            }

            runCatching {
                streamResolver.resolve(track, _state.value.qualityPreset)
            }.onSuccess { stream ->
                if (_state.value.queue.currentTrack?.id == track.id) {
                    audioEngine?.setVolume(_state.value.computedGainMultiplier.toFloat().coerceIn(0.05f, 1.0f))
                    audioEngine?.playUri(stream.url, stream.headers)
                    _state.update {
                        it.copy(
                            isResolvingStream = false,
                            statusMessage = "Streaming via ${stream.providerName} (${stream.bitrate / 1000} kbps)",
                        )
                    }
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isResolvingStream = false,
                        isPlaying = false,
                        statusMessage = "Stream error: ${err.message ?: "Unable to resolve audio"}",
                    )
                }
            }
        }
    }

    private fun handleTrackEnded() {
        val s = _state.value
        when (s.repeatMode) {
            RepeatMode.ONE -> s.queue.currentTrack?.let(::resolveAndStartTrack)
            RepeatMode.ALL -> skipNext()
            RepeatMode.OFF -> {
                if (s.queue.currentIndex + 1 < s.queue.tracks.size) {
                    skipNext()
                } else {
                    _state.update { it.copy(isPlaying = false) }
                }
            }
        }
    }

    fun togglePlayPause() {
        val next = !_state.value.isPlaying
        if (next) {
            val cur = _state.value.queue.currentTrack
            if (audioEngine?.state?.value?.currentUri == null && cur != null) {
                resolveAndStartTrack(cur)
            } else {
                audioEngine?.resume()
            }
        } else {
            audioEngine?.pause()
        }
        _state.update { it.copy(isPlaying = next) }
    }

    fun skipNext() {
        val s = _state.value
        val tracks = s.queue.tracks
        if (tracks.isEmpty()) return
        val nextIdx = if (s.shuffleEnabled && tracks.size > 1) {
            (s.queue.currentIndex + 2) % tracks.size
        } else {
            val candidate = s.queue.currentIndex + 1
            if (candidate >= tracks.size) {
                if (s.repeatMode == RepeatMode.ALL) 0 else s.queue.currentIndex
            } else {
                candidate
            }
        }
        setQueue(tracks, nextIdx)
    }

    fun skipPrevious() {
        val s = _state.value
        val tracks = s.queue.tracks
        if (tracks.isEmpty()) return
        val prevIdx = if (s.queue.currentIndex > 0) s.queue.currentIndex - 1 else 0
        setQueue(tracks, prevIdx)
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        audioEngine?.seekTo(clamped)
        _state.update { s -> s.copy(queue = s.queue.copy(positionMs = clamped)) }
    }

    fun toggleShuffle() {
        _state.update { it.copy(shuffleEnabled = !it.shuffleEnabled) }
    }

    fun cycleRepeatMode() {
        _state.update { s ->
            val next = when (s.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            s.copy(repeatMode = next)
        }
    }

    fun toggleLike(trackId: String) {
        var newLiked = false
        _state.update { s ->
            val updatedLib = s.libraryTracks.map { t ->
                if (t.id == trackId) {
                    newLiked = !t.isLiked
                    t.copy(isLiked = newLiked)
                } else {
                    t
                }
            }
            val updatedQueue = s.queue.tracks.map { t ->
                if (t.id == trackId) t.copy(isLiked = newLiked) else t
            }
            s.copy(
                libraryTracks = updatedLib,
                queue = s.queue.copy(tracks = updatedQueue),
            )
        }
        repository?.toggleLike(trackId, newLiked)
    }

    fun updateSearchQuery(query: String) {
        val intent = runCatching { core.classifySearchIntent(query) }.getOrDefault(SearchIntent.SONG)
        val localCandidates = _state.value.libraryTracks.map { SearchCandidate(track = it) }
        val localRanked = if (query.isBlank()) {
            localCandidates
        } else {
            runCatching { core.rerankSearch(query, localCandidates) }.getOrDefault(localCandidates)
        }
        _state.update {
            it.copy(
                searchQuery = query,
                searchIntent = intent,
                searchResults = localRanked,
                isSearchingOnline = enableRemoteCalls && query.trim().length >= 2,
            )
        }

        searchJob?.cancel()
        if (!enableRemoteCalls || streamResolver == null || query.trim().length < 2) {
            return
        }
        searchJob = scope.launch {
            delay(320)
            val remoteTracks = runCatching { streamResolver.searchTracks(query.trim(), limit = 20) }
                .getOrDefault(emptyList())
            val merged = (_state.value.libraryTracks + remoteTracks)
                .distinctBy { it.id }
                .map { SearchCandidate(track = it) }
            val reranked = runCatching { core.rerankSearch(query, merged) }.getOrDefault(merged)
            if (_state.value.searchQuery == query) {
                _state.update { it.copy(searchResults = reranked, isSearchingOnline = false) }
            }
        }
    }

    fun selectEqualizerPreset(presetName: String) {
        _state.update { s ->
            val preset = s.presets.firstOrNull { it.name == presetName } ?: return@update s
            val maxBoost = preset.gains.maxOrNull()?.coerceAtLeast(0.0) ?: 0.0
            val gain = runCatching {
                core.computeLoudnessGain(s.loudnessProfile, -10.5, 0.95, maxBoost)
            }.getOrDefault(s.computedGainMultiplier)
            audioEngine?.setVolume(gain.toFloat().coerceIn(0.05f, 1.0f))
            s.copy(
                equalizer = s.equalizer.copy(
                    currentPreset = preset.name,
                    bandGains = preset.gains,
                ),
                computedGainMultiplier = gain,
            )
        }
    }

    fun updateBandGain(index: Int, gainDb: Double) {
        _state.update { s ->
            val gains = s.equalizer.bandGains.toMutableList()
            if (index !in gains.indices) return@update s
            gains[index] = gainDb.coerceIn(-12.0, 12.0)
            val maxBoost = gains.maxOrNull()?.coerceAtLeast(0.0) ?: 0.0
            val gain = runCatching {
                core.computeLoudnessGain(s.loudnessProfile, -10.5, 0.95, maxBoost)
            }.getOrDefault(s.computedGainMultiplier)
            audioEngine?.setVolume(gain.toFloat().coerceIn(0.05f, 1.0f))
            s.copy(
                equalizer = s.equalizer.copy(currentPreset = "Custom", bandGains = gains),
                computedGainMultiplier = gain,
            )
        }
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        _state.update { it.copy(equalizer = it.equalizer.copy(enabled = enabled)) }
    }

    fun setLoudnessProfile(profile: LoudnessProfile) {
        repository?.setSetting("loudness_profile", profile.name)
        _state.update { s ->
            val maxBoost = if (s.equalizer.enabled) {
                s.equalizer.bandGains.maxOrNull()?.coerceAtLeast(0.0) ?: 0.0
            } else {
                0.0
            }
            val gain = runCatching {
                core.computeLoudnessGain(profile, -10.5, 0.95, maxBoost)
            }.getOrDefault(1.0)
            audioEngine?.setVolume(gain.toFloat().coerceIn(0.05f, 1.0f))
            s.copy(loudnessProfile = profile, computedGainMultiplier = gain)
        }
    }

    fun setQualityPreset(preset: AudioQualityPreset) {
        repository?.setSetting("audio_quality", preset.name)
        _state.update { it.copy(qualityPreset = preset) }
    }

    fun setDarkThemeOverride(dark: Boolean?) {
        _state.update { it.copy(darkThemeOverride = dark) }
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        _state.update { it.copy(dynamicColorEnabled = enabled) }
    }

    fun exportPlaylistM3u8(name: String): String =
        runCatching { core.exportM3u8(name, _state.value.libraryTracks) }.getOrDefault("")

    fun scanLocalFolder(path: String): Int {
        val scanned = runCatching { core.scanLocalDirectory(path) }.getOrDefault(emptyList())
        if (scanned.isEmpty()) {
            _state.update { it.copy(statusMessage = "No audio files found in $path") }
            return 0
        }
        val mapped = scanned.mapIndexed { idx, s ->
            Track(
                id = "local_${s.path.hashCode()}_$idx",
                sourceId = s.path,
                title = s.title,
                artist = s.artist,
                album = s.album,
                durationMs = s.durationSeconds * 1000L,
            )
        }
        mapped.forEach { repository?.saveTrack(it) }
        _state.update {
            it.copy(
                libraryTracks = (mapped + it.libraryTracks).distinctBy { t -> t.sourceId },
                statusMessage = "Scanned ${mapped.size} local tracks",
            )
        }
        return mapped.size
    }

    fun importSpotifyPlaylist(playlistUrl: String) {
        val importer = spotifyImporter ?: return
        scope.launch {
            _state.update { it.copy(statusMessage = "Importing Spotify playlist...") }
            runCatching { importer.importPlaylist(playlistUrl) }
                .onSuccess { imported ->
                    val pl = Playlist(
                        id = "sp_${currentTimeMs()}",
                        name = imported.title,
                        description = imported.description,
                        isImported = true,
                        sourceUrl = imported.sourceUrl,
                        createdAtMs = currentTimeMs(),
                        trackCount = imported.tracks.size,
                    )
                    repository?.savePlaylist(pl, imported.tracks)
                    _state.update { s ->
                        s.copy(
                            playlists = listOf(pl) + s.playlists,
                            libraryTracks = (imported.tracks + s.libraryTracks).distinctBy { it.id },
                            statusMessage = "Imported ${imported.tracks.size} tracks into '${pl.name}'",
                        )
                    }
                }
                .onFailure { err ->
                    _state.update { it.copy(statusMessage = "Import failed: ${err.message}") }
                }
        }
    }

    fun syncWithFleetServer(deviceId: String, platform: String, model: String) {
        if (!enableRemoteCalls) return
        val client = SoftifyConnectClient(_state.value.serverUrl)
        scope.launch {
            runCatching {
                client.syncDevice(
                    deviceId = deviceId,
                    platform = platform,
                    deviceModel = model,
                    osVersion = "KMP",
                    appVersion = "4.0.3",
                )
            }.onSuccess { res ->
                _state.update {
                    it.copy(
                        fleetAllowed = res.allowed,
                        statusMessage = res.banner ?: if (res.allowed) "Connected to Fleet Server" else res.reason,
                    )
                }
            }
        }
    }

    fun clearStatusMessage() {
        _state.update { it.copy(statusMessage = null) }
    }

    companion object {
        fun createWithAudio(): SoftifyAppController {
            val core = SoftifyCoreService()
            val repo = runCatching { SoftifyLibraryRepository(inMemory = false) }.getOrNull()
            val saavn = SaavnStreamResolver(core)
            val hybrid = HybridStreamResolver(saavn)
            val lyrics = CompositeLyricsProvider(core)
            val importer = SpotifyImporter()
            val engine = runCatching { createAudioPlayerEngine() }.getOrNull()
            return SoftifyAppController(
                core = core,
                audioEngine = engine,
                repository = repo,
                streamResolver = hybrid,
                lyricsProvider = lyrics,
                spotifyImporter = importer,
                enableRemoteCalls = true,
            )
        }
    }
}
