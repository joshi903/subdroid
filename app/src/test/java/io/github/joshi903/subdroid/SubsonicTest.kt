package io.github.joshi903.subdroid

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SubsonicTest {
    private val session = Session.create(" music.example/ ", "demo", "demo", "abc123")

    @Test
    fun `address and login are normalized`() {
        assertEquals("https://music.example", session.server)
        assertEquals("598e6c65d59c3568a94131250f7e213d", session.token)
        assertEquals("https://music.example/sub", Session.create("https://music.example/sub/rest", "a", "b", "c").server)
        assertEquals("/sub/rest/ping.view", Session.create("music.example/sub", "a", "b", "c").url("ping").encodedPath)
        assertThrows(IOException::class.java) { Session.create("not a host", "a", "b", "c").url("ping") }
    }

    @Test
    fun `urls escape ids and carry the quality`() {
        assertTrue("id=dc-1%3A2" in session.cover("dc-1:2", 300) || "id=dc-1:2" in session.cover("dc-1:2", 300))
        assertTrue(session.stream("x&y=z", Quality.Original).contains("id=x%26y%3Dz&format=raw"))
        assertTrue(session.stream("x", Quality.Medium).endsWith("format=mp3&maxBitRate=192"))
    }

    @Test
    fun `parses navidrome replies`() {
        val reply = parseReply(
            """{"subsonic-response":{"status":"ok","type":"navidrome","randomSongs":{"song":[
            {"id":"63j","title":"Staff Roll","album":"Mario Kart World","artist":"A • B","track":63,"coverArt":"dc-2i5:2",
             "duration":163,"discNumber":2,"albumId":"2i5","artistId":"1qb","replayGain":{},"genres":[{"name":"Game"}]}]}}}""",
        )
        val song = reply.list<Song>("randomSongs", "song").single()
        assertEquals(Song("63j", "Staff Roll", "A • B", "Mario Kart World", "2i5", "1qb", "dc-2i5:2", 163, 63, 2, ReplayGain()), song)
        assertEquals(song, json.decodeFromString<Song>(json.encodeToString(song)))
    }

    @Test
    fun `missing lists are empty`() {
        val reply = parseReply("""{"subsonic-response":{"status":"ok","topSongs":{}}}""")
        assertEquals(emptyList<Song>(), reply.list<Song>("topSongs", "song"))
        assertEquals(emptyList<Song>(), reply.list<Song>("searchResult3", "song"))
    }

    @Test
    fun `errors inside http 200 are errors`() {
        val e = assertThrows(SubsonicException::class.java) {
            parseReply("""{"subsonic-response":{"status":"failed","error":{"code":40,"message":"Wrong username or password"}}}""")
        }
        assertEquals(40, e.code)
        assertEquals("Wrong username or password", e.message)
        assertFalse(assertThrows(IOException::class.java) { parseReply("<html>") } is SubsonicException)
        assertThrows(IOException::class.java) { parseReply("[]") }
    }

    @Test
    fun `reordering and play counting`() {
        assertEquals(listOf("b", "c", "a"), listOf("a", "b", "c").moved(0, 2))
        assertEquals(listOf("c", "a", "b"), listOf("a", "b", "c").moved(2, 0))
        assertEquals(30, playCountsAfter(240))
        assertEquals(6, playCountsAfter(12))
        assertEquals(1, playCountsAfter(1))
        assertEquals(30, playCountsAfter(0))
    }

    @Test
    fun `volume slider and even volume combine`() {
        assertEquals("the middle is normal", 1f, loudness(0.5f, null), 0f)
        assertEquals(0.25f, loudness(0.25f, null), 0.001f)
        assertEquals("the end is 12 dB louder", 4f, loudness(1f, null), 0f)
        assertEquals(0f, loudness(0f, ReplayGain(trackGain = 9f)), 0f)
        assertEquals(0.501f, loudness(0.5f, ReplayGain(trackGain = -6f, albumGain = -1f)), 0.001f)
        assertEquals(0.891f, loudness(0.5f, ReplayGain(albumGain = -1f)), 0.001f)
        assertEquals("not measured", 0.562f, loudness(0.5f, ReplayGain()), 0.001f)
        assertEquals("quiet songs are raised", 1.995f, loudness(0.5f, ReplayGain(trackGain = 6f)), 0.001f)
        assertEquals("but never by more than 12 dB", 4f, loudness(1f, ReplayGain(trackGain = 6f)), 0f)
    }
}
