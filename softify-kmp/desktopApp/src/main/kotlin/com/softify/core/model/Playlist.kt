package com.softify.core.model

import kotlinx.serialization.Serializable

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val coverUrl: String? = null,
    val trackIds: List<String> = emptyList(),
)

enum class RepeatMode {
    OFF,
    ALL,
    ONE,
}
