package com.softify.app.ui.screens.equalizer

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.softify.app.ui.screens.audiolab.AudioLabPage
import com.softify.app.ui.screens.audiolab.LabCard
import com.softify.app.ui.screens.audiolab.LabChip
import com.softify.app.ui.screens.audiolab.LabChips
import com.softify.app.ui.screens.audiolab.LabColors
import com.softify.app.ui.screens.audiolab.LabSectionLabel
import com.softify.app.ui.screens.audiolab.LabSegmented
import com.softify.app.ui.screens.audiolab.LabSlider
import com.softify.app.ui.screens.audiolab.LabTextAction
import com.softify.app.ui.screens.audiolab.LabTitle
import com.softify.app.ui.screens.audiolab.LabToggleRow
import com.softify.app.ui.screens.audiolab.animatedDim
import com.softify.shared.audio.audiolab.AudioLabDspMapper
import com.softify.shared.audio.audiolab.AutoEqDatabase
import com.softify.shared.audio.audiolab.EqPresets
import com.softify.shared.audio.audiolab.EqSettings
import com.softify.shared.state.SoftifyAppController
import com.softify.shared.state.SoftifyUiState
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

@Composable
fun EqualizerScreen(
    state: SoftifyUiState,
    controller: SoftifyAppController,
    onBack: () -> Unit,
) {
    val eq = state.audioLab.eq
    val userPresets = state.audioLab.userPresets
    val allPresets = EqPresets.BuiltIn + userPresets
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var selectedNode by rememberSaveable { mutableIntStateOf(0) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var newPresetName by remember { mutableStateOf("") }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save EQ Preset") },
            text = {
                OutlinedTextField(
                    value = newPresetName,
                    onValueChange = { newPresetName = it },
                    label = { Text("Preset name") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        controller.saveAudioLabEqPreset(newPresetName)
                        newPresetName = ""
                        showSaveDialog = false
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") }
            },
        )
    }

    AudioLabPage(
        title = LabTitle("Parametric", "Equalizer", firstSize = 32.sp, secondSize = 42.sp, firstDim = true),
        onBack = onBack,
        subtitle = eqStatusLine(eq, allPresets.associate { it.id to it.name }),
    ) {
        LabCard(padding = 10.dp) {
            LabToggleRow(
                title = "Equalizer",
                subtitle = eqStatusLine(eq, allPresets.associate { it.id to it.name }),
                checked = eq.enabled,
                onCheckedChange = { enabled ->
                    controller.updateAudioLabEq { it.copy(enabled = enabled) }
                },
                leadingDot = true,
            )
        }

        Spacer(Modifier.height(14.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            LabSectionLabel("Presets")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LabTextAction("Save", onClick = { showSaveDialog = true })
                LabTextAction(
                    label = "Reset",
                    onClick = { controller.selectAudioLabEqPreset(EqPresets.BuiltIn.first()) },
                )
            }
        }
        LabChips {
            allPresets.forEach { preset ->
                LabChip(
                    label = preset.name,
                    selected = eq.presetId == preset.id,
                    onClick = { controller.selectAudioLabEqPreset(preset) },
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        LabSegmented(
            options = listOf("Graph", "Bands", "AutoEQ"),
            selectedIndex = tab,
            onSelect = { tab = it },
        )

        Spacer(Modifier.height(14.dp))

        val dimAlpha = animatedDim(eq.enabled)
        Box(modifier = Modifier.fillMaxWidth().alpha(dimAlpha)) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "eqTab",
            ) { currentTab ->
                when (currentTab) {
                    0 -> EqGraphEditor(
                        eq = eq,
                        selectedNode = selectedNode.coerceIn(0, eq.nodes.lastIndex),
                        onSelectNode = { selectedNode = it },
                        onUpdateGain = { idx, gainDb ->
                            controller.updateAudioLabEq { cur ->
                                cur.copy(
                                    enabled = true,
                                    presetId = null,
                                    nodes = cur.nodes.mapIndexed { i, b ->
                                        if (i == idx) b.copy(gain = gainDb.coerceIn(-12.0, 12.0)) else b
                                    },
                                )
                            }
                        },
                    )
                    1 -> EqBandsEditor(
                        eq = eq,
                        onUpdateGain = { idx, gainDb ->
                            controller.updateAudioLabEq { cur ->
                                cur.copy(
                                    enabled = true,
                                    presetId = null,
                                    nodes = cur.nodes.mapIndexed { i, b ->
                                        if (i == idx) b.copy(gain = gainDb.coerceIn(-12.0, 12.0)) else b
                                    },
                                )
                            }
                        },
                    )
                    else -> AutoEqTab(
                        eq = eq,
                        onPickProfile = { profile -> controller.applyAudioLabAutoEq(profile) },
                        onToggleCorrection = { on ->
                            controller.updateAudioLabEq { it.copy(correctionEnabled = on) }
                        },
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        LabCard {
            LabSlider(
                label = "Preamp",
                valueText = "${formatDb(eq.preamp)} dB",
                value = eq.preamp.toFloat(),
                onValueChange = { v ->
                    controller.updateAudioLabEq { it.copy(preamp = (v * 10.0).roundToInt() / 10.0) }
                },
                valueRange = -12f..12f,
                enabled = eq.enabled,
            )
            LabToggleRow(
                title = "Auto Headroom",
                subtitle = "Prevents digital clipping on boosted bands",
                checked = eq.autoPreamp,
                onCheckedChange = { on ->
                    controller.updateAudioLabEq { it.copy(autoPreamp = on) }
                },
            )
        }
    }
}

@Composable
private fun EqGraphEditor(
    eq: EqSettings,
    selectedNode: Int,
    onSelectNode: (Int) -> Unit,
    onUpdateGain: (Int, Double) -> Unit,
) {
    LabCard {
        val node = eq.nodes.getOrNull(selectedNode)
        if (node != null) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            ) {
                Text(
                    text = "${formatHz(node.frequency)} · ${node.filterType.name}",
                    color = LabColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${formatDb(node.gain)} dB",
                    color = LabColors.TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(LabColors.Stage)
                .border(1.dp, LabColors.Hairline, RoundedCornerShape(16.dp)),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(eq.nodes) {
                        detectTapGestures { offset ->
                            val idx = nearestNodeIndex(offset.x, size.width.toFloat(), eq.nodes.size)
                            onSelectNode(idx)
                            val gain = ((0.5f - offset.y / size.height) * 24f).toDouble().coerceIn(-12.0, 12.0)
                            onUpdateGain(idx, (gain * 10.0).roundToInt() / 10.0)
                        }
                    }
                    .pointerInput(selectedNode) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            val idx = nearestNodeIndex(change.position.x, size.width.toFloat(), eq.nodes.size)
                            onSelectNode(idx)
                            val gain = ((0.5f - change.position.y / size.height) * 24f).toDouble().coerceIn(-12.0, 12.0)
                            onUpdateGain(idx, (gain * 10.0).roundToInt() / 10.0)
                        }
                    },
            ) {
                val midY = size.height / 2f
                listOf(-6f, 0f, 6f).forEach { db ->
                    val y = midY - (db / 12f) * (size.height * 0.44f)
                    drawLine(
                        color = if (db == 0f) LabColors.Hairline else LabColors.Hairline.copy(alpha = 0.45f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = if (db == 0f) 2f else 1f,
                    )
                }

                val sampleFreqs = List(64) { i ->
                    20.0 * exp(i / 63.0 * ln(20000.0 / 20.0))
                }
                val corr = eq.correction
                val combinedBands = eq.nodes + if (eq.correctionEnabled && corr != null) corr.filters else emptyList()
                val response = AudioLabDspMapper.sampleResponseDb(combinedBands, sampleFreqs)

                val curvePath = Path()
                val fillPath = Path()
                response.forEachIndexed { idx, db ->
                    val x = (idx / (response.size - 1f)) * size.width
                    val y = (midY - (db.toFloat() / 12f) * (size.height * 0.44f)).coerceIn(8f, size.height - 8f)
                    if (idx == 0) {
                        curvePath.moveTo(x, y)
                        fillPath.moveTo(x, midY)
                        fillPath.lineTo(x, y)
                    } else {
                        curvePath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                }
                fillPath.lineTo(size.width, midY)
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                    ),
                )
                drawPath(
                    path = curvePath,
                    color = Color.White,
                    style = Stroke(width = 4f, cap = StrokeCap.Round),
                )

                eq.nodes.forEachIndexed { idx, band ->
                    val x = ((idx + 0.5f) / eq.nodes.size) * size.width
                    val y = (midY - (band.gain.toFloat() / 12f) * (size.height * 0.44f)).coerceIn(10f, size.height - 10f)
                    val isSel = idx == selectedNode
                    drawCircle(
                        color = if (isSel) Color.White else LabColors.Card,
                        radius = if (isSel) 11f else 8f,
                        center = Offset(x, y),
                    )
                    drawCircle(
                        color = Color.White,
                        radius = if (isSel) 11f else 8f,
                        center = Offset(x, y),
                        style = Stroke(width = 2.5f),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
        ) {
            listOf("31", "125", "500", "2k", "8k", "16k").forEach { hz ->
                Text(
                    text = hz,
                    color = LabColors.TextDim,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun EqBandsEditor(
    eq: EqSettings,
    onUpdateGain: (Int, Double) -> Unit,
) {
    LabCard {
        eq.nodes.forEachIndexed { idx, band ->
            LabSlider(
                label = formatHz(band.frequency),
                valueText = "${formatDb(band.gain)} dB",
                value = band.gain.toFloat(),
                onValueChange = { v ->
                    onUpdateGain(idx, (v * 10.0).roundToInt() / 10.0)
                },
                valueRange = -12f..12f,
            )
        }
    }
}

@Composable
private fun AutoEqTab(
    eq: EqSettings,
    onPickProfile: (com.softify.shared.audio.audiolab.AutoEqCorrection?) -> Unit,
    onToggleCorrection: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val corr = eq.correction
        if (corr != null) {
            LabCard {
                LabToggleRow(
                    title = corr.model,
                    subtitle = "${corr.source} · Preamp ${formatDb(corr.preamp)} dB",
                    checked = eq.correctionEnabled,
                    onCheckedChange = onToggleCorrection,
                    leadingDot = true,
                )
                Spacer(Modifier.height(6.dp))
                LabTextAction(
                    label = "Clear Headphone Profile",
                    onClick = { onPickProfile(null) },
                    color = Color(0xFFFF6B6B),
                )
            }
        }

        LabCard {
            LabSectionLabel("Headphone Targets")
            AutoEqDatabase.Profiles.forEach { profile ->
                val selected = eq.correction?.model == profile.model
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                        .clickable { onPickProfile(profile) }
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = profile.model,
                            color = LabColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${profile.source} · ${profile.rig ?: profile.form.name}",
                            color = LabColors.TextSecondary,
                            fontSize = 11.sp,
                        )
                    }
                    Text(
                        text = if (selected) "Active" else "Apply",
                        color = if (selected) LabColors.ActiveDot else LabColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

private fun nearestNodeIndex(x: Float, width: Float, count: Int): Int {
    if (count <= 1 || width <= 0f) return 0
    var bestIdx = 0
    var bestDist = Float.MAX_VALUE
    for (i in 0 until count) {
        val nx = ((i + 0.5f) / count) * width
        val d = abs(nx - x)
        if (d < bestDist) {
            bestDist = d
            bestIdx = i
        }
    }
    return bestIdx
}

private fun formatHz(freq: Double): String =
    if (freq >= 1000.0) "${(freq / 100.0).roundToInt() / 10.0}k Hz" else "${freq.roundToInt()} Hz"

private fun formatDb(db: Double): String {
    val rounded = (db * 10.0).roundToInt() / 10.0
    return if (rounded > 0.0) "+$rounded" else "$rounded"
}

private fun eqStatusLine(eq: EqSettings, presetNames: Map<String, String>): String {
    if (!eq.enabled) return "Off"
    val base = eq.presetId?.let { presetNames[it] } ?: "Custom"
    val corr = eq.correction
    return if (eq.correctionEnabled && corr != null) "$base · AutoEQ: ${corr.model}" else base
}
