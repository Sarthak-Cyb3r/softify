package com.softify.shared.network

import com.softify.shared.db.currentTimeMs
import com.softify.shared.domain.Track
import com.softify.shared.domain.TrackMatcher
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

@Serializable
enum class AuthService {
    @SerialName("spotify") SPOTIFY,
    @SerialName("apple_music") APPLE_MUSIC,
    @SerialName("tidal") TIDAL,
    @SerialName("youtube_music") YOUTUBE_MUSIC,
}

@Serializable
data class ServiceAuthTokens(
    val service: AuthService,
    @SerialName("bearer_token") val bearerToken: String? = null,
    @SerialName("cookie_header") val cookieHeader: String? = null,
    val sapisid: String? = null,
    @SerialName("visitor_data") val visitorData: String? = null,
    @SerialName("music_user_token") val musicUserToken: String? = null,
    @SerialName("account_name") val accountName: String? = null,
    @SerialName("account_email") val accountEmail: String? = null,
    @SerialName("captured_at_ms") val capturedAtMs: Long = currentTimeMs(),
    @SerialName("expires_at_ms") val expiresAtMs: Long? = null,
) {
    fun effectiveSapisid(): String? =
        sapisid?.takeIf { it.isNotBlank() }
            ?: extractCookieValue(cookieHeader, "SAPISID")
            ?: extractCookieValue(cookieHeader, "__Secure-3PAPISID")
            ?: extractCookieValue(cookieHeader, "__Secure-1PAPISID")

    fun isExpired(nowMs: Long = currentTimeMs()): Boolean =
        expiresAtMs != null && nowMs >= expiresAtMs

    fun hasValidCredentials(nowMs: Long = currentTimeMs()): Boolean {
        if (isExpired(nowMs)) return false
        return when (service) {
            AuthService.SPOTIFY, AuthService.TIDAL -> !bearerToken.isNullOrBlank()
            AuthService.APPLE_MUSIC -> !bearerToken.isNullOrBlank() && !musicUserToken.isNullOrBlank()
            AuthService.YOUTUBE_MUSIC -> !effectiveSapisid().isNullOrBlank() && !cookieHeader.isNullOrBlank()
        }
    }

    companion object {
        fun extractCookieValue(cookieHeader: String?, name: String): String? {
            if (cookieHeader.isNullOrBlank()) return null
            val prefix = "$name="
            return cookieHeader.split(';')
                .asSequence()
                .map { it.trim() }
                .firstOrNull { it.startsWith(prefix) }
                ?.substringAfter('=')
                ?.takeIf { it.isNotBlank() }
        }
    }
}

/**
 * Generates YouTube InnerTube `SAPISIDHASH <timestamp>_<sha1>` Authorization headers
 * for `https://music.youtube.com` using pure-Kotlin SHA-1.
 */
object SapisidHashGenerator {
    const val DEFAULT_ORIGIN = "https://music.youtube.com"

    fun generate(
        sapisid: String,
        origin: String = DEFAULT_ORIGIN,
        timestampSeconds: Long = currentTimeMs() / 1000L,
    ): String {
        require(sapisid.isNotBlank()) { "SAPISID must not be blank" }
        val payload = "$timestampSeconds $sapisid $origin"
        val digestHex = sha1Hex(payload.encodeToByteArray())
        return "SAPISIDHASH ${timestampSeconds}_$digestHex"
    }

    fun generateFromTokens(
        tokens: ServiceAuthTokens,
        origin: String = DEFAULT_ORIGIN,
        timestampSeconds: Long = currentTimeMs() / 1000L,
    ): String? {
        val sapisid = tokens.effectiveSapisid() ?: return null
        return generate(sapisid = sapisid, origin = origin, timestampSeconds = timestampSeconds)
    }

    internal fun sha1Hex(input: ByteArray): String {
        val bitLen = input.size.toLong() * 8L
        val paddedLen = ((input.size + 8) / 64 + 1) * 64
        val padded = ByteArray(paddedLen)
        input.copyInto(padded)
        padded[input.size] = 0x80.toByte()
        for (i in 0 until 8) {
            padded[paddedLen - 1 - i] = ((bitLen ushr (i * 8)) and 0xFF).toByte()
        }

        var h0 = 0x67452301
        var h1 = 0xEFCDAB89.toInt()
        var h2 = 0x98BADCFE.toInt()
        var h3 = 0x10325476
        var h4 = 0xC3D2E1F0.toInt()

        val w = IntArray(80)
        var offset = 0
        while (offset < paddedLen) {
            for (i in 0 until 16) {
                val base = offset + i * 4
                w[i] = ((padded[base].toInt() and 0xFF) shl 24) or
                    ((padded[base + 1].toInt() and 0xFF) shl 16) or
                    ((padded[base + 2].toInt() and 0xFF) shl 8) or
                    (padded[base + 3].toInt() and 0xFF)
            }
            for (i in 16 until 80) {
                val v = w[i - 3] xor w[i - 8] xor w[i - 14] xor w[i - 16]
                w[i] = (v shl 1) or (v ushr 31)
            }

            var a = h0
            var b = h1
            var c = h2
            var d = h3
            var e = h4

            for (i in 0 until 80) {
                val (f, k) = when (i) {
                    in 0..19 -> ((b and c) or (b.inv() and d)) to 0x5A827999
                    in 20..39 -> (b xor c xor d) to 0x6ED9EBA1
                    in 40..59 -> ((b and c) or (b and d) or (c and d)) to 0x8F1BBCDC.toInt()
                    else -> (b xor c xor d) to 0xCA62C1D6.toInt()
                }
                val temp = ((a shl 5) or (a ushr 27)) + f + e + k + w[i]
                e = d
                d = c
                c = (b shl 30) or (b ushr 2)
                b = a
                a = temp
            }

            h0 += a
            h1 += b
            h2 += c
            h3 += d
            h4 += e
            offset += 64
        }

        return buildString(40) {
            appendHexInt(h0)
            appendHexInt(h1)
            appendHexInt(h2)
            appendHexInt(h3)
            appendHexInt(h4)
        }
    }

    private fun StringBuilder.appendHexInt(value: Int) {
        for (shift in 28 downTo 0 step 4) {
            val nibble = (value ushr shift) and 0xF
            append(HEX_CHARS[nibble])
        }
    }

    private const val HEX_CHARS = "0123456789abcdef"
}

/**
 * WebView JavaScript hook that intercepts `window.fetch` and `XMLHttpRequest`
 * to capture Bearer tokens, `Music-User-Token`, `X-Goog-Visitor-Id`, and `SAPISID` cookies.
 */
object CaptureHookScript {
    fun buildScript(service: AuthService? = null): String {
        val serviceHint = when (service) {
            AuthService.SPOTIFY -> "spotify"
            AuthService.APPLE_MUSIC -> "apple_music"
            AuthService.TIDAL -> "tidal"
            AuthService.YOUTUBE_MUSIC -> "youtube_music"
            null -> "auto"
        }
        return """
            (function() {
              if (window.__softifyAuthHookInstalled) return;
              window.__softifyAuthHookInstalled = true;

              var state = {
                service: "$serviceHint",
                bearerToken: null,
                musicUserToken: null,
                visitorData: null,
                cookieHeader: null,
                sapisid: null
              };

              function inferService(url) {
                if (state.service !== "auto") return state.service;
                var u = (url || location.href || "").toLowerCase();
                if (u.indexOf("spotify.com") !== -1) return "spotify";
                if (u.indexOf("music.apple.com") !== -1) return "apple_music";
                if (u.indexOf("tidal.com") !== -1) return "tidal";
                if (u.indexOf("music.youtube.com") !== -1 || u.indexOf("youtube.com") !== -1) return "youtube_music";
                return "auto";
              }

              function readCookieValue(cookieStr, key) {
                if (!cookieStr) return null;
                var parts = cookieStr.split(";");
                for (var i = 0; i < parts.length; i++) {
                  var item = parts[i].trim();
                  if (item.indexOf(key + "=") === 0) {
                    return item.substring(key.length + 1);
                  }
                }
                return null;
              }

              var lastEmitSignature = "";
              function emitTokens(url) {
                try {
                  var cookies = document.cookie || "";
                  if (cookies) {
                    state.cookieHeader = cookies;
                    state.sapisid = readCookieValue(cookies, "SAPISID") ||
                      readCookieValue(cookies, "__Secure-3PAPISID") ||
                      readCookieValue(cookies, "__Secure-1PAPISID") ||
                      state.sapisid;
                  }
                  var svc = inferService(url);
                  if (svc === "auto") return;
                  var hasUseful = Boolean(state.bearerToken || state.musicUserToken || state.sapisid);
                  if (!hasUseful) return;

                  var payload = JSON.stringify({
                    service: svc,
                    bearer_token: state.bearerToken,
                    cookie_header: state.cookieHeader,
                    sapisid: state.sapisid,
                    visitor_data: state.visitorData,
                    music_user_token: state.musicUserToken,
                    captured_at_ms: Date.now()
                  });
                  if (payload === lastEmitSignature) return;
                  lastEmitSignature = payload;

                  if (window.SoftifyAuthBridge && typeof window.SoftifyAuthBridge.onTokensCaptured === "function") {
                    window.SoftifyAuthBridge.onTokensCaptured(payload);
                  } else if (window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.softifyAuth) {
                    window.webkit.messageHandlers.softifyAuth.postMessage(payload);
                  } else {
                    console.debug("__SOFTIFY_AUTH__" + payload);
                  }
                } catch (_) {}
              }

              function inspectHeader(name, value) {
                if (!name || value === undefined || value === null) return;
                var lower = String(name).toLowerCase();
                var val = String(value);
                if (lower === "authorization") {
                  if (val.toLowerCase().indexOf("bearer ") === 0) {
                    state.bearerToken = val.substring(7).trim();
                  }
                } else if (lower === "music-user-token") {
                  state.musicUserToken = val.trim();
                } else if (lower === "x-goog-visitor-id") {
                  state.visitorData = val.trim();
                }
              }

              function inspectHeadersObject(headers) {
                if (!headers) return;
                if (typeof headers.forEach === "function") {
                  headers.forEach(function(v, k) { inspectHeader(k, v); });
                } else if (Array.isArray(headers)) {
                  for (var i = 0; i < headers.length; i++) {
                    if (headers[i] && headers[i].length >= 2) inspectHeader(headers[i][0], headers[i][1]);
                  }
                } else if (typeof headers === "object") {
                  var keys = Object.keys(headers);
                  for (var j = 0; j < keys.length; j++) {
                    inspectHeader(keys[j], headers[keys[j]]);
                  }
                }
              }

              var origFetch = window.fetch;
              if (typeof origFetch === "function") {
                window.fetch = function(input, init) {
                  var reqUrl = typeof input === "string" ? input : (input && input.url) || "";
                  if (input && typeof input === "object" && input.headers) {
                    inspectHeadersObject(input.headers);
                  }
                  if (init && init.headers) {
                    inspectHeadersObject(init.headers);
                  }
                  emitTokens(reqUrl);
                  return origFetch.apply(this, arguments);
                };
              }

              var origOpen = XMLHttpRequest.prototype.open;
              var origSetHeader = XMLHttpRequest.prototype.setRequestHeader;
              var origSend = XMLHttpRequest.prototype.send;

              XMLHttpRequest.prototype.open = function(method, url) {
                this.__softifyUrl = url;
                return origOpen.apply(this, arguments);
              };
              XMLHttpRequest.prototype.setRequestHeader = function(name, value) {
                inspectHeader(name, value);
                return origSetHeader.apply(this, arguments);
              };
              XMLHttpRequest.prototype.send = function() {
                emitTokens(this.__softifyUrl || "");
                return origSend.apply(this, arguments);
              };

              emitTokens(location.href);
            })();
        """.trimIndent()
    }
}

@Serializable
data class YouTubeAccountInfo(
    @SerialName("account_name") val accountName: String,
    @SerialName("channel_handle") val channelHandle: String? = null,
    val email: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
)

class YouTubeAccountSyncClient(
    private val client: HttpClient = createSoftifyHttpClient(),
) {
    suspend fun likeTrack(videoId: String, tokens: ServiceAuthTokens): Boolean =
        postLikeAction("like/like", videoId, tokens)

    suspend fun unlikeTrack(videoId: String, tokens: ServiceAuthTokens): Boolean =
        postLikeAction("like/removelike", videoId, tokens)

    suspend fun addToPlaylist(
        playlistId: String,
        videoIds: List<String>,
        tokens: ServiceAuthTokens,
    ): Boolean {
        val cleanIds = videoIds.map(::normalizeVideoId).filter { it.isNotBlank() }
        if (cleanIds.isEmpty()) return true
        val cleanPlaylistId = playlistId.removePrefix("VL").trim()
        if (cleanPlaylistId.isBlank()) return false

        val payload = buildJsonObject {
            putContext(tokens.visitorData)
            put("playlistId", cleanPlaylistId)
            put(
                "actions",
                buildJsonArray {
                    for (id in cleanIds) {
                        add(
                            buildJsonObject {
                                put("action", "ACTION_ADD_VIDEO")
                                put("addedVideoId", id)
                            },
                        )
                    }
                },
            )
        }
        val response = postAuthenticated("browse/edit_playlist", payload, tokens) ?: return false
        val status = response["status"]?.jsonPrimitive?.contentOrNull
        return status == null || status.equals("STATUS_SUCCEEDED", ignoreCase = true)
    }

    suspend fun fetchLikedPlaylist(
        tokens: ServiceAuthTokens,
        maxTracks: Int = 500,
    ): List<Track> {
        val tracks = mutableListOf<Track>()
        var continuation: String? = null
        var firstRequest = true

        while (tracks.size < maxTracks && (firstRequest || !continuation.isNullOrBlank())) {
            val payload = buildJsonObject {
                putContext(tokens.visitorData)
                if (firstRequest) {
                    put("browseId", LIKED_MUSIC_BROWSE_ID)
                } else {
                    put("continuation", continuation!!)
                }
            }
            firstRequest = false
            val root = postAuthenticated("browse", payload, tokens) ?: break
            val parsed = parseLikedTracksPage(root)
            tracks += parsed.first
            continuation = parsed.second
        }

        return tracks.distinctBy { it.id }.take(maxTracks)
    }

    suspend fun fetchAccountInfo(tokens: ServiceAuthTokens): YouTubeAccountInfo? {
        val payload = buildJsonObject {
            putContext(tokens.visitorData)
        }
        val root = postAuthenticated("account/account_menu", payload, tokens) ?: return null
        val header = findActiveAccountHeader(root) ?: return null

        val accountName = extractRunsText(header["accountName"]?.jsonObject) ?: return null
        val channelHandle = extractRunsText(header["channelHandle"]?.jsonObject)
        val email = extractRunsText(header["email"]?.jsonObject)
        val avatarUrl = header["accountPhoto"]?.jsonObject
            ?.get("thumbnails")?.jsonArray
            ?.lastOrNull()?.jsonObject
            ?.get("url")?.jsonPrimitive?.contentOrNull

        return YouTubeAccountInfo(
            accountName = accountName,
            channelHandle = channelHandle,
            email = email,
            avatarUrl = avatarUrl,
        )
    }

    private suspend fun postLikeAction(
        endpoint: String,
        rawVideoId: String,
        tokens: ServiceAuthTokens,
    ): Boolean {
        val videoId = normalizeVideoId(rawVideoId)
        if (videoId.isBlank()) return false
        val payload = buildJsonObject {
            putContext(tokens.visitorData)
            putJsonObject("target") {
                put("videoId", videoId)
            }
        }
        return postAuthenticated(endpoint, payload, tokens) != null
    }

    private suspend fun postAuthenticated(
        endpoint: String,
        payload: JsonObject,
        tokens: ServiceAuthTokens,
    ): JsonObject? {
        val authHeader = SapisidHashGenerator.generateFromTokens(tokens) ?: return null
        val cookieHeader = tokens.cookieHeader?.takeIf { it.isNotBlank() } ?: return null

        val response = runCatching {
            client.post("https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false") {
                contentType(ContentType.Application.Json)
                header("Authorization", authHeader)
                header("Cookie", cookieHeader)
                header("Origin", SapisidHashGenerator.DEFAULT_ORIGIN)
                header("X-Origin", SapisidHashGenerator.DEFAULT_ORIGIN)
                header("Referer", "${SapisidHashGenerator.DEFAULT_ORIGIN}/")
                header("X-Goog-AuthUser", "0")
                tokens.visitorData?.takeIf { it.isNotBlank() }?.let {
                    header("X-Goog-Visitor-Id", it)
                }
                header("X-YouTube-Client-Name", "67")
                header("X-YouTube-Client-Version", CLIENT_VERSION)
                header("User-Agent", DESKTOP_UA)
                setBody(payload.toString())
            }
        }.getOrNull() ?: return null

        if (!response.status.isSuccess()) return null
        val raw = runCatching { response.bodyAsText() }.getOrNull() ?: return null
        return runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull()
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putContext(visitorData: String?) {
        putJsonObject("context") {
            putJsonObject("client") {
                put("clientName", CLIENT_NAME)
                put("clientVersion", CLIENT_VERSION)
                put("hl", "en")
                put("gl", "US")
                if (!visitorData.isNullOrBlank()) {
                    put("visitorData", visitorData)
                }
            }
        }
    }

    private fun parseLikedTracksPage(root: JsonObject): Pair<List<Track>, String?> {
        val shelf = root["contents"]?.jsonObject
            ?.get("singleColumnBrowseResultsRenderer")?.jsonObject
            ?.get("tabs")?.jsonArray
            ?.firstOrNull()?.jsonObject
            ?.get("tabRenderer")?.jsonObject
            ?.get("content")?.jsonObject
            ?.get("sectionListRenderer")?.jsonObject
            ?.get("contents")?.jsonArray
            ?.firstOrNull()?.jsonObject
            ?.get("musicPlaylistShelfRenderer")?.jsonObject

        val continuationContents = root["continuationContents"]?.jsonObject
            ?.get("musicPlaylistShelfContinuation")?.jsonObject

        val container = shelf ?: continuationContents ?: return emptyList<Track>() to null
        val contents = container["contents"]?.jsonArray.orEmpty()
        val tracks = contents.mapNotNull { elem ->
            val renderer = (elem as? JsonObject)
                ?.get("musicResponsiveListItemRenderer") as? JsonObject
                ?: return@mapNotNull null
            parseResponsiveTrack(renderer)
        }

        val nextContinuation = container["continuations"]?.jsonArray
            ?.firstOrNull()?.jsonObject
            ?.get("nextContinuationData")?.jsonObject
            ?.get("continuation")?.jsonPrimitive?.contentOrNull
            ?: contents.lastOrNull()?.jsonObject
                ?.get("continuationItemRenderer")?.jsonObject
                ?.get("continuationEndpoint")?.jsonObject
                ?.get("continuationCommand")?.jsonObject
                ?.get("token")?.jsonPrimitive?.contentOrNull

        return tracks to nextContinuation
    }

    private fun parseResponsiveTrack(renderer: JsonObject): Track? {
        val playlistItemVideoId = renderer["playlistItemData"]?.jsonObject
            ?.get("videoId")?.jsonPrimitive?.contentOrNull
        val overlayVideoId = renderer["overlay"]?.jsonObject
            ?.get("musicItemThumbnailOverlayRenderer")?.jsonObject
            ?.get("content")?.jsonObject
            ?.get("musicPlayButtonRenderer")?.jsonObject
            ?.get("playNavigationEndpoint")?.jsonObject
            ?.get("watchEndpoint")?.jsonObject
            ?.get("videoId")?.jsonPrimitive?.contentOrNull
        val videoId = (playlistItemVideoId ?: overlayVideoId)?.takeIf { it.isNotBlank() } ?: return null

        val flexColumns = renderer["flexColumns"]?.jsonArray.orEmpty()
        val title = flexColumns.getOrNull(0)?.jsonObject
            ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
            ?.get("text")?.jsonObject
            ?.let(::extractRunsText)
            ?: return null

        val artistRuns = flexColumns.getOrNull(1)?.jsonObject
            ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
            ?.get("text")?.jsonObject
            ?.get("runs")?.jsonArray
            .orEmpty()
            .mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
            .filter { it.isNotBlank() && it != " • " && it != "•" }
        val artist = artistRuns.firstOrNull() ?: "Unknown Artist"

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
            coverUrl = coverUrl,
            isLiked = true,
        )
    }

    private fun findActiveAccountHeader(root: JsonObject): JsonObject? {
        val actions = root["actions"]?.jsonArray.orEmpty()
        for (action in actions) {
            val popup = action.jsonObject["openPopupAction"]?.jsonObject
                ?.get("popup")?.jsonObject
                ?.get("multiPageMenuRenderer")?.jsonObject
                ?: continue
            val header = popup["header"]?.jsonObject
                ?.get("activeAccountHeaderRenderer")?.jsonObject
            if (header != null) return header
        }
        return null
    }

    private fun extractRunsText(obj: JsonObject?): String? =
        obj?.get("runs")?.jsonArray
            ?.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
            ?.joinToString("")
            ?.trim()
            ?.takeIf { it.isNotBlank() }

    private fun normalizeVideoId(rawId: String): String =
        rawId.removePrefix("yt_").trim()

    companion object {
        const val LIKED_MUSIC_BROWSE_ID = "FEmusic_liked_videos"
        private const val CLIENT_NAME = "WEB_REMIX"
        private const val CLIENT_VERSION = "1.20240916.01.00"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }
}

@Serializable
enum class SyncRollbackActionType {
    @SerialName("remove_added_track") REMOVE_ADDED_TRACK,
    @SerialName("restore_removed_track") RESTORE_REMOVED_TRACK,
    @SerialName("restore_deleted_key") RESTORE_DELETED_KEY,
}

@Serializable
data class SyncRollbackAction(
    val type: SyncRollbackActionType,
    val track: Track? = null,
    @SerialName("target_index") val targetIndex: Int? = null,
    @SerialName("track_key") val trackKey: String? = null,
)

@Serializable
data class SyncRollbackPlan(
    @SerialName("snapshot_id") val snapshotId: String,
    @SerialName("playlist_id") val playlistId: String,
    @SerialName("restored_tracks") val restoredTracks: List<Track>,
    @SerialName("restored_deleted_keys") val restoredDeletedKeys: Set<String>,
    @SerialName("restored_synced_keys") val restoredSyncedKeys: Set<String>,
    val actions: List<SyncRollbackAction>,
    val summary: String,
)

@Serializable
data class SyncUndoSnapshot(
    @SerialName("snapshot_id") val snapshotId: String,
    @SerialName("playlist_id") val playlistId: String,
    @SerialName("playlist_name") val playlistName: String,
    @SerialName("created_at_ms") val createdAtMs: Long = currentTimeMs(),
    @SerialName("pre_sync_tracks") val preSyncTracks: List<Track>,
    @SerialName("pre_sync_deleted_keys") val preSyncDeletedKeys: Set<String> = emptySet(),
    @SerialName("pre_sync_synced_keys") val preSyncSyncedKeys: Set<String> = emptySet(),
    @SerialName("post_sync_tracks") val postSyncTracks: List<Track> = emptyList(),
) {
    fun buildRollbackPlan(): SyncRollbackPlan {
        val preIds = preSyncTracks.map { it.id }.toSet()
        val postIds = postSyncTracks.map { it.id }.toSet()

        val actions = buildList {
            for (added in postSyncTracks) {
                if (added.id !in preIds) {
                    add(SyncRollbackAction(type = SyncRollbackActionType.REMOVE_ADDED_TRACK, track = added))
                }
            }
            preSyncTracks.forEachIndexed { idx, original ->
                if (original.id !in postIds) {
                    add(
                        SyncRollbackAction(
                            type = SyncRollbackActionType.RESTORE_REMOVED_TRACK,
                            track = original,
                            targetIndex = idx,
                        ),
                    )
                }
            }
        }

        val addedCount = actions.count { it.type == SyncRollbackActionType.REMOVE_ADDED_TRACK }
        val removedCount = actions.count { it.type == SyncRollbackActionType.RESTORE_REMOVED_TRACK }
        val summary = "Rollback '$playlistName': remove $addedCount added, restore $removedCount removed"

        return SyncRollbackPlan(
            snapshotId = snapshotId,
            playlistId = playlistId,
            restoredTracks = preSyncTracks,
            restoredDeletedKeys = preSyncDeletedKeys,
            restoredSyncedKeys = preSyncSyncedKeys,
            actions = actions,
            summary = summary,
        )
    }

    fun serialize(): String = SoftifyJson.encodeToString(serializer(), this)

    companion object {
        fun deserialize(json: String): SyncUndoSnapshot =
            SoftifyJson.decodeFromString(serializer(), json)
    }
}

@Serializable
data class PlaylistSyncResult(
    @SerialName("playlist_id") val playlistId: String,
    @SerialName("merged_tracks") val mergedTracks: List<Track>,
    @SerialName("added_tracks") val addedTracks: List<Track>,
    @SerialName("skipped_deleted_tracks") val skippedDeletedTracks: List<Track>,
    @SerialName("removed_tracks") val removedTracks: List<Track>,
    @SerialName("local_only_tracks") val localOnlyTracks: List<Track>,
    @SerialName("updated_deleted_keys") val updatedDeletedKeys: Set<String>,
    @SerialName("updated_synced_keys") val updatedSyncedKeys: Set<String>,
    @SerialName("undo_snapshot") val undoSnapshot: SyncUndoSnapshot,
)

/**
 * Incremental track-key differ using [TrackMatcher] so user-deleted tracks stay deleted
 * across subsequent playlist syncs, while producing a serializable [SyncUndoSnapshot].
 */
class ImportedPlaylistSyncer(
    private val matcher: TrackMatcher = TrackMatcher(),
) {
    fun trackKey(track: Track): String {
        val normTitle = TrackMatcher.normalizeTitle(track.title)
        val primaryArtist = TrackMatcher.splitArtists(track.artist).firstOrNull().orEmpty()
        val normArtist = TrackMatcher.normalizeText(primaryArtist.ifEmpty { track.artist })
        return "$normTitle|$normArtist"
    }

    fun recordUserDeletion(
        deletedTrack: Track,
        existingDeletedKeys: Set<String>,
    ): Set<String> = existingDeletedKeys + trackKey(deletedTrack)

    fun sync(
        playlistId: String,
        playlistName: String,
        localTracks: List<Track>,
        remoteTracks: List<Track>,
        userDeletedKeys: Set<String> = emptySet(),
        lastSyncedKeys: Set<String> = emptySet(),
        pruneRemovedRemoteTracks: Boolean = false,
        snapshotId: String = "sync_${playlistId}_${currentTimeMs()}",
    ): PlaylistSyncResult {
        val localByKey = linkedMapOf<String, Track>()
        for (track in localTracks) {
            localByKey.putIfAbsent(trackKey(track), track)
        }

        val remoteByKey = linkedMapOf<String, Track>()
        for (track in remoteTracks) {
            remoteByKey.putIfAbsent(trackKey(track), track)
        }

        val addedTracks = mutableListOf<Track>()
        val skippedDeletedTracks = mutableListOf<Track>()

        for (remote in remoteTracks) {
            val key = trackKey(remote)
            if (key in userDeletedKeys) {
                skippedDeletedTracks += remote
                continue
            }
            val alreadyLocal = key in localByKey || matcher.pickBest(remote, localTracks) != null
            if (!alreadyLocal) {
                addedTracks += remote
            }
        }

        val removedTracks = mutableListOf<Track>()
        val localOnlyTracks = mutableListOf<Track>()
        val survivingLocal = mutableListOf<Track>()

        for (local in localTracks) {
            val key = trackKey(local)
            val presentInRemote = key in remoteByKey || matcher.pickBest(local, remoteTracks) != null
            if (presentInRemote) {
                survivingLocal += local
            } else if (key in lastSyncedKeys && pruneRemovedRemoteTracks) {
                removedTracks += local
            } else {
                survivingLocal += local
                if (key !in lastSyncedKeys) {
                    localOnlyTracks += local
                }
            }
        }

        val mergedTracks = survivingLocal + addedTracks
        val updatedSyncedKeys = remoteByKey.keys
            .filterNot { it in userDeletedKeys }
            .toSet()

        val snapshot = SyncUndoSnapshot(
            snapshotId = snapshotId,
            playlistId = playlistId,
            playlistName = playlistName,
            preSyncTracks = localTracks,
            preSyncDeletedKeys = userDeletedKeys,
            preSyncSyncedKeys = lastSyncedKeys,
            postSyncTracks = mergedTracks,
        )

        return PlaylistSyncResult(
            playlistId = playlistId,
            mergedTracks = mergedTracks,
            addedTracks = addedTracks,
            skippedDeletedTracks = skippedDeletedTracks,
            removedTracks = removedTracks,
            localOnlyTracks = localOnlyTracks,
            updatedDeletedKeys = userDeletedKeys,
            updatedSyncedKeys = updatedSyncedKeys,
            undoSnapshot = snapshot,
        )
    }

    fun undoSync(snapshot: SyncUndoSnapshot): SyncRollbackPlan =
        snapshot.buildRollbackPlan()
}
