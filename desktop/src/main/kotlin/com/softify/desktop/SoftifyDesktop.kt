package com.softify.desktop

import com.mochyy.mochymusic.module.HttpRequest
import com.mochyy.mochymusic.module.HttpResponse
import com.mochyy.mochymusic.module.ModuleHost
import com.mochyy.mochymusic.module.ModuleStorage
import com.mochyy.mochymusic.module.ResolveResult
import com.mochyy.mochymusic.module.SourceStream
import com.mochyy.mochymusic.module.TrackQuery
import com.mochyy.mochymusic.module.jiosaavn.JioSaavnModule
import com.mochyy.mochymusic.module.monochrome.MonochromeModule
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.nio.ByteBuffer
import java.time.Duration
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.pow

/** Persistent key-value storage for Linux desktop modules under ~/.local/share/softify. */
class FileModuleStorage(private val file: File) : ModuleStorage {
    private val lock = Any()
    private val props = Properties().apply {
        if (file.exists()) {
            file.inputStream().use { load(it) }
        }
    }

    override fun get(key: String): String? = synchronized(lock) {
        props.getProperty(key)
    }

    override fun set(key: String, value: String?) = synchronized(lock) {
        if (value == null) props.remove(key) else props.setProperty(key, value)
        file.parentFile?.mkdirs()
        file.outputStream().use { props.store(it, "Softify Linux Module Storage") }
    }
}

/** JDK HttpClient-backed ModuleHost so pure-JVM Softify modules run natively on Linux. */
class DesktopModuleHost(private val moduleId: String) : ModuleHost {
    private val dataDir = File(System.getProperty("user.home"), ".local/share/softify/modules/$moduleId")
    override val storage: ModuleStorage = FileModuleStorage(File(dataDir, "prefs.properties"))
    override val folder: File = dataDir.apply { mkdirs() }

    private val client: HttpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(15))
        .build()

    override fun http(request: HttpRequest): HttpResponse {
        val builder = java.net.http.HttpRequest.newBuilder(URI.create(request.url))
            .timeout(Duration.ofSeconds(25))
        request.headers.forEach { (k, v) -> builder.header(k, v) }
        if (request.contentType != null && request.headers.keys.none { it.equals("Content-Type", ignoreCase = true) }) {
            builder.header("Content-Type", request.contentType!!)
        }
        val bodyPublisher = if (request.body != null) {
            java.net.http.HttpRequest.BodyPublishers.ofByteArray(request.body)
        } else {
            java.net.http.HttpRequest.BodyPublishers.noBody()
        }
        builder.method(request.method, bodyPublisher)
        val resp = client.send(builder.build(), java.net.http.HttpResponse.BodyHandlers.ofByteArray())
        val headers = resp.headers().map().mapKeys { it.key.lowercase() }
            .mapValues { it.value.firstOrNull().orEmpty() }
        return HttpResponse(resp.statusCode(), resp.body(), headers)
    }

    override fun log(message: String) {
        System.err.println("[softify:$moduleId] $message")
    }
}

data class DesktopImportedTrack(
    val title: String,
    val artists: List<String>,
    val album: String? = null,
    val durationMs: Long? = null,
)

/**
 * Resolves Spotify playlists (>100 tracks, up to 5,000) on Linux using live TOTP v61 + Pathfinder,
 * matching the Android LinkImporter implementation.
 */
object DesktopSpotifyImporter {
    private val json = Json { ignoreUnknownKeys = true }
    private const val TOTP_VERSION = 61
    private val TOTP_SECRET = ",7/*F(\"rLJ2oxaKL^f+E1xvP@N"
    private const val PATHFINDER_HASH = "9d10e82a075b6d371a5a8161fc8b1b802ca55971d52bb79d127a0251a432c57e"
    private const val USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val client: HttpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(15))
        .build()

    fun extractPlaylistId(url: String): String? {
        val match = Regex("""open\.spotify\.com/(?:intl-[a-z-]+/)?playlist/([A-Za-z0-9]+)""").find(url)
        return match?.groupValues?.getOrNull(1)
    }

    internal fun generateTotp(secretAscii: String, timeMillis: Long): String {
        val transformed = secretAscii.mapIndexed { idx, ch ->
            (ch.code xor ((idx % 33) + 9)).toString()
        }.joinToString("")
        val hexBytes = transformed.toByteArray(Charsets.UTF_8)
            .joinToString("") { "%02x".format(it) }
            .chunked(2)
            .map { it.toInt(16).toByte() }
            .toByteArray()

        val counter = timeMillis / 30_000L
        val counterBytes = ByteBuffer.allocate(8).putLong(counter).array()
        val mac = Mac.getInstance("HmacSHA1").apply {
            init(SecretKeySpec(hexBytes, "HmacSHA1"))
        }
        val hash = mac.doFinal(counterBytes)
        val offset = hash.last().toInt() and 0x0F
        val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)
        val otp = binary % 10.0.pow(6).toInt()
        return otp.toString().padStart(6, '0')
    }

    private fun getText(url: String, headers: Map<String, String> = emptyMap()): String {
        val builder = java.net.http.HttpRequest.newBuilder(URI.create(url))
            .header("User-Agent", USER_AGENT)
            .GET()
        headers.forEach { (k, v) -> builder.header(k, v) }
        val resp = client.send(builder.build(), java.net.http.HttpResponse.BodyHandlers.ofString())
        if (resp.statusCode() !in 200..299) {
            error("HTTP ${resp.statusCode()} for $url")
        }
        return resp.body()
    }

    private fun postJson(url: String, body: String, headers: Map<String, String> = emptyMap()): String {
        val builder = java.net.http.HttpRequest.newBuilder(URI.create(url))
            .header("User-Agent", USER_AGENT)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body))
        headers.forEach { (k, v) -> builder.header(k, v) }
        val resp = client.send(builder.build(), java.net.http.HttpResponse.BodyHandlers.ofString())
        if (resp.statusCode() !in 200..299) {
            error("HTTP ${resp.statusCode()} for $url")
        }
        return resp.body()
    }

    fun fetchPlaylist(url: String): Pair<String, List<DesktopImportedTrack>> {
        val playlistId = extractPlaylistId(url) ?: error("Invalid Spotify playlist URL: $url")
        val serverTimeJson = json.parseToJsonElement(
            getText("https://open.spotify.com/api/server-time")
        ).jsonObject
        val serverSeconds = serverTimeJson["serverTime"]?.jsonPrimitive?.content?.toLongOrNull()
            ?: (System.currentTimeMillis() / 1000L)
        val tsMs = serverSeconds * 1000L
        val totp = generateTotp(TOTP_SECRET, tsMs)

        val tokenUrl = "https://open.spotify.com/api/token?reason=init&productType=web-player" +
            "&totp=${URLEncoder.encode(totp, "UTF-8")}" +
            "&totpServer=${URLEncoder.encode(totp, "UTF-8")}" +
            "&totpVer=$TOTP_VERSION"
        val tokenObj = json.parseToJsonElement(getText(tokenUrl)).jsonObject
        val accessToken = tokenObj["accessToken"]?.jsonPrimitive?.content
            ?: error("Missing Spotify accessToken")
        val clientId = tokenObj["clientId"]?.jsonPrimitive?.content ?: ""

        val clientTokenBody = """{"client_data":{"client_version":"1.2.46.25.g7f189073","client_id":"$clientId","js_sdk_data":{"device_brand":"unknown","device_model":"unknown","os":"linux","os_version":"unknown","device_id":"softify-linux","device_type":"computer"}}}"""
        val clientTokenObj = json.parseToJsonElement(
            postJson("https://clienttoken.spotify.com/v1/clienttoken", clientTokenBody)
        ).jsonObject
        val clientToken = clientTokenObj["granted_token"]?.jsonObject?.get("token")?.jsonPrimitive?.content
            ?: error("Missing Spotify clientToken")

        var offset = 0
        val limit = 100
        var playlistTitle = "Spotify Playlist"
        val tracks = mutableListOf<DesktopImportedTrack>()

        while (tracks.size < 5000) {
            val queryUrl = "https://api-partner.spotify.com/pathfinder/v2/query" +
                "?operationName=fetchPlaylist" +
                "&variables=${URLEncoder.encode("""{"uri":"spotify:playlist:$playlistId","offset":$offset,"limit":$limit,"enableWatchFeedEntrypoint":false}""", "UTF-8")}" +
                "&extensions=${URLEncoder.encode("""{"persistedQuery":{"version":1,"sha256Hash":"$PATHFINDER_HASH"}}""", "UTF-8")}"
            val root = json.parseToJsonElement(
                getText(
                    queryUrl,
                    mapOf(
                        "Authorization" to "Bearer $accessToken",
                        "client-token" to clientToken,
                        "app-platform" to "WebPlayer",
                    ),
                )
            ).jsonObject

            val playlistV2 = root["data"]?.jsonObject?.get("playlistV2")?.jsonObject ?: break
            playlistV2["name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }?.let { playlistTitle = it }
            val content = playlistV2["content"]?.jsonObject ?: break
            val totalCount = content["totalCount"]?.jsonPrimitive?.intOrNull ?: 0
            val items: JsonArray = content["items"]?.jsonArray ?: break
            if (items.isEmpty()) break

            items.forEach { itemEl ->
                val data = itemEl.jsonObject["itemV2"]?.jsonObject?.get("data")?.jsonObject ?: return@forEach
                val name = data["name"]?.jsonPrimitive?.content ?: return@forEach
                val artists = data["artists"]?.jsonObject?.get("items")?.jsonArray
                    ?.mapNotNull { it.jsonObject["profile"]?.jsonObject?.get("name")?.jsonPrimitive?.content }
                    .orEmpty()
                val album = data["albumOfTrack"]?.jsonObject?.get("name")?.jsonPrimitive?.content
                val durationMs = data["trackDuration"]?.jsonObject?.get("totalMilliseconds")?.jsonPrimitive?.content?.toLongOrNull()
                tracks += DesktopImportedTrack(name, artists, album, durationMs)
            }

            offset += items.size
            if (offset >= totalCount) break
        }
        return playlistTitle to tracks
    }
}

/** Native Linux audio subprocess player using mpv or ffplay. */
class LinuxAudioPlayer {
    private var currentProcess: Process? = null

    fun play(stream: SourceStream): Boolean {
        stop()
        val playerBin = listOf("mpv", "ffplay").firstOrNull { bin ->
            runCatching { ProcessBuilder("which", bin).start().waitFor() == 0 }.getOrDefault(false)
        } ?: return false

        val cmd = when (playerBin) {
            "mpv" -> buildList {
                add("mpv")
                add("--no-video")
                add("--really-quiet")
                if (stream.headers.isNotEmpty()) {
                    val headerArg = stream.headers.entries.joinToString(",") { "${it.key}: ${it.value}" }
                    add("--http-header-fields=$headerArg")
                }
                add(stream.url)
            }
            else -> listOf("ffplay", "-nodisp", "-autoexit", "-loglevel", "quiet", stream.url)
        }
        currentProcess = ProcessBuilder(cmd).inheritIO().start()
        return true
    }

    fun stop() {
        currentProcess?.destroy()
        currentProcess = null
    }
}

class SoftifyLinuxEngine {
    private val jioSaavn = JioSaavnModule().apply { attach(DesktopModuleHost("jiosaavn")) }
    private val monochrome = MonochromeModule().apply { attach(DesktopModuleHost("monochrome")) }
    private val player = LinuxAudioPlayer()

    suspend fun resolve320(title: String, artists: List<String> = emptyList()): ResolveResult {
        val query = TrackQuery(title = title, artists = artists)
        val saavnPicks = mapOf(JioSaavnModule.ChoiceQuality to JioSaavnModule.Option320)
        val saavn = jioSaavn.resolve(query, saavnPicks)
        if (saavn is ResolveResult.Found) return saavn
        return monochrome.resolve(query, emptyMap())
    }

    fun playStream(stream: SourceStream): Boolean = player.play(stream)
    fun stop() = player.stop()
}

fun main(args: Array<String>) = runBlocking {
    val engine = SoftifyLinuxEngine()
    Runtime.getRuntime().addShutdownHook(Thread { engine.stop() })

    if (args.isEmpty()) {
        launchSoftifyComposeApp(engine)
        return@runBlocking
    }

    if (args[0] != "--cli") {
        when (args[0]) {
            "--resolve", "--play" -> {
                val query = args.drop(1).joinToString(" ").trim()
                if (query.isEmpty()) {
                    println("Usage: softify-linux --play <song name>")
                    return@runBlocking
                }
                handleResolve(engine, query, play = args[0] == "--play")
                if (args[0] == "--play") {
                    println("Press Enter to stop playback...")
                    readlnOrNull()
                    engine.stop()
                }
                return@runBlocking
            }
            "--import" -> {
                val url = args.getOrNull(1) ?: run {
                    println("Usage: softify-linux --import <spotify-playlist-url>")
                    return@runBlocking
                }
                val (title, tracks) = DesktopSpotifyImporter.fetchPlaylist(url)
                println("Imported \"$title\": ${tracks.size} tracks")
                tracks.take(15).forEachIndexed { idx, t ->
                    println("  ${idx + 1}. ${t.title} — ${t.artists.joinToString(", ")}")
                }
                if (tracks.size > 15) println("  ... and ${tracks.size - 15} more tracks")
                return@runBlocking
            }
        }
    }

    println("Softify Linux v5.0.0 (320 kbps AAC + >100 Spotify Imports)")
    println("Based on Mochy-Music (https://github.com/realidkroo/Mochy-Music)")
    println("Commands: play <query> | resolve <query> | import <spotify_url> | stop | quit")

    while (true) {
        print("softify> ")
        val line = readlnOrNull()?.trim() ?: break
        if (line.isEmpty()) continue
        val parts = line.split(" ", limit = 2)
        val cmd = parts[0].lowercase()
        val arg = parts.getOrNull(1)?.trim().orEmpty()
        when (cmd) {
            "quit", "exit", "q" -> {
                engine.stop()
                break
            }
            "stop" -> {
                engine.stop()
                println("Stopped.")
            }
            "resolve" -> handleResolve(engine, arg, play = false)
            "play" -> handleResolve(engine, arg, play = true)
            "import" -> runCatching {
                val (title, tracks) = DesktopSpotifyImporter.fetchPlaylist(arg)
                println("Imported \"$title\": ${tracks.size} tracks")
            }.onFailure { println("Import failed: ${it.message}") }
            else -> println("Unknown command: $cmd")
        }
    }
}

private suspend fun handleResolve(engine: SoftifyLinuxEngine, query: String, play: Boolean) {
    if (query.isBlank()) {
        println("Provide a song title.")
        return
    }
    val parts = query.split(" - ", limit = 2)
    val title = parts[0].trim()
    val artists = parts.getOrNull(1)?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
    when (val res = engine.resolve320(title, artists)) {
        is ResolveResult.Found -> {
            val s = res.stream
            println("[${s.sourceLabel} | ${s.qualityLabel} | ${s.codec ?: "AAC"}] ${s.matched.title} — ${s.matched.artist}")
            println("Stream: ${s.url}")
            if (play) {
                if (!engine.playStream(s)) {
                    println("Install mpv or ffplay to play audio directly from Softify Linux.")
                }
            }
        }
        is ResolveResult.NotFound -> println("Not found: ${res.reason}")
        is ResolveResult.Unavailable -> println("Unavailable: ${res.reason}")
    }
}
