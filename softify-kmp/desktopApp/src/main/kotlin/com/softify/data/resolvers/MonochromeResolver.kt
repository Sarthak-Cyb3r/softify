package com.softify.data.resolvers

import com.softify.core.model.StreamInfo
import com.softify.core.model.Track
import com.softify.core.network.HttpClientFactory
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Queries user-configured Monochrome FLAC operator servers before JioSaavn / YT Music.
 */
class MonochromeResolver(
    private val http: HttpClient,
    private val serversProvider: () -> List<String>,
) {
    suspend fun resolve(track: Track): StreamInfo? {
        val servers = serversProvider()
        if (servers.isEmpty()) return null
        val q = URLEncoder.encode("${track.title} ${track.artist.split(',').first()}", StandardCharsets.UTF_8)
        for (base in servers) {
            val cleanBase = base.trimEnd('/')
            val info = runCatching {
                val searchRaw = http.get("$cleanBase/search/?s=$q").bodyAsText()
                val items = HttpClientFactory.json.parseToJsonElement(searchRaw)
                    .jsonObject["data"]?.jsonObject?.get("items")?.jsonArray ?: return@runCatching null
                val firstId = items.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.content
                    ?: return@runCatching null
                val trackRaw = http.get("$cleanBase/track/?id=$firstId&quality=LOSSLESS").bodyAsText()
                val data = HttpClientFactory.json.parseToJsonElement(trackRaw).jsonObject["data"]?.jsonObject
                    ?: return@runCatching null
                val url = data["manifest"]?.jsonPrimitive?.content
                    ?: data["url"]?.jsonPrimitive?.content
                    ?: return@runCatching null
                if (!url.startsWith("http")) return@runCatching null
                StreamInfo(
                    url = url,
                    container = "flac",
                    codec = "flac",
                    bitrateBps = 1_411_000,
                    providerName = "monochrome_flac",
                )
            }.getOrNull()
            if (info != null) return info
        }
        return null
    }
}
