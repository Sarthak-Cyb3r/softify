// a module's flairs as small tinted pills, the same in the hub, the lists, the module page, the app graph and the store

package com.mochyy.mochymusic.ui.screens.settings.modules

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.modules.FlairKind
import com.mochyy.mochymusic.modules.FlairTone
import com.mochyy.mochymusic.modules.ModuleCategory
import com.mochyy.mochymusic.modules.ModuleSubcategory
import com.mochyy.mochymusic.modules.ModuleFlair
import com.mochyy.mochymusic.ui.theme.CircleShape
import com.mochyy.mochymusic.ui.theme.InterFontFamily

@Composable
fun FlairRow(flairs: List<ModuleFlair>, modifier: Modifier = Modifier, small: Boolean = false) {
    if (flairs.isEmpty()) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        flairs.forEach { flair -> FlairPill(flair, small) }
    }
}

@Composable
fun FlairPill(flair: ModuleFlair, small: Boolean = false) {
    val text = when (flair) {
        is ModuleFlair.Known -> stringResource(flair.kind.label)
        is ModuleFlair.Own -> flair.text
    }
    val (fill, ink) = flair.tone.colors
    Text(
        text,
        color = ink,
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = if (small) 9.sp else 10.sp,
        lineHeight = if (small) 11.sp else 12.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(CircleShape)
            .background(fill)
            .padding(horizontal = if (small) 7.dp else 8.dp, vertical = 2.dp),
    )
}

/** the pill's fill and its text colour, the trust pill's green and amber kept from before */
val FlairTone.colors: Pair<Color, Color>
    get() = when (this) {
        FlairTone.Green -> Color(0xFF1F3B2C) to Color(0xFF69F0AE)
        FlairTone.Amber -> Color(0xFF3E2D15) to Color(0xFFFFB340)
        FlairTone.Red -> Color(0xFF3D1A1A) to Color(0xFFFF6B60)
        FlairTone.Blue -> Color(0xFF16283F) to Color(0xFF7CB8FF)
        FlairTone.Pink -> Color(0xFF3A1730) to Color(0xFFFF8AD8)
        FlairTone.Neutral -> Color(0xFF2A2A2D) to Color(0xFFB8B8BE)
    }

@get:StringRes
val FlairKind.label: Int
    get() = when (this) {
        FlairKind.Update -> R.string.flair_update
        FlairKind.Official -> R.string.flair_official
        FlairKind.Community -> R.string.flair_community
        FlairKind.Preinstalled -> R.string.flair_preinstalled
        FlairKind.BuiltIn -> R.string.flair_built_in
        FlairKind.SignIn -> R.string.flair_sign_in
        FlairKind.SignInAgain -> R.string.flair_sign_in_again
        FlairKind.Lossless -> R.string.flair_lossless
    }

@get:StringRes
val ModuleCategory.label: Int
    get() = when (this) {
        ModuleCategory.Looks -> R.string.module_category_looks
        ModuleCategory.Sources -> R.string.module_category_sources
        ModuleCategory.Packs -> R.string.module_category_packs
        ModuleCategory.Integrations -> R.string.module_category_integrations
        ModuleCategory.AudioFx -> R.string.module_category_audio_fx
        ModuleCategory.Minigames -> R.string.module_category_minigames
        ModuleCategory.Lyrics -> R.string.module_category_lyrics
        ModuleCategory.Info -> R.string.module_category_info
        ModuleCategory.Tools -> R.string.module_category_tools
    }

@get:StringRes
val ModuleSubcategory.label: Int
    get() = when (this) {
        ModuleSubcategory.Player -> R.string.module_sub_player
        ModuleSubcategory.Theme -> R.string.module_sub_theme
        ModuleSubcategory.Bar -> R.string.module_sub_bar
        ModuleSubcategory.Font -> R.string.module_sub_font
        ModuleSubcategory.Stream -> R.string.module_sub_stream
        ModuleSubcategory.Catalog -> R.string.module_sub_catalog
        ModuleSubcategory.Lyrics -> R.string.module_sub_lyrics
        ModuleSubcategory.Info -> R.string.module_sub_info
        ModuleSubcategory.Eq -> R.string.module_sub_eq
        ModuleSubcategory.Effects -> R.string.module_sub_effects
        ModuleSubcategory.Spatial -> R.string.module_sub_spatial
        ModuleSubcategory.Dsp -> R.string.module_sub_dsp
    }
