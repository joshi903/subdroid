package io.github.joshi903.subdroid

import io.github.joshi903.subdroid.ui.albumsOf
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
        assertEquals("not measured, says Navidrome", 0.562f, loudness(0.5f, ReplayGain(0f, 0f, trackPeak = 1f)), 0.001f)
        assertEquals("measured, and just right", 1f, loudness(0.5f, ReplayGain(0f, 0f, trackPeak = 0.9f)), 0f)
        assertEquals("quiet songs are raised", 1.995f, loudness(0.5f, ReplayGain(trackGain = 6f)), 0.001f)
        assertEquals("but never by more than 12 dB", 4f, loudness(1f, ReplayGain(trackGain = 6f)), 0f)
    }

    @Test
    fun `endless songs are the last ones that have not played`() {
        fun from(queue: String, current: Int) = endlessFrom(queue.length, current) { queue[it] == 'e' }
        assertEquals(2, from("cceee", 0))
        assertEquals("one that plays counts as part of the queue", 3, from("cceee", 2))
        assertEquals("so does one with a chosen song behind it", 4, from("ccece", 0))
        assertEquals(5, from("cceee", 4))
        assertEquals(3, from("ccc", 0))
        assertEquals(0, from("", 0))
    }

    @Test
    fun `downloads are grouped by album`() {
        val songs = listOf(
            Song("3", artist = "B", album = "Two", albumId = "y", track = 3),
            Song("2", artist = "A", album = "One", albumId = "x", artistId = "a", track = 2, duration = 60),
            Song("1", artist = "A", album = "One", albumId = "x", artistId = "a", track = 1, duration = 30),
            Song("4", artist = "C", album = "Two", albumId = "y", track = 1),
            Song("5", album = "No album page"),
        )
        val (one, two) = albumsOf(songs).sortedBy { it.name }
        assertEquals(2, albumsOf(songs).size)
        assertEquals(listOf("1", "2"), one.song.map { it.id })
        assertEquals(listOf("A", "a", 2, 90), listOf(one.artist, one.artistId, one.songCount, one.duration))
        assertEquals(listOf("Various artists", null), listOf(two.artist, two.artistId))
    }

    @Test
    fun `versions are compared number by number`() {
        assertTrue(isNewer("1.10.0", "1.9.2"))
        assertTrue(isNewer("2.0", "1.9.9"))
        assertTrue(isNewer("1.5.0.1", "1.5.0"))
        assertFalse(isNewer("1.5.0", "1.5.0"))
        assertFalse(isNewer("1.5", "1.5.0"))
        assertFalse(isNewer("1.4.9", "1.5.0"))
        assertFalse(isNewer("nonsense", "1.5.0"))
    }

    @Test
    fun `reads a release from GitHub`() {
        val release = json.decodeFromString<Release>(
            """{"url":"https://api.github.com/x","tag_name":"v1.6.0","draft":false,"body":"## New\r\n- **Swipe** the `cover`.\n\n* Fixed: a crash\n","assets":[
            {"name":"notes.txt","size":5,"digest":null,"browser_download_url":"https://github.com/notes.txt"},
            {"name":"Subdroid-1.6.0.apk","size":3079877,"digest":"sha256:4ff6","browser_download_url":"https://github.com/a.apk"}]}""",
        )
        assertEquals("1.6.0", release.version)
        assertEquals(Asset("Subdroid-1.6.0.apk", 3079877, "sha256:4ff6", "https://github.com/a.apk"), release.apk)
        assertEquals(listOf("New", "Swipe the cover.", "Fixed: a crash"), release.notes)
        assertEquals("no notes are fine", emptyList<String>(), json.decodeFromString<Release>("""{"tag_name":"v1","body":null}""").notes)
    }
}
