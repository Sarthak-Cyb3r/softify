package com.softify.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.softify.app.theme.MdSpacing
import com.softify.shared.domain.AudioQualityPreset
import com.softify.shared.domain.LoudnessProfile
import com.softify.shared.state.SoftifyUiState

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
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(MdSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(MdSpacing.sm),
    ) {
        Spacer(modifier = Modifier.height(MdSpacing.xs))
        Text(
            text = "Settings",
            style = MaterialTheme.typography.headlineMedium,
        )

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
                    label = {
                        Text(preset.name.lowercase().replaceFirstChar { it.uppercase() })
                    },
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        EqualizerSection(
            state = state,
            onToggleEnabled = onToggleEqEnabled,
            onSelectPreset = onSelectEqPreset,
            onBandGainChange = onBandGainChange,
            onSelectLoudnessProfile = onSelectLoudnessProfile,
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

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

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        ListItem(
            headlineContent = { Text("Rust Fleet Server") },
            supportingContent = { Text(state.serverUrl) },
            leadingContent = {
                FlaticonIcon(
                    icon = SoftifyIcon.Settings,
                    contentDescription = "Server",
                    size = 22.dp,
                )
            },
        )
        ListItem(
            headlineContent = { Text("Architecture") },
            supportingContent = { Text("Rust Native Engine (softify_native) + Kotlin Multiplatform + Material 3") },
        )
        Spacer(modifier = Modifier.height(MdSpacing.xl))
    }
}
