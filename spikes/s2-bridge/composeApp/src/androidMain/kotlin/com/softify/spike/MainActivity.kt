package com.softify.spike

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import uniffi.softify_spike.SoftifySpike
import uniffi.softify_spike.SpikeListener

class AndroidBridge : SpikeBridge {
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            App(AndroidBridge())
        }
    }
}
