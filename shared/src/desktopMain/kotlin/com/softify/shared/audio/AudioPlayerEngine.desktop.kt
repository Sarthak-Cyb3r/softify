package com.softify.shared.audio

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path

/**
 * Desktop JVM audio backend driving `mpv` over its JSON Unix-domain IPC socket
 * (with graceful fallback to `ffplay` or silent state tracking in headless environments).
 */
class DesktopAudioPlayerEngine : AudioPlayerEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(AudioEngineState())
    override val state: StateFlow<AudioEngineState> = _state.asStateFlow()

    @Volatile
    private var process: Process? = null

    @Volatile
    private var ipcSocketPath: Path? = null

    @Volatile
    private var eqEnabled: Boolean = false

    @Volatile
    private var eqGains: DoubleArray = DoubleArray(10)

    @Volatile
    private var eqPreampDb: Double = 0.0

    @Volatile
    private var reverbEnabled: Boolean = false

    @Volatile
    private var reverbWet: Float = 0.6f

    @Volatile
    private var reverbRoomSize: Float = 0.55f

    @Volatile
    private var reverbPreDelayMs: Float = 12.0f

    @Volatile
    private var spatialStageEnabled: Boolean = false

    @Volatile
    private var spatialRoomSize: Float = 0.55f

    @Volatile
    private var eightDEnabled: Boolean = false

    @Volatile
    private var eightDRateHz: Float = 0.15f

    @Volatile
    private var monoEnabled: Boolean = false

    @Volatile
    private var atmosEnabled: Boolean = false

    private var pollJob: Job? = null

    private val shutdownHook = Thread {
        runCatching { stopProcess() }
    }

    init {
        runCatching { Runtime.getRuntime().addShutdownHook(shutdownHook) }
    }

    override fun playUri(uri: String, headers: Map<String, String>) {
        stopProcess()
        _state.update {
            it.copy(
                status = PlaybackStatus.BUFFERING,
                isPlaying = true,
                positionMs = 0L,
                durationMs = 0L,
                currentUri = uri,
                errorMessage = null,
            )
        }
        val mpvBin = findBinary("mpv")
        val ffplayBin = if (mpvBin == null) findBinary("ffplay") else null
        if (mpvBin == null && ffplayBin == null) {
            _state.update { it.copy(status = PlaybackStatus.READY) }
            return
        }

        scope.launch {
            runCatching {
                val sockFile = if (mpvBin != null) {
                    Files.createTempFile("softify-mpv-", ".sock").also { Files.deleteIfExists(it) }
                } else {
                    null
                }
                ipcSocketPath = sockFile

                val args = buildList {
                    if (mpvBin != null) {
                        add(mpvBin)
                        add("--no-video")
                        add("--really-quiet")
                        add("--idle=no")
                        if (sockFile != null) {
                            add("--input-ipc-server=${sockFile.toAbsolutePath()}")
                        }
                        add("--volume=${(_state.value.volume * 100).toInt().coerceIn(0, 100)}")
                        add("--speed=${_state.value.speed}")
                        val af = buildAudioFilterString()
                        if (af.isNotEmpty()) {
                            add("--af=$af")
                        }
                        if (headers.isNotEmpty()) {
                            val headerArg = headers.entries.joinToString(",") { "${it.key}: ${it.value}" }
                            add("--http-header-fields=$headerArg")
                        }
                    } else if (ffplayBin != null) {
                        add(ffplayBin)
                        add("-nodisp")
                        add("-autoexit")
                        add("-loglevel")
                        add("quiet")
                    }
                    add(uri)
                }

                val proc = ProcessBuilder(args).redirectErrorStream(true).start()
                process = proc
                _state.update { it.copy(status = PlaybackStatus.READY, isPlaying = true) }

                if (sockFile != null) {
                    startIpcPolling(proc)
                }

                val code = proc.waitFor()
                if (process === proc) {
                    pollJob?.cancel()
                    process = null
                    ipcSocketPath?.let { Files.deleteIfExists(it) }
                    ipcSocketPath = null
                    _state.update {
                        it.copy(
                            status = if (code == 0) PlaybackStatus.ENDED else PlaybackStatus.IDLE,
                            isPlaying = false,
                        )
                    }
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        status = PlaybackStatus.ERROR,
                        isPlaying = false,
                        errorMessage = err.message,
                    )
                }
            }
        }
    }

    private fun startIpcPolling(proc: Process) {
        pollJob?.cancel()
        pollJob = scope.launch {
            delay(250)
            while (isActive && process === proc && proc.isAlive) {
                val posSec = queryMpvDouble("time-pos")
                val durSec = queryMpvDouble("duration")
                if (posSec != null || durSec != null) {
                    _state.update { s ->
                        s.copy(
                            positionMs = posSec?.let { (it * 1000.0).toLong().coerceAtLeast(0L) } ?: s.positionMs,
                            durationMs = durSec?.let { (it * 1000.0).toLong().coerceAtLeast(0L) } ?: s.durationMs,
                        )
                    }
                }
                delay(500)
            }
        }
    }

    override fun pause() {
        _state.update { it.copy(isPlaying = false) }
        scope.launch { sendMpvCommand("""{"command":["set_property","pause",true]}""") }
    }

    override fun resume() {
        _state.update { it.copy(isPlaying = true) }
        scope.launch { sendMpvCommand("""{"command":["set_property","pause",false]}""") }
    }

    override fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        _state.update { it.copy(positionMs = clamped) }
        val sec = clamped / 1000.0
        scope.launch { sendMpvCommand("""{"command":["seek",$sec,"absolute"]}""") }
    }

    override fun stop() {
        stopProcess()
        _state.update { it.copy(status = PlaybackStatus.IDLE, isPlaying = false, positionMs = 0L) }
    }

    override fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _state.update { it.copy(volume = clamped) }
        val pct = (clamped * 100.0)
        scope.launch { sendMpvCommand("""{"command":["set_property","volume",$pct]}""") }
    }

    override fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 3.0f)
        _state.update { it.copy(speed = clamped) }
        scope.launch { sendMpvCommand("""{"command":["set_property","speed",$clamped]}""") }
    }

    override fun setEq10Band(enabled: Boolean, gainsDb: DoubleArray, preampDb: Double) {
        eqEnabled = enabled
        eqGains = gainsDb.copyOf()
        eqPreampDb = preampDb
        pushLiveAudioFilters()
    }

    override fun setReverb(
        enabled: Boolean,
        mix: Float,
        roomSize: Float,
        damping: Float,
        wet: Float,
        dry: Float,
        width: Float,
        preDelayMs: Float,
    ) {
        reverbEnabled = enabled
        reverbWet = wet.coerceIn(0.05f, 0.95f)
        reverbRoomSize = roomSize.coerceIn(0.1f, 0.95f)
        reverbPreDelayMs = preDelayMs.coerceIn(1.0f, 150.0f)
        pushLiveAudioFilters()
    }

    override fun setSpatialStage(
        enabled: Boolean,
        roomSize: Float,
        walls: Int,
        nodesFlat: FloatArray,
    ) {
        spatialStageEnabled = enabled
        spatialRoomSize = roomSize.coerceIn(0f, 1f)
        pushLiveAudioFilters()
    }

    override fun setAudioModes(
        eightDEnabled: Boolean,
        eightDRateHz: Float,
        monoEnabled: Boolean,
        atmosEnabled: Boolean,
    ) {
        this.eightDEnabled = eightDEnabled
        this.eightDRateHz = eightDRateHz.coerceIn(0.05f, 2.0f)
        this.monoEnabled = monoEnabled
        this.atmosEnabled = atmosEnabled
        pushLiveAudioFilters()
    }

    private fun pushLiveAudioFilters() {
        val af = buildAudioFilterString()
        scope.launch {
            if (af.isEmpty()) {
                sendMpvCommand("""{"command":["af","clr",""]}""")
            } else {
                sendMpvCommand("""{"command":["af","set","$af"]}""")
            }
        }
    }

    private fun buildAudioFilterString(): String {
        val filters = buildList {
            if (eqEnabled) {
                val freqs = intArrayOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
                for (i in freqs.indices) {
                    val gain = eqGains.getOrElse(i) { 0.0 }.coerceIn(-12.0, 12.0)
                    if (kotlin.math.abs(gain) >= 0.05) {
                        add("equalizer=f=${freqs[i]}:t=q:w=1.41:g=$gain")
                    }
                }
                if (kotlin.math.abs(eqPreampDb) >= 0.05) {
                    add("volume=${eqPreampDb}dB")
                }
            }
            if (monoEnabled) {
                add("pan=mono|c0=0.5*c0+0.5*c1")
            } else {
                if (atmosEnabled || spatialStageEnabled) {
                    val width = if (spatialStageEnabled) 1.25f + spatialRoomSize * 0.65f else 1.45f
                    add("extrastereo=m=$width")
                }
                if (eightDEnabled) {
                    add("apulsator=mode=sine:hz=$eightDRateHz:width=0.9:amount=0.85")
                }
            }
            if (reverbEnabled) {
                val delayMs = reverbPreDelayMs.toInt().coerceIn(1, 150)
                add("aecho=0.8:$reverbWet:$delayMs:$reverbRoomSize")
            }
        }
        return if (filters.isEmpty()) "" else "lavfi=[${filters.joinToString(",")}]"
    }

    override fun release() {
        runCatching { Runtime.getRuntime().removeShutdownHook(shutdownHook) }
        stopProcess()
        scope.cancel()
    }

    private fun stopProcess() {
        pollJob?.cancel()
        pollJob = null
        val proc = process
        process = null
        if (proc != null) {
            runCatching { sendMpvCommand("""{"command":["quit"]}""") }
            runCatching { proc.descendants().forEach { it.destroyForcibly() } }
            runCatching { proc.destroyForcibly() }
        }
        ipcSocketPath?.let { runCatching { Files.deleteIfExists(it) } }
        ipcSocketPath = null
    }

    private fun queryMpvDouble(property: String): Double? {
        val line = sendMpvCommand("""{"command":["get_property","$property"]}""") ?: return null
        return runCatching {
            val obj = Json.parseToJsonElement(line).jsonObject
            if (obj["error"]?.jsonPrimitive?.content != "success") return null
            obj["data"]?.jsonPrimitive?.doubleOrNull
        }.getOrNull()
    }

    private fun sendMpvCommand(jsonLine: String): String? {
        val sock = ipcSocketPath ?: return null
        if (!Files.exists(sock)) return null
        return runCatching {
            val addr = UnixDomainSocketAddress.of(sock)
            SocketChannel.open(addr).use { channel ->
                val payload = (jsonLine + "\n").toByteArray(Charsets.UTF_8)
                channel.write(ByteBuffer.wrap(payload))
                val buf = ByteBuffer.allocate(2048)
                val read = channel.read(buf)
                if (read > 0) {
                    String(buf.array(), 0, read, Charsets.UTF_8).lineSequence().firstOrNull()
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun findBinary(name: String): String? {
        val paths = System.getenv("PATH")?.split(File.pathSeparatorChar).orEmpty()
        return paths.map { File(it, name) }.firstOrNull { it.canExecute() }?.absolutePath
    }
}

actual fun createAudioPlayerEngine(): AudioPlayerEngine = DesktopAudioPlayerEngine()
