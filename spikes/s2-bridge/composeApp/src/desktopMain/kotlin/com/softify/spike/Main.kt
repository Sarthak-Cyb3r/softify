package com.softify.spike

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import uniffi.softify_spike.SoftifySpike
import uniffi.softify_spike.SpikeListener

class DesktopBridge : SpikeBridge {
    private val core = SoftifySpike()
    private val _lastEvent = MutableStateFlow("ready")
    override val lastEvent: StateFlow<String> = _lastEvent

    override fun ping(input: String): String = core.ping(input)

    override fun startTicker() {
        core.startTicker(object : SpikeListener {
            override fun onEvent(message: String) {
                _lastEvent.value = message
            }
        })
    }
}

fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "Softify Phase 0 Spike") {
        App(DesktopBridge())
    }
}
