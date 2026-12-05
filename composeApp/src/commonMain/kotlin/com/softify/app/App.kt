package com.softify.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.softify.app.ui.WhatsNewScreen
import com.softify.app.ui.SettingsScreen
import com.softify.app.ui.SoftifyIcon
import com.softify.app.ui.onboarding.OnboardingFlow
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
    val useDark = state.darkThemeOverride ?: true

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
                            if (isCompact) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            Brush.verticalGradient(
                                                0f to Color.Transparent,
                                                0.45f to MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                                1f to MaterialTheme.colorScheme.surface,
                                            ),
                                        )
                                        .navigationBarsPadding(),
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        MiniPlayerBar(
                                            state = state,
                                            onTogglePlayPause = controller::togglePlayPause,
                                            onNext = controller::skipNext,
                                            onOpenFullPlayer = { showFullScreenPlayer = true },
                                            modifier = Modifier.padding(horizontal = 12.dp),
                                        )
                                        FloatingCapsuleBottomNav(
                                            destination = destination,
                                            onSelect = { destination = it },
                                        )
                                    }
                                }
                            } else {
                                MiniPlayerBar(
                                    state = state,
                                    onTogglePlayPause = controller::togglePlayPause,
                                    onNext = controller::skipNext,
                                    onOpenFullPlayer = { showFullScreenPlayer = true },
                                )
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
                        controller = controller,
                    )
                }

                AnimatedVisibility(
                    visible = state.showOnboarding,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    OnboardingFlow(
                        initialUsername = state.username,
                        cardNumber = state.profileCardNumber,
                        onImportSpotify = controller::importSpotifyPlaylist,
                        onScanLocalFolder = controller::scanLocalFolder,
                        onComplete = controller::completeOnboarding,
                    )
                }

                AnimatedVisibility(
                    visible = !state.showOnboarding && state.showWhatsNew,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    WhatsNewScreen(
                        version = state.whatsNewVersion,
                        onDismiss = controller::dismissWhatsNew,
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
            onOpenArtistAlbums = controller::loadArtistAlbums,
            modifier = modifier,
        )
        SoftifyDestination.Search -> SearchScreen(
            state = state,
            onQueryChange = controller::updateSearchQuery,
            onToggleShowVariants = controller::setShowSearchVariants,
            onPlayTrack = controller::playTrack,
            onToggleLike = controller::toggleLike,
            onLoadMoodsAndGenres = controller::loadMoodsAndGenres,
            onOpenGenreDetail = controller::loadGenreDetail,
            onOpenAlbum = controller::playRemoteAlbum,
            onOpenArtist = controller::openArtistPage,
            onCloseArtist = controller::closeArtistPage,
            modifier = modifier,
        )
        SoftifyDestination.Library -> LibraryScreen(
            state = state,
            onPlayTrack = controller::playTrack,
            onExportM3u8 = controller::exportPlaylistM3u8,
            onScanFolder = controller::scanLocalFolder,
            onImportSpotify = controller::importSpotifyPlaylist,
            onDownloadTrack = controller::downloadTrack,
            onRemoveDownload = controller::removeDownload,
            onImportPlaylistUrl = controller::importPlaylistFromUrl,
            onCreatePlaylist = { name -> controller.createPlaylist(name) },
            onAddToPlaylist = controller::addTrackToPlaylist,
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
            onReplayOnboarding = controller::replayOnboarding,
            onSpatial3DChange = { spatial ->
                controller.setSpatial3DState(
                    enabled = spatial.enabled,
                    roomPreset = spatial.roomPreset,
                    roomMaterial = spatial.roomMaterial,
                    roomSize = spatial.roomSize,
                    walls = spatial.walls,
                    nodesFlat = spatial.nodesFlat,
                )
            },
            onReverbChange = { reverb ->
                controller.setReverbState(
                    enabled = reverb.enabled,
                    presetName = reverb.presetName,
                    mix = reverb.mix,
                    roomSize = reverb.roomSize,
                    damping = reverb.damping,
                    wet = reverb.wet,
                    dry = reverb.dry,
                    width = reverb.width,
                    preDelayMs = reverb.preDelayMs,
                )
            },
            onApplyAutoEq = { name, bands -> controller.applyAutoEqProfile(name, bands) },
            onRefreshModules = controller::refreshModuleStore,
            onToggleModule = controller::toggleModule,
            onReorderModule = controller::reorderModule,
            onCacheLimitChange = controller::setCacheLimitMb,
            onClearPlayerCache = controller::clearPlayerCache,
            onToggleAutoCrossfade = controller::setAutoCrossfade,
            onToggleGapless = controller::setGapless,
            onSelectCrossmixStyle = controller::setCrossmixStyle,
            onConnectLastFm = controller::connectLastFm,
            onToggleScrobbling = controller::setScrobblingEnabled,
            onDisconnectService = controller::disconnectService,
            onCheckUpdates = { controller.checkForUpdates() },
            onToggleEightD = controller::setEightDEnabled,
            onEightDRateChange = controller::setEightDRate,
            onToggleMono = controller::setMonoEnabled,
            onToggleDolbyAtmos = controller::setDolbyAtmosEnabled,
            controller = controller,
            modifier = modifier,
        )
    }
}

@Composable
private fun FloatingCapsuleBottomNav(
    destination: SoftifyDestination,
    onSelect: (SoftifyDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(30.dp),
        color = Color(0xFF1C1D24).copy(alpha = 0.96f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
        shadowElevation = 10.dp,
        modifier = modifier
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .widthIn(max = 342.dp)
            .fillMaxWidth(),
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
        ) {
            SoftifyDestination.entries.forEach { dest ->
                val selected = destination == dest
                val pillColor by animateColorAsState(
                    targetValue = if (selected) Color.White.copy(alpha = 0.11f) else Color.Transparent,
                    label = "navPillBg",
                )
                val contentColor by animateColorAsState(
                    targetValue = if (selected) Color.White else Color(0xFF8E92A4),
                    label = "navPillFg",
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(pillColor)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSelect(dest) },
                        )
                        .padding(vertical = 7.dp),
                ) {
                    FlaticonIcon(
                        icon = dest.icon,
                        contentDescription = dest.label,
                        size = 19.dp,
                        tint = contentColor,
                    )
                    Text(
                        text = dest.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
fun SoftifyRootPlaceholder(
    controller: SoftifyAppController = remember { SoftifyAppController.createWithAudio() },
) {
    SoftifyApp(controller = controller)
}
