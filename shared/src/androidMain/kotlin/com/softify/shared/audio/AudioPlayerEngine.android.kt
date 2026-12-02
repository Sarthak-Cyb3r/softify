package com.softify.shared.audio

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.softify.shared.db.AndroidDatabaseContext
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

/**
 * Shared singleton ExoPlayer holder so both [AndroidAudioPlayerEngine] and
 * [com.softify.softify.SoftifyMediaService] control the exact same playback session.
 */
object AndroidSharedPlayerHolder {
    @Volatile
    private var sharedPlayer: ExoPlayer? = null

    fun getOrCreate(context: Context): ExoPlayer {
        sharedPlayer?.let { return it }
        synchronized(this) {
            sharedPlayer?.let { return it }
            val attrs = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build()
            return ExoPlayer.Builder(context.applicationContext)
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

    override fun playUri(uri: String, headers: Map<String, String>) {
        mainHandler.post {
            _state.update { it.copy(currentUri = uri, errorMessage = null, status = PlaybackStatus.BUFFERING) }
            player.setMediaItem(MediaItem.fromUri(uri))
            player.prepare()
            player.playWhenReady = true
        }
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
