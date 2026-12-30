package com.softify.core.database

import com.softify.core.model.LyricLine
import com.softify.core.model.SyncedLyrics
import com.softify.core.model.Track
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * Fresh SQLite database for the KMP rewrite (zero legacy migration baggage).
 */
class SoftifyDatabase(
    dbFile: File = File(System.getProperty("user.home"), ".softify-kmp/softify.db"),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val conn: Connection

    init {
        dbFile.parentFile?.mkdirs()
        conn = DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}")
        migrate()
    }

    private fun migrate() {
        conn.createStatement().use { st ->
            st.execute("PRAGMA journal_mode=WAL;")
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS likes (
                    id TEXT PRIMARY KEY,
                    source_id TEXT NOT NULL,
                    title TEXT NOT NULL,
                    artist TEXT NOT NULL,
                    album TEXT,
                    duration_ms INTEGER NOT NULL,
                    cover_url TEXT,
                    created_at INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS history (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    track_id TEXT NOT NULL,
                    source_id TEXT NOT NULL,
                    title TEXT NOT NULL,
                    artist TEXT NOT NULL,
                    album TEXT,
                    duration_ms INTEGER NOT NULL,
                    cover_url TEXT,
                    played_at INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS lyrics_cache (
                    track_id TEXT PRIMARY KEY,
                    lines_json TEXT,
                    plain_text TEXT,
                    raw_lrc TEXT,
                    is_synced INTEGER NOT NULL,
                    provider TEXT NOT NULL,
                    updated_at INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS settings (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL
                )
                """.trimIndent(),
            )
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS monochrome_servers (
                    url TEXT PRIMARY KEY,
                    label TEXT NOT NULL
                )
                """.trimIndent(),
            )
        }
    }

    fun getSetting(key: String): String? {
        conn.prepareStatement("SELECT value FROM settings WHERE key = ?").use { ps ->
            ps.setString(1, key)
            ps.executeQuery().use { rs ->
                return if (rs.next()) rs.getString(1) else null
            }
        }
    }

    fun setSetting(key: String, value: String) {
        conn.prepareStatement(
            "INSERT INTO settings(key, value) VALUES(?, ?) ON CONFLICT(key) DO UPDATE SET value=excluded.value",
        ).use { ps ->
            ps.setString(1, key)
            ps.setString(2, value)
            ps.executeUpdate()
        }
    }

    fun toggleLike(track: Track): Boolean {
        val liked = isLiked(track.id)
        if (liked) {
            conn.prepareStatement("DELETE FROM likes WHERE id = ?").use { ps ->
                ps.setString(1, track.id)
                ps.executeUpdate()
            }
            return false
        }
        conn.prepareStatement(
            "INSERT OR REPLACE INTO likes(id, source_id, title, artist, album, duration_ms, cover_url, created_at) VALUES(?,?,?,?,?,?,?,?)",
        ).use { ps ->
            ps.setString(1, track.id)
            ps.setString(2, track.sourceId)
            ps.setString(3, track.title)
            ps.setString(4, track.artist)
            ps.setString(5, track.album)
            ps.setLong(6, track.durationMs)
            ps.setString(7, track.coverUrl)
            ps.setLong(8, System.currentTimeMillis())
            ps.executeUpdate()
        }
        return true
    }

    fun isLiked(trackId: String): Boolean {
        conn.prepareStatement("SELECT 1 FROM likes WHERE id = ?").use { ps ->
            ps.setString(1, trackId)
            ps.executeQuery().use { rs -> return rs.next() }
        }
    }

    fun listLikes(): List<Track> {
        val out = mutableListOf<Track>()
        conn.createStatement().use { st ->
            st.executeQuery("SELECT id, source_id, title, artist, album, duration_ms, cover_url FROM likes ORDER BY created_at DESC").use { rs ->
                while (rs.next()) {
                    out.add(
                        Track(
                            id = rs.getString(1),
                            sourceId = rs.getString(2),
                            title = rs.getString(3),
                            artist = rs.getString(4),
                            album = rs.getString(5),
                            durationMs = rs.getLong(6),
                            coverUrl = rs.getString(7),
                            isLiked = true,
                        ),
                    )
                }
            }
        }
        return out
    }

    fun recordHistory(track: Track) {
        conn.prepareStatement(
            "INSERT INTO history(track_id, source_id, title, artist, album, duration_ms, cover_url, played_at) VALUES(?,?,?,?,?,?,?,?)",
        ).use { ps ->
            ps.setString(1, track.id)
            ps.setString(2, track.sourceId)
            ps.setString(3, track.title)
            ps.setString(4, track.artist)
            ps.setString(5, track.album)
            ps.setLong(6, track.durationMs)
            ps.setString(7, track.coverUrl)
            ps.setLong(8, System.currentTimeMillis())
            ps.executeUpdate()
        }
    }

    fun listHistory(limit: Int = 40): List<Track> {
        val out = mutableListOf<Track>()
        conn.prepareStatement(
            "SELECT track_id, source_id, title, artist, album, duration_ms, cover_url FROM history ORDER BY played_at DESC LIMIT ?",
        ).use { ps ->
            ps.setInt(1, limit)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val id = rs.getString(1)
                    out.add(
                        Track(
                            id = id,
                            sourceId = rs.getString(2),
                            title = rs.getString(3),
                            artist = rs.getString(4),
                            album = rs.getString(5),
                            durationMs = rs.getLong(6),
                            coverUrl = rs.getString(7),
                            isLiked = isLiked(id),
                        ),
                    )
                }
            }
        }
        return out
    }

    fun getCachedLyrics(trackId: String): SyncedLyrics? {
        conn.prepareStatement(
            "SELECT lines_json, plain_text, raw_lrc, is_synced, provider FROM lyrics_cache WHERE track_id = ?",
        ).use { ps ->
            ps.setString(1, trackId)
            ps.executeQuery().use { rs ->
                if (!rs.next()) return null
                val linesRaw = rs.getString(1)
                val lines = if (!linesRaw.isNullOrBlank()) {
                    runCatching { json.decodeFromString<List<LyricLine>>(linesRaw) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                return SyncedLyrics(
                    trackId = trackId,
                    lines = lines,
                    plainLyrics = rs.getString(2),
                    rawLrc = rs.getString(3),
                    isSynced = rs.getInt(4) == 1 && lines.isNotEmpty(),
                    providerName = rs.getString(5) ?: "cache",
                )
            }
        }
    }

    fun saveLyrics(lyrics: SyncedLyrics) {
        conn.prepareStatement(
            "INSERT OR REPLACE INTO lyrics_cache(track_id, lines_json, plain_text, raw_lrc, is_synced, provider, updated_at) VALUES(?,?,?,?,?,?,?)",
        ).use { ps ->
            ps.setString(1, lyrics.trackId)
            ps.setString(2, json.encodeToString(lyrics.lines))
            ps.setString(3, lyrics.plainLyrics)
            ps.setString(4, lyrics.rawLrc)
            ps.setInt(5, if (lyrics.isSynced) 1 else 0)
            ps.setString(6, lyrics.providerName)
            ps.setLong(7, System.currentTimeMillis())
            ps.executeUpdate()
        }
    }

    fun listMonochromeServers(): List<String> {
        val out = mutableListOf<String>()
        conn.createStatement().use { st ->
            st.executeQuery("SELECT url FROM monochrome_servers ORDER BY url").use { rs ->
                while (rs.next()) out.add(rs.getString(1))
            }
        }
        return out
    }

    fun addMonochromeServer(url: String, label: String = url) {
        conn.prepareStatement("INSERT OR REPLACE INTO monochrome_servers(url, label) VALUES(?, ?)").use { ps ->
            ps.setString(1, url.trim().trimEnd('/'))
            ps.setString(2, label.trim())
            ps.executeUpdate()
        }
    }

    fun removeMonochromeServer(url: String) {
        conn.prepareStatement("DELETE FROM monochrome_servers WHERE url = ?").use { ps ->
            ps.setString(1, url.trim().trimEnd('/'))
            ps.executeUpdate()
        }
    }

    fun close() {
        runCatching { conn.close() }
    }
}
