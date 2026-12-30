package com.softify.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Probes exact Linux audio output device model (e.g. `Rockerz 421`) via `wpctl` / `pactl`.
 */
object PipeWireDeviceProbe {
    suspend fun activeSinkName(): String = withContext(Dispatchers.IO) {
        runCommand(listOf("wpctl", "inspect", "@DEFAULT_AUDIO_SINK@"))
            ?.lineSequence()
            ?.firstOrNull { it.contains("node.description") || it.contains("media.name") }
            ?.substringAfter("=")
            ?.trim()
            ?.trim('"')
            ?.takeIf { it.isNotEmpty() }
            ?: runCommand(listOf("pactl", "get-default-sink"))?.trim()?.takeIf { it.isNotEmpty() }
            ?: "System Output"
    }

    private fun runCommand(cmd: List<String>): String? = runCatching {
        val proc = ProcessBuilder(cmd).start()
        if (!proc.waitFor(2, TimeUnit.SECONDS)) {
            proc.destroyForcibly()
            return null
        }
        if (proc.exitValue() != 0) return null
        proc.inputStream.bufferedReader().readText()
    }.getOrNull()
}
