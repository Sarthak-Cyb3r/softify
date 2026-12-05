package com.softify.app.ui.screens.audiolab

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.softify.shared.audio.CrossmixLength
import com.softify.shared.audio.CrossmixMode
import com.softify.shared.audio.CrossmixStyle
import com.softify.shared.audio.CrossmixTempoMatch
import com.softify.shared.state.SoftifyAppController
import com.softify.shared.state.SoftifyUiState
import kotlin.math.roundToInt
import kotlin.math.sin

private const val AutoCrossfadeDurationSeconds = 5f
private const val ManualMinSeconds = 1f
private const val ManualMaxSeconds = 20f
private val HeadingColor = Color.White.copy(alpha = 0.82f)

@Composable
fun CrossmixSettingsScreen(
    state: SoftifyUiState,
    controller: SoftifyAppController,
    onBack: () -> Unit,
) {
    val selectedMode = state.crossmixMode
    val manualSeconds = state.crossfadeDurationSec.coerceIn(ManualMinSeconds, ManualMaxSeconds)

    AudioLabPage(
        title = LabTitle("Smart", "Transitions", firstSize = 34.sp, secondSize = 40.sp, firstDim = true),
        onBack = onBack,
        subtitle = "MochyMusic Crossmix & beat-aligned transitions",
    ) {
        TransitionHeading("Between tracks")
        LabCard(padding = 10.dp) {
            LabToggleRow(
                title = "Off",
                subtitle = "Play each song to its end without blending",
                checked = selectedMode == CrossmixMode.OFF,
                onCheckedChange = { off ->
                    controller.setCrossmixMode(if (off) CrossmixMode.OFF else CrossmixMode.CROSSMIX)
                },
                leadingDot = true,
            )
        }
        Spacer(Modifier.height(12.dp))

        // Auto Crossfade
        TransitionModeCard(
            title = "Auto Crossfade",
            selected = selectedMode == CrossmixMode.AUTO_CROSSFADE,
            onSelect = { controller.setCrossmixMode(CrossmixMode.AUTO_CROSSFADE) },
            picture = { TransitionPicture(overlap = 0.30f, active = selectedMode == CrossmixMode.AUTO_CROSSFADE, style = 0) },
        ) {
            CardNote("Smoothly blends songs over ${AutoCrossfadeDurationSeconds.toInt()} seconds.")
        }
        Spacer(Modifier.height(10.dp))

        // Manual Crossfade
        TransitionModeCard(
            title = "Manual Crossfade",
            selected = selectedMode == CrossmixMode.MANUAL_CROSSFADE,
            onSelect = { controller.setCrossmixMode(CrossmixMode.MANUAL_CROSSFADE) },
            picture = {
                TransitionPicture(
                    overlap = 0.08f + 0.42f * (manualSeconds - ManualMinSeconds) / (ManualMaxSeconds - ManualMinSeconds),
                    active = selectedMode == CrossmixMode.MANUAL_CROSSFADE,
                    style = 1,
                )
            },
        ) {
            CardNote("Set the exact overlap duration from 1 to 20 seconds.")
            Spacer(Modifier.height(8.dp))
            LabSlider(
                label = "Crossfade Length",
                valueText = "${manualSeconds.roundToInt()}s",
                value = manualSeconds,
                onValueChange = { controller.setCrossfadeDurationSec(it.roundToInt().toFloat()) },
                valueRange = ManualMinSeconds..ManualMaxSeconds,
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                Text("${ManualMinSeconds.toInt()}s", fontSize = 11.sp, color = LabColors.TextSecondary, modifier = Modifier.weight(1f))
                Text("${ManualMaxSeconds.toInt()}s", fontSize = 11.sp, color = LabColors.TextSecondary)
            }
        }
        Spacer(Modifier.height(10.dp))

        // Crossmix
        TransitionModeCard(
            title = "Crossmix",
            selected = selectedMode == CrossmixMode.CROSSMIX,
            onSelect = { controller.setCrossmixMode(CrossmixMode.CROSSMIX) },
            picture = { TransitionPicture(overlap = 0.42f, active = selectedMode == CrossmixMode.CROSSMIX, style = 2) },
        ) {
            CardNote("Smart phrase, energy & tempo-aware DJ transitions.")
            Spacer(Modifier.height(14.dp))

            ControlHeading("Transition Style", "Choose how tracks blend into each other")
            Spacer(Modifier.height(8.dp))
            LabChips {
                CrossmixStyle.entries.forEach { style ->
                    LabChip(
                        label = style.displayName,
                        selected = state.crossmixStyle == style,
                        onClick = { controller.setCrossmixStyle(style) },
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            ControlHeading("Mix Length", "How many bars the transition spans")
            Spacer(Modifier.height(8.dp))
            LabSegmented(
                options = CrossmixLength.entries.map { it.label },
                selectedIndex = state.crossmixLength.ordinal,
                onSelect = { controller.setCrossmixLength(CrossmixLength.entries[it]) },
            )

            Spacer(Modifier.height(14.dp))
            ControlHeading("Tempo Match", "Nudge BPM so beats line up")
            Spacer(Modifier.height(8.dp))
            LabSegmented(
                options = CrossmixTempoMatch.entries.map { it.label },
                selectedIndex = state.crossmixTempoMatch.ordinal,
                onSelect = { controller.setCrossmixTempoMatch(CrossmixTempoMatch.entries[it]) },
            )

            Spacer(Modifier.height(10.dp))
            LabToggleRow(
                title = "Always Mix",
                subtitle = "Blend even when genres or tempos differ",
                checked = state.crossmixAlwaysMix,
                onCheckedChange = controller::setCrossmixAlwaysMix,
            )
            LabToggleRow(
                title = "Allow Stunts",
                subtitle = "Include Bass Swap, Echo Out & Tape Stop",
                checked = state.crossmixStunts,
                onCheckedChange = controller::setCrossmixStunts,
            )
        }

        Spacer(Modifier.height(12.dp))
        AnimatedVisibility(visible = selectedMode != CrossmixMode.OFF) {
            LabCard(padding = 10.dp) {
                LabToggleRow(
                    title = "Skip on Gapless Albums",
                    subtitle = "Keep continuous live or concept albums intact",
                    checked = state.crossmixGapless,
                    onCheckedChange = controller::setCrossmixGapless,
                )
            }
        }
    }
}

@Composable
private fun TransitionHeading(text: String) {
    Text(
        text = text,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        color = HeadingColor,
        modifier = Modifier.padding(start = 4.dp, bottom = 10.dp),
    )
}

@Composable
private fun TransitionModeCard(
    title: String,
    selected: Boolean,
    onSelect: () -> Unit,
    picture: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(LabColors.Card)
            .border(
                width = 1.dp,
                color = if (selected) Color.White.copy(alpha = 0.55f) else LabColors.Hairline,
                shape = RoundedCornerShape(22.dp),
            )
            .clickable(onClick = onSelect)
            .padding(14.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .height(34.dp)
                        .fillMaxWidth(0.32f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(LabColors.Stage)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                ) {
                    picture()
                }
                Text(
                    text = title,
                    color = LabColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
            Text(
                text = if (selected) "Active" else "Select",
                color = if (selected) LabColors.ActiveDot else LabColors.TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        AnimatedVisibility(visible = selected) {
            Column(modifier = Modifier.padding(top = 10.dp), content = content)
        }
    }
}

@Composable
private fun TransitionPicture(overlap: Float, active: Boolean, style: Int) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val p1 = Path()
        val p2 = Path()
        val steps = 18
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val x = t * size.width
            val wave = if (style == 2) 0.08f * sin(t * 9f) else 0f
            val y1 = size.height * (0.2f + 0.65f * t + wave)
            val y2 = size.height * (0.85f - 0.65f * ((t - overlap).coerceAtLeast(0f) / (1f - overlap).coerceAtLeast(0.1f)) - wave)
            if (i == 0) {
                p1.moveTo(x, y1)
                p2.moveTo(x, y2)
            } else {
                p1.lineTo(x, y1)
                p2.lineTo(x, y2)
            }
        }
        val c1 = if (active) Color.White else LabColors.Sketch
        val c2 = if (active) Color(0xFF34C759) else LabColors.Sketch.copy(alpha = 0.5f)
        drawPath(p1, c1, style = Stroke(2.8f, cap = StrokeCap.Round))
        drawPath(p2, c2, style = Stroke(2.8f, cap = StrokeCap.Round))
    }
}

@Composable
private fun CardNote(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = LabColors.TextSecondary,
    )
}

@Composable
private fun ControlHeading(title: String, detail: String) {
    Column {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = LabColors.TextPrimary)
        Text(detail, fontSize = 11.sp, color = LabColors.TextSecondary)
    }
}
