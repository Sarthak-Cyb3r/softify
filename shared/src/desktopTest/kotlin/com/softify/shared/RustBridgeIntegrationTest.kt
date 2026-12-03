package com.softify.shared

import com.softify.shared.audio.PlaybackStatus
import com.softify.shared.audio.createAudioPlayerEngine
import com.softify.shared.db.SoftifyLibraryRepository
import com.softify.shared.domain.LoudnessProfile
import com.softify.shared.domain.Playlist
import com.softify.shared.domain.RecommendationCandidate
import com.softify.shared.domain.SearchCandidate
import com.softify.shared.domain.SearchIntent
import com.softify.shared.domain.Track
import com.softify.shared.engine.SoftifyCoreService
import com.softify.shared.state.SoftifyAppController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class RustBridgeIntegrationTest {
    private val service = SoftifyCoreService()

    @Test
    fun rustBridgeExecutesCoreEngineFunctions() {
        // 1. Equalizer presets from Rust
        val presets = service.getEqualizerPresets()
        assertTrue(presets.any { it.name == "Bass Booster" })

        // 2. Loudness limiter via JNI
        val gain = service.computeLoudnessGain(LoudnessProfile.NORMAL, -20.0, 0.9, 3.0)
        assertTrue(gain in 0.05..2.0)

        // 3. TTML syllable lyrics parsing via Rust quick-xml
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p begin="00:01.000"><span begin="00:01.000" end="00:01.500">Soft</span><span begin="00:01.500" end="00:02.000">ify</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val synced = service.parseTtmlLyrics("t1", ttml)
        assertEquals("SYLLABLE_SYNCED", synced.syncType)
        assertEquals("Softify", synced.lines.first().text)

        // 4. Search intent + reranking + variant deduplication
        assertEquals(SearchIntent.ARTIST, service.classifySearchIntent("Arijit Singh"))
        val t1 = Track(id = "1", sourceId = "saavn_1", title = "Nightcall", artist = "Kavinsky", durationMs = 258_000)
        val t1Lofi = Track(id = "1_lofi", sourceId = "saavn_1b", title = "Nightcall (Lofi Mix)", artist = "Kavinsky", durationMs = 250_000)
        val t2 = Track(id = "2", sourceId = "saavn_2", title = "Other", artist = "Unknown", durationMs = 180_000)
        val ranked = service.rerankSearch("nightcall", listOf(SearchCandidate(t2), SearchCandidate(t1Lofi), SearchCandidate(t1)))
        assertEquals("1", ranked.first().track.id)
        assertEquals(2, ranked.size)

        // 5. Recommendation ranker + M3U8 export/import roundtrip & MMR diversity
        val recRanked = service.rankRecommendations(
            listOf(
                RecommendationCandidate(t2, mapOf("taste_sim" to 0.1, "artist_skip_penalty" to 2.0)),
                RecommendationCandidate(t1, mapOf("taste_sim" to 0.9, "cooccurrence" to 0.8)),
            ),
        )
        assertEquals("1", recRanked.first().track.id)
        val m3u = service.exportM3u8("Favorites", listOf(t1, t2))
        val imported = service.importM3u8(m3u)
        assertEquals(2, imported.size)
        val mmr = service.applyMmrDiversity(listOf(t1, t1.copy(id = "1b"), t1.copy(id = "1c"), t2), maxPerArtist = 2)
        assertEquals(3, mmr.size)

        // 6. Reactive controller wired to in-memory SQLite + audio engine + dynamic queue
        val controller = SoftifyAppController(
            core = service,
            audioEngine = createAudioPlayerEngine(),
            repository = SoftifyLibraryRepository(inMemory = true),
            enableRemoteCalls = false,
        )
        assertTrue(controller.state.value.presets.isNotEmpty())
        assertTrue(controller.state.value.recommendations.isNotEmpty())
        val firstTrack = controller.state.value.libraryTracks.last()
        controller.playTrack(firstTrack)
        assertEquals(firstTrack.id, controller.state.value.queue.currentTrack?.id)
        assertNotEquals(controller.state.value.libraryTracks.map { it.id }, controller.state.value.queue.tracks.map { it.id })
        val firstId = controller.state.value.libraryTracks.first().id
        val wasLiked = controller.state.value.libraryTracks.first().isLiked
        controller.toggleLike(firstId)
        assertEquals(!wasLiked, controller.state.value.libraryTracks.first().isLiked)
        controller.updateSearchQuery("nightcall")
        assertTrue(controller.state.value.searchResults.isNotEmpty())
        controller.selectEqualizerPreset("Rock")
        assertEquals("Rock", controller.state.value.equalizer.currentPreset)
        controller.release()
    }

    @Test
    fun sqliteRepositoryAndAudioEngineWorkInMemory() {
        val repo = SoftifyLibraryRepository(inMemory = true)
        val t = Track(
            id = "track_1",
            sourceId = "saavn_1",
            title = "Midnight City",
            artist = "M83",
            durationMs = 243_000,
            isLiked = true,
        )
        repo.savePlaylist(
            Playlist(id = "pl_1", name = "Favorites", createdAtMs = 1_700_000_000_000L),
            tracks = listOf(t),
        )
        repo.recordPlay(t, completionRatio = 1.0, skipped = false)
        repo.setSetting("quality", "high")

        assertEquals(1, repo.getLikedTracks().size)
        assertEquals(1, repo.getPlaylistTracks("pl_1").size)
        assertEquals(1, repo.getPlaylists().single().trackCount)
        assertEquals(1, repo.getRecentHistory().size)
        assertEquals("high", repo.getSetting("quality"))

        val engine = createAudioPlayerEngine()
        assertEquals(PlaybackStatus.IDLE, engine.state.value.status)
        engine.setVolume(0.75f)
        engine.setPlaybackSpeed(1.25f)
        assertEquals(0.75f, engine.state.value.volume)
        assertEquals(1.25f, engine.state.value.speed)
        engine.release()
    }
}
