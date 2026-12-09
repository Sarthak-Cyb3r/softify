// one installed pack as the packs shelf lists it: its icon, who signed it, how many providers it brings, and a switch or a remove button

package com.mochyy.mochymusic.ui.screens.settings.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.modules.pack.InstalledPackInfo
import com.mochyy.mochymusic.ui.component.AppSwitch
import com.mochyy.mochymusic.ui.screens.audiolab.LabColors
import com.mochyy.mochymusic.ui.theme.InterFontFamily
import com.mochyy.mochymusic.ui.theme.RoundedCornerShape
import com.mochyy.mochymusic.ui.theme.squarable

private val CardShape by squarable { RoundedCornerShape(26.dp) }

@Composable
internal fun InstalledPackCard(pack: InstalledPackInfo, on: Boolean, onToggle: (Boolean) -> Unit, onRemove: () -> Unit) {
    val badgeBg = if (pack.official) Color(0xFF1F3B2C) else Color(0xFF3E2D15)
    val badgeFg = if (pack.official) Color(0xFF69F0AE) else Color(0xFFFFB340)
    val badge = when {
        pack.preinstalled -> R.string.modules_pack_preinstalled
        pack.official -> R.string.modules_pack_verified
        else -> R.string.modules_pack_community
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(ModuleRowColor)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        ModuleLogo(pack.packId, pack.name, size = 50, art = pack.iconPath, corner = 0.24f)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    pack.name,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(badgeBg)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        stringResource(badge),
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp,
                        color = badgeFg,
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                "${stringResource(R.string.modules_pack_providers_count, pack.providerIds.size)} · v${pack.version}",
                fontFamily = InterFontFamily,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.8f),
            )
            Text(
                stringResource(R.string.modules_pack_fingerprint, pack.packSha256.take(16) + "…"),
                fontFamily = InterFontFamily,
                fontSize = 11.sp,
                color = LabColors.Secondary,
            )
        }
        Spacer(Modifier.width(8.dp))
        // it comes with the app, so it's switched off rather than deleted
        if (pack.preinstalled) {
            AppSwitch(checked = on, onCheckedChange = onToggle)
        } else {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x33FF453A))
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.delete), null, tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
            }
        }
    }
}
