package com.softify.shared.audio

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.softify.shared.db.AndroidDatabaseContext
import com.softify.shared.engine.SoftifyRustBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Real-time Media3 [BaseAudioProcessor] backed by Rust `softify_native` DSP
 * (10-band Parametric EQ, SpaceReverb, SpatialStage 3D Sims, PeakLimiter).
 */
@OptIn(UnstableApi::class)
class SoftifyDspAudioProcessor : BaseAudioProcessor() {
    private val lock = Any()
    private var dspHandle: Long = 0L
    private var scratch: FloatArray = FloatArray(0)

    private var eqEnabled = false
    private var eqGains = DoubleArray(10)
    private var eqPreampDb = 0.0

    private var reverbEnabled = false
    private var reverbMix = 0.5f
    private var reverbRoomSize = 0.55f
    private var reverbDamping = 0.45f
    private var reverbWet = 0.60f
    private var reverbDry = 1.0f
    private var reverbWidth = 1.0f
    private var reverbPreDelayMs = 12.0f

    private var spatialEnabled = false
    private var spatialRoomSize = 0.18f
    private var spatialWalls = 1
    private var spatialNodesFlat = FloatArray(36)

    private var eightDEnabled = false
    private var eightDRateHz = 0.15f
    private var monoEnabled = false
    private var atmosEnabled = false

    private var limiterEnabled = true

    fun setEq10Band(enabled: Boolean, gainsDb: DoubleArray, preampDb: Double = 0.0) {
        synchronized(lock) {
            eqEnabled = enabled
            eqGains = gainsDb.copyOf()
            eqPreampDb = preampDb
            if (dspHandle != 0L) {
                SoftifyRustBridge.dspSetEq10Band(dspHandle, enabled, eqGains, preampDb)
            }
        }
    }

    fun setReverb(
        enabled: Boolean,
        mix: Float,
        roomSize: Float,
        damping: Float,
        wet: Float,
        dry: Float,
        width: Float,
        preDelayMs: Float,
    ) {
        synchronized(lock) {
            reverbEnabled = enabled
            reverbMix = mix
            reverbRoomSize = roomSize
            reverbDamping = damping
            reverbWet = wet
            reverbDry = dry
            reverbWidth = width
            reverbPreDelayMs = preDelayMs
            if (dspHandle != 0L) {
                SoftifyRustBridge.dspSetReverb(
                    dspHandle,
                    enabled,
                    mix,
                    roomSize,
                    damping,
                    wet,
                    dry,
                    width,
                    preDelayMs,
                )
            }
        }
    }

    fun setSpatialStage(
        enabled: Boolean,
        roomSize: Float,
        walls: Int,
        nodesFlat: FloatArray,
    ) {
        synchronized(lock) {
            spatialEnabled = enabled
            spatialRoomSize = roomSize
            spatialWalls = walls
            spatialNodesFlat = nodesFlat.copyOf()
            if (dspHandle != 0L) {
                SoftifyRustBridge.dspSetSpatialStage(
                    dspHandle,
                    enabled,
                    roomSize,
                    walls,
                    spatialNodesFlat,
                )
            }
        }
    }

    fun setLimiterEnabled(enabled: Boolean) {
        synchronized(lock) {
            limiterEnabled = enabled
            if (dspHandle != 0L) {
                SoftifyRustBridge.dspSetLimiterEnabled(dspHandle, enabled)
            }
        }
    }

    fun setAudioModes(
        eightDEnabled: Boolean,
        eightDRateHz: Float,
        monoEnabled: Boolean,
        atmosEnabled: Boolean,
    ) {
        synchronized(lock) {
            this.eightDEnabled = eightDEnabled
            this.eightDRateHz = eightDRateHz
            this.monoEnabled = monoEnabled
            this.atmosEnabled = atmosEnabled
            if (dspHandle != 0L) {
                SoftifyRustBridge.dspSetAudioModes(
                    dspHandle,
                    eightDEnabled,
                    eightDRateHz,
                    monoEnabled,
                    atmosEnabled,
                )
            }
        }
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        if (inputAudioFormat.channelCount !in 1..8) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        synchronized(lock) {
            if (dspHandle != 0L) {
                SoftifyRustBridge.dspDestroy(dspHandle)
            }
            val handle = SoftifyRustBridge.dspCreate(
                inputAudioFormat.sampleRate.toDouble(),
                inputAudioFormat.channelCount,
            )
            dspHandle = handle
            if (handle != 0L) {
                SoftifyRustBridge.dspSetEq10Band(handle, eqEnabled, eqGains, eqPreampDb)
                SoftifyRustBridge.dspSetReverb(
                    handle,
                    reverbEnabled,
                    reverbMix,
                    reverbRoomSize,
                    reverbDamping,
                    reverbWet,
                    reverbDry,
                    reverbWidth,
                    reverbPreDelayMs,
                )
                SoftifyRustBridge.dspSetSpatialStage(
                    handle,
                    spatialEnabled,
                    spatialRoomSize,
                    spatialWalls,
                    spatialNodesFlat,
                )
                SoftifyRustBridge.dspSetAudioModes(
                    handle,
                    eightDEnabled,
                    eightDRateHz,
                    monoEnabled,
                    atmosEnabled,
                )
                SoftifyRustBridge.dspSetLimiterEnabled(handle, limiterEnabled)
            }
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val out = replaceOutputBuffer(remaining)
        val encoding = inputAudioFormat.encoding

        synchronized(lock) {
            val handle = dspHandle
            if (handle == 0L || (
                    !eqEnabled &&
                        !reverbEnabled &&
                        !spatialEnabled &&
                        !eightDEnabled &&
                        !monoEnabled &&
                        !atmosEnabled &&
                        !limiterEnabled
                    )
            ) {
                out.put(inputBuffer)
                out.flip()
                return
            }

            inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
            out.order(ByteOrder.LITTLE_ENDIAN)

            if (encoding == C.ENCODING_PCM_FLOAT) {
                val count = remaining / 4
                if (scratch.size < count) scratch = FloatArray(count)
                for (i in 0 until count) {
                    scratch[i] = inputBuffer.float
                }
                SoftifyRustBridge.dspProcessInterleaved(handle, scratch, count)
                for (i in 0 until count) {
                    out.putFloat(scratch[i])
                }
            } else {
                val count = remaining / 2
                if (scratch.size < count) scratch = FloatArray(count)
                for (i in 0 until count) {
                    scratch[i] = inputBuffer.short / 32768.0f
                }
                SoftifyRustBridge.dspProcessInterleaved(handle, scratch, count)
                for (i in 0 until count) {
                    val pcm = (scratch[i].coerceIn(-1.0f, 1.0f) * 32767.0f).toInt().toShort()
                    out.putShort(pcm)
                }
            }
        }
        out.flip()
    }

    override fun onFlush() {
        synchronized(lock) {
            if (dspHandle != 0L) {
                SoftifyRustBridge.dspReset(dspHandle)
            }
        }
    }

    override fun onReset() {
        synchronized(lock) {
            if (dspHandle != 0L) {
                SoftifyRustBridge.dspDestroy(dspHandle)
                dspHandle = 0L
            }
        }
    }
}

/**
 * Shared singleton ExoPlayer holder so both [AndroidAudioPlayerEngine] and
 * [com.softify.softify.SoftifyMediaService] control the exact same playback session.
 */
@OptIn(UnstableApi::class)
object AndroidSharedPlayerHolder {
    @Volatile
    private var sharedPlayer: ExoPlayer? = null

    val dspProcessor = SoftifyDspAudioProcessor()

    fun getOrCreate(context: Context): ExoPlayer {
        sharedPlayer?.let { return it }
        synchronized(this) {
            sharedPlayer?.let { return it }
            val appContext = context.applicationContext
            val attrs = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build()
            val renderersFactory = object : DefaultRenderersFactory(appContext) {
                override fun buildAudioSink(
                    context: Context,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean,
                ): AudioSink {
                    return DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(arrayOf(dspProcessor))
                        .build()
                }
            }
            return ExoPlayer.Builder(appContext, renderersFactory)
                .setAudioAttributes(attrs, true)
                .setHandleAudioBecomingNoisy(true)
                .build()
                .also { sharedPlayer = it }
        }
    }

    fun releaseShared() {
        synchronized(this) {
            sharedPlayer?.release()
            sharedPlayer = null
        }
    }
}

/**
 * Android playback engine backed by AndroidX Media3 [ExoPlayer] with live position updates.
 */
class AndroidAudioPlayerEngine : AudioPlayerEngine {
    override fun setEq10Band(enabled: Boolean, gainsDb: DoubleArray, preampDb: Double) {
        AndroidSharedPlayerHolder.dspProcessor.setEq10Band(enabled, gainsDb, preampDb)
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
        AndroidSharedPlayerHolder.dspProcessor.setReverb(
            enabled = enabled,
            mix = mix,
            roomSize = roomSize,
            damping = damping,
            wet = wet,
            dry = dry,
            width = width,
            preDelayMs = preDelayMs,
        )
    }

    override fun setSpatialStage(
        enabled: Boolean,
        roomSize: Float,
        walls: Int,
        nodesFlat: FloatArray,
    ) {
        AndroidSharedPlayerHolder.dspProcessor.setSpatialStage(
            enabled = enabled,
            roomSize = roomSize,
            walls = walls,
            nodesFlat = nodesFlat,
        )
    }

    override fun setAudioModes(
        eightDEnabled: Boolean,
        eightDRateHz: Float,
        monoEnabled: Boolean,
        atmosEnabled: Boolean,
    ) {
        AndroidSharedPlayerHolder.dspProcessor.setAudioModes(
            eightDEnabled = eightDEnabled,
            eightDRateHz = eightDRateHz,
            monoEnabled = monoEnabled,
            atmosEnabled = atmosEnabled,
        )
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(AudioEngineState())
    override val state: StateFlow<AudioEngineState> = _state.asStateFlow()
    private var tickerJob: Job? = null

    val player: ExoPlayer by lazy {
        val ctx = checkNotNull(AndroidDatabaseContext.appContext) {
            "AndroidDatabaseContext.appContext must be initialized before creating ExoPlayer"
        }
        AndroidSharedPlayerHolder.getOrCreate(ctx).apply {
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _state.update { it.copy(isPlaying = isPlaying) }
                    if (isPlaying) startTicker() else stopTicker()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    val mapped = when (playbackState) {
                        Player.STATE_BUFFERING -> PlaybackStatus.BUFFERING
                        Player.STATE_READY -> PlaybackStatus.READY
                        Player.STATE_ENDED -> PlaybackStatus.ENDED
                        else -> PlaybackStatus.IDLE
                    }
                    _state.update {
                        it.copy(
                            status = mapped,
                            durationMs = duration.coerceAtLeast(0L),
                            positionMs = currentPosition.coerceAtLeast(0L),
                        )
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    _state.update {
                        it.copy(
                            status = PlaybackStatus.ERROR,
                            isPlaying = false,
                            errorMessage = error.message,
                        )
                    }
                }
            })
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                _state.update {
                    it.copy(
                        positionMs = player.currentPosition.coerceAtLeast(0L),
                        durationMs = player.duration.coerceAtLeast(0L),
                    )
                }
                delay(500L)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    @OptIn(UnstableApi::class)
    override fun playUri(uri: String, headers: Map<String, String>) {
        mainHandler.post {
            _state.update { it.copy(currentUri = uri, errorMessage = null, status = PlaybackStatus.BUFFERING) }
            if (headers.isEmpty()) {
                player.setMediaItem(MediaItem.fromUri(uri))
            } else {
                val ctx = checkNotNull(AndroidDatabaseContext.appContext) {
                    "AndroidDatabaseContext.appContext must be initialized before creating ExoPlayer"
                }
                val httpFactory = DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true)
                    .setDefaultRequestProperties(headers)
                val dataSourceFactory = DefaultDataSource.Factory(ctx.applicationContext, httpFactory)
                val mediaSource = DefaultMediaSourceFactory(dataSourceFactory)
                    .createMediaSource(MediaItem.fromUri(uri))
                player.setMediaSource(mediaSource)
            }
            player.prepare()
            player.playWhenReady = true
        }
    }

    fun setEq10Band(enabled: Boolean, gainsDb: DoubleArray, preampDb: Double = 0.0) {
        AndroidSharedPlayerHolder.dspProcessor.setEq10Band(enabled, gainsDb, preampDb)
    }

    fun setReverb(
        enabled: Boolean,
        mix: Float,
        roomSize: Float,
        damping: Float,
        wet: Float,
        dry: Float,
        width: Float,
        preDelayMs: Float,
    ) {
        AndroidSharedPlayerHolder.dspProcessor.setReverb(
            enabled, mix, roomSize, damping, wet, dry, width, preDelayMs,
        )
    }

    fun setSpatialStage(enabled: Boolean, roomSize: Float, walls: Int, nodesFlat: FloatArray) {
        AndroidSharedPlayerHolder.dspProcessor.setSpatialStage(enabled, roomSize, walls, nodesFlat)
    }

    fun setLimiterEnabled(enabled: Boolean) {
        AndroidSharedPlayerHolder.dspProcessor.setLimiterEnabled(enabled)
    }

    override fun pause() {
        mainHandler.post { player.pause() }
    }

    override fun resume() {
        mainHandler.post { player.play() }
    }

    override fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        mainHandler.post {
            player.seekTo(clamped)
            _state.update { it.copy(positionMs = clamped) }
        }
    }

    override fun stop() {
        mainHandler.post {
            stopTicker()
            player.stop()
            _state.update { it.copy(status = PlaybackStatus.IDLE, isPlaying = false, positionMs = 0L) }
        }
    }

    override fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        mainHandler.post {
            player.volume = clamped
            _state.update { it.copy(volume = clamped) }
        }
    }

    override fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 3.0f)
        mainHandler.post {
            player.setPlaybackSpeed(clamped)
            _state.update { it.copy(speed = clamped) }
        }
    }

    override fun release() {
        stopTicker()
    }
}

actual fun createAudioPlayerEngine(): AudioPlayerEngine = AndroidAudioPlayerEngine()
