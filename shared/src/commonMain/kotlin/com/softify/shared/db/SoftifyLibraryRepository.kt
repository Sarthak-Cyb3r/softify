package com.softify.shared.db

import com.softify.shared.domain.Playlist
import com.softify.shared.domain.Track
import com.softify.shared.network.AuthService
import com.softify.shared.network.ServiceAuthTokens

data class TasteProfileEntry(
    val entityKey: String,
    val score: Double,
    val playCount: Long,
    val updatedAtMs: Long,
)

data class CooccurrenceEntry(
    val sourceTrackId: String,
    val targetTrackId: String,
    val weight: Double,
)

data class BanditStateEntry(
    val shelfId: String,
    val epsilon: Double,
    val pullCount: Long,
    val cumulativeReward: Double,
    val currentNoveltyRatio: Double,
    val updatedAtMs: Long,
)

data class CachedTrackEntry(
    val trackId: String,
    val localPath: String,
    val fileSizeBytes: Long,
    val bitrate: Int,
    val container: String,
    val cachedAtMs: Long,
    val lastAccessedMs: Long,
)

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

    // --- Taste Profile ---

    fun upsertTasteProfile(
        entityKey: String,
        score: Double,
        playCount: Long,
        nowMs: Long = currentTimeMs(),
    ) {
        queries.upsertTasteProfile(
            entity_key = entityKey,
            score = score,
            play_count = playCount,
            updated_at_ms = nowMs,
        )
    }

    fun incrementTasteProfile(
        entityKey: String,
        scoreDelta: Double,
        nowMs: Long = currentTimeMs(),
    ) {
        val existing = getTasteProfile(entityKey)
        val nextScore = ((existing?.score ?: 0.0) + scoreDelta).coerceIn(-10.0, 100.0)
        val nextCount = (existing?.playCount ?: 0L) + 1L
        upsertTasteProfile(entityKey, nextScore, nextCount, nowMs)
    }

    fun getTasteProfile(entityKey: String): TasteProfileEntry? =
        queries.selectTasteProfileByKey(entityKey) { key, score, playCount, updatedAtMs ->
            TasteProfileEntry(
                entityKey = key,
                score = score,
                playCount = playCount,
                updatedAtMs = updatedAtMs,
            )
        }.executeAsOneOrNull()

    fun getAllTasteProfiles(): List<TasteProfileEntry> =
        queries.selectAllTasteProfiles { key, score, playCount, updatedAtMs ->
            TasteProfileEntry(
                entityKey = key,
                score = score,
                playCount = playCount,
                updatedAtMs = updatedAtMs,
            )
        }.executeAsList()

    fun deleteTasteProfile(entityKey: String) {
        queries.deleteTasteProfile(entityKey)
    }

    // --- Cooccurrence ---

    fun upsertCooccurrence(sourceTrackId: String, targetTrackId: String, weight: Double) {
        if (sourceTrackId == targetTrackId) return
        queries.upsertCooccurrence(
            source_track_id = sourceTrackId,
            target_track_id = targetTrackId,
            weight = weight,
        )
    }

    fun recordCooccurrence(sourceTrackId: String, targetTrackId: String, weightDelta: Double = 1.0) {
        if (sourceTrackId == targetTrackId) return
        val existing = getCooccurrenceWeight(sourceTrackId, targetTrackId)
        upsertCooccurrence(sourceTrackId, targetTrackId, (existing + weightDelta).coerceAtLeast(0.0))
    }

    fun getCooccurrenceWeight(sourceTrackId: String, targetTrackId: String): Double =
        queries.selectCooccurrenceWeight(sourceTrackId, targetTrackId).executeAsOneOrNull() ?: 0.0

    fun getCooccurrencesForTrack(sourceTrackId: String, limit: Long = 50): List<CooccurrenceEntry> =
        queries.selectCooccurrencesForSource(sourceTrackId, limit) { src, tgt, weight ->
            CooccurrenceEntry(
                sourceTrackId = src,
                targetTrackId = tgt,
                weight = weight,
            )
        }.executeAsList()

    // --- Bandit States ---

    fun saveBanditState(
        shelfId: String,
        epsilon: Double,
        pullCount: Long,
        cumulativeReward: Double,
        currentNoveltyRatio: Double,
        nowMs: Long = currentTimeMs(),
    ) {
        queries.upsertBanditState(
            shelf_id = shelfId,
            epsilon = epsilon,
            pull_count = pullCount,
            cumulative_reward = cumulativeReward,
            current_novelty_ratio = currentNoveltyRatio,
            updated_at_ms = nowMs,
        )
    }

    fun getBanditState(shelfId: String): BanditStateEntry? =
        queries.selectBanditState(shelfId) { id, epsilon, pullCount, cumulativeReward, noveltyRatio, updatedAtMs ->
            BanditStateEntry(
                shelfId = id,
                epsilon = epsilon,
                pullCount = pullCount,
                cumulativeReward = cumulativeReward,
                currentNoveltyRatio = noveltyRatio,
                updatedAtMs = updatedAtMs,
            )
        }.executeAsOneOrNull()

    fun getAllBanditStates(): List<BanditStateEntry> =
        queries.selectAllBanditStates { id, epsilon, pullCount, cumulativeReward, noveltyRatio, updatedAtMs ->
            BanditStateEntry(
                shelfId = id,
                epsilon = epsilon,
                pullCount = pullCount,
                cumulativeReward = cumulativeReward,
                currentNoveltyRatio = noveltyRatio,
                updatedAtMs = updatedAtMs,
            )
        }.executeAsList()

    // --- Artist Snoozes ---

    fun snoozeArtist(artistId: String, snoozedUntilMs: Long) {
        queries.upsertSnooze(artist_id = artistId, snoozed_until_ms = snoozedUntilMs)
    }

    fun unsnoozeArtist(artistId: String) {
        queries.deleteSnooze(artistId)
    }

    fun getActiveSnoozedArtists(nowMs: Long = currentTimeMs()): Set<String> =
        queries.selectActiveSnoozes(nowMs).executeAsList().toSet()

    fun pruneExpiredSnoozes(nowMs: Long = currentTimeMs()) {
        queries.deleteExpiredSnoozes(nowMs)
    }

    // --- Auth Tokens ---

    fun saveAuthTokens(tokens: ServiceAuthTokens) {
        queries.upsertAuthToken(
            service = tokens.service.name,
            bearer_token = tokens.bearerToken,
            cookie_header = tokens.cookieHeader,
            sapisid = tokens.sapisid,
            visitor_data = tokens.visitorData,
            music_user_token = tokens.musicUserToken,
            account_name = tokens.accountName,
            account_email = tokens.accountEmail,
            captured_at_ms = tokens.capturedAtMs,
            expires_at_ms = tokens.expiresAtMs,
        )
    }

    fun getAuthTokens(service: AuthService): ServiceAuthTokens? =
        queries.selectAuthToken(service.name) { svc, bearer, cookie, sapisid, visitorData, mut, name, email, capturedAt, expiresAt ->
            ServiceAuthTokens(
                service = AuthService.valueOf(svc),
                bearerToken = bearer,
                cookieHeader = cookie,
                sapisid = sapisid,
                visitorData = visitorData,
                musicUserToken = mut,
                accountName = name,
                accountEmail = email,
                capturedAtMs = capturedAt,
                expiresAtMs = expiresAt,
            )
        }.executeAsOneOrNull()

    fun getAllAuthTokens(): List<ServiceAuthTokens> =
        queries.selectAllAuthTokens().executeAsList().mapNotNull { row ->
            runCatching {
                ServiceAuthTokens(
                    service = AuthService.valueOf(row.service),
                    bearerToken = row.bearer_token,
                    cookieHeader = row.cookie_header,
                    sapisid = row.sapisid,
                    visitorData = row.visitor_data,
                    musicUserToken = row.music_user_token,
                    accountName = row.account_name,
                    accountEmail = row.account_email,
                    capturedAtMs = row.captured_at_ms,
                    expiresAtMs = row.expires_at_ms,
                )
            }.getOrNull()
        }

    fun deleteAuthTokens(service: AuthService) {
        queries.deleteAuthToken(service.name)
    }

    // --- Cached Tracks ---

    fun saveCachedTrack(
        trackId: String,
        localPath: String,
        fileSizeBytes: Long = 0L,
        bitrate: Int = 0,
        container: String = "mp4",
        nowMs: Long = currentTimeMs(),
    ) {
        queries.upsertCachedTrack(
            track_id = trackId,
            local_path = localPath,
            file_size_bytes = fileSizeBytes,
            bitrate = bitrate.toLong(),
            container = container,
            cached_at_ms = nowMs,
            last_accessed_ms = nowMs,
        )
    }

    fun getCachedTrack(trackId: String): CachedTrackEntry? =
        queries.selectCachedTrack(trackId) { id, path, size, bitrate, container, cachedAt, lastAccessed ->
            CachedTrackEntry(
                trackId = id,
                localPath = path,
                fileSizeBytes = size,
                bitrate = bitrate.toInt(),
                container = container,
                cachedAtMs = cachedAt,
                lastAccessedMs = lastAccessed,
            )
        }.executeAsOneOrNull()

    fun getAllCachedTracks(): List<CachedTrackEntry> =
        queries.selectAllCachedTracks { id, path, size, bitrate, container, cachedAt, lastAccessed ->
            CachedTrackEntry(
                trackId = id,
                localPath = path,
                fileSizeBytes = size,
                bitrate = bitrate.toInt(),
                container = container,
                cachedAtMs = cachedAt,
                lastAccessedMs = lastAccessed,
            )
        }.executeAsList()

    fun touchCachedTrack(trackId: String, nowMs: Long = currentTimeMs()) {
        queries.touchCachedTrack(last_accessed_ms = nowMs, track_id = trackId)
    }

    fun deleteCachedTrack(trackId: String) {
        queries.deleteCachedTrack(trackId)
    }

    fun getTotalCachedBytes(): Long =
        queries.sumCachedBytes().executeAsOne()

    fun wipeAllUserData() {
        queries.transaction {
            runCatching { queries.clearPlaylistEntries() }
            runCatching { queries.clearListeningHistory() }
            runCatching { queries.clearTracks() }
            runCatching { queries.clearPlaylists() }
            runCatching { queries.clearTasteProfile() }
            runCatching { queries.clearCooccurrence() }
            runCatching { queries.clearBanditStates() }
            runCatching { queries.clearArtistSnoozes() }
            runCatching { queries.clearAuthTokens() }
            runCatching { queries.clearCachedTracks() }
            runCatching { queries.clearAppSettings() }
        }
    }
}

expect fun currentTimeMs(): Long
