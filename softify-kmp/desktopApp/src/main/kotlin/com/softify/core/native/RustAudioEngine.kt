package com.softify.core.native

import com.softify.core.model.AudioLabConfig
import com.softify.core.model.StreamInfo
import com.sun.jna.Pointer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

enum class EngineStatus {
    STOPPED,
    BUFFERING,
    PLAYING,
    PAUSED,
    ERROR,
}

data class EngineSnapshot(
    val status: EngineStatus = EngineStatus.STOPPED,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val trackSeq: Long = 0L,
    val lastError: String? = null,
)

/**
 * Single-source-of-truth Kotlin wrapper over Rust `sfy-audio` (`libsoftify_capi.so`).
 * Zero duplicate audio/DSP logic lives in Kotlin.
 */
class RustAudioEngine(
    private val lib: SoftifyNativeLibrary? = SoftifyNativeLibrary.tryLoad(),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val handle: Pointer? = lib?.sfy_audio_init()
    private var pollJob: Job? = null

    private val _snapshot = MutableStateFlow(EngineSnapshot())
    val snapshot: StateFlow<EngineSnapshot> = _snapshot.asStateFlow()

    val isAvailable: Boolean
        get() = lib != null && handle != null

    fun loadAndPlay(stream: StreamInfo, durationMs: Long = 0L): Boolean {
        val h = handle ?: return false
        val l = lib ?: return false
        val hdrs = json.encodeToString(stream.headers)
        val rc = l.sfy_audio_load_url(h, stream.url, hdrs, codecHint(stream), durationMs)
        if (rc == 0) {
            startPolling()
            return true
        }
        return false
    }

    fun queueNext(stream: StreamInfo, durationMs: Long = 0L): Boolean {
        val h = handle ?: return false
        val l = lib ?: return false
        val hdrs = json.encodeToString(stream.headers)
        return l.sfy_audio_queue_next_url(h, stream.url, hdrs, codecHint(stream), durationMs) == 0
    }

    fun clearNext() {
        val h = handle ?: return
        lib?.sfy_audio_clear_next(h)
    }

    fun pause() {
        val h = handle ?: return
        lib?.sfy_audio_pause(h)
    }

    fun resume() {
        val h = handle ?: return
        lib?.sfy_audio_resume(h)
        startPolling()
    }

    fun stop() {
        pollJob?.cancel()
        val h = handle ?: return
        lib?.sfy_audio_stop(h)
        _snapshot.value = EngineSnapshot(status = EngineStatus.STOPPED)
    }

    fun seek(positionMs: Long) {
        val h = handle ?: return
        lib?.sfy_audio_seek(h, positionMs.coerceAtLeast(0L))
    }

    fun setVolume(volume: Float) {
        val h = handle ?: return
        lib?.sfy_audio_set_volume(h, volume.coerceIn(0f, 1f))
    }

    fun applyAudioLab(cfg: AudioLabConfig) {
        val h = handle ?: return
        val l = lib ?: return
        l.sfy_audio_set_eq_enabled(h, cfg.eqEnabled)
        val bands14 = FloatArray(14) { i -> cfg.eqBandsDb.getOrElse(i) { 0f } }
        l.sfy_audio_set_eq_bands(h, bands14, bands14.size.toLong(), cfg.preampDb)
        l.sfy_audio_set_spatial_config(
            h,
            cfg.widening3dEnabled,
            cfg.eightDEnabled,
            cfg.eightDPreset.speedHz,
            cfg.eightDPreset.depthPct,
            cfg.reverbEnabled,
            cfg.reverbMixPct,
            cfg.reverbPreset.roomPct,
            cfg.reverbPreset.dampPct,
            cfg.monoEnabled,
        )
        l.sfy_audio_set_lab_config(
            h,
            cfg.bitPerfect,
            cfg.preampDb,
            cfg.loudnessContour,
            cfg.loudnessNorm,
            cfg.crossfeedEnabled,
            cfg.crossfeedPct,
            cfg.pitchSemitones,
        )
        l.sfy_audio_set_vocal_separator(
            h,
            cfg.vocalMode,
            cfg.vocalLevelPct,
            cfg.instrumentalLevelPct,
        )
        l.sfy_audio_set_mix_config(h, cfg.gapless, cfg.crossfadeMs)
    }

    fun matchTrackScore(
        targetTitle: String,
        targetArtist: String,
        targetDurMs: Long,
        targetAlbum: String = "",
        candTitle: String,
        candArtist: String,
        candDurMs: Long,
        candAlbum: String = "",
    ): Float {
        return lib?.sfy_match_track_score(
            targetTitle, targetArtist, targetDurMs, targetAlbum, "",
            candTitle, candArtist, candDurMs, candAlbum, "",
        ) ?: 0f
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (isActive) {
                val snap = readSnapshot()
                if (snap != null) {
                    _snapshot.value = snap
                    if (snap.status == EngineStatus.STOPPED || snap.status == EngineStatus.ERROR) {
                        break
                    }
                }
                delay(250L)
            }
        }
    }

    private fun readSnapshot(): EngineSnapshot? {
        val h = handle ?: return null
        val l = lib ?: return null
        val ptr = l.sfy_audio_get_snapshot_json(h) ?: return null
        return try {
            val raw = ptr.getString(0)
            val obj = json.parseToJsonElement(raw).jsonObject
            val status = when (obj["status"]?.jsonPrimitive?.content) {
                "Playing" -> EngineStatus.PLAYING
                "Buffering" -> EngineStatus.BUFFERING
                "Paused" -> EngineStatus.PAUSED
                "Error" -> EngineStatus.ERROR
                else -> EngineStatus.STOPPED
            }
            EngineSnapshot(
                status = status,
                positionMs = obj["position_ms"]?.jsonPrimitive?.longOrNull ?: 0L,
                durationMs = obj["duration_ms"]?.jsonPrimitive?.longOrNull ?: 0L,
                trackSeq = obj["track_seq"]?.jsonPrimitive?.longOrNull ?: 0L,
                lastError = obj["last_error"]?.jsonPrimitive?.content,
            )
        } catch (_: Throwable) {
            null
        } finally {
            l.sfy_audio_free_string(ptr)
        }
    }

    private fun codecHint(stream: StreamInfo): String {
        val c = stream.codec.lowercase()
        val ct = stream.container.lowercase()
        return when {
            c.contains("flac") || ct.contains("flac") -> "flac"
            c.contains("opus") || ct.contains("webm") -> "opus"
            c.contains("mp3") || ct.contains("mp3") -> "mp3"
            c.contains("ogg") || ct.contains("ogg") -> "ogg"
            c.contains("wav") || ct.contains("wav") -> "wav"
            else -> "aac"
        }
    }

    fun close() {
        pollJob?.cancel()
        val h = handle ?: return
        lib?.sfy_audio_free(h)
    }
}
