package com.softify.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ReverbPreset(val mixPct: Int, val roomPct: Int, val dampPct: Int) {
    ROOM(40, 45, 55),
    STUDIO(32, 35, 65),
    BATHROOM(68, 70, 30),
    HALL(75, 88, 40),
}

@Serializable
enum class EightDPreset(val speedHz: Float, val depthPct: Int) {
    CHILL(0.10f, 65),
    BALANCED(0.18f, 82),
    EXTREME(0.32f, 100),
}

@Serializable
data class AudioLabConfig(
    val eqEnabled: Boolean = true,
    val eqBandsDb: List<Float> = List(10) { 0f },
    val preampDb: Float = 0f,
    val widening3dEnabled: Boolean = false,
    val eightDEnabled: Boolean = false,
    val eightDPreset: EightDPreset = EightDPreset.BALANCED,
    val reverbEnabled: Boolean = false,
    val reverbPreset: ReverbPreset = ReverbPreset.ROOM,
    val reverbMixPct: Int = 45,
    val monoEnabled: Boolean = false,
    val bitPerfect: Boolean = false,
    val loudnessContour: Boolean = false,
    val loudnessNorm: Boolean = false,
    val crossfeedEnabled: Boolean = false,
    val crossfeedPct: Int = 30,
    val pitchSemitones: Float = 0f,
    val gapless: Boolean = true,
    val crossfadeMs: Int = 0,
    val vocalMode: Int = 0,
    val vocalLevelPct: Int = 100,
    val instrumentalLevelPct: Int = 100,
)
