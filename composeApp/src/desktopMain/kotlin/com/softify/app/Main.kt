package com.softify.app

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.softify.shared.state.SoftifyAppController

fun main() = application {
    val controller = remember { SoftifyAppController.createWithAudio() }
    val windowState = rememberWindowState(width = 1180.dp, height = 780.dp)

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    Window(
        onCloseRequest = {
            controller.release()
            exitApplication()
        },
        state = windowState,
        title = "Softify",
    ) {
        SoftifyApp(controller = controller)
    }
}
