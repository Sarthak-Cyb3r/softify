package com.softify.shared.network

import com.softify.shared.db.currentTimeMs
import com.softify.shared.domain.AudioQualityPreset
import com.softify.shared.domain.StreamInfo
import com.softify.shared.domain.Track
import com.softify.shared.domain.TrackMatcher
import com.softify.shared.engine.SoftifyCoreService
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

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
    private val trackMatcher: TrackMatcher = TrackMatcher(),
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
            parameter("api_version", "4")
            parameter("ctx", "web6dot0")
            parameter("n", fetchCount.toString())
            parameter("p", "1")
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
            val rawTitle = obj["title"]?.jsonPrimitive?.contentOrNull
                ?: obj["song"]?.jsonPrimitive?.contentOrNull
                ?: ""
            val title = decodeHtmlEntities(rawTitle).ifBlank { return@mapNotNull null }
            val moreInfo = obj["more_info"] as? JsonObject
            val artistMap = moreInfo?.get("artistMap") as? JsonObject
            val mappedArtists = (artistMap?.get("primary_artists") as? JsonArray)
                ?.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.trim() }
                ?.filter { it.isNotBlank() }
                ?.takeIf { it.isNotEmpty() }
                ?.joinToString(", ")
                ?: (artistMap?.get("artists") as? JsonArray)
                    ?.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.trim() }
                    ?.filter { it.isNotBlank() }
                    ?.takeIf { it.isNotEmpty() }
                    ?.joinToString(", ")
            val primaryArtists = mappedArtists
                ?: obj["primary_artists"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: moreInfo?.get("singers")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: obj["singers"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: "Unknown Artist"
            val album = (moreInfo?.get("album")?.jsonPrimitive?.contentOrNull
                ?: obj["album"]?.jsonPrimitive?.contentOrNull)
                ?.let(::decodeHtmlEntities)
                ?.takeIf { it.isNotBlank() }
            val durationSec = (moreInfo?.get("duration")?.jsonPrimitive?.contentOrNull
                ?: obj["duration"]?.jsonPrimitive?.contentOrNull)
                ?.toLongOrNull() ?: 0L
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
            AudioQualityPreset.STANDARD, AudioQualityPreset.HIGH, AudioQualityPreset.LOSSLESS -> 320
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
        val primaryArtist = TrackMatcher.splitArtists(track.artist).firstOrNull().orEmpty()
        val cleanTitle = TrackMatcher.normalizeTitle(track.title).ifBlank { track.title }
        val queries = listOf(
            "${track.title} $primaryArtist".trim(),
            "$cleanTitle $primaryArtist".trim(),
        ).distinct().filter { it.isNotBlank() }

        val targetLower = track.title.lowercase()
        val bannedVariants = listOf(
            "instrumental",
            "karaoke",
            "ringtone",
            "bgm",
            "cover",
            "lofi",
            "lo-fi",
            "slowed",
            "8d",
            "remix",
            "unplugged",
            "jhankar",
            "reverb",
            "orchestral",
            "acoustic",
        ).filterNot { targetLower.contains(it) }

        val targetArtists = TrackMatcher.splitArtists(track.artist)
            .map { TrackMatcher.normalizeText(it) }
            .filter { it.isNotBlank() && it != "unknown artist" }

        for (q in queries) {
            val candidates = runCatching { searchTracks(q, limit = 15) }
                .getOrDefault(emptyList())
                .filter { cand ->
                    val candText = "${cand.title} ${cand.album.orEmpty()}".lowercase()
                    if (bannedVariants.any { candText.contains(it) }) return@filter false
                    if (track.durationMs > 0L && cand.durationMs > 0L) {
                        val diff = kotlin.math.abs(track.durationMs - cand.durationMs)
                        if (diff > 15_000L) return@filter false
                    }
                    if (targetArtists.isNotEmpty()) {
                        val candArtists = TrackMatcher.splitArtists(cand.artist)
                            .map { TrackMatcher.normalizeText(it) }
                            .filter { it.isNotBlank() && it != "unknown artist" }
                        if (candArtists.isEmpty()) return@filter false
                        val artistMatches = targetArtists.any { ta ->
                            candArtists.any { ca ->
                                ca == ta || ca.contains(ta) || ta.contains(ca) ||
                                    TrackMatcher.similarity(ta, ca) >= 0.72
                            }
                        }
                        if (!artistMatches) return@filter false
                    }
                    true
                }
            val best = trackMatcher.pickBest(track, candidates, minAccept = 0.72)
            if (best != null) {
                return best.sourceId.removePrefix("saavn_").trim()
            }
        }
        return null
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
    private val innerTube: InnerTubePlayerResolver = InnerTubePlayerResolver(),
) : StreamResolver {
    override suspend fun searchTracks(query: String, limit: Int): List<Track> = coroutineScope {
        val ytDeferred = async { runCatching { innerTube.searchTracks(query, limit) }.getOrDefault(emptyList()) }
        val saavnDeferred = async { runCatching { saavn.searchTracks(query, limit) }.getOrDefault(emptyList()) }
        val combined = ytDeferred.await() + saavnDeferred.await()
        val deduped = combined.distinctBy(::normalizedTrackKey)
        if (deduped.isNotEmpty()) {
            deduped.take(limit)
        } else {
            runCatching { piped.searchTracks(query, limit) }.getOrDefault(emptyList()).take(limit)
        }
    }

    override suspend fun resolve(
        track: Track,
        quality: AudioQualityPreset,
        forceFresh: Boolean,
    ): StreamInfo {
        return runCatching { saavn.resolve(track, quality, forceFresh) }
            .getOrElse {
                runCatching { innerTube.resolve(track, quality, forceFresh) }
                    .getOrElse { piped.resolve(track, quality, forceFresh) }
            }
    }

    private fun normalizedTrackKey(track: Track): String {
        val normTitle = TrackMatcher.normalizeTitle(track.title)
        val primaryArtist = TrackMatcher.splitArtists(track.artist).firstOrNull().orEmpty()
        val normArtist = TrackMatcher.normalizeText(primaryArtist)
        return if (normTitle.isBlank() && normArtist.isBlank()) track.sourceId else "$normTitle|$normArtist"
    }
}

class InnerTubePlayerResolver(
    private val client: HttpClient = createSoftifyHttpClient(),
    private val trackMatcher: TrackMatcher = TrackMatcher(),
) : StreamResolver {
    private val cache = mutableMapOf<String, StreamInfo>()

    override suspend fun searchTracks(query: String, limit: Int): List<Track> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", WEB_REMIX_CLIENT_NAME)
                    put("clientVersion", WEB_REMIX_CLIENT_VERSION)
                    put("hl", "en")
                    put("gl", "IN")
                }
            }
            put("query", trimmed)
            put("params", "EgWKAQIIAWoMEAMQBBAJEAoQBRAV")
        }

        val raw = runCatching {
            client.post("https://music.youtube.com/youtubei/v1/search?prettyPrint=false") {
                contentType(ContentType.Application.Json)
                header("User-Agent", DESKTOP_UA)
                header("Origin", "https://music.youtube.com")
                header("Referer", "https://music.youtube.com/")
                header("X-YouTube-Client-Name", "67")
                header("X-YouTube-Client-Version", WEB_REMIX_CLIENT_VERSION)
                setBody(payload.toString())
            }.bodyAsText()
        }.getOrNull() ?: return emptyList()

        val root = runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyList()
        val tracks = mutableListOf<Track>()
        collectMusicResponsiveItems(root, tracks, limit)
        return tracks.distinctBy { it.sourceId }.take(limit)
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

        val videoId = if (track.sourceId.startsWith("yt_")) {
            track.sourceId.removePrefix("yt_").trim()
        } else {
            val candidates = searchTracks("${track.title} ${track.artist}".trim(), limit = 8)
            val best = trackMatcher.pickBest(track, candidates) ?: candidates.firstOrNull()
            best?.sourceId?.removePrefix("yt_")?.trim()
                ?: error("No InnerTube videoId found for ${track.title}")
        }

        val clientConfigs = listOf(
            ClientProfile(
                clientName = "ANDROID_VR",
                clientVersion = "1.60.19",
                clientId = "28",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                osName = "Android",
                osVersion = "12L",
                deviceMake = "Oculus",
                deviceModel = "Quest 3",
                androidSdkVersion = 32,
            ),
            ClientProfile(
                clientName = WEB_REMIX_CLIENT_NAME,
                clientVersion = WEB_REMIX_CLIENT_VERSION,
                clientId = "67",
                userAgent = DESKTOP_UA,
            ),
        )

        for (profile in clientConfigs) {
            val playerRoot = fetchPlayerResponse(videoId, profile) ?: continue
            val streamingData = playerRoot["streamingData"]?.jsonObject ?: continue
            val adaptiveFormats = streamingData["adaptiveFormats"]?.jsonArray.orEmpty()
            val audioFormats = adaptiveFormats.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val mime = obj["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val url = obj["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                if (!mime.startsWith("audio/")) return@mapNotNull null
                val bitrate = obj["bitrate"]?.jsonPrimitive?.intOrNull
                    ?: obj["averageBitrate"]?.jsonPrimitive?.intOrNull
                    ?: 128_000
                val expiresSec = streamingData["expiresInSeconds"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                    ?: 18_000L
                val container = if (mime.contains("webm")) "webm" else "m4a"
                val codec = mime.substringAfter("codecs=\"", "").substringBefore("\"").ifBlank {
                    if (container == "webm") "opus" else "mp4a.40.2"
                }
                StreamInfo(
                    url = url,
                    container = container,
                    bitrate = bitrate,
                    codec = codec,
                    expiresAtMs = now + expiresSec * 1000L,
                    providerName = "innertube_${profile.clientName.lowercase()}",
                )
            }

            if (audioFormats.isNotEmpty()) {
                val selected = selectByQuality(audioFormats, quality)
                cache[cacheKey] = selected
                return selected
            }

            val hlsManifest = streamingData["hlsManifestUrl"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
            if (hlsManifest != null) {
                val info = StreamInfo(
                    url = hlsManifest,
                    container = "m3u8",
                    bitrate = 256_000,
                    codec = "mp4a.40.2",
                    expiresAtMs = now + 4 * 60 * 60 * 1000L,
                    providerName = "innertube_${profile.clientName.lowercase()}_hls",
                )
                cache[cacheKey] = info
                return info
            }
        }

        error("InnerTube /youtubei/v1/player returned no playable audio streams for $videoId")
    }

    private suspend fun fetchPlayerResponse(videoId: String, profile: ClientProfile): JsonObject? {
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", profile.clientName)
                    put("clientVersion", profile.clientVersion)
                    put("hl", "en")
                    put("gl", "US")
                    profile.osName?.let { put("osName", it) }
                    profile.osVersion?.let { put("osVersion", it) }
                    profile.deviceMake?.let { put("deviceMake", it) }
                    profile.deviceModel?.let { put("deviceModel", it) }
                    profile.androidSdkVersion?.let { put("androidSdkVersion", it) }
                }
            }
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }

        val raw = runCatching {
            client.post("https://music.youtube.com/youtubei/v1/player?prettyPrint=false") {
                contentType(ContentType.Application.Json)
                header("User-Agent", profile.userAgent)
                header("Origin", "https://music.youtube.com")
                header("Referer", "https://music.youtube.com/")
                header("X-YouTube-Client-Name", profile.clientId)
                header("X-YouTube-Client-Version", profile.clientVersion)
                setBody(payload.toString())
            }.bodyAsText()
        }.getOrNull() ?: return null

        return runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull()
    }

    private fun selectByQuality(formats: List<StreamInfo>, quality: AudioQualityPreset): StreamInfo {
        val sorted = formats.sortedBy { it.bitrate }
        return when (quality) {
            AudioQualityPreset.LOW -> sorted.firstOrNull { it.bitrate >= 48_000 } ?: sorted.first()
            AudioQualityPreset.STANDARD -> sorted.lastOrNull { it.bitrate <= 160_000 } ?: sorted.first()
            AudioQualityPreset.HIGH, AudioQualityPreset.LOSSLESS -> sorted.last()
        }
    }

    private fun collectMusicResponsiveItems(
        node: Any,
        out: MutableList<Track>,
        limit: Int,
    ) {
        if (out.size >= limit) return
        when (node) {
            is JsonObject -> {
                val renderer = node["musicResponsiveListItemRenderer"]?.jsonObject
                if (renderer != null) {
                    parseMusicResponsiveItem(renderer)?.let { out += it }
                    if (out.size >= limit) return
                }
                for (value in node.values) {
                    collectMusicResponsiveItems(value, out, limit)
                    if (out.size >= limit) return
                }
            }
            is JsonArray -> {
                for (elem in node) {
                    collectMusicResponsiveItems(elem, out, limit)
                    if (out.size >= limit) return
                }
            }
        }
    }

    private fun parseMusicResponsiveItem(renderer: JsonObject): Track? {
        val videoId = renderer["playlistItemData"]?.jsonObject?.get("videoId")?.jsonPrimitive?.contentOrNull
            ?: renderer["overlay"]?.jsonObject
                ?.get("musicItemThumbnailOverlayRenderer")?.jsonObject
                ?.get("content")?.jsonObject
                ?.get("musicPlayButtonRenderer")?.jsonObject
                ?.get("playNavigationEndpoint")?.jsonObject
                ?.get("watchEndpoint")?.jsonObject
                ?.get("videoId")?.jsonPrimitive?.contentOrNull
            ?: return null

        val flexColumns = renderer["flexColumns"]?.jsonArray.orEmpty()
        val title = flexColumns.getOrNull(0)?.jsonObject
            ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
            ?.get("text")?.jsonObject
            ?.get("runs")?.jsonArray
            ?.firstOrNull()?.jsonObject
            ?.get("text")?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() }
            ?: return null

        val subtitleRuns = flexColumns.getOrNull(1)?.jsonObject
            ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
            ?.get("text")?.jsonObject
            ?.get("runs")?.jsonArray.orEmpty()
        val artistRuns = mutableListOf<String>()
        var parsedAlbum: String? = null
        subtitleRuns.forEach { runEl ->
            val runObj = runEl.jsonObject
            val runText = runObj["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (runText.isEmpty() || runText == "•" || runText == "&" || runText == ",") return@forEach
            val pageType = runObj["navigationEndpoint"]?.jsonObject
                ?.get("browseEndpoint")?.jsonObject
                ?.get("browseEndpointContextSupportedConfigs")?.jsonObject
                ?.get("browseEndpointContextMusicConfig")?.jsonObject
                ?.get("pageType")?.jsonPrimitive?.contentOrNull
            when (pageType) {
                "MUSIC_PAGE_TYPE_ARTIST" -> artistRuns += runText
                "MUSIC_PAGE_TYPE_ALBUM" -> if (parsedAlbum == null) parsedAlbum = runText
            }
        }
        val subtitleText = subtitleRuns
            .mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
            .joinToString("")
        val segments = subtitleText.split("•")
            .map { it.trim() }
            .filter { it.isNotEmpty() && it !in setOf("Song", "Video", "Single", "EP", "Album", "Artist") }
        val artist = if (artistRuns.isNotEmpty()) {
            artistRuns.joinToString(", ")
        } else {
            segments.firstOrNull().orEmpty().ifBlank { "Unknown Artist" }
        }
        val album = parsedAlbum ?: segments.getOrNull(1)?.takeIf { !it.contains(":") && !it.endsWith("views") && !it.endsWith("plays") }
        val durationMs = parseDurationMs(subtitleText.substringAfterLast("•", "").trim())
        val coverUrl = renderer["thumbnail"]?.jsonObject
            ?.get("musicThumbnailRenderer")?.jsonObject
            ?.get("thumbnail")?.jsonObject
            ?.get("thumbnails")?.jsonArray
            ?.lastOrNull()?.jsonObject
            ?.get("url")?.jsonPrimitive?.contentOrNull

        return Track(
            id = "yt_$videoId",
            sourceId = "yt_$videoId",
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            coverUrl = coverUrl,
        )
    }

    private fun parseDurationMs(raw: String): Long {
        val parts = raw.split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60 + parts[1]) * 1000L
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000L
            else -> 0L
        }
    }

    private data class ClientProfile(
        val clientName: String,
        val clientVersion: String,
        val clientId: String,
        val userAgent: String,
        val osName: String? = null,
        val osVersion: String? = null,
        val deviceMake: String? = null,
        val deviceModel: String? = null,
        val androidSdkVersion: Int? = null,
    )

    companion object {
        private const val WEB_REMIX_CLIENT_NAME = "WEB_REMIX"
        private const val WEB_REMIX_CLIENT_VERSION = "1.20241127.01.00"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }
}

class MonochromeLosslessResolver(
    private val client: HttpClient = createSoftifyHttpClient(),
    private val instances: List<String> = listOf(
        "https://api.monochrome.tf",
        "https://monochrome-api.samidy.com",
        "https://tidal.kinoplus.online",
    ),
    private val trackMatcher: TrackMatcher = TrackMatcher(),
) : StreamResolver {
    private val cache = mutableMapOf<String, StreamInfo>()

    override suspend fun searchTracks(query: String, limit: Int): List<Track> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        for (base in instances) {
            val cleanBase = base.trimEnd('/')
            val raw = runCatching {
                client.get("$cleanBase/search/tracks") {
                    parameter("q", trimmed)
                    parameter("limit", limit.toString())
                    header("Accept", "application/json")
                }.bodyAsText()
            }.getOrNull() ?: continue

            val tracks = parseTrackItems(raw, limit)
            if (tracks.isNotEmpty()) return tracks
        }
        return emptyList()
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

        val trackId = if (track.sourceId.startsWith("mono_")) {
            track.sourceId.removePrefix("mono_").trim()
        } else {
            val query = "${track.title} ${track.artist}".trim()
            val candidates = searchTracks(query, limit = 10)
            val best = trackMatcher.pickBest(track, candidates)
                ?: trackMatcher.rankCandidates(track, candidates).firstOrNull()?.track
            best?.sourceId?.removePrefix("mono_")?.trim()
                ?: error("No Monochrome track match found for ${track.title}")
        }

        val qualityParam = when (quality) {
            AudioQualityPreset.LOW -> "LOW"
            AudioQualityPreset.STANDARD, AudioQualityPreset.HIGH -> "HIGH"
            AudioQualityPreset.LOSSLESS -> "LOSSLESS"
        }

        for (base in instances) {
            val cleanBase = base.trimEnd('/')
            val raw = runCatching {
                client.get("$cleanBase/stream") {
                    parameter("id", trackId)
                    parameter("quality", qualityParam)
                    header("Accept", "application/json")
                }.bodyAsText()
            }.getOrNull() ?: continue

            val streamInfo = parseStreamResponse(raw, quality, now)
            if (streamInfo != null) {
                cache[cacheKey] = streamInfo
                return streamInfo
            }
        }
        error("No Monochrome instance resolved stream for $trackId")
    }

    private fun parseTrackItems(raw: String, limit: Int): List<Track> {
        val root = runCatching { SoftifyJson.parseToJsonElement(raw) }.getOrNull() ?: return emptyList()
        val items = when (root) {
            is JsonArray -> root
            is JsonObject -> {
                root["items"]?.jsonArray
                    ?: root["tracks"]?.jsonArray
                    ?: root["data"]?.jsonObject?.get("items")?.jsonArray
                    ?: root["data"]?.jsonObject?.get("tracks")?.jsonObject?.get("items")?.jsonArray
            }
            else -> null
        } ?: return emptyList()

        return items.take(limit).mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val title = obj["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val artist = obj["artist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
                ?: obj["artists"]?.jsonArray
                    ?.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }
                    ?.joinToString(", ")
                    ?.takeIf { it.isNotBlank() }
                ?: obj["artistName"]?.jsonPrimitive?.contentOrNull
                ?: "Unknown Artist"
            val album = obj["album"]?.jsonObject?.get("title")?.jsonPrimitive?.contentOrNull
                ?: obj["albumTitle"]?.jsonPrimitive?.contentOrNull
            val durationSec = obj["duration"]?.jsonPrimitive?.longOrNull ?: 0L
            val coverId = obj["album"]?.jsonObject?.get("cover")?.jsonPrimitive?.contentOrNull
            val coverUrl = obj["coverUrl"]?.jsonPrimitive?.contentOrNull
                ?: coverId?.let { "https://resources.tidal.com/images/${it.replace('-', '/')}/640x640.jpg" }

            Track(
                id = "mono_$id",
                sourceId = "mono_$id",
                title = title,
                artist = artist,
                album = album,
                durationMs = if (durationSec > 10_000L) durationSec else durationSec * 1000L,
                coverUrl = coverUrl,
            )
        }
    }

    private fun parseStreamResponse(raw: String, quality: AudioQualityPreset, now: Long): StreamInfo? {
        val root = runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val data = root["data"]?.jsonObject ?: root

        val directUrl = data["url"]?.jsonPrimitive?.contentOrNull
            ?: data["OriginalTrackUrl"]?.jsonPrimitive?.contentOrNull
            ?: data["urls"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull

        val manifestUrl = directUrl ?: data["manifest"]?.jsonPrimitive?.contentOrNull?.let { encoded ->
            val decoded = decodeBase64Utf8(encoded)
            runCatching {
                SoftifyJson.parseToJsonElement(decoded).jsonObject["urls"]
                    ?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull
            }.getOrNull()
        }

        val resolvedUrl = manifestUrl?.takeIf { it.startsWith("http") } ?: return null
        val isFlac = quality == AudioQualityPreset.LOSSLESS ||
            resolvedUrl.contains(".flac", ignoreCase = true) ||
            data["audioQuality"]?.jsonPrimitive?.contentOrNull?.contains("LOSSLESS", ignoreCase = true) == true

        return StreamInfo(
            url = resolvedUrl,
            container = if (isFlac) "flac" else "m4a",
            bitrate = if (isFlac) 1_411_000 else 320_000,
            codec = if (isFlac) "flac" else "mp4a.40.2",
            expiresAtMs = now + 60 * 60 * 1000L,
            providerName = "monochrome_lossless",
        )
    }
}

class AppleMusicPreviewResolver(
    private val client: HttpClient = createSoftifyHttpClient(),
    private val trackMatcher: TrackMatcher = TrackMatcher(),
) : StreamResolver {
    private val previewCache = mutableMapOf<String, StreamInfo>()

    override suspend fun searchTracks(query: String, limit: Int): List<Track> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val raw = runCatching {
            client.get("https://itunes.apple.com/search") {
                parameter("term", trimmed)
                parameter("media", "music")
                parameter("entity", "song")
                parameter("limit", limit.toString())
            }.bodyAsText()
        }.getOrNull() ?: return emptyList()

        val results = runCatching {
            SoftifyJson.parseToJsonElement(raw).jsonObject["results"]?.jsonArray
        }.getOrNull() ?: return emptyList()

        val now = currentTimeMs()
        return results.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val trackId = obj["trackId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val title = obj["trackName"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val artist = obj["artistName"]?.jsonPrimitive?.contentOrNull ?: "Unknown Artist"
            val album = obj["collectionName"]?.jsonPrimitive?.contentOrNull
            val durationMs = obj["trackTimeMillis"]?.jsonPrimitive?.longOrNull ?: 0L
            val coverUrl = obj["artworkUrl100"]?.jsonPrimitive?.contentOrNull
                ?.replace("100x100bb", "600x600bb")
            val previewUrl = obj["previewUrl"]?.jsonPrimitive?.contentOrNull

            if (!previewUrl.isNullOrBlank()) {
                val isHls = previewUrl.contains(".m3u8", ignoreCase = true)
                previewCache["apple_$trackId"] = StreamInfo(
                    url = previewUrl,
                    container = if (isHls) "m3u8" else "m4a",
                    bitrate = 256_000,
                    codec = "mp4a.40.2",
                    expiresAtMs = now + 12 * 60 * 60 * 1000L,
                    providerName = "apple_music_preview",
                )
            }

            Track(
                id = "apple_$trackId",
                sourceId = "apple_$trackId",
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                coverUrl = coverUrl,
            )
        }
    }

    override suspend fun resolve(
        track: Track,
        quality: AudioQualityPreset,
        forceFresh: Boolean,
    ): StreamInfo {
        val now = currentTimeMs()
        if (!forceFresh) {
            previewCache[track.sourceId]?.takeIf { it.expiresAtMs > now }?.let { return it }
        }

        val query = "${track.title} ${track.artist}".trim()
        val candidates = searchTracks(query, limit = 8)
        val best = if (track.sourceId.startsWith("apple_")) {
            candidates.firstOrNull { it.sourceId == track.sourceId } ?: candidates.firstOrNull()
        } else {
            trackMatcher.pickBest(track, candidates) ?: candidates.firstOrNull()
        }

        val resolved = best?.let { previewCache[it.sourceId] }
            ?: error("No Apple Music preview/HLS stream found for ${track.title}")
        previewCache[track.sourceId] = resolved
        return resolved
    }
}

class SourceModuleRouter(
    private val resolvers: Map<String, StreamResolver>,
    private val moduleStore: ModuleStoreClient = ModuleStoreClient(),
    private val trackMatcher: TrackMatcher = TrackMatcher(),
) : StreamResolver {
    override suspend fun searchTracks(query: String, limit: Int): List<Track> {
        val ordered = orderedEnabledResolvers()
        for ((_, resolver) in ordered) {
            val results = runCatching { resolver.searchTracks(query, limit) }.getOrDefault(emptyList())
            if (results.isNotEmpty()) return results
        }
        return emptyList()
    }

    override suspend fun resolve(
        track: Track,
        quality: AudioQualityPreset,
        forceFresh: Boolean,
    ): StreamInfo {
        val enabledModules = moduleStore.enabledModules(ModuleFeature.AudioSource)
        val preferred = enabledModules.filter { manifest ->
            val prefix = manifest.sourcePrefix
            !prefix.isNullOrBlank() && track.sourceId.startsWith(prefix)
        }
        val fallback = enabledModules.filter { it !in preferred }

        val orderedQueue = if (quality == AudioQualityPreset.LOSSLESS) {
            val losslessFirst = (preferred + fallback).filter { it.supportsLossless }
            losslessFirst + (preferred + fallback).filterNot { it.supportsLossless }
        } else {
            preferred + fallback
        }

        var lastError: Throwable? = null
        for (manifest in orderedQueue.distinctBy { it.id }) {
            val resolver = resolvers[manifest.id] ?: continue
            val attempt = runCatching { resolver.resolve(track, quality, forceFresh) }
            if (attempt.isSuccess) {
                return attempt.getOrThrow()
            }
            lastError = attempt.exceptionOrNull()
        }

        throw IllegalStateException(
            "All enabled source modules failed to resolve '${track.title}'",
            lastError,
        )
    }

    suspend fun searchAndRank(query: String, target: Track, limit: Int = 10): Track? {
        val candidates = searchTracks(query, limit)
        return trackMatcher.pickBest(target, candidates) ?: candidates.firstOrNull()
    }

    private fun orderedEnabledResolvers(): List<Pair<ModuleManifest, StreamResolver>> =
        moduleStore.enabledModules(ModuleFeature.AudioSource)
            .mapNotNull { manifest -> resolvers[manifest.id]?.let { manifest to it } }
}
