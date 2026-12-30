package com.softify.data.lyrics

import com.softify.core.model.LyricLine
import com.softify.core.model.SyncedLyrics
import com.softify.core.model.Track
import com.softify.core.network.HttpClientFactory
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class LrcLibProvider(private val http: HttpClient) {
    private val lrcRegex = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?](.*)""")

    suspend fun fetch(track: Track): SyncedLyrics? = runCatching {
        val artist = track.artist.split(',', '&', '/').firstOrNull()?.trim().orEmpty()
        val qTitle = URLEncoder.encode(track.title, StandardCharsets.UTF_8)
        val qArtist = URLEncoder.encode(artist, StandardCharsets.UTF_8)
        val url = "https://lrclib.net/api/search?track_name=$qTitle&artist_name=$qArtist"
        val raw = http.get(url) { header("User-Agent", "Softify-KMP/5.1") }.bodyAsText()
        val arr = HttpClientFactory.json.parseToJsonElement(raw).jsonArray
        val targetSec = track.durationMs / 1000.0

        var plainFallback: SyncedLyrics? = null
        for (el in arr) {
            val obj = el.jsonObject
            val durSec = obj["duration"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
            if (targetSec > 30.0 && durSec > 0.0 && kotlin.math.abs(durSec - targetSec) > 25.0) {
                continue
            }
            val synced = obj["syncedLyrics"]?.jsonPrimitive?.content?.trim()
            val plain = obj["plainLyrics"]?.jsonPrimitive?.content?.trim()
            if (!synced.isNullOrEmpty()) {
                val lines = parseLrc(synced)
                if (lines.isNotEmpty()) {
                    return@runCatching SyncedLyrics(
                        trackId = track.id,
                        lines = lines,
                        plainLyrics = plain,
                        rawLrc = synced,
                        isSynced = true,
                        providerName = "LRCLIB",
                    )
                }
            } else if (plainFallback == null && !plain.isNullOrEmpty()) {
                plainFallback = SyncedLyrics(
                    trackId = track.id,
                    lines = emptyList(),
                    plainLyrics = plain,
                    isSynced = false,
                    providerName = "LRCLIB (Plain)",
                )
            }
        }
        plainFallback
    }.getOrNull()

    fun parseLrc(raw: String): List<LyricLine> {
        val out = mutableListOf<LyricLine>()
        for (line in raw.lineSequence()) {
            val m = lrcRegex.matchEntire(line.trim()) ?: continue
            val min = m.groupValues[1].toLongOrNull() ?: continue
            val sec = m.groupValues[2].toLongOrNull() ?: continue
            val fracStr = m.groupValues[3]
            val ms = when (fracStr.length) {
                1 -> fracStr.toLong() * 100
                2 -> fracStr.toLong() * 10
                3 -> fracStr.toLong()
                else -> 0L
            }
            val text = m.groupValues[4].trim()
            if (text.isNotEmpty()) {
                out.add(LyricLine(timestampMs = (min * 60 + sec) * 1000 + ms, text = text))
            }
        }
        return out.sortedBy { it.timestampMs }
    }
}
