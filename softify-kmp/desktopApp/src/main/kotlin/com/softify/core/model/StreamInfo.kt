package com.softify.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class AudioQualityPreset {
    LOW,
    STANDARD,
    HIGH,
}

@Serializable
data class StreamInfo(
    val url: String,
    val container: String,
    val codec: String,
    val bitrateBps: Int,
    val providerName: String,
    val headers: Map<String, String> = emptyMap(),
    val expiresAtEpochMs: Long = System.currentTimeMillis() + 4 * 3600_000L,
) {
    val isExpired: Boolean
        get() = System.currentTimeMillis() >= expiresAtEpochMs - 60_000L
}
