package com.softify.shared.db

import com.softify.shared.domain.Playlist
import com.softify.shared.domain.Track

class SoftifyLibraryRepository(
    inMemory: Boolean = false,
) {
    private val db = SoftifyDatabase(createDatabaseDriver(inMemory))
    private val queries = db.softifyDatabaseQueries

    fun saveTrack(track: Track, nowMs: Long = currentTimeMs()) {
        queries.upsertTrack(
            id = track.id,
            source_id = track.sourceId,
            title = track.title,
            artist = track.artist,
            album = track.album,
            duration_ms = track.durationMs,
            cover_url = track.coverUrl,
            is_liked = if (track.isLiked) 1L else 0L,
            updated_at_ms = nowMs,
        )
    }

    fun getAllTracks(): List<Track> =
        queries.selectAllTracks { id, sourceId, title, artist, album, durationMs, coverUrl, isLiked, _ ->
            Track(
                id = id,
                sourceId = sourceId,
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                coverUrl = coverUrl,
                isLiked = isLiked == 1L,
            )
        }.executeAsList()

    fun getLikedTracks(): List<Track> =
        queries.selectLikedTracks { id, sourceId, title, artist, album, durationMs, coverUrl, isLiked, _ ->
            Track(
                id = id,
                sourceId = sourceId,
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                coverUrl = coverUrl,
                isLiked = isLiked == 1L,
            )
        }.executeAsList()

    fun toggleLike(trackId: String, liked: Boolean, nowMs: Long = currentTimeMs()) {
        queries.setTrackLiked(is_liked = if (liked) 1L else 0L, updated_at_ms = nowMs, id = trackId)
    }

    fun savePlaylist(playlist: Playlist, tracks: List<Track> = emptyList(), nowMs: Long = currentTimeMs()) {
        queries.upsertPlaylist(
            id = playlist.id,
            name = playlist.name,
            description = playlist.description,
            is_imported = if (playlist.isImported) 1L else 0L,
            source_url = playlist.sourceUrl,
            created_at_ms = playlist.createdAtMs,
        )
        tracks.forEachIndexed { idx, track ->
            saveTrack(track, nowMs)
            queries.insertPlaylistEntry(
                playlist_id = playlist.id,
                track_id = track.id,
                position = idx.toLong(),
                added_at_ms = nowMs,
            )
        }
    }

    fun getPlaylists(): List<Playlist> {
        val playlists = queries.selectAllPlaylists { id, name, description, isImported, sourceUrl, createdAtMs ->
            Playlist(
                id = id,
                name = name,
                description = description,
                isImported = isImported == 1L,
                sourceUrl = sourceUrl,
                createdAtMs = createdAtMs,
                trackCount = 0,
            )
        }.executeAsList()
        return playlists.map { playlist ->
            val count = queries.selectTracksForPlaylist(playlist.id).executeAsList().size
            playlist.copy(trackCount = count)
        }
    }

    fun getPlaylistTracks(playlistId: String): List<Track> =
        queries.selectTracksForPlaylist(playlistId) { id, sourceId, title, artist, album, durationMs, coverUrl, isLiked, _ ->
            Track(
                id = id,
                sourceId = sourceId,
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                coverUrl = coverUrl,
                isLiked = isLiked == 1L,
            )
        }.executeAsList()

    fun recordPlay(track: Track, completionRatio: Double = 1.0, skipped: Boolean = false, nowMs: Long = currentTimeMs()) {
        saveTrack(track, nowMs)
        queries.insertHistory(
            track_id = track.id,
            played_at_ms = nowMs,
            completion_ratio = completionRatio,
            skipped = if (skipped) 1L else 0L,
        )
    }

    fun getRecentHistory(limit: Long = 50): List<Track> =
        queries.selectRecentHistory(limit) { id, sourceId, title, artist, album, durationMs, coverUrl, isLiked, _, _ ->
            Track(
                id = id,
                sourceId = sourceId,
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                coverUrl = coverUrl,
                isLiked = isLiked == 1L,
            )
        }.executeAsList()

    fun setSetting(key: String, value: String) {
        queries.upsertSetting(key, value)
    }

    fun getSetting(key: String): String? =
        queries.selectSetting(key).executeAsOneOrNull()
}

expect fun currentTimeMs(): Long
