package com.softify.app.ui.screens.audiolab

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.softify.shared.domain.AudioQualityPreset
import com.softify.shared.state.SoftifyAppController
import com.softify.shared.state.SoftifyUiState

@Composable
fun AudioQualityScreen(
    state: SoftifyUiState,
    controller: SoftifyAppController,
    onBack: () -> Unit,
) {
    val options = listOf(
        Triple(AudioQualityPreset.STANDARD, "Standard", "160 kbps AAC/M4A · Data saver"),
        Triple(AudioQualityPreset.HIGH, "High", "320 kbps JioSaavn · Crisp studio audio"),
        Triple(AudioQualityPreset.LOSSLESS, "Lossless / Max", "320 kbps JioSaavn + Local FLAC passthrough"),
    )

    AudioLabPage(
        title = LabTitle("Audio", "Quality", firstSize = 34.sp, secondSize = 44.sp, firstDim = true),
        onBack = onBack,
        subtitle = "Streaming resolution & source preference",
    ) {
        LabCard {
            options.forEachIndexed { idx, (preset, name, desc) ->
                val selected = state.qualityPreset == preset
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) Color.White.copy(alpha = 0.09f) else Color.Transparent)
                        .border(
                            width = 1.dp,
                            color = if (selected) Color.White.copy(alpha = 0.35f) else Color.Transparent,
                            shape = RoundedCornerShape(14.dp),
                        )
                        .clickable { controller.setQualityPreset(preset) }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = name,
                            color = LabColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = desc,
                            color = LabColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    Text(
                        text = if (selected) "Selected" else "",
                        color = LabColors.ActiveDot,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (idx < options.lastIndex) Spacer(Modifier.height(6.dp))
            }
        }
    }
}
