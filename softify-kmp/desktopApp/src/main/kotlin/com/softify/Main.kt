package com.softify

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.softify.core.database.SoftifyDatabase
import com.softify.core.design.SoftifyTheme
import com.softify.core.model.Track
import com.softify.core.native.RustAudioEngine
import com.softify.core.network.HttpClientFactory
import com.softify.data.lyrics.CompositeLyricsProvider
import com.softify.data.lyrics.LrcLibProvider
import com.softify.data.resolvers.HybridStreamResolver
import com.softify.data.resolvers.MonochromeResolver
import com.softify.data.resolvers.SaavnResolver
import com.softify.data.resolvers.YtMusicResolver
import com.softify.desktop.PipeWireDeviceProbe
import com.softify.feature.audiolab.AudioLabScreen
import com.softify.feature.home.HomeScreen
import com.softify.feature.library.LibraryScreen
import com.softify.feature.player.FullScreenPlayerScreen
import com.softify.feature.search.SearchScreen
import com.softify.feature.settings.SettingsScreen
import com.softify.feature.shell.AppDestination
import com.softify.feature.shell.DesktopPlayerBar
import com.softify.feature.shell.DesktopSidebar
import com.softify.playback.AutoplayCoordinator
import com.softify.playback.SoftifyPlaybackController
import kotlinx.coroutines.launch

fun main() = application {
    val db = remember { SoftifyDatabase() }
    val http = remember { HttpClientFactory.create() }
    val engine = remember { RustAudioEngine() }
    val ytMusic = remember { YtMusicResolver(http) }
    val saavn = remember {
        SaavnResolver(http) { target, title, artists, durMs, album ->
            engine.matchTrackScore(
                target.title, target.artist, target.durationMs, target.album.orEmpty(),
                title, artists, durMs, album,
            )
        }
    }
    val monochrome = remember { MonochromeResolver(http) { db.listMonochromeServers() } }
    val resolver = remember { HybridStreamResolver(monochrome, saavn, ytMusic) }
    val lrcLib = remember { LrcLibProvider(http) }
    val lyricsProvider = remember { CompositeLyricsProvider(listOf(lrcLib::fetch)) }
    val autoplay = remember {
        AutoplayCoordinator(
            fetchRelated = { seed -> ytMusic.search("${seed.artist} mix", limit = 12) },
            fetchArtistFallback = { seed -> ytMusic.search(seed.artist, limit = 12) },
        )
    }
    val controller = remember { SoftifyPlaybackController(engine, resolver, lyricsProvider, autoplay, db) }

    Window(
        onCloseRequest = {
            controller.close()
            http.close()
            exitApplication()
        },
        title = "Softify",
        state = rememberWindowState(width = 1280.dp, height = 800.dp),
        onKeyEvent = { ev ->
            if (ev.type == KeyEventType.KeyDown) {
                when (ev.key) {
                    Key.Spacebar -> {
                        controller.togglePlayPause()
                        true
                    }
                    Key.DirectionRight -> {
                        controller.skipNext()
                        true
                    }
                    Key.DirectionLeft -> {
                        controller.skipPrevious()
                        true
                    }
                    else -> false
                }
            } else {
                false
            }
        },
    ) {
        val state by controller.state.collectAsState()
        val scope = rememberCoroutineScope()
        var dest by remember { mutableStateOf(AppDestination.HOME) }
        var showFullPlayer by remember { mutableStateOf(false) }
        var auroraGlass by remember { mutableStateOf(db.getSetting("aurora_glass") == "true") }
        var selectedMood by remember { mutableStateOf("All") }
        var searchResults by remember { mutableStateOf<List<Track>>(emptyList()) }
        var isSearching by remember { mutableStateOf(false) }
        var monochromeServers by remember { mutableStateOf(db.listMonochromeServers()) }
        var likes by remember { mutableStateOf(db.listLikes()) }
        var history by remember { mutableStateOf(db.listHistory()) }

        LaunchedEffect(Unit) {
            controller.setOutputDeviceName(PipeWireDeviceProbe.activeSinkName())
        }
        LaunchedEffect(state.currentTrack, state.likedIds) {
            likes = db.listLikes()
            history = db.listHistory()
        }

        SoftifyTheme(auroraGlass = auroraGlass) {
            if (showFullPlayer && state.currentTrack != null) {
                FullScreenPlayerScreen(
                    state = state,
                    onClose = { showFullPlayer = false },
                    onOpenAudioLab = {
                        showFullPlayer = false
                        dest = AppDestination.AUDIO_LAB
                    },
                    onTogglePlay = controller::togglePlayPause,
                    onPrev = controller::skipPrevious,
                    onNext = controller::skipNext,
                    onSeek = controller::seekTo,
                    onVolume = controller::setVolume,
                    onToggleLike = { state.currentTrack?.let(controller::toggleLike) },
                )
            } else {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.weight(1f)) {
                        DesktopSidebar(selected = dest, onSelect = { dest = it })
                        Box(Modifier.weight(1f)) {
                            when (dest) {
                                AppDestination.HOME -> HomeScreen(
                                    recentTracks = history,
                                    selectedMood = selectedMood,
                                    onSelectMood = { mood ->
                                        selectedMood = mood
                                        if (mood != "All") {
                                            dest = AppDestination.SEARCH
                                            scope.launch {
                                                isSearching = true
                                                searchResults = ytMusic.search("$mood music")
                                                isSearching = false
                                            }
                                        }
                                    },
                                    onPlayTrack = controller::playSingle,
                                )
                                AppDestination.SEARCH -> SearchScreen(
                                    results = searchResults,
                                    isSearching = isSearching,
                                    onSearch = { q ->
                                        scope.launch {
                                            isSearching = true
                                            searchResults = ytMusic.search(q)
                                            isSearching = false
                                        }
                                    },
                                    onPlayTrack = controller::playSingle,
                                    onAddToQueue = controller::addToQueue,
                                )
                                AppDestination.LIBRARY -> LibraryScreen(
                                    likes = likes,
                                    history = history,
                                    queue = state.queue,
                                    onPlayTrack = controller::playSingle,
                                )
                                AppDestination.AUDIO_LAB -> AudioLabScreen(
                                    config = state.audioLab,
                                    monochromeServers = monochromeServers,
                                    onConfigChange = controller::updateAudioLab,
                                    onAddServer = { url ->
                                        db.addMonochromeServer(url)
                                        monochromeServers = db.listMonochromeServers()
                                    },
                                    onRemoveServer = { url ->
                                        db.removeMonochromeServer(url)
                                        monochromeServers = db.listMonochromeServers()
                                    },
                                )
                                AppDestination.SETTINGS -> SettingsScreen(
                                    auroraGlass = auroraGlass,
                                    rustEngineActive = engine.isAvailable,
                                    onToggleAuroraGlass = { enabled ->
                                        auroraGlass = enabled
                                        db.setSetting("aurora_glass", enabled.toString())
                                    },
                                    onOpenAudioLab = { dest = AppDestination.AUDIO_LAB },
                                )
                            }
                        }
                    }
                    DesktopPlayerBar(
                        state = state,
                        onOpenFullPlayer = { showFullPlayer = true },
                        onTogglePlay = controller::togglePlayPause,
                        onPrev = controller::skipPrevious,
                        onNext = controller::skipNext,
                        onSeek = controller::seekTo,
                        onVolume = controller::setVolume,
                        onToggleLike = { state.currentTrack?.let(controller::toggleLike) },
                        onToggleShuffle = controller::toggleShuffle,
                        onCycleRepeat = controller::cycleRepeatMode,
                    )
                }
            }
        }
    }
}
