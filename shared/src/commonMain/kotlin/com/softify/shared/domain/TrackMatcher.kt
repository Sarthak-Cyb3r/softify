package com.softify.shared.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class SearchItemKind {
    SONG,
    VIDEO,
    ALBUM,
    ARTIST,
    PLAYLIST,
}

data class SearchMatchCandidate(
    val id: String,
    val title: String,
    val artists: List<String> = emptyList(),
    val kind: SearchItemKind = SearchItemKind.SONG,
    val track: Track? = null,
)

/**
 * Mochy Music's client-side search ranking (`pickTopResult` / `matchScore`),
 * using accent-stripped token matching, exact artist promotion, and a -5 video penalty.
 */
object SearchResultRanker {
    private val WORD_BREAKS = Regex("[^\\p{L}\\p{N}]+")

    fun pickTopResult(items: List<SearchMatchCandidate>, query: String): SearchMatchCandidate? {
        if (items.isEmpty()) return null
        val words = searchWords(query)
        if (words.isEmpty()) return items.first()
        val typed = words.joinToString(" ")

        items.filter { it.kind == SearchItemKind.ARTIST }
            .firstOrNull { searchWords(it.title).joinToString(" ") == typed }
            ?.let { return it }

        var best: SearchMatchCandidate? = null
        var bestScore = 0
        for (item in items) {
            val score = matchScore(item, words, typed)
            if (score > bestScore) {
                best = item
                bestScore = score
            }
        }
        return best ?: items.first()
    }

    fun matchScore(item: SearchMatchCandidate, words: List<String>, typed: String): Int {
        if (words.isEmpty()) return 0
        val title = searchWords(item.title)
        val credits = item.artists.flatMap(::searchWords)
        val known = (title + credits).toHashSet()
        val found = words.count { it in known }
        if (found == 0) return 0

        var score = found * 100 / words.size
        if (title.joinToString(" ") == typed) {
            score += 100
        } else if (found == words.size) {
            score += 40
        }
        if (item.kind == SearchItemKind.VIDEO) {
            score -= 5
        }
        return score.coerceAtLeast(1)
    }

    fun pickTopTrack(tracks: List<Track>, query: String): Track? {
        if (tracks.isEmpty()) return null
        val candidates = tracks.map { it.toSearchCandidate() }
        return pickTopResult(candidates, query)?.track ?: tracks.first()
    }

    fun rankTracks(tracks: List<Track>, query: String): List<Track> {
        if (tracks.size <= 1) return tracks
        val words = searchWords(query)
        if (words.isEmpty()) return tracks
        val typed = words.joinToString(" ")
        return tracks.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<Track>> {
                    matchScore(it.value.toSearchCandidate(), words, typed)
                }.thenBy { it.index },
            )
            .map { it.value }
    }

    fun searchWords(text: String): List<String> =
        stripAccents(text.lowercase())
            .split(WORD_BREAKS)
            .filter { it.isNotEmpty() }

    private fun Track.toSearchCandidate(): SearchMatchCandidate {
        val lowerTitle = title.lowercase()
        val isVideo = lowerTitle.contains("official video") ||
            lowerTitle.contains("music video") ||
            lowerTitle.contains("(video)")
        return SearchMatchCandidate(
            id = id,
            title = title,
            artists = TrackMatcher.splitArtists(artist),
            kind = if (isVideo) SearchItemKind.VIDEO else SearchItemKind.SONG,
            track = this,
        )
    }
}

/**
 * Mochy Music's weighted TrackMatcher (`0.5 * title + 0.25 * artist + 0.25 * duration - versionPenalty`)
 * with album, upload-type, and duration-proximity tie-breaking.
 */
class TrackMatcher {
    private val cache = mutableMapOf<String, Track?>()

    data class Candidate(val track: Track, val score: Double)

    fun pickBest(
        target: Track,
        candidates: List<Track>,
        minAccept: Double = SONG_ACCEPT,
    ): Track? {
        val key = "${normalizeTitle(target.title)}|${normalizeText(target.artist)}|${target.durationMs / 5000}"
        if (candidates.isEmpty()) return cache[key]

        val scored = candidates.map { it to score(target, it) }
        val result = pick(target, scored, minAccept)
            ?: pick(target, scored, SONG_FALLBACK_ACCEPT)
        cache[key] = result
        return result
    }

    fun rankCandidates(target: Track, candidates: List<Track>): List<Candidate> =
        candidates.distinctBy { it.id }
            .map { Candidate(it, score(target, it)) }
            .sortedByDescending { it.score }

    fun score(
        target: Track,
        candidate: Track,
        candidateIsOfficialAudio: Boolean = false,
        candidateIsUserUpload: Boolean = false,
    ): Double {
        val targetTitle = normalizeTitle(target.title)
        val candidateTitle = normalizeTitle(candidate.title)
        var titleScore = similarity(targetTitle, candidateTitle)

        val targetArtists = splitArtists(target.artist).map(::normalizeText).filter { it.isNotEmpty() }
        val candidateArtists = splitArtists(candidate.artist).map(::normalizeText).filter { it.isNotEmpty() }
        var artistScore = if (targetArtists.isEmpty()) {
            0.5
        } else {
            targetArtists.maxOf { t ->
                candidateArtists.maxOfOrNull { similarity(t, it) } ?: 0.0
            }
        }

        // Videos are often titled "artist - title (official video)"
        if (artistScore < 0.6 && targetArtists.any { it.isNotEmpty() && candidateTitle.contains(it) }) {
            artistScore = 0.8
            val strippedCandidate = targetArtists.fold(candidateTitle) { acc, a -> acc.replace(a, " ") }.trim()
            titleScore = max(titleScore, similarity(targetTitle, strippedCandidate))
        }

        val durationScore = durationScore(target.durationMs, candidate.durationMs)

        val rawTarget = " ${normalizeText(target.title)} "
        val rawCandidate = " ${normalizeText(candidate.title)} "
        val versionPenalty = VERSION_WORDS.count { word ->
            rawCandidate.contains(" $word ") != rawTarget.contains(" $word ")
        } * VERSION_PENALTY

        if (titleScore < MIN_TITLE) return 0.0
        return titleScore * 0.5 +
            artistScore * 0.25 +
            durationScore * 0.25 +
            albumScore(target.album, candidate.album) +
            uploadScore(candidate, candidateIsOfficialAudio, candidateIsUserUpload) -
            versionPenalty
    }

    private fun pick(target: Track, scored: List<Pair<Track, Double>>, accept: Double): Track? {
        val sourceSeconds = target.durationMs.takeIf { it > 0 }?.div(1000.0)
        if (sourceSeconds != null) {
            scored.filter { (candidate, _) ->
                candidate.durationMs > 0 && abs(candidate.durationMs / 1000.0 - sourceSeconds) <= CLOSE_SECONDS
            }.maxByOrNull { it.second }
                ?.takeIf { it.second >= accept }
                ?.let { return it.first }
        }
        return scored.maxByOrNull { it.second }?.takeIf { it.second >= accept }?.first
    }

    private fun albumScore(sourceAlbum: String?, candidateAlbum: String?): Double {
        if (candidateAlbum.isNullOrBlank()) return 0.0
        val candidate = " ${normalizeText(candidateAlbum)} "
        val source = " ${normalizeText(sourceAlbum.orEmpty())} "
        val liveAlbum = LIVE_ALBUM_WORDS.any { candidate.contains(" $it ") && !source.contains(" $it ") }
        if (liveAlbum) return -VERSION_PENALTY
        if (sourceAlbum.isNullOrBlank()) return 0.0
        return if (similarity(source.trim(), candidate.trim()) >= 0.8) 0.05 else 0.0
    }

    private fun uploadScore(
        candidate: Track,
        isOfficialAudio: Boolean,
        isUserUpload: Boolean,
    ): Double = when {
        isOfficialAudio -> 0.05
        isUserUpload -> -0.08
        candidate.album != null -> 0.05
        else -> 0.0
    }

    private fun durationScore(sourceMs: Long, candidateMs: Long): Double {
        if (sourceMs <= 0L || candidateMs <= 0L) return 0.5
        val diff = abs(sourceMs - candidateMs) / 1000.0
        return when {
            diff <= CLOSE_SECONDS -> 1.0
            diff <= 8.0 -> 0.6
            diff <= 20.0 -> 0.1
            diff <= 60.0 -> -0.3
            else -> -1.0
        }
    }

    companion object {
        const val SONG_ACCEPT = 0.62
        const val VIDEO_ACCEPT = 0.70
        const val SONG_FALLBACK_ACCEPT = 0.50
        private const val MIN_TITLE = 0.45
        const val CLOSE_SECONDS = 3.0
        private const val VERSION_PENALTY = 0.3

        private val VERSION_WORDS = listOf(
            "remix", "live", "instrumental", "inst", "acoustic", "karaoke", "cover", "sped up", "slowed",
            "nightcore", "reverb", "8d", "stage", "dance practice", "practice", "performance", "fancam",
            "concert", "rehearsal", "reaction", "1 hour", "hour", "loop", "extended",
            "japanese", "korean", "english", "chinese",
        )
        private val LIVE_ALBUM_WORDS = listOf("live", "tour", "concert", "unplugged", "session", "sessions")

        private val NOISE_IN_BRACKETS = Regex(
            "[(\\[][^)\\]]*\\b(feat|ft|with|remaster|remastered|version|edit|mono|stereo|deluxe|explicit|clean|bonus|from|official|audio|video|lyrics?|visuali[sz]er|hd|hq|4k)\\b[^)\\]]*[)\\]]",
            RegexOption.IGNORE_CASE,
        )
        private val DASH_SUFFIX = Regex(
            "\\s[-–—]\\s.*(remaster|version|edit|mono|stereo|mix\\b|from |live at|bonus).*$",
            RegexOption.IGNORE_CASE,
        )
        private val FEAT_TAIL = Regex("\\s(feat\\.?|ft\\.?|featuring)\\s.*$", RegexOption.IGNORE_CASE)
        private val ARTIST_SPLIT = Regex(
            "\\s*(,|&|;|/|\\sx\\s|\\sand\\s|\\sfeat\\.?\\s|\\sft\\.?\\s|\\sfeaturing\\s|\\swith\\s)\\s*",
            RegexOption.IGNORE_CASE,
        )
        private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")

        fun splitArtists(artist: String): List<String> =
            artist.replace('\u00A0', ' ')
                .split(ARTIST_SPLIT)
                .map { it.trim() }
                .filter { it.isNotEmpty() }

        fun cleanTitleForSearch(title: String): String =
            title.replace(NOISE_IN_BRACKETS, " ")
                .replace(DASH_SUFFIX, "")
                .replace(FEAT_TAIL, "")
                .replace(Regex("\\s+"), " ")
                .trim()
                .ifEmpty { title }

        fun normalizeTitle(title: String): String = normalizeText(cleanTitleForSearch(title))

        fun normalizeText(text: String): String =
            stripAccents(text.lowercase())
                .replace(NON_WORD, " ")
                .trim()

        fun similarity(a: String, b: String): Double {
            if (a.isEmpty() || b.isEmpty()) return 0.0
            if (a == b) return 1.0
            val tokensA = a.split(' ').toSet()
            val tokensB = b.split(' ').toSet()
            val intersection = tokensA.intersect(tokensB).size
            val jaccard = intersection.toDouble() / (tokensA.size + tokensB.size - intersection)
            val compactA = a.replace(" ", "")
            val compactB = b.replace(" ", "")
            val edit = 1.0 - levenshtein(compactA, compactB).toDouble() / max(compactA.length, compactB.length)
            val containment = if (compactA.length >= 3 && compactB.length >= 3 &&
                (compactA.contains(compactB) || compactB.contains(compactA))
            ) {
                0.8
            } else {
                0.0
            }
            return maxOf(jaccard, edit, containment)
        }

        private fun levenshtein(a: String, b: String): Int {
            if (a.length > 200 || b.length > 200) return max(a.length, b.length) - min(a.length, b.length)
            var prev = IntArray(b.length + 1) { it }
            var curr = IntArray(b.length + 1)
            for (i in 1..a.length) {
                curr[0] = i
                for (j in 1..b.length) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    curr[j] = minOf(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
                }
                val tmp = prev
                prev = curr
                curr = tmp
            }
            return prev[b.length]
        }
    }
}

private val COMBINING_MARKS = Regex("[\\u0300-\\u036F\\u1AB0-\\u1AFF\\u1DC0-\\u1DFF\\u20D0-\\u20FF\\uFE20-\\uFE2F]+")

internal fun stripAccents(input: String): String {
    val noMarks = COMBINING_MARKS.replace(input, "")
    return buildString(noMarks.length) {
        for (ch in noMarks) {
            when (ch) {
                'à', 'á', 'â', 'ã', 'ä', 'å', 'ā', 'ă', 'ą' -> append('a')
                'ç', 'ć', 'ĉ', 'ċ', 'č' -> append('c')
                'ď', 'đ', 'ð' -> append('d')
                'è', 'é', 'ê', 'ë', 'ē', 'ĕ', 'ė', 'ę', 'ě' -> append('e')
                'ĝ', 'ğ', 'ġ', 'ģ' -> append('g')
                'ĥ', 'ħ' -> append('h')
                'ì', 'í', 'î', 'ï', 'ĩ', 'ī', 'ĭ', 'į', 'ı' -> append('i')
                'ĵ' -> append('j')
                'ķ' -> append('k')
                'ĺ', 'ļ', 'ľ', 'ŀ', 'ł' -> append('l')
                'ñ', 'ń', 'ņ', 'ň', 'ŉ' -> append('n')
                'ò', 'ó', 'ô', 'õ', 'ö', 'ø', 'ō', 'ŏ', 'ő' -> append('o')
                'ŕ', 'ŗ', 'ř' -> append('r')
                'ś', 'ŝ', 'ş', 'š', 'ș' -> append('s')
                'ţ', 'ť', 'ŧ', 'ț' -> append('t')
                'ù', 'ú', 'û', 'ü', 'ũ', 'ū', 'ŭ', 'ů', 'ű', 'ų' -> append('u')
                'ŵ' -> append('w')
                'ý', 'ÿ', 'ŷ' -> append('y')
                'ź', 'ż', 'ž' -> append('z')
                'ß' -> append("ss")
                'æ' -> append("ae")
                'œ' -> append("oe")
                else -> append(ch)
            }
        }
    }
}
