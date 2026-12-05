package com.softify.app.ui.screens.audiolab

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.softify.app.ui.screens.audiolab.stage.StageScreen
import com.softify.app.ui.screens.equalizer.EqualizerScreen
import com.softify.shared.audio.audiolab.AudioLabDspMapper
import com.softify.shared.audio.audiolab.EqPresets
import com.softify.shared.audio.audiolab.EqSettings
import com.softify.shared.domain.AudioQualityPreset
import com.softify.shared.state.SoftifyAppController
import com.softify.shared.state.SoftifyUiState
import kotlin.math.roundToInt
import kotlin.math.sin

enum class AudioLabRoute {
    Hub,
    Equalizer,
    AudioFx,
    Stage,
    AudioQuality,
    Transitions,
}

@Composable
fun AudioLabHost(
    state: SoftifyUiState,
    controller: SoftifyAppController,
    onBack: (() -> Unit)? = null,
) {
    var route by rememberSaveable { mutableStateOf(AudioLabRoute.Hub) }

    when (route) {
        AudioLabRoute.Hub -> AudioLabScreen(
            state = state,
            controller = controller,
            onNavigate = { route = it },
            onBack = onBack,
        )
        AudioLabRoute.Equalizer -> EqualizerScreen(
            state = state,
            controller = controller,
            onBack = { route = AudioLabRoute.Hub },
        )
        AudioLabRoute.AudioFx -> AudioFxScreen(
            state = state,
            controller = controller,
            onOpenStage = { route = AudioLabRoute.Stage },
            onBack = { route = AudioLabRoute.Hub },
        )
        AudioLabRoute.Stage -> StageScreen(
            state = state,
            controller = controller,
            onBack = { route = AudioLabRoute.AudioFx },
        )
        AudioLabRoute.AudioQuality -> AudioQualityScreen(
            state = state,
            controller = controller,
            onBack = { route = AudioLabRoute.Hub },
        )
        AudioLabRoute.Transitions -> CrossmixSettingsScreen(
            state = state,
            controller = controller,
            onBack = { route = AudioLabRoute.Hub },
        )
    }
}

@Composable
fun AudioLabScreen(
    state: SoftifyUiState,
    controller: SoftifyAppController,
    onNavigate: (AudioLabRoute) -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val lab = state.audioLab
    val eq = lab.eq
    val allPresets = EqPresets.BuiltIn + lab.userPresets
    val presetNames = allPresets.associate { it.id to it.name }
    val activeEffects = lab.activeEffectNames()

    AudioLabPage(
        title = LabTitle("Audio", "Lab"),
        onBack = onBack,
        subtitle = if (eq.enabled || activeEffects.isNotEmpty()) {
            "DSP active · ${(listOfNotNull(if (eq.enabled) "EQ" else null) + activeEffects).joinToString(" · ")}"
        } else {
            "Pure bit-perfect path · Tap a module to shape sound"
        },
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
        ) {
            BigHubCard(
                title = "Equalizer",
                status = equalizerStatus(eq, presetNames),
                on = eq.enabled,
                onClick = { onNavigate(AudioLabRoute.Equalizer) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) {
                EqualizerSketch(eq)
            }
            BigHubCard(
                title = "Audio Effects",
                status = effectsStatus(activeEffects),
                on = activeEffects.isNotEmpty(),
                onClick = { onNavigate(AudioLabRoute.AudioFx) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) {
                FxSketch(active = activeEffects.isNotEmpty())
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
        ) {
            SmallHubCard(
                title = "Audio Quality",
                status = qualityName(state.qualityPreset),
                onClick = { onNavigate(AudioLabRoute.AudioQuality) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) {
                QualitySketch(state.qualityPreset)
            }
            SmallHubCard(
                title = "Transitions",
                status = if (state.autoCrossfadeEnabled && state.crossmixMode != com.softify.shared.audio.CrossmixMode.OFF) state.crossmixStyle.displayName else "Off",
                onClick = { onNavigate(AudioLabRoute.Transitions) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) {
                TransitionSketch(active = state.autoCrossfadeEnabled)
            }
        }

        Spacer(Modifier.height(18.dp))

        LabCard(padding = 14.dp) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "DSP Engine Status",
                        color = LabColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Headroom gain ${(state.computedGainMultiplier * 100.0).roundToInt()}% · Limiter active",
                        color = LabColors.TextSecondary,
                        fontSize = 12.sp,
                    )
                }
                LabTextAction(
                    label = "Reset All",
                    onClick = controller::resetAudioLabAll,
                    color = Color(0xFFFF6B6B),
                )
            }
        }
    }
}

@Composable
private fun BigHubCard(
    title: String,
    status: String,
    on: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sketch: @Composable BoxScope.() -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .heightIn(min = 196.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(LabColors.HubCard)
            .border(1.dp, if (on) Color.White.copy(alpha = 0.25f) else LabColors.Hairline, RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
            .padding(16.dp),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(92.dp),
            content = sketch,
        )
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (on) LabColors.ActiveDot else LabColors.TextDim),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = title,
                    color = LabColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = status,
                color = LabColors.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SmallHubCard(
    title: String,
    status: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sketch: @Composable BoxScope.() -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .heightIn(min = 132.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(LabColors.HubCard)
            .border(1.dp, LabColors.Hairline, RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(54.dp),
            content = sketch,
        )
        Column {
            Text(
                text = title,
                color = LabColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = status,
                color = LabColors.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EqualizerSketch(eq: EqSettings) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val midY = size.height * 0.52f
        drawLine(
            color = LabColors.Hairline,
            start = Offset(0f, midY),
            end = Offset(size.width, midY),
            strokeWidth = 2f,
        )
        val freqs = List(24) { i -> 25.0 * kotlin.math.exp(i / 23.0 * kotlin.math.ln(18000.0 / 25.0)) }
        val corr = eq.correction
        val response = AudioLabDspMapper.sampleResponseDb(
            bands = eq.nodes + if (eq.correctionEnabled && corr != null) corr.filters else emptyList(),
            frequencies = freqs,
            preampDb = 0.0,
        )
        val path = Path()
        response.forEachIndexed { idx, db ->
            val x = (idx / (response.size - 1f)) * size.width
            val y = (midY - (db.toFloat() / 12f) * (size.height * 0.4f)).coerceIn(6f, size.height - 6f)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = if (eq.enabled) Color.White else LabColors.Sketch,
            style = Stroke(width = 3.5f, cap = StrokeCap.Round),
        )
    }
}

@Composable
private fun FxSketch(active: Boolean) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cardColor = if (active) Color.White.copy(alpha = 0.85f) else LabColors.Sketch
        val w = size.width * 0.42f
        val h = size.height * 0.62f
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        rotate(degrees = -12f, pivot = Offset(cx, cy)) {
            drawRoundRect(
                color = cardColor.copy(alpha = 0.25f),
                topLeft = Offset(cx - w * 0.7f, cy - h * 0.5f),
                size = Size(w, h),
                cornerRadius = CornerRadius(14f, 14f),
            )
        }
        rotate(degrees = 10f, pivot = Offset(cx, cy)) {
            drawRoundRect(
                color = cardColor.copy(alpha = 0.45f),
                topLeft = Offset(cx - w * 0.3f, cy - h * 0.5f),
                size = Size(w, h),
                cornerRadius = CornerRadius(14f, 14f),
            )
        }
        drawRoundRect(
            color = cardColor,
            topLeft = Offset(cx - w * 0.5f, cy - h * 0.48f),
            size = Size(w, h),
            cornerRadius = CornerRadius(14f, 14f),
            style = Stroke(width = 3f),
        )
    }
}

@Composable
private fun QualitySketch(preset: AudioQualityPreset) {
    val activeBars = when (preset) {
        AudioQualityPreset.LOW -> 1
        AudioQualityPreset.STANDARD -> 2
        AudioQualityPreset.HIGH -> 3
        AudioQualityPreset.LOSSLESS -> 4
    }
    Canvas(modifier = Modifier.fillMaxSize()) {
        val barWidth = 8.dp.toPx()
        val gap = 6.dp.toPx()
        val startX = 6.dp.toPx()
        for (i in 0 until 4) {
            val h = size.height * (0.35f + i * 0.18f)
            drawRoundRect(
                color = if (i < activeBars) Color.White else LabColors.Sketch.copy(alpha = 0.4f),
                topLeft = Offset(startX + i * (barWidth + gap), size.height - h),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(4f, 4f),
            )
        }
    }
}

@Composable
private fun TransitionSketch(active: Boolean) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val path1 = Path()
        val path2 = Path()
        val steps = 20
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val x = t * size.width
            val y1 = size.height * (0.25f + 0.5f * t)
            val y2 = size.height * (0.75f - 0.5f * t + 0.06f * sin(t * 6f))
            if (i == 0) {
                path1.moveTo(x, y1)
                path2.moveTo(x, y2)
            } else {
                path1.lineTo(x, y1)
                path2.lineTo(x, y2)
            }
        }
        drawPath(path1, if (active) Color.White else LabColors.Sketch, style = Stroke(3f, cap = StrokeCap.Round))
        drawPath(path2, if (active) Color.White.copy(alpha = 0.5f) else LabColors.Sketch.copy(alpha = 0.4f), style = Stroke(3f, cap = StrokeCap.Round))
    }
}

private fun equalizerStatus(eq: EqSettings, presetNames: Map<String, String>): String {
    if (!eq.enabled) return "Off"
    val base = eq.presetId?.let { presetNames[it] } ?: "Custom"
    return if (eq.correctionEnabled && eq.correction != null) "$base + AutoEQ" else base
}

private fun effectsStatus(active: List<String>): String =
    if (active.isEmpty()) "All clear" else active.take(2).joinToString(" · ")

private fun qualityName(preset: AudioQualityPreset): String = when (preset) {
    AudioQualityPreset.LOW -> "Low · 96k"
    AudioQualityPreset.STANDARD -> "Standard · 160k"
    AudioQualityPreset.HIGH -> "High · 320k"
    AudioQualityPreset.LOSSLESS -> "Lossless · 320k+"
}
