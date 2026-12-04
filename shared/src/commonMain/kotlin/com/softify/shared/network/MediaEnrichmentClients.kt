package com.softify.shared.network

import com.softify.shared.db.currentTimeMs
import com.softify.shared.domain.Track
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Parameters
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.random.Random

@Serializable
data class ShazamRecognitionResult(
    val title: String,
    val artist: String,
    val album: String? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
    @SerialName("shazam_key") val shazamKey: String? = null,
    val isrc: String? = null,
    val genres: List<String> = emptyList(),
    @SerialName("apple_music_url") val appleMusicUrl: String? = null,
    @SerialName("spotify_uri") val spotifyUri: String? = null,
) {
    fun toTrack(): Track {
        val id = shazamKey?.let { "shazam_$it" }
            ?: "shazam_${artist.lowercase().trim()}_${title.lowercase().trim()}".replace(Regex("\\s+"), "_")
        return Track(
            id = id,
            sourceId = id,
            title = title,
            artist = artist,
            album = album,
            coverUrl = coverUrl,
        )
    }
}

class ShazamRecognitionClient(
    private val client: HttpClient = createSoftifyHttpClient(),
    private val maxRetries: Int = DEFAULT_MAX_RETRIES,
    private val initialBackoffMs: Long = DEFAULT_INITIAL_BACKOFF_MS,
) {
    private data class CacheEntry(
        val value: ShazamRecognitionResult?,
        val expiresAtMs: Long,
    )

    private val cache = LinkedHashMap<String, CacheEntry>()

    suspend fun recognize(
        signatureUri: String,
        sampleDurationMs: Long = 5_000L,
        deviceId: String? = null,
        timezone: String = "UTC",
    ): ShazamRecognitionResult? {
        if (signatureUri.isBlank()) return null

        val normalizedUri = if (signatureUri.startsWith("data:")) {
            signatureUri
        } else {
            "data:audio/vnd.shazam.sig;base64,$signatureUri"
        }

        val now = currentTimeMs()
        val cacheKey = "${normalizedUri.hashCode()}:$sampleDurationMs"
        cache[cacheKey]?.let { entry ->
            if (entry.expiresAtMs > now) return entry.value
            cache.remove(cacheKey)
        }

        val deviceUuid = deviceId ?: generateUuidV4()
        val sampleUuid = generateUuidV4()
        val url = "https://amp.shazam.com/discovery/v5/en/US/android/-/tag/$deviceUuid/$sampleUuid"

        val payload = buildJsonObject {
            putJsonObject("signature") {
                put("uri", normalizedUri)
                put("samplems", sampleDurationMs.coerceAtLeast(1_000L))
            }
            put("timestamp", now)
            put("timezone", timezone)
            putJsonObject("geolocation") {
                put("altitude", 300)
                put("latitude", 45)
                put("longitude", 2)
            }
        }.toString()

        var attempt = 0
        var backoffMs = initialBackoffMs
        var responseBody: String? = null

        while (attempt <= maxRetries) {
            val response = runCatching {
                client.post(url) {
                    parameter("sync", "true")
                    parameter("webv3", "true")
                    parameter("sampling", "true")
                    parameter("connected", "")
                    parameter("shazamapiversion", "v3")
                    parameter("sharehub", "true")
                    parameter("hubv5minorversion", "v5.1")
                    parameter("hidelb", "true")
                    parameter("video", "v3")
                    header("User-Agent", SHAZAM_USER_AGENT)
                    contentType(ContentType.Application.Json)
                    setBody(payload)
                }
            }.getOrNull() ?: return null

            if (response.status.value == 429) {
                if (attempt == maxRetries) return null
                val retryAfterSec = response.headers["Retry-After"]?.toLongOrNull()
                val delayMs = if (retryAfterSec != null && retryAfterSec > 0L) {
                    (retryAfterSec * 1_000L).coerceAtMost(MAX_BACKOFF_MS)
                } else {
                    backoffMs.coerceAtMost(MAX_BACKOFF_MS)
                }
                delay(delayMs)
                backoffMs *= 2L
                attempt++
                continue
            }

            if (!response.status.isSuccess()) return null
            responseBody = runCatching { response.bodyAsText() }.getOrNull()
            break
        }

        val result = responseBody?.let(::parseShazamResponse)
        putCache(cacheKey, result, currentTimeMs() + CACHE_TTL_MS)
        return result
    }

    private fun putCache(key: String, value: ShazamRecognitionResult?, expiresAtMs: Long) {
        if (cache.size >= MAX_CACHE_SIZE) {
            val expired = cache.entries.filter { it.value.expiresAtMs <= currentTimeMs() }.map { it.key }
            expired.forEach { cache.remove(it) }
            if (cache.size >= MAX_CACHE_SIZE) {
                cache.keys.firstOrNull()?.let { cache.remove(it) }
            }
        }
        cache[key] = CacheEntry(value = value, expiresAtMs = expiresAtMs)
    }

    private fun parseShazamResponse(raw: String): ShazamRecognitionResult? {
        val root = runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val matches = root["matches"]?.jsonArray
        if (matches.isNullOrEmpty()) return null

        val trackObj = root["track"]?.jsonObject ?: return null
        val title = trackObj["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val artist = trackObj["subtitle"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: "Unknown Artist"
        val images = trackObj["images"]?.jsonObject
        val coverUrl = images?.get("coverarthq")?.jsonPrimitive?.contentOrNull
            ?: images?.get("coverart")?.jsonPrimitive?.contentOrNull

        var album: String? = null
        trackObj["sections"]?.jsonArray?.forEach { sectionElem ->
            val section = sectionElem as? JsonObject ?: return@forEach
            if (section["type"]?.jsonPrimitive?.contentOrNull == "SONG") {
                section["metadata"]?.jsonArray?.forEach { metaElem ->
                    val meta = metaElem as? JsonObject ?: return@forEach
                    if (meta["title"]?.jsonPrimitive?.contentOrNull.equals("Album", ignoreCase = true)) {
                        album = meta["text"]?.jsonPrimitive?.contentOrNull
                    }
                }
            }
        }

        val primaryGenre = trackObj["genres"]?.jsonObject?.get("primary")?.jsonPrimitive?.contentOrNull
        val genres = listOfNotNull(primaryGenre)

        var appleMusicUrl: String? = null
        var spotifyUri: String? = null
        val hub = trackObj["hub"]?.jsonObject
        hub?.get("actions")?.jsonArray?.forEach { actionElem ->
            val action = actionElem as? JsonObject ?: return@forEach
            val uri = action["uri"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            if (appleMusicUrl == null && uri.contains("music.apple.com", ignoreCase = true)) {
                appleMusicUrl = uri
            }
        }
        hub?.get("providers")?.jsonArray?.forEach { provElem ->
            val prov = provElem as? JsonObject ?: return@forEach
            val type = prov["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
            prov["actions"]?.jsonArray?.forEach { actionElem ->
                val uri = (actionElem as? JsonObject)?.get("uri")?.jsonPrimitive?.contentOrNull ?: return@forEach
                if (type.equals("SPOTIFY", ignoreCase = true) && spotifyUri == null) {
                    spotifyUri = uri
                } else if (uri.contains("music.apple.com", ignoreCase = true) && appleMusicUrl == null) {
                    appleMusicUrl = uri
                }
            }
        }

        return ShazamRecognitionResult(
            title = title,
            artist = artist,
            album = album,
            coverUrl = coverUrl,
            shazamKey = trackObj["key"]?.jsonPrimitive?.contentOrNull,
            isrc = trackObj["isrc"]?.jsonPrimitive?.contentOrNull,
            genres = genres,
            appleMusicUrl = appleMusicUrl,
            spotifyUri = spotifyUri,
        )
    }

    private fun generateUuidV4(): String {
        val bytes = Random.nextBytes(16)
        bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x40).toByte()
        bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()
        val hex = bytes.joinToString("") { b ->
            val v = b.toInt() and 0xFF
            "${HEX_CHARS[v ushr 4]}${HEX_CHARS[v and 0x0F]}"
        }
        return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-" +
            "${hex.substring(16, 20)}-${hex.substring(20, 32)}"
    }

    companion object {
        private const val CACHE_TTL_MS = 5L * 60L * 1000L
        private const val MAX_CACHE_SIZE = 100
        private const val DEFAULT_MAX_RETRIES = 3
        private const val DEFAULT_INITIAL_BACKOFF_MS = 1_000L
        private const val MAX_BACKOFF_MS = 30_000L
        private const val SHAZAM_USER_AGENT = "Dalvik/2.1.0 (Linux; U; Android 13; Pixel 7)"
        private const val HEX_CHARS = "0123456789abcdef"
    }
}

@Serializable
data class LastFmSession(
    val username: String,
    val key: String,
    val subscriber: Int = 0,
)

class LastFmScrobblerClient(
    private val apiKey: String,
    private val apiSecret: String,
    private val client: HttpClient = createSoftifyHttpClient(),
    var sessionKey: String? = null,
) {
    suspend fun getMobileSession(username: String, password: String): LastFmSession? {
        if (apiKey.isBlank() || apiSecret.isBlank() || username.isBlank() || password.isBlank()) return null
        val params = mapOf(
            "method" to "auth.getMobileSession",
            "username" to username,
            "password" to password,
            "api_key" to apiKey,
        )
        val json = postSigned(params) ?: return null
        val sessionObj = json["session"]?.jsonObject ?: return null
        val name = sessionObj["name"]?.jsonPrimitive?.contentOrNull ?: username
        val key = sessionObj["key"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val subscriber = sessionObj["subscriber"]?.jsonPrimitive?.intOrNull ?: 0
        sessionKey = key
        return LastFmSession(username = name, key = key, subscriber = subscriber)
    }

    suspend fun updateNowPlaying(
        track: Track,
        sk: String = sessionKey.orEmpty(),
    ): Boolean {
        if (apiKey.isBlank() || apiSecret.isBlank() || sk.isBlank()) return false
        val params = buildMap {
            put("method", "track.updateNowPlaying")
            put("artist", track.artist)
            put("track", track.title)
            track.album?.takeIf { it.isNotBlank() }?.let { put("album", it) }
            if (track.durationMs > 0L) {
                put("duration", (track.durationMs / 1_000L).toString())
            }
            put("api_key", apiKey)
            put("sk", sk)
        }
        val json = postSigned(params) ?: return false
        return json["error"] == null
    }

    suspend fun scrobble(
        track: Track,
        timestampSeconds: Long = currentTimeMs() / 1_000L,
        sk: String = sessionKey.orEmpty(),
    ): Boolean {
        if (apiKey.isBlank() || apiSecret.isBlank() || sk.isBlank()) return false
        val params = buildMap {
            put("method", "track.scrobble")
            put("artist", track.artist)
            put("track", track.title)
            put("timestamp", timestampSeconds.toString())
            track.album?.takeIf { it.isNotBlank() }?.let { put("album", it) }
            if (track.durationMs > 0L) {
                put("duration", (track.durationMs / 1_000L).toString())
            }
            put("api_key", apiKey)
            put("sk", sk)
        }
        val json = postSigned(params) ?: return false
        return json["error"] == null && json["scrobbles"] != null
    }

    fun computeApiSig(params: Map<String, String>): String {
        val canonical = params.entries
            .filter { it.key != "format" && it.key != "callback" }
            .sortedBy { it.key }
            .joinToString("") { "${it.key}${it.value}" } + apiSecret
        return md5Hex(canonical)
    }

    private suspend fun postSigned(params: Map<String, String>): JsonObject? {
        val apiSig = computeApiSig(params)
        val formParams = Parameters.build {
            params.forEach { (k, v) -> append(k, v) }
            append("api_sig", apiSig)
            append("format", "json")
        }
        val response = runCatching {
            client.post(AUDIOSCROBBLER_ENDPOINT) {
                setBody(FormDataContent(formParams))
            }
        }.getOrNull() ?: return null

        val text = runCatching { response.bodyAsText() }.getOrNull() ?: return null
        return runCatching { SoftifyJson.parseToJsonElement(text).jsonObject }.getOrNull()
    }

    companion object {
        private const val AUDIOSCROBBLER_ENDPOINT = "https://ws.audioscrobbler.com/2.0/"
    }
}

class ListenBrainzClient(
    private val client: HttpClient = createSoftifyHttpClient(),
    var userToken: String? = null,
) {
    suspend fun validateToken(token: String = userToken.orEmpty()): Boolean {
        if (token.isBlank()) return false
        val raw = runCatching {
            client.get("$BASE_URL/1/validate-token") {
                header("Authorization", "Token $token")
            }.bodyAsText()
        }.getOrNull() ?: return false
        val obj = runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return false
        return obj["valid"]?.jsonPrimitive?.contentOrNull == "true"
    }

    suspend fun submitPlayingNow(
        track: Track,
        token: String = userToken.orEmpty(),
    ): Boolean {
        if (token.isBlank()) return false
        val body = buildJsonObject {
            put("listen_type", "playing_now")
            put("payload", buildJsonArray {
                add(buildTrackPayload(track, listenedAtSeconds = null))
            })
        }.toString()
        return postListens(body, token)
    }

    suspend fun submitListen(
        track: Track,
        listenedAtSeconds: Long = currentTimeMs() / 1_000L,
        token: String = userToken.orEmpty(),
    ): Boolean {
        if (token.isBlank()) return false
        val body = buildJsonObject {
            put("listen_type", "single")
            put("payload", buildJsonArray {
                add(buildTrackPayload(track, listenedAtSeconds = listenedAtSeconds))
            })
        }.toString()
        return postListens(body, token)
    }

    suspend fun submitListens(
        listens: List<Pair<Track, Long>>,
        token: String = userToken.orEmpty(),
    ): Boolean {
        if (token.isBlank() || listens.isEmpty()) return false
        val listenType = if (listens.size == 1) "single" else "import"
        val body = buildJsonObject {
            put("listen_type", listenType)
            put("payload", buildJsonArray {
                listens.forEach { (track, ts) ->
                    add(buildTrackPayload(track, listenedAtSeconds = ts))
                }
            })
        }.toString()
        return postListens(body, token)
    }

    private fun buildTrackPayload(track: Track, listenedAtSeconds: Long?): JsonObject = buildJsonObject {
        if (listenedAtSeconds != null) {
            put("listened_at", listenedAtSeconds)
        }
        putJsonObject("track_metadata") {
            put("artist_name", track.artist)
            put("track_name", track.title)
            track.album?.takeIf { it.isNotBlank() }?.let { put("release_name", it) }
            putJsonObject("additional_info") {
                put("media_player", "Softify")
                if (track.durationMs > 0L) {
                    put("duration_ms", track.durationMs)
                }
            }
        }
    }

    private suspend fun postListens(jsonBody: String, token: String): Boolean {
        val response = runCatching {
            client.post("$BASE_URL/1/submit-listens") {
                header("Authorization", "Token $token")
                contentType(ContentType.Application.Json)
                setBody(jsonBody)
            }
        }.getOrNull() ?: return false
        return response.status.isSuccess()
    }

    companion object {
        private const val BASE_URL = "https://api.listenbrainz.org"
    }
}

@Serializable
data class CanvasArtwork(
    @SerialName("video_url") val videoUrl: String,
    val source: String,
    @SerialName("is_hls") val isHls: Boolean = false,
    @SerialName("cover_url") val coverUrl: String? = null,
)

class CanvasArtworkClient(
    private val client: HttpClient = createSoftifyHttpClient(),
    private val monochromeBaseUrl: String = DEFAULT_MONOCHROME_BASE_URL,
) {
    private data class CacheEntry(
        val value: CanvasArtwork?,
        val expiresAtMs: Long,
    )

    private val cache = LinkedHashMap<String, CacheEntry>()

    suspend fun fetchCanvasArtwork(track: Track): CanvasArtwork? {
        val cacheKey = "${track.artist.lowercase().trim()}|${track.title.lowercase().trim()}"
        val now = currentTimeMs()
        cache[cacheKey]?.let { entry ->
            if (entry.expiresAtMs > now) return entry.value
            cache.remove(cacheKey)
        }

        val resolved = coroutineScope {
            val tidal = async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { fetchMonochromeTidalVideoCover(track) } }
            val apple = async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { fetchAppleMusicEditorialVideo(track) } }
            tidal.await() ?: apple.await()
        }

        putCache(cacheKey, resolved, currentTimeMs() + CACHE_TTL_MS)
        return resolved
    }

    private suspend fun fetchMonochromeTidalVideoCover(track: Track): CanvasArtwork? {
        val query = "${track.artist} ${track.title}".trim()
        if (query.isBlank()) return null

        val raw = runCatching {
            client.get("${monochromeBaseUrl.trimEnd('/')}/search/") {
                parameter("s", query)
            }.bodyAsText()
        }.getOrNull() ?: return null

        val root = runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val items = root["data"]?.jsonObject?.get("items")?.jsonArray
            ?: root["items"]?.jsonArray
            ?: root["tracks"]?.jsonObject?.get("items")?.jsonArray
            ?: return null

        for (elem in items) {
            val obj = elem as? JsonObject ?: continue
            val albumObj = obj["album"]?.jsonObject
            val videoCover = obj["videoCover"]?.jsonPrimitive?.contentOrNull
                ?: albumObj?.get("videoCover")?.jsonPrimitive?.contentOrNull
                ?: continue
            if (videoCover.isBlank()) continue

            val videoUrl = if (videoCover.startsWith("http", ignoreCase = true)) {
                videoCover
            } else {
                val path = videoCover.trim().replace('-', '/')
                "https://resources.tidal.com/videos/$path/1280x1280.mp4"
            }
            val coverId = albumObj?.get("cover")?.jsonPrimitive?.contentOrNull
            val coverUrl = coverId?.takeIf { it.isNotBlank() }?.let {
                "https://resources.tidal.com/images/${it.replace('-', '/')}/640x640.jpg"
            }
            return CanvasArtwork(
                videoUrl = videoUrl,
                source = "MonochromeTidal",
                isHls = videoUrl.contains(".m3u8", ignoreCase = true),
                coverUrl = coverUrl,
            )
        }
        return null
    }

    private suspend fun fetchAppleMusicEditorialVideo(track: Track): CanvasArtwork? {
        val query = "${track.artist} ${track.title}".trim()
        if (query.isBlank()) return null

        val searchRaw = runCatching {
            client.get("https://itunes.apple.com/search") {
                parameter("term", query)
                parameter("entity", "song")
                parameter("limit", "5")
            }.bodyAsText()
        }.getOrNull() ?: return null

        val results = runCatching {
            SoftifyJson.parseToJsonElement(searchRaw).jsonObject["results"]?.jsonArray
        }.getOrNull() ?: return null

        val match = results.firstOrNull()?.jsonObject ?: return null
        val albumUrl = match["collectionViewUrl"]?.jsonPrimitive?.contentOrNull
            ?: match["trackViewUrl"]?.jsonPrimitive?.contentOrNull
            ?: return null

        val html = runCatching {
            client.get(albumUrl) {
                header("User-Agent", APPLE_USER_AGENT)
            }.bodyAsText()
        }.getOrNull() ?: return null

        val serverDataJson = SERIALIZED_SERVER_DATA_REGEX.find(html)?.groupValues?.getOrNull(1)
        if (!serverDataJson.isNullOrBlank()) {
            val parsed = runCatching { SoftifyJson.parseToJsonElement(serverDataJson) }.getOrNull()
            val videoUrl = parsed?.let(::findEditorialVideoUrl)
            if (!videoUrl.isNullOrBlank()) {
                return CanvasArtwork(
                    videoUrl = videoUrl,
                    source = "AppleMusic",
                    isHls = videoUrl.contains(".m3u8", ignoreCase = true),
                    coverUrl = match["artworkUrl100"]?.jsonPrimitive?.contentOrNull
                        ?.replace("100x100bb", "600x600bb"),
                )
            }
        }

        val fallbackMatch = EDITORIAL_VIDEO_URL_REGEX.find(html)?.groupValues?.getOrNull(1)
        if (!fallbackMatch.isNullOrBlank()) {
            val cleaned = fallbackMatch.replace("\\/", "/")
            return CanvasArtwork(
                videoUrl = cleaned,
                source = "AppleMusic",
                isHls = cleaned.contains(".m3u8", ignoreCase = true),
                coverUrl = match["artworkUrl100"]?.jsonPrimitive?.contentOrNull
                    ?.replace("100x100bb", "600x600bb"),
            )
        }
        return null
    }

    private fun findEditorialVideoUrl(element: JsonElement): String? {
        when (element) {
            is JsonObject -> {
                element["editorialVideo"]?.jsonObject?.let { editorial ->
                    extractVideoFromEditorialObject(editorial)?.let { return it }
                }
                for (value in element.values) {
                    findEditorialVideoUrl(value)?.let { return it }
                }
            }
            is JsonArray -> {
                for (item in element) {
                    findEditorialVideoUrl(item)?.let { return it }
                }
            }
            else -> Unit
        }
        return null
    }

    private fun extractVideoFromEditorialObject(editorial: JsonObject): String? {
        val preferredKeys = listOf(
            "motionDetailSquare",
            "motionSquareVideo1x1",
            "motionDetailTall",
            "motionTallVideo3x4",
        )
        for (key in preferredKeys) {
            val variant = editorial[key]?.jsonObject ?: continue
            val url = variant["video"]?.jsonPrimitive?.contentOrNull
                ?: variant["previewFrame"]?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
            if (!url.isNullOrBlank() && (url.contains(".m3u8") || url.contains(".mp4"))) {
                return url
            }
        }
        for (value in editorial.values) {
            val obj = value as? JsonObject ?: continue
            val url = obj["video"]?.jsonPrimitive?.contentOrNull
            if (!url.isNullOrBlank()) return url
        }
        return null
    }

    private fun putCache(key: String, value: CanvasArtwork?, expiresAtMs: Long) {
        if (cache.size >= MAX_CACHE_SIZE) {
            val now = currentTimeMs()
            val expired = cache.entries.filter { it.value.expiresAtMs <= now }.map { it.key }
            expired.forEach { cache.remove(it) }
            if (cache.size >= MAX_CACHE_SIZE) {
                cache.keys.firstOrNull()?.let { cache.remove(it) }
            }
        }
        cache[key] = CacheEntry(value = value, expiresAtMs = expiresAtMs)
    }

    companion object {
        private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L
        private const val MAX_CACHE_SIZE = 200
        private const val PROVIDER_TIMEOUT_MS = 12_000L
        private const val DEFAULT_MONOCHROME_BASE_URL = "https://api.monochrome.tf"
        private const val APPLE_USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/125.0.0.0 Safari/537.36"
        private val SERIALIZED_SERVER_DATA_REGEX = Regex(
            """<script[^>]*id="serialized-server-data"[^>]*>(.*?)</script>""",
            RegexOption.DOT_MATCHES_ALL,
        )
        private val EDITORIAL_VIDEO_URL_REGEX = Regex(
            """"editorialVideo"\s*:\s*\{[^}]*?"video"\s*:\s*"(https?:[^"]+)"""",
        )
    }
}

/** Pure-Kotlin RFC 1321 MD5 digest returning lowercase 32-char hex. */
internal fun md5Hex(input: String): String {
    val msg = input.encodeToByteArray()
    val bitLen = msg.size.toLong() * 8L
    val paddedLen = ((msg.size + 8) / 64 + 1) * 64
    val padded = ByteArray(paddedLen)
    msg.copyInto(padded)
    padded[msg.size] = 0x80.toByte()
    for (i in 0 until 8) {
        padded[paddedLen - 8 + i] = ((bitLen ushr (8 * i)) and 0xFF).toByte()
    }

    var a0 = 0x67452301
    var b0 = 0xEFCDAB89.toInt()
    var c0 = 0x98BADCFE.toInt()
    var d0 = 0x10325476

    val m = IntArray(16)
    var offset = 0
    while (offset < paddedLen) {
        for (j in 0 until 16) {
            val idx = offset + j * 4
            m[j] = (padded[idx].toInt() and 0xFF) or
                ((padded[idx + 1].toInt() and 0xFF) shl 8) or
                ((padded[idx + 2].toInt() and 0xFF) shl 16) or
                ((padded[idx + 3].toInt() and 0xFF) shl 24)
        }

        var a = a0
        var b = b0
        var c = c0
        var d = d0

        for (i in 0 until 64) {
            val f: Int
            val g: Int
            when {
                i < 16 -> {
                    f = (b and c) or (b.inv() and d)
                    g = i
                }
                i < 32 -> {
                    f = (d and b) or (d.inv() and c)
                    g = (5 * i + 1) % 16
                }
                i < 48 -> {
                    f = b xor c xor d
                    g = (3 * i + 5) % 16
                }
                else -> {
                    f = c xor (b or d.inv())
                    g = (7 * i) % 16
                }
            }
            val temp = d
            d = c
            c = b
            val sum = a + f + MD5_K[i] + m[g]
            val s = MD5_S[i]
            b += (sum shl s) or (sum ushr (32 - s))
            a = temp
        }

        a0 += a
        b0 += b
        c0 += c
        d0 += d
        offset += 64
    }

    val out = StringBuilder(32)
    val hex = "0123456789abcdef"
    for (word in intArrayOf(a0, b0, c0, d0)) {
        for (i in 0 until 4) {
            val byteVal = (word ushr (i * 8)) and 0xFF
            out.append(hex[byteVal ushr 4])
            out.append(hex[byteVal and 0x0F])
        }
    }
    return out.toString()
}

private val MD5_S = intArrayOf(
    7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
    5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
    4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
    6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21,
)

private val MD5_K = intArrayOf(
    0xd76aa478.toInt(), 0xe8c7b756.toInt(), 0x242070db, 0xc1bdceee.toInt(),
    0xf57c0faf.toInt(), 0x4787c62a, 0xa8304613.toInt(), 0xfd469501.toInt(),
    0x698098d8, 0x8b44f7af.toInt(), 0xffff5bb1.toInt(), 0x895cd7be.toInt(),
    0x6b901122, 0xfd987193.toInt(), 0xa679438e.toInt(), 0x49b40821,
    0xf61e2562.toInt(), 0xc040b340.toInt(), 0x265e5a51, 0xe9b6c7aa.toInt(),
    0xd62f105d.toInt(), 0x02441453, 0xd8a1e681.toInt(), 0xe7d3fbc8.toInt(),
    0x21e1cde6, 0xc33707d6.toInt(), 0xf4d50d87.toInt(), 0x455a14ed,
    0xa9e3e905.toInt(), 0xfcefa3f8.toInt(), 0x676f02d9, 0x8d2a4c8a.toInt(),
    0xfffa3942.toInt(), 0x8771f681.toInt(), 0x6d9d6122, 0xfde5380c.toInt(),
    0xa4beea44.toInt(), 0x4bdecfa9, 0xf6bb4b60.toInt(), 0xbebfbc70.toInt(),
    0x289b7ec6, 0xeaa127fa.toInt(), 0xd4ef3085.toInt(), 0x04881d05,
    0xd9d4d039.toInt(), 0xe6db99e5.toInt(), 0x1fa27cf8, 0xc4ac5665.toInt(),
    0xf4292244.toInt(), 0x432aff97, 0xab9423a7.toInt(), 0xfc93a039.toInt(),
    0x655b59c3, 0x8f0ccc92.toInt(), 0xffeff47d.toInt(), 0x85845dd1.toInt(),
    0x6fa87e4f, 0xfe2ce6e0.toInt(), 0xa3014314.toInt(), 0x4e0811a1,
    0xf7537e82.toInt(), 0xbd3af235.toInt(), 0x2ad7d2bb, 0xeb86d391.toInt(),
)
