package com.mochyy.mochymusic.module.navidrome

import com.mochyy.mochymusic.module.AccountState
import com.mochyy.mochymusic.module.HttpRequest
import com.mochyy.mochymusic.module.HttpResponse
import com.mochyy.mochymusic.module.ModuleHost
import com.mochyy.mochymusic.module.ModuleStorage
import com.mochyy.mochymusic.module.ResolveResult
import com.mochyy.mochymusic.module.ServiceHeaders
import com.mochyy.mochymusic.module.TrackQuery
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NavidromeModuleTest {

    private class FakeHost(private val handler: (HttpRequest) -> HttpResponse) : ModuleHost {
        private val map = HashMap<String, String>()
        val requests = mutableListOf<String>()
        override val storage = object : ModuleStorage {
            override fun get(key: String): String? = map[key]
            override fun set(key: String, value: String?) {
                if (value == null) map.remove(key) else map[key] = value
            }
        }
        override fun http(request: HttpRequest): HttpResponse {
            requests += request.url
            return handler(request)
        }
        override fun log(message: String) {}
        override val folder: File = File(System.getProperty("java.io.tmpdir"), "navidrome-test")
    }

    private fun jsonOk(body: String): HttpResponse =
        HttpResponse(200, """{"subsonic-response":{"status":"ok","version":"1.16.1","type":"navidrome","serverVersion":"0.54.3",$body}}""".toByteArray())

    @Test
    fun `normalizeServerUrl cleans trailing paths and adds scheme`() {
        assertEquals("https://music.example.com", NavidromeModule.normalizeServerUrl("music.example.com/app/#/album"))
        assertEquals("http://100.64.0.10:4533", NavidromeModule.normalizeServerUrl("http://100.64.0.10:4533/rest/"))
    }

    @Test
    fun `sign in, lossless resolve, search, categories, shelves, and two-way writes work end-to-end`() = runBlocking {
        val host = FakeHost { req ->
            val u = req.url
            when {
                "/rest/ping.view" in u -> jsonOk(""""openSubsonic":true""")
                "/rest/search3.view" in u -> jsonOk(
                    """
                    "searchResult3":{
                      "song":[{"id":"tr-1","title":"Midnight City","artist":"M83","album":"Hurry Up, We're Dreaming","duration":243,"suffix":"flac","bitRate":1040,"samplingRate":96000,"bitDepth":24,"coverArt":"al-1"}],
                      "album":[{"id":"al-1","name":"Hurry Up, We're Dreaming","artist":"M83","songCount":22,"year":2011,"coverArt":"al-1"}],
                      "artist":[{"id":"ar-1","name":"M83","coverArt":"ar-1"}]
                    }
                    """.trimIndent(),
                )
                "/rest/getStarred2.view" in u -> jsonOk(
                    """
                    "starred2":{
                      "song":[{"id":"tr-1","title":"Midnight City","artist":"M83","album":"Hurry Up, We're Dreaming","duration":243,"suffix":"flac","coverArt":"al-1"}]
                    }
                    """.trimIndent(),
                )
                "/rest/getPlaylists.view" in u -> jsonOk(
                    """
                    "playlists":{
                      "playlist":[{"id":"pl-1","name":"Synthwave","owner":"roo","songCount":12,"coverArt":"pl-1"}]
                    }
                    """.trimIndent(),
                )
                "/rest/getGenres.view" in u -> jsonOk(
                    """
                    "genres":{
                      "genre":[{"value":"Electronic","songCount":120},{"value":"Indie Rock","songCount":85}]
                    }
                    """.trimIndent(),
                )
                "/rest/getAlbumList2.view" in u -> jsonOk(
                    """
                    "albumList2":{
                      "album":[{"id":"al-1","name":"Hurry Up, We're Dreaming","artist":"M83","songCount":22,"year":2011,"coverArt":"al-1"}]
                    }
                    """.trimIndent(),
                )
                "/rest/getRandomSongs.view" in u -> jsonOk(
                    """
                    "randomSongs":{
                      "song":[
                        {"id":"tr-1","title":"Midnight City","artist":"M83","duration":243},
                        {"id":"tr-2","title":"Wait","artist":"M83","duration":343},
                        {"id":"tr-3","title":"Intro","artist":"M83","duration":322},
                        {"id":"tr-4","title":"Outro","artist":"M83","duration":247}
                      ]
                    }
                    """.trimIndent(),
                )
                "/rest/star.view" in u || "/rest/unstar.view" in u || "/rest/updatePlaylist.view" in u -> jsonOk(""""ignored":true""")
                "/rest/createPlaylist.view" in u -> jsonOk(""""playlist":{"id":"pl-2","name":"Late Night"}""")
                else -> jsonOk(""""ignored":true""")
            }
        }

        val mod = NavidromeModule().apply { attach(host) }
        val accepted = mod.onSignInHeader(
            name = ServiceHeaders.NAVIDROME_CREDENTIALS,
            value = """{"url":"http://100.64.0.10:4533/app/","username":"roo","password":"secret123","authMode":"token"}""",
            url = "http://100.64.0.10:4533/app/",
        )
        assertTrue(accepted)
        val state = mod.verifyAccount()
        assertTrue(state is AccountState.SignedIn)
        assertEquals("roo", mod.profile()?.displayName)
        assertEquals("Navidrome 0.54.3", mod.profile()?.planLabel)

        val resolved = mod.resolve(TrackQuery(title = "Midnight City", artists = listOf("M83"), durationMs = 243_000L), emptyMap())
        assertTrue(resolved is ResolveResult.Found)
        val stream = (resolved as ResolveResult.Found).stream
        assertEquals("FLAC", stream.codec)
        assertEquals("FLAC 24-bit 96 kHz", stream.qualityLabel)
        assertEquals(96_000, stream.sampleRateHz)
        assertTrue(stream.url.contains("/rest/stream.view"))
        assertTrue(stream.url.contains("format=raw"))
        assertTrue(stream.url.contains("t=") && stream.url.contains("s="))

        val search = mod.search("Midnight City", 10)
        assertEquals(1, search.tracks.size)
        assertEquals(1, search.albums.size)
        assertEquals(1, search.artists.size)

        val genres = mod.categories()
        assertEquals(listOf("Electronic", "Indie Rock"), genres.map { it.title })

        val playlists = mod.playlists(50)
        assertEquals(2, playlists.size)
        assertTrue(playlists[0].isLiked)
        assertEquals("Synthwave", playlists[1].name)

        val shelves = mod.personalizedShelves()
        assertTrue(shelves.any { it.id == "navidrome:recent" })
        assertTrue(shelves.any { it.id == "navidrome:random" })

        assertTrue(mod.setTrackLiked("tr-1", true))
        assertEquals("pl-2", mod.createServicePlaylist("Late Night")?.id)
        assertTrue(mod.renameServicePlaylist("pl-2", "Night Drive"))
        assertTrue(mod.addTracksToPlaylist("pl-2", listOf("tr-1")))
    }
}
