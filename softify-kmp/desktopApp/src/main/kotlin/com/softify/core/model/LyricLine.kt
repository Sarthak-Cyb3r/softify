package com.softify.core.model

import kotlinx.serialization.Serializable

@Serializable
data class LyricLine(
    val timestampMs: Long,
    val text: String,
    val endMs: Long? = null,
)

@Serializable
data class SyncedLyrics(
    val trackId: String,
    val lines: List<LyricLine> = emptyList(),
    val plainLyrics: String? = null,
    val rawLrc: String? = null,
    val isSynced: Boolean = false,
    val providerName: String = "",
)
