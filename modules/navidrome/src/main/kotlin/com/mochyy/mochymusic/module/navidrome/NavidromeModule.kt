package com.mochyy.mochymusic.module.navidrome

import com.mochyy.mochymusic.module.AccountState
import com.mochyy.mochymusic.module.CatalogTrack
import com.mochyy.mochymusic.module.DiagnosticStep
import com.mochyy.mochymusic.module.FieldKind
import com.mochyy.mochymusic.module.HttpRequest
import com.mochyy.mochymusic.module.HttpResponse
import com.mochyy.mochymusic.module.IntegrationAlbum
import com.mochyy.mochymusic.module.IntegrationArtist
import com.mochyy.mochymusic.module.IntegrationCapability
import com.mochyy.mochymusic.module.IntegrationCategory
import com.mochyy.mochymusic.module.IntegrationHistoryEntry
import com.mochyy.mochymusic.module.IntegrationPlaylist
import com.mochyy.mochymusic.module.IntegrationProfile
import com.mochyy.mochymusic.module.IntegrationSearchResult
import com.mochyy.mochymusic.module.IntegrationShelf
import com.mochyy.mochymusic.module.IntegrationTrack
import com.mochyy.mochymusic.module.MatchedTrack
import com.mochyy.mochymusic.module.ModuleChoice
import com.mochyy.mochymusic.module.ModuleFeature
import com.mochyy.mochymusic.module.ModuleField
import com.mochyy.mochymusic.module.ModuleFields
import com.mochyy.mochymusic.module.ModuleHost
import com.mochyy.mochymusic.module.ModuleInfo
import com.mochyy.mochymusic.module.ResolveResult
import com.mochyy.mochymusic.module.ServiceHeaders
import com.mochyy.mochymusic.module.ServiceIds
import com.mochyy.mochymusic.module.ServiceIntegrationModule
import com.mochyy.mochymusic.module.SourceModule
import com.mochyy.mochymusic.module.SourceStream
import com.mochyy.mochymusic.module.StreamFormat
import com.mochyy.mochymusic.module.StreamOption
import com.mochyy.mochymusic.module.TrackMatcher
import com.mochyy.mochymusic.module.TrackQuery
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.OffsetDateTime
import java.util.concurrent.ConcurrentHashMap

/**
 * Standalone Navidrome / OpenSubsonic (Subsonic REST API v1.16.1) source + integration module.
 * Supports bit-perfect lossless raw streaming, transcoding, search3, playlists, starred songs,
 * saved albums, genres, personalized home shelves, similar-song recommendations, and two-way writes.
 */
class NavidromeModule : SourceModule, ServiceIntegrationModule, ModuleFields {

    override val info = ModuleInfo(
        id = Id,
        name = "Navidrome",
        version = "1.0",
        description = "Streams lossless audio from your Navidrome / OpenSubsonic server and integrates your library, playlists, albums, genres, and starred songs",
    )

    override val adds: Set<ModuleFeature> = setOf(ModuleFeature.AudioSource, ModuleFeature.Integration)

    override val integrationCapabilities: Set<IntegrationCapability> = setOf(
        IntegrationCapability.Playlists,
        IntegrationCapability.Albums,
        IntegrationCapability.LikedSongs,
        IntegrationCapability.History,
        IntegrationCapability.LinkCopy,
        IntegrationCapability.Playback,
        IntegrationCapability.Search,
        IntegrationCapability.Recommendations,
        IntegrationCapability.MadeForYou,
        IntegrationCapability.Radio,
        IntegrationCapability.WriteLibrary,
        IntegrationCapability.WritePlaylists,
    )

    override val fields: List<ModuleField> = listOf(
        ModuleField(
            id = FieldServerUrl,
            label = "Server URL",
            kind = FieldKind.Text,
            hint = "https://music.example.com",
            description = "Your Navidrome or OpenSubsonic server address. For LAN or Tailscale servers, enable Local network & Tailscale in Security & privacy.",
        ),
        ModuleField(
            id = FieldUsername,
            label = "Username",
            kind = FieldKind.Text,
            hint = "username",
        ),
        ModuleField(
            id = FieldPassword,
            label = "Password",
            kind = FieldKind.Text,
            hint = "password",
        ),
        ModuleField(
            id = FieldAuthMode,
            label = "Auth mode",
            kind = FieldKind.Select,
            default = AuthToken,
            options = listOf(
                StreamOption(AuthToken, "Token (MD5 + salt)", "Recommended for Navidrome and Subsonic 1.13+"),
                StreamOption(AuthLegacy, "Legacy (hex password)", "Compatibility fallback for older Subsonic proxies"),
            ),
        ),
    )

    override val choices: List<ModuleChoice> = listOf(
        ModuleChoice(
            id = ChoiceQuality,
            label = "Stream",
            options = listOf(
                StreamOption(OptionRaw, "Original / Lossless", "Streams the source file untouched (FLAC, ALAC, WAV, Opus, MP3)"),
                StreamOption(OptionFlac, "FLAC", "Server-side lossless FLAC stream"),
                StreamOption(OptionOpus192, "Opus 192", "Transparent high-efficiency Opus at 192 kbps"),
                StreamOption(OptionMp3_320, "MP3 320", "High-bitrate MP3 transcode at 320 kbps"),
                StreamOption(OptionMp3_192, "MP3 192", "Data-saving MP3 transcode at 192 kbps"),
            ),
        ),
    )

    private lateinit var host: ModuleHost
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val random = SecureRandom()

    private data class CachedSong(
        val id: String,
        val title: String,
        val artist: String,
        val album: String?,
        val durationMs: Long?,
        val suffix: String?,
        val bitRateKbps: Int?,
        val sampleRateHz: Int?,
        val bitDepth: Int?,
        val coverArtId: String?,
    ) {
        fun toCatalogTrack(): CatalogTrack = CatalogTrack(
            id = id,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
        )
    }

    private val songById = ConcurrentHashMap<String, CachedSong>()
    private val matchCache = ConcurrentHashMap<String, CachedSong>()
    private val missCache = ConcurrentHashMap<String, Long>()
    @Volatile private var playlistsCache: Pair<Long, List<IntegrationPlaylist>>? = null

    override fun attach(host: ModuleHost) {
        this.host = host
    }

    override fun onFields(values: Map<String, String>) {
        val url = values[FieldServerUrl]?.trim().orEmpty()
        val user = values[FieldUsername]?.trim().orEmpty()
        val pass = values[FieldPassword].orEmpty()
        val auth = values[FieldAuthMode]?.trim().orEmpty()
        if (url.isNotEmpty()) serverUrl = normalizeServerUrl(url)
        if (user.isNotEmpty()) username = user
        if (pass.isNotEmpty()) password = pass
        if (auth == AuthToken || auth == AuthLegacy) authMode = auth
    }

    // ---- encrypted credential storage ---------------------------------------------------------

    private var serverUrl: String?
        get() = host.storage.get(KeyServerUrl)
        set(value) = host.storage.set(KeyServerUrl, value?.let(::normalizeServerUrl)?.takeIf { it.isNotBlank() })

    private var username: String?
        get() = host.storage.get(KeyUsername)
        set(value) = host.storage.set(KeyUsername, value?.trim()?.takeIf { it.isNotBlank() })

    private var password: String?
        get() = host.storage.get(KeyPassword)
        set(value) = host.storage.set(KeyPassword, value?.takeIf { it.isNotEmpty() })

    private var authMode: String
        get() = host.storage.get(KeyAuthMode) ?: AuthToken
        set(value) = host.storage.set(KeyAuthMode, value)

    private var verified: Boolean
        get() = host.storage.get(KeyVerified) == "true"
        set(value) = host.storage.set(KeyVerified, if (value) "true" else null)

    private var serverVersionLabel: String?
        get() = host.storage.get(KeyServerVersion)
        set(value) = host.storage.set(KeyServerVersion, value)

    private fun hasCredentials(): Boolean =
        !serverUrl.isNullOrBlank() && !username.isNullOrBlank() && !password.isNullOrEmpty()

    private fun hostLabel(url: String? = serverUrl): String {
        val raw = url?.takeIf { it.isNotBlank() } ?: return "Navidrome"
        return runCatching { URI(raw).host?.takeIf { it.isNotBlank() } }.getOrNull() ?: raw
    }

    override fun accountState(): AccountState = when {
        !hasCredentials() -> AccountState.SignedOut
        host.storage.get(KeyExpired) != null -> AccountState.Expired(host.storage.get(KeyExpired)!!)
        verified -> AccountState.SignedIn(host.storage.get(KeyAccountLabel) ?: "${username.orEmpty()} @ ${hostLabel()}")
        else -> AccountState.SignedOut
    }

    override fun profile(): IntegrationProfile? {
        if (accountState() !is AccountState.SignedIn) return null
        return IntegrationProfile(
            displayName = username ?: "Navidrome",
            handle = hostLabel(),
            planLabel = serverVersionLabel ?: "OpenSubsonic",
            profileUrl = serverUrl,
        )
    }

    /**
     * Accepts credentials submitted directly from the Navidrome Integration screen (keeping the password
     * inside Mochy's encrypted SecretVault). Call [verifyAccount] next to ping /rest/ping.view.
     */
    override fun onSignInHeader(name: String, value: String, url: String): Boolean {
        val key = name.trim().lowercase()
        when (key) {
            ServiceHeaders.NAVIDROME_CREDENTIALS -> {
                val obj = runCatching { json.parseToJsonElement(value) as? JsonObject }.getOrNull() ?: return false
                val u = obj.str("url") ?: url.trim().takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                val user = obj.str("username")
                val pass = (obj["password"] as? JsonPrimitive)?.contentOrNull
                val auth = obj.str("authMode")?.lowercase()
                if (!u.isNullOrBlank()) serverUrl = normalizeServerUrl(u)
                if (!user.isNullOrBlank()) username = user
                if (!pass.isNullOrEmpty()) password = pass
                if (auth == AuthToken || auth == AuthLegacy) authMode = auth
                host.storage.set(KeyExpired, null)
                return hasCredentials()
            }
            HeaderServerUrl -> {
                if (value.isNotBlank()) serverUrl = normalizeServerUrl(value)
                return hasCredentials()
            }
            HeaderUsername -> {
                if (value.isNotBlank()) username = value.trim()
                return hasCredentials()
            }
            HeaderPassword -> {
                if (value.isNotEmpty()) password = value
                return hasCredentials()
            }
            HeaderAuthMode -> {
                val lower = value.trim().lowercase()
                if (lower == AuthToken || lower == AuthLegacy) authMode = lower
                return hasCredentials()
            }
            else -> return false
        }
    }

    override suspend fun verifyAccount(): AccountState {
        if (!hasCredentials()) {
            verified = false
            return AccountState.SignedOut
        }
        val ping = callSubsonic("ping")
        if (ping.errorMessage != null) {
            verified = false
            host.storage.set(KeyExpired, ping.errorMessage)
            return AccountState.Expired(ping.errorMessage)
        }
        val obj = ping.payload ?: run {
            verified = false
            val reason = "Server didn't return a valid Subsonic response. Check the URL and Security & privacy network settings."
            host.storage.set(KeyExpired, reason)
            return AccountState.Expired(reason)
        }
        val type = obj.str("type")?.replaceFirstChar { it.uppercase() } ?: "Navidrome"
        val srvVer = obj.str("serverVersion") ?: obj.str("version")
        val versionLabel = listOfNotNull(type, srvVer).joinToString(" ").ifBlank { "OpenSubsonic" }
        val label = "${username.orEmpty()} @ ${hostLabel()}"
        verified = true
        serverVersionLabel = versionLabel
        host.storage.set(KeyAccountLabel, label)
        host.storage.set(KeyExpired, null)
        return AccountState.SignedIn(label)
    }

    override fun signOut() {
        AllStorageKeys.forEach { host.storage.set(it, null) }
        trimMemory()
    }

    override fun trimMemory() {
        songById.clear()
        matchCache.clear()
        missCache.clear()
        playlistsCache = null
    }

    // ---- streaming (SourceModule) -------------------------------------------------------------

    override suspend fun resolve(track: TrackQuery, picks: Map<String, String>): ResolveResult =
        resolveInternal(track, picks) {}

    override suspend fun diagnose(
        track: TrackQuery,
        picks: Map<String, String>,
        report: (DiagnosticStep) -> Unit,
    ): ResolveResult = resolveInternal(track, picks, report)

    private fun resolveInternal(
        track: TrackQuery,
        picks: Map<String, String>,
        report: (DiagnosticStep) -> Unit,
    ): ResolveResult {
        if (accountState() !is AccountState.SignedIn) {
            return ResolveResult.Unavailable("Connect your Navidrome server first")
        }

        report(DiagnosticStep("Search", null, "Searching Navidrome for \"${track.title}\"…"))
        val matched = findSongForQuery(track)
        if (matched == null) {
            report(DiagnosticStep("Search", false, "Not found on Navidrome"))
            return ResolveResult.NotFound("Not found on Navidrome")
        }
        val confidence = TrackMatcher.score(track, matched.toCatalogTrack()).coerceAtLeast(0.75f)
        report(DiagnosticStep("Search", true, "${matched.title} — ${matched.artist} (${(confidence * 100).toInt()}%)"))

        val qualityPick = picks[ChoiceQuality] ?: OptionRaw
        val streamParams = mutableMapOf("id" to matched.id)
        val (codec, qualityLabel) = when (qualityPick) {
            OptionFlac -> {
                streamParams["format"] = "flac"
                "FLAC" to formatLosslessLabel("FLAC", matched.bitDepth, matched.sampleRateHz, null)
            }
            OptionOpus192 -> {
                streamParams["format"] = "opus"
                streamParams["maxBitRate"] = "192"
                "OPUS" to "Opus 192"
            }
            OptionMp3_320 -> {
                streamParams["format"] = "mp3"
                streamParams["maxBitRate"] = "320"
                "MP3" to "MP3 320"
            }
            OptionMp3_192 -> {
                streamParams["format"] = "mp3"
                streamParams["maxBitRate"] = "192"
                "MP3" to "MP3 192"
            }
            else -> {
                streamParams["format"] = "raw"
                val rawCodec = matched.suffix?.uppercase()?.ifBlank { null } ?: "AUDIO"
                val label = formatLosslessLabel(rawCodec, matched.bitDepth, matched.sampleRateHz, matched.bitRateKbps)
                rawCodec to label
            }
        }

        val streamUrl = buildEndpointUrl("stream", streamParams)
            ?: return ResolveResult.Unavailable("Navidrome server URL missing")
        report(DiagnosticStep("Stream", true, "Direct stream ready ($qualityLabel)"))

        return ResolveResult.Found(
            SourceStream(
                url = streamUrl,
                format = StreamFormat.Progressive,
                headers = mapOf("User-Agent" to ClientUserAgent),
                sourceLabel = "Navidrome",
                qualityLabel = qualityLabel,
                matched = MatchedTrack(
                    id = matched.id,
                    title = matched.title,
                    artist = matched.artist,
                    album = matched.album,
                    durationMs = matched.durationMs,
                    confidence = confidence,
                ),
                codec = codec,
                sampleRateHz = if (qualityPick == OptionRaw || qualityPick == OptionFlac) matched.sampleRateHz else null,
            ),
        )
    }

    private fun findSongForQuery(track: TrackQuery): CachedSong? {
        val cacheKey = "${track.title.lowercase()}|${track.artists.joinToString(",").lowercase()}|${track.durationMs?.div(5000)}"
        matchCache[cacheKey]?.let { return it }
        missCache[cacheKey]?.let { if (System.currentTimeMillis() - it < MissTtlMs) return null }

        // 1. Check already-cached songs from recent Navidrome search/playlists/albums (0 network calls!)
        if (songById.isNotEmpty()) {
            val bestCached = songById.values.maxByOrNull { TrackMatcher.score(track, it.toCatalogTrack()) }
            if (bestCached != null && TrackMatcher.score(track, bestCached.toCatalogTrack()) >= 0.86f) {
                cacheMatch(cacheKey, bestCached)
                return bestCached
            }
        }

        // 2. Search Navidrome via search3 (first with title + lead artist, then clean title fallback)
        val leadArtist = track.artists.firstOrNull().orEmpty()
        val cleanTitle = track.title.replace(Regex("""\s*[\[(].*?[\])]"""), "").trim().ifBlank { track.title }
        val queries = listOfNotNull(
            "$cleanTitle $leadArtist".trim().takeIf { it.isNotBlank() },
            cleanTitle.takeIf { it.isNotBlank() && !it.equals("$cleanTitle $leadArtist".trim(), ignoreCase = true) },
        )

        val candidates = LinkedHashMap<String, CachedSong>()
        for (q in queries) {
            val res = callSubsonic(
                "search3",
                mapOf("query" to q, "songCount" to "15", "albumCount" to "0", "artistCount" to "0"),
            )
            val songs = (res.payload?.obj("searchResult3")?.get("song") as? JsonArray).orEmpty()
            songs.forEach { el ->
                (el as? JsonObject)?.let(::parseCachedSong)?.let { s ->
                    candidates[s.id] = s
                    rememberSong(s)
                }
            }
            val currentBest = candidates.values.maxByOrNull { TrackMatcher.score(track, it.toCatalogTrack()) }
            if (currentBest != null && TrackMatcher.score(track, currentBest.toCatalogTrack()) >= 0.82f) {
                cacheMatch(cacheKey, currentBest)
                return currentBest
            }
        }

        val best = candidates.values.maxByOrNull { TrackMatcher.score(track, it.toCatalogTrack()) }
        val score = best?.let { TrackMatcher.score(track, it.toCatalogTrack()) } ?: 0f
        if (best != null && score >= 0.68f) {
            cacheMatch(cacheKey, best)
            return best
        }
        if (missCache.size > 512) missCache.clear()
        missCache[cacheKey] = System.currentTimeMillis()
        return null
    }

    // ---- service integration: library, search, home, genres & two-way writes ------------------

    override suspend fun playlists(limit: Int): List<IntegrationPlaylist> {
        if (accountState() !is AccountState.SignedIn) return emptyList()
        val now = System.currentTimeMillis()
        playlistsCache?.let { (at, cached) ->
            if (now - at < 45_000L && cached.isNotEmpty()) return cached.take(limit.coerceIn(1, 500) + 1)
        }
        val out = mutableListOf<IntegrationPlaylist>()

        // 1. Virtual Starred Songs collection
        val starred = callSubsonic("getStarred2")
        val starredSongs = (starred.payload?.obj("starred2")?.get("song") as? JsonArray).orEmpty()
        out += IntegrationPlaylist(
            id = StarredId,
            name = "Starred Songs",
            description = "Starred tracks on your Navidrome server",
            trackCount = starredSongs.size,
            ownerName = username,
            artworkUrl = starredSongs.firstOrNull()?.let { (it as? JsonObject)?.str("coverArt")?.let(::coverArtUrl) },
            shareUrl = shareUrlFor("starred", "songs"),
            isLiked = true,
            isEditable = true,
        )

        // 2. Server playlists
        val res = callSubsonic("getPlaylists")
        val list = (res.payload?.obj("playlists")?.get("playlist") as? JsonArray).orEmpty()
        list.take(limit.coerceIn(1, 500)).forEach { el ->
            val p = el as? JsonObject ?: return@forEach
            val id = p.str("id") ?: return@forEach
            val name = p.str("name") ?: "Untitled playlist"
            val owner = p.str("owner")
            out += IntegrationPlaylist(
                id = id,
                name = name,
                description = p.str("comment")?.takeIf { it.isNotBlank() },
                trackCount = p.int("songCount"),
                ownerName = owner,
                artworkUrl = p.str("coverArt")?.let(::coverArtUrl),
                shareUrl = shareUrlFor("playlist", id),
                isEditable = owner == null || owner.equals(username, ignoreCase = true),
            )
        }
        playlistsCache = now to out.toList()
        return out
    }

    override suspend fun playlistTracks(playlist: IntegrationPlaylist): List<IntegrationTrack> {
        if (accountState() !is AccountState.SignedIn) return emptyList()
        if (playlist.id == StarredId || playlist.isLiked) {
            val res = callSubsonic("getStarred2")
            return (res.payload?.obj("starred2")?.get("song") as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonObject)?.let(::parseIntegrationTrack) }
        }
        val res = callSubsonic("getPlaylist", mapOf("id" to playlist.id))
        return (res.payload?.obj("playlist")?.get("entry") as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.let(::parseIntegrationTrack) }
    }

    override suspend fun savedAlbums(limit: Int): List<IntegrationAlbum> {
        if (accountState() !is AccountState.SignedIn) return emptyList()
        val size = limit.coerceIn(1, 500)
        val res = callSubsonic("getAlbumList2", mapOf("type" to "alphabeticalByName", "size" to size.toString()))
        return parseAlbumList(res.payload?.obj("albumList2")?.get("album") as? JsonArray)
    }

    override suspend fun albumTracks(album: IntegrationAlbum): List<IntegrationTrack> {
        if (accountState() !is AccountState.SignedIn) return emptyList()
        val res = callSubsonic("getAlbum", mapOf("id" to album.id))
        return (res.payload?.obj("album")?.get("song") as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.let(::parseIntegrationTrack) }
    }

    override suspend fun listeningHistory(limit: Int): List<IntegrationHistoryEntry> {
        if (accountState() !is AccountState.SignedIn) return emptyList()
        val wanted = limit.coerceIn(1, 60)
        val res = callSubsonic("getAlbumList2", mapOf("type" to "recent", "size" to "10"))
        val albums = parseAlbumList(res.payload?.obj("albumList2")?.get("album") as? JsonArray)
        val entries = mutableListOf<IntegrationHistoryEntry>()
        for (alb in albums.take(8)) {
            val albumRes = callSubsonic("getAlbum", mapOf("id" to alb.id))
            val songs = (albumRes.payload?.obj("album")?.get("song") as? JsonArray).orEmpty()
            songs.forEach { el ->
                val obj = el as? JsonObject ?: return@forEach
                val playCount = obj.int("playCount") ?: 0
                val playedMs = parseIsoMs(obj.str("played"))
                if (playCount > 0 || playedMs != null || entries.size < wanted) {
                    parseIntegrationTrack(obj, playedAtOverride = playedMs)?.let { track ->
                        entries += IntegrationHistoryEntry(
                            track = track,
                            playedAtMs = playedMs,
                            contextName = alb.name,
                            contextUrl = alb.shareUrl,
                        )
                    }
                }
            }
            if (entries.size >= wanted * 2) break
        }
        return entries
            .sortedByDescending { it.playedAtMs ?: 0L }
            .distinctBy { it.track.id ?: "${it.track.title}|${it.track.artist}" }
            .take(wanted)
    }

    override suspend fun search(query: String, limit: Int): IntegrationSearchResult {
        if (accountState() !is AccountState.SignedIn) return IntegrationSearchResult()
        val clean = query.trim()
        if (clean.isEmpty()) return IntegrationSearchResult()
        val count = limit.coerceIn(1, 40)
        val res = callSubsonic(
            "search3",
            mapOf(
                "query" to clean,
                "songCount" to count.toString(),
                "albumCount" to count.coerceAtMost(20).toString(),
                "artistCount" to count.coerceAtMost(15).toString(),
            ),
        )
        val root = res.payload?.obj("searchResult3") ?: return IntegrationSearchResult()
        val tracks = (root["song"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.let(::parseIntegrationTrack) }
        val albums = parseAlbumList(root["album"] as? JsonArray)
        val artists = (root["artist"] as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o.str("id") ?: return@mapNotNull null
            val name = o.str("name") ?: return@mapNotNull null
            IntegrationArtist(
                id = id,
                name = name,
                artworkUrl = o.str("coverArt")?.let(::coverArtUrl) ?: o.str("artistImageUrl"),
                shareUrl = shareUrlFor("artist", id),
            )
        }
        val playlists = playlists(limit = 60)
            .filter { !it.isLiked && it.name.contains(clean, ignoreCase = true) }
            .take(10)
        return IntegrationSearchResult(tracks = tracks, albums = albums, artists = artists, playlists = playlists)
    }

    override suspend fun personalizedShelves(): List<IntegrationShelf> {
        if (accountState() !is AccountState.SignedIn) return emptyList()
        val shelves = mutableListOf<IntegrationShelf>()

        // 1. Recently Played Albums
        val recentAlbums = parseAlbumList(
            callSubsonic("getAlbumList2", mapOf("type" to "recent", "size" to "12"))
                .payload?.obj("albumList2")?.get("album") as? JsonArray,
        )
        if (recentAlbums.isNotEmpty()) {
            shelves += IntegrationShelf(
                id = "navidrome:recent",
                title = "Recently Played",
                subtitle = "From your Navidrome library",
                kind = "albums",
                albums = recentAlbums,
            )
        }

        // 2. Most Played Albums
        val frequentAlbums = parseAlbumList(
            callSubsonic("getAlbumList2", mapOf("type" to "frequent", "size" to "12"))
                .payload?.obj("albumList2")?.get("album") as? JsonArray,
        )
        if (frequentAlbums.isNotEmpty()) {
            shelves += IntegrationShelf(
                id = "navidrome:frequent",
                title = "Most Played",
                subtitle = "Heavy rotation on Navidrome",
                kind = "albums",
                albums = frequentAlbums,
            )
        }

        // 3. Recently Added Albums
        val newestAlbums = parseAlbumList(
            callSubsonic("getAlbumList2", mapOf("type" to "newest", "size" to "12"))
                .payload?.obj("albumList2")?.get("album") as? JsonArray,
        )
        if (newestAlbums.isNotEmpty()) {
            shelves += IntegrationShelf(
                id = "navidrome:newest",
                title = "Recently Added",
                subtitle = "Fresh additions to your server",
                kind = "albums",
                albums = newestAlbums,
            )
        }

        // 4. Starred Songs
        val starred = (callSubsonic("getStarred2").payload?.obj("starred2")?.get("song") as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.let(::parseIntegrationTrack) }
        if (starred.size >= 4) {
            shelves += IntegrationShelf(
                id = "navidrome:starred",
                title = "Starred Favorites",
                subtitle = "Tracks you starred on Navidrome",
                kind = "tracks",
                tracks = starred.take(16),
            )
        }

        // 5. Random Mix
        val randomSongs = (callSubsonic("getRandomSongs", mapOf("size" to "16"))
            .payload?.obj("randomSongs")?.get("song") as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.let(::parseIntegrationTrack) }
        if (randomSongs.size >= 4) {
            shelves += IntegrationShelf(
                id = "navidrome:random",
                title = "Library Shuffle Mix",
                subtitle = "Randomly picked from your Navidrome collection",
                kind = "tracks",
                tracks = randomSongs,
            )
        }

        return shelves
    }

    override suspend fun recommendations(
        seedTracks: List<String>,
        seedArtists: List<String>,
        limit: Int,
    ): List<IntegrationTrack> {
        if (accountState() !is AccountState.SignedIn) return emptyList()
        val count = limit.coerceIn(1, 50)
        val seedId = seedTracks.firstOrNull { it.isNotBlank() } ?: seedArtists.firstOrNull { it.isNotBlank() }
        if (seedId != null) {
            val sim = callSubsonic("getSimilarSongs2", mapOf("id" to seedId, "count" to count.toString()))
            val tracks = (sim.payload?.obj("similarSongs2")?.get("song") as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonObject)?.let(::parseIntegrationTrack) }
            if (tracks.isNotEmpty()) return tracks.take(count)
        }
        val randomRes = callSubsonic("getRandomSongs", mapOf("size" to count.toString()))
        return (randomRes.payload?.obj("randomSongs")?.get("song") as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.let(::parseIntegrationTrack) }
            .take(count)
    }

    override suspend fun categories(): List<IntegrationCategory> {
        if (accountState() !is AccountState.SignedIn) return emptyList()
        val res = callSubsonic("getGenres")
        val raw = (res.payload?.obj("genres")?.get("genre") as? JsonArray).orEmpty()
            .mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val name = o.str("value")?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val songCount = o.int("songCount") ?: 0
                name to songCount
            }
            .sortedByDescending { it.second }
            .take(40)
        return raw.mapIndexed { idx, (name, _) ->
            IntegrationCategory(
                id = "navidrome:genre:$idx",
                title = name,
                subtitle = "Server Genres",
                colorHex = NavidromeGenrePalette[idx % NavidromeGenrePalette.size],
                query = name,
            )
        }
    }

    override fun shareUrlFor(kind: String, id: String): String? {
        val base = serverUrl ?: return null
        return when (kind.lowercase()) {
            "playlist" -> "$base/app/#/playlist/$id/show"
            "album" -> "$base/app/#/album/$id/show"
            "artist" -> "$base/app/#/artist/$id/show"
            "starred" -> "$base/app/#/song?filter=%7B%22starred%22%3Atrue%7D"
            else -> "$base/app/#/song/$id/show"
        }
    }

    override suspend fun matchTrackLink(
        title: String,
        artists: List<String>,
        album: String?,
        durationMs: Long?,
        isrc: String?,
    ): String? {
        if (accountState() !is AccountState.SignedIn) return null
        val found = findSongForQuery(TrackQuery(title = title, artists = artists, album = album, durationMs = durationMs, isrc = isrc))
            ?: return null
        return shareUrlFor("track", found.id)
    }

    override suspend fun setTrackLiked(trackId: String, liked: Boolean): Boolean {
        if (accountState() !is AccountState.SignedIn || trackId.isBlank()) return false
        val endpoint = if (liked) "star" else "unstar"
        val ok = callSubsonic(endpoint, mapOf("id" to trackId)).ok
        if (ok) playlistsCache = null
        return ok
    }

    override suspend fun createServicePlaylist(name: String, description: String?): IntegrationPlaylist? {
        if (accountState() !is AccountState.SignedIn || name.isBlank()) return null
        val res = callSubsonic("createPlaylist", mapOf("name" to name.trim()))
        if (!res.ok) return null
        playlistsCache = null
        val pl = res.payload?.obj("playlist")
        val id = pl?.str("id") ?: return null
        return IntegrationPlaylist(
            id = id,
            name = pl.str("name") ?: name.trim(),
            description = description,
            ownerName = username,
            shareUrl = shareUrlFor("playlist", id),
            isEditable = true,
        )
    }

    override suspend fun renameServicePlaylist(playlistId: String, newName: String): Boolean {
        if (accountState() !is AccountState.SignedIn || playlistId.isBlank() || newName.isBlank()) return false
        val ok = callSubsonic("updatePlaylist", mapOf("playlistId" to playlistId, "name" to newName.trim())).ok
        if (ok) playlistsCache = null
        return ok
    }

    override suspend fun addTracksToPlaylist(playlistId: String, trackIds: List<String>): Boolean {
        if (accountState() !is AccountState.SignedIn || playlistId.isBlank() || trackIds.isEmpty()) return false
        val params = listOf("playlistId" to playlistId) + trackIds.filter { it.isNotBlank() }.map { "songIdToAdd" to it }
        val ok = callSubsonicMulti("updatePlaylist", params).ok
        if (ok) playlistsCache = null
        return ok
    }

    override suspend fun removeTracksFromPlaylist(playlistId: String, trackIds: List<String>): Boolean {
        if (accountState() !is AccountState.SignedIn || playlistId.isBlank() || trackIds.isEmpty()) return false
        val removeSet = trackIds.toSet()
        val plRes = callSubsonic("getPlaylist", mapOf("id" to playlistId))
        val entries = (plRes.payload?.obj("playlist")?.get("entry") as? JsonArray).orEmpty()
        val indices = entries.mapIndexedNotNull { idx, el ->
            val id = (el as? JsonObject)?.str("id")
            if (id != null && id in removeSet) idx else null
        }
        if (indices.isEmpty()) return false
        val params = listOf("playlistId" to playlistId) + indices.map { "songIndexToRemove" to it.toString() }
        val ok = callSubsonicMulti("updatePlaylist", params).ok
        if (ok) playlistsCache = null
        return ok
    }

    // ---- Subsonic HTTP plumbing ---------------------------------------------------------------

    private data class SubsonicCallResult(
        val ok: Boolean,
        val payload: JsonObject? = null,
        val errorMessage: String? = null,
    )

    private fun callSubsonic(endpoint: String, params: Map<String, String> = emptyMap()): SubsonicCallResult =
        callSubsonicMulti(endpoint, params.entries.map { it.key to it.value })

    private fun callSubsonicMulti(endpoint: String, params: List<Pair<String, String>>): SubsonicCallResult {
        val url = buildEndpointUrlMulti(endpoint, params)
            ?: return SubsonicCallResult(false, errorMessage = "Server URL or credentials not configured.")
        val response: HttpResponse = try {
            host.http(
                HttpRequest(
                    url = url,
                    headers = mapOf(
                        "Accept" to "application/json",
                        "User-Agent" to ClientUserAgent,
                    ),
                ),
            )
        } catch (e: Exception) {
            return SubsonicCallResult(
                false,
                errorMessage = e.message ?: "Couldn't reach Navidrome server. Check URL and Local network / Allow HTTP in Security & privacy.",
            )
        }
        if (!response.ok) {
            return SubsonicCallResult(
                false,
                errorMessage = "Server responded with HTTP ${response.code}. Check URL and credentials.",
            )
        }
        val root = runCatching { json.parseToJsonElement(response.text) as? JsonObject }.getOrNull()
            ?: return SubsonicCallResult(false, errorMessage = "Server did not return JSON (verify Navidrome URL).")
        val sub = root.obj("subsonic-response") ?: root
        val status = sub.str("status")
        if (status.equals("ok", ignoreCase = true)) {
            return SubsonicCallResult(true, payload = sub)
        }
        val err = sub.obj("error")
        val code = err?.int("code")
        val msg = err?.str("message") ?: when (code) {
            40 -> "Wrong username or password."
            50 -> "User is not authorized for this action."
            else -> "Navidrome returned status '${status ?: "failed"}'."
        }
        return SubsonicCallResult(false, payload = sub, errorMessage = msg)
    }

    internal fun buildEndpointUrl(endpoint: String, params: Map<String, String> = emptyMap()): String? =
        buildEndpointUrlMulti(endpoint, params.entries.map { it.key to it.value })

    private fun buildEndpointUrlMulti(endpoint: String, params: List<Pair<String, String>>): String? {
        val base = serverUrl?.takeIf { it.isNotBlank() } ?: return null
        val user = username?.takeIf { it.isNotBlank() } ?: return null
        val pass = password?.takeIf { it.isNotEmpty() } ?: return null
        val authParams = if (authMode == AuthLegacy) {
            listOf("u" to user, "p" to "enc:${hexEncode(pass.toByteArray(Charsets.UTF_8))}")
        } else {
            val salt = randomSalt()
            val token = md5Hex(pass + salt)
            listOf("u" to user, "t" to token, "s" to salt)
        }
        val all = authParams + listOf("v" to SubsonicApiVersion, "c" to ClientName, "f" to "json") + params
        val qs = all.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
        return "$base/rest/$endpoint.view?$qs"
    }

    private fun coverArtUrl(coverArtId: String): String? =
        buildEndpointUrl("getCoverArt", mapOf("id" to coverArtId, "size" to "600"))

    // ---- JSON parsers -------------------------------------------------------------------------

    private fun parseCachedSong(obj: JsonObject): CachedSong? {
        val id = obj.str("id") ?: return null
        val title = obj.str("title") ?: return null
        val artist = obj.str("artist") ?: obj.str("displayArtist") ?: "Unknown Artist"
        val durSec = obj.long("duration")
        return CachedSong(
            id = id,
            title = title,
            artist = artist,
            album = obj.str("album"),
            durationMs = durSec?.takeIf { it > 0 }?.times(1000L),
            suffix = obj.str("suffix"),
            bitRateKbps = obj.int("bitRate"),
            sampleRateHz = obj.int("samplingRate"),
            bitDepth = obj.int("bitDepth"),
            coverArtId = obj.str("coverArt"),
        )
    }

    private fun parseIntegrationTrack(obj: JsonObject, playedAtOverride: Long? = null): IntegrationTrack? {
        val cached = parseCachedSong(obj) ?: return null
        rememberSong(cached)
        val isrc = (obj["isrc"] as? JsonArray)?.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }
            ?: obj.str("isrc")
        return IntegrationTrack(
            id = cached.id,
            title = cached.title,
            artist = cached.artist,
            album = cached.album,
            durationMs = cached.durationMs,
            artworkUrl = cached.coverArtId?.let(::coverArtUrl),
            shareUrl = shareUrlFor("track", cached.id),
            isrc = isrc,
            addedAtMs = parseIsoMs(obj.str("created")) ?: parseIsoMs(obj.str("starred")),
            playedAtMs = playedAtOverride ?: parseIsoMs(obj.str("played")),
            sourceId = Id,
        )
    }

    private fun parseAlbumList(array: JsonArray?): List<IntegrationAlbum> = array.orEmpty().mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val id = o.str("id") ?: return@mapNotNull null
        val name = o.str("name") ?: o.str("title") ?: return@mapNotNull null
        IntegrationAlbum(
            id = id,
            name = name,
            artist = o.str("artist") ?: o.str("displayArtist").orEmpty(),
            trackCount = o.int("songCount"),
            releaseYear = o.int("year")?.takeIf { it > 0 }?.toString(),
            artworkUrl = o.str("coverArt")?.let(::coverArtUrl),
            shareUrl = shareUrlFor("album", id),
            addedAtMs = parseIsoMs(o.str("created")),
        )
    }

    private fun rememberSong(song: CachedSong) {
        if (songById.size > 1500) songById.clear()
        songById[song.id] = song
    }

    private fun cacheMatch(key: String, song: CachedSong) {
        if (matchCache.size > 512) matchCache.clear()
        matchCache[key] = song
    }

    private fun randomSalt(): String {
        val bytes = ByteArray(6)
        random.nextBytes(bytes)
        return hexEncode(bytes)
    }

    private fun md5Hex(input: String): String =
        hexEncode(MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8)))

    private fun hexEncode(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun parseIsoMs(raw: String?): Long? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

    companion object {
        const val Id = ServiceIds.NAVIDROME
        const val StarredId = "navidrome:starred"

        const val FieldServerUrl = "server_url"
        const val FieldUsername = "username"
        const val FieldPassword = "password"
        const val FieldAuthMode = "auth_mode"

        const val AuthToken = "token"
        const val AuthLegacy = "legacy"

        const val HeaderServerUrl = "x-navidrome-url"
        const val HeaderUsername = "x-navidrome-user"
        const val HeaderPassword = "x-navidrome-pass"
        const val HeaderAuthMode = "x-navidrome-auth"

        const val ChoiceQuality = "quality"
        const val OptionRaw = "raw"
        const val OptionFlac = "flac"
        const val OptionOpus192 = "opus192"
        const val OptionMp3_320 = "mp3_320"
        const val OptionMp3_192 = "mp3_192"

        private const val SubsonicApiVersion = "1.16.1"
        private const val ClientName = "Mochy"
        private const val ClientUserAgent = "Mochy/10.0 (OpenSubsonic)"
        private const val MissTtlMs = 15L * 60 * 1000

        private const val KeyServerUrl = "server_url"
        private const val KeyUsername = "username"
        private const val KeyPassword = "password"
        private const val KeyAuthMode = "auth_mode"
        private const val KeyVerified = "verified"
        private const val KeyExpired = "expired"
        private const val KeyAccountLabel = "account_label"
        private const val KeyServerVersion = "server_version"

        private val AllStorageKeys = listOf(
            KeyServerUrl, KeyUsername, KeyPassword, KeyAuthMode,
            KeyVerified, KeyExpired, KeyAccountLabel, KeyServerVersion,
        )

        private val NavidromeGenrePalette = longArrayOf(
            0xFF3478F6L, 0xFF00C7BEL, 0xFF5856D6L, 0xFFFF9500L,
            0xFF30D158L, 0xFFAF52DEL, 0xFFFF2D55L, 0xFF64D2FFL,
            0xFFE67E22L, 0xFFD9383AL, 0xFF27856AL, 0xFF8D67ABL,
        )

        internal fun normalizeServerUrl(raw: String): String {
            var s = raw.trim()
            if (s.isEmpty()) return ""
            if (!s.startsWith("http://", ignoreCase = true) && !s.startsWith("https://", ignoreCase = true)) {
                s = "https://$s"
            }
            s = s.substringBefore('#').trimEnd('/')
            for (suffix in listOf("/app", "/rest")) {
                if (s.endsWith(suffix, ignoreCase = true)) {
                    s = s.dropLast(suffix.length).trimEnd('/')
                }
            }
            return s
        }

        internal fun formatLosslessLabel(codec: String, bitDepth: Int?, sampleRateHz: Int?, bitrateKbps: Int?): String {
            val parts = mutableListOf(codec)
            if (bitDepth != null && bitDepth > 0) parts += "${bitDepth}-bit"
            if (sampleRateHz != null && sampleRateHz > 0) {
                val khz = sampleRateHz / 1000.0
                val formatted = if (sampleRateHz % 1000 == 0) "${sampleRateHz / 1000}" else "%.1f".format(khz)
                parts += "$formatted kHz"
            } else if (bitrateKbps != null && bitrateKbps > 0 && codec !in setOf("FLAC", "ALAC", "WAV", "DSD")) {
                parts += "$bitrateKbps"
            }
            return parts.joinToString(" ")
        }
    }
}
