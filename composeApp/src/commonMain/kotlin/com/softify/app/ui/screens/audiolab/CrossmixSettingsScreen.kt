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
import com.softify.shared.audio.CrossmixStyle
import com.softify.shared.state.SoftifyAppController
import com.softify.shared.state.SoftifyUiState

@Composable
fun CrossmixSettingsScreen(
    state: SoftifyUiState,
    controller: SoftifyAppController,
    onBack: () -> Unit,
) {
    AudioLabPage(
        title = LabTitle("Smart", "Transitions", firstSize = 34.sp, secondSize = 40.sp, firstDim = true),
        onBack = onBack,
        subtitle = "Crossmix & beat-aligned track blending",
    ) {
        LabCard(padding = 10.dp) {
            LabToggleRow(
                title = "Auto Crossmix",
                subtitle = if (state.autoCrossfadeEnabled) "Active · ${state.crossmixStyle.name}" else "Gapless off",
                checked = state.autoCrossfadeEnabled,
                onCheckedChange = controller::setAutoCrossfade,
                leadingDot = true,
            )
        }

        Spacer(Modifier.height(14.dp))

        LabCard {
            LabSectionLabel("Transition Curve")
            CrossmixStyle.entries.forEach { style ->
                val selected = state.crossmixStyle == style
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                        .border(
                            width = 1.dp,
                            color = if (selected) Color.White.copy(alpha = 0.3f) else Color.Transparent,
                            shape = RoundedCornerShape(14.dp),
                        )
                        .clickable { controller.setCrossmixStyle(style) }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                ) {
                    Text(
                        text = style.name,
                        color = LabColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (selected) {
                        Text(
                            text = "Active",
                            color = LabColors.ActiveDot,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}
