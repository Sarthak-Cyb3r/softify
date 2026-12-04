package com.softify.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.softify.app.theme.MdSpacing
import com.softify.shared.domain.LoudnessProfile
import com.softify.shared.state.ReverbState
import com.softify.shared.state.SoftifyUiState
import com.softify.shared.state.Spatial3DState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private enum class AudioLabTab(val label: String) {
    Graph("Graph"),
    Bands("Bands"),
    AutoEQ("AutoEQ"),
    Spatial3D("3D Sims"),
    Reverb("Reverb"),
}

private data class HeadphoneProfile(
    val name: String,
    val type: String,
    val curve: List<Double>,
)

private val AutoEqProfiles = listOf(
    HeadphoneProfile("Harman Over-Ear 2018", "Reference", listOf(2.5, 1.8, 0.5, -0.5, 0.0, 0.4, 1.2, 1.8, 0.8, -0.5)),
    HeadphoneProfile("Sony WH-1000XM5", "Over-Ear", listOf(-3.2, -2.5, -1.2, 0.4, 1.1, 1.8, 2.4, 1.5, 2.1, 1.2)),
    HeadphoneProfile("Apple AirPods Pro 2", "TWS", listOf(1.2, 0.8, 0.0, -0.6, 0.2, 0.8, 1.5, 0.9, 1.2, 0.6)),
    HeadphoneProfile("Sennheiser HD 600", "Open-Back", listOf(4.2, 2.8, 1.2, 0.0, -0.4, -0.2, 0.4, -0.8, 0.6, 1.5)),
    HeadphoneProfile("Audio-Technica ATH-M50x", "Studio", listOf(-1.5, -0.8, 0.6, 1.4, 0.8, -0.5, 0.4, -1.8, -2.2, 0.5)),
    HeadphoneProfile("Moondrop Blessing 3", "IEM", listOf(2.0, 1.4, 0.4, -0.3, 0.2, 0.5, -0.6, -1.0, 0.8, 1.4)),
)

private val FallbackBandPresets: Map<String, List<Double>> = linkedMapOf(
    "Custom" to listOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
    "Flat" to listOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
    "Acoustic" to listOf(3.5, 2.8, 1.6, 0.8, 1.4, 1.8, 2.6, 3.2, 2.4, 1.5),
    "Bass Booster" to listOf(6.8, 5.6, 4.2, 2.1, 0.4, -0.4, 0.0, 0.8, 1.2, 1.0),
)

private data class SpatialNode(
    val id: String,
    val label: String,
    val x: Float, // -1f (Left) .. 1f (Right)
    val y: Float, // -1f (Floor) .. 1f (Ceiling)
    val z: Float, // -1f (Back) .. 1f (Front)
    val level: Float, // 0f .. 1f
    val muted: Boolean = false,
    val solo: Boolean = false,
    val color: Color,
)

private enum class RoomPreset(val label: String) {
    Studio("Studio"),
    LivingRoom("Living room"),
    FrontRow("Front row"),
}

private enum class RoomMaterial(val label: String) {
    Soft("Soft"),
    Wood("Wood"),
    Concrete("Concrete"),
}

private data class ReverbPresetConfig(
    val name: String,
    val mix: Float,
    val roomSize: Float,
    val damping: Float,
    val wet: Float,
    val dry: Float,
    val width: Float,
    val preDelayMs: Float,
)

private val ReverbPresets = listOf(
    ReverbPresetConfig("Room", 24f, 34f, 52f, 28f, 84f, 65f, 12f),
    ReverbPresetConfig("Studio", 18f, 26f, 68f, 22f, 90f, 58f, 8f),
    ReverbPresetConfig("Bathroom", 46f, 30f, 18f, 52f, 68f, 48f, 6f),
    ReverbPresetConfig("Plate", 36f, 56f, 40f, 44f, 76f, 88f, 20f),
    ReverbPresetConfig("Hall", 48f, 78f, 44f, 58f, 66f, 92f, 34f),
    ReverbPresetConfig("Cathedral", 64f, 94f, 28f, 74f, 54f, 100f, 58f),
)

private fun defaultSpatialNodes(preset: RoomPreset): List<SpatialNode> = when (preset) {
    RoomPreset.Studio -> listOf(
        SpatialNode("vocal", "Vocal", 0.0f, 0.15f, 0.65f, 0.90f, color = Color(0xFF8F9EFF)),
        SpatialNode("center", "Center", 0.0f, 0.0f, 0.85f, 0.85f, color = Color(0xFF5EEAD4)),
        SpatialNode("left", "Left", -0.68f, 0.10f, 0.55f, 0.82f, color = Color(0xFF60A5FA)),
        SpatialNode("right", "Right", 0.68f, 0.10f, 0.55f, 0.82f, color = Color(0xFFF472B6)),
        SpatialNode("sub", "Sub", 0.0f, -0.75f, 0.72f, 0.88f, color = Color(0xFFFBBF24)),
        SpatialNode("ambience", "Ambience", 0.0f, 0.62f, -0.45f, 0.64f, color = Color(0xFFA78BFA)),
    )
    RoomPreset.LivingRoom -> listOf(
        SpatialNode("vocal", "Vocal", 0.0f, 0.05f, 0.52f, 0.84f, color = Color(0xFF8F9EFF)),
        SpatialNode("center", "Center", 0.0f, -0.05f, 0.68f, 0.78f, color = Color(0xFF5EEAD4)),
        SpatialNode("left", "Left", -0.82f, 0.05f, 0.32f, 0.78f, color = Color(0xFF60A5FA)),
        SpatialNode("right", "Right", 0.82f, 0.05f, 0.32f, 0.78f, color = Color(0xFFF472B6)),
        SpatialNode("sub", "Sub", -0.35f, -0.82f, 0.48f, 0.90f, color = Color(0xFFFBBF24)),
        SpatialNode("ambience", "Ambience", 0.0f, 0.45f, -0.65f, 0.72f, color = Color(0xFFA78BFA)),
    )
    RoomPreset.FrontRow -> listOf(
        SpatialNode("vocal", "Vocal", 0.0f, 0.28f, 0.90f, 0.96f, color = Color(0xFF8F9EFF)),
        SpatialNode("center", "Center", 0.0f, 0.18f, 0.95f, 0.92f, color = Color(0xFF5EEAD4)),
        SpatialNode("left", "Left", -0.54f, 0.20f, 0.82f, 0.88f, color = Color(0xFF60A5FA)),
        SpatialNode("right", "Right", 0.54f, 0.20f, 0.82f, 0.88f, color = Color(0xFFF472B6)),
        SpatialNode("sub", "Sub", 0.0f, -0.62f, 0.85f, 0.94f, color = Color(0xFFFBBF24)),
        SpatialNode("ambience", "Ambience", 0.0f, 0.72f, -0.25f, 0.76f, color = Color(0xFFA78BFA)),
    )
}

/**
 * Reusable DSP & Audio Lab section embedded inside Settings or standalone Audio Lab screen.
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
    onSpatial3DChange: (Spatial3DState) -> Unit = {},
    onReverbChange: (ReverbState) -> Unit = {},
    onApplyAutoEq: (String, List<Double>) -> Unit = { _, _ -> },
    onToggleEightD: (Boolean) -> Unit = {},
    onEightDRateChange: (Float) -> Unit = {},
    onToggleMono: (Boolean) -> Unit = {},
    onToggleDolbyAtmos: (Boolean) -> Unit = {},
) {
    val eq = state.equalizer
    var activeTab by rememberSaveable { mutableStateOf(AudioLabTab.Bands) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MdSpacing.sm),
    ) {
        // Master Audio Lab header + Equalizer toggle
        ElevatedCard(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MdSpacing.sm, vertical = 14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        FlaticonIcon(
                            icon = SoftifyIcon.Equalizer,
                            contentDescription = "Audio Lab",
                            size = 20.dp,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    Column {
                        Text(
                            text = "Audio Lab",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "RBJ Biquad IIR • Limiter ${((state.computedGainMultiplier * 100).roundToInt() / 100.0)}x",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Switch(
                    checked = eq.enabled,
                    onCheckedChange = onToggleEnabled,
                )
            }
        }

        // Segmented tabs: Graph | Bands | AutoEQ | 3D Sims | Reverb
        AudioLabSegmentedBar(
            selected = activeTab,
            onSelect = { activeTab = it },
        )

        when (activeTab) {
            AudioLabTab.Graph -> GraphTabContent(
                state = state,
                onBandGainChange = onBandGainChange,
                onSelectPreset = onSelectPreset,
            )
            AudioLabTab.Bands -> BandsTabContent(
                state = state,
                onSelectPreset = onSelectPreset,
                onBandGainChange = onBandGainChange,
                onSelectLoudnessProfile = onSelectLoudnessProfile,
            )
            AudioLabTab.AutoEQ -> AutoEqTabContent(
                enabled = eq.enabled,
                activeProfileName = state.activeAutoEqProfile,
                onApplyAutoEq = onApplyAutoEq,
                onBandGainChange = onBandGainChange,
            )
            AudioLabTab.Spatial3D -> Spatial3DSimsTabContent(
                spatialState = state.spatial3D,
                onSpatial3DChange = onSpatial3DChange,
                eightDEnabled = state.eightDEnabled,
                eightDRateHz = state.eightDRateHz,
                monoEnabled = state.monoEnabled,
                dolbyAtmosEnabled = state.dolbyAtmosEnabled,
                onToggleEightD = onToggleEightD,
                onEightDRateChange = onEightDRateChange,
                onToggleMono = onToggleMono,
                onToggleDolbyAtmos = onToggleDolbyAtmos,
            )
            AudioLabTab.Reverb -> ReverbTabContent(
                reverbState = state.reverb,
                onReverbChange = onReverbChange,
            )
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
    onSpatial3DChange: (Spatial3DState) -> Unit = {},
    onReverbChange: (ReverbState) -> Unit = {},
    onApplyAutoEq: (String, List<Double>) -> Unit = { _, _ -> },
    onToggleEightD: (Boolean) -> Unit = {},
    onEightDRateChange: (Float) -> Unit = {},
    onToggleMono: (Boolean) -> Unit = {},
    onToggleDolbyAtmos: (Boolean) -> Unit = {},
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
            onSpatial3DChange = onSpatial3DChange,
            onReverbChange = onReverbChange,
            onApplyAutoEq = onApplyAutoEq,
            onToggleEightD = onToggleEightD,
            onEightDRateChange = onEightDRateChange,
            onToggleMono = onToggleMono,
            onToggleDolbyAtmos = onToggleDolbyAtmos,
        )
        Spacer(modifier = Modifier.height(MdSpacing.lg))
    }
}

@Composable
private fun AudioLabSegmentedBar(
    selected: AudioLabTab,
    onSelect: (AudioLabTab) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AudioLabTab.entries.forEach { tab ->
                val isSelected = tab == selected
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary
                            else Color.Transparent,
                        )
                        .clickable { onSelect(tab) }
                        .padding(vertical = 9.dp, horizontal = 2.dp),
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 11.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun BandsTabContent(
    state: SoftifyUiState,
    onSelectPreset: (String) -> Unit,
    onBandGainChange: (Int, Double) -> Unit,
    onSelectLoudnessProfile: (LoudnessProfile) -> Unit,
) {
    val eq = state.equalizer
    val presetNames = remember(state.presets) {
        val base = listOf("Custom", "Flat", "Acoustic", "Bass Booster")
        val extra = state.presets.map { it.name }.filterNot { it in base }
        base + extra
    }
    var selectedPresetLabel by remember(eq.currentPreset) { mutableStateOf(eq.currentPreset) }
    var lastDraggedBand by remember { mutableIntStateOf(-1) }

    // Presets horizontal pill row
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
    ) {
        presetNames.forEach { name ->
            val isSelected = selectedPresetLabel == name || eq.currentPreset == name
            FilterChip(
                selected = isSelected,
                onClick = {
                    selectedPresetLabel = name
                    val hasRemotePreset = state.presets.any { it.name == name }
                    if (hasRemotePreset) {
                        onSelectPreset(name)
                    } else {
                        val fallback = FallbackBandPresets[name]
                        if (fallback != null) {
                            fallback.forEachIndexed { idx, gain ->
                                onBandGainChange(idx, gain)
                            }
                        } else {
                            onSelectPreset(name)
                        }
                    }
                },
                label = { Text(name) },
                shape = RoundedCornerShape(20.dp),
            )
        }
    }

    // 10-band vertical sliders with colored active fills + drag-to-draw curve support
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "10-Band Equalizer",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Drag across bands to draw curve",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val bandLabels = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
            val primaryColor = MaterialTheme.colorScheme.primary
            val tertiaryColor = MaterialTheme.colorScheme.tertiary
            val trackBg = MaterialTheme.colorScheme.surfaceContainerHighest
            val centerLineColor = MaterialTheme.colorScheme.outlineVariant

            // Top dB labels
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                for (idx in 0 until 10) {
                    val gain = eq.bandGains.getOrElse(idx) { 0.0 }
                    val rounded = (gain * 10.0).roundToInt() / 10.0
                    Text(
                        text = if (rounded > 0) "+${rounded.toInt()}" else "${rounded.toInt()}",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = if (abs(rounded) > 0.2) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Interactive 10-band vertical sliders canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(196.dp)
                    .pointerInput(eq.enabled) {
                        if (!eq.enabled) return@pointerInput
                        detectTapGestures { offset ->
                            val count = 10
                            val bandIdx = ((offset.x / size.width) * count).toInt().coerceIn(0, count - 1)
                            val normalizedY = (offset.y / size.height).coerceIn(0f, 1f)
                            val gain = ((1f - normalizedY) * 24f - 12f).toDouble().coerceIn(-12.0, 12.0)
                            selectedPresetLabel = "Custom"
                            onBandGainChange(bandIdx, (gain * 10.0).roundToInt() / 10.0)
                        }
                    }
                    .pointerInput(eq.enabled) {
                        if (!eq.enabled) return@pointerInput
                        detectDragGestures(
                            onDragStart = { offset ->
                                val bandIdx = ((offset.x / size.width) * 10).toInt().coerceIn(0, 9)
                                val normY = (offset.y / size.height).coerceIn(0f, 1f)
                                val gain = ((1f - normY) * 24f - 12f).toDouble().coerceIn(-12.0, 12.0)
                                lastDraggedBand = bandIdx
                                selectedPresetLabel = "Custom"
                                onBandGainChange(bandIdx, (gain * 10.0).roundToInt() / 10.0)
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val bandIdx = ((change.position.x / size.width) * 10).toInt().coerceIn(0, 9)
                                val normY = (change.position.y / size.height).coerceIn(0f, 1f)
                                val gain = ((1f - normY) * 24f - 12f).toDouble().coerceIn(-12.0, 12.0)
                                val roundedGain = (gain * 10.0).roundToInt() / 10.0
                                if (lastDraggedBand in 0..9 && abs(bandIdx - lastDraggedBand) > 1) {
                                    val start = minOf(lastDraggedBand, bandIdx)
                                    val end = maxOf(lastDraggedBand, bandIdx)
                                    for (i in start..end) {
                                        onBandGainChange(i, roundedGain)
                                    }
                                } else {
                                    onBandGainChange(bandIdx, roundedGain)
                                }
                                lastDraggedBand = bandIdx
                            },
                            onDragEnd = { lastDraggedBand = -1 },
                        )
                    },
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val padV = 12.dp.toPx()
                    val usableH = h - padV * 2f
                    val centerY = padV + usableH / 2f

                    // 0 dB reference line
                    drawLine(
                        color = centerLineColor,
                        start = Offset(0f, centerY),
                        end = Offset(w, centerY),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                    )

                    val colW = w / 10f
                    val barW = 10.dp.toPx().coerceAtMost(colW * 0.42f)

                    for (idx in 0 until 10) {
                        val cx = colW * idx + colW / 2f
                        val gain = eq.bandGains.getOrElse(idx) { 0.0 }.toFloat().coerceIn(-12f, 12f)
                        val norm = (12f - gain) / 24f
                        val thumbY = padV + norm * usableH

                        // Inactive track
                        drawRoundRect(
                            color = trackBg,
                            topLeft = Offset(cx - barW / 2f, padV),
                            size = Size(barW, usableH),
                            cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                        )

                        // Colored active fill from 0dB line to thumb
                        val fillTop = minOf(centerY, thumbY)
                        val fillHeight = abs(thumbY - centerY).coerceAtLeast(2.dp.toPx())
                        val fillBrush = if (gain >= 0f) {
                            Brush.verticalGradient(listOf(tertiaryColor, primaryColor))
                        } else {
                            Brush.verticalGradient(listOf(primaryColor.copy(alpha = 0.85f), Color(0xFF38BDF8)))
                        }
                        drawRoundRect(
                            brush = fillBrush,
                            topLeft = Offset(cx - barW / 2f, fillTop),
                            size = Size(barW, fillHeight),
                            cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                            alpha = if (eq.enabled) 1f else 0.35f,
                        )

                        // Thumb knob
                        drawCircle(
                            color = if (eq.enabled) Color.White else trackBg,
                            radius = 7.dp.toPx(),
                            center = Offset(cx, thumbY),
                        )
                        drawCircle(
                            color = if (eq.enabled) primaryColor else centerLineColor,
                            radius = 7.dp.toPx(),
                            center = Offset(cx, thumbY),
                            style = Stroke(width = 2.dp.toPx()),
                        )
                    }
                }
            }

            // Bottom frequency labels
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                bandLabels.forEach { freq ->
                    Text(
                        text = freq,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    // Loudness Normalization (EBU R128)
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
}

@Composable
private fun GraphTabContent(
    state: SoftifyUiState,
    onBandGainChange: (Int, Double) -> Unit,
    onSelectPreset: (String) -> Unit,
) {
    val eq = state.equalizer
    var activeBandIdx by remember { mutableIntStateOf(-1) }
    val freqs = eq.bandFrequencies.ifEmpty {
        listOf(31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)
    }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Frequency Response Curve",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "20Hz – 20kHz • +12 to -12 dB",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (activeBandIdx in 0..9) {
                    val f = freqs[activeBandIdx]
                    val fLabel = if (f >= 1000.0) "${(f / 1000.0).roundToInt()}kHz" else "${f.roundToInt()}Hz"
                    val g = ((eq.bandGains.getOrElse(activeBandIdx) { 0.0 } * 10.0).roundToInt() / 10.0)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = "$fLabel • ${if (g > 0) "+" else ""}$g dB",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            val primaryColor = MaterialTheme.colorScheme.primary
            val tertiaryColor = MaterialTheme.colorScheme.tertiary
            val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(230.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .pointerInput(eq.enabled) {
                        if (!eq.enabled) return@pointerInput
                        detectDragGestures(
                            onDragStart = { offset ->
                                val idx = nearestLogBand(offset.x / size.width, freqs)
                                activeBandIdx = idx
                                val gain = ((1f - (offset.y / size.height).coerceIn(0f, 1f)) * 24f - 12f).toDouble()
                                onBandGainChange(idx, (gain * 10.0).roundToInt() / 10.0)
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val idx = nearestLogBand(change.position.x / size.width, freqs)
                                activeBandIdx = idx
                                val gain = ((1f - (change.position.y / size.height).coerceIn(0f, 1f)) * 24f - 12f).toDouble()
                                onBandGainChange(idx, (gain * 10.0).roundToInt() / 10.0)
                            },
                            onDragEnd = { activeBandIdx = -1 },
                        )
                    }
                    .pointerInput(eq.enabled) {
                        if (!eq.enabled) return@pointerInput
                        detectTapGestures { offset ->
                            val idx = nearestLogBand(offset.x / size.width, freqs)
                            activeBandIdx = idx
                            val gain = ((1f - (offset.y / size.height).coerceIn(0f, 1f)) * 24f - 12f).toDouble()
                            onBandGainChange(idx, (gain * 10.0).roundToInt() / 10.0)
                        }
                    },
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val padH = 14.dp.toPx()
                    val padV = 16.dp.toPx()
                    val plotW = w - padH * 2f
                    val plotH = h - padV * 2f
                    val minLog = ln(20.0)
                    val maxLog = ln(20000.0)

                    // Horizontal dB grid (+12, +6, 0, -6, -12)
                    listOf(-12f, -6f, 0f, 6f, 12f).forEach { db ->
                        val y = padV + ((12f - db) / 24f) * plotH
                        drawLine(
                            color = if (db == 0f) gridColor.copy(alpha = 1f) else gridColor,
                            start = Offset(padH, y),
                            end = Offset(w - padH, y),
                            strokeWidth = if (db == 0f) 1.5.dp.toPx() else 0.8.dp.toPx(),
                        )
                    }

                    // Vertical log frequency grid
                    listOf(20.0, 50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10000.0, 20000.0).forEach { f ->
                        val normX = ((ln(f) - minLog) / (maxLog - minLog)).toFloat()
                        val x = padH + normX * plotW
                        drawLine(
                            color = gridColor,
                            start = Offset(x, padV),
                            end = Offset(x, h - padV),
                            strokeWidth = 0.8.dp.toPx(),
                        )
                    }

                    val points = freqs.mapIndexed { idx, f ->
                        val normX = ((ln(f.coerceIn(20.0, 20000.0)) - minLog) / (maxLog - minLog)).toFloat()
                        val gain = eq.bandGains.getOrElse(idx) { 0.0 }.toFloat().coerceIn(-12f, 12f)
                        val y = padV + ((12f - gain) / 24f) * plotH
                        Offset(padH + normX * plotW, y)
                    }

                    if (points.size >= 2) {
                        val linePath = Path().apply {
                            moveTo(points.first().x, points.first().y)
                            for (i in 0 until points.size - 1) {
                                val p0 = points[i]
                                val p1 = points[i + 1]
                                val midX = (p0.x + p1.x) / 2f
                                cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                            }
                        }

                        val zeroY = padV + plotH / 2f
                        val fillPath = Path().apply {
                            addPath(linePath)
                            lineTo(points.last().x, zeroY)
                            lineTo(points.first().x, zeroY)
                            close()
                        }

                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    primaryColor.copy(alpha = if (eq.enabled) 0.35f else 0.12f),
                                    tertiaryColor.copy(alpha = 0.05f),
                                ),
                            ),
                        )

                        drawPath(
                            path = linePath,
                            brush = Brush.horizontalGradient(listOf(primaryColor, tertiaryColor)),
                            style = Stroke(
                                width = 3.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                            alpha = if (eq.enabled) 1f else 0.4f,
                        )
                    }

                    points.forEachIndexed { idx, pt ->
                        val isActive = idx == activeBandIdx
                        drawCircle(
                            color = if (isActive) tertiaryColor else primaryColor,
                            radius = if (isActive) 7.dp.toPx() else 4.5.dp.toPx(),
                            center = pt,
                            alpha = if (eq.enabled) 1f else 0.45f,
                        )
                        drawCircle(
                            color = Color.White,
                            radius = if (isActive) 3.dp.toPx() else 2.dp.toPx(),
                            center = pt,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                listOf("20Hz", "100Hz", "500Hz", "1kHz", "5kHz", "20kHz").forEach { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
            ) {
                FilterChip(
                    selected = false,
                    onClick = {
                        for (i in 0 until 10) onBandGainChange(i, 0.0)
                        onSelectPreset("Flat")
                    },
                    label = { Text("Reset Flat") },
                )
            }
        }
    }
}

private fun nearestLogBand(normX: Float, freqs: List<Double>): Int {
    val clamped = normX.coerceIn(0f, 1f)
    val minLog = ln(20.0)
    val maxLog = ln(20000.0)
    val targetLog = minLog + clamped * (maxLog - minLog)
    var bestIdx = 0
    var bestDist = Double.MAX_VALUE
    freqs.forEachIndexed { idx, f ->
        val d = abs(ln(f.coerceIn(20.0, 20000.0)) - targetLog)
        if (d < bestDist) {
            bestDist = d
            bestIdx = idx
        }
    }
    return bestIdx
}

@Composable
private fun AutoEqTabContent(
    enabled: Boolean,
    activeProfileName: String? = null,
    onApplyAutoEq: (String, List<Double>) -> Unit = { _, _ -> },
    onBandGainChange: (Int, Double) -> Unit = { _, _ -> },
) {
    var selectedProfileIdx by rememberSaveable(activeProfileName) {
        val idx = activeProfileName?.let { name ->
            AutoEqProfiles.indexOfFirst { it.name == name }
        } ?: -1
        mutableIntStateOf(if (idx >= 0) idx else 0)
    }
    var bassShelf by rememberSaveable { mutableFloatStateOf(1.5f) }
    var spectralTilt by rememberSaveable { mutableFloatStateOf(0.0f) }
    var trebleAir by rememberSaveable { mutableFloatStateOf(0.5f) }

    val selectedProfile = AutoEqProfiles[selectedProfileIdx.coerceIn(0, AutoEqProfiles.lastIndex)]

    fun applyAutoEq() {
        val computedGains = selectedProfile.curve.mapIndexed { idx, base ->
            val bassWeight = (1.0 - idx / 4.0).coerceAtLeast(0.0)
            val tiltWeight = (idx - 4.5) / 4.5
            val airWeight = ((idx - 6.0) / 3.0).coerceAtLeast(0.0)
            val finalGain = (base + bassShelf * bassWeight + spectralTilt * tiltWeight + trebleAir * airWeight)
                .coerceIn(-12.0, 12.0)
            (finalGain * 10.0).roundToInt() / 10.0
        }
        onApplyAutoEq(selectedProfile.name, computedGains)
        computedGains.forEachIndexed { idx, gain ->
            onBandGainChange(idx, gain)
        }
    }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Headphone Target Profile",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${selectedProfile.name} (${selectedProfile.type})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = enabled) { applyAutoEq() },
                ) {
                    Text(
                        text = "Apply Curve",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (enabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AutoEqProfiles.forEachIndexed { idx, profile ->
                    val isSelected = idx == selectedProfileIdx
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                selectedProfileIdx = idx
                                if (enabled) applyAutoEq()
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = profile.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            ) {
                                Text(
                                    text = profile.type,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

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
                text = "Bass & Tilt Tuning",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            LabParameterSlider(
                label = "Bass Shelf",
                value = bassShelf,
                valueRange = -6f..9f,
                unit = "dB",
                enabled = enabled,
                onValueChange = {
                    bassShelf = it
                    if (enabled) applyAutoEq()
                },
            )
            LabParameterSlider(
                label = "Spectral Tilt",
                value = spectralTilt,
                valueRange = -6f..6f,
                unit = "dB",
                enabled = enabled,
                onValueChange = {
                    spectralTilt = it
                    if (enabled) applyAutoEq()
                },
            )
            LabParameterSlider(
                label = "Treble Air",
                value = trebleAir,
                valueRange = -4f..6f,
                unit = "dB",
                enabled = enabled,
                onValueChange = {
                    trebleAir = it
                    if (enabled) applyAutoEq()
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Spatial3DSimsTabContent(
    spatialState: Spatial3DState,
    onSpatial3DChange: (Spatial3DState) -> Unit,
    eightDEnabled: Boolean,
    eightDRateHz: Float,
    monoEnabled: Boolean,
    dolbyAtmosEnabled: Boolean,
    onToggleEightD: (Boolean) -> Unit,
    onEightDRateChange: (Float) -> Unit,
    onToggleMono: (Boolean) -> Unit,
    onToggleDolbyAtmos: (Boolean) -> Unit,
) {
    val selectedRoomPreset = RoomPreset.entries.firstOrNull {
        it.label.equals(spatialState.roomPreset, ignoreCase = true)
    } ?: RoomPreset.Studio
    val selectedMaterial = RoomMaterial.entries.firstOrNull {
        it.label.equals(spatialState.roomMaterial, ignoreCase = true)
    } ?: RoomMaterial.Wood

    var nodes by remember(selectedRoomPreset) {
        val base = defaultSpatialNodes(selectedRoomPreset)
        val restored = if (spatialState.nodesFlat.size >= base.size * 4) {
            base.mapIndexed { idx, node ->
                val offset = idx * 4
                node.copy(
                    x = spatialState.nodesFlat[offset].coerceIn(-1f, 1f),
                    y = spatialState.nodesFlat[offset + 1].coerceIn(-1f, 1f),
                    z = spatialState.nodesFlat[offset + 2].coerceIn(-1f, 1f),
                    level = spatialState.nodesFlat[offset + 3].coerceIn(0f, 1f),
                )
            }
        } else {
            base
        }
        mutableStateOf(restored)
    }
    var selectedNodeId by rememberSaveable { mutableStateOf("vocal") }

    val selectedNode = nodes.firstOrNull { it.id == selectedNodeId } ?: nodes.first()

    fun emitSpatialState(
        enabled: Boolean = spatialState.enabled,
        preset: RoomPreset = selectedRoomPreset,
        material: RoomMaterial = selectedMaterial,
        updatedNodes: List<SpatialNode> = nodes,
    ) {
        val anySolo = updatedNodes.any { it.solo }
        val flat = updatedNodes.flatMap { node ->
            val effectiveLevel = when {
                node.muted -> 0f
                anySolo && !node.solo -> 0f
                else -> node.level
            }
            listOf(node.x, node.y, node.z, effectiveLevel)
        }
        val wallsCount = when (material) {
            RoomMaterial.Soft -> 0
            RoomMaterial.Wood -> 1
            RoomMaterial.Concrete -> 2
        }
        onSpatial3DChange(
            spatialState.copy(
                enabled = enabled,
                roomPreset = preset.label,
                roomMaterial = material.label,
                walls = wallsCount,
                nodesFlat = flat,
            ),
        )
    }

    fun updateSelectedNode(transform: (SpatialNode) -> SpatialNode) {
        val updated = nodes.map { if (it.id == selectedNode.id) transform(it) else it }
        nodes = updated
        emitSpatialState(updatedNodes = updated)
    }

    // 3D Wireframe Room Canvas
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "3D Acoustic Room",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${selectedRoomPreset.label} • ${selectedMaterial.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Switch(
                    checked = spatialState.enabled,
                    onCheckedChange = { emitSpatialState(enabled = it) },
                )
            }

            val wireColor = when (selectedMaterial) {
                RoomMaterial.Soft -> MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
                RoomMaterial.Wood -> Color(0xFFD99B66).copy(alpha = 0.55f)
                RoomMaterial.Concrete -> Color(0xFF94A3B8).copy(alpha = 0.55f)
            }
            val bgColor = MaterialTheme.colorScheme.surfaceContainerLowest

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(bgColor)
                    .pointerInput(nodes, selectedNodeId) {
                        detectTapGestures { tap ->
                            val w = size.width.toFloat()
                            val h = size.height.toFloat()
                            val hit = nodes.minByOrNull { node ->
                                val pt = project3DNode(node, w, h)
                                val dx = pt.x - tap.x
                                val dy = pt.y - tap.y
                                sqrt(dx * dx + dy * dy)
                            }
                            if (hit != null) {
                                val pt = project3DNode(hit, w, h)
                                val dist = sqrt((pt.x - tap.x).pow(2) + (pt.y - tap.y).pow(2))
                                if (dist < 44f) {
                                    selectedNodeId = hit.id
                                }
                            }
                        }
                    }
                    .pointerInput(selectedNodeId) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            val dx = (dragAmount.x / (size.width * 0.36f))
                            val dz = (-dragAmount.y / (size.height * 0.36f))
                            updateSelectedNode { node ->
                                node.copy(
                                    x = (node.x + dx).coerceIn(-1f, 1f),
                                    z = (node.z + dz).coerceIn(-1f, 1f),
                                )
                            }
                        }
                    },
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val cx = w / 2f
                    val cy = h / 2f

                    // Outer front frame & inner back wall for perspective wireframe
                    val frontL = w * 0.08f
                    val frontR = w * 0.92f
                    val frontT = h * 0.08f
                    val frontB = h * 0.92f

                    val backL = w * 0.25f
                    val backR = w * 0.75f
                    val backT = h * 0.22f
                    val backB = h * 0.76f

                    // Back wall rectangle
                    drawRect(
                        color = wireColor.copy(alpha = 0.28f),
                        topLeft = Offset(backL, backT),
                        size = Size(backR - backL, backB - backT),
                        style = Stroke(width = 1.2.dp.toPx()),
                    )
                    // Front boundary
                    drawRect(
                        color = wireColor.copy(alpha = 0.45f),
                        topLeft = Offset(frontL, frontT),
                        size = Size(frontR - frontL, frontB - frontT),
                        style = Stroke(width = 1.2.dp.toPx()),
                    )
                    // 4 perspective corner edges
                    drawLine(wireColor, Offset(frontL, frontT), Offset(backL, backT), 1.2.dp.toPx())
                    drawLine(wireColor, Offset(frontR, frontT), Offset(backR, backT), 1.2.dp.toPx())
                    drawLine(wireColor, Offset(frontL, frontB), Offset(backL, backB), 1.2.dp.toPx())
                    drawLine(wireColor, Offset(frontR, frontB), Offset(backR, backB), 1.2.dp.toPx())

                    // Floor perspective grid lines
                    for (i in 1..3) {
                        val t = i / 4f
                        val fx = frontL + (frontR - frontL) * t
                        val bx = backL + (backR - backL) * t
                        drawLine(wireColor.copy(alpha = 0.25f), Offset(fx, frontB), Offset(bx, backB), 0.9.dp.toPx())

                        val y = backB + (frontB - backB) * t
                        val xl = backL + (frontL - backL) * t
                        val xr = backR + (frontR - backR) * t
                        drawLine(wireColor.copy(alpha = 0.25f), Offset(xl, y), Offset(xr, y), 0.9.dp.toPx())
                    }

                    // Listener head marker at center
                    drawCircle(
                        color = wireColor.copy(alpha = 0.8f),
                        radius = 9.dp.toPx(),
                        center = Offset(cx, cy + 16.dp.toPx()),
                        style = Stroke(width = 1.6.dp.toPx()),
                    )
                    drawCircle(
                        color = wireColor.copy(alpha = 0.35f),
                        radius = 4.dp.toPx(),
                        center = Offset(cx, cy + 16.dp.toPx()),
                    )

                    val anySolo = nodes.any { it.solo }

                    // Draw spatial nodes
                    nodes.forEach { node ->
                        val pt = project3DNode(node, w, h)
                        val isSelected = node.id == selectedNode.id
                        val isAudible = !node.muted && (!anySolo || node.solo)
                        val alpha = if (isAudible) 1f else 0.3f
                        val radius = (8.dp.toPx() + node.level * 6.dp.toPx())

                        // Floor drop shadow line
                        val floorPt = project3DNode(node.copy(y = -1f), w, h)
                        drawLine(
                            color = node.color.copy(alpha = 0.35f * alpha),
                            start = pt,
                            end = floorPt,
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)),
                        )

                        if (isSelected) {
                            drawCircle(
                                color = node.color.copy(alpha = 0.26f),
                                radius = radius + 7.dp.toPx(),
                                center = pt,
                            )
                        }
                        drawCircle(
                            color = node.color.copy(alpha = alpha),
                            radius = radius,
                            center = pt,
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = alpha),
                            radius = radius,
                            center = pt,
                            style = Stroke(width = if (isSelected) 2.2.dp.toPx() else 1.2.dp.toPx()),
                        )
                    }
                }
            }

            // Spatial node selector chips
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                nodes.forEach { node ->
                    val isSelected = node.id == selectedNode.id
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedNodeId = node.id },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(node.color),
                            )
                        },
                        label = {
                            val suffix = when {
                                node.muted -> " (M)"
                                node.solo -> " (S)"
                                else -> ""
                            }
                            Text("${node.label}$suffix")
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = node.color.copy(alpha = 0.22f),
                        ),
                    )
                }
            }
        }
    }

    // Selected Node Sliders + Mute / Solo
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${selectedNode.label} Position & Mix",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = selectedNode.muted,
                        onClick = { updateSelectedNode { it.copy(muted = !it.muted) } },
                        label = { Text("Mute") },
                    )
                    FilterChip(
                        selected = selectedNode.solo,
                        onClick = { updateSelectedNode { it.copy(solo = !it.solo) } },
                        label = { Text("Solo") },
                    )
                }
            }

            LabParameterSlider(
                label = "Left to right",
                value = selectedNode.x * 100f,
                valueRange = -100f..100f,
                unit = "%",
                enabled = true,
                onValueChange = { v -> updateSelectedNode { it.copy(x = v / 100f) } },
            )
            LabParameterSlider(
                label = "Height",
                value = selectedNode.y * 100f,
                valueRange = -100f..100f,
                unit = "%",
                enabled = true,
                onValueChange = { v -> updateSelectedNode { it.copy(y = v / 100f) } },
            )
            LabParameterSlider(
                label = "Back to front",
                value = selectedNode.z * 100f,
                valueRange = -100f..100f,
                unit = "%",
                enabled = true,
                onValueChange = { v -> updateSelectedNode { it.copy(z = v / 100f) } },
            )
            LabParameterSlider(
                label = "Level",
                value = selectedNode.level * 100f,
                valueRange = 0f..100f,
                unit = "%",
                enabled = true,
                onValueChange = { v -> updateSelectedNode { it.copy(level = v / 100f) } },
            )
        }
    }

    // Room Presets & Material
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
                text = "Room Preset",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                RoomPreset.entries.forEachIndexed { idx, preset ->
                    SegmentedButton(
                        selected = selectedRoomPreset == preset,
                        onClick = {
                            val resetNodes = defaultSpatialNodes(preset)
                            nodes = resetNodes
                            emitSpatialState(preset = preset, updatedNodes = resetNodes)
                        },
                        shape = SegmentedButtonDefaults.itemShape(idx, RoomPreset.entries.size),
                        label = { Text(preset.label, maxLines = 1, softWrap = false, fontSize = 12.sp) },
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Surface Material",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                RoomMaterial.entries.forEachIndexed { idx, material ->
                    SegmentedButton(
                        selected = selectedMaterial == material,
                        onClick = { emitSpatialState(material = material) },
                        shape = SegmentedButtonDefaults.itemShape(idx, RoomMaterial.entries.size),
                        label = { Text(material.label) },
                    )
                }
            }
        }
    }

    // Audio Modes: 8D Audio, Mono Downmix, Dolby Atmos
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
                text = "Audio Modes",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "8D Audio",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "Rotating binaural panner (${((eightDRateHz * 100f).roundToInt() / 100.0)} Hz)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = eightDEnabled,
                    onCheckedChange = onToggleEightD,
                )
            }

            if (eightDEnabled) {
                Slider(
                    value = eightDRateHz.coerceIn(0.05f, 0.5f),
                    onValueChange = onEightDRateChange,
                    valueRange = 0.05f..0.5f,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Mono Downmix",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "Sum stereo channels to mono",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = monoEnabled,
                    onCheckedChange = onToggleMono,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Dolby Atmos",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "Spatial height & surround virtualizer",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = dolbyAtmosEnabled,
                    onCheckedChange = onToggleDolbyAtmos,
                )
            }
        }
    }
}

private fun project3DNode(node: SpatialNode, width: Float, height: Float): Offset {
    // Map z (-1 back .. +1 front) into perspective scale
    val depthScale = 0.56f + ((node.z + 1f) / 2f) * 0.36f
    val px = width * 0.5f + node.x * (width * 0.40f) * depthScale
    val py = height * 0.50f - node.y * (height * 0.30f) * depthScale - node.z * (height * 0.12f)
    return Offset(px, py)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReverbTabContent(
    reverbState: ReverbState,
    onReverbChange: (ReverbState) -> Unit,
) {
    val reverbEnabled = reverbState.enabled
    val selectedPreset = reverbState.presetName
    val mix = reverbState.mix
    val roomSize = reverbState.roomSize
    val damping = reverbState.damping
    val wet = reverbState.wet
    val dry = reverbState.dry
    val width = reverbState.width
    val preDelay = reverbState.preDelayMs

    val infiniteTransition = rememberInfiniteTransition()
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
    )

    // Wave visualizer + toggle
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Algorithmic Reverb",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "$selectedPreset • ${preDelay.roundToInt()} ms pre-delay",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = reverbEnabled,
                    onCheckedChange = { onReverbChange(reverbState.copy(enabled = it)) },
                )
            }

            val primaryColor = MaterialTheme.colorScheme.primary
            val tertiaryColor = MaterialTheme.colorScheme.tertiary

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(132.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val centerY = h / 2f
                    val preDelayFrac = (preDelay / 120f).coerceIn(0f, 0.35f)
                    val decayRate = (1.2f + (100f - roomSize) * 0.04f + damping * 0.02f)
                    val amp = (h * 0.40f) * (mix / 100f).coerceIn(0.15f, 1f)

                    val wavePath = Path()
                    val steps = 120
                    for (i in 0..steps) {
                        val t = i / steps.toFloat()
                        val x = t * w
                        val yOffset = if (t < preDelayFrac || !reverbEnabled) {
                            sin(t * 28f + phase) * 2.dp.toPx()
                        } else {
                            val localT = (t - preDelayFrac) / (1f - preDelayFrac)
                            val env = exp(-localT * decayRate)
                            val carrier = sin(localT * (18f + width * 0.12f) + phase) * 0.7f +
                                sin(localT * 43f - phase * 1.3f) * 0.3f
                            carrier * env * amp
                        }
                        if (i == 0) wavePath.moveTo(x, centerY + yOffset)
                        else wavePath.lineTo(x, centerY + yOffset)
                    }

                    drawLine(
                        color = primaryColor.copy(alpha = 0.2f),
                        start = Offset(0f, centerY),
                        end = Offset(w, centerY),
                        strokeWidth = 1.dp.toPx(),
                    )
                    drawPath(
                        path = wavePath,
                        brush = Brush.horizontalGradient(listOf(primaryColor, tertiaryColor)),
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round),
                        alpha = if (reverbEnabled) 1f else 0.35f,
                    )
                }
            }

            // Presets: Room, Studio, Bathroom, Plate, Hall, Cathedral
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ReverbPresets.forEach { preset ->
                    FilterChip(
                        selected = selectedPreset == preset.name,
                        onClick = {
                            onReverbChange(
                                reverbState.copy(
                                    presetName = preset.name,
                                    mix = preset.mix,
                                    roomSize = preset.roomSize,
                                    damping = preset.damping,
                                    wet = preset.wet,
                                    dry = preset.dry,
                                    width = preset.width,
                                    preDelayMs = preset.preDelayMs,
                                ),
                            )
                        },
                        label = { Text(preset.name) },
                    )
                }
            }
        }
    }

    // 7 Reverb Sliders
    ElevatedCard(
        shape = RoundedCornerShape(20.dp),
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
                text = "Acoustic Parameters",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            LabParameterSlider("Mix", mix, 0f..100f, "%", reverbEnabled) {
                onReverbChange(reverbState.copy(mix = it, presetName = "Custom"))
            }
            LabParameterSlider("Room size", roomSize, 0f..100f, "%", reverbEnabled) {
                onReverbChange(reverbState.copy(roomSize = it, presetName = "Custom"))
            }
            LabParameterSlider("Damping", damping, 0f..100f, "%", reverbEnabled) {
                onReverbChange(reverbState.copy(damping = it, presetName = "Custom"))
            }
            LabParameterSlider("Wet", wet, 0f..100f, "%", reverbEnabled) {
                onReverbChange(reverbState.copy(wet = it, presetName = "Custom"))
            }
            LabParameterSlider("Dry", dry, 0f..100f, "%", reverbEnabled) {
                onReverbChange(reverbState.copy(dry = it, presetName = "Custom"))
            }
            LabParameterSlider("Width", width, 0f..100f, "%", reverbEnabled) {
                onReverbChange(reverbState.copy(width = it, presetName = "Custom"))
            }
            LabParameterSlider("Pre-delay", preDelay, 0f..120f, "ms", reverbEnabled) {
                onReverbChange(reverbState.copy(preDelayMs = it, presetName = "Custom"))
            }
        }
    }
}

@Composable
private fun LabParameterSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    unit: String,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
) {
    val rounded = (value * 10f).roundToInt() / 10f
    val displayValue = if (unit == "dB" && rounded > 0f) "+$rounded $unit"
    else if (unit == "%" || unit == "ms") "${rounded.roundToInt()} $unit"
    else "$rounded $unit"

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MdSpacing.xs),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.28f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
            ),
            modifier = Modifier.weight(0.52f),
        )
        Text(
            text = displayValue,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.20f),
        )
    }
}
