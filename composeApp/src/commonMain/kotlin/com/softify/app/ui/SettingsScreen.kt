package com.softify.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.softify.app.theme.MdSpacing
import com.softify.shared.audio.CrossmixStyle
import com.softify.shared.domain.AudioQualityPreset
import com.softify.shared.domain.LoudnessProfile
import com.softify.shared.network.AuthService
import com.softify.shared.network.ModuleStoreState
import com.softify.shared.network.createAppUpdater
import com.softify.shared.state.ReverbState
import com.softify.shared.state.SoftifyUiState
import com.softify.shared.state.Spatial3DState
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class SettingsCategory(
    val title: String,
    val icon: SoftifyIcon,
) {
    AudioLab("Audio Lab", SoftifyIcon.Equalizer),
    Playback("Playback", SoftifyIcon.Play),
    NowPlaying("Now Playing", SoftifyIcon.Lyrics),
    AppBehaviour("App behaviour", SoftifyIcon.Settings),
    Customisation("Customisation", SoftifyIcon.Music),
    Storage("Storage", SoftifyIcon.Library),
    ImportSync("Import & Sync", SoftifyIcon.Repeat),
}

private data class SettingsSearchEntry(
    val title: String,
    val subtitle: String,
    val categoryLabel: String,
    val keywords: String,
    val onOpen: () -> Unit,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: SoftifyUiState,
    onQualityChange: (AudioQualityPreset) -> Unit,
    onToggleEqEnabled: (Boolean) -> Unit,
    onSelectEqPreset: (String) -> Unit,
    onBandGainChange: (Int, Double) -> Unit,
    onSelectLoudnessProfile: (LoudnessProfile) -> Unit,
    onDarkThemeOverride: (Boolean?) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onReplayOnboarding: () -> Unit,
    modifier: Modifier = Modifier,
    onSpatial3DChange: (Spatial3DState) -> Unit = {},
    onReverbChange: (ReverbState) -> Unit = {},
    onApplyAutoEq: (String, List<Double>) -> Unit = { _, _ -> },
    onRefreshModules: () -> Unit = {},
    onToggleModule: (String, Boolean) -> Unit = { _, _ -> },
    onReorderModule: (String, Int) -> Unit = { _, _ -> },
    onCacheLimitChange: (Int) -> Unit = {},
    onClearPlayerCache: () -> Unit = {},
    onToggleAutoCrossfade: (Boolean) -> Unit = {},
    onToggleGapless: (Boolean) -> Unit = {},
    onSelectCrossmixStyle: (CrossmixStyle) -> Unit = {},
    onConnectLastFm: (String, String) -> Unit = { _, _ -> },
    onToggleScrobbling: (Boolean) -> Unit = {},
    onDisconnectService: (AuthService) -> Unit = {},
    onCheckUpdates: () -> Unit = {},
    onToggleEightD: (Boolean) -> Unit = {},
    onEightDRateChange: (Float) -> Unit = {},
    onToggleMono: (Boolean) -> Unit = {},
    onToggleDolbyAtmos: (Boolean) -> Unit = {},
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var activeCategory by rememberSaveable { mutableStateOf<SettingsCategory?>(null) }
    var showModuleStoreSheet by rememberSaveable { mutableStateOf(false) }

    // Local preferences for sub-pages without backend state yet
    var lyricsGlowEnabled by rememberSaveable { mutableStateOf(true) }
    var dynamicArtBlur by rememberSaveable { mutableStateOf(true) }
    var hardwareOffload by rememberSaveable { mutableStateOf(true) }
    var autoScanFolders by rememberSaveable { mutableStateOf(true) }

    // If inside a category sub-page, render its dedicated view with a back header
    val currentCategory = activeCategory
    if (currentCategory != null) {
        Column(modifier = modifier.fillMaxSize()) {
            SettingsSubPageHeader(
                title = currentCategory.title,
                onBack = { activeCategory = null },
            )
            if (currentCategory == SettingsCategory.AudioLab) {
                EqualizerScreen(
                    state = state,
                    onToggleEnabled = onToggleEqEnabled,
                    onSelectPreset = onSelectEqPreset,
                    onBandGainChange = onBandGainChange,
                    onSelectLoudnessProfile = onSelectLoudnessProfile,
                    onSpatial3DChange = onSpatial3DChange,
                    onReverbChange = onReverbChange,
                    onApplyAutoEq = onApplyAutoEq,
                    onToggleEightD = onToggleEightD,
                    onEightDRateChange = onEightDRateChange,
                    onToggleMono = onToggleMono,
                    onToggleDolbyAtmos = onToggleDolbyAtmos,
                    modifier = Modifier.weight(1f),
                )
            } else {
                val subScroll = rememberScrollState()
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(subScroll)
                        .padding(horizontal = MdSpacing.sm, vertical = MdSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(MdSpacing.sm),
                ) {
                    when (currentCategory) {
                        SettingsCategory.Playback -> PlaybackSettingsContent(
                            state = state,
                            onQualityChange = onQualityChange,
                            onSelectLoudnessProfile = onSelectLoudnessProfile,
                            onGaplessChange = onToggleGapless,
                            onCrossfadeChange = onToggleAutoCrossfade,
                            onSelectCrossmixStyle = onSelectCrossmixStyle,
                        )
                        SettingsCategory.NowPlaying -> NowPlayingSettingsContent(
                            lyricsGlowEnabled = lyricsGlowEnabled,
                            onLyricsGlowChange = { lyricsGlowEnabled = it },
                            dynamicArtBlur = dynamicArtBlur,
                            onDynamicArtBlurChange = { dynamicArtBlur = it },
                        )
                        SettingsCategory.AppBehaviour -> AppBehaviourSettingsContent(
                            state = state,
                            hardwareOffload = hardwareOffload,
                            onHardwareOffloadChange = { hardwareOffload = it },
                            onReplayOnboarding = onReplayOnboarding,
                        )
                        SettingsCategory.Customisation -> CustomisationSettingsContent(
                            state = state,
                            onDarkThemeOverride = onDarkThemeOverride,
                            onDynamicColorChange = onDynamicColorChange,
                        )
                        SettingsCategory.Storage -> StorageSettingsContent(
                            state = state,
                            onCacheLimitChange = onCacheLimitChange,
                            onClearPlayerCache = onClearPlayerCache,
                        )
                        SettingsCategory.ImportSync -> ImportSyncSettingsContent(
                            state = state,
                            autoScanFolders = autoScanFolders,
                            onAutoScanChange = { autoScanFolders = it },
                            onConnectLastFm = onConnectLastFm,
                            onToggleScrobbling = onToggleScrobbling,
                            onDisconnectService = onDisconnectService,
                            onCheckUpdates = onCheckUpdates,
                        )
                        SettingsCategory.AudioLab -> Unit
                    }
                    Spacer(modifier = Modifier.height(MdSpacing.xl))
                }
            }
        }
        return
    }

    val searchCatalog = remember(state, searchQuery) {
        listOf(
            SettingsSearchEntry(
                title = "Audio Lab",
                subtitle = "10-Band EQ, Frequency Graph, AutoEQ, 3D Sims & Reverb",
                categoryLabel = "Audio Lab",
                keywords = "audio lab equalizer eq graph bands autoeq 3d sims reverb dsp",
                onOpen = { activeCategory = SettingsCategory.AudioLab },
            ),
            SettingsSearchEntry(
                title = "Playback & Streaming Quality",
                subtitle = "${state.qualityPreset.name.lowercase().replaceFirstChar { it.uppercase() }} • EBU R128 loudness",
                categoryLabel = "Playback",
                keywords = "playback quality lossless standard high loudness normalization gapless crossfade",
                onOpen = { activeCategory = SettingsCategory.Playback },
            ),
            SettingsSearchEntry(
                title = "Now Playing",
                subtitle = "Synced lyrics glow, artwork blur & immersive controls",
                categoryLabel = "Now Playing",
                keywords = "now playing lyrics glow artwork blur player screen",
                onOpen = { activeCategory = SettingsCategory.NowPlaying },
            ),
            SettingsSearchEntry(
                title = "App behaviour",
                subtitle = "Rust Fleet Server (${state.serverUrl}) & audio engine",
                categoryLabel = "App behaviour",
                keywords = "app behaviour behavior server rust native fleet hardware offload",
                onOpen = { activeCategory = SettingsCategory.AppBehaviour },
            ),
            SettingsSearchEntry(
                title = "Replay Onboarding",
                subtitle = "Revisit the Softify welcome & audio setup tour",
                categoryLabel = "App behaviour",
                keywords = "replay onboarding tutorial welcome setup tour",
                onOpen = onReplayOnboarding,
            ),
            SettingsSearchEntry(
                title = "Customisation",
                subtitle = "Theme mode, Material You Dynamic Color & profile",
                categoryLabel = "Customisation",
                keywords = "customisation customization theme dark light system dynamic color material you profile",
                onOpen = { activeCategory = SettingsCategory.Customisation },
            ),
            SettingsSearchEntry(
                title = "Storage & Cache",
                subtitle = "${state.cacheLimitMb} MB cache limit • ${state.cacheState.downloadedTrackIds.size} offline",
                categoryLabel = "Storage",
                keywords = "storage cache limit downloads offline tracks clear",
                onOpen = { activeCategory = SettingsCategory.Storage },
            ),
            SettingsSearchEntry(
                title = "Import & Sync",
                subtitle = "Spotify playlists, M3U8 export & local folder scan",
                categoryLabel = "Import & Sync",
                keywords = "import sync spotify m3u8 playlist local folder scan",
                onOpen = { activeCategory = SettingsCategory.ImportSync },
            ),
        )
    }

    val filteredEntries = remember(searchQuery, searchCatalog) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) emptyList()
        else searchCatalog.filter {
            it.title.lowercase().contains(q) ||
                it.subtitle.lowercase().contains(q) ||
                it.keywords.contains(q)
        }
    }

    val scroll = rememberScrollState()
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(MdSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(MdSpacing.sm),
    ) {
        Spacer(modifier = Modifier.height(MdSpacing.xs))

        // Header
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "${state.username} • USR#${state.profileCardNumber}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Live Search Settings Bar
        SettingsSearchBar(
            query = searchQuery,
            onQueryChange = { searchQuery = it },
        )

        if (searchQuery.isNotBlank()) {
            if (filteredEntries.isEmpty()) {
                ElevatedCard(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No settings match \"$searchQuery\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(MdSpacing.md),
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    filteredEntries.forEach { entry ->
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { entry.onOpen() },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = entry.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = "›",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 12.dp),
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // Recommended for you contextual tips card
            RecommendedTipCard(
                state = state,
                onOpenAudioLab = { activeCategory = SettingsCategory.AudioLab },
                onOpenPlayback = { activeCategory = SettingsCategory.Playback },
            )

            // Module Store card
            ModuleStoreCard(
                moduleStoreState = state.moduleStoreState,
                expanded = showModuleStoreSheet,
                onToggleExpand = { showModuleStoreSheet = !showModuleStoreSheet },
                onRefreshModules = onRefreshModules,
                onToggleModule = onToggleModule,
                onReorderModule = onReorderModule,
                onOpenAudioLab = { activeCategory = SettingsCategory.AudioLab },
            )

            // Rounded Category Bubbles
            Text(
                text = "Categories",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )

            val themeLabel = when (state.darkThemeOverride) {
                null -> "System"
                false -> "Light"
                true -> "Dark"
            }

            val categories = listOf(
                Triple(
                    SettingsCategory.AudioLab,
                    "EQ ${if (state.equalizer.enabled) "On" else "Off"} • ${state.equalizer.currentPreset} • 3D Sims",
                    MaterialTheme.colorScheme.primaryContainer,
                ),
                Triple(
                    SettingsCategory.Playback,
                    "${state.qualityPreset.name.lowercase().replaceFirstChar { it.uppercase() }} • ${state.loudnessProfile.name.lowercase().replaceFirstChar { it.uppercase() }}",
                    MaterialTheme.colorScheme.secondaryContainer,
                ),
                Triple(
                    SettingsCategory.NowPlaying,
                    "Synced lyrics glow • Dynamic blur",
                    MaterialTheme.colorScheme.tertiaryContainer,
                ),
                Triple(
                    SettingsCategory.AppBehaviour,
                    "Rust native engine • Onboarding",
                    MaterialTheme.colorScheme.surfaceContainerHighest,
                ),
                Triple(
                    SettingsCategory.Customisation,
                    "$themeLabel theme • Dynamic ${if (state.dynamicColorEnabled) "On" else "Off"}",
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                ),
                Triple(
                    SettingsCategory.Storage,
                    "${state.cacheLimitMb} MB limit • ${state.cacheState.downloadedTrackIds.size} offline",
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                ),
                Triple(
                    SettingsCategory.ImportSync,
                    "Spotify • M3U8 • Local folder sync",
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.75f),
                ),
            )

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                categories.forEach { (category, subtitle, badgeColor) ->
                    SettingsCategoryBubble(
                        title = category.title,
                        subtitle = subtitle,
                        icon = category.icon,
                        badgeColor = badgeColor,
                        onClick = { activeCategory = category },
                    )
                }
            }

            // Quick Replay Onboarding footer row
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "Onboarding Tour",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "Revisit Softify setup & profile card",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(onClick = onReplayOnboarding) {
                        Text("Replay")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(MdSpacing.xl))
    }
}

@Composable
private fun SettingsSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            FlaticonIcon(
                icon = SoftifyIcon.Search,
                contentDescription = "Search settings",
                size = 18.dp,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search settings",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                Text(
                    text = "Clear",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onQueryChange("") }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun RecommendedTipCard(
    state: SoftifyUiState,
    onOpenAudioLab: () -> Unit,
    onOpenPlayback: () -> Unit,
) {
    val (tipTitle, tipBody, actionLabel, onAction) = when {
        !state.equalizer.enabled -> Tuple4(
            "Enable Audio Lab DSP",
            "Unlock the 10-band EQ curve, AutoEQ headphone profiles, and 3D room sims.",
            "Open Lab",
            onOpenAudioLab,
        )
        state.qualityPreset != AudioQualityPreset.LOSSLESS -> Tuple4(
            "Upgrade to Lossless Playback",
            "Stream bit-accurate audio to get the most out of your Audio Lab tuning.",
            "Playback",
            onOpenPlayback,
        )
        else -> Tuple4(
            "Try 3D Acoustic Room Sims",
            "Place Vocal, Sub, and Ambience nodes inside a Studio or Living room space.",
            "3D Sims",
            onOpenAudioLab,
        )
    }

    ElevatedCard(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .clickable { onAction() },
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary,
                ) {
                    Text(
                        text = "Recommended for you",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
                ) {
                    Text(
                        text = "$actionLabel ›",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            Text(
                text = tipTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = tipBody,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ModuleStoreCard(
    moduleStoreState: ModuleStoreState,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onRefreshModules: () -> Unit,
    onToggleModule: (String, Boolean) -> Unit,
    onReorderModule: (String, Int) -> Unit,
    onOpenAudioLab: () -> Unit,
) {
    val modules = moduleStoreState.modules
    val activeCount = modules.count { it.enabled }
    ElevatedCard(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onToggleExpand() },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(MaterialTheme.colorScheme.tertiaryContainer),
                    ) {
                        FlaticonIcon(
                            icon = SoftifyIcon.Equalizer,
                            contentDescription = "Module Store",
                            size = 20.dp,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                    Column {
                        Text(
                            text = "Module Store",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${modules.size} modules • Sources, Lyrics & DSP",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = "$activeCount Active",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }

            if (expanded) {
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Installed Modules",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(
                        onClick = onRefreshModules,
                        enabled = !moduleStoreState.isLoading,
                    ) {
                        Text(if (moduleStoreState.isLoading) "Refreshing..." else "Refresh")
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    modules.forEachIndexed { idx, module ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "${module.name} v${module.version}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (module.description.isNotBlank()) {
                                    Text(
                                        text = module.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                TextButton(
                                    onClick = { onReorderModule(module.id, -1) },
                                    enabled = idx > 0,
                                ) {
                                    Text("↑")
                                }
                                TextButton(
                                    onClick = { onReorderModule(module.id, 1) },
                                    enabled = idx < modules.lastIndex,
                                ) {
                                    Text("↓")
                                }
                                Switch(
                                    checked = module.enabled,
                                    onCheckedChange = { onToggleModule(module.id, it) },
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onOpenAudioLab,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Configure in Audio Lab")
                }
            }
        }
    }
}

@Composable
private fun SettingsCategoryBubble(
    title: String,
    subtitle: String,
    icon: SoftifyIcon,
    badgeColor: Color,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(badgeColor),
            ) {
                FlaticonIcon(
                    icon = icon,
                    contentDescription = title,
                    size = 20.dp,
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "›",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 22.sp,
            )
        }
    }
}

@Composable
private fun SettingsSubPageHeader(
    title: String,
    onBack: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MdSpacing.sm, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onBack),
        ) {
            Text(
                text = "←",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaybackSettingsContent(
    state: SoftifyUiState,
    onQualityChange: (AudioQualityPreset) -> Unit,
    onSelectLoudnessProfile: (LoudnessProfile) -> Unit,
    onGaplessChange: (Boolean) -> Unit,
    onCrossfadeChange: (Boolean) -> Unit,
    onSelectCrossmixStyle: (CrossmixStyle) -> Unit,
) {
    Text(
        text = "Streaming Audio Quality",
        style = MaterialTheme.typography.titleMedium,
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(MdSpacing.xs),
    ) {
        AudioQualityPreset.entries.forEach { preset ->
            FilterChip(
                selected = state.qualityPreset == preset,
                onClick = { onQualityChange(preset) },
                label = { Text(preset.name.lowercase().replaceFirstChar { it.uppercase() }) },
            )
        }
    }

    Text(
        text = "Loudness Normalization (EBU R128)",
        style = MaterialTheme.typography.titleMedium,
    )
    val profiles = LoudnessProfile.entries
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        profiles.forEachIndexed { idx, prof ->
            SegmentedButton(
                selected = state.loudnessProfile == prof,
                onClick = { onSelectLoudnessProfile(prof) },
                shape = SegmentedButtonDefaults.itemShape(index = idx, count = profiles.size),
                label = { Text(prof.name.lowercase().replaceFirstChar { it.uppercase() }) },
            )
        }
    }

    ListItem(
        headlineContent = { Text("Gapless Playback") },
        supportingContent = { Text("Eliminate silence between consecutive album tracks") },
        trailingContent = { Switch(checked = state.gaplessEnabled, onCheckedChange = onGaplessChange) },
    )
    ListItem(
        headlineContent = { Text("Auto Crossfade") },
        supportingContent = { Text("Smoothly blend track transitions") },
        trailingContent = { Switch(checked = state.autoCrossfadeEnabled, onCheckedChange = onCrossfadeChange) },
    )

    Text(
        text = "Crossmix Style",
        style = MaterialTheme.typography.titleMedium,
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(MdSpacing.xs),
    ) {
        CrossmixStyle.entries.forEach { style ->
            FilterChip(
                selected = state.crossmixStyle == style,
                onClick = { onSelectCrossmixStyle(style) },
                label = { Text(style.displayName) },
            )
        }
    }
}

@Composable
private fun NowPlayingSettingsContent(
    lyricsGlowEnabled: Boolean,
    onLyricsGlowChange: (Boolean) -> Unit,
    dynamicArtBlur: Boolean,
    onDynamicArtBlurChange: (Boolean) -> Unit,
) {
    ListItem(
        headlineContent = { Text("Synced Lyrics Glow") },
        supportingContent = { Text("Highlight active word and line in real time") },
        trailingContent = { Switch(checked = lyricsGlowEnabled, onCheckedChange = onLyricsGlowChange) },
    )
    ListItem(
        headlineContent = { Text("Dynamic Artwork Backdrop") },
        supportingContent = { Text("Sample album palette for Now Playing gradients") },
        trailingContent = { Switch(checked = dynamicArtBlur, onCheckedChange = onDynamicArtBlurChange) },
    )
}

@Composable
private fun AppBehaviourSettingsContent(
    state: SoftifyUiState,
    hardwareOffload: Boolean,
    onHardwareOffloadChange: (Boolean) -> Unit,
    onReplayOnboarding: () -> Unit,
) {
    ListItem(
        headlineContent = { Text("Hardware Audio Offload") },
        supportingContent = { Text("Prefer native Rust DSP pipeline (softify_native)") },
        trailingContent = { Switch(checked = hardwareOffload, onCheckedChange = onHardwareOffloadChange) },
    )
    ListItem(
        headlineContent = { Text("Rust Fleet Server") },
        supportingContent = { Text(state.serverUrl) },
    )
    ListItem(
        headlineContent = { Text("Architecture") },
        supportingContent = { Text("Rust Native Engine (softify_native) + Kotlin Multiplatform + Material 3") },
    )
    ListItem(
        headlineContent = { Text("Onboarding") },
        supportingContent = { Text("Revisit welcome & audio calibration") },
        trailingContent = {
            OutlinedButton(onClick = onReplayOnboarding) {
                Text("Replay Onboarding")
            }
        },
    )
}

@Composable
private fun CustomisationSettingsContent(
    state: SoftifyUiState,
    onDarkThemeOverride: (Boolean?) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
) {
    Text(
        text = "Appearance (Material 3)",
        style = MaterialTheme.typography.titleMedium,
    )
    val themeModes = listOf(null to "System", false to "Light", true to "Dark")
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        themeModes.forEachIndexed { idx, (mode, label) ->
            SegmentedButton(
                selected = state.darkThemeOverride == mode,
                onClick = { onDarkThemeOverride(mode) },
                shape = SegmentedButtonDefaults.itemShape(index = idx, count = themeModes.size),
                label = { Text(label) },
            )
        }
    }
    ListItem(
        headlineContent = { Text("Material You Dynamic Color") },
        supportingContent = { Text("Uses wallpaper palette on Android 12+ devices") },
        trailingContent = {
            Switch(
                checked = state.dynamicColorEnabled,
                onCheckedChange = onDynamicColorChange,
            )
        },
    )
    ListItem(
        headlineContent = { Text("Profile (${state.username})") },
        supportingContent = { Text("USR#${state.profileCardNumber}") },
    )
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "${(kb * 10.0).roundToInt() / 10.0} KB"
    val mb = kb / 1024.0
    if (mb < 1024.0) return "${(mb * 10.0).roundToInt() / 10.0} MB"
    val gb = mb / 1024.0
    return "${(gb * 100.0).roundToInt() / 100.0} GB"
}

@Composable
private fun StorageSettingsContent(
    state: SoftifyUiState,
    onCacheLimitChange: (Int) -> Unit,
    onClearPlayerCache: () -> Unit,
) {
    val cache = state.cacheState
    ElevatedCard(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(MdSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(MdSpacing.xs),
        ) {
            Text(
                text = "Audio Cache Limit: ${state.cacheLimitMb} MB",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Slider(
                value = state.cacheLimitMb.toFloat().coerceIn(128f, 16384f),
                onValueChange = { onCacheLimitChange(it.roundToInt()) },
                valueRange = 128f..16384f,
            )
            Text(
                text = "Player Cache: ${formatBytes(cache.playerCacheBytes)} • Downloads: ${formatBytes(cache.downloadCacheBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Offline Tracks: ${cache.downloadedTrackIds.size} • Indexed Library: ${state.libraryTracks.size}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            OutlinedButton(
                onClick = onClearPlayerCache,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Clear Player Cache")
            }
        }
    }
}

@Composable
private fun ImportSyncSettingsContent(
    state: SoftifyUiState,
    autoScanFolders: Boolean,
    onAutoScanChange: (Boolean) -> Unit,
    onConnectLastFm: (String, String) -> Unit,
    onToggleScrobbling: (Boolean) -> Unit,
    onDisconnectService: (AuthService) -> Unit,
    onCheckUpdates: () -> Unit,
) {
    var lastFmUserInput by rememberSaveable { mutableStateOf("") }
    var lastFmPassInput by rememberSaveable { mutableStateOf("") }
    val updater = remember { createAppUpdater() }
    val scope = rememberCoroutineScope()
    var localUpdateProgress by remember { mutableStateOf<Float?>(null) }
    var isInstallingUpdate by remember { mutableStateOf(false) }
    var updateStatusText by remember { mutableStateOf<String?>(null) }

    ListItem(
        headlineContent = { Text("Auto-Scan Local Music Folders") },
        supportingContent = { Text("Keep local library tracks synced on launch") },
        trailingContent = { Switch(checked = autoScanFolders, onCheckedChange = onAutoScanChange) },
    )
    ListItem(
        headlineContent = { Text("Playlists Ready for Export") },
        supportingContent = { Text("${state.playlists.size} playlists (M3U8 & Spotify import available in Library)") },
    )

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

    Text(
        text = "Connected Services",
        style = MaterialTheme.typography.titleMedium,
    )
    AuthService.entries.forEach { service ->
        val isConnected = service in state.connectedServices
        val label = service.name.lowercase().split('_').joinToString(" ") { part ->
            part.replaceFirstChar { it.uppercase() }
        }
        ListItem(
            headlineContent = { Text(label) },
            supportingContent = { Text(if (isConnected) "Connected" else "Not connected") },
            trailingContent = {
                if (isConnected) {
                    OutlinedButton(onClick = { onDisconnectService(service) }) {
                        Text("Disconnect")
                    }
                }
            },
        )
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

    Text(
        text = "Last.fm & Scrobbling",
        style = MaterialTheme.typography.titleMedium,
    )
    ListItem(
        headlineContent = { Text("Scrobbling") },
        supportingContent = {
            Text(
                state.lastFmUsername?.let { "Signed in as $it" }
                    ?: "Connect Last.fm to scrobble plays",
            )
        },
        trailingContent = {
            Switch(
                checked = state.scrobblingEnabled,
                onCheckedChange = onToggleScrobbling,
            )
        },
    )
    if (state.lastFmUsername == null) {
        ElevatedCard(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(MdSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(MdSpacing.xs),
            ) {
                OutlinedTextField(
                    value = lastFmUserInput,
                    onValueChange = { lastFmUserInput = it },
                    label = { Text("Last.fm Username") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = lastFmPassInput,
                    onValueChange = { lastFmPassInput = it },
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = {
                        onConnectLastFm(lastFmUserInput, lastFmPassInput)
                        lastFmPassInput = ""
                    },
                    enabled = lastFmUserInput.isNotBlank() && lastFmPassInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Connect Last.fm")
                }
            }
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

    ListItem(
        headlineContent = { Text("App Updates") },
        supportingContent = {
            Text(
                updateStatusText
                    ?: state.latestRelease?.let { "Latest: ${it.tag} (${it.name})" }
                    ?: "Check GitHub for new releases",
            )
        },
        trailingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs)) {
                if (state.latestRelease != null) {
                    Button(
                        onClick = {
                            val release = state.latestRelease ?: return@Button
                            scope.launch {
                                isInstallingUpdate = true
                                localUpdateProgress = 0f
                                updateStatusText = "Downloading ${release.tag}..."
                                val result = updater.downloadAndInstall(release) { progress ->
                                    localUpdateProgress = progress
                                }
                                isInstallingUpdate = false
                                updateStatusText = result.fold(
                                    onSuccess = { it },
                                    onFailure = { "Update failed: ${it.message ?: "unknown error"}" },
                                )
                            }
                        },
                        enabled = !isInstallingUpdate,
                    ) {
                        Text(if (isInstallingUpdate) "Installing..." else "Install Update")
                    }
                }
                OutlinedButton(
                    onClick = onCheckUpdates,
                    enabled = !state.isCheckingUpdates && !isInstallingUpdate,
                ) {
                    Text(if (state.isCheckingUpdates) "Checking..." else "Check Updates")
                }
            }
        },
    )
    val effectiveUpdateProgress = state.updateProgress ?: localUpdateProgress
    if (effectiveUpdateProgress != null) {
        LinearProgressIndicator(
            progress = { effectiveUpdateProgress.coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MdSpacing.sm),
        )
    }
}

private data class Tuple4<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
)
