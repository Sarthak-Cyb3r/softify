package com.softify.core.native

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.io.File

/**
 * Direct JNA binding to the existing Rust workspace library `libsoftify_capi.so`.
 * Signatures match `crates/sfy-capi/src/lib.rs` and `backend_api.rs` byte-for-byte.
 */
interface SoftifyNativeLibrary : Library {
    fun sfy_audio_init(): Pointer?
    fun sfy_audio_free(handle: Pointer)
    fun sfy_audio_free_string(ptr: Pointer)

    fun sfy_audio_load_url(
        handle: Pointer,
        url: String,
        headersJson: String,
        codecHint: String,
        durationMs: Long,
    ): Int

    fun sfy_audio_queue_next_url(
        handle: Pointer,
        url: String,
        headersJson: String,
        codecHint: String,
        durationMs: Long,
    ): Int

    fun sfy_audio_clear_next(handle: Pointer): Int
    fun sfy_audio_pause(handle: Pointer): Int
    fun sfy_audio_resume(handle: Pointer): Int
    fun sfy_audio_stop(handle: Pointer): Int
    fun sfy_audio_seek(handle: Pointer, positionMs: Long): Int
    fun sfy_audio_set_volume(handle: Pointer, volume: Float): Int
    fun sfy_audio_get_snapshot_json(handle: Pointer): Pointer?
    fun sfy_audio_get_telemetry_json(handle: Pointer): Pointer?

    fun sfy_audio_set_eq_enabled(handle: Pointer, enabled: Boolean): Int
    fun sfy_audio_set_eq_bands(
        handle: Pointer,
        gainsPtr: FloatArray,
        len: Long,
        preampDb: Float,
    ): Int

    fun sfy_audio_set_lab_config(
        handle: Pointer,
        bitPerfect: Boolean,
        preampDb: Float,
        loudnessContour: Boolean,
        loudnessNorm: Boolean,
        crossfeedEnabled: Boolean,
        crossfeedPct: Int,
        pitchSemitones: Float,
    ): Int

    fun sfy_audio_set_spatial_config(
        handle: Pointer,
        wideningEnabled: Boolean,
        eightDEnabled: Boolean,
        eightDSpeedHz: Float,
        eightDDepthPct: Int,
        reverbEnabled: Boolean,
        reverbMixPct: Int,
        reverbRoomPct: Int,
        reverbDampPct: Int,
        monoEnabled: Boolean,
    ): Int

    fun sfy_audio_set_vocal_separator(
        handle: Pointer,
        mode: Int,
        vocalLevelPct: Int,
        instrumentalLevelPct: Int,
    ): Int

    fun sfy_audio_set_mix_config(handle: Pointer, gapless: Boolean, crossfadeMs: Int): Int

    fun sfy_match_track_score(
        targetTitle: String,
        targetArtist: String,
        targetDurMs: Long,
        targetAlbum: String,
        targetIsrc: String,
        candTitle: String,
        candArtist: String,
        candDurMs: Long,
        candAlbum: String,
        candIsrc: String,
    ): Float

    fun sfy_client_health_order_json(clientsJson: String): Pointer?
    fun sfy_client_health_record(
        client: String,
        success: Boolean,
        latencyMs: Long,
        loginRequired: Boolean,
    ): Int

    companion object {
        fun tryLoad(): SoftifyNativeLibrary? {
            val candidates = listOf(
                File("lib/libsoftify_capi.so").absolutePath,
                File(System.getProperty("user.home"), ".local/share/softify/lib/libsoftify_capi.so").absolutePath,
                File("../target/release/libsoftify_capi.so").absolutePath,
                "softify_capi",
            )
            for (path in candidates) {
                try {
                    if (path.contains("/") && !File(path).exists()) continue
                    return Native.load(path, SoftifyNativeLibrary::class.java)
                } catch (_: Throwable) {
                }
            }
            return null
        }
    }
}
