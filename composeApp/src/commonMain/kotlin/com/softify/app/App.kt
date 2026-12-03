package com.softify.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.softify.app.theme.MdSpacing
import com.softify.app.theme.SoftifyTheme
import com.softify.app.ui.FlaticonIcon
import com.softify.app.ui.FullScreenPlayerScreen
import com.softify.app.ui.HomeScreen
import com.softify.app.ui.LibraryScreen
import com.softify.app.ui.MiniPlayerBar
import com.softify.app.ui.NowPlayingPane
import com.softify.app.ui.SearchScreen
import com.softify.app.ui.SettingsScreen
import com.softify.app.ui.SoftifyIcon
import com.softify.shared.state.SoftifyAppController
import com.softify.shared.state.SoftifyUiState

enum class SoftifyDestination(
    val label: String,
    val icon: SoftifyIcon,
) {
    Home("Home", SoftifyIcon.Home),
    Search("Search", SoftifyIcon.Search),
    Library("Library", SoftifyIcon.Library),
    Settings("Settings", SoftifyIcon.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoftifyApp(
    controller: SoftifyAppController = remember { SoftifyAppController.createWithAudio() },
) {
    val state by controller.state.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val useDark = state.darkThemeOverride ?: systemDark

    var destination by remember { mutableStateOf(SoftifyDestination.Home) }
    var showFullScreenPlayer by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            controller.clearStatusMessage()
        }
    }

    SoftifyTheme(
        darkTheme = useDark,
        dynamicColor = state.dynamicColorEnabled,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxSize(),
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val width = maxWidth
                val isCompact = width < 600.dp
                val isMedium = width >= 600.dp && width < 840.dp
                val isExpanded = width >= 840.dp
                val isLarge = width >= 1200.dp

                val feedColumns = when {
                    isLarge -> 3
                    isExpanded -> 2
                    isMedium -> 2
                    else -> 1
                }

                if (isExpanded) {
                    PermanentNavigationDrawer(
                        drawerContent = {
                            PermanentDrawerSheet(
                                drawerContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.width(232.dp),
                            ) {
                                Text(
                                    text = "Softify",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(MdSpacing.sm),
                                )
                                SoftifyDestination.entries.forEach { dest ->
                                    NavigationDrawerItem(
                                        selected = destination == dest,
                                        onClick = { destination = dest },
                                        icon = {
                                            FlaticonIcon(
                                                icon = dest.icon,
                                                contentDescription = dest.label,
                                                size = 20.dp,
                                            )
                                        },
                                        label = { Text(dest.label) },
                                        modifier = Modifier.padding(horizontal = MdSpacing.xs),
                                    )
                                }
                            }
                        },
                    ) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            Box(
                                contentAlignment = Alignment.TopCenter,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            ) {
                                SoftifyDestinationContent(
                                    destination = destination,
                                    state = state,
                                    feedColumns = feedColumns,
                                    controller = controller,
                                    modifier = Modifier.widthIn(max = 1040.dp),
                                )
                            }
                            NowPlayingPane(
                                state = state,
                                onTogglePlayPause = controller::togglePlayPause,
                                onNext = controller::skipNext,
                                onPrev = controller::skipPrevious,
                                onSeek = controller::seekTo,
                                onToggleShuffle = controller::toggleShuffle,
                                onCycleRepeat = controller::cycleRepeatMode,
                                onToggleLike = controller::toggleLike,
                                onPlayQueueIndex = controller::playQueueIndex,
                                onOpenFullPlayer = { showFullScreenPlayer = true },
                                modifier = Modifier
                                    .width(340.dp)
                                    .fillMaxHeight()
                                    .padding(MdSpacing.sm),
                            )
                        }
                    }
                } else {
                    Scaffold(
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        topBar = {
                            TopAppBar(
                                title = {
                                    Text(
                                        text = if (destination == SoftifyDestination.Home) "Softify" else destination.label,
                                        style = MaterialTheme.typography.titleLarge,
                                    )
                                },
                            )
                        },
                        bottomBar = {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                MiniPlayerBar(
                                    state = state,
                                    onTogglePlayPause = controller::togglePlayPause,
                                    onNext = controller::skipNext,
                                    onOpenFullPlayer = { showFullScreenPlayer = true },
                                )
                                if (isCompact) {
                                    NavigationBar(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                    ) {
                                        SoftifyDestination.entries.forEach { dest ->
                                            NavigationBarItem(
                                                selected = destination == dest,
                                                onClick = { destination = dest },
                                                icon = {
                                                    FlaticonIcon(
                                                        icon = dest.icon,
                                                        contentDescription = dest.label,
                                                        size = 20.dp,
                                                    )
                                                },
                                                label = { Text(dest.label) },
                                            )
                                        }
                                    }
                                }
                            }
                        },
                    ) { innerPadding ->
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding),
                        ) {
                            if (isMedium) {
                                NavigationRail(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                ) {
                                    SoftifyDestination.entries.forEach { dest ->
                                        NavigationRailItem(
                                            selected = destination == dest,
                                            onClick = { destination = dest },
                                            icon = {
                                                FlaticonIcon(
                                                    icon = dest.icon,
                                                    contentDescription = dest.label,
                                                    size = 20.dp,
                                                )
                                            },
                                            label = { Text(dest.label) },
                                        )
                                    }
                                }
                            }
                            SoftifyDestinationContent(
                                destination = destination,
                                state = state,
                                feedColumns = feedColumns,
                                controller = controller,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = showFullScreenPlayer,
                    enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                ) {
                    FullScreenPlayerScreen(
                        state = state,
                        onDismiss = { showFullScreenPlayer = false },
                        onTogglePlayPause = controller::togglePlayPause,
                        onNext = controller::skipNext,
                        onPrev = controller::skipPrevious,
                        onSeek = controller::seekTo,
                        onToggleShuffle = controller::toggleShuffle,
                        onCycleRepeat = controller::cycleRepeatMode,
                        onToggleLike = controller::toggleLike,
                        onPlayQueueIndex = controller::playQueueIndex,
                        onOpenSettings = {
                            showFullScreenPlayer = false
                            destination = SoftifyDestination.Settings
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SoftifyDestinationContent(
    destination: SoftifyDestination,
    state: SoftifyUiState,
    feedColumns: Int,
    controller: SoftifyAppController,
    modifier: Modifier = Modifier,
) {
    when (destination) {
        SoftifyDestination.Home -> HomeScreen(
            state = state,
            columns = feedColumns,
            onPlayTrack = controller::playTrack,
            onToggleLike = controller::toggleLike,
            onRefreshRecommendations = controller::refreshRecommendationsNow,
            modifier = modifier,
        )
        SoftifyDestination.Search -> SearchScreen(
            state = state,
            onQueryChange = controller::updateSearchQuery,
            onToggleShowVariants = controller::setShowSearchVariants,
            onPlayTrack = controller::playTrack,
            onToggleLike = controller::toggleLike,
            modifier = modifier,
        )
        SoftifyDestination.Library -> LibraryScreen(
            state = state,
            onPlayTrack = controller::playTrack,
            onExportM3u8 = controller::exportPlaylistM3u8,
            onScanFolder = controller::scanLocalFolder,
            onImportSpotify = controller::importSpotifyPlaylist,
            modifier = modifier,
        )
        SoftifyDestination.Settings -> SettingsScreen(
            state = state,
            onQualityChange = controller::setQualityPreset,
            onToggleEqEnabled = controller::setEqualizerEnabled,
            onSelectEqPreset = controller::selectEqualizerPreset,
            onBandGainChange = controller::updateBandGain,
            onSelectLoudnessProfile = controller::setLoudnessProfile,
            onDarkThemeOverride = controller::setDarkThemeOverride,
            onDynamicColorChange = controller::setDynamicColorEnabled,
            modifier = modifier,
        )
    }
}

@Composable
fun SoftifyRootPlaceholder(
    controller: SoftifyAppController = remember { SoftifyAppController.createWithAudio() },
) {
    SoftifyApp(controller = controller)
}
