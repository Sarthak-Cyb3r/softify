package com.softify.data.resolvers

import com.softify.core.model.StreamInfo
import com.softify.core.model.Track
import com.softify.core.network.HttpClientFactory
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class YtMusicResolver(
    private val http: HttpClient,
    private val ytDlp: YtDlpDesktopResolver = YtDlpDesktopResolver(),
) {
    suspend fun search(query: String, limit: Int = 15): List<Track> = runCatching {
        val body = buildJsonObject {
            put(
                "context",
                buildJsonObject {
                    put(
                        "client",
                        buildJsonObject {
                            put("clientName", "WEB_REMIX")
                            put("clientVersion", "1.20260707.12.00")
                            put("hl", "en")
                            put("gl", "US")
                        },
                    )
                },
            )
            put("query", query)
            put("params", "EgWKAQIIAWoKEAMQBBAJEAoQBQ==")
        }
        val text = http.post("https://music.youtube.com/youtubei/v1/search?prettyPrint=false") {
            contentType(ContentType.Application.Json)
            header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/128.0.0.0 Safari/537.36")
            setBody(body.toString())
        }.bodyAsText()
        val root = HttpClientFactory.json.parseToJsonElement(text)
        parseSearchTracks(root, limit)
    }.getOrDefault(emptyList())

    suspend fun resolveStream(track: Track): StreamInfo? {
        val vid = track.videoId ?: search("${track.title} ${track.artist}", limit = 5)
            .firstOrNull()?.videoId ?: return null
        return ytDlp.resolve(vid)
    }

    private fun parseSearchTracks(root: JsonElement, limit: Int): List<Track> {
        val items = mutableListOf<JsonObject>()
        collectRenderers(root, items)
        val out = mutableListOf<Track>()
        for (mr in items) {
            if (out.size >= limit) break
            val vid = mr["playlistItemData"]?.jsonObject?.get("videoId")?.jsonPrimitive?.content
                ?: continue
            val cols = mr["flexColumns"]?.jsonArray ?: continue
            val title = extractRuns(cols.getOrNull(0)) ?: continue
            val meta = extractRuns(cols.getOrNull(1)) ?: ""
            val parts = meta.split(" • ").map { it.trim() }.filter { it.isNotEmpty() }
            val artist = parts.firstOrNull() ?: "Unknown"
            val durMs = parts.lastOrNull()?.let(::parseDurationMs) ?: 0L
            val album = if (parts.size >= 3) parts[1] else null
            val cover = mr["thumbnail"]?.jsonObject
                ?.get("musicThumbnailRenderer")?.jsonObject
                ?.get("thumbnail")?.jsonObject
                ?.get("thumbnails")?.jsonArray
                ?.lastOrNull()?.jsonObject
                ?.get("url")?.jsonPrimitive?.content
            out.add(
                Track(
                    id = "ytm_$vid",
                    sourceId = "ytm_$vid",
                    title = title,
                    artist = artist,
                    album = album,
                    durationMs = durMs,
                    coverUrl = cover,
                ),
            )
        }
        return out
    }

    private fun collectRenderers(el: JsonElement, out: MutableList<JsonObject>) {
        when (el) {
            is JsonObject -> {
                el["musicResponsiveListItemRenderer"]?.jsonObject?.let(out::add)
                el.values.forEach { collectRenderers(it, out) }
            }
            is JsonArray -> el.forEach { collectRenderers(it, out) }
            else -> Unit
        }
    }

    private fun extractRuns(col: JsonElement?): String? {
        val runs = col?.jsonObject
            ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
            ?.get("text")?.jsonObject
            ?.get("runs")?.jsonArray ?: return null
        return runs.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.content }.joinToString("")
            .trim().ifEmpty { null }
    }

    private fun parseDurationMs(s: String): Long? {
        val p = s.split(":").mapNotNull { it.toLongOrNull() }
        return when (p.size) {
            2 -> (p[0] * 60 + p[1]) * 1000
            3 -> (p[0] * 3600 + p[1] * 60 + p[2]) * 1000
            else -> null
        }
    }
}
