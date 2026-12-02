package com.softify.shared.network

import com.softify.shared.domain.SyncedLyrics
import com.softify.shared.domain.Track
import com.softify.shared.engine.SoftifyCoreService
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class CompositeLyricsProvider(
    private val core: SoftifyCoreService,
    private val client: HttpClient = createSoftifyHttpClient(),
) {
    private val cache = mutableMapOf<String, SyncedLyrics?>()

    suspend fun fetchLyrics(track: Track): SyncedLyrics? {
        cache[track.id]?.let { return it }

        val resolved = fetchBetterLyricsTtml(track)
            ?: fetchLrclib(track)
            ?: fetchKugou(track)
            ?: return null

        if (cache.size >= 150) {
            cache.keys.firstOrNull()?.let { cache.remove(it) }
        }
        cache[track.id] = resolved
        return resolved
    }

    private suspend fun fetchBetterLyricsTtml(track: Track): SyncedLyrics? {
        val raw = runCatching {
            client.get("https://lyrics-api.boidu.dev/getLyrics") {
                parameter("s", track.title)
                parameter("a", track.artist)
                parameter("al", track.album.orEmpty())
                parameter("d", (track.durationMs / 1000).toString())
            }.bodyAsText()
        }.getOrNull() ?: return null

        val ttml = runCatching {
            SoftifyJson.parseToJsonElement(raw).jsonObject["ttml"]?.jsonPrimitive?.contentOrNull
        }.getOrNull() ?: return null

        if (ttml.isBlank()) return null
        val parsed = core.parseTtmlLyrics(track.id, ttml)
        return parsed.takeIf { it.lines.isNotEmpty() }
    }

    private suspend fun fetchLrclib(track: Track): SyncedLyrics? {
        val raw = runCatching {
            client.get("https://lrclib.net/api/get") {
                parameter("track_name", track.title)
                parameter("artist_name", track.artist)
                if (track.durationMs > 0) {
                    parameter("duration", (track.durationMs / 1000).toString())
                }
            }.bodyAsText()
        }.getOrNull() ?: return null

        val obj = runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val synced = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull
        if (!synced.isNullOrBlank()) {
            val parsed = core.parseLrcLyrics(track.id, synced)
            if (parsed.lines.isNotEmpty()) return parsed
        }
        val plain = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull ?: return null
        if (plain.isBlank()) return null
        return SyncedLyrics(
            trackId = track.id,
            lines = emptyList(),
            rawLrc = "",
            plainLyrics = plain,
            syncType = "UNSYNCED",
            providerName = "LRCLIB",
        )
    }

    private suspend fun fetchKugou(track: Track): SyncedLyrics? {
        val raw = runCatching {
            client.get("https://lyrics.kugou.com/search") {
                parameter("ver", "1")
                parameter("man", "yes")
                parameter("client", "pc")
                parameter("keyword", "${track.artist} - ${track.title}")
                parameter("duration", track.durationMs.toString())
            }.bodyAsText()
        }.getOrNull() ?: return null

        val candidates = runCatching {
            SoftifyJson.parseToJsonElement(raw).jsonObject["candidates"]?.jsonArray
        }.getOrNull() ?: return null
        val first = candidates.firstOrNull()?.jsonObject ?: return null
        val id = first["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val accesskey = first["accesskey"]?.jsonPrimitive?.contentOrNull ?: return null

        val dlRaw = runCatching {
            client.get("https://lyrics.kugou.com/download") {
                parameter("ver", "1")
                parameter("client", "pc")
                parameter("id", id)
                parameter("accesskey", accesskey)
                parameter("fmt", "lrc")
                parameter("charset", "utf8")
            }.bodyAsText()
        }.getOrNull() ?: return null

        val contentB64 = runCatching {
            SoftifyJson.parseToJsonElement(dlRaw).jsonObject["content"]?.jsonPrimitive?.contentOrNull
        }.getOrNull() ?: return null

        val decoded = decodeBase64Utf8(contentB64)
        if (decoded.isBlank()) return null
        val parsed = core.parseLrcLyrics(track.id, decoded)
        return parsed.takeIf { it.lines.isNotEmpty() }?.copy(providerName = "Kugou")
    }
}

expect fun decodeBase64Utf8(b64: String): String
