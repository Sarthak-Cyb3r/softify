package com.softify.feature.audiolab

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.softify.core.design.AudioLabPalette
import com.softify.core.model.AudioLabConfig
import com.softify.core.model.EightDPreset
import com.softify.core.model.ReverbPreset

@Composable
fun AudioLabScreen(
    config: AudioLabConfig,
    monochromeServers: List<String>,
    onConfigChange: (AudioLabConfig) -> Unit,
    onAddServer: (String) -> Unit,
    onRemoveServer: (String) -> Unit,
) {
    var serverInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AudioLabPalette.Canvas)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Text("Audio Lab", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text(
                "Hardware-grade Rust DSP · 10-band EQ, spatial audio, reverb, crossmix & FLAC servers",
                color = AudioLabPalette.PillInactiveFg,
                fontSize = 13.sp,
            )
        }

        // 10-Band Equalizer
        item {
            BentoCard(title = "Equalizer", enabled = config.eqEnabled, onToggle = { onConfigChange(config.copy(eqEnabled = it)) }) {
                val labels = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    labels.forEachIndexed { idx, lbl ->
                        val v = config.eqBandsDb.getOrElse(idx) { 0f }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${lbl}Hz", color = AudioLabPalette.PillInactiveFg, fontSize = 11.sp, modifier = Modifier.padding(end = 8.dp))
                            Slider(
                                value = v,
                                valueRange = -12f..12f,
                                onValueChange = { nv ->
                                    val updated = config.eqBandsDb.toMutableList()
                                    updated[idx] = nv
                                    onConfigChange(config.copy(eqBandsDb = updated))
                                },
                                colors = whiteSliderColors(),
                                modifier = Modifier.weight(1f),
                            )
                            Text("%+.1f".format(v), color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        }

        // 3D Sims / Spatial Widening
        item {
            BentoCard(title = "3D Spatial Widening", enabled = config.widening3dEnabled, onToggle = { onConfigChange(config.copy(widening3dEnabled = it)) }) {
                Text("Mid/side stereo soundstage expansion", color = AudioLabPalette.PillInactiveFg, fontSize = 12.sp)
            }
        }

        // Reverb
        item {
            BentoCard(title = "Reverb", enabled = config.reverbEnabled, onToggle = { onConfigChange(config.copy(reverbEnabled = it)) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (preset in ReverbPreset.entries) {
                        PillButton(
                            label = preset.name.lowercase().replaceFirstChar { it.uppercase() },
                            active = config.reverbPreset == preset,
                            onClick = { onConfigChange(config.copy(reverbPreset = preset, reverbMixPct = preset.mixPct)) },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AudioLabPalette.WellRadius))
                        .background(AudioLabPalette.Well)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Mix", color = Color.White, fontSize = 13.sp)
                            Text("${config.reverbMixPct}%", color = AudioLabPalette.PillInactiveFg, fontSize = 13.sp)
                        }
                        Slider(
                            value = config.reverbMixPct.toFloat(),
                            valueRange = 0f..100f,
                            onValueChange = { onConfigChange(config.copy(reverbMixPct = it.toInt())) },
                            colors = whiteSliderColors(),
                        )
                    }
                }
            }
        }

        // 8D Audio
        item {
            BentoCard(title = "8D Audio", enabled = config.eightDEnabled, onToggle = { onConfigChange(config.copy(eightDEnabled = it)) }) {
                Text("Rotating spatial sound that moves around you", color = AudioLabPalette.PillInactiveFg, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (preset in EightDPreset.entries) {
                        PillButton(
                            label = preset.name.lowercase().replaceFirstChar { it.uppercase() },
                            active = config.eightDPreset == preset,
                            onClick = { onConfigChange(config.copy(eightDPreset = preset)) },
                        )
                    }
                }
            }
        }

        // Audio Crossfade / Crossmix
        item {
            BentoCard(title = "Audio Crossfade / Crossmix", enabled = config.crossfadeMs > 0, onToggle = { onConfigChange(config.copy(crossfadeMs = if (it) 6000 else 0)) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Gapless", 2000 to "2s", 4000 to "4s", 6000 to "6s", 8000 to "8s", 12000 to "12s").forEach { (ms, lbl) ->
                        PillButton(
                            label = lbl,
                            active = config.crossfadeMs == ms,
                            onClick = { onConfigChange(config.copy(crossfadeMs = ms, gapless = true)) },
                        )
                    }
                }
            }
        }

        // Mono & Bit-Perfect
        item {
            BentoCard(title = "Mono Audio", enabled = config.monoEnabled, onToggle = { onConfigChange(config.copy(monoEnabled = it)) }) {
                Text("Combines left and right channels into one signal", color = AudioLabPalette.PillInactiveFg, fontSize = 12.sp)
            }
        }
        item {
            BentoCard(title = "Bit-Perfect Mode", enabled = config.bitPerfect, onToggle = { onConfigChange(config.copy(bitPerfect = it)) }) {
                Text("Bypasses EQ, spatial FX, and limiter for pure output", color = AudioLabPalette.PillInactiveFg, fontSize = 12.sp)
            }
        }

        // FLAC Servers (Monochrome)
        item {
            Surface(
                shape = RoundedCornerShape(AudioLabPalette.CardRadius),
                color = AudioLabPalette.Card,
                border = BorderStroke(AudioLabPalette.BorderWidth, AudioLabPalette.CardBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("FLAC SERVERS (MONOCHROME)", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = serverInput,
                            onValueChange = { serverInput = it },
                            placeholder = { Text("https://monochrome-instance.example") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        PillButton(
                            label = "Add",
                            active = true,
                            onClick = {
                                if (serverInput.startsWith("http")) {
                                    onAddServer(serverInput)
                                    serverInput = ""
                                }
                            },
                        )
                    }
                    monochromeServers.forEach { url ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(url, color = Color.White, fontSize = 12.sp)
                            PillButton(label = "Remove", active = false, onClick = { onRemoveServer(url) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BentoCard(
    title: String,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(AudioLabPalette.CardRadius),
        color = AudioLabPalette.Card,
        border = BorderStroke(AudioLabPalette.BorderWidth, AudioLabPalette.CardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.Black,
                        checkedTrackColor = Color.White,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = AudioLabPalette.Well,
                    ),
                )
            }
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun PillButton(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) AudioLabPalette.PillActiveBg else AudioLabPalette.PillInactiveBg)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            color = if (active) AudioLabPalette.PillActiveFg else AudioLabPalette.PillInactiveFg,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun whiteSliderColors() = SliderDefaults.colors(
    thumbColor = Color.White,
    activeTrackColor = Color.White,
    inactiveTrackColor = AudioLabPalette.Well,
)
