package com.softify.app.ui.screens.audiolab

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.softify.shared.audio.audiolab.FxPresets
import com.softify.shared.audio.audiolab.MaxSpeed
import com.softify.shared.audio.audiolab.MinSpeed
import com.softify.shared.audio.audiolab.ReverbPresets
import com.softify.shared.audio.audiolab.SpatialMode
import com.softify.shared.state.SoftifyAppController
import com.softify.shared.state.SoftifyUiState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun AudioFxScreen(
    state: SoftifyUiState,
    controller: SoftifyAppController,
    onOpenStage: () -> Unit,
    onBack: () -> Unit,
) {
    val lab = state.audioLab
    val active = lab.activeEffectNames()

    AudioLabPage(
        title = LabTitle("Audio", "FX", firstSize = 36.sp, secondSize = 68.sp, firstDim = true),
        onBack = onBack,
        subtitle = if (active.isEmpty()) "All effects bypassed" else "${active.size} active · ${active.joinToString(" · ")}",
        art = { _ ->
            Canvas(modifier = Modifier.fillMaxSize()) {
                val activeCount = active.size.coerceIn(0, 4)
                val w = size.width * 0.44f
                val h = size.height * 0.65f
                val cx = size.width * 0.52f
                val cy = size.height * 0.52f
                for (i in 0..2) {
                    val offset = (i - 1) * 14f
                    val col = if (i < activeCount) Color.White else LabColors.Sketch.copy(alpha = 0.45f)
                    drawRoundRect(
                        color = col.copy(alpha = if (i == 2) 0.9f else 0.3f),
                        topLeft = Offset(cx - w / 2f + offset, cy - h / 2f - offset * 0.4f),
                        size = androidx.compose.ui.geometry.Size(w, h),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(14f, 14f),
                        style = Stroke(2.5f),
                    )
                }
            }
        },
    ) {
        LabSectionLabel("Scene Presets")
        LabChips {
            FxPresets.All.forEach { preset ->
                LabChip(
                    label = preset.name,
                    selected = false,
                    onClick = { controller.applyAudioLabFxPreset(preset) },
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        // 3D Stage Card
        LabCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onOpenStage)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "3D Sims & Spatial Stage",
                        color = LabColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (lab.stage.enabled) {
                            "${lab.stage.walls.label} walls · ${lab.stage.objects.size} sources"
                        } else {
                            "Place instruments & speakers in a virtual room →"
                        },
                        color = LabColors.TextSecondary,
                        fontSize = 12.sp,
                    )
                }
                Text(
                    text = if (lab.stage.enabled) "ON →" else "Open →",
                    color = if (lab.stage.enabled) LabColors.ActiveDot else LabColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // Reverb Card
        LabCard {
            val rev = lab.reverb
            LabToggleRow(
                title = "Reverb",
                subtitle = if (rev.enabled) {
                    "${ReverbPresets.All.firstOrNull { it.id == rev.presetId }?.name ?: "Custom"} · Mix ${pct(rev.mix)}"
                } else {
                    "Off"
                },
                checked = rev.enabled,
                onCheckedChange = { on -> controller.updateAudioLabReverb { it.copy(enabled = on) } },
                leadingDot = true,
            )
            AnimatedVisibility(visible = rev.enabled) {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    LabChips {
                        ReverbPresets.All.forEach { preset ->
                            LabChip(
                                label = preset.name,
                                selected = rev.presetId == preset.id,
                                onClick = {
                                    controller.updateAudioLabReverb { it.withPreset(preset).copy(enabled = true) }
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    LabSlider("Mix", pct(rev.mix), rev.mix, { v ->
                        controller.updateAudioLabReverb { it.copy(mix = v, presetId = null) }
                    })
                    LabSlider("Room Size", pct(rev.roomSize), rev.roomSize, { v ->
                        controller.updateAudioLabReverb { it.copy(roomSize = v, presetId = null) }
                    })
                    LabSlider("Damping", pct(rev.damping), rev.damping, { v ->
                        controller.updateAudioLabReverb { it.copy(damping = v, presetId = null) }
                    })
                    LabSlider("Wet", pct(rev.wet), rev.wet, { v ->
                        controller.updateAudioLabReverb { it.copy(wet = v, presetId = null) }
                    })
                    LabSlider("Dry", pct(rev.dry), rev.dry, { v ->
                        controller.updateAudioLabReverb { it.copy(dry = v, presetId = null) }
                    })
                    LabSlider("Width", pct(rev.width), rev.width, { v ->
                        controller.updateAudioLabReverb { it.copy(width = v, presetId = null) }
                    })
                    LabSlider(
                        label = "Pre-Delay",
                        valueText = "${rev.preDelayMs.roundToInt()} ms",
                        value = rev.preDelayMs,
                        onValueChange = { v ->
                            controller.updateAudioLabReverb { it.copy(preDelayMs = v, presetId = null) }
                        },
                        valueRange = 0f..120f,
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // 8D Audio Card
        LabCard {
            val ed = lab.eightD
            val monoOn = lab.spatial.mono
            LabToggleRow(
                title = "8D Audio",
                subtitle = when {
                    monoOn -> "Disabled while Mono Audio is enabled"
                    ed.enabled -> "Orbiting ${(ed.rotationSpeedHz * 100).roundToInt() / 100.0} Hz"
                    else -> "Off"
                },
                checked = ed.enabled && !monoOn,
                onCheckedChange = { on -> controller.updateAudioLabEightD { it.copy(enabled = on) } },
                leadingDot = true,
            )
            AnimatedVisibility(visible = ed.enabled && !monoOn) {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    OrbitVisualizer(speedHz = ed.rotationSpeedHz)
                    Spacer(Modifier.height(8.dp))
                    LabSlider(
                        label = "Rotation Speed",
                        valueText = "${(ed.rotationSpeedHz * 100).roundToInt() / 100.0} Hz",
                        value = ed.rotationSpeedHz,
                        onValueChange = { v -> controller.updateAudioLabEightD { it.copy(rotationSpeedHz = v) } },
                        valueRange = 0.05f..1.2f,
                    )
                    LabSlider(
                        label = "Pan Depth",
                        valueText = pct(ed.depth),
                        value = ed.depth,
                        onValueChange = { v -> controller.updateAudioLabEightD { it.copy(depth = v) } },
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Loudness Card
        LabCard {
            val loud = lab.loudness
            LabToggleRow(
                title = "Loudness Enhancer",
                subtitle = if (loud.enabled) "+${(loud.boostDb * 10).roundToInt() / 10.0} dB boost" else "Off",
                checked = loud.enabled,
                onCheckedChange = { on -> controller.updateAudioLabLoudness { it.copy(enabled = on) } },
                leadingDot = true,
            )
            AnimatedVisibility(visible = loud.enabled) {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    LabSlider(
                        label = "Boost",
                        valueText = "+${(loud.boostDb * 10).roundToInt() / 10.0} dB",
                        value = loud.boostDb,
                        onValueChange = { v -> controller.updateAudioLabLoudness { it.copy(boostDb = v) } },
                        valueRange = 0f..12f,
                    )
                    LabSlider(
                        label = "Compression",
                        valueText = pct(loud.compression),
                        value = loud.compression,
                        onValueChange = { v -> controller.updateAudioLabLoudness { it.copy(compression = v) } },
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Spatial Crossfeed Card
        LabCard {
            val sp = lab.spatial
            LabToggleRow(
                title = "Spatial Crossfeed",
                subtitle = if (sp.enabled) "${sp.mode.name} · ${sp.speakerAngle.roundToInt()}°" else "Off",
                checked = sp.enabled,
                onCheckedChange = { on -> controller.updateAudioLabSpatial { it.copy(enabled = on) } },
                leadingDot = true,
            )
            AnimatedVisibility(visible = sp.enabled) {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    LabSegmented(
                        options = listOf("Crossfeed", "Stereo Expand"),
                        selectedIndex = sp.mode.ordinal,
                        onSelect = { idx ->
                            controller.updateAudioLabSpatial { it.copy(mode = SpatialMode.entries[idx]) }
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    LabSlider(
                        label = "Speaker Angle",
                        valueText = "${sp.speakerAngle.roundToInt()}°",
                        value = sp.speakerAngle,
                        onValueChange = { v -> controller.updateAudioLabSpatial { it.copy(speakerAngle = v) } },
                        valueRange = 10f..60f,
                    )
                    LabSlider(
                        label = "Amount",
                        valueText = pct(sp.amount),
                        value = sp.amount,
                        onValueChange = { v -> controller.updateAudioLabSpatial { it.copy(amount = v) } },
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Mono & Dolby Atmos Cards
        LabCard {
            LabToggleRow(
                title = "Mono Audio",
                subtitle = "Sum left & right channels evenly (disables 8D Audio)",
                checked = lab.spatial.mono,
                onCheckedChange = { on -> controller.updateAudioLabSpatial { it.copy(mono = on) } },
                leadingDot = true,
            )
            LabToggleRow(
                title = "Dolby Atmos Binaural",
                subtitle = "Spatialized surround stage over headphones",
                checked = lab.spatial.surround,
                onCheckedChange = { on -> controller.updateAudioLabSpatial { it.copy(surround = on) } },
                leadingDot = true,
            )
        }

        Spacer(Modifier.height(14.dp))

        // Playback Speed & Pitch Card
        LabCard {
            val pb = lab.playback
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Speed & Pitch",
                    color = LabColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                LabTextAction("Reset 1.0x", onClick = {
                    controller.updateAudioLabPlayback { it.copy(speed = 1f, pitchSemitones = 0f) }
                })
            }
            Spacer(Modifier.height(8.dp))
            LabSlider(
                label = "Speed",
                valueText = "${(pb.speed * 100).roundToInt() / 100.0}x",
                value = pb.speed,
                onValueChange = { v ->
                    controller.updateAudioLabPlayback { it.copy(speed = (v * 20).roundToInt() / 20f) }
                },
                valueRange = MinSpeed.coerceAtLeast(0.25f)..MaxSpeed.coerceAtMost(2.5f),
            )
            LabToggleRow(
                title = "Preserve Pitch",
                subtitle = "Keep key steady when changing tempo",
                checked = pb.preservePitch,
                onCheckedChange = { on -> controller.updateAudioLabPlayback { it.copy(preservePitch = on) } },
            )
        }

        Spacer(Modifier.height(14.dp))

        // Volume Curve Card
        LabCard {
            val vol = lab.volume
            LabToggleRow(
                title = "Volume Curve & Limiter",
                subtitle = if (vol.enabled) "Max output ${pct(vol.limit)}" else "Linear",
                checked = vol.enabled,
                onCheckedChange = { on -> controller.updateAudioLabVolume { it.copy(enabled = on) } },
                leadingDot = true,
            )
            AnimatedVisibility(visible = vol.enabled) {
                LabSlider(
                    label = "Output Ceiling",
                    valueText = pct(vol.limit),
                    value = vol.limit,
                    onValueChange = { v -> controller.updateAudioLabVolume { it.copy(limit = v) } },
                    valueRange = 0.25f..1f,
                )
            }
        }
    }
}

@Composable
private fun OrbitVisualizer(speedHz: Float) {
    val inf = rememberInfiniteTransition(label = "orbit8d")
    val phase by inf.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = (1000f / speedHz.coerceAtLeast(0.08f)).roundToInt().coerceIn(800, 10000), easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orbitAngle",
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(84.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(LabColors.Stage)
            .border(1.dp, LabColors.Hairline, RoundedCornerShape(14.dp)),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val rx = size.width * 0.34f
            val ry = size.height * 0.3f
            drawCircle(LabColors.Hairline, radius = 16f, center = Offset(cx, cy), style = Stroke(2f))
            drawCircle(Color.White.copy(alpha = 0.2f), radius = 4f, center = Offset(cx, cy))
            val ox = cx + cos(phase) * rx
            val oy = cy + sin(phase) * ry
            drawLine(Color.White.copy(alpha = 0.25f), Offset(cx, cy), Offset(ox, oy), strokeWidth = 2f)
            drawCircle(Color.White, radius = 8f, center = Offset(ox, oy))
        }
    }
}
