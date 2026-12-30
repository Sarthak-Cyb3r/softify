package com.softify.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.softify.core.design.SoftifyTokens

@Composable
fun SettingsScreen(
    auroraGlass: Boolean,
    rustEngineActive: Boolean,
    onToggleAuroraGlass: (Boolean) -> Unit,
    onOpenAudioLab: () -> Unit,
) {
    val tokens = SoftifyTokens.current
    Column(
        modifier = Modifier.fillMaxSize().background(tokens.background).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Settings", color = tokens.textPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(tokens.card).padding(18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("Aurora Glass Theme", color = tokens.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("Translucent elevated surfaces over #0E0E11 canvas", color = tokens.textSecondary, fontSize = 12.sp)
            }
            Switch(checked = auroraGlass, onCheckedChange = onToggleAuroraGlass)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(tokens.card)
                .clickable { onOpenAudioLab() }
                .padding(18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("Audio Lab", color = tokens.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("Equalizer, 3D widening, 8D, reverb, crossmix & FLAC servers", color = tokens.textSecondary, fontSize = 12.sp)
            }
            Text("Open →", color = tokens.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(tokens.card).padding(18.dp),
        ) {
            Text("Audio Engine", color = tokens.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = if (rustEngineActive) "Rust sfy-audio + sfy-dsp active (libsoftify_capi.so)" else "Native library not loaded",
                color = if (rustEngineActive) tokens.accentCyan else tokens.error,
                fontSize = 12.sp,
            )
            Text("Fresh SQLite schema · Kotlin + Compose Multiplatform Desktop", color = tokens.textMuted, fontSize = 11.sp)
        }
    }
}
