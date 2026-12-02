package com.softify.shared.network

import com.softify.shared.domain.DeviceSyncResult
import com.softify.shared.domain.ImportedPlaylistData
import com.softify.shared.domain.ReleaseInfo
import com.softify.shared.domain.Track
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class SpotifyImporter(
    private val client: HttpClient = createSoftifyHttpClient(),
) {
    suspend fun importPlaylist(playlistUrl: String): ImportedPlaylistData {
        val playlistId = Regex("playlist/([a-zA-Z0-9]+)").find(playlistUrl)?.groupValues?.get(1)
            ?: error("Invalid Spotify playlist URL")
        val html = client.get("https://open.spotify.com/embed/playlist/$playlistId") {
            header("User-Agent", "Mozilla/5.0")
        }.bodyAsText()

        val nextDataMatch = Regex("<script id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL)
            .find(html)
            ?.groupValues
            ?.get(1)
            ?: error("Unable to extract Spotify embed payload")

        val root = SoftifyJson.parseToJsonElement(nextDataMatch).jsonObject
        val entity = root["props"]?.jsonObject
            ?.get("pageProps")?.jsonObject
            ?.get("state")?.jsonObject
            ?.get("data")?.jsonObject
            ?.get("entity")?.jsonObject
            ?: error("Spotify embed entity missing")

        val title = entity["name"]?.jsonPrimitive?.contentOrNull ?: "Imported Spotify Playlist"
        val trackList = entity["trackList"]?.jsonArray.orEmpty().mapIndexed { idx, elem ->
            val obj = elem.jsonObject
            val uri = obj["uri"]?.jsonPrimitive?.contentOrNull ?: "sp_$idx"
            Track(
                id = "sp_${uri.substringAfterLast(':')}",
                sourceId = "sp_${uri.substringAfterLast(':')}",
                title = obj["title"]?.jsonPrimitive?.contentOrNull ?: "Unknown Track",
                artist = obj["subtitle"]?.jsonPrimitive?.contentOrNull ?: "Unknown Artist",
                durationMs = obj["duration"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
            )
        }
        return ImportedPlaylistData(title = title, tracks = trackList, sourceUrl = playlistUrl)
    }
}

class SoftifyConnectClient(
    private val baseUrl: String,
    private val client: HttpClient = createSoftifyHttpClient(),
) {
    suspend fun syncDevice(
        deviceId: String,
        platform: String,
        deviceModel: String,
        osVersion: String,
        appVersion: String,
    ): DeviceSyncResult {
        val payload = buildJsonObject {
            put("deviceId", deviceId)
            put("platform", platform)
            put("deviceModel", deviceModel)
            put("osVersion", osVersion)
            put("appVersion", appVersion)
        }
        val raw = client.post("${baseUrl.trimEnd('/')}/api/device/sync") {
            contentType(ContentType.Application.Json)
            setBody(payload.toString())
        }.bodyAsText()
        return SoftifyJson.decodeFromString(raw)
    }

    suspend fun checkStatus(deviceId: String): DeviceSyncResult {
        val raw = client.get("${baseUrl.trimEnd('/')}/api/device/status/$deviceId").bodyAsText()
        return SoftifyJson.decodeFromString(raw)
    }
}

class GithubUpdateChecker(
    private val repoOwner: String = "SarthakKumar08",
    private val repoName: String = "softify",
    private val client: HttpClient = createSoftifyHttpClient(),
) {
    suspend fun fetchLatestRelease(): ReleaseInfo? {
        val raw = runCatching {
            client.get("https://api.github.com/repos/$repoOwner/$repoName/releases/latest") {
                header("Accept", "application/vnd.github+json")
            }.bodyAsText()
        }.getOrNull() ?: return null
        val obj = runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val tag = obj["tag_name"]?.jsonPrimitive?.contentOrNull ?: return null
        val apkAsset = obj["assets"]?.jsonArray
            ?.firstOrNull {
                it.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.endsWith(".apk") == true
            }
            ?.jsonObject
            ?.get("browser_download_url")
            ?.jsonPrimitive
            ?.contentOrNull
        return ReleaseInfo(
            tag = tag,
            name = obj["name"]?.jsonPrimitive?.contentOrNull ?: tag,
            body = obj["body"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            downloadUrl = apkAsset,
        )
    }
}
