package com.softify.shared.network

import com.softify.shared.domain.ArtistPageData
import com.softify.shared.domain.ArtistSummary
import com.softify.shared.domain.DeviceSyncResult
import com.softify.shared.domain.GenreDescriptions
import com.softify.shared.domain.GenreDetailResult
import com.softify.shared.domain.GenreDetailSection
import com.softify.shared.domain.ImportedPlaylistData
import com.softify.shared.domain.MoodGenreItem
import com.softify.shared.domain.MoodGenreSection
import com.softify.shared.domain.Playlist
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class SpotifyImporter(
    private val client: HttpClient = createSoftifyHttpClient(),
) {
    suspend fun importPlaylist(playlistUrl: String): ImportedPlaylistData {
        val resolvedUrl = resolveSpotifyUrl(playlistUrl)
        val playlistId = Regex("playlist/([a-zA-Z0-9]+)").find(resolvedUrl)?.groupValues?.get(1)
            ?: error("Invalid Spotify playlist URL")

        // Prefer paginated Web API (no 100-song embed cap) when anonymous web token is available.
        val paginated = runCatching { fetchPaginatedPlaylist(playlistId, resolvedUrl) }.getOrNull()
        if (paginated != null && paginated.tracks.isNotEmpty()) {
            return paginated
        }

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
        return ImportedPlaylistData(title = title, tracks = trackList, sourceUrl = resolvedUrl)
    }

    private suspend fun resolveSpotifyUrl(url: String): String {
        val trimmed = url.trim()
        if (Regex("playlist/([a-zA-Z0-9]+)").containsMatchIn(trimmed)) return trimmed
        if (!trimmed.contains("spotify.link", ignoreCase = true)) return trimmed
        val response = client.get(trimmed) {
            header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
        }
        val finalUrl = response.call.request.url.toString()
        if (Regex("playlist/([a-zA-Z0-9]+)").containsMatchIn(finalUrl)) return finalUrl
        val body = response.bodyAsText()
        val match = Regex("https?://open\\.spotify\\.com/(?:[^\"'\\s]*/)?playlist/[a-zA-Z0-9]+")
            .find(body)?.value
        return match ?: finalUrl
    }

    private suspend fun fetchPaginatedPlaylist(playlistId: String, playlistUrl: String): ImportedPlaylistData? {
        val tokenRaw = client.get("https://open.spotify.com/get_access_token?reason=transport&productType=web_player") {
            header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
            header("Accept", "application/json")
        }.bodyAsText()
        val token = SoftifyJson.parseToJsonElement(tokenRaw).jsonObject["accessToken"]?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() } ?: return null

        val metaRaw = client.get("https://api.spotify.com/v1/playlists/$playlistId?fields=name,description") {
            header("Authorization", "Bearer $token")
        }.bodyAsText()
        val metaObj = SoftifyJson.parseToJsonElement(metaRaw).jsonObject
        val title = metaObj["name"]?.jsonPrimitive?.contentOrNull ?: "Imported Spotify Playlist"
        val description = metaObj["description"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

        val tracks = mutableListOf<Track>()
        var offset = 0
        val limit = 100
        while (offset < 5_000) {
            val pageRaw = client.get("https://api.spotify.com/v1/playlists/$playlistId/tracks?offset=$offset&limit=$limit") {
                header("Authorization", "Bearer $token")
            }.bodyAsText()
            val pageObj = SoftifyJson.parseToJsonElement(pageRaw).jsonObject
            val items = pageObj["items"]?.jsonArray.orEmpty()
            if (items.isEmpty()) break
            items.forEachIndexed { idx, itemElem ->
                val trackObj = itemElem.jsonObject["track"] as? JsonObject ?: return@forEachIndexed
                val id = trackObj["id"]?.jsonPrimitive?.contentOrNull ?: "sp_${offset + idx}"
                val name = trackObj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: return@forEachIndexed
                val artist = trackObj["artists"]?.jsonArray
                    ?.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }
                    ?.joinToString(", ")
                    ?.takeIf { it.isNotBlank() }
                    ?: "Unknown Artist"
                val album = trackObj["album"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
                val cover = trackObj["album"]?.jsonObject?.get("images")?.jsonArray
                    ?.firstOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
                val durationMs = trackObj["duration_ms"]?.jsonPrimitive?.longOrNull ?: 0L
                tracks += Track(
                    id = "sp_$id",
                    sourceId = "sp_$id",
                    title = name,
                    artist = artist,
                    album = album,
                    durationMs = durationMs,
                    coverUrl = cover,
                )
            }
            val nextUrl = pageObj["next"]?.jsonPrimitive?.contentOrNull
            if (nextUrl.isNullOrBlank() || items.size < limit) break
            offset += limit
        }
        return if (tracks.isEmpty()) null else ImportedPlaylistData(
            title = title,
            description = description,
            tracks = tracks,
            sourceUrl = playlistUrl,
        )
    }
}

class AppleMusicPlaylistImporter(
    private val client: HttpClient = createSoftifyHttpClient(),
) {
    suspend fun importPlaylist(playlistUrl: String): ImportedPlaylistData {
        require(playlistUrl.contains("music.apple.com", ignoreCase = true)) {
            "Invalid Apple Music playlist URL"
        }
        val html = client.get(playlistUrl) {
            header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
        }.bodyAsText()

        val ogTitle = extractMetaContent(html, "og:title")
            ?.replace(" - Apple Music", "")
            ?.replace(" on Apple Music", "")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        val ogDescription = extractMetaContent(html, "og:description")
            ?.trim()
            ?.takeIf { it.isNotBlank() }

        val serverDataJson = Regex(
            "<script[^>]*id=\"serialized-server-data\"[^>]*>(.*?)</script>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        ).find(html)?.groupValues?.get(1)

        val tracks = mutableListOf<Track>()
        val seenKeys = mutableSetOf<String>()
        var playlistTitle: String? = ogTitle

        if (!serverDataJson.isNullOrBlank()) {
            val root = runCatching { SoftifyJson.parseToJsonElement(serverDataJson) }.getOrNull()
            if (root != null) {
                if (playlistTitle == null) {
                    playlistTitle = findFirstStringByKey(root, setOf("playlistName", "ogTitle", "name"))
                }
                collectAppleMusicTracks(root, tracks, seenKeys)
            }
        }

        if (tracks.isEmpty()) {
            // Fallback: JSON-LD MusicPlaylist
            val ldJsonMatches = Regex(
                "<script[^>]*type=\"application/ld\\+json\"[^>]*>(.*?)</script>",
                setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
            ).findAll(html)
            for (match in ldJsonMatches) {
                val ldRoot = runCatching { SoftifyJson.parseToJsonElement(match.groupValues[1]) }.getOrNull() ?: continue
                val obj = ldRoot as? JsonObject ?: continue
                if (playlistTitle == null) {
                    playlistTitle = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                }
                obj["track"]?.jsonArray.orEmpty().forEachIndexed { idx, elem ->
                    val item = elem as? JsonObject ?: return@forEachIndexed
                    val name = item["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                        ?: return@forEachIndexed
                    val artist = (item["byArtist"] as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull
                        ?: (item["byArtist"] as? JsonArray)?.firstOrNull()?.let { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull }
                        ?: "Unknown Artist"
                    val key = "${name.lowercase()}|${artist.lowercase()}"
                    if (seenKeys.add(key)) {
                        tracks += Track(
                            id = "am_${tracks.size}_${name.hashCode()}",
                            sourceId = "$name $artist".trim(),
                            title = name,
                            artist = artist,
                        )
                    }
                }
            }
        }

        if (tracks.isEmpty() && !ogDescription.isNullOrBlank()) {
            // Fallback: parse track-like entries from og:description if present
            ogDescription.split("·", "•", "\n").forEach { segment ->
                val clean = segment.trim()
                val byIdx = clean.indexOf(" by ", ignoreCase = true)
                if (byIdx > 0 && !clean.startsWith("Listen to ", ignoreCase = true)) {
                    val title = clean.substring(0, byIdx).trim()
                    val artist = clean.substring(byIdx + 4).trim()
                    if (title.isNotBlank() && artist.isNotBlank()) {
                        val key = "${title.lowercase()}|${artist.lowercase()}"
                        if (seenKeys.add(key)) {
                            tracks += Track(
                                id = "am_${tracks.size}_${title.hashCode()}",
                                sourceId = "$title $artist".trim(),
                                title = title,
                                artist = artist,
                            )
                        }
                    }
                }
            }
        }

        if (tracks.isEmpty()) {
            error("Unable to extract tracks from Apple Music playlist")
        }

        return ImportedPlaylistData(
            title = playlistTitle ?: "Imported Apple Music Playlist",
            description = ogDescription,
            tracks = tracks,
            sourceUrl = playlistUrl,
        )
    }

    private fun extractMetaContent(html: String, property: String): String? {
        val patterns = listOf(
            Regex("<meta[^>]+property=\"$property\"[^>]+content=\"([^\"]*)\"", RegexOption.IGNORE_CASE),
            Regex("<meta[^>]+content=\"([^\"]*)\"[^>]+property=\"$property\"", RegexOption.IGNORE_CASE),
            Regex("<meta[^>]+name=\"$property\"[^>]+content=\"([^\"]*)\"", RegexOption.IGNORE_CASE),
        )
        return patterns.firstNotNullOfOrNull { it.find(html)?.groupValues?.get(1) }
    }

    private fun findFirstStringByKey(element: JsonElement, keys: Set<String>): String? {
        when (element) {
            is JsonObject -> {
                for (key in keys) {
                    val v = element[key]?.jsonPrimitive?.contentOrNull?.trim()
                    if (!v.isNullOrBlank()) return v
                }
                for (child in element.values) {
                    findFirstStringByKey(child, keys)?.let { return it }
                }
            }
            is JsonArray -> {
                for (child in element) {
                    findFirstStringByKey(child, keys)?.let { return it }
                }
            }
            else -> Unit
        }
        return null
    }

    private fun collectAppleMusicTracks(
        element: JsonElement,
        out: MutableList<Track>,
        seenKeys: MutableSet<String>,
    ) {
        when (element) {
            is JsonObject -> {
                val title = element["title"]?.jsonPrimitive?.contentOrNull?.trim()
                val artist = element["artistName"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?: element["subtitleLinks"]?.jsonArray?.firstOrNull()?.let {
                        (it as? JsonObject)?.get("title")?.jsonPrimitive?.contentOrNull?.trim()
                    }
                val kind = element["kind"]?.jsonPrimitive?.contentOrNull
                    ?: element["itemKind"]?.jsonPrimitive?.contentOrNull
                    ?: (element["contentDescriptor"] as? JsonObject)?.get("kind")?.jsonPrimitive?.contentOrNull
                val isSongLike = kind == null || kind.equals("song", ignoreCase = true) ||
                    kind.equals("musicVideo", ignoreCase = true) ||
                    element.containsKey("durationInMillis") ||
                    element.containsKey("trackNumber")

                if (!title.isNullOrBlank() && !artist.isNullOrBlank() && isSongLike) {
                    val key = "${title.lowercase()}|${artist.lowercase()}"
                    if (seenKeys.add(key)) {
                        val durationMs = element["durationInMillis"]?.jsonPrimitive?.longOrNull ?: 0L
                        val artworkUrl = (element["artwork"] as? JsonObject)
                            ?.get("dictionary")?.let { it as? JsonObject ?: element["artwork"] as? JsonObject }
                            ?.get("url")?.jsonPrimitive?.contentOrNull
                            ?.replace("{w}", "300")
                            ?.replace("{h}", "300")
                            ?.replace("{f}", "jpg")
                        val itemId = element["id"]?.jsonPrimitive?.contentOrNull ?: "${out.size}_${title.hashCode()}"
                        out += Track(
                            id = "am_$itemId",
                            sourceId = "$title $artist".trim(),
                            title = title,
                            artist = artist,
                            durationMs = durationMs,
                            coverUrl = artworkUrl,
                        )
                    }
                }
                element.values.forEach { collectAppleMusicTracks(it, out, seenKeys) }
            }
            is JsonArray -> element.forEach { collectAppleMusicTracks(it, out, seenKeys) }
            else -> Unit
        }
    }
}

class YouTubePlaylistImporter(
    private val browseClient: InnerTubeBrowseClient = InnerTubeBrowseClient(),
) {
    suspend fun importPlaylist(playlistUrl: String): ImportedPlaylistData {
        val listId = extractPlaylistId(playlistUrl)
            ?: error("Invalid YouTube / YouTube Music playlist URL")
        val browseId = if (listId.startsWith("VL")) listId else "VL$listId"
        return browseClient.browsePlaylist(browseId, sourceUrl = playlistUrl)
            ?: error("Unable to fetch YouTube Music playlist ($browseId)")
    }

    private fun extractPlaylistId(url: String): String? {
        val queryMatch = Regex("[?&]list=([a-zA-Z0-9_-]+)").find(url)?.groupValues?.get(1)
        if (!queryMatch.isNullOrBlank()) return queryMatch
        val trimmed = url.trim()
        if (trimmed.matches(Regex("^(VL|PL|OLAK5uy_|RDCLAK5uy_)[a-zA-Z0-9_-]+$"))) {
            return trimmed
        }
        return null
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
    private val repoOwner: String = "Sarthak-Cyb3r",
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
        // Strictly ignore pre-releases and drafts; only feed stable Latest releases.
        if (obj["prerelease"]?.jsonPrimitive?.booleanOrNull == true ||
            obj["draft"]?.jsonPrimitive?.booleanOrNull == true
        ) {
            return null
        }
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

class InnerTubeBrowseClient(
    private val client: HttpClient = createSoftifyHttpClient(),
) {
    suspend fun fetchMoodsAndGenres(): List<MoodGenreSection> {
        val root = postBrowse(MOODS_AND_GENRES_BROWSE_ID, params = null) ?: return emptyList()
        return parseMoodsAndGenres(root)
    }

    suspend fun browse(browseId: String, params: String? = null): GenreDetailResult {
        val root = postBrowse(browseId, params)
            ?: return GenreDetailResult(description = GenreDescriptions.forTitle(""))
        return parseBrowseResult(root)
    }

    suspend fun searchArtistBrowseId(artistName: String): String? {
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", CLIENT_NAME)
                    put("clientVersion", CLIENT_VERSION)
                    put("hl", "en")
                    put("gl", "IN")
                }
            }
            put("query", artistName.trim())
            put("params", "EgWKAQIgAWoKEAkQChADEAUQBA%3D%3D")
        }
        val raw = runCatching {
            client.post("https://music.youtube.com/youtubei/v1/search?prettyPrint=false") {
                contentType(ContentType.Application.Json)
                header("User-Agent", DESKTOP_UA)
                header("Origin", "https://music.youtube.com")
                header("Referer", "https://music.youtube.com/")
                setBody(body.toString())
            }.bodyAsText()
        }.getOrNull() ?: return null
        val root = runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        return findFirstArtistBrowseId(root)
    }

    private fun findFirstArtistBrowseId(node: JsonElement): String? {
        when (node) {
            is JsonObject -> {
                val renderer = node["musicResponsiveListItemRenderer"]?.jsonObject
                if (renderer != null) {
                    val bid = renderer["navigationEndpoint"]?.jsonObject
                        ?.get("browseEndpoint")?.jsonObject
                        ?.get("browseId")?.jsonPrimitive?.contentOrNull
                    if (!bid.isNullOrBlank()) return bid
                }
                for (value in node.values) {
                    findFirstArtistBrowseId(value)?.let { return it }
                }
            }
            is JsonArray -> {
                for (elem in node) {
                    findFirstArtistBrowseId(elem)?.let { return it }
                }
            }
            else -> Unit
        }
        return null
    }

    suspend fun fetchArtistTracksAndAlbums(artistName: String): List<Track> {
        val browseId = searchArtistBrowseId(artistName) ?: return emptyList()
        val detail = browse(browseId)
        val directTracks = detail.sections.flatMap { it.tracks }.map { t ->
            if (t.artist.isBlank() || t.artist == "Unknown Artist") t.copy(artist = artistName) else t
        }
        val albumEntries = detail.sections
            .flatMap { it.playlists }
            .distinctBy { it.id }
            .take(8)
        val albumTracks = coroutineScope {
            albumEntries.take(4).map { pl ->
                async {
                    val albumDetail = runCatching { browse(pl.id) }.getOrNull()
                    albumDetail?.sections?.flatMap { it.tracks }.orEmpty().map { t ->
                        t.copy(
                            artist = if (t.artist.isBlank() || t.artist == "Unknown Artist") artistName else t.artist,
                            album = t.album ?: pl.name,
                            coverUrl = t.coverUrl ?: pl.coverUrl,
                        )
                    }
                }
            }.awaitAll().flatten()
        }
        return (directTracks + albumTracks).distinctBy { it.id }
    }

    suspend fun searchArtists(query: String, limit: Int = 6): List<ArtistSummary> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", CLIENT_NAME)
                    put("clientVersion", CLIENT_VERSION)
                    put("hl", "en")
                    put("gl", "IN")
                }
            }
            put("query", trimmed)
            put("params", "EgWKAQIgAWoKEAkQChADEAUQBA%3D%3D")
        }
        val raw = runCatching {
            client.post("https://music.youtube.com/youtubei/v1/search?prettyPrint=false") {
                contentType(ContentType.Application.Json)
                header("User-Agent", DESKTOP_UA)
                header("Origin", "https://music.youtube.com")
                header("Referer", "https://music.youtube.com/")
                setBody(body.toString())
            }.bodyAsText()
        }.getOrNull() ?: return emptyList()
        val root = runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyList()
        val out = mutableListOf<ArtistSummary>()
        collectArtistSearchItems(root, out, limit)
        return out.distinctBy { it.browseId }.take(limit)
    }

    private fun collectArtistSearchItems(node: JsonElement, out: MutableList<ArtistSummary>, limit: Int) {
        if (out.size >= limit) return
        when (node) {
            is JsonObject -> {
                val renderer = node["musicResponsiveListItemRenderer"]?.jsonObject
                if (renderer != null) {
                    val browseId = renderer["navigationEndpoint"]?.jsonObject
                        ?.get("browseEndpoint")?.jsonObject
                        ?.get("browseId")?.jsonPrimitive?.contentOrNull
                    val cols = renderer["flexColumns"]?.jsonArray.orEmpty()
                    val name = cols.getOrNull(0)?.jsonObject
                        ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                        ?.get("text")?.jsonObject
                        ?.get("runs")?.jsonArray
                        ?.firstOrNull()?.jsonObject
                        ?.get("text")?.jsonPrimitive?.contentOrNull
                    val subtitle = cols.getOrNull(1)?.jsonObject
                        ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                        ?.get("text")?.jsonObject
                        ?.get("runs")?.jsonArray
                        ?.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                        ?.joinToString("")
                        ?.trim()
                    val avatar = renderer["thumbnail"]?.jsonObject
                        ?.get("musicThumbnailRenderer")?.jsonObject
                        ?.get("thumbnail")?.jsonObject
                        ?.get("thumbnails")?.jsonArray
                        ?.lastOrNull()?.jsonObject
                        ?.get("url")?.jsonPrimitive?.contentOrNull
                    if (!browseId.isNullOrBlank() && !name.isNullOrBlank()) {
                        out += ArtistSummary(
                            browseId = browseId,
                            name = name,
                            subtitle = subtitle,
                            avatarUrl = avatar,
                        )
                    }
                    return
                }
                for (v in node.values) {
                    collectArtistSearchItems(v, out, limit)
                    if (out.size >= limit) return
                }
            }
            is JsonArray -> {
                for (el in node) {
                    collectArtistSearchItems(el, out, limit)
                    if (out.size >= limit) return
                }
            }
            else -> Unit
        }
    }

    suspend fun fetchArtistPage(browseId: String, fallbackName: String): ArtistPageData? {
        val root = postBrowse(browseId, params = null) ?: return null
        val detail = parseBrowseResult(root)
        val header = root["header"]?.jsonObject?.get("musicImmersiveHeaderRenderer")?.jsonObject
            ?: root["header"]?.jsonObject?.get("musicVisualHeaderRenderer")?.jsonObject
        val name = header?.get("title")?.jsonObject?.get("runs")?.jsonArray
            ?.firstOrNull()?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
            ?: detail.title
            ?: fallbackName
        val subs = header?.get("subscriptionButton")?.jsonObject
            ?.get("subscribeButtonRenderer")?.jsonObject
            ?.get("subscriberCountText")?.jsonObject
            ?.get("runs")?.jsonArray
            ?.joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        val monthly = header?.get("monthlyListenerCount")?.jsonObject
            ?.get("runs")?.jsonArray
            ?.joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        val subtitle = listOfNotNull(subs?.let { "$it subscribers" }, monthly).joinToString(" • ").ifBlank { null }
        val avatar = header?.get("thumbnail")?.jsonObject
            ?.get("musicThumbnailRenderer")?.jsonObject
            ?.get("thumbnail")?.jsonObject
            ?.get("thumbnails")?.jsonArray
            ?.lastOrNull()?.jsonObject
            ?.get("url")?.jsonPrimitive?.contentOrNull
        val desc = header?.get("description")?.jsonObject?.get("runs")?.jsonArray
            ?.joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }
            ?.trim()
            ?.takeIf { it.isNotBlank() }

        val topSongs = detail.sections.flatMap { it.tracks }.map { t ->
            if (t.artist.isBlank() || t.artist == "Unknown Artist") t.copy(artist = name) else t
        }
        val albums = detail.sections
            .filter { it.title?.contains("Album", ignoreCase = true) == true }
            .flatMap { it.playlists }
            .distinctBy { it.id }
        val singles = detail.sections
            .filter { it.title?.contains("Single", ignoreCase = true) == true || it.title?.contains("EP", ignoreCase = true) == true }
            .flatMap { it.playlists }
            .distinctBy { it.id }
        val playlists = detail.sections
            .filter {
                val t = it.title.orEmpty()
                t.contains("Playlist", ignoreCase = true) || t.contains("Featured", ignoreCase = true)
            }
            .flatMap { it.playlists }
            .distinctBy { it.id }
        val similar = detail.sections
            .filter { it.title?.contains("like", ignoreCase = true) == true }
            .flatMap { it.playlists }
            .filter { it.id.startsWith("UC") }
            .map { ArtistSummary(browseId = it.id, name = it.name, subtitle = it.description, avatarUrl = it.coverUrl) }
            .distinctBy { it.browseId }

        return ArtistPageData(
            browseId = browseId,
            name = name,
            subtitle = subtitle,
            avatarUrl = avatar,
            description = desc,
            topSongs = topSongs,
            albums = albums,
            singles = singles,
            playlists = playlists,
            similarArtists = similar,
        )
    }

    suspend fun searchAlbums(query: String, limit: Int = 12): List<Playlist> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", CLIENT_NAME)
                    put("clientVersion", CLIENT_VERSION)
                    put("hl", "en")
                    put("gl", "IN")
                }
            }
            put("query", trimmed)
            put("params", "EgWKAQIYAWoMEAMQBBAJEAoQBRAV")
        }
        val raw = runCatching {
            client.post("https://music.youtube.com/youtubei/v1/search?prettyPrint=false") {
                contentType(ContentType.Application.Json)
                header("User-Agent", DESKTOP_UA)
                header("Origin", "https://music.youtube.com")
                header("Referer", "https://music.youtube.com/")
                setBody(body.toString())
            }.bodyAsText()
        }.getOrNull() ?: return emptyList()
        val root = runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyList()
        val out = mutableListOf<Playlist>()
        collectAlbumSearchItems(root, out, limit)
        return out.distinctBy { it.id }.take(limit)
    }

    suspend fun searchPlaylists(query: String, limit: Int = 10): List<Playlist> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", CLIENT_NAME)
                    put("clientVersion", CLIENT_VERSION)
                    put("hl", "en")
                    put("gl", "IN")
                }
            }
            put("query", trimmed)
            put("params", "EgeKAQQoADgBagwQDhAKEAkQAxAEEAU%3D")
        }
        val raw = runCatching {
            client.post("https://music.youtube.com/youtubei/v1/search?prettyPrint=false") {
                contentType(ContentType.Application.Json)
                header("User-Agent", DESKTOP_UA)
                header("Origin", "https://music.youtube.com")
                header("Referer", "https://music.youtube.com/")
                setBody(body.toString())
            }.bodyAsText()
        }.getOrNull() ?: return emptyList()
        val root = runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyList()
        val out = mutableListOf<Playlist>()
        collectAlbumSearchItems(root, out, limit)
        return out.distinctBy { it.id }.take(limit)
    }

    suspend fun fetchSearchSuggestions(query: String): List<String> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList()
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", CLIENT_NAME)
                    put("clientVersion", CLIENT_VERSION)
                    put("hl", "en")
                    put("gl", "IN")
                }
            }
            put("input", trimmed)
        }
        val raw = runCatching {
            client.post("https://music.youtube.com/youtubei/v1/music/get_search_suggestions?prettyPrint=false") {
                contentType(ContentType.Application.Json)
                header("User-Agent", DESKTOP_UA)
                header("Origin", "https://music.youtube.com")
                header("Referer", "https://music.youtube.com/")
                setBody(body.toString())
            }.bodyAsText()
        }.getOrNull() ?: return emptyList()
        val root = runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyList()
        val out = mutableListOf<String>()
        collectSuggestions(root, out)
        return out.distinct().take(6)
    }

    private fun collectSuggestions(node: JsonElement, out: MutableList<String>) {
        if (out.size >= 8) return
        when (node) {
            is JsonObject -> {
                val sugg = node["searchSuggestionRenderer"]?.jsonObject
                if (sugg != null) {
                    val text = sugg["suggestion"]?.jsonObject?.get("runs")?.jsonArray
                        ?.joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }
                        ?.trim()
                    if (!text.isNullOrBlank()) out += text
                    return
                }
                for (v in node.values) collectSuggestions(v, out)
            }
            is JsonArray -> {
                for (el in node) collectSuggestions(el, out)
            }
            else -> Unit
        }
    }

    private fun collectAlbumSearchItems(node: JsonElement, out: MutableList<Playlist>, limit: Int) {
        if (out.size >= limit) return
        when (node) {
            is JsonObject -> {
                val renderer = node["musicResponsiveListItemRenderer"]?.jsonObject
                if (renderer != null) {
                    val browseId = renderer["navigationEndpoint"]?.jsonObject
                        ?.get("browseEndpoint")?.jsonObject
                        ?.get("browseId")?.jsonPrimitive?.contentOrNull
                    val cols = renderer["flexColumns"]?.jsonArray.orEmpty()
                    val title = cols.getOrNull(0)?.jsonObject
                        ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                        ?.get("text")?.jsonObject
                        ?.get("runs")?.jsonArray
                        ?.firstOrNull()?.jsonObject
                        ?.get("text")?.jsonPrimitive?.contentOrNull
                    val subtitle = cols.getOrNull(1)?.jsonObject
                        ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                        ?.get("text")?.jsonObject
                        ?.get("runs")?.jsonArray
                        ?.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                        ?.joinToString("")
                        ?.trim()
                    val cover = renderer["thumbnail"]?.jsonObject
                        ?.get("musicThumbnailRenderer")?.jsonObject
                        ?.get("thumbnail")?.jsonObject
                        ?.get("thumbnails")?.jsonArray
                        ?.lastOrNull()?.jsonObject
                        ?.get("url")?.jsonPrimitive?.contentOrNull
                    if (!browseId.isNullOrBlank() && !title.isNullOrBlank()) {
                        out += Playlist(
                            id = browseId,
                            name = title,
                            description = subtitle,
                            coverUrl = cover,
                            sourceUrl = "https://music.youtube.com/browse/$browseId",
                        )
                    }
                    return
                }
                for (v in node.values) {
                    collectAlbumSearchItems(v, out, limit)
                    if (out.size >= limit) return
                }
            }
            is JsonArray -> {
                for (el in node) {
                    collectAlbumSearchItems(el, out, limit)
                    if (out.size >= limit) return
                }
            }
            else -> Unit
        }
    }

    suspend fun browsePlaylist(browseId: String, sourceUrl: String): ImportedPlaylistData? {
        val root = postBrowse(browseId, params = null) ?: return null
        val detail = parseBrowseResult(root)
        val headerObj = root["header"]?.jsonObject
        val title = detail.title
            ?: headerObj?.get("musicDetailHeaderRenderer")?.jsonObject
                ?.get("title")?.jsonObject?.get("runs")?.jsonArray
                ?.firstOrNull()?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
            ?: headerObj?.get("musicEditablePlaylistDetailHeaderRenderer")?.jsonObject
                ?.get("header")?.jsonObject?.get("musicDetailHeaderRenderer")?.jsonObject
                ?.get("title")?.jsonObject?.get("runs")?.jsonArray
                ?.firstOrNull()?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
            ?: headerObj?.get("musicResponsiveHeaderRenderer")?.jsonObject
                ?.get("title")?.jsonObject?.get("runs")?.jsonArray
                ?.firstOrNull()?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
            ?: "Imported YouTube Music Playlist"
        val allTracks = detail.sections.flatMap { it.tracks }.toMutableList()
        var continuation = extractContinuation(root)
        var page = 0
        while (!continuation.isNullOrBlank() && page < 50) {
            val nextRoot = postBrowseContinuation(continuation) ?: break
            val contTracks = parseContinuationTracks(nextRoot)
            if (contTracks.isEmpty()) break
            allTracks += contTracks
            continuation = extractContinuation(nextRoot)
            page++
        }
        val tracks = allTracks.distinctBy { it.id }
        if (tracks.isEmpty()) return null
        return ImportedPlaylistData(
            title = title,
            description = detail.description.takeIf { it.isNotBlank() },
            tracks = tracks,
            sourceUrl = sourceUrl,
        )
    }

    private suspend fun postBrowseContinuation(continuation: String): JsonObject? {
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", CLIENT_NAME)
                    put("clientVersion", CLIENT_VERSION)
                    put("hl", "en")
                    put("gl", "IN")
                }
            }
            put("continuation", continuation)
        }
        val raw = runCatching {
            client.post("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false") {
                contentType(ContentType.Application.Json)
                header("User-Agent", DESKTOP_UA)
                header("Origin", "https://music.youtube.com")
                header("Referer", "https://music.youtube.com/")
                setBody(body.toString())
            }.bodyAsText()
        }.getOrNull() ?: return null
        return runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull()
    }

    private fun extractContinuation(root: JsonObject): String? {
        val contContents = root["continuationContents"]?.jsonObject
        val shelfCont = contContents?.get("musicPlaylistShelfContinuation")?.jsonObject
            ?: contContents?.get("musicShelfContinuation")?.jsonObject
        shelfCont?.get("continuations")?.jsonArray
            ?.firstOrNull()?.jsonObject
            ?.get("nextContinuationData")?.jsonObject
            ?.get("continuation")?.jsonPrimitive?.contentOrNull
            ?.let { return it }

        val contents = sectionListContents(root).orEmpty()
        for (elem in contents) {
            val obj = elem as? JsonObject ?: continue
            val shelf = obj["musicPlaylistShelfRenderer"] as? JsonObject
                ?: obj["musicShelfRenderer"] as? JsonObject
                ?: continue
            shelf["continuations"]?.jsonArray
                ?.firstOrNull()?.jsonObject
                ?.get("nextContinuationData")?.jsonObject
                ?.get("continuation")?.jsonPrimitive?.contentOrNull
                ?.let { return it }
        }
        return null
    }

    private fun parseContinuationTracks(root: JsonObject): List<Track> {
        val contContents = root["continuationContents"]?.jsonObject ?: return emptyList()
        val shelf = contContents["musicPlaylistShelfContinuation"]?.jsonObject
            ?: contContents["musicShelfContinuation"]?.jsonObject
            ?: return emptyList()
        val tracks = mutableListOf<Track>()
        shelf["contents"]?.jsonArray.orEmpty().forEach { elem ->
            val listRow = (elem as? JsonObject)?.get("musicResponsiveListItemRenderer") as? JsonObject
                ?: return@forEach
            parseResponsiveListItem(listRow)?.let(tracks::add)
        }
        return tracks
    }

    fun parseMoodsAndGenres(root: JsonObject): List<MoodGenreSection> {
        val contents = sectionListContents(root) ?: return emptyList()
        return contents.mapNotNull { elem ->
            val grid = (elem as? JsonObject)?.get("gridRenderer") as? JsonObject ?: return@mapNotNull null
            val sectionTitle = grid["header"]?.jsonObject
                ?.get("gridHeaderRenderer")?.jsonObject
                ?.get("title")?.jsonObject
                ?.get("runs")?.jsonArray
                ?.firstOrNull()?.jsonObject
                ?.get("text")?.jsonPrimitive?.contentOrNull
                ?: return@mapNotNull null

            val items = grid["items"]?.jsonArray.orEmpty().mapNotNull { itemElem ->
                val btn = (itemElem as? JsonObject)?.get("musicNavigationButtonRenderer") as? JsonObject
                    ?: return@mapNotNull null
                val title = btn["buttonText"]?.jsonObject
                    ?.get("runs")?.jsonArray
                    ?.firstOrNull()?.jsonObject
                    ?.get("text")?.jsonPrimitive?.contentOrNull
                    ?: return@mapNotNull null
                val stripeColor = btn["solid"]?.jsonObject
                    ?.get("leftStripeColor")?.jsonPrimitive?.longOrNull
                    ?: return@mapNotNull null
                val endpoint = btn["clickCommand"]?.jsonObject
                    ?.get("browseEndpoint")?.jsonObject
                    ?: return@mapNotNull null
                val browseId = endpoint["browseId"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val params = endpoint["params"]?.jsonPrimitive?.contentOrNull
                MoodGenreItem(
                    title = title,
                    stripeColor = stripeColor,
                    browseId = browseId,
                    params = params,
                )
            }
            if (items.isEmpty()) null else MoodGenreSection(title = sectionTitle, items = items)
        }
    }

    fun parseBrowseResult(root: JsonObject): GenreDetailResult {
        val pageTitle = root["header"]?.jsonObject
            ?.get("musicHeaderRenderer")?.jsonObject
            ?.get("title")?.jsonObject
            ?.get("runs")?.jsonArray
            ?.firstOrNull()?.jsonObject
            ?.get("text")?.jsonPrimitive?.contentOrNull

        val contents = sectionListContents(root).orEmpty()
        val sections = contents.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val grid = obj["gridRenderer"] as? JsonObject
            val carousel = obj["musicCarouselShelfRenderer"] as? JsonObject
            val playlistShelf = (obj["musicPlaylistShelfRenderer"] as? JsonObject)
                ?: (obj["musicShelfRenderer"] as? JsonObject)

            when {
                grid != null -> {
                    val sectionTitle = grid["header"]?.jsonObject
                        ?.get("gridHeaderRenderer")?.jsonObject
                        ?.get("title")?.jsonObject
                        ?.get("runs")?.jsonArray
                        ?.firstOrNull()?.jsonObject
                        ?.get("text")?.jsonPrimitive?.contentOrNull
                    val tracks = mutableListOf<Track>()
                    val playlists = mutableListOf<Playlist>()
                    grid["items"]?.jsonArray.orEmpty().forEach { itemElem ->
                        val twoRow = (itemElem as? JsonObject)?.get("musicTwoRowItemRenderer") as? JsonObject
                            ?: return@forEach
                        parseTwoRowItem(twoRow, tracks, playlists)
                    }
                    GenreDetailSection(title = sectionTitle, tracks = tracks, playlists = playlists)
                }

                carousel != null -> {
                    val sectionTitle = carousel["header"]?.jsonObject
                        ?.get("musicCarouselShelfBasicHeaderRenderer")?.jsonObject
                        ?.get("title")?.jsonObject
                        ?.get("runs")?.jsonArray
                        ?.firstOrNull()?.jsonObject
                        ?.get("text")?.jsonPrimitive?.contentOrNull
                    val tracks = mutableListOf<Track>()
                    val playlists = mutableListOf<Playlist>()
                    carousel["contents"]?.jsonArray.orEmpty().forEach { itemElem ->
                        val itemObj = itemElem as? JsonObject ?: return@forEach
                        val twoRow = itemObj["musicTwoRowItemRenderer"] as? JsonObject
                        if (twoRow != null) {
                            parseTwoRowItem(twoRow, tracks, playlists)
                        } else {
                            val listRow = itemObj["musicResponsiveListItemRenderer"] as? JsonObject
                            if (listRow != null) {
                                parseResponsiveListItem(listRow)?.let(tracks::add)
                            }
                        }
                    }
                    GenreDetailSection(title = sectionTitle, tracks = tracks, playlists = playlists)
                }

                playlistShelf != null -> {
                    val sectionTitle = playlistShelf["title"]?.jsonObject
                        ?.get("runs")?.jsonArray
                        ?.firstOrNull()?.jsonObject
                        ?.get("text")?.jsonPrimitive?.contentOrNull
                    val tracks = playlistShelf["contents"]?.jsonArray.orEmpty().mapNotNull { itemElem ->
                        val listRow = (itemElem as? JsonObject)?.get("musicResponsiveListItemRenderer") as? JsonObject
                            ?: return@mapNotNull null
                        parseResponsiveListItem(listRow)
                    }
                    GenreDetailSection(title = sectionTitle, tracks = tracks, playlists = emptyList())
                }

                else -> null
            }
        }

        return GenreDetailResult(
            title = pageTitle,
            description = pageTitle?.let(GenreDescriptions::forTitle).orEmpty(),
            sections = sections,
        )
    }

    private suspend fun postBrowse(browseId: String, params: String?): JsonObject? {
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", CLIENT_NAME)
                    put("clientVersion", CLIENT_VERSION)
                    put("hl", "en")
                    put("gl", "IN")
                }
            }
            put("browseId", browseId)
            if (!params.isNullOrBlank()) {
                put("params", params)
            }
        }

        val raw = runCatching {
            client.post("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false") {
                contentType(ContentType.Application.Json)
                header("User-Agent", DESKTOP_UA)
                header("Origin", "https://music.youtube.com")
                header("Referer", "https://music.youtube.com/")
                header("X-YouTube-Client-Name", "67")
                header("X-YouTube-Client-Version", CLIENT_VERSION)
                setBody(payload.toString())
            }.bodyAsText()
        }.getOrNull() ?: return null

        return runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull()
    }

    private fun sectionListContents(root: JsonObject): JsonArray? =
        root["contents"]?.jsonObject
            ?.get("singleColumnBrowseResultsRenderer")?.jsonObject
            ?.get("tabs")?.jsonArray
            ?.firstOrNull()?.jsonObject
            ?.get("tabRenderer")?.jsonObject
            ?.get("content")?.jsonObject
            ?.get("sectionListRenderer")?.jsonObject
            ?.get("contents")?.jsonArray
            ?: root["contents"]?.jsonObject
                ?.get("twoColumnBrowseResultsRenderer")?.jsonObject
                ?.get("secondaryContents")?.jsonObject
                ?.get("sectionListRenderer")?.jsonObject
                ?.get("contents")?.jsonArray

    private fun parseTwoRowItem(
        renderer: JsonObject,
        tracks: MutableList<Track>,
        playlists: MutableList<Playlist>,
    ) {
        val title = renderer["title"]?.jsonObject
            ?.get("runs")?.jsonArray
            ?.firstOrNull()?.jsonObject
            ?.get("text")?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() }
            ?: return

        val nav = renderer["navigationEndpoint"]?.jsonObject
        val videoId = nav?.get("watchEndpoint")?.jsonObject?.get("videoId")?.jsonPrimitive?.contentOrNull
        val watchPlaylistId = nav?.get("watchEndpoint")?.jsonObject?.get("playlistId")?.jsonPrimitive?.contentOrNull
            ?: nav?.get("watchPlaylistEndpoint")?.jsonObject?.get("playlistId")?.jsonPrimitive?.contentOrNull
        val browseId = nav?.get("browseEndpoint")?.jsonObject?.get("browseId")?.jsonPrimitive?.contentOrNull
        val subtitle = renderer["subtitle"]?.jsonObject
            ?.get("runs")?.jsonArray
            ?.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
            ?.joinToString("")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        val thumbnail = extractThumbnail(renderer["thumbnailRenderer"]?.jsonObject)

        if (!videoId.isNullOrBlank()) {
            tracks += Track(
                id = "yt_$videoId",
                sourceId = "yt_$videoId",
                title = title,
                artist = subtitle ?: "Unknown Artist",
                coverUrl = thumbnail,
            )
            // Also expose Song Radio playlist when watchEndpoint carries a radio playlistId (e.g. RDAMVM...)
            if (!watchPlaylistId.isNullOrBlank()) {
                playlists += Playlist(
                    id = watchPlaylistId,
                    name = "$title Radio",
                    description = subtitle ?: "Song Radio",
                    coverUrl = thumbnail,
                    sourceUrl = "https://music.youtube.com/playlist?list=$watchPlaylistId",
                )
            }
        } else if (!watchPlaylistId.isNullOrBlank()) {
            playlists += Playlist(
                id = watchPlaylistId,
                name = title,
                description = subtitle ?: "Song Radio",
                coverUrl = thumbnail,
                sourceUrl = "https://music.youtube.com/playlist?list=$watchPlaylistId",
            )
        } else if (!browseId.isNullOrBlank()) {
            val cleanListId = browseId.removePrefix("VL")
            playlists += Playlist(
                id = browseId,
                name = title,
                description = subtitle,
                coverUrl = thumbnail,
                sourceUrl = "https://music.youtube.com/playlist?list=$cleanListId",
            )
        }
    }

    private fun parseResponsiveListItem(renderer: JsonObject): Track? {
        val overlayVideoId = renderer["overlay"]?.jsonObject
            ?.get("musicItemThumbnailOverlayRenderer")?.jsonObject
            ?.get("content")?.jsonObject
            ?.get("musicPlayButtonRenderer")?.jsonObject
            ?.get("playNavigationEndpoint")?.jsonObject
            ?.get("watchEndpoint")?.jsonObject
            ?.get("videoId")?.jsonPrimitive?.contentOrNull
        val playlistItemVideoId = renderer["playlistItemData"]?.jsonObject
            ?.get("videoId")?.jsonPrimitive?.contentOrNull
        val videoId = (playlistItemVideoId ?: overlayVideoId)?.takeIf { it.isNotBlank() } ?: return null

        val flexColumns = renderer["flexColumns"]?.jsonArray.orEmpty()
        val title = flexColumns.getOrNull(0)?.jsonObject
            ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
            ?.get("text")?.jsonObject
            ?.get("runs")?.jsonArray
            ?.firstOrNull()?.jsonObject
            ?.get("text")?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() }
            ?: return null

        val artistRuns = flexColumns.getOrNull(1)?.jsonObject
            ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
            ?.get("text")?.jsonObject
            ?.get("runs")?.jsonArray
            .orEmpty()
            .mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
            .filter { it.isNotBlank() && it != " • " && it != "•" }
        val artist = artistRuns.firstOrNull() ?: "Unknown Artist"
        val thumbnail = extractThumbnail(renderer["thumbnail"]?.jsonObject)

        return Track(
            id = "yt_$videoId",
            sourceId = "yt_$videoId",
            title = title,
            artist = artist,
            coverUrl = thumbnail,
        )
    }

    private fun extractThumbnail(container: JsonObject?): String? =
        container?.get("musicThumbnailRenderer")?.jsonObject
            ?.get("thumbnail")?.jsonObject
            ?.get("thumbnails")?.jsonArray
            ?.lastOrNull()?.jsonObject
            ?.get("url")?.jsonPrimitive?.contentOrNull

    companion object {
        const val MOODS_AND_GENRES_BROWSE_ID = "FEmusic_moods_and_genres"
        private const val CLIENT_NAME = "WEB_REMIX"
        private const val CLIENT_VERSION = "1.20240916.01.00"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }
}
