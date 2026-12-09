package com.mochyy.mochymusic.ui.component

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import coil3.compose.rememberAsyncImagePainter

// a bundled photo or logo decoded by coil off the main thread at the size it's drawn, and kept in memory: painterResource decoded the full picture on the main thread every time its screen composed (119 ms for the discord card on a tab switch)
@Composable
fun rememberResourcePainter(@DrawableRes id: Int): Painter = rememberAsyncImagePainter(model = id)

// a bundled logo: bitmaps go through coil off the main thread, vectors stay on painterResource where they're cheap
@Composable
fun rememberLogoPainter(@DrawableRes id: Int): Painter {
    val context = androidx.compose.ui.platform.LocalContext.current
    val vector = androidx.compose.runtime.remember(id) {
        runCatching { android.util.TypedValue().also { context.resources.getValue(id, it, true) }.string?.endsWith(".xml") == true }.getOrDefault(true)
    }
    return if (vector) androidx.compose.ui.res.painterResource(id) else rememberResourcePainter(id)
}
