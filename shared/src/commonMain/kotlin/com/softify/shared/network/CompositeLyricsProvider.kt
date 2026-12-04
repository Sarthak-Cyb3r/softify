package com.softify.shared.network

import com.softify.shared.domain.LyricLine
import com.softify.shared.domain.LyricWord
import com.softify.shared.domain.SyncedLyrics
import com.softify.shared.domain.Track
import com.softify.shared.engine.SoftifyCoreService
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt

class CompositeLyricsProvider(
    private val core: SoftifyCoreService,
    private val client: HttpClient = createSoftifyHttpClient(),
) {
    private val cache = mutableMapOf<String, SyncedLyrics?>()

    suspend fun fetchLyrics(track: Track): SyncedLyrics? {
        cache[track.id]?.let { return it }

        val candidates = coroutineScope {
            listOf(
                async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { fetchBetterLyricsTtml(track) } },
                async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { fetchYouLyPlus(track) } },
                async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { fetchLrclib(track) } },
                async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { fetchNetEase(track) } },
                async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { fetchQQMusic(track) } },
                async { withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { fetchKugou(track) } },
            ).awaitAll().filterNotNull()
        }

        val resolved = gradeAndPickBest(track, candidates) ?: return null

        if (cache.size >= MAX_CACHE_SIZE) {
            cache.keys.firstOrNull()?.let { cache.remove(it) }
        }
        cache[track.id] = resolved
        return resolved
    }

    /**
     * Grades [candidates] using Mochy Music's weighted hierarchy:
     * Script/Language -> Timing -> Features (Duet / Word / Background) -> Provider Order.
     */
    fun gradeAndPickBest(
        track: Track,
        candidates: List<SyncedLyrics>,
        orderFirst: Boolean = false,
    ): SyncedLyrics? {
        if (candidates.isEmpty()) return null
        val graded = candidates.mapIndexedNotNull { idx, lyrics ->
            val order = DEFAULT_PROVIDER_ORDER.indexOf(lyrics.providerName).let { if (it >= 0) it else idx }
            toCandidate(lyrics, order)
        }
        val providerCount = maxOf(DEFAULT_PROVIDER_ORDER.size, graded.size)
        return pickBest(track, graded, providerCount, orderFirst)?.synced
    }

    private fun toCandidate(synced: SyncedLyrics, order: Int): ProviderCandidate? {
        val sync = detectSyncKind(synced)
        if (sync == SyncKind.NONE) return null

        val text = synced.lines.joinToString("\n") { it.text }.ifBlank { synced.plainLyrics }
        val script = dominantScript(text)
        val language = if (script == LyricsScript.LATIN) latinLanguage(text) else null
        val hasDuet = synced.lines.filter { !it.isBackground }.map { it.agent ?: "v1" }.distinct().size > 1
        val hasBackground = synced.lines.any { it.isBackground }
        val syllableSplit = sync == SyncKind.WORD && isSyllableSplit(synced)

        return ProviderCandidate(
            providerName = synced.providerName,
            synced = synced,
            order = order,
            sync = sync,
            script = script,
            language = language,
            hasDuet = hasDuet,
            hasBackground = hasBackground,
            isSyllableSplit = syllableSplit,
        )
    }

    private fun pickBest(
        track: Track,
        candidates: List<ProviderCandidate>,
        providerCount: Int,
        orderFirst: Boolean,
    ): ProviderCandidate? {
        val metadataScript = dominantScript(
            listOfNotNull(track.title, track.artist, track.album).joinToString(" "),
        )
        val referenceScript = (
            metadataScript.takeIf(::isNative)
                ?: candidates
                    .filter { it.providerName in LANGUAGE_REFERENCE_PROVIDERS }
                    .map { it.script }
                    .firstOrNull(::isNative)
            )?.let { script ->
            if (script == LyricsScript.HAN && candidates.any { it.script == LyricsScript.KANA }) {
                LyricsScript.KANA
            } else {
                script
            }
        }

        val chineseSong = isChineseSong(referenceScript, candidates)
        val hindiSong = referenceScript == LyricsScript.DEVANAGARI ||
            candidates.any { it.script == LyricsScript.DEVANAGARI || it.language == "hi-Latn" }
        val songLanguage = songLanguage(referenceScript, candidates)
        val pool = eligible(candidates, chineseSong, songLanguage)
        if (pool.isEmpty()) return null

        val languages = languageKeys(pool)
        val majority = if (referenceScript == null) majorityLanguage(languages, minVotes = 2) else null

        val trustedNative: Set<LyricsScript> = if (referenceScript != null || majority != null) {
            emptySet()
        } else {
            pool.map { it.script }
                .filter(::isNative)
                .groupingBy { it }
                .eachCount()
                .filter { (script, count) ->
                    count >= 2 || script == LyricsScript.KANA || script == LyricsScript.HANGUL
                }
                .keys
        }

        return pool.withIndex().maxByOrNull { (index, c) ->
            val hindiMatch = hindiSong && (
                c.script == LyricsScript.DEVANAGARI ||
                    c.language == "hi-Latn" ||
                    (c.script == LyricsScript.LATIN && c.language == null)
                )
            val scriptScore = when {
                hindiMatch -> 3
                referenceScript != null -> when {
                    c.script == referenceScript -> 3
                    sameLanguageFamily(c.script, referenceScript) -> 2
                    c.script == LyricsScript.UNKNOWN -> 1
                    else -> 0
                }
                majority != null -> when {
                    languages[index] == majority -> 3
                    c.script == LyricsScript.UNKNOWN -> 1
                    else -> 0
                }
                trustedNative.isNotEmpty() -> when {
                    c.script in trustedNative -> 2
                    c.script == LyricsScript.UNKNOWN -> 1
                    else -> 0
                }
                isNative(c.script) -> 0
                else -> 1
            }
            val timedScore = if (c.sync >= SyncKind.LINE) 1 else 0
            val base = scriptScore * SCRIPT_WEIGHT + timedScore * TIMED_WEIGHT

            if (orderFirst) return@maxByOrNull base + providerCount - c.order

            val preferredBonus = if (hindiMatch && c.providerName in PREFERRED_HINDI_PROVIDERS) HINDI_BONUS else 0
            val orderScore = if (chineseSong && c.providerName in CHINESE_SOURCES) {
                providerCount * 2 - c.order
            } else {
                providerCount - c.order
            }

            base + preferredBonus + featureScore(c) * FEATURE_WEIGHT + orderScore
        }?.value
    }

    private fun featureScore(c: ProviderCandidate): Int {
        val wordTimed = c.sync == SyncKind.WORD && !c.isSyllableSplit
        return (if (c.hasDuet) DUET_POINTS else 0) +
            (if (wordTimed) WORD_POINTS else 0) +
            (if (c.hasBackground) BACKGROUND_POINTS else 0)
    }

    private fun languageKeys(candidates: List<ProviderCandidate>): List<String> {
        val keys = candidates.map { c ->
            if (c.script == LyricsScript.LATIN) {
                c.language?.let { LATIN_PREFIX + it } ?: LyricsScript.LATIN.name
            } else {
                c.script.name
            }
        }
        val commonLatin = keys.filter { it.startsWith(LATIN_PREFIX) }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
        return keys.map { if (it == LyricsScript.LATIN.name && commonLatin != null) commonLatin else it }
    }

    private fun majorityLanguage(keys: List<String>, minVotes: Int): String? {
        val ranked = keys.filter { it != LyricsScript.UNKNOWN.name }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
        val top = ranked.firstOrNull() ?: return null
        val runnerUp = ranked.getOrNull(1)?.value ?: 0
        return top.key.takeIf { top.value >= minVotes && top.value > runnerUp }
    }

    private fun isChineseSong(
        referenceScript: LyricsScript?,
        candidates: List<ProviderCandidate>,
    ): Boolean =
        if (referenceScript != null) {
            referenceScript == LyricsScript.HAN
        } else {
            val others = candidates.filter { it.providerName !in CHINESE_SOURCES }
            candidates.none { it.script == LyricsScript.KANA } &&
                majorityLanguage(languageKeys(others), minVotes = 1) == LyricsScript.HAN.name
        }

    private fun eligible(
        candidates: List<ProviderCandidate>,
        chineseSong: Boolean,
        songLanguage: String?,
    ): List<ProviderCandidate> {
        val (chinese, rest) = candidates.partition { it.providerName in CHINESE_SOURCES }
        val (captions, main) = rest.partition { it.providerName == YOUTUBE_CAPTIONS_PROVIDER }
        val wordTimedOriginals = chinese.filter { c ->
            c.sync == SyncKind.WORD && c.script != LyricsScript.HAN &&
                songLanguage != null && languageKey(c, songLanguage) == songLanguage
        }
        return (if (chineseSong) main + chinese else main + wordTimedOriginals)
            .ifEmpty { chinese.filter { it.script != LyricsScript.HAN } }
            .ifEmpty { captions }
    }

    private fun songLanguage(referenceScript: LyricsScript?, candidates: List<ProviderCandidate>): String? {
        if (referenceScript != null) return referenceScript.name
        val others = candidates.filter {
            it.providerName !in CHINESE_SOURCES && it.providerName != YOUTUBE_CAPTIONS_PROVIDER
        }
        return majorityLanguage(languageKeys(others), minVotes = 1)
    }

    private fun languageKey(candidate: ProviderCandidate, songLanguage: String): String = when {
        candidate.script == LyricsScript.LATIN ->
            candidate.language?.let { LATIN_PREFIX + it }
                ?: songLanguage.takeIf { it.startsWith(LATIN_PREFIX) || it == LyricsScript.LATIN.name }
                ?: LyricsScript.LATIN.name
        candidate.script == LyricsScript.KANA && songLanguage == LyricsScript.HAN.name -> songLanguage
        else -> candidate.script.name
    }

    private fun isNative(script: LyricsScript): Boolean =
        script != LyricsScript.LATIN && script != LyricsScript.UNKNOWN

    private fun sameLanguageFamily(a: LyricsScript, b: LyricsScript): Boolean =
        (a == LyricsScript.HAN || a == LyricsScript.KANA) &&
            (b == LyricsScript.HAN || b == LyricsScript.KANA)

    private fun detectSyncKind(synced: SyncedLyrics): SyncKind {
        val lines = synced.lines
        if (lines.isEmpty()) {
            return if (synced.plainLyrics.any(Char::isLetter)) SyncKind.PLAIN else SyncKind.NONE
        }
        val distinctTimestamps = lines.map { it.timestampMs }.distinct().size
        if (distinctTimestamps <= 1 && (lines.size > 1 || synced.syncType == "UNSYNCED")) {
            return SyncKind.PLAIN
        }
        val wordSynced = lines.count { (it.words?.size ?: 0) > 1 }
        if (wordSynced * 2 >= lines.size && wordSynced > 0) return SyncKind.WORD
        return SyncKind.LINE
    }

    private fun isSyllableSplit(synced: SyncedLyrics): Boolean {
        val lines = synced.lines
        if (lines.size < 4) return false
        var checked = 0
        var flagged = 0
        for (line in lines) {
            val text = line.text.trim()
            val letters = text.filter(Char::isLetter)
            if (letters.isEmpty()) continue
            val latin = letters.count { it.code < 0x250 }
            if (latin.toDouble() / letters.length < 0.9) continue
            val tokens = text.split(WHITESPACE_REGEX).filter { it.any(Char::isLetter) }
            if (tokens.size < 4) continue
            checked++
            val shortRatio = tokens.count { it.count(Char::isLetter) <= 3 }.toDouble() / tokens.size
            if (shortRatio >= 0.7) flagged++
        }
        return checked >= 4 && flagged * 2 >= checked
    }

    private suspend fun fetchBetterLyricsTtml(track: Track): SyncedLyrics? {
        val raw = runCatching {
            client.get("https://lyrics-api.boidu.dev/getLyrics") {
                parameter("s", track.title)
                parameter("a", track.artist)
                parameter("al", track.album.orEmpty())
                parameter("d", (track.durationMs / 1000).toString())
            }.bodyAsText()
        }.getOrNull() ?: return null

        val ttml = runCatching {
            SoftifyJson.parseToJsonElement(raw).jsonObject["ttml"]?.jsonPrimitive?.contentOrNull
        }.getOrNull() ?: return null

        if (ttml.isBlank()) return null
        val parsed = core.parseTtmlLyrics(track.id, ttml)
        return parsed.takeIf { it.lines.isNotEmpty() }?.copy(providerName = "BetterLyrics")
    }

    private suspend fun fetchLrclib(track: Track): SyncedLyrics? {
        val raw = runCatching {
            client.get("https://lrclib.net/api/get") {
                parameter("track_name", track.title)
                parameter("artist_name", track.artist)
                if (track.durationMs > 0) {
                    parameter("duration", (track.durationMs / 1000).toString())
                }
            }.bodyAsText()
        }.getOrNull() ?: return null

        val obj = runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val synced = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull
        if (!synced.isNullOrBlank()) {
            val parsed = core.parseLrcLyrics(track.id, synced)
            if (parsed.lines.isNotEmpty()) return parsed.copy(providerName = "LRCLIB")
        }
        val plain = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull ?: return null
        if (plain.isBlank()) return null
        return SyncedLyrics(
            trackId = track.id,
            lines = emptyList(),
            rawLrc = "",
            plainLyrics = plain,
            syncType = "UNSYNCED",
            providerName = "LRCLIB",
        )
    }

    private suspend fun fetchKugou(track: Track): SyncedLyrics? {
        val raw = runCatching {
            client.get("https://lyrics.kugou.com/search") {
                parameter("ver", "1")
                parameter("man", "yes")
                parameter("client", "pc")
                parameter("keyword", "${track.artist} - ${track.title}")
                parameter("duration", track.durationMs.toString())
            }.bodyAsText()
        }.getOrNull() ?: return null

        val candidates = runCatching {
            SoftifyJson.parseToJsonElement(raw).jsonObject["candidates"]?.jsonArray
        }.getOrNull() ?: return null
        val first = candidates.firstOrNull()?.jsonObject ?: return null
        val id = first["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val accesskey = first["accesskey"]?.jsonPrimitive?.contentOrNull ?: return null

        val dlRaw = runCatching {
            client.get("https://lyrics.kugou.com/download") {
                parameter("ver", "1")
                parameter("client", "pc")
                parameter("id", id)
                parameter("accesskey", accesskey)
                parameter("fmt", "lrc")
                parameter("charset", "utf8")
            }.bodyAsText()
        }.getOrNull() ?: return null

        val contentB64 = runCatching {
            SoftifyJson.parseToJsonElement(dlRaw).jsonObject["content"]?.jsonPrimitive?.contentOrNull
        }.getOrNull() ?: return null

        val decoded = decodeBase64Utf8(contentB64)
        if (decoded.isBlank()) return null
        val parsed = core.parseLrcLyrics(track.id, decoded)
        return parsed.takeIf { it.lines.isNotEmpty() }?.copy(providerName = "Kugou")
    }

    private suspend fun fetchYouLyPlus(track: Track): SyncedLyrics? {
        for (baseUrl in YOULYPLUS_ENDPOINTS) {
            val raw = runCatching {
                client.get(baseUrl) {
                    parameter("title", track.title)
                    parameter("artist", track.artist)
                    track.album?.takeIf { it.isNotBlank() }?.let { parameter("album", it) }
                    if (track.durationMs > 0L) {
                        parameter("duration", (track.durationMs / 1_000L).toString())
                    }
                    parameter("source", "apple,lyricsplus,musixmatch,spotify,musixmatch-word")
                }.bodyAsText()
            }.getOrNull() ?: continue

            val root = runCatching { SoftifyJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: continue
            val ttml = root["ttml"]?.jsonPrimitive?.contentOrNull
            if (!ttml.isNullOrBlank()) {
                val parsed = core.parseTtmlLyrics(track.id, ttml)
                if (parsed.lines.isNotEmpty()) return parsed.copy(providerName = "YouLyPlus")
            }

            val lyricsArr = root["lyrics"]?.jsonArray ?: continue
            if (lyricsArr.isEmpty()) continue

            var hasWords = false
            val lines = lyricsArr.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val timeMs = obj["time"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
                val text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val syllabusArr = obj["syllabus"]?.jsonArray
                val words = syllabusArr?.mapNotNull { sElem ->
                    val sObj = sElem as? JsonObject ?: return@mapNotNull null
                    val wTime = sObj["time"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
                    val wDur = sObj["duration"]?.jsonPrimitive?.longOrNull
                    val wText = sObj["text"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    LyricWord(startMs = wTime, durationMs = wDur, text = wText)
                }?.takeIf { it.isNotEmpty() }

                if (words != null && words.size > 1) hasWords = true
                val resolvedText = text.ifBlank { words?.joinToString("") { it.text }.orEmpty() }
                if (resolvedText.isBlank()) return@mapNotNull null

                val isBg = obj["isBackground"]?.jsonPrimitive?.booleanOrNull
                    ?: obj["element"]?.jsonObject?.get("isBackground")?.jsonPrimitive?.booleanOrNull
                    ?: false
                val opposite = obj["oppositeTurn"]?.jsonPrimitive?.booleanOrNull ?: false
                val agent = obj["agent"]?.jsonPrimitive?.contentOrNull ?: if (opposite) "v2" else "v1"

                LyricLine(
                    timestampMs = timeMs,
                    text = resolvedText,
                    words = words,
                    agent = agent,
                    isBackground = isBg,
                )
            }

            if (lines.isNotEmpty()) {
                val plain = lines.joinToString("\n") { it.text }
                val syncType = when {
                    hasWords -> "WORD"
                    lines.map { it.timestampMs }.distinct().size > 1 -> "LINE"
                    else -> "UNSYNCED"
                }
                return SyncedLyrics(
                    trackId = track.id,
                    lines = lines,
                    rawLrc = "",
                    plainLyrics = plain,
                    syncType = syncType,
                    providerName = "YouLyPlus",
                )
            }
        }
        return null
    }

    private suspend fun fetchNetEase(track: Track): SyncedLyrics? {
        val searchRaw = runCatching {
            client.get("https://music.163.com/api/search/get") {
                parameter("s", "${track.artist} ${track.title}".trim())
                parameter("type", "1")
                parameter("offset", "0")
                parameter("limit", "5")
                header("Referer", "https://music.163.com/")
                header("User-Agent", BROWSER_USER_AGENT)
            }.bodyAsText()
        }.getOrNull() ?: return null

        val songs = runCatching {
            SoftifyJson.parseToJsonElement(searchRaw).jsonObject["result"]?.jsonObject?.get("songs")?.jsonArray
        }.getOrNull() ?: return null
        if (songs.isEmpty()) return null

        val bestSong = if (track.durationMs > 0L) {
            songs.mapNotNull { it as? JsonObject }.minByOrNull { song ->
                val dur = song["duration"]?.jsonPrimitive?.longOrNull ?: 0L
                if (dur > 0L) abs(dur - track.durationMs) else Long.MAX_VALUE
            }
        } else {
            songs.firstOrNull() as? JsonObject
        } ?: return null

        val songId = bestSong["id"]?.jsonPrimitive?.longOrNull ?: return null

        val lyricRaw = runCatching {
            client.get("https://music.163.com/api/song/lyric") {
                parameter("id", songId.toString())
                parameter("lv", "-1")
                parameter("kv", "-1")
                parameter("tv", "-1")
                header("Referer", "https://music.163.com/")
                header("User-Agent", BROWSER_USER_AGENT)
            }.bodyAsText()
        }.getOrNull() ?: return null

        val lyricObj = runCatching { SoftifyJson.parseToJsonElement(lyricRaw).jsonObject }.getOrNull() ?: return null
        val lrcText = lyricObj["lrc"]?.jsonObject?.get("lyric")?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() }
            ?: return null

        val parsed = core.parseLrcLyrics(track.id, lrcText)
        return parsed.takeIf { it.lines.isNotEmpty() }?.copy(providerName = "NetEase")
    }

    private suspend fun fetchQQMusic(track: Track): SyncedLyrics? {
        val searchRaw = runCatching {
            client.get("https://c.y.qq.com/soso/fcgi-bin/client_search_cp") {
                parameter("format", "json")
                parameter("inCharset", "utf8")
                parameter("outCharset", "utf-8")
                parameter("platform", "yqq.json")
                parameter("new_json", "1")
                parameter("w", "${track.artist} ${track.title}".trim())
                parameter("n", "5")
                parameter("p", "1")
                header("Referer", "https://y.qq.com/")
                header("User-Agent", BROWSER_USER_AGENT)
            }.bodyAsText()
        }.getOrNull() ?: return null

        val songs = runCatching {
            SoftifyJson.parseToJsonElement(searchRaw).jsonObject["data"]
                ?.jsonObject?.get("song")
                ?.jsonObject?.get("list")?.jsonArray
        }.getOrNull() ?: return null
        if (songs.isEmpty()) return null

        val bestSong = if (track.durationMs > 0L) {
            songs.mapNotNull { it as? JsonObject }.minByOrNull { song ->
                val intervalSec = song["interval"]?.jsonPrimitive?.longOrNull ?: 0L
                if (intervalSec > 0L) abs(intervalSec * 1_000L - track.durationMs) else Long.MAX_VALUE
            }
        } else {
            songs.firstOrNull() as? JsonObject
        } ?: return null

        val songMid = bestSong["mid"]?.jsonPrimitive?.contentOrNull
            ?: bestSong["songmid"]?.jsonPrimitive?.contentOrNull
            ?: return null

        val lyricRaw = runCatching {
            client.get("https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg") {
                parameter("songmid", songMid)
                parameter("format", "json")
                parameter("nobase64", "1")
                parameter("g_tk", "5381")
                header("Referer", "https://y.qq.com/")
                header("User-Agent", BROWSER_USER_AGENT)
            }.bodyAsText()
        }.getOrNull() ?: return null

        val rawLyric = runCatching {
            SoftifyJson.parseToJsonElement(lyricRaw).jsonObject["lyric"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null

        val lrcText = if (rawLyric.contains('[')) {
            rawLyric
        } else {
            decodeBase64Utf8(rawLyric).takeIf { it.isNotBlank() } ?: rawLyric
        }

        val parsed = core.parseLrcLyrics(track.id, lrcText)
        return parsed.takeIf { it.lines.isNotEmpty() }?.copy(providerName = "QQMusic")
    }

    private enum class SyncKind { NONE, PLAIN, LINE, WORD }

    private enum class LyricsScript {
        LATIN, HAN, KANA, HANGUL, CYRILLIC, ARABIC, DEVANAGARI, THAI, GREEK, HEBREW, UNKNOWN
    }

    private data class ProviderCandidate(
        val providerName: String,
        val synced: SyncedLyrics,
        val order: Int,
        val sync: SyncKind,
        val script: LyricsScript,
        val language: String? = null,
        val hasDuet: Boolean = false,
        val hasBackground: Boolean = false,
        val isSyllableSplit: Boolean = false,
    )

    private fun scriptOf(ch: Char): LyricsScript? {
        if (!ch.isLetter()) return null
        return when (ch.code) {
            in 0x0041..0x024F -> LyricsScript.LATIN
            in 0x0370..0x03FF -> LyricsScript.GREEK
            in 0x0400..0x052F -> LyricsScript.CYRILLIC
            in 0x0590..0x05FF -> LyricsScript.HEBREW
            in 0x0600..0x06FF, in 0x0750..0x077F -> LyricsScript.ARABIC
            in 0x0900..0x097F -> LyricsScript.DEVANAGARI
            in 0x0E00..0x0E7F -> LyricsScript.THAI
            in 0x3040..0x30FF -> LyricsScript.KANA
            in 0xAC00..0xD7AF, in 0x1100..0x11FF -> LyricsScript.HANGUL
            in 0x3400..0x4DBF, in 0x4E00..0x9FFF, in 0xF900..0xFAFF -> LyricsScript.HAN
            else -> null
        }
    }

    private fun dominantScript(text: String): LyricsScript {
        val counts = HashMap<LyricsScript, Int>()
        var total = 0
        for (ch in text) {
            val s = scriptOf(ch) ?: continue
            counts[s] = (counts[s] ?: 0) + 1
            total++
        }
        if (total == 0) return LyricsScript.UNKNOWN
        if ((counts[LyricsScript.KANA] ?: 0) > 0) return LyricsScript.KANA
        if ((counts[LyricsScript.HANGUL] ?: 0) * 4 >= total) return LyricsScript.HANGUL
        return counts.maxByOrNull { it.value }?.key ?: LyricsScript.UNKNOWN
    }

    private fun latinLanguage(text: String): String? {
        val tokens = text
            .replace(MARKUP_REGEX, " ")
            .lowercase()
            .split(NON_WORD_REGEX)
            .map { it.trim('\'', '’') }
            .filter { it.isNotEmpty() }
        if (tokens.size < 12) return null
        val ranked = LANGUAGE_MARKERS
            .map { (language, markers) -> language to tokens.count { it in markers } }
            .sortedByDescending { it.second }
        val (best, hits) = ranked.first()
        val runnerUp = ranked.getOrNull(1)?.second ?: 0
        return best.takeIf { hits * 10 >= tokens.size && hits * 2 >= runnerUp * 3 }
    }

    companion object {
        private const val MAX_CACHE_SIZE = 150
        private const val PROVIDER_TIMEOUT_MS = 15_000L
        private const val YOUTUBE_CAPTIONS_PROVIDER = "YouTubeCaptions"
        private const val LATIN_PREFIX = "latin:"

        private const val DUET_POINTS = 4
        private const val WORD_POINTS = 3
        private const val BACKGROUND_POINTS = 2

        private const val FEATURE_WEIGHT = 1_000
        private const val HINDI_BONUS = 10_000
        private const val TIMED_WEIGHT = 100_000
        private const val SCRIPT_WEIGHT = 1_000_000

        private val DEFAULT_PROVIDER_ORDER = listOf(
            "BetterLyrics",
            "YouLyPlus",
            "LRCLIB",
            "NetEase",
            "QQMusic",
            "Kugou",
        )
        private val YOULYPLUS_ENDPOINTS = listOf(
            "https://lyricsplus.prjktla.my.id/v2/lyrics/get",
            "https://lyricsplus.binimum.org/v2/lyrics/get",
        )
        private const val BROWSER_USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/125.0.0.0 Safari/537.36"
        private val LANGUAGE_REFERENCE_PROVIDERS = setOf("YouTubeMusic", "YouTubeSubtitle")
        private val PREFERRED_HINDI_PROVIDERS = setOf("BetterLyrics", "YouLyPlus")
        private val CHINESE_SOURCES = setOf("Kugou", "NetEase", "QQMusic")

        private val WHITESPACE_REGEX = Regex("\\s+")
        private val MARKUP_REGEX = Regex("""\[[^\]]*\]|<[^>]*>|\{[^}]*\}""")
        private val NON_WORD_REGEX = Regex("""[^\p{L}'’]+""")

        private val LANGUAGE_MARKERS: Map<String, Set<String>> = mapOf(
            "en" to setOf(
                "the", "and", "you", "i", "i'm", "my", "it's", "don't", "your", "that", "what", "with",
                "this", "be", "just", "can't", "won't", "when", "all", "for", "of", "we", "but", "now",
                "never", "you're", "i'll", "was", "are", "can", "know", "like", "want", "she", "he",
            ),
            "id" to setOf(
                "yang", "dan", "aku", "kau", "kamu", "ini", "itu", "tak", "tidak", "dengan", "untuk",
                "akan", "ada", "dalam", "hati", "saja", "bisa", "tapi", "jangan", "sudah", "lagi",
                "karena", "selalu", "engkau", "dia", "kita", "cinta", "ku", "mu", "dari", "pun",
                "pernah", "hanya", "semua", "takkan", "denganmu", "padamu", "diriku", "dirimu",
            ),
            "es" to setOf(
                "que", "y", "el", "los", "las", "yo", "pero", "porque", "quiero", "eres", "estoy",
                "cuando", "para", "del", "como", "más", "qué", "nada", "todo", "tú", "mí", "sí", "esta",
                "está", "contigo", "corazón", "vida", "siempre", "nunca", "puedo",
            ),
            "pt" to setOf(
                "você", "não", "eu", "meu", "minha", "é", "um", "pra", "tudo", "nao", "voce", "também",
                "mais", "quando", "sem", "isso", "ela", "ele", "só", "vou", "seu", "sua", "nós", "estou",
                "coração", "agora", "sempre", "nunca",
            ),
            "fr" to setOf(
                "je", "les", "et", "est", "pas", "pour", "dans", "moi", "toi", "mon", "c'est", "j'ai",
                "qui", "sur", "une", "des", "du", "au", "ne", "plus", "tout", "elle", "nous", "vous",
                "suis", "ça", "avec", "mais",
            ),
            "de" to setOf(
                "der", "die", "das", "und", "ich", "nicht", "ist", "ein", "eine", "mich", "mir", "dich",
                "dir", "wir", "mein", "auf", "mit", "wie", "nur", "auch", "sich", "noch", "bin", "bist",
                "kein", "immer", "zu",
            ),
            "it" to setOf(
                "il", "che", "non", "sono", "sei", "io", "per", "mio", "mia", "più", "cosa", "ancora",
                "questo", "della", "nel", "perché", "tutto", "anche", "gli", "voglio", "amore",
            ),
            "tl" to setOf(
                "ang", "ng", "sa", "ko", "mo", "na", "ka", "ako", "ikaw", "hindi", "lang", "mga",
                "kita", "ay", "naman", "pa", "sana", "akin", "ito", "iyong", "natin", "tayo", "puso",
            ),
            "nl" to setOf(
                "het", "een", "ik", "niet", "van", "dat", "mijn", "jij", "wij", "voor", "maar", "zijn",
                "wat", "wel", "nog", "ook", "geen", "heb", "ben",
            ),
            "tr" to setOf(
                "bir", "ve", "ben", "sen", "bu", "için", "çok", "gibi", "beni", "seni", "var", "yok",
                "değil", "olan", "her", "ama", "daha", "şey", "kadar",
            ),
            "vi" to setOf(
                "anh", "em", "và", "không", "là", "của", "một", "người", "yêu", "có", "những", "cho",
                "đã", "mình", "trong", "như", "tôi", "thì", "này",
            ),
            "ja-Latn" to setOf(
                "wa", "ga", "wo", "ni", "mo", "kimi", "boku", "watashi", "anata", "dake", "kara",
                "made", "kokoro", "demo", "itsumo", "nai", "koto", "toki", "naka", "sora",
            ),
            "ko-Latn" to setOf(
                "naega", "neol", "neoreul", "nan", "nae", "neon", "geu", "nal", "naneun", "neoui",
                "uri", "saranghae", "jigeum", "modeun", "ije", "geurae", "eonjena",
            ),
            "hi-Latn" to setOf(
                "hai", "hain", "mein", "main", "tera", "teri", "tere", "mera", "meri", "mere",
                "dil", "pyaar", "pyar", "ishq", "nahi", "nahin", "nhi", "bhi", "toh", "kya",
                "koi", "hum", "tum", "tujhe", "tujhko", "mujhe", "mujhko", "aur", "tha", "thi",
                "yeh", "woh", "kaise", "kyun", "kabhi", "apna", "apni", "apne", "saath", "zindagi",
            ),
        )
    }
}

expect fun decodeBase64Utf8(b64: String): String

@Serializable
data class LyricsSyncAlignmentResult(
    val offsetMs: Long,
    val confidence: Double,
    val coarseOffsetMs: Long = offsetMs,
    val peakCorrelation: Double = 0.0,
)

/**
 * Coarse-to-fine vocal-energy cross-correlation estimator for lyrics auto-sync.
 * Positive [LyricsSyncAlignmentResult.offsetMs] means lyrics should be shifted forward
 * (`alignedTimestampMs = originalTimestampMs + offsetMs`).
 */
class LyricsAutoSyncAligner(
    private val maxOffsetMs: Long = 10_000L,
    private val coarseStepMs: Long = 200L,
    private val fineStepMs: Long = 20L,
    private val fineWindowMs: Long = 400L,
) {
    fun estimateOffset(
        lyrics: SyncedLyrics,
        vocalEnergyEnvelope: FloatArray,
        frameDurationMs: Double = 20.0,
    ): LyricsSyncAlignmentResult {
        if (lyrics.lines.isEmpty() || vocalEnergyEnvelope.size < 4 || frameDurationMs <= 0.0) {
            return LyricsSyncAlignmentResult(offsetMs = 0L, confidence = 0.0)
        }

        val numFrames = vocalEnergyEnvelope.size
        val lyricActivity = buildLyricActivityEnvelope(lyrics.lines, numFrames, frameDurationMs)

        val normVocal = zNormalize(vocalEnergyEnvelope) ?: return LyricsSyncAlignmentResult(0L, 0.0)
        val normLyric = zNormalize(lyricActivity) ?: return LyricsSyncAlignmentResult(0L, 0.0)

        val maxLagFrames = (maxOffsetMs / frameDurationMs).roundToLong().toInt()
            .coerceIn(1, numFrames - 1)
        val coarseStepFrames = max(1, (coarseStepMs / frameDurationMs).roundToLong().toInt())

        val coarseCorrs = ArrayList<Pair<Int, Double>>()
        var bestCoarseLag = 0
        var bestCoarseCorr = Double.NEGATIVE_INFINITY

        var lag = -maxLagFrames
        while (lag <= maxLagFrames) {
            val c = normalizedCrossCorrelation(normVocal, normLyric, lag)
            coarseCorrs.add(lag to c)
            if (c > bestCoarseCorr) {
                bestCoarseCorr = c
                bestCoarseLag = lag
            }
            lag += coarseStepFrames
        }

        val fineWindowFrames = max(1, (fineWindowMs / frameDurationMs).roundToLong().toInt())
        val fineStepFrames = max(1, (fineStepMs / frameDurationMs).roundToLong().toInt())
        val fineStart = (bestCoarseLag - fineWindowFrames).coerceAtLeast(-maxLagFrames)
        val fineEnd = (bestCoarseLag + fineWindowFrames).coerceAtMost(maxLagFrames)

        var bestFineLag = bestCoarseLag
        var bestFineCorr = bestCoarseCorr

        var fLag = fineStart
        while (fLag <= fineEnd) {
            val c = normalizedCrossCorrelation(normVocal, normLyric, fLag)
            if (c > bestFineCorr) {
                bestFineCorr = c
                bestFineLag = fLag
            }
            fLag += fineStepFrames
        }

        // Parabolic sub-step refinement around bestFineLag when neighbors are within range.
        val refinedLagFrames = if (bestFineLag - fineStepFrames >= fineStart && bestFineLag + fineStepFrames <= fineEnd) {
            val cLeft = normalizedCrossCorrelation(normVocal, normLyric, bestFineLag - fineStepFrames)
            val cRight = normalizedCrossCorrelation(normVocal, normLyric, bestFineLag + fineStepFrames)
            val denom = 2.0 * (cLeft - 2.0 * bestFineCorr + cRight)
            if (abs(denom) > 1e-9) {
                val delta = ((cLeft - cRight) / denom).coerceIn(-1.0, 1.0)
                bestFineLag + delta * fineStepFrames
            } else {
                bestFineLag.toDouble()
            }
        } else {
            bestFineLag.toDouble()
        }

        val offsetMs = (refinedLagFrames * frameDurationMs).roundToLong()
        val coarseOffsetMs = (bestCoarseLag * frameDurationMs).roundToLong()
        val confidence = computeConfidence(bestFineCorr, coarseCorrs.map { it.second })

        return LyricsSyncAlignmentResult(
            offsetMs = offsetMs,
            confidence = confidence,
            coarseOffsetMs = coarseOffsetMs,
            peakCorrelation = bestFineCorr.coerceIn(-1.0, 1.0),
        )
    }

    fun applyOffset(lyrics: SyncedLyrics, offsetMs: Long): SyncedLyrics {
        if (offsetMs == 0L || lyrics.lines.isEmpty()) return lyrics
        val shiftedLines = lyrics.lines.map { line ->
            val shiftedWords = line.words?.map { word ->
                word.copy(startMs = (word.startMs + offsetMs).coerceAtLeast(0L))
            }
            line.copy(
                timestampMs = (line.timestampMs + offsetMs).coerceAtLeast(0L),
                words = shiftedWords,
            )
        }
        return lyrics.copy(lines = shiftedLines)
    }

    private fun buildLyricActivityEnvelope(
        lines: List<LyricLine>,
        numFrames: Int,
        frameDurationMs: Double,
    ): FloatArray {
        val env = FloatArray(numFrames)
        val sorted = lines.sortedBy { it.timestampMs }
        for (i in sorted.indices) {
            val line = sorted[i]
            val startMs = line.timestampMs.coerceAtLeast(0L)
            val wordEndMs = line.words?.lastOrNull()?.let { w ->
                w.startMs + (w.durationMs ?: 350L)
            }
            val nextStartMs = sorted.getOrNull(i + 1)?.timestampMs
            val endMs = when {
                wordEndMs != null && wordEndMs > startMs -> wordEndMs
                nextStartMs != null && nextStartMs > startMs -> min(nextStartMs, startMs + 4_000L)
                else -> startMs + 2_500L
            }

            val startFrame = (startMs / frameDurationMs).toInt().coerceIn(0, numFrames - 1)
            val endFrame = (endMs / frameDurationMs).toInt().coerceIn(startFrame + 1, numFrames)
            val span = (endFrame - startFrame).coerceAtLeast(1)

            for (f in startFrame until endFrame) {
                // Smooth raised-cosine taper at boundaries for better cross-correlation stability.
                val pos = (f - startFrame + 0.5) / span.toDouble()
                val weight = when {
                    pos < 0.15 -> pos / 0.15
                    pos > 0.85 -> (1.0 - pos) / 0.15
                    else -> 1.0
                }.toFloat()
                if (weight > env[f]) env[f] = weight
            }
        }
        return env
    }

    private fun zNormalize(signal: FloatArray): DoubleArray? {
        var sum = 0.0
        for (v in signal) sum += v.toDouble()
        val mean = sum / signal.size

        var sqSum = 0.0
        val out = DoubleArray(signal.size)
        for (i in signal.indices) {
            val centered = signal[i].toDouble() - mean
            out[i] = centered
            sqSum += centered * centered
        }
        val std = sqrt(sqSum / signal.size)
        if (std < 1e-7) return null
        for (i in out.indices) {
            out[i] /= std
        }
        return out
    }

    private fun normalizedCrossCorrelation(
        vocal: DoubleArray,
        lyric: DoubleArray,
        lagFrames: Int,
    ): Double {
        // Positive lagFrames shifts lyric forward in time to align lyric[t] with vocal[t + lagFrames].
        val start = max(0, -lagFrames)
        val end = min(lyric.size, vocal.size - lagFrames)
        val overlap = end - start
        if (overlap < 4) return -1.0

        var dot = 0.0
        for (i in start until end) {
            dot += lyric[i] * vocal[i + lagFrames]
        }
        return dot / overlap.toDouble()
    }

    private fun computeConfidence(peakCorr: Double, backgroundCorrs: List<Double>): Double {
        if (peakCorr <= 0.0 || backgroundCorrs.isEmpty()) return 0.0
        val mean = backgroundCorrs.average()
        val variance = backgroundCorrs.sumOf { (it - mean) * (it - mean) } / backgroundCorrs.size
        val std = sqrt(variance).coerceAtLeast(1e-6)
        val zScore = ((peakCorr - mean) / std).coerceAtLeast(0.0)
        val prominence = 1.0 - exp(-zScore / 3.0)
        val strength = peakCorr.coerceIn(0.0, 1.0)
        return (0.55 * strength + 0.45 * prominence).coerceIn(0.0, 1.0)
    }
}
