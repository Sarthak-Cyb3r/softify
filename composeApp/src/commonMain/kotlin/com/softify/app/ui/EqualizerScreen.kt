package com.softify.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.softify.app.theme.MdSpacing
import com.softify.shared.domain.LoudnessProfile
import com.softify.shared.state.SoftifyUiState
import kotlin.math.roundToInt

/**
 * Reusable DSP & 10-band Equalizer controls section embedded inside Settings.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EqualizerSection(
    state: SoftifyUiState,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (String) -> Unit,
    onBandGainChange: (Int, Double) -> Unit,
    onSelectLoudnessProfile: (LoudnessProfile) -> Unit,
    modifier: Modifier = Modifier,
) {
    val eq = state.equalizer

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MdSpacing.sm),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
                modifier = Modifier.weight(1f),
            ) {
                FlaticonIcon(
                    icon = SoftifyIcon.Equalizer,
                    contentDescription = "DSP & Equalizer",
                    size = 22.dp,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column {
                    Text(
                        text = "DSP & Equalizer",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "RBJ Biquad IIR • True-Peak Limiter (${((state.computedGainMultiplier * 100).roundToInt() / 100.0)}x)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Switch(
                checked = eq.enabled,
                onCheckedChange = onToggleEnabled,
            )
        }

        ElevatedCard(
            shape = MaterialTheme.shapes.medium,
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
                    text = "Loudness Normalization (EBU R128)",
                    style = MaterialTheme.typography.titleSmall,
                )
                val profiles = LoudnessProfile.entries
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    profiles.forEachIndexed { idx, prof ->
                        SegmentedButton(
                            selected = state.loudnessProfile == prof,
                            onClick = { onSelectLoudnessProfile(prof) },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = profiles.size),
                            label = {
                                Text(prof.name.lowercase().replaceFirstChar { it.uppercase() })
                            },
                        )
                    }
                }
            }
        }

        if (state.presets.isNotEmpty()) {
            Text(
                text = "EQ Presets (${eq.currentPreset})",
                style = MaterialTheme.typography.titleSmall,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(MdSpacing.xs),
            ) {
                state.presets.forEach { preset ->
                    FilterChip(
                        selected = eq.currentPreset == preset.name,
                        onClick = { onSelectPreset(preset.name) },
                        label = { Text(preset.name) },
                    )
                }
            }
        }

        ElevatedCard(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(MdSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(MdSpacing.xxs),
            ) {
                Text(
                    text = "10-Band Parametric Gains",
                    style = MaterialTheme.typography.titleSmall,
                )
                eq.bandGains.forEachIndexed { idx, gain ->
                    val freq = eq.bandFrequencies.getOrElse(idx) { 1000.0 }
                    val label = if (freq >= 1000.0) "${(freq / 1000.0).roundToInt()}kHz" else "${freq.roundToInt()}Hz"
                    val formattedGain = ((gain * 10.0).roundToInt() / 10.0)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(0.18f),
                        )
                        Slider(
                            value = gain.toFloat(),
                            onValueChange = { onBandGainChange(idx, it.toDouble()) },
                            valueRange = -12f..12f,
                            enabled = eq.enabled,
                            modifier = Modifier.weight(0.64f),
                        )
                        Text(
                            text = "${if (formattedGain > 0) "+" else ""}$formattedGain dB",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(0.18f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun EqualizerScreen(
    state: SoftifyUiState,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (String) -> Unit,
    onBandGainChange: (Int, Double) -> Unit,
    onSelectLoudnessProfile: (LoudnessProfile) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(MdSpacing.sm),
    ) {
        EqualizerSection(
            state = state,
            onToggleEnabled = onToggleEnabled,
            onSelectPreset = onSelectPreset,
            onBandGainChange = onBandGainChange,
            onSelectLoudnessProfile = onSelectLoudnessProfile,
        )
        Spacer(modifier = Modifier.height(MdSpacing.lg))
    }
}
