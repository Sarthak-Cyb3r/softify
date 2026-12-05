package com.softify.shared.state

import com.softify.shared.audio.AudioEngineState
import com.softify.shared.audio.AudioPlayerEngine
import com.softify.shared.audio.CacheState
import com.softify.shared.audio.CrossmixDirector
import com.softify.shared.audio.CrossmixLength
import com.softify.shared.audio.CrossmixMode
import com.softify.shared.audio.CrossmixStyle
import com.softify.shared.audio.CrossmixTempoMatch
import com.softify.shared.audio.OfflineCacheManager
import com.softify.shared.audio.PlaybackStatus
import com.softify.shared.audio.audiolab.AudioLabDspMapper
import com.softify.shared.audio.audiolab.AudioLabState
import com.softify.shared.audio.audiolab.AutoEqCorrection
import com.softify.shared.audio.audiolab.EightDSettings
import com.softify.shared.audio.audiolab.EqPreset
import com.softify.shared.audio.audiolab.EqPresets
import com.softify.shared.audio.audiolab.EqSettings
import com.softify.shared.audio.audiolab.FxPreset
import com.softify.shared.audio.audiolab.LoudnessSettings
import com.softify.shared.audio.audiolab.PlaybackSettings
import com.softify.shared.audio.audiolab.ReverbSettings
import com.softify.shared.audio.audiolab.SpatialSettings
import com.softify.shared.audio.audiolab.StageSettings
import com.softify.shared.audio.audiolab.VolumeSettings
import com.softify.shared.audio.createAudioPlayerEngine
import com.softify.shared.audio.createOfflineCacheManager
import com.softify.shared.db.SoftifyLibraryRepository
import com.softify.shared.db.currentTimeMs
import com.softify.shared.domain.ArtistPageData
import com.softify.shared.domain.ArtistSummary
import com.softify.shared.domain.AudioQualityPreset
import com.softify.shared.domain.EqualizerPreset
import com.softify.shared.domain.EqualizerState
import com.softify.shared.domain.GenreDetailResult
import com.softify.shared.domain.GenreDetailSection
import com.softify.shared.domain.ImportedPlaylistData
import com.softify.shared.domain.LoudnessProfile
import com.softify.shared.domain.MoodGenreSection
import com.softify.shared.domain.Playlist
import com.softify.shared.domain.QueueState
import com.softify.shared.domain.RecommendationCandidate
import com.softify.shared.domain.ReleaseInfo
import com.softify.shared.domain.RepeatMode
import com.softify.shared.domain.SearchCandidate
import com.softify.shared.domain.SearchIntent
import com.softify.shared.domain.SearchItemKind
import com.softify.shared.domain.SearchMatchCandidate
import com.softify.shared.domain.SearchResultRanker
import com.softify.shared.domain.SyncedLyrics
import com.softify.shared.domain.Track
import com.softify.shared.domain.TrackMatcher
import com.softify.shared.engine.SoftifyCoreService
import com.softify.shared.engine.SoftifyRustBridge
import com.softify.shared.network.AppleMusicPlaylistImporter
import com.softify.shared.network.AuthService
import com.softify.shared.network.CanvasArtworkClient
import com.softify.shared.network.CompositeLyricsProvider
import com.softify.shared.network.GithubUpdateChecker
import com.softify.shared.network.HybridStreamResolver
import com.softify.shared.network.InnerTubeBrowseClient
import com.softify.shared.network.LastFmScrobblerClient
import com.softify.shared.network.ListenBrainzClient
import com.softify.shared.network.ModuleStoreClient
import com.softify.shared.network.ModuleStoreState
import com.softify.shared.network.SaavnStreamResolver
import com.softify.shared.network.ServiceAuthTokens
import com.softify.shared.network.ShazamRecognitionClient
import com.softify.shared.network.SoftifyConnectClient
import com.softify.shared.network.SpotifyImporter
import com.softify.shared.network.YouTubePlaylistImporter
import io.ktor.util.encodeBase64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

data class Spatial3DState(
    val enabled: Boolean = false,
    val roomPreset: String = "Studio",
    val roomMaterial: String = "Wood",
    val roomSize: Float = 0.6f,
    val walls: Int = 1,
    val nodesFlat: List<Float> = emptyList(),
)

data class ReverbState(
    val enabled: Boolean = false,
    val presetName: String = "Room",
    val mix: Float = 24f,
    val roomSize: Float = 34f,
    val damping: Float = 52f,
    val wet: Float = 28f,
    val dry: Float = 84f,
    val width: Float = 65f,
    val preDelayMs: Float = 12f,
)

const val CURRENT_APP_VERSION = "5.0.0"

data class SoftifyUiState(
    val queue: QueueState = QueueState(),
    val isPlaying: Boolean = false,
    val isResolvingStream: Boolean = false,
    val isSearchingOnline: Boolean = false,
    val isRefreshingRecommendations: Boolean = false,
    val statusMessage: String? = null,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val shuffleEnabled: Boolean = false,
    val showSearchVariants: Boolean = false,
    val qualityPreset: AudioQualityPreset = AudioQualityPreset.HIGH,
    val loudnessProfile: LoudnessProfile = LoudnessProfile.NORMAL,
    val computedGainMultiplier: Double = 1.0,
    val equalizer: EqualizerState = EqualizerState(),
    val presets: List<EqualizerPreset> = emptyList(),
    val libraryTracks: List<Track> = emptyList(),
    val recommendations: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val searchQuery: String = "",
    val searchIntent: SearchIntent = SearchIntent.SONG,
    val searchResults: List<SearchCandidate> = emptyList(),
    val searchAlbums: List<Playlist> = emptyList(),
    val searchPlaylists: List<Playlist> = emptyList(),
    val searchArtists: List<ArtistSummary> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    val searchSuggestions: List<String> = emptyList(),
    val activeArtistPage: ArtistPageData? = null,
    val isLoadingArtistPage: Boolean = false,
    val activeLyrics: SyncedLyrics? = null,
    val lyricsOffsetMs: Long = 0L,
    val activeLyricsProvider: String = "Auto",
    val activeStreamCodecLabel: String? = null,
    val activeStreamProvider: String? = null,
    val sleepTimerRemainingSec: Long? = null,
    val sleepTimerAfterTrack: Boolean = false,
    val darkThemeOverride: Boolean? = null,
    val dynamicColorEnabled: Boolean = false,
    val serverUrl: String = "http://localhost:3000",
    val fleetAllowed: Boolean? = null,
    val audioState: AudioEngineState = AudioEngineState(),
    val material3UiReady: Boolean = true,
    val showOnboarding: Boolean = false,
    val showWhatsNew: Boolean = false,
    val whatsNewVersion: String = CURRENT_APP_VERSION,
    val username: String = "Listener",
    val profileCardNumber: String = "48791826126",
    val autoCrossfadeEnabled: Boolean = true,
    val gaplessEnabled: Boolean = true,
    val spatial3D: Spatial3DState = Spatial3DState(),
    val reverb: ReverbState = ReverbState(),
    val activeAutoEqProfile: String? = null,
    val topSearchResult: SearchMatchCandidate? = null,
    val moodGenreSections: List<MoodGenreSection> = emptyList(),
    val isLoadingMoodsAndGenres: Boolean = false,
    val activeGenreDetail: GenreDetailResult? = null,
    val isLoadingGenreDetail: Boolean = false,
    val latestRelease: ReleaseInfo? = null,
    val isCheckingUpdates: Boolean = false,
    val cacheState: CacheState = CacheState(),
    val cacheLimitMb: Int = 1024,
    val moduleStoreState: ModuleStoreState = ModuleStoreState(),
    val connectedServices: Set<AuthService> = emptySet(),
    val lastFmUsername: String? = null,
    val scrobblingEnabled: Boolean = false,
    val shazamRecognizing: Boolean = false,
    val lastShazamResult: String? = null,
    val crossmixStyle: CrossmixStyle = CrossmixStyle.SMOOTH_BLEND,
    val activeCanvasUrl: String? = null,
    val moodGenres: List<MoodGenreSection> = emptyList(),
    val selectedGenreDetail: GenreDetailResult? = null,
    val eightDEnabled: Boolean = false,
    val eightDRateHz: Float = 0.15f,
    val monoEnabled: Boolean = false,
    val dolbyAtmosEnabled: Boolean = false,
    val updateProgress: Float? = null,
    val artistAlbums: List<Track> = emptyList(),
    val selectedArtistName: String? = null,
    val audioLab: AudioLabState = AudioLabState(),
    val crossmixMode: CrossmixMode = CrossmixMode.CROSSMIX,
    val crossfadeDurationSec: Float = 5f,
    val crossmixLength: CrossmixLength = CrossmixLength.MEDIUM,
    val crossmixTempoMatch: CrossmixTempoMatch = CrossmixTempoMatch.FULL,
    val crossmixGapless: Boolean = true,
    val crossmixAlwaysMix: Boolean = true,
    val crossmixStunts: Boolean = true,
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
    private val browseClient: InnerTubeBrowseClient? = null,
    private val updateChecker: GithubUpdateChecker? = null,
    private val appleMusicImporter: AppleMusicPlaylistImporter? = null,
    private val youtubePlaylistImporter: YouTubePlaylistImporter? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val effectiveBrowseClient: InnerTubeBrowseClient? =
        browseClient ?: if (enableRemoteCalls) InnerTubeBrowseClient() else null
    private val effectiveUpdateChecker: GithubUpdateChecker? =
        updateChecker ?: if (enableRemoteCalls) GithubUpdateChecker() else null
    private val effectiveSpotifyImporter: SpotifyImporter? =
        spotifyImporter ?: if (enableRemoteCalls) SpotifyImporter() else null
    private val effectiveAppleMusicImporter: AppleMusicPlaylistImporter? =
        appleMusicImporter ?: if (enableRemoteCalls) AppleMusicPlaylistImporter() else null
    private val effectiveYoutubePlaylistImporter: YouTubePlaylistImporter? =
        youtubePlaylistImporter ?: effectiveBrowseClient?.let { YouTubePlaylistImporter(it) }
            ?: if (enableRemoteCalls) YouTubePlaylistImporter() else null
    private val trackMatcher = TrackMatcher()
    private val artistSkipPenalties = mutableMapOf<String, Int>()
    private val moduleStoreClient = ModuleStoreClient()
    private val shazamClient = ShazamRecognitionClient()
    private val lastFmClient = LastFmScrobblerClient(
        apiKey = "",
        apiSecret = "",
        sessionKey = repository?.getSetting("lastfm_session_key"),
    )
    private val listenBrainzClient = ListenBrainzClient(
        userToken = repository?.getSetting("listenbrainz_token"),
    )
    private val canvasArtworkClient = CanvasArtworkClient()
    private val crossmixDirector = CrossmixDirector()
    private var dspHandle: Long = runCatching { SoftifyRustBridge.dspCreate(48_000.0, 2) }.getOrDefault(0L)
    private var wipeV5CachePending: Boolean = false
    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<SoftifyUiState> = _state.asStateFlow()
    private val cacheManager: OfflineCacheManager? = runCatching {
        createOfflineCacheManager(cacheLimitMb = _state.value.cacheLimitMb)
    }.getOrNull()

    private var playJob: Job? = null
    private var searchJob: Job? = null
    private var radioJob: Job? = null
    private var browseJob: Job? = null
    private var updateJob: Job? = null
    private var artistJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var crossmixFadeInJob: Job? = null
    @Volatile
    private var crossmixHandoverTrackId: String? = null
    private val genreDetailCache = mutableMapOf<String, GenreDetailResult>()
    private var lastObservedStatus: PlaybackStatus = PlaybackStatus.IDLE
    private var lastPlayedTrackId: String? = null

    init {
        if (wipeV5CachePending) {
            wipeV5CachePending = false
            cacheManager?.clearPlayerCache()
        }
        cacheManager?.let { manager ->
            scope.launch {
                manager.state.collect { cs ->
                    _state.update { it.copy(cacheState = cs) }
                }
            }
        }
        scope.launch {
            moduleStoreClient.state.collect { ms ->
                _state.update { it.copy(moduleStoreState = ms) }
            }
        }
        if (enableRemoteCalls) {
            if (streamResolver != null || effectiveBrowseClient != null) {
                scope.launch {
                    val s = _state.value
                    val seed = s.libraryTracks.firstOrNull { it.isLiked }
                        ?: s.libraryTracks.firstOrNull()
                        ?: runCatching { repository?.getRecentHistory(1)?.firstOrNull() }.getOrNull()
                    if (seed != null) {
                        refreshOnlineRecommendations(seed = seed, updateUpcomingQueue = false)
                    } else {
                        refreshEmptyLibraryRecommendations()
                    }
                }
            }
            checkForUpdates(silent = true)
            syncWithFleetServer(
                deviceId = resolveOrCreateDeviceId(),
                platform = "KMP",
                model = "Softify",
            )
        }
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
                        crossmixHandoverTrackId = null
                        handleTrackEnded()
                    } else if (eng.isPlaying && eng.status == PlaybackStatus.READY && eng.durationMs > 12_000L) {
                        handleCrossmixTick(eng.positionMs, eng.durationMs)
                    }
                    lastObservedStatus = eng.status
                }
            }
        }
    }

    private fun initialState(): SoftifyUiState {
        if (enableRemoteCalls && repository != null && repository.getSetting("wipe_v5_done") != "1") {
            repository.wipeAllUserData()
            wipeV5CachePending = true
            repository.setSetting("wipe_v5_done", "1")
        }
        val presets = runCatching { core.getEqualizerPresets() }.getOrDefault(emptyList())
        val persistedTracks = repository?.getAllTracks().orEmpty()
        val catalog = if (persistedTracks.isNotEmpty() || enableRemoteCalls) {
            persistedTracks
        } else {
            defaultCatalogTracks().also { seeds ->
                seeds.forEach { repository?.saveTrack(it) }
            }
        }
        val persistedPlaylists = repository?.getPlaylists().orEmpty()
        val playlists = if (persistedPlaylists.isNotEmpty() || enableRemoteCalls) {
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
        val recentHistory = runCatching { repository?.getRecentHistory(40).orEmpty() }.getOrDefault(emptyList())
        val initialRecs = computeRecommendations(
            seed = recentHistory.firstOrNull() ?: catalog.firstOrNull { it.isLiked },
            pool = catalog + recentHistory,
            history = recentHistory,
            liked = catalog.filter { it.isLiked },
            limit = 16,
        )
        val initialQueueTracks = if (initialRecs.isNotEmpty()) initialRecs else catalog

        val onboardingDone = repository?.getSetting("onboarding_completed") == "true"
        val showWhatsNew = repository?.getSetting("last_seen_whats_new_version") != CURRENT_APP_VERSION
        val savedUsername = repository?.getSetting("username")?.takeIf { it.isNotBlank() } ?: "Listener"
        val savedCardNumber = repository?.getSetting("profile_card_number")?.takeIf { it.isNotBlank() }
            ?: (100_000_000_00L + (currentTimeMs() % 899_999_999_99L)).toString().also {
                repository?.setSetting("profile_card_number", it)
            }
        val savedCrossfade = repository?.getSetting("auto_crossfade")?.toBooleanStrictOrNull() ?: true
        val savedGapless = repository?.getSetting("gapless_playback")?.toBooleanStrictOrNull() ?: true
        val savedSpatialEnabled = repository?.getSetting("spatial_3d_enabled")?.toBooleanStrictOrNull() ?: false
        val savedEightDEnabled = repository?.getSetting("eight_d_enabled")?.toBooleanStrictOrNull() ?: false
        val savedEightDRateHz = repository?.getSetting("eight_d_rate_hz")?.toFloatOrNull()?.coerceIn(0.05f, 2.0f) ?: 0.15f
        val savedMonoEnabled = repository?.getSetting("mono_enabled")?.toBooleanStrictOrNull() ?: false
        val savedDolbyAtmosEnabled = repository?.getSetting("dolby_atmos_enabled")?.toBooleanStrictOrNull() ?: false
        val savedReverbEnabled = repository?.getSetting("reverb_enabled")?.toBooleanStrictOrNull() ?: false
        val savedReverbPreset = repository?.getSetting("reverb_preset")?.takeIf { it.isNotBlank() } ?: "Room"
        val savedCacheLimitMb = repository?.getSetting("cache_limit_mb")?.toIntOrNull()?.coerceIn(128, 16384) ?: 1024
        val savedScrobbling = repository?.getSetting("scrobbling_enabled")?.toBooleanStrictOrNull() ?: false
        val savedLastFmUser = repository?.getSetting("lastfm_username")?.takeIf { it.isNotBlank() }
        val savedCrossmixStyle = repository?.getSetting("crossmix_style")?.let { name ->
            runCatching { CrossmixStyle.valueOf(name) }.getOrNull()
        } ?: CrossmixStyle.SMOOTH_BLEND
        val connectedServices = runCatching {
            repository?.getAllAuthTokens().orEmpty()
                .filter { it.hasValidCredentials() }
                .map { it.service }
                .toSet()
        }.getOrDefault(emptySet())

        return SoftifyUiState(
            queue = QueueState(tracks = initialQueueTracks, currentIndex = 0, positionMs = 0L),
            qualityPreset = savedQuality,
            loudnessProfile = savedLoudness,
            presets = presets,
            libraryTracks = catalog,
            recommendations = initialRecs,
            playlists = playlists,
            activeLyrics = demoLyrics,
            computedGainMultiplier = gain,
            showOnboarding = !onboardingDone,
            showWhatsNew = showWhatsNew,
            whatsNewVersion = CURRENT_APP_VERSION,
            username = savedUsername,
            profileCardNumber = savedCardNumber,
            autoCrossfadeEnabled = savedCrossfade,
            gaplessEnabled = savedGapless,
            spatial3D = Spatial3DState(enabled = savedSpatialEnabled),
            reverb = ReverbState(enabled = savedReverbEnabled, presetName = savedReverbPreset),
            cacheLimitMb = savedCacheLimitMb,
            moduleStoreState = moduleStoreClient.state.value,
            connectedServices = connectedServices,
            lastFmUsername = savedLastFmUser,
            scrobblingEnabled = savedScrobbling,
            crossmixStyle = savedCrossmixStyle,
            eightDEnabled = savedEightDEnabled,
            eightDRateHz = savedEightDRateHz,
            monoEnabled = savedMonoEnabled,
            dolbyAtmosEnabled = savedDolbyAtmosEnabled,
        )
    }

    private fun resolveOrCreateDeviceId(): String {
        val existing = repository?.getSetting("device_id")?.takeIf { it.isNotBlank() }
        if (existing != null) return existing
        val generated = "softify_${currentTimeMs()}_${(1000..9999).random()}"
        repository?.setSetting("device_id", generated)
        return generated
    }

    private fun normalizeArtistKey(artist: String): String =
        artist.lowercase().substringBefore(',').substringBefore('&').substringBefore("feat").trim()

    private fun normalizedTrackKey(track: Track): String {
        val normTitle = TrackMatcher.normalizeTitle(track.title)
        val primaryArtist = TrackMatcher.splitArtists(track.artist).firstOrNull().orEmpty()
        val normArtist = TrackMatcher.normalizeText(primaryArtist)
        return if (normTitle.isBlank() && normArtist.isBlank()) track.id else "$normTitle|$normArtist"
    }

    private fun computeRecommendations(
        seed: Track?,
        pool: List<Track>,
        history: List<Track> = repository?.getRecentHistory(40).orEmpty(),
        liked: List<Track> = pool.filter { it.isLiked },
        limit: Int = 18,
    ): List<Track> {
        val snoozedArtists = runCatching { repository?.getActiveSnoozedArtists().orEmpty() }.getOrDefault(emptySet())
        val tasteProfiles = runCatching {
            repository?.getAllTasteProfiles().orEmpty().associateBy { it.entityKey }
        }.getOrDefault(emptyMap())
        val cooccurrences = if (seed != null) {
            runCatching {
                repository?.getCooccurrencesForTrack(seed.id, limit = 50).orEmpty()
                    .associate { it.targetTrackId to it.weight }
            }.getOrDefault(emptyMap())
        } else {
            emptyMap()
        }

        val uniquePool = pool
            .filter { !it.isUnavailable }
            .distinctBy { "${core.normalizeSearchQuery(it.title)}|${normalizeArtistKey(it.artist)}" }
            .filter { seed == null || it.id != seed.id }
            .filter { normalizeArtistKey(it.artist) !in snoozedArtists }

        if (uniquePool.isEmpty()) return emptyList()

        val likedArtists = liked.map { normalizeArtistKey(it.artist) }.toSet()
        val recentIds = history.mapIndexed { idx, t -> t.id to (1.0 - idx.toDouble() / 45.0).coerceAtLeast(0.1) }.toMap()
        val recentArtists = history.map { normalizeArtistKey(it.artist) }.toSet()
        val seedArtist = seed?.let { normalizeArtistKey(it.artist) }
        val seedWords = seed?.title?.let { core.normalizeSearchQuery(it).split(" ").filter { w -> w.length > 2 }.toSet() }.orEmpty()

        val candidates = uniquePool.map { candidate ->
            val candArtist = normalizeArtistKey(candidate.artist)
            val candWords = core.normalizeSearchQuery(candidate.title).split(" ").filter { w -> w.length > 2 }.toSet()
            val wordOverlap = if (seedWords.isNotEmpty() && candWords.isNotEmpty()) {
                (seedWords intersect candWords).size.toDouble() / seedWords.size.coerceAtLeast(1)
            } else {
                0.0
            }
            val sameAlbum = seed?.album != null && candidate.album != null &&
                seed.album.equals(candidate.album, ignoreCase = true)
            val persistedArtistScore = tasteProfiles["artist:$candArtist"]?.score ?: 0.0
            val persistedBoost = (persistedArtistScore / 20.0).coerceIn(-0.2, 0.25)
            val baseTasteSim = when {
                candArtist in likedArtists -> 0.85
                candArtist in recentArtists -> 0.65
                candidate.isLiked -> 0.80
                else -> 0.25
            }
            val tasteSim = (baseTasteSim + persistedBoost).coerceIn(0.0, 1.0)
            val persistedCooc = ((cooccurrences[candidate.id] ?: 0.0) / 5.0).coerceIn(0.0, 0.5)
            val cooccurrence = when {
                seedArtist != null && candArtist == seedArtist -> 0.92
                sameAlbum -> 0.88
                else -> (wordOverlap * 0.6 + if (candArtist in recentArtists) 0.3 else 0.0 + persistedCooc).coerceAtMost(1.0)
            }
            val recency = recentIds[candidate.id] ?: 0.0
            val novelty = if (candidate.id !in recentIds) 0.85 else 0.2
            val skips = (artistSkipPenalties[candArtist] ?: 0).toDouble()

            RecommendationCandidate(
                track = candidate,
                features = mapOf(
                    "taste_sim" to tasteSim,
                    "cooccurrence" to cooccurrence,
                    "recency" to recency,
                    "novelty" to novelty,
                    "artist_skip_penalty" to skips,
                ),
            )
        }

        val ranked = runCatching {
            core.rankRecommendations(candidates).map { it.track }
        }.getOrElse { uniquePool }

        return runCatching {
            core.applyMmrDiversity(ranked, maxPerArtist = 2, lambda = 0.72)
        }.getOrElse { ranked }.take(limit)
    }

    private suspend fun refreshOnlineRecommendations(seed: Track, updateUpcomingQueue: Boolean) {
        val resolver = streamResolver ?: return
        _state.update { it.copy(isRefreshingRecommendations = true) }
        val artistQuery = normalizeArtistKey(seed.artist).ifBlank { seed.artist }
        val discovered = buildList {
            if (artistQuery.isNotBlank()) {
                addAll(runCatching { resolver.searchTracks(artistQuery, limit = 15) }.getOrDefault(emptyList()))
            }
            if (seed.title.isNotBlank()) {
                addAll(runCatching { resolver.searchTracks("${seed.title} radio", limit = 10) }.getOrDefault(emptyList()))
            }
        }
        val currentState = _state.value
        val combinedPool = currentState.libraryTracks + discovered + currentState.recommendations
        val nextRecs = computeRecommendations(
            seed = seed,
            pool = combinedPool,
            liked = currentState.libraryTracks.filter { it.isLiked },
            limit = 20,
        )
        _state.update { s ->
            val updatedQueue = if (updateUpcomingQueue && s.queue.currentTrack?.id == seed.id) {
                val head = s.queue.tracks.take((s.queue.currentIndex + 1).coerceAtLeast(1))
                    .distinctBy(::normalizedTrackKey)
                val headKeys = head.map(::normalizedTrackKey).toSet()
                val tail = nextRecs.filter { normalizedTrackKey(it) !in headKeys }
                    .distinctBy(::normalizedTrackKey)
                s.queue.copy(tracks = head + tail)
            } else {
                s.queue
            }
            s.copy(
                recommendations = if (nextRecs.isNotEmpty()) nextRecs else s.recommendations,
                queue = updatedQueue,
                isRefreshingRecommendations = false,
            )
        }
    }

    private suspend fun refreshEmptyLibraryRecommendations() {
        _state.update { it.copy(isRefreshingRecommendations = true) }
        val moodSections = runCatching { effectiveBrowseClient?.fetchMoodsAndGenres().orEmpty() }
            .getOrDefault(emptyList())
        val browseTracks = runCatching {
            val firstItem = moodSections.flatMap { it.items }.firstOrNull()
            if (firstItem != null) {
                effectiveBrowseClient?.browse(firstItem.browseId, firstItem.params)
                    ?.sections?.flatMap { it.tracks }.orEmpty()
            } else {
                emptyList()
            }
        }.getOrDefault(emptyList())
        val resolver = streamResolver
        val searchTracks = if (browseTracks.size < 12 && resolver != null) {
            runCatching { resolver.searchTracks("top hits", limit = 20) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val combined = (browseTracks + searchTracks)
            .filter { !it.isUnavailable }
            .distinctBy(::normalizedTrackKey)
            .take(20)
        _state.update { s ->
            s.copy(
                recommendations = if (combined.isNotEmpty()) combined else s.recommendations,
                moodGenreSections = if (s.moodGenreSections.isEmpty() && moodSections.isNotEmpty()) {
                    moodSections
                } else {
                    s.moodGenreSections
                },
                isRefreshingRecommendations = false,
            )
        }
    }

    fun refreshRecommendationsNow() {
        val s = _state.value
        val seed = s.queue.currentTrack
            ?: s.libraryTracks.firstOrNull { it.isLiked }
            ?: s.libraryTracks.firstOrNull()
            ?: runCatching { repository?.getRecentHistory(1)?.firstOrNull() }.getOrNull()
        if (seed == null) {
            if (enableRemoteCalls) {
                radioJob?.cancel()
                radioJob = scope.launch { refreshEmptyLibraryRecommendations() }
            }
            return
        }
        val localRecs = computeRecommendations(
            seed = seed,
            pool = s.libraryTracks + s.recommendations,
            liked = s.libraryTracks.filter { it.isLiked },
            limit = 20,
        )
        _state.update { it.copy(recommendations = localRecs) }
        if (enableRemoteCalls && streamResolver != null) {
            radioJob?.cancel()
            radioJob = scope.launch {
                refreshOnlineRecommendations(seed = seed, updateUpcomingQueue = false)
            }
        }
    }

    fun setQueue(tracks: List<Track>, startIndex: Int = 0) {
        val target = tracks.getOrNull(if (tracks.isEmpty()) 0 else startIndex.coerceIn(0, tracks.lastIndex))
        val deduped = tracks.distinctBy(::normalizedTrackKey)
        val clamped = if (target == null || deduped.isEmpty()) {
            0
        } else {
            deduped.indexOfFirst { it.id == target.id }
                .takeIf { it >= 0 }
                ?: deduped.indexOfFirst { normalizedTrackKey(it) == normalizedTrackKey(target) }.coerceAtLeast(0)
        }
        val current = deduped.getOrNull(clamped)
        _state.update { s ->
            s.copy(
                queue = QueueState(tracks = deduped, currentIndex = clamped, positionMs = 0L),
                isPlaying = deduped.isNotEmpty(),
                statusMessage = null,
            )
        }
        if (current != null) {
            resolveAndStartTrack(current)
        }
    }

    fun enqueueTrack(track: Track) {
        val s = _state.value
        if (s.queue.tracks.isEmpty()) {
            playTrack(track)
            return
        }
        val key = normalizedTrackKey(track)
        if (s.queue.tracks.any { normalizedTrackKey(it) == key }) {
            _state.update { it.copy(statusMessage = "'${track.title}' is already in the queue") }
            return
        }
        _state.update { cur ->
            cur.copy(
                queue = cur.queue.copy(tracks = cur.queue.tracks + track),
                statusMessage = "Added '${track.title}' to queue",
            )
        }
    }

    fun openArtistPage(browseId: String, name: String) {
        val client = effectiveBrowseClient ?: return
        artistJob?.cancel()
        artistJob = scope.launch {
            _state.update {
                it.copy(
                    selectedArtistName = name,
                    activeArtistPage = ArtistPageData(browseId = browseId, name = name),
                    isLoadingArtistPage = true,
                )
            }
            val page = runCatching {
                withTimeoutOrNull(7_000L) { client.fetchArtistPage(browseId, name) }
            }.getOrNull()
            _state.update {
                it.copy(
                    activeArtistPage = page ?: it.activeArtistPage,
                    isLoadingArtistPage = false,
                )
            }
        }
    }

    fun setLyricsOffsetMs(offsetMs: Long) {
        _state.update { it.copy(lyricsOffsetMs = offsetMs.coerceIn(-3000L, 3000L)) }
    }

    fun startSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            _state.update { it.copy(sleepTimerRemainingSec = null, sleepTimerAfterTrack = false) }
            return
        }
        val totalSec = minutes * 60L
        _state.update {
            it.copy(
                sleepTimerRemainingSec = totalSec,
                sleepTimerAfterTrack = false,
                statusMessage = "Sleep timer set for $minutes min",
            )
        }
        sleepTimerJob = scope.launch {
            var remaining = totalSec
            while (remaining > 0) {
                delay(1000L)
                remaining--
                _state.update { it.copy(sleepTimerRemainingSec = remaining) }
            }
            audioEngine?.pause()
            _state.update {
                it.copy(
                    isPlaying = false,
                    sleepTimerRemainingSec = null,
                    statusMessage = "Sleep timer ended",
                )
            }
        }
    }

    fun setSleepTimerAfterTrack() {
        sleepTimerJob?.cancel()
        _state.update {
            it.copy(
                sleepTimerRemainingSec = null,
                sleepTimerAfterTrack = true,
                statusMessage = "Playback will pause after this track",
            )
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        _state.update { it.copy(sleepTimerRemainingSec = null, sleepTimerAfterTrack = false) }
    }

    fun startRadioFromTrack(track: Track) {
        _state.update { it.copy(statusMessage = "Starting radio from ${track.title}...") }
        playTrack(track)
    }

    fun recordSearchHistory(query: String) {
        val clean = query.trim()
        if (clean.length < 2) return
        _state.update { s ->
            val updated = (listOf(clean) + s.searchHistory.filterNot { it.equals(clean, ignoreCase = true) }).take(15)
            s.copy(searchHistory = updated)
        }
    }

    fun removeSearchHistoryItem(query: String) {
        _state.update { s ->
            s.copy(searchHistory = s.searchHistory.filterNot { it == query })
        }
    }

    fun clearSearchHistory() {
        _state.update { it.copy(searchHistory = emptyList()) }
    }

    fun closeArtistPage() {
        _state.update { it.copy(activeArtistPage = null, isLoadingArtistPage = false) }
    }

    fun playRemoteAlbum(album: Playlist) {
        val client = effectiveBrowseClient ?: return
        scope.launch {
            _state.update { it.copy(statusMessage = "Loading ${album.name}...") }
            val detail = runCatching { client.browse(album.id) }.getOrNull()
            val tracks = detail?.sections?.flatMap { it.tracks }.orEmpty().map { t ->
                t.copy(
                    album = t.album ?: album.name,
                    coverUrl = t.coverUrl ?: album.coverUrl,
                )
            }
            if (tracks.isNotEmpty()) {
                setQueue(tracks, 0)
            } else {
                updateSearchQuery(album.name)
            }
        }
    }

    fun playQueueIndex(index: Int) {
        val tracks = _state.value.queue.tracks
        if (index in tracks.indices) {
            setQueue(tracks, index)
        }
    }

    fun playTrack(track: Track) {
        val s = _state.value
        val updatedLib = if (s.libraryTracks.any { it.id == track.id }) {
            s.libraryTracks
        } else {
            repository?.saveTrack(track)
            listOf(track) + s.libraryTracks
        }
        val recommendedTail = computeRecommendations(
            seed = track,
            pool = updatedLib + s.recommendations,
            liked = updatedLib.filter { it.isLiked },
            limit = 18,
        )
        val trackKey = normalizedTrackKey(track)
        val dynamicQueue = (listOf(track) + recommendedTail.filter { normalizedTrackKey(it) != trackKey })
            .distinctBy(::normalizedTrackKey)
        _state.update {
            it.copy(
                libraryTracks = updatedLib,
                recommendations = recommendedTail.ifEmpty { it.recommendations },
            )
        }
        setQueue(dynamicQueue, 0)
        if (enableRemoteCalls && streamResolver != null) {
            radioJob?.cancel()
            radioJob = scope.launch {
                refreshOnlineRecommendations(seed = track, updateUpcomingQueue = true)
            }
        }
    }

    private fun resolveAndStartTrack(track: Track) {
        playJob?.cancel()
        crossmixFadeInJob?.cancel()
        val isCrossmixStart = crossmixHandoverTrackId == track.id
        if (!isCrossmixStart) {
            audioEngine?.stop()
        }
        playJob = scope.launch {
            runCatching {
                repository?.recordPlay(track)
                val artistKey = normalizeArtistKey(track.artist)
                if (artistKey.isNotBlank()) {
                    repository?.incrementTasteProfile("artist:$artistKey", 1.0)
                }
                repository?.incrementTasteProfile("track:${track.id}", 0.5)
                val prevId = lastPlayedTrackId
                if (prevId != null && prevId != track.id) {
                    repository?.recordCooccurrence(prevId, track.id, 1.0)
                }
                lastPlayedTrackId = track.id
            }
            val fallbackLyrics = runCatching { core.parseLrcLyrics(track.id, FALLBACK_LRC) }.getOrNull()
            val cachedUri = cacheManager?.resolveCachedUri(track.id)
            _state.update {
                it.copy(
                    isResolvingStream = enableRemoteCalls && cachedUri == null && !track.sourceId.startsWith("/"),
                    activeLyrics = fallbackLyrics,
                    activeCanvasUrl = null,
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

            // Fetch animated canvas artwork in parallel
            if (enableRemoteCalls) {
                launch {
                    val canvas = runCatching { canvasArtworkClient.fetchCanvasArtwork(track) }.getOrNull()
                    if (_state.value.queue.currentTrack?.id == track.id) {
                        _state.update { it.copy(activeCanvasUrl = canvas?.videoUrl) }
                    }
                }
            }

            // Submit now-playing scrobble when enabled
            if (enableRemoteCalls && _state.value.scrobblingEnabled) {
                launch {
                    runCatching { lastFmClient.updateNowPlaying(track) }
                    runCatching { listenBrainzClient.submitPlayingNow(track) }
                }
            }

            // Play cached offline file, local file, or resolve remote stream
            if (cachedUri != null) {
                runCatching { repository?.touchCachedTrack(track.id) }
                audioEngine?.playUri(cachedUri)
                _state.update { it.copy(isResolvingStream = false) }
                return@launch
            }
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
                    val targetGain = _state.value.computedGainMultiplier.toFloat().coerceIn(0.05f, 1.0f)
                    if (crossmixHandoverTrackId == track.id) {
                        crossmixHandoverTrackId = null
                        audioEngine?.crossfadeGain(0.15f)
                        audioEngine?.playUri(stream.url, stream.headers)
                        val fadeInMs = ((_state.value.crossfadeDurationSec.coerceIn(1f, 20f) * 500f).toLong()).coerceIn(600L, 6000L)
                        crossmixFadeInJob = scope.launch {
                            val steps = 16
                            val stepMs = fadeInMs / steps
                            for (i in 1..steps) {
                                kotlinx.coroutines.delay(stepMs)
                                val frac = i / steps.toFloat()
                                val gain = (0.15f + (targetGain - 0.15f) * frac).coerceIn(0.05f, 1.0f)
                                audioEngine?.crossfadeGain(gain)
                            }
                        }
                    } else {
                        audioEngine?.setVolume(targetGain)
                        audioEngine?.playUri(stream.url, stream.headers)
                    }
                    _state.update {
                        val kbps = (stream.bitrate / 1000).coerceAtLeast(96)
                        val codecTag = when {
                            stream.codec.contains("opus", ignoreCase = true) -> "OPUS"
                            stream.providerName.contains("saavn", ignoreCase = true) -> "${kbps}K AAC"
                            else -> "${kbps}K"
                        }
                        val provTag = if (stream.providerName.contains("saavn", ignoreCase = true)) "JioSaavn" else "YT Music"
                        it.copy(
                            isResolvingStream = false,
                            activeStreamCodecLabel = codecTag,
                            activeStreamProvider = provTag,
                            statusMessage = "Streaming via $provTag (${kbps} kbps)",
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
        val finishedTrack = s.queue.currentTrack
        if (enableRemoteCalls && s.scrobblingEnabled && finishedTrack != null) {
            scope.launch {
                runCatching { lastFmClient.scrobble(finishedTrack) }
                runCatching { listenBrainzClient.submitListen(finishedTrack) }
            }
        }
        when (s.repeatMode) {
            RepeatMode.ONE -> s.queue.currentTrack?.let(::resolveAndStartTrack)
            RepeatMode.ALL -> {
                if (s.sleepTimerAfterTrack) {
                    _state.update { it.copy(isPlaying = false, sleepTimerAfterTrack = false, statusMessage = "Sleep timer paused playback") }
                } else {
                    skipNext()
                }
            }
            RepeatMode.OFF -> {
                if (s.sleepTimerAfterTrack) {
                    _state.update { it.copy(isPlaying = false, sleepTimerAfterTrack = false, statusMessage = "Sleep timer paused playback") }
                } else if (s.queue.currentIndex + 1 < s.queue.tracks.size) {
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
        val cur = s.queue.currentTrack
        if (cur != null && s.queue.positionMs < 20_000L && cur.durationMs > 40_000L) {
            val key = normalizeArtistKey(cur.artist)
            val penalties = (artistSkipPenalties[key] ?: 0) + 1
            artistSkipPenalties[key] = penalties
            runCatching {
                repository?.recordPlay(cur, completionRatio = 0.1, skipped = true)
                if (key.isNotBlank()) {
                    repository?.incrementTasteProfile("artist:$key", -0.5)
                    if (penalties >= 3) {
                        repository?.snoozeArtist(key, currentTimeMs() + 3_600_000L)
                    }
                }
            }
        }
        val tracks = s.queue.tracks
        if (tracks.isEmpty()) return
        val nextIdx = if (s.shuffleEnabled && tracks.size > 1) {
            val remaining = tracks.indices.filter { it != s.queue.currentIndex }
            remaining.randomOrNull() ?: ((s.queue.currentIndex + 1) % tracks.size)
        } else {
            val candidate = s.queue.currentIndex + 1
            if (candidate >= tracks.size) {
                if (s.repeatMode == RepeatMode.ALL) {
                    0
                } else {
                    val fresh = computeRecommendations(
                        seed = cur,
                        pool = s.libraryTracks + s.recommendations,
                        liked = s.libraryTracks.filter { it.isLiked },
                        limit = 10,
                    ).filter { r -> tracks.none { it.id == r.id } }
                    if (fresh.isNotEmpty()) {
                        val extended = tracks + fresh
                        setQueue(extended, tracks.size)
                        return
                    }
                    0
                }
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

    fun setShowSearchVariants(show: Boolean) {
        _state.update { it.copy(showSearchVariants = show) }
        val q = _state.value.searchQuery
        if (q.isNotBlank()) {
            updateSearchQuery(q)
        }
    }

    private fun Track.toMatchCandidate(): SearchMatchCandidate {
        val lowerTitle = title.lowercase()
        val isVideo = lowerTitle.contains("official video") ||
            lowerTitle.contains("music video") ||
            lowerTitle.contains("(video)")
        return SearchMatchCandidate(
            id = id,
            title = title,
            artists = TrackMatcher.splitArtists(artist),
            kind = if (isVideo) SearchItemKind.VIDEO else SearchItemKind.SONG,
            track = this,
        )
    }

    private fun promoteTopResult(
        query: String,
        candidates: List<SearchCandidate>,
    ): Pair<List<SearchCandidate>, SearchMatchCandidate?> {
        if (query.isBlank() || candidates.isEmpty()) return candidates to null
        val matchCandidates = candidates.map { it.track.toMatchCandidate() }
        val top = SearchResultRanker.pickTopResult(matchCandidates, query) ?: return candidates to null
        val topIdx = candidates.indexOfFirst { it.track.id == top.id }
        val reordered = if (topIdx > 0) {
            val mutable = candidates.toMutableList()
            val picked = mutable.removeAt(topIdx)
            mutable.add(0, picked)
            mutable
        } else {
            candidates
        }
        return reordered to top
    }

    fun updateSearchQuery(query: String) {
        val intent = runCatching { core.classifySearchIntent(query) }.getOrDefault(SearchIntent.SONG)
        val collapse = !_state.value.showSearchVariants
        val localCandidates = _state.value.libraryTracks.map { SearchCandidate(track = it) }
        val localRanked = if (query.isBlank()) {
            localCandidates
        } else {
            runCatching { core.rerankSearch(query, localCandidates, collapse) }.getOrDefault(localCandidates)
        }
        val (promotedLocal, topLocal) = promoteTopResult(query, localRanked)
        _state.update {
            it.copy(
                searchQuery = query,
                searchIntent = intent,
                searchResults = promotedLocal,
                topSearchResult = topLocal,
                isSearchingOnline = enableRemoteCalls && query.trim().length >= 2,
            )
        }

        searchJob?.cancel()
        if (!enableRemoteCalls || streamResolver == null || query.trim().length < 2) {
            return
        }
        searchJob = scope.launch {
            delay(220)
            val trimmed = query.trim()
            val albumsDeferred = async {
                runCatching { effectiveBrowseClient?.searchAlbums(trimmed, limit = 12).orEmpty() }
                    .getOrDefault(emptyList())
            }
            val playlistsDeferred = async {
                runCatching { effectiveBrowseClient?.searchPlaylists(trimmed, limit = 10).orEmpty() }
                    .getOrDefault(emptyList())
            }
            val artistsDeferred = async {
                runCatching { effectiveBrowseClient?.searchArtists(trimmed, limit = 6).orEmpty() }
                    .getOrDefault(emptyList())
            }
            val suggestionsDeferred = async {
                runCatching { effectiveBrowseClient?.fetchSearchSuggestions(trimmed).orEmpty() }
                    .getOrDefault(emptyList())
            }
            val remoteTracks = runCatching { streamResolver.searchTracks(trimmed, limit = 25) }
                .getOrDefault(emptyList())
            val albums = albumsDeferred.await()
            val playlists = playlistsDeferred.await()
            val artists = artistsDeferred.await()
            val suggestions = suggestionsDeferred.await()
            val merged = (remoteTracks + _state.value.libraryTracks)
                .distinctBy(::normalizedTrackKey)
                .map { SearchCandidate(track = it) }
            val currentCollapse = !_state.value.showSearchVariants
            val reranked = runCatching { core.rerankSearch(query, merged, currentCollapse) }.getOrDefault(merged)
            val (promotedRemote, topRemote) = promoteTopResult(query, reranked)
            if (_state.value.searchQuery == query) {
                _state.update {
                    it.copy(
                        searchResults = promotedRemote,
                        searchAlbums = albums,
                        searchPlaylists = playlists,
                        searchArtists = artists,
                        searchSuggestions = suggestions,
                        topSearchResult = topRemote,
                        isSearchingOnline = false,
                    )
                }
            }
        }
    }

    private fun syncRustEq(enabled: Boolean, gains: List<Double>) {
        val gainsArr = DoubleArray(10) { idx -> gains.getOrElse(idx) { 0.0 } }
        audioEngine?.setEq10Band(enabled, gainsArr, 0.0)
        val handle = dspHandle
        if (handle != 0L) {
            runCatching { SoftifyRustBridge.dspSetEq10Band(handle, enabled, gainsArr, 0.0) }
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
            syncRustEq(s.equalizer.enabled, preset.gains)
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
            syncRustEq(s.equalizer.enabled, gains)
            s.copy(
                equalizer = s.equalizer.copy(currentPreset = "Custom", bandGains = gains),
                computedGainMultiplier = gain,
            )
        }
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        _state.update { s ->
            syncRustEq(enabled, s.equalizer.bandGains)
            s.copy(equalizer = s.equalizer.copy(enabled = enabled))
        }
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

    fun matchTrack(target: Track, candidates: List<Track>): Track? =
        trackMatcher.pickBest(target, candidates)

    private suspend fun matchImportedTracks(tracks: List<Track>): List<Track> = coroutineScope {
        val localPool = _state.value.libraryTracks
        val resolver = streamResolver
        val semaphore = Semaphore(4)
        tracks.map { track ->
            async {
                val localBest = trackMatcher.pickBest(track, localPool)
                if (localBest != null) {
                    val confidence = trackMatcher.score(track, localBest)
                    localBest.copy(matchConfidence = confidence)
                } else if (enableRemoteCalls && resolver != null) {
                    semaphore.withPermit {
                        val query = "${track.title} ${track.artist}".trim()
                        val remoteCandidates = runCatching {
                            withTimeoutOrNull(8_000L) {
                                resolver.searchTracks(query, limit = 8)
                            }.orEmpty()
                        }.getOrDefault(emptyList())
                        val remoteBest = trackMatcher.pickBest(track, remoteCandidates)
                        if (remoteBest != null) {
                            val confidence = trackMatcher.score(track, remoteBest)
                            remoteBest.copy(matchConfidence = confidence)
                        } else {
                            track
                        }
                    }
                } else {
                    track
                }
            }
        }.awaitAll()
    }

    fun importCsvPlaylist(name: String, csvContent: String) {
        val lines = csvContent.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (lines.isEmpty()) return

        val dataLines = if (lines.first().lowercase().contains("title") && lines.first().contains(",")) {
            lines.drop(1)
        } else {
            lines
        }
        val parsed = dataLines.mapIndexedNotNull { idx, line ->
            val cols = line.split(',').map { it.trim().trim('"') }
            val title = cols.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
            val artist = cols.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "Unknown Artist"
            val album = cols.getOrNull(2)?.takeIf { it.isNotBlank() }
            val durationMs = cols.getOrNull(3)?.toLongOrNull() ?: 0L
            Track(
                id = "csv_${currentTimeMs()}_$idx",
                sourceId = "$title $artist".trim(),
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
            )
        }
        if (parsed.isEmpty()) return

        scope.launch {
            val matched = matchImportedTracks(parsed)
            val pl = Playlist(
                id = "csv_${currentTimeMs()}",
                name = name.ifBlank { "Imported CSV" },
                isImported = true,
                createdAtMs = currentTimeMs(),
                trackCount = matched.size,
            )
            repository?.savePlaylist(pl, matched)
            _state.update { s ->
                s.copy(
                    playlists = listOf(pl) + s.playlists,
                    libraryTracks = (matched + s.libraryTracks).distinctBy { it.id },
                    statusMessage = "Imported ${matched.size} CSV tracks into '${pl.name}'",
                )
            }
        }
    }

    fun importSpotifyPlaylist(playlistUrl: String) {
        val importer = effectiveSpotifyImporter ?: run {
            _state.update { it.copy(statusMessage = "Spotify importer is unavailable offline") }
            return
        }
        importExternalPlaylist("Spotify", "sp") { importer.importPlaylist(playlistUrl) }
    }

    fun importAppleMusicPlaylist(playlistUrl: String) {
        val importer = effectiveAppleMusicImporter ?: run {
            _state.update { it.copy(statusMessage = "Apple Music importer is unavailable offline") }
            return
        }
        importExternalPlaylist("Apple Music", "am") { importer.importPlaylist(playlistUrl) }
    }

    fun importYouTubePlaylist(playlistUrl: String) {
        val importer = effectiveYoutubePlaylistImporter ?: run {
            _state.update { it.copy(statusMessage = "YouTube Music importer is unavailable offline") }
            return
        }
        importExternalPlaylist("YouTube Music", "yt") { importer.importPlaylist(playlistUrl) }
    }

    fun importPlaylistFromUrl(playlistUrl: String) {
        val url = playlistUrl.trim()
        when {
            url.contains("spotify.com", ignoreCase = true) ||
                url.contains("spotify.link", ignoreCase = true) -> importSpotifyPlaylist(url)
            url.contains("music.apple.com", ignoreCase = true) -> importAppleMusicPlaylist(url)
            url.contains("youtube.com", ignoreCase = true) ||
                url.contains("youtu.be", ignoreCase = true) -> importYouTubePlaylist(url)
            else -> _state.update {
                it.copy(statusMessage = "Unsupported playlist URL. Supported: Spotify, Apple Music, YouTube Music.")
            }
        }
    }

    private fun importExternalPlaylist(
        sourceLabel: String,
        idPrefix: String,
        fetch: suspend () -> ImportedPlaylistData,
    ) {
        scope.launch {
            _state.update { it.copy(statusMessage = "Importing $sourceLabel playlist...") }
            runCatching { withTimeout(30_000L) { fetch() } }
                .onSuccess { imported ->
                    if (imported.tracks.isEmpty()) {
                        _state.update { it.copy(statusMessage = "No tracks found in $sourceLabel playlist") }
                        return@onSuccess
                    }
                    val matchedTracks = matchImportedTracks(imported.tracks)
                        .distinctBy { it.id }
                    val now = currentTimeMs()
                    val pl = Playlist(
                        id = "${idPrefix}_$now",
                        name = imported.title,
                        description = imported.description,
                        isImported = true,
                        sourceUrl = imported.sourceUrl,
                        createdAtMs = now,
                        trackCount = matchedTracks.size,
                    )
                    repository?.savePlaylist(pl, matchedTracks)
                    _state.update { s ->
                        s.copy(
                            playlists = listOf(pl) + s.playlists,
                            libraryTracks = (matchedTracks + s.libraryTracks).distinctBy { it.id },
                            statusMessage = "Imported ${matchedTracks.size} tracks into '${pl.name}'",
                        )
                    }
                }
                .onFailure { err ->
                    _state.update { it.copy(statusMessage = "Import failed: ${err.message}") }
                }
        }
    }

    fun createPlaylist(name: String, tracks: List<Track> = emptyList()) {
        val cleanName = name.trim().ifBlank { "New Playlist" }
        val pl = Playlist(
            id = "pl_${currentTimeMs()}_${(100..999).random()}",
            name = cleanName,
            isImported = false,
            createdAtMs = currentTimeMs(),
            trackCount = tracks.size,
        )
        repository?.savePlaylist(pl, tracks)
        _state.update { s ->
            s.copy(
                playlists = listOf(pl) + s.playlists,
                libraryTracks = (tracks + s.libraryTracks).distinctBy { it.id },
                statusMessage = "Created playlist '${pl.name}'",
            )
        }
    }

    fun addTrackToPlaylist(playlistId: String, track: Track) {
        val existingPlaylist = _state.value.playlists.firstOrNull { it.id == playlistId } ?: return
        val existingTracks = repository?.getPlaylistTracks(playlistId).orEmpty()
        val updatedTracks = if (existingTracks.any { it.id == track.id }) {
            existingTracks
        } else {
            existingTracks + track
        }
        val updatedPlaylist = existingPlaylist.copy(trackCount = updatedTracks.size)
        repository?.savePlaylist(updatedPlaylist, updatedTracks)
        _state.update { s ->
            s.copy(
                playlists = s.playlists.map { if (it.id == playlistId) updatedPlaylist else it },
                libraryTracks = (listOf(track) + s.libraryTracks).distinctBy { it.id },
                statusMessage = "Added '${track.title}' to '${existingPlaylist.name}'",
            )
        }
    }

    fun loadArtistAlbums(artistName: String) {
        val cleanArtist = artistName.trim()
        if (cleanArtist.isEmpty()) return
        artistJob?.cancel()
        val localMatches = _state.value.libraryTracks.filter {
            it.artist.contains(cleanArtist, ignoreCase = true)
        }
        _state.update {
            it.copy(
                selectedArtistName = cleanArtist,
                artistAlbums = localMatches,
            )
        }
        if (!enableRemoteCalls || streamResolver == null) return
        artistJob = scope.launch {
            val browseArtistTracks = runCatching {
                withTimeoutOrNull(6_000L) {
                    effectiveBrowseClient?.fetchArtistTracksAndAlbums(cleanArtist)
                }.orEmpty()
            }.getOrDefault(emptyList())
            val remote = runCatching { streamResolver.searchTracks(cleanArtist, limit = 25) }
                .getOrDefault(emptyList())
                .filter { it.artist.contains(cleanArtist, ignoreCase = true) }
            val combined = (browseArtistTracks + localMatches + remote)
                .distinctBy(::normalizedTrackKey)
            _state.update { s ->
                if (s.selectedArtistName == cleanArtist) {
                    s.copy(artistAlbums = combined)
                } else {
                    s
                }
            }
        }
    }

    fun loadMoodsAndGenres() {
        if (_state.value.moodGenreSections.isNotEmpty()) return
        val client = effectiveBrowseClient ?: return
        browseJob?.cancel()
        browseJob = scope.launch {
            _state.update { it.copy(isLoadingMoodsAndGenres = true) }
            val sections = runCatching {
                withTimeoutOrNull(6_000L) { client.fetchMoodsAndGenres() }.orEmpty()
            }.getOrDefault(emptyList())
            _state.update {
                it.copy(
                    moodGenreSections = sections,
                    moodGenres = sections,
                    isLoadingMoodsAndGenres = false,
                )
            }
        }
    }

    fun loadGenreDetail(browseId: String, params: String? = null) {
        val cacheKey = "$browseId:${params.orEmpty()}"
        val cached = genreDetailCache[cacheKey]
        if (cached != null) {
            _state.update {
                it.copy(
                    activeGenreDetail = cached,
                    selectedGenreDetail = cached,
                    isLoadingGenreDetail = false,
                )
            }
            return
        }
        val client = effectiveBrowseClient ?: return
        browseJob?.cancel()
        browseJob = scope.launch {
            _state.update {
                it.copy(
                    activeGenreDetail = null,
                    selectedGenreDetail = null,
                    isLoadingGenreDetail = true,
                )
            }
            val rawDetail = runCatching {
                withTimeoutOrNull(6_000L) { client.browse(browseId, params) }
            }.getOrNull()
            if (rawDetail == null) {
                _state.update { it.copy(isLoadingGenreDetail = false) }
                return@launch
            }
            // Show playlists/sections immediately without blocking on secondary song search
            _state.update {
                it.copy(
                    activeGenreDetail = rawDetail,
                    selectedGenreDetail = rawDetail,
                    isLoadingGenreDetail = false,
                )
            }
            val hasTracks = rawDetail.sections.any { it.tracks.isNotEmpty() }
            val resolver = streamResolver
            val fetchedTracks = if (!hasTracks && resolver != null && enableRemoteCalls) {
                runCatching {
                    withTimeoutOrNull(4_000L) {
                        resolver.searchTracks("${rawDetail.title ?: browseId} songs", limit = 16)
                    }.orEmpty()
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val radioSourceTracks = (rawDetail.sections.flatMap { it.tracks } + fetchedTracks)
                .distinctBy { normalizedTrackKey(it) }
                .take(8)
            val radioPlaylists = radioSourceTracks.map { t ->
                val vid = t.sourceId.removePrefix("yt_")
                Playlist(
                    id = "RDAMVM$vid",
                    name = "${t.title} Radio",
                    description = "${t.artist} • Song Radio",
                    coverUrl = t.coverUrl,
                    sourceUrl = "https://music.youtube.com/playlist?list=RDAMVM$vid",
                )
            }
            val extraSections = buildList {
                if (fetchedTracks.isNotEmpty()) {
                    add(GenreDetailSection(title = "Songs", tracks = fetchedTracks))
                }
                if (radioPlaylists.isNotEmpty()) {
                    add(GenreDetailSection(title = "Song Radios", playlists = radioPlaylists))
                }
            }
            val finalDetail = if (extraSections.isNotEmpty()) {
                rawDetail.copy(sections = rawDetail.sections + extraSections)
            } else {
                rawDetail
            }
            genreDetailCache[cacheKey] = finalDetail
            _state.update {
                it.copy(
                    activeGenreDetail = finalDetail,
                    selectedGenreDetail = finalDetail,
                    isLoadingGenreDetail = false,
                )
            }
        }
    }

    fun checkForUpdates(silent: Boolean = false) {
        val checker = effectiveUpdateChecker ?: return
        updateJob?.cancel()
        updateJob = scope.launch {
            _state.update { it.copy(isCheckingUpdates = true) }
            val release = runCatching { checker.fetchLatestRelease() }.getOrNull()
            _state.update { s ->
                val msg = when {
                    release != null && !silent -> "Latest release: ${release.tag} (${release.name})"
                    release == null && !silent -> "Unable to check for updates"
                    else -> s.statusMessage
                }
                s.copy(
                    latestRelease = release ?: s.latestRelease,
                    isCheckingUpdates = false,
                    statusMessage = msg,
                )
            }
        }
    }

    fun setAutoCrossfade(enabled: Boolean) {
        repository?.setSetting("auto_crossfade", enabled.toString())
        _state.update { it.copy(autoCrossfadeEnabled = enabled) }
    }

    fun setGapless(enabled: Boolean) {
        repository?.setSetting("gapless_playback", enabled.toString())
        _state.update { it.copy(gaplessEnabled = enabled) }
    }

    private fun syncAudioModes(
        eightDEnabled: Boolean = _state.value.eightDEnabled,
        eightDRateHz: Float = _state.value.eightDRateHz,
        monoEnabled: Boolean = _state.value.monoEnabled,
        dolbyAtmosEnabled: Boolean = _state.value.dolbyAtmosEnabled,
    ) {
        audioEngine?.setAudioModes(
            eightDEnabled = eightDEnabled,
            eightDRateHz = eightDRateHz,
            monoEnabled = monoEnabled,
            atmosEnabled = dolbyAtmosEnabled,
        )
        val handle = dspHandle
        if (handle != 0L) {
            runCatching {
                SoftifyRustBridge.dspSetAudioModes(
                    handle = handle,
                    eightDEnabled = eightDEnabled,
                    eightDRateHz = eightDRateHz,
                    monoEnabled = monoEnabled,
                    atmosEnabled = dolbyAtmosEnabled,
                )
            }
        }
    }

    fun setEightDEnabled(enabled: Boolean) {
        repository?.setSetting("eight_d_enabled", enabled.toString())
        syncAudioModes(eightDEnabled = enabled)
        _state.update { it.copy(eightDEnabled = enabled) }
    }

    fun setEightDRate(rateHz: Float) {
        val clamped = rateHz.coerceIn(0.05f, 2.0f)
        repository?.setSetting("eight_d_rate_hz", clamped.toString())
        syncAudioModes(eightDRateHz = clamped)
        _state.update { it.copy(eightDRateHz = clamped) }
    }

    fun setMonoEnabled(enabled: Boolean) {
        repository?.setSetting("mono_enabled", enabled.toString())
        syncAudioModes(monoEnabled = enabled)
        _state.update { it.copy(monoEnabled = enabled) }
    }

    fun setDolbyAtmosEnabled(enabled: Boolean) {
        repository?.setSetting("dolby_atmos_enabled", enabled.toString())
        syncAudioModes(dolbyAtmosEnabled = enabled)
        _state.update {
            it.copy(
                dolbyAtmosEnabled = enabled,
                audioLab = it.audioLab.copy(spatial = it.audioLab.spatial.copy(surround = enabled)),
            )
        }
    }

    fun updateAudioLabEq(transform: (EqSettings) -> EqSettings) {
        _state.update { s ->
            val nextEq = transform(s.audioLab.eq)
            val (gains, preamp) = AudioLabDspMapper.toEngine10Band(nextEq)
            val gainsList = gains.toList()
            syncRustEq(nextEq.enabled, gainsList)
            audioEngine?.setEq10Band(nextEq.enabled, gains, preamp)
            s.copy(
                audioLab = s.audioLab.copy(eq = nextEq),
                equalizer = s.equalizer.copy(
                    enabled = nextEq.enabled,
                    currentPreset = nextEq.presetId ?: "Custom",
                    bandGains = gainsList,
                ),
            )
        }
    }

    fun selectAudioLabEqPreset(preset: EqPreset) {
        updateAudioLabEq { eq ->
            eq.copy(
                enabled = true,
                nodes = preset.nodes,
                preamp = preset.preamp,
                presetId = preset.id,
            )
        }
    }

    fun saveAudioLabEqPreset(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        _state.update { s ->
            val id = "user_${clean.lowercase().replace(Regex("[^a-z0-9]+"), "_")}_${s.audioLab.userPresets.size}"
            val preset = EqPreset(
                id = id,
                name = clean,
                nodes = s.audioLab.eq.nodes,
                preamp = s.audioLab.eq.preamp,
            )
            s.copy(
                audioLab = s.audioLab.copy(
                    userPresets = s.audioLab.userPresets + preset,
                    eq = s.audioLab.eq.copy(presetId = id),
                ),
                statusMessage = "Saved EQ preset: $clean",
            )
        }
    }

    fun deleteAudioLabEqPreset(id: String) {
        _state.update { s ->
            s.copy(
                audioLab = s.audioLab.copy(
                    userPresets = s.audioLab.userPresets.filterNot { it.id == id },
                    eq = if (s.audioLab.eq.presetId == id) s.audioLab.eq.copy(presetId = null) else s.audioLab.eq,
                ),
            )
        }
    }

    fun applyAudioLabAutoEq(correction: AutoEqCorrection?) {
        updateAudioLabEq { eq ->
            eq.copy(
                enabled = if (correction != null) true else eq.enabled,
                correction = correction,
                correctionEnabled = correction != null,
            )
        }
    }

    fun updateAudioLabReverb(transform: (ReverbSettings) -> ReverbSettings) {
        _state.update { s ->
            val next = transform(s.audioLab.reverb)
            audioEngine?.setReverb(
                enabled = next.enabled,
                mix = next.mix.coerceIn(0f, 1f),
                roomSize = next.roomSize.coerceIn(0f, 1f),
                damping = next.damping.coerceIn(0f, 1f),
                wet = next.wet.coerceIn(0f, 1f),
                dry = next.dry.coerceIn(0f, 1f),
                width = next.width.coerceIn(0f, 1f),
                preDelayMs = next.preDelayMs.coerceIn(0f, 250f),
            )
            val handle = dspHandle
            if (handle != 0L) {
                runCatching {
                    SoftifyRustBridge.dspSetReverb(
                        handle = handle,
                        enabled = next.enabled,
                        mix = next.mix,
                        roomSize = next.roomSize,
                        damping = next.damping,
                        wet = next.wet,
                        dry = next.dry,
                        width = next.width,
                        preDelayMs = next.preDelayMs,
                    )
                }
            }
            s.copy(
                audioLab = s.audioLab.copy(reverb = next),
                reverb = ReverbState(
                    enabled = next.enabled,
                    presetName = next.presetId ?: "Custom",
                    mix = next.mix * 100f,
                    roomSize = next.roomSize * 100f,
                    damping = next.damping * 100f,
                    wet = next.wet * 100f,
                    dry = next.dry * 100f,
                    width = next.width * 100f,
                    preDelayMs = next.preDelayMs,
                ),
            )
        }
    }

    fun updateAudioLabEightD(transform: (EightDSettings) -> EightDSettings) {
        _state.update { s ->
            val next = transform(s.audioLab.eightD)
            val nextSpatial = if (next.enabled && s.audioLab.spatial.mono) {
                s.audioLab.spatial.copy(mono = false)
            } else {
                s.audioLab.spatial
            }
            syncAudioModes(
                eightDEnabled = next.enabled && !nextSpatial.mono,
                eightDRateHz = next.rotationSpeedHz,
                monoEnabled = nextSpatial.mono,
                dolbyAtmosEnabled = nextSpatial.surround,
            )
            s.copy(
                audioLab = s.audioLab.copy(eightD = next, spatial = nextSpatial),
                eightDEnabled = next.enabled && !nextSpatial.mono,
                eightDRateHz = next.rotationSpeedHz,
                monoEnabled = nextSpatial.mono,
            )
        }
    }

    fun updateAudioLabSpatial(transform: (SpatialSettings) -> SpatialSettings) {
        _state.update { s ->
            val next = transform(s.audioLab.spatial)
            val nextEightD = if (next.mono && s.audioLab.eightD.enabled) {
                s.audioLab.eightD.copy(enabled = false)
            } else {
                s.audioLab.eightD
            }
            syncAudioModes(
                eightDEnabled = nextEightD.enabled && !next.mono,
                eightDRateHz = nextEightD.rotationSpeedHz,
                monoEnabled = next.mono,
                dolbyAtmosEnabled = next.surround || next.enabled,
            )
            s.copy(
                audioLab = s.audioLab.copy(spatial = next, eightD = nextEightD),
                eightDEnabled = nextEightD.enabled && !next.mono,
                monoEnabled = next.mono,
                dolbyAtmosEnabled = next.surround,
            )
        }
    }

    fun updateAudioLabLoudness(transform: (LoudnessSettings) -> LoudnessSettings) {
        _state.update { s ->
            val next = transform(s.audioLab.loudness)
            val multiplier = if (next.enabled) {
                (1.0 + (next.boostDb / 18.0)).coerceIn(0.5, 1.35)
            } else {
                1.0
            }
            audioEngine?.setVolume((multiplier * s.audioLab.volume.limit).toFloat().coerceIn(0.05f, 1.0f))
            s.copy(
                audioLab = s.audioLab.copy(loudness = next),
                computedGainMultiplier = multiplier,
            )
        }
    }

    fun updateAudioLabPlayback(transform: (PlaybackSettings) -> PlaybackSettings) {
        _state.update { s ->
            val next = transform(s.audioLab.playback)
            audioEngine?.setPlaybackSpeed(next.speed.coerceIn(0.25f, 3.0f))
            s.copy(audioLab = s.audioLab.copy(playback = next))
        }
    }

    fun updateAudioLabVolume(transform: (VolumeSettings) -> VolumeSettings) {
        _state.update { s ->
            val next = transform(s.audioLab.volume)
            val baseVol = if (s.audioLab.loudness.enabled) 1.0f else 0.95f
            val effective = if (next.enabled) (baseVol * next.limit).coerceIn(0.05f, 1.0f) else baseVol
            audioEngine?.setVolume(effective)
            s.copy(audioLab = s.audioLab.copy(volume = next))
        }
    }

    fun updateAudioLabStage(transform: (StageSettings) -> StageSettings) {
        _state.update { s ->
            val next = transform(s.audioLab.stage)
            val nodesFlat = next.toNodesFlat()
            audioEngine?.setSpatialStage(
                enabled = next.enabled,
                roomSize = next.roomSize.coerceIn(0f, 1f),
                walls = next.walls.ordinal,
                nodesFlat = nodesFlat,
            )
            val handle = dspHandle
            if (handle != 0L) {
                runCatching {
                    SoftifyRustBridge.dspSetSpatialStage(
                        handle = handle,
                        enabled = next.enabled,
                        roomSize = next.roomSize,
                        walls = next.walls.ordinal,
                        nodesFlat = nodesFlat,
                    )
                }
            }
            s.copy(
                audioLab = s.audioLab.copy(stage = next),
                spatial3D = Spatial3DState(
                    enabled = next.enabled,
                    roomPreset = next.presetId ?: "Custom",
                    roomMaterial = next.walls.label,
                    roomSize = next.roomSize,
                    walls = next.walls.ordinal,
                    nodesFlat = nodesFlat.toList(),
                ),
            )
        }
    }

    fun applyAudioLabFxPreset(preset: FxPreset) {
        updateAudioLabReverb { preset.reverb }
        updateAudioLabSpatial { preset.spatial }
        updateAudioLabEightD { preset.eightD }
        updateAudioLabLoudness { preset.loudness }
        updateAudioLabStage { preset.stage }
        updateAudioLabPlayback { preset.playback }
        _state.update { it.copy(statusMessage = "Applied FX preset: ${preset.name}") }
    }

    fun resetAudioLabAll() {
        updateAudioLabEq { EqSettings(enabled = false) }
        updateAudioLabReverb { ReverbSettings() }
        updateAudioLabSpatial { SpatialSettings() }
        updateAudioLabEightD { EightDSettings() }
        updateAudioLabLoudness { LoudnessSettings() }
        updateAudioLabPlayback { PlaybackSettings() }
        updateAudioLabVolume { VolumeSettings() }
        updateAudioLabStage { StageSettings() }
        _state.update { it.copy(statusMessage = "Audio Lab reset to flat") }
    }

    fun setSpatial3DState(
        enabled: Boolean = _state.value.spatial3D.enabled,
        roomPreset: String = _state.value.spatial3D.roomPreset,
        roomMaterial: String = _state.value.spatial3D.roomMaterial,
        roomSize: Float = _state.value.spatial3D.roomSize,
        walls: Int = _state.value.spatial3D.walls,
        nodesFlat: List<Float> = _state.value.spatial3D.nodesFlat,
    ) {
        val clampedSize = roomSize.coerceIn(0f, 1f)
        val clampedWalls = walls.coerceAtLeast(0)
        val nodesArray = nodesFlat.toFloatArray()
        repository?.setSetting("spatial_3d_enabled", enabled.toString())
        audioEngine?.setSpatialStage(
            enabled = enabled,
            roomSize = clampedSize,
            walls = clampedWalls,
            nodesFlat = nodesArray,
        )
        val handle = dspHandle
        if (handle != 0L) {
            runCatching {
                SoftifyRustBridge.dspSetSpatialStage(
                    handle = handle,
                    enabled = enabled,
                    roomSize = clampedSize,
                    walls = clampedWalls,
                    nodesFlat = nodesArray,
                )
            }
        }
        _state.update {
            it.copy(
                spatial3D = Spatial3DState(
                    enabled = enabled,
                    roomPreset = roomPreset,
                    roomMaterial = roomMaterial,
                    roomSize = clampedSize,
                    walls = clampedWalls,
                    nodesFlat = nodesFlat,
                ),
            )
        }
    }

    fun setReverbState(
        enabled: Boolean = _state.value.reverb.enabled,
        presetName: String = _state.value.reverb.presetName,
        mix: Float = _state.value.reverb.mix,
        roomSize: Float = _state.value.reverb.roomSize,
        damping: Float = _state.value.reverb.damping,
        wet: Float = _state.value.reverb.wet,
        dry: Float = _state.value.reverb.dry,
        width: Float = _state.value.reverb.width,
        preDelayMs: Float = _state.value.reverb.preDelayMs,
    ) {
        val clampedMix = mix.coerceIn(0f, 100f)
        val clampedRoom = roomSize.coerceIn(0f, 100f)
        val clampedDamping = damping.coerceIn(0f, 100f)
        val clampedWet = wet.coerceIn(0f, 100f)
        val clampedDry = dry.coerceIn(0f, 100f)
        val clampedWidth = width.coerceIn(0f, 100f)
        val clampedPreDelay = preDelayMs.coerceIn(0f, 250f)
        repository?.setSetting("reverb_enabled", enabled.toString())
        repository?.setSetting("reverb_preset", presetName)
        audioEngine?.setReverb(
            enabled = enabled,
            mix = clampedMix / 100f,
            roomSize = clampedRoom / 100f,
            damping = clampedDamping / 100f,
            wet = clampedWet / 100f,
            dry = clampedDry / 100f,
            width = clampedWidth / 100f,
            preDelayMs = clampedPreDelay,
        )
        val handle = dspHandle
        if (handle != 0L) {
            runCatching {
                SoftifyRustBridge.dspSetReverb(
                    handle = handle,
                    enabled = enabled,
                    mix = clampedMix / 100f,
                    roomSize = clampedRoom / 100f,
                    damping = clampedDamping / 100f,
                    wet = clampedWet / 100f,
                    dry = clampedDry / 100f,
                    width = clampedWidth / 100f,
                    preDelayMs = clampedPreDelay,
                )
            }
        }
        _state.update {
            it.copy(
                reverb = ReverbState(
                    enabled = enabled,
                    presetName = presetName,
                    mix = clampedMix,
                    roomSize = clampedRoom,
                    damping = clampedDamping,
                    wet = clampedWet,
                    dry = clampedDry,
                    width = clampedWidth,
                    preDelayMs = clampedPreDelay,
                ),
            )
        }
    }

    fun applyAutoEqProfile(
        profileName: String,
        curve: List<Double>,
        bassShelf: Double = 0.0,
        spectralTilt: Double = 0.0,
        trebleAir: Double = 0.0,
    ) {
        if (curve.isEmpty()) return
        val computedGains = curve.take(10).mapIndexed { idx, base ->
            val bassWeight = (1.0 - idx / 4.0).coerceAtLeast(0.0)
            val tiltWeight = (idx - 4.5) / 4.5
            val airWeight = ((idx - 6.0) / 3.0).coerceAtLeast(0.0)
            val raw = (base + bassShelf * bassWeight + spectralTilt * tiltWeight + trebleAir * airWeight)
                .coerceIn(-12.0, 12.0)
            (raw * 10.0).roundToInt() / 10.0
        }
        val paddedGains = if (computedGains.size < 10) {
            computedGains + List(10 - computedGains.size) { 0.0 }
        } else {
            computedGains
        }
        syncRustEq(true, paddedGains)
        _state.update { s ->
            val maxBoost = paddedGains.maxOrNull()?.coerceAtLeast(0.0) ?: 0.0
            val gain = runCatching {
                core.computeLoudnessGain(s.loudnessProfile, -10.5, 0.95, maxBoost)
            }.getOrDefault(s.computedGainMultiplier)
            audioEngine?.setVolume(gain.toFloat().coerceIn(0.05f, 1.0f))
            s.copy(
                equalizer = s.equalizer.copy(
                    enabled = true,
                    currentPreset = "AutoEQ: $profileName",
                    bandGains = paddedGains,
                ),
                activeAutoEqProfile = profileName,
                computedGainMultiplier = gain,
                statusMessage = "Applied AutoEQ profile: $profileName",
            )
        }
    }

    fun downloadTrack(track: Track) {
        val manager = cacheManager ?: return
        if (track.sourceId.startsWith("http")) {
            manager.enqueueDownload(track, track.sourceId)
            _state.update { it.copy(statusMessage = "Downloading ${track.title}...") }
            return
        }
        val resolver = streamResolver
        if (!enableRemoteCalls || resolver == null) {
            _state.update { it.copy(statusMessage = "Cannot download ${track.title}: stream resolver unavailable") }
            return
        }
        scope.launch {
            _state.update { it.copy(statusMessage = "Resolving download for ${track.title}...") }
            runCatching { resolver.resolve(track, _state.value.qualityPreset) }
                .onSuccess { stream ->
                    manager.enqueueDownload(track, stream.url)
                    runCatching {
                        repository?.saveCachedTrack(
                            trackId = track.id,
                            localPath = manager.resolveCachedUri(track.id).orEmpty(),
                            bitrate = stream.bitrate,
                        )
                    }
                    _state.update { it.copy(statusMessage = "Downloading ${track.title}") }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(statusMessage = "Download failed: ${err.message ?: "Unable to resolve stream"}")
                    }
                }
        }
    }

    fun removeDownload(trackId: String) {
        cacheManager?.removeDownload(trackId)
        runCatching { repository?.deleteCachedTrack(trackId) }
    }

    fun clearPlayerCache() {
        cacheManager?.clearPlayerCache()
        _state.update { it.copy(statusMessage = "Cleared player cache") }
    }

    fun setCacheLimitMb(mb: Int) {
        val clamped = mb.coerceIn(128, 16384)
        repository?.setSetting("cache_limit_mb", clamped.toString())
        cacheManager?.evictPlayerCache(clamped.toLong() * 1024L * 1024L)
        _state.update { it.copy(cacheLimitMb = clamped) }
    }

    fun refreshModuleStore() {
        scope.launch {
            moduleStoreClient.refreshCatalog()
        }
    }

    fun toggleModule(id: String, enabled: Boolean) {
        moduleStoreClient.setModuleEnabled(id, enabled)
    }

    fun reorderModule(id: String, delta: Int) {
        val modules = moduleStoreClient.state.value.modules
        val idx = modules.indexOfFirst { it.id == id }
        if (idx == -1) return
        val targetIdx = (idx + delta).coerceIn(0, modules.lastIndex)
        if (targetIdx == idx) return
        val ids = modules.map { it.id }.toMutableList()
        val moved = ids.removeAt(idx)
        ids.add(targetIdx, moved)
        moduleStoreClient.reorderModules(ids)
    }

    fun saveServiceAuth(tokens: ServiceAuthTokens) {
        runCatching { repository?.saveAuthTokens(tokens) }
        _state.update { s ->
            s.copy(
                connectedServices = s.connectedServices + tokens.service,
                statusMessage = "Connected ${tokens.service.name}",
            )
        }
    }

    fun disconnectService(service: AuthService) {
        runCatching { repository?.deleteAuthTokens(service) }
        _state.update { s ->
            s.copy(
                connectedServices = s.connectedServices - service,
                statusMessage = "Disconnected ${service.name}",
            )
        }
    }

    fun connectLastFm(user: String, pass: String) {
        val cleanUser = user.trim()
        if (cleanUser.isEmpty() || pass.isEmpty()) return
        scope.launch {
            val session = if (enableRemoteCalls) {
                runCatching { lastFmClient.getMobileSession(cleanUser, pass) }.getOrNull()
            } else {
                null
            }
            val resolvedName = session?.username ?: cleanUser
            if (session != null) {
                repository?.setSetting("lastfm_session_key", session.key)
            }
            repository?.setSetting("lastfm_username", resolvedName)
            _state.update {
                it.copy(
                    lastFmUsername = resolvedName,
                    scrobblingEnabled = session != null || it.scrobblingEnabled,
                    statusMessage = if (session != null) {
                        "Connected Last.fm as $resolvedName"
                    } else {
                        "Last.fm credentials saved for $resolvedName"
                    },
                )
            }
        }
    }

    fun setScrobblingEnabled(enabled: Boolean) {
        repository?.setSetting("scrobbling_enabled", enabled.toString())
        _state.update { it.copy(scrobblingEnabled = enabled) }
    }

    fun recognizeWithShazam(pcmSamples: FloatArray, sampleRate: Int = 16_000) {
        if (pcmSamples.isEmpty()) {
            _state.update { it.copy(shazamRecognizing = false, lastShazamResult = null) }
            return
        }
        _state.update { it.copy(shazamRecognizing = true) }
        scope.launch {
            val durationMs = (pcmSamples.size.toLong() * 1_000L / sampleRate.coerceAtLeast(1)).coerceAtLeast(1_000L)
            val pcmBytes = ByteArray(pcmSamples.size * 2)
            for (i in pcmSamples.indices) {
                val sample = (pcmSamples[i].coerceIn(-1f, 1f) * 32767f).toInt()
                pcmBytes[i * 2] = (sample and 0xFF).toByte()
                pcmBytes[i * 2 + 1] = ((sample ushr 8) and 0xFF).toByte()
            }
            val signatureUri = "data:audio/vnd.shazam.sig;base64,${pcmBytes.encodeBase64()}"
            val result = if (enableRemoteCalls) {
                runCatching { shazamClient.recognize(signatureUri, durationMs) }.getOrNull()
            } else {
                null
            }
            val label = result?.let { "${it.title} — ${it.artist}" }
            _state.update {
                it.copy(
                    shazamRecognizing = false,
                    lastShazamResult = label,
                    statusMessage = label?.let { found -> "Shazam matched: $found" } ?: "No Shazam match found",
                )
            }
        }
    }

    fun setCrossmixStyle(style: CrossmixStyle) {
        repository?.setSetting("crossmix_style", style.name)
        _state.update { it.copy(crossmixStyle = style) }
    }

    fun setCrossmixMode(mode: CrossmixMode) {
        val enabled = mode != CrossmixMode.OFF
        repository?.setSetting("auto_crossfade", enabled.toString())
        _state.update {
            it.copy(
                crossmixMode = mode,
                autoCrossfadeEnabled = enabled,
                crossfadeDurationSec = if (mode == CrossmixMode.AUTO_CROSSFADE) 5f else it.crossfadeDurationSec,
            )
        }
    }

    fun setCrossfadeDurationSec(seconds: Float) {
        _state.update { it.copy(crossfadeDurationSec = seconds.coerceIn(1f, 20f)) }
    }

    fun setCrossmixLength(length: CrossmixLength) {
        _state.update { it.copy(crossmixLength = length) }
    }

    fun setCrossmixTempoMatch(tempoMatch: CrossmixTempoMatch) {
        _state.update { it.copy(crossmixTempoMatch = tempoMatch) }
    }

    fun setCrossmixGapless(enabled: Boolean) {
        _state.update { it.copy(crossmixGapless = enabled) }
    }

    fun setCrossmixAlwaysMix(enabled: Boolean) {
        _state.update { it.copy(crossmixAlwaysMix = enabled) }
    }

    fun setCrossmixStunts(enabled: Boolean) {
        _state.update { it.copy(crossmixStunts = enabled) }
    }

    private fun handleCrossmixTick(positionMs: Long, durationMs: Long) {
        val s = _state.value
        if (!s.autoCrossfadeEnabled || s.crossmixMode == CrossmixMode.OFF) return
        val cur = s.queue.currentTrack ?: return
        val nextIdx = s.queue.currentIndex + 1
        val nextTrack = s.queue.tracks.getOrNull(nextIdx) ?: return
        if (crossmixHandoverTrackId == nextTrack.id) return

        val fadeMs = when (s.crossmixMode) {
            CrossmixMode.OFF -> return
            CrossmixMode.AUTO_CROSSFADE -> 5_000L
            CrossmixMode.MANUAL_CROSSFADE -> (s.crossfadeDurationSec.coerceIn(1f, 20f) * 1000f).toLong()
            CrossmixMode.CROSSMIX -> (s.crossmixLength.seconds * 1000f).toLong()
        }
        val remainingMs = durationMs - positionMs
        if (remainingMs in 1L..fadeMs) {
            val progress = 1f - (remainingMs.toFloat() / fadeMs.toFloat()).coerceIn(0f, 1f)
            val targetGain = s.computedGainMultiplier.toFloat().coerceIn(0.05f, 1.0f)
            val outGain = (targetGain * kotlin.math.cos(progress * kotlin.math.PI / 2.0).toFloat()).coerceIn(0.05f, 1.0f)
            audioEngine?.crossfadeGain(outGain)
            if (remainingMs <= 750L) {
                crossmixHandoverTrackId = nextTrack.id
                skipNext()
            }
        } else if (cur.id != crossmixHandoverTrackId) {
            crossmixDirector.reset()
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

    fun completeOnboarding(username: String, autoCrossfade: Boolean, enableDsp: Boolean) {
        val cleanName = username.trim().ifEmpty { "Listener" }
        repository?.setSetting("onboarding_completed", "true")
        repository?.setSetting("username", cleanName)
        repository?.setSetting("auto_crossfade", autoCrossfade.toString())
        _state.update {
            it.copy(
                showOnboarding = false,
                username = cleanName,
                autoCrossfadeEnabled = autoCrossfade,
                equalizer = it.equalizer.copy(enabled = enableDsp),
            )
        }
    }

    fun replayOnboarding() {
        _state.update { it.copy(showOnboarding = true) }
    }

    fun dismissWhatsNew() {
        repository?.setSetting("last_seen_whats_new_version", CURRENT_APP_VERSION)
        _state.update { it.copy(showWhatsNew = false) }
    }

    fun release() {
        playJob?.cancel()
        searchJob?.cancel()
        radioJob?.cancel()
        browseJob?.cancel()
        updateJob?.cancel()
        artistJob?.cancel()
        val handle = dspHandle
        if (handle != 0L) {
            dspHandle = 0L
            runCatching { SoftifyRustBridge.dspDestroy(handle) }
        }
        cacheManager?.release()
        crossmixDirector.reset()
        audioEngine?.release()
        scope.cancel()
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
            val browse = InnerTubeBrowseClient()
            val updater = GithubUpdateChecker()
            val appleMusic = AppleMusicPlaylistImporter()
            val ytPlaylist = YouTubePlaylistImporter(browse)
            return SoftifyAppController(
                core = core,
                audioEngine = engine,
                repository = repo,
                streamResolver = hybrid,
                lyricsProvider = lyrics,
                spotifyImporter = importer,
                enableRemoteCalls = true,
                browseClient = browse,
                updateChecker = updater,
                appleMusicImporter = appleMusic,
                youtubePlaylistImporter = ytPlaylist,
            )
        }
    }
}
