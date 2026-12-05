package com.softify.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import softify.composeapp.generated.resources.Res
import softify.composeapp.generated.resources.ic_equalizer
import softify.composeapp.generated.resources.ic_heart
import softify.composeapp.generated.resources.ic_home
import softify.composeapp.generated.resources.ic_library
import softify.composeapp.generated.resources.ic_lyrics
import softify.composeapp.generated.resources.ic_music
import softify.composeapp.generated.resources.ic_next
import softify.composeapp.generated.resources.ic_pause
import softify.composeapp.generated.resources.ic_play
import softify.composeapp.generated.resources.ic_prev
import softify.composeapp.generated.resources.ic_repeat
import softify.composeapp.generated.resources.ic_search
import softify.composeapp.generated.resources.ic_settings
import softify.composeapp.generated.resources.ic_shuffle

enum class SoftifyIcon(val resource: DrawableResource) {
    Home(Res.drawable.ic_home),
    Search(Res.drawable.ic_search),
    Library(Res.drawable.ic_library),
    Equalizer(Res.drawable.ic_equalizer),
    Lyrics(Res.drawable.ic_lyrics),
    Play(Res.drawable.ic_play),
    Pause(Res.drawable.ic_pause),
    Next(Res.drawable.ic_next),
    Prev(Res.drawable.ic_prev),
    Shuffle(Res.drawable.ic_shuffle),
    Repeat(Res.drawable.ic_repeat),
    Settings(Res.drawable.ic_settings),
    Heart(Res.drawable.ic_heart),
    Music(Res.drawable.ic_music),
}

@Composable
fun FlaticonIcon(
    icon: SoftifyIcon,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    tint: Color = LocalContentColor.current,
) {
    Image(
        painter = painterResource(icon.resource),
        contentDescription = contentDescription,
        modifier = modifier.size(size),
        colorFilter = if (tint == Color.Unspecified) null else ColorFilter.tint(tint),
    )
}

fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    val secPadded = if (sec < 10) "0$sec" else "$sec"
    return "$min:$secPadded"
}
