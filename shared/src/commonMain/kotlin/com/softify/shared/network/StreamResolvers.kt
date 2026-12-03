package com.softify.shared.network

import com.softify.shared.db.currentTimeMs
import com.softify.shared.domain.AudioQualityPreset
import com.softify.shared.domain.StreamInfo
import com.softify.shared.domain.Track
import com.softify.shared.engine.SoftifyCoreService
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

interface StreamResolver {
    suspend fun searchTracks(query: String, limit: Int = 20): List<Track> = emptyList()

    suspend fun resolve(
        track: Track,
        quality: AudioQualityPreset = AudioQualityPreset.STANDARD,
        forceFresh: Boolean = false,
    ): StreamInfo
}

class SaavnStreamResolver(
    private val core: SoftifyCoreService,
    private val client: HttpClient = createSoftifyHttpClient(),
) : StreamResolver {
    private val cache = mutableMapOf<String, StreamInfo>()

    override suspend fun searchTracks(query: String, limit: Int): List<Track> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val fetchCount = (limit * 2).coerceIn(25, 45)
        val raw = client.get("https://www.jiosaavn.com/api.php") {
            parameter("__call", "search.getResults")
            parameter("_format", "json")
            parameter("_marker", "0")
            parameter("n", fetchCount.toString())
            parameter("q", trimmed)
            header("User-Agent", DESKTOP_UA)
        }.bodyAsText()

        val results = runCatching {
            SoftifyJson.parseToJsonElement(raw).jsonObject["results"]?.jsonArray
        }.getOrNull() ?: return emptyList()

        return results.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val title = decodeHtmlEntities(obj["song"]?.jsonPrimitive?.contentOrNull.orEmpty())
                .ifBlank { return@mapNotNull null }
            val moreInfo = obj["more_info"] as? JsonObject
            val primaryArtists = obj["primary_artists"]?.jsonPrimitive?.contentOrNull
                ?: moreInfo?.get("singers")?.jsonPrimitive?.contentOrNull
                ?: obj["singers"]?.jsonPrimitive?.contentOrNull
                ?: "Unknown Artist"
            val album = obj["album"]?.jsonPrimitive?.contentOrNull
                ?.let(::decodeHtmlEntities)
                ?.takeIf { it.isNotBlank() }
            val durationSec = obj["duration"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            val imageUrl = obj["image"]?.jsonPrimitive?.contentOrNull
                ?.replace("150x150", "500x500")
                ?.replace("http://", "https://")

            Track(
                id = "saavn_$id",
                sourceId = "saavn_$id",
                title = title,
                artist = decodeHtmlEntities(primaryArtists),
                album = album,
                durationMs = durationSec * 1000L,
                coverUrl = imageUrl,
            )
        }
    }

    override suspend fun resolve(
        track: Track,
        quality: AudioQualityPreset,
        forceFresh: Boolean,
    ): StreamInfo {
        val cacheKey = "${track.sourceId}_${quality.name}"
        val now = currentTimeMs()
        if (!forceFresh) {
            cache[cacheKey]?.takeIf { it.expiresAtMs > now }?.let { return it }
        }

        val pid = if (track.sourceId.startsWith("saavn_")) {
            track.sourceId.removePrefix("saavn_").trim()
        } else {
            findBestMatchingPid(track) ?: error("No JioSaavn PID found for ${track.title}")
        }

        val detailRaw = client.get("https://www.jiosaavn.com/api.php") {
            parameter("__call", "song.getDetails")
            parameter("cc", "in")
            parameter("_marker", "0")
            parameter("_format", "json")
            parameter("pids", pid)
            header("User-Agent", DESKTOP_UA)
        }.bodyAsText()

        val root = SoftifyJson.parseToJsonElement(detailRaw).jsonObject
        val songObj = (root[pid] as? JsonObject)
            ?: (root["songs"] as? JsonArray)?.firstOrNull()?.jsonObject
            ?: error("JioSaavn song details missing for PID $pid")

        val encryptedUrl = songObj["encrypted_media_url"]?.jsonPrimitive?.contentOrNull
            ?: error("Missing encrypted_media_url for PID $pid")

        val bitrateKbps = when (quality) {
            AudioQualityPreset.LOW -> 96
            AudioQualityPreset.STANDARD -> 160
            AudioQualityPreset.HIGH, AudioQualityPreset.LOSSLESS -> 320
        }
        val decryptedUrl = core.decryptSaavnStreamUrl(encryptedUrl, bitrateKbps)
        require(decryptedUrl.startsWith("http")) { "Failed to decrypt JioSaavn media URL" }

        val info = StreamInfo(
            url = decryptedUrl,
            container = "mp4",
            bitrate = bitrateKbps * 1000,
            codec = "mp4a.40.2",
            expiresAtMs = now + 4 * 60 * 60 * 1000L,
            providerName = "jiosaavn_rust_des",
        )
        cache[cacheKey] = info
        return info
    }

    private suspend fun findBestMatchingPid(track: Track): String? {
        val query = "${track.title} ${track.artist}".trim()
        val raw = client.get("https://www.jiosaavn.com/api.php") {
            parameter("__call", "search.getResults")
            parameter("_format", "json")
            parameter("_marker", "0")
            parameter("n", "5")
            parameter("q", query)
            header("User-Agent", DESKTOP_UA)
        }.bodyAsText()
        val results = SoftifyJson.parseToJsonElement(raw).jsonObject["results"]?.jsonArray ?: return null
        val normTitle = core.normalizeText(track.title)
        for (item in results) {
            val obj = item.jsonObject
            val candidateTitle = core.normalizeText(obj["song"]?.jsonPrimitive?.contentOrNull.orEmpty())
            val id = obj["id"]?.jsonPrimitive?.contentOrNull
            if (id != null && (candidateTitle == normTitle || results.firstOrNull() == item)) {
                return id
            }
        }
        return results.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
    }

    private fun decodeHtmlEntities(input: String): String =
        input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")

    companion object {
        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }
}

class PipedStreamResolver(
    private val client: HttpClient = createSoftifyHttpClient(),
    private val instances: List<String> = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.tokhmi.xyz",
        "https://pipedapi.moomoo.me",
    ),
) : StreamResolver {
    override suspend fun searchTracks(query: String, limit: Int): List<Track> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        for (base in instances) {
            val raw = runCatching {
                client.get("$base/search") {
                    parameter("q", trimmed)
                    parameter("filter", "music_songs")
                }.bodyAsText()
            }.getOrNull() ?: continue
            val items = runCatching {
                SoftifyJson.parseToJsonElement(raw).jsonObject["items"]?.jsonArray
            }.getOrNull() ?: continue

            val mapped = items.take(limit).mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val url = obj["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val videoId = url.substringAfter("v=").substringBefore('&').takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val artist = obj["uploaderName"]?.jsonPrimitive?.contentOrNull ?: "Unknown Artist"
                val durSec = obj["duration"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
                Track(
                    id = "yt_$videoId",
                    sourceId = "yt_$videoId",
                    title = title,
                    artist = artist,
                    durationMs = durSec * 1000L,
                    coverUrl = obj["thumbnail"]?.jsonPrimitive?.contentOrNull,
                )
            }
            if (mapped.isNotEmpty()) return mapped
        }
        return emptyList()
    }

    override suspend fun resolve(
        track: Track,
        quality: AudioQualityPreset,
        forceFresh: Boolean,
    ): StreamInfo {
        val videoId = track.sourceId.removePrefix("yt_").trim()
        val now = currentTimeMs()
        for (base in instances) {
            val raw = runCatching {
                client.get("$base/streams/$videoId").bodyAsText()
            }.getOrNull() ?: continue

            val json = runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: continue
            val audioStreams = json["audioStreams"]?.jsonArray ?: continue
            val best = audioStreams.maxByOrNull {
                it.jsonObject["bitrate"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            }?.jsonObject ?: continue

            val url = best["url"]?.jsonPrimitive?.contentOrNull ?: continue
            val bitrate = best["bitrate"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 128_000
            val codec = best["codec"]?.jsonPrimitive?.contentOrNull ?: "mp4a.40.2"
            return StreamInfo(
                url = url,
                container = if (codec.contains("opus")) "webm" else "m4a",
                bitrate = bitrate,
                codec = codec,
                expiresAtMs = now + 5 * 60 * 60 * 1000L,
                providerName = "piped",
            )
        }
        error("No Piped instance resolved stream for $videoId")
    }
}

class HybridStreamResolver(
    private val saavn: SaavnStreamResolver,
    private val piped: PipedStreamResolver = PipedStreamResolver(),
) : StreamResolver {
    override suspend fun searchTracks(query: String, limit: Int): List<Track> {
        val saavnResults = runCatching { saavn.searchTracks(query, limit) }.getOrDefault(emptyList())
        if (saavnResults.isNotEmpty()) return saavnResults
        return runCatching { piped.searchTracks(query, limit) }.getOrDefault(emptyList())
    }

    override suspend fun resolve(
        track: Track,
        quality: AudioQualityPreset,
        forceFresh: Boolean,
    ): StreamInfo {
        return if (track.sourceId.startsWith("yt_")) {
            runCatching { piped.resolve(track, quality, forceFresh) }
                .getOrElse { saavn.resolve(track, quality, forceFresh) }
        } else {
            runCatching { saavn.resolve(track, quality, forceFresh) }
                .getOrElse { piped.resolve(track, quality, forceFresh) }
        }
    }
}
