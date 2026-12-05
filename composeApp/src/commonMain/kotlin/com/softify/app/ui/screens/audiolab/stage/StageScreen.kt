package com.softify.app.ui.screens.audiolab.stage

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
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
import com.softify.app.ui.screens.audiolab.pct
import com.softify.shared.audio.audiolab.StageObject
import com.softify.shared.audio.audiolab.StagePresets
import com.softify.shared.audio.audiolab.StageSource
import com.softify.shared.audio.audiolab.StageSpeakers
import com.softify.shared.audio.audiolab.StageWalls
import com.softify.shared.state.SoftifyAppController
import com.softify.shared.state.SoftifyUiState
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
fun StageScreen(
    state: SoftifyUiState,
    controller: SoftifyAppController,
    onBack: () -> Unit,
) {
    val stage = state.audioLab.stage
    var selectedId by rememberSaveable { mutableStateOf(stage.objects.firstOrNull()?.id) }
    val selectedObj = stage.objects.firstOrNull { it.id == selectedId } ?: stage.objects.firstOrNull()

    AudioLabPage(
        title = LabTitle("3D", "Stage", firstSize = 36.sp, secondSize = 68.sp, firstDim = true),
        onBack = onBack,
        subtitle = "Drag sound sources around the listener",
    ) {
        LabCard(padding = 10.dp) {
            LabToggleRow(
                title = "3D Spatial Stage",
                subtitle = if (stage.enabled) "${stage.walls.label} · Room ${pct(stage.roomSize)}" else "Off",
                checked = stage.enabled,
                onCheckedChange = { on -> controller.updateAudioLabStage { it.copy(enabled = on) } },
                leadingDot = true,
            )
        }

        Spacer(Modifier.height(14.dp))

        // Interactive 2D Room Map
        LabCard {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            ) {
                Text(
                    text = "Virtual Room",
                    color = LabColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                LabTextAction(
                    label = "+ Add Source",
                    onClick = {
                        val nextId = (stage.objects.maxOfOrNull { it.id } ?: 0) + 1
                        val source = StageSource.entries[nextId % StageSource.entries.size]
                        val added = StageObject(nextId, source, 0.3f, 0.45f, 0.3f)
                        controller.updateAudioLabStage { cur ->
                            cur.copy(enabled = true, objects = cur.objects + added, presetId = null)
                        }
                        selectedId = nextId
                    },
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(LabColors.Stage)
                    .border(1.dp, LabColors.Hairline, RoundedCornerShape(18.dp)),
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(stage.objects) {
                            detectTapGestures { offset ->
                                val w = size.width.toFloat()
                                val h = size.height.toFloat()
                                val picked = stage.objects.minByOrNull { o ->
                                    val ox = (o.x + 1f) * 0.5f * w
                                    val oz = (1f - (o.z + 1f) * 0.5f) * h
                                    hypot(ox - offset.x, oz - offset.y)
                                }
                                if (picked != null) selectedId = picked.id
                            }
                        }
                        .pointerInput(selectedId, stage.objects) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                val nx = ((change.position.x / w) * 2f - 1f).coerceIn(-0.95f, 0.95f)
                                val nz = (1f - (change.position.y / h) * 2f).coerceIn(-0.95f, 0.95f)
                                val target = selectedId ?: return@detectDragGestures
                                controller.updateAudioLabStage { cur ->
                                    cur.copy(
                                        enabled = true,
                                        presetId = null,
                                        objects = cur.objects.map { o ->
                                            if (o.id == target) o.copy(x = nx, z = nz) else o
                                        },
                                    )
                                }
                            }
                        },
                ) {
                    // Grid & rings
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    drawCircle(LabColors.Hairline.copy(alpha = 0.5f), radius = size.minDimension * 0.22f, center = Offset(cx, cy), style = Stroke(1.5f))
                    drawCircle(LabColors.Hairline.copy(alpha = 0.35f), radius = size.minDimension * 0.42f, center = Offset(cx, cy), style = Stroke(1.5f))

                    // Listener
                    val lx = (stage.listener.x + 1f) * 0.5f * size.width
                    val lz = (1f - (stage.listener.z + 1f) * 0.5f) * size.height
                    drawCircle(Color.White.copy(alpha = 0.2f), radius = 18f, center = Offset(lx, lz))
                    drawCircle(Color.White, radius = 7f, center = Offset(lx, lz))

                    // Sources
                    stage.objects.forEach { obj ->
                        val ox = (obj.x + 1f) * 0.5f * size.width
                        val oz = (1f - (obj.z + 1f) * 0.5f) * size.height
                        val isSel = obj.id == selectedObj?.id
                        val color = when {
                            obj.muted -> LabColors.TextDim
                            isSel -> Color(0xFF34C759)
                            else -> Color.White
                        }
                        drawLine(color.copy(alpha = 0.25f), Offset(lx, lz), Offset(ox, oz), strokeWidth = 2f)
                        drawCircle(LabColors.Card, radius = if (isSel) 16f else 12f, center = Offset(ox, oz))
                        drawCircle(color, radius = if (isSel) 16f else 12f, center = Offset(ox, oz), style = Stroke(3f))
                    }
                }
            }
        }

        if (selectedObj != null) {
            Spacer(Modifier.height(14.dp))
            LabCard {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "${selectedObj.source.label} Source #${selectedObj.id}",
                        color = LabColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LabTextAction(
                            label = if (selectedObj.muted) "Unmute" else "Mute",
                            onClick = {
                                controller.updateAudioLabStage { cur ->
                                    cur.copy(objects = cur.objects.map { o ->
                                        if (o.id == selectedObj.id) o.copy(muted = !o.muted) else o
                                    })
                                }
                            },
                        )
                        if (stage.objects.size > 1) {
                            LabTextAction(
                                label = "Remove",
                                color = Color(0xFFFF6B6B),
                                onClick = {
                                    controller.updateAudioLabStage { cur ->
                                        val remaining = cur.objects.filterNot { it.id == selectedObj.id }
                                        cur.copy(objects = remaining)
                                    }
                                    selectedId = stage.objects.firstOrNull { it.id != selectedObj.id }?.id
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                LabSlider(
                    label = "Level",
                    valueText = "${(selectedObj.levelDb * 10).roundToInt() / 10.0} dB",
                    value = selectedObj.levelDb,
                    onValueChange = { db ->
                        controller.updateAudioLabStage { cur ->
                            cur.copy(objects = cur.objects.map { o ->
                                if (o.id == selectedObj.id) o.copy(levelDb = db) else o
                            })
                        }
                    },
                    valueRange = -12f..6f,
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        LabSectionLabel("Room Presets")
        LabChips {
            StagePresets.All.forEach { preset ->
                LabChip(
                    label = preset.name,
                    selected = stage.presetId == preset.id,
                    onClick = {
                        controller.updateAudioLabStage { cur ->
                            cur.copy(
                                enabled = true,
                                presetId = preset.id,
                                roomSize = preset.roomSize,
                                walls = preset.walls,
                                roomAmount = preset.roomAmount,
                                listener = preset.listener,
                                objects = preset.objects,
                            )
                        }
                        selectedId = preset.objects.firstOrNull()?.id
                    },
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        LabCard {
            LabSlider(
                label = "Room Size",
                valueText = pct(stage.roomSize),
                value = stage.roomSize,
                onValueChange = { v -> controller.updateAudioLabStage { it.copy(roomSize = v, presetId = null) } },
            )
            LabSectionLabel("Walls")
            LabSegmented(
                options = StageWalls.entries.map { it.label },
                selectedIndex = stage.walls.ordinal,
                onSelect = { idx -> controller.updateAudioLabStage { it.copy(walls = StageWalls.entries[idx], presetId = null) } },
            )
            Spacer(Modifier.height(12.dp))
            LabSectionLabel("On Speakers")
            LabSegmented(
                options = StageSpeakers.entries.map { it.label },
                selectedIndex = stage.onSpeakers.ordinal,
                onSelect = { idx -> controller.updateAudioLabStage { it.copy(onSpeakers = StageSpeakers.entries[idx]) } },
            )
        }
    }
}
