package io.github.joshi903.subdroid.smoke

import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import java.util.regex.Pattern
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private const val PKG = "io.github.joshi903.subdroid"

@RunWith(AndroidJUnit4::class)
class SmokeTest {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val shots = File(InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: "/sdcard/Download")

    @Before
    fun fresh() {
        // The player animates and ticks constantly, so the screen is never "idle".
        Configurator.getInstance().waitForIdleTimeout = 0
        device.executeShellCommand("pm clear $PKG")
        launch()
    }

    @After
    fun last() = shot("end")

    private fun launch() {
        device.executeShellCommand("am start -W -n $PKG/.MainActivity")
        find(By.pkg(PKG), 60)
    }

    private fun shot(name: String) {
        Thread.sleep(1500) // let covers load and springs settle
        shots.mkdirs()
        device.takeScreenshot(File(shots, "$name.png"))
    }

    /** Slow emulators show "System UI isn't responding" and the like over the app. Only our own freezes count. */
    private fun dismissSystemDialog() {
        val title = device.findObject(By.text(Pattern.compile(".* isn't responding")))?.text ?: return
        assertTrue(title, !title.startsWith("Subdroid"))
        device.findObject(By.text("Wait"))?.click()
    }

    /** On a slow emulator, UI Automator misses updates and keeps searching an old copy of the screen. */
    private fun readAgain() {
        if (Build.VERSION.SDK_INT >= 34) InstrumentationRegistry.getInstrumentation().uiAutomation.clearCache()
    }

    private fun find(what: BySelector, seconds: Int = 40): UiObject2 {
        val end = System.currentTimeMillis() + seconds * 1000L
        while (System.currentTimeMillis() < end) {
            readAgain()
            device.wait(Until.findObject(what), 2000)?.let { return it }
            dismissSystemDialog()
        }
        shot("missing")
        throw AssertionError("Not on screen: $what")
    }

    private fun tap(what: BySelector) {
        repeat(3) {
            try {
                return find(what).click()
            } catch (_: androidx.test.uiautomator.StaleObjectException) {
            }
        }
    }

    /**
     * Taps the icon of a tab. Its label reaches into the strip where Android listens for the home gesture,
     * and a slow emulator sometimes takes a tap there for one.
     */
    private fun tapTab(name: String) {
        repeat(3) {
            try {
                find(By.text(name))
                val label = device.findObjects(By.text(name)).map { it.visibleBounds }.maxBy { it.top } // a page can have the same title
                device.click(label.centerX(), label.top - label.height())
                return
            } catch (_: androidx.test.uiautomator.StaleObjectException) {
            } catch (_: NoSuchElementException) { // gone between the two searches
            }
        }
    }

    /** Signs in to Navidrome's public demo. It has free music and nothing can be broken there. */
    private fun connect(password: String = "demo") {
        find(By.text("Connect"))
        listOf("demo.navidrome.org", "demo", password).forEachIndexed { i, value ->
            device.wait(Until.findObjects(By.clazz("android.widget.EditText")), 20_000)[i].text = value
        }
        Thread.sleep(1000) // the button is off until the fields are filled
        tap(By.text("Connect"))
    }

    /**
     * Types into the search field. A slow emulator needs over 10 seconds to look through the page with all the genres once,
     * so nothing else is looked for until the results have replaced it.
     */
    private fun search(query: String) {
        find(By.clazz("android.widget.EditText")).text = query
        Thread.sleep(4000)
    }

    /** Leaves the page of an album open, by default one with four songs. [query] must not equal [title], which would find the search field. */
    private fun openAlbum(query: String = "kosmonaut", title: String = "Kosmonaut") {
        tapTab("Search")
        search(query)
        tap(By.text("Albums"))
        // A song can have the same title.
        assertTrue("Song results stay", device.wait(Until.gone(By.desc(starts("More options for"))), 10_000))
        tap(By.text(title))
        find(By.text("Play"))
    }

    /** Scrolls down to a setting, and back up if a slow emulator went past it. */
    private fun scrollTo(text: String): UiObject2 {
        find(By.text("On Wi-Fi"))
        repeat(12) {
            readAgain()
            // Clear of the mini player and the navigation bar.
            val found = device.findObject(By.text(text))
            if (found != null && found.visibleBounds.bottom < device.displayHeight * 0.75) return found
            val (from, to) = if (it < 6) 6 to 3 else 3 to 6
            device.swipe(device.displayWidth / 2, device.displayHeight * from / 10, device.displayWidth / 2, device.displayHeight * to / 10, 40)
            Thread.sleep(1000)
        }
        return find(By.text(text), 5)
    }

    private fun starts(text: String) = Pattern.compile(Pattern.quote(text) + ".*", Pattern.DOTALL)

    /** Our media session's (state, position), as the system sees it. */
    private fun playback(): Pair<Int, Long> {
        val mine = device.executeShellCommand("dumpsys media_session").substringAfter("package=$PKG", "")
        val state = Regex("state=PlaybackState \\{state=(?:\\w+\\()?(\\d+)\\)?, position=(\\d+)").find(mine) ?: return 0 to 0
        return state.groupValues[1].toInt() to state.groupValues[2].toLong()
    }

    private fun assertPlaying(context: String) {
        Thread.sleep(1500) // the last tap may not have reached the player yet
        val end = System.currentTimeMillis() + 90_000 // the server is slow when it's busy
        var state = playback().first
        while (state != 3 && System.currentTimeMillis() < end) {
            Thread.sleep(500)
            state = playback().first
        }
        assertEquals("Not playing: $context", 3, state)
        find(By.desc("Pause"), 10)
        assertTrue("Playback broke: $context", device.findObject(By.textStartsWith("The server couldn't")) == null)
    }

    private fun seekTo(fraction: Float): Rect {
        val bar = find(By.desc("Song position")).visibleBounds
        device.click(bar.left + (bar.width() * fraction).toInt(), bar.centerY())
        return bar
    }

    /** The times next to the seek bar, but not the one in the status bar. */
    private val clock = By.pkg(PKG).text(Pattern.compile("(\\d+:)?\\d+:\\d\\d"))

    /** Seconds shown at the left of the seek bar, e.g. "1:23". */
    private fun shownSeconds(): Int {
        readAgain()
        val clocks = device.findObjects(clock)
        return clocks.minBy { it.visibleBounds.left }.text.split(":").fold(0) { total, part -> total * 60 + part.toInt() }
    }

    @Test
    fun listening() {
        find(By.text("Connect"))
        shot("01-connect")
        connect()

        find(By.text("Shuffle everything"))
        find(By.text("New on the server"))
        Thread.sleep(3000)
        shot("02-home")

        // Original quality from the server.
        tap(By.text("Shuffle everything"))
        assertPlaying("shuffle everything")
        tap(By.desc(starts("Now playing:")))
        find(By.desc("Song position"))
        shot("03-player")
        val before = shownSeconds()
        Thread.sleep(4000)
        assertTrue("The clock stands still", shownSeconds() > before)
        tap(By.desc("Like"))
        find(By.desc("Unlike"))
        seekTo(0.6f)
        assertPlaying("after seeking in an original file")
        tap(By.desc("Next song"))
        assertPlaying("next song")
        tap(By.desc("Queue"))
        shot("04-queue")
        tap(By.desc("Queue"))
        tap(By.desc("Close player"))

        // Search, open an album, build a playlist.
        tapTab("Search")
        shot("05-browse")
        search("kosmonaut")
        find(By.desc(starts("More options for")))
        shot("06-search")
        openAlbum()
        shot("07-album")
        tap(By.desc("Add album to playlist"))
        tap(By.text("New playlist"))
        find(By.clazz("android.widget.EditText")).text = "Road trip"
        tap(By.text("Create"))
        tap(By.desc("Save album to library"))
        tap(By.text("Play"))
        assertPlaying("album")
        device.pressBack()

        Thread.sleep(32_000) // long enough to count as a listen
        tapTab("Library")
        find(By.text("1 song"))
        find(By.text("Road trip"))
        find(By.text("Recent and most played"))
        shot("09-library")
        tap(By.text("Road trip"))
        find(By.desc("Rename playlist"))
        shot("10-playlist")

        // Everything survives a restart, and the queue is ready to resume.
        device.executeShellCommand("am force-stop $PKG")
        launch()
        find(By.desc(starts("Now playing:")))
        tap(By.desc("Play"))
        assertPlaying("resumed after a restart")
        tapTab("Library")
        find(By.text("Road trip"))
    }

    /** Lower quality is transcoded while it streams, so it arrives without a length. */
    @Test
    fun transcodedQuality() {
        device.executeShellCommand("cmd uimode night yes")
        connect()
        find(By.text("New on the server"))
        shot("20-home-dark")
        tap(By.desc("Settings"))
        find(By.text("On Wi-Fi"))
        shot("21-settings-dark")
        device.findObjects(By.text("192")).minBy { it.visibleBounds.top }.click()
        tap(By.desc("Back"))
        openAlbum("lagerfeuer", "8-bit lagerfeuer") // above 192 kbps, so it has to be converted
        tap(By.text("Play"))
        assertPlaying("transcoded")
        tap(By.desc(starts("Now playing:")))
        seekTo(0.7f)
        Thread.sleep(3000)
        assertPlaying("after seeking in a live transcode")
        val total = device.findObjects(clock).maxBy { it.visibleBounds.left }
            .text.split(":").fold(0) { t, p -> t * 60 + p.toInt() }
        val (_, position) = playback()
        assertTrue("Seek landed at $position ms of $total s", position > total * 500L)
        shot("22-player-dark")
        device.openNotification()
        shot("23-system-controls")
    }

    /** The loudest channel of any active audio track, in decibels, as the system mixes it. */
    private fun mixedVolume(name: String): Float {
        val dump = device.executeShellCommand("dumpsys media.audio_flinger")
        File(shots, "$name.txt").writeText(dump)
        val columns = dump.lines().first { "L dB" in it && "Active" in it }
        // Values end where their column title ends.
        val end = columns.indexOf("L dB") + 4
        val rows = dump.lines().filter { it.length >= end && Regex("\\syes\\s").containsMatchIn(it) }
        return rows.mapNotNull { row ->
            val value = row.substring(0, end).takeLastWhile { it != ' ' }
            if (value == "-inf") null else value.toFloatOrNull()
        }.max()
    }

    /** Whether the system's amplifier was running when [mixedVolume] wrote its report. */
    private fun boosted(name: String): Boolean {
        val effect = File(shots, "$name.txt").readText().substringBefore("Loudness Enhancer", "").substringAfterLast("Effect ID", "")
        assertTrue("No amplifier in $name", effect.isNotEmpty())
        // Columns: Session State Registered Internal Enabled Suspended
        return Regex("\\n\\s+\\d+\\s+\\d+\\s+[yn]\\s+[yn]\\s+([yn])").find(effect)!!.groupValues[1] == "y"
    }

    /** A tab always leads to its first page, and keeps what was typed there. */
    @Test
    fun tabsLeadToTheirFirstPage() {
        connect()
        tapTab("Library")
        tap(By.text("Downloads"))
        find(By.text(starts("Tap the download button")))
        tapTab("Library")
        find(By.text("Playlists"))

        openAlbum()
        find(By.desc("Download album"))
        tapTab("Search")
        assertEquals("kosmonaut", find(By.clazz("android.widget.EditText")).text)

        // Also when coming from another tab.
        tap(By.text("Kosmonaut"))
        find(By.desc("Download album"))
        tapTab("Library")
        find(By.text("Playlists"))
        tapTab("Search")
        assertEquals("kosmonaut", find(By.clazz("android.widget.EditText")).text)

        tapTab("Home")
        tap(By.desc("Settings"))
        find(By.text("On Wi-Fi"))
        tapTab("Home")
        find(By.text("Shuffle everything"))
    }

    /** The player in the quick settings comes from this notification. */
    private fun systemControls() = "|$PKG|" in device.executeShellCommand("cmd notification list")

    @Test
    fun swipingTheMiniPlayerAway() {
        connect()
        repeat(2) { round ->
            tap(By.text("Shuffle everything"))
            assertPlaying("round $round")
            waitFor("system controls", 20) { systemControls() } // a slow emulator shows them seconds after the music starts
            val mini = find(By.desc(starts("Now playing:"))).visibleBounds
            // A small tug springs back.
            device.swipe(mini.centerX(), mini.centerY(), mini.centerX(), mini.centerY() + mini.height() / 4, 60)
            Thread.sleep(2000)
            assertEquals("Hangs", mini.top, find(By.desc(starts("Now playing:"))).visibleBounds.top)
            assertEquals("A small tug must not stop the music", 3, playback().first)
            device.swipe(mini.centerX(), mini.centerY(), mini.centerX(), device.displayHeight - 5, 40)
            assertTrue("Mini player still there", device.wait(Until.gone(By.desc(starts("Now playing:"))), 15_000))
            shot("60-closed-$round")
            assertTrue("Still playing", playback().first != 3)
            val end = System.currentTimeMillis() + 20_000 // a slow emulator needs a while to remove them
            while (systemControls() && System.currentTimeMillis() < end) Thread.sleep(500)
            assertTrue("System controls still there", !systemControls())
        }
        assertTrue("Service still started: ${service()}", "startRequested=true" !in service().substringAfter("$PKG/.PlaybackService", ""))
        swipeAway()
        assertStopped(1)
        launch()
        find(By.text("Shuffle everything"))
        Thread.sleep(3000)
        assertTrue("The closed queue came back", device.findObject(By.desc(starts("Now playing:"))) == null)
    }

    /** Left is the next song. Right starts the song over, or goes to the previous one in its first 5 seconds. */
    @Test
    fun swipingTheMiniPlayerSideways() {
        connect()
        openAlbum() // not a random mix, which can have very short songs
        tap(By.text("Play"))
        assertPlaying("before swiping")
        val mini = find(By.desc(starts("Now playing:"))).visibleBounds
        fun song() = find(By.desc(starts("Now playing:"))).contentDescription
        fun swipe(by: Int) {
            device.swipe(mini.centerX() - by / 2, mini.centerY(), mini.centerX() + by / 2, mini.centerY(), 30)
            Thread.sleep(2000)
            assertEquals("Hangs", mini.left, find(By.desc(starts("Now playing:"))).visibleBounds.left)
        }
        fun pause() {
            tap(By.desc("Pause"))
            find(By.desc("Play"))
        }
        val far = mini.width() * 7 / 10
        val first = song()

        swipe(-mini.width() / 5)
        assertEquals("A small tug must not skip", first, song())
        swipe(-far)
        val second = song()
        assertTrue("Left must play the next song", second != first)
        shot("65-next")

        // Paused, so that a slow emulator can't run past the 5 seconds.
        assertPlaying("the next song")
        val end = System.currentTimeMillis() + 60_000
        while (playback().second < 8000 && System.currentTimeMillis() < end) Thread.sleep(1000)
        pause()
        swipe(far)
        assertEquals("Right must stay on a song that played for a while", second, song())
        assertTrue("Right must start the song over, not leave it at ${playback().second} ms", playback().second < 1000)
        swipe(far)
        assertEquals("Right must go back at the start of a song", first, song())
        swipe(far)
        assertEquals("There is nothing before the first song", first, song())
        shot("66-first")
    }

    /** Title of the current song, as the system sees it. */
    private fun playingTitle(): String {
        val mine = device.executeShellCommand("dumpsys media_session").substringAfter("package=$PKG", "")
        return Regex("description=(.*)").find(mine)?.groupValues?.get(1).orEmpty()
    }

    private fun waitFor(what: String, seconds: Int = 60, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000L
        while (!condition()) {
            if (System.currentTimeMillis() > end) {
                shot("missing")
                throw AssertionError("Didn't happen: $what")
            }
            Thread.sleep(500)
        }
    }

    /** Works like the mini player: left is the next song, right starts over or goes back. */
    @Test
    fun swipingTheCover() {
        connect()
        openAlbum()
        tap(By.text("Play"))
        assertPlaying("before swiping")
        tap(By.desc(starts("Now playing:")))
        find(By.desc("Song position"))
        Thread.sleep(2000)
        val y = device.displayHeight * 35 / 100
        val far = device.displayWidth * 6 / 10
        fun swipe(by: Int) {
            device.swipe(device.displayWidth / 2 - by / 2, y, device.displayWidth / 2 + by / 2, y, 30)
            Thread.sleep(2500)
        }
        fun pause() {
            tap(By.desc("Pause"))
            find(By.desc("Play"))
        }
        val first = playingTitle()
        swipe(-device.displayWidth / 8)
        assertEquals("A small tug must not skip", first, playingTitle())
        swipe(-far)
        val second = playingTitle()
        assertTrue("Left must play the next song", second != first)
        shot("70-next-cover")

        assertPlaying("the next song")
        waitFor("8 seconds of music") { playback().second >= 8000 }
        pause()
        swipe(far)
        assertEquals("Right must stay on a song that played for a while", second, playingTitle())
        assertTrue("Right must start the song over, not leave it at ${playback().second} ms", playback().second < 1000)
        shot("71-started-over")
        swipe(far)
        assertEquals("Right must go back at the start of a song", first, playingTitle())
        swipe(far)
        assertEquals("There is nothing before the first song", first, playingTitle())
        shot("72-first-cover")

        // Dragging down still closes the player, also when starting on the cover.
        device.swipe(device.displayWidth / 2, y, device.displayWidth / 2, device.displayHeight * 9 / 10, 40)
        assertTrue("Player stays open", device.wait(Until.gone(By.desc("Close player")), 10_000))
    }

    private fun swipeMiniPlayerAway() {
        val mini = find(By.desc(starts("Now playing:"))).visibleBounds
        device.swipe(mini.centerX(), mini.centerY(), mini.centerX(), device.displayHeight - 5, 40)
        assertTrue("Mini player still there", device.wait(Until.gone(By.desc(starts("Now playing:"))), 15_000))
    }

    @Test
    fun undoAfterClosingThePlayer() {
        connect()
        openAlbum()
        tap(By.text("Play"))
        assertPlaying("before closing")
        tap(By.desc("Next song"))
        assertPlaying("the second song")
        waitFor("5 seconds of music") { playback().second >= 5000 }
        val song = find(By.desc(starts("Now playing:"))).contentDescription
        val position = playback().second
        swipeMiniPlayerAway()
        find(By.text("Player closed"), 5)
        device.takeScreenshot(File(shots, "75-undo.png").also { shots.mkdirs() })
        tap(By.text("Undo"))
        find(By.desc(song))
        assertPlaying("after undoing")
        assertTrue("It continues at ${playback().second} ms, not after $position ms", playback().second >= position)
        shot("76-undone")

        // Without an answer, the message leaves and the queue stays empty.
        swipeMiniPlayerAway()
        find(By.text("Player closed"), 5)
        assertTrue("The message stays", device.wait(Until.gone(By.text("Player closed")), 40_000))

        tapTab("Home")
        tap(By.desc("Settings"))
        scrollTo("Undo after closing the player").click()
        find(By.checked(false).hasDescendant(By.text("Undo after closing the player")))
        shot("77-undo-off")
        tap(By.desc("Back"))
        tap(By.text("Shuffle everything"))
        assertPlaying("before closing without undo")
        swipeMiniPlayerAway()
        assertTrue("The message must stay away", device.wait(Until.findObject(By.text("Player closed")), 4000) == null)
    }

    @Test
    fun endlessPlay() {
        connect()
        openAlbum()
        tap(By.text("Play"))
        assertPlaying("the album")
        val album = mutableSetOf(playingTitle())
        tap(By.desc(starts("Now playing:")))
        tap(By.desc("Next song"))
        assertPlaying("the second song")
        album += playingTitle()
        tap(By.desc("Queue"))
        find(By.text("More Electronic when the queue ends"))
        val offered = find(By.desc(starts("Remove "))).contentDescription
        shot("80-endless")
        tap(By.desc(offered))
        assertTrue("The removed song is still there", device.wait(Until.gone(By.desc(offered)), 10_000))

        tap(By.text("Endless play"))
        find(By.text("The music stops after the last song"))
        assertTrue("Songs are still lined up", device.wait(Until.gone(By.desc(starts("Remove "))), 10_000))
        shot("81-endless-off")
        tap(By.text("Endless play"))
        find(By.desc(starts("Remove ")))

        // The end of the queue isn't the end of the music.
        repeat(2) {
            tap(By.desc("Next song"))
            assertPlaying("album song ${it + 3}")
            album += playingTitle()
        }
        assertEquals("$album", 4, album.size)
        seekTo(0.97f)
        waitFor("a song after the album", 120) { playingTitle().let { it.isNotEmpty() && it !in album } }
        assertPlaying("after the end of the queue")
        shot("82-after-the-end")
    }

    @Test
    fun partlyDownloaded() {
        connect()
        openAlbum()
        tap(By.desc("Add album to playlist"))
        tap(By.text("New playlist"))
        find(By.clazz("android.widget.EditText")).text = "Road trip"
        tap(By.text("Create"))
        val menu = device.findObjects(By.desc(starts("More options for"))).ifEmpty { listOf(find(By.desc(starts("More options for")))) }.first()
        val title = menu.contentDescription.removePrefix("More options for ")
        menu.click()
        tap(By.text("Download"))

        tapTab("Library")
        tap(By.text("Downloads"))
        find(By.text(Pattern.compile("1 song • .*")), 120)
        find(By.text(title))
        shot("85-songs")
        tap(By.text("Albums"))
        find(By.text("1 of 4 songs"))
        shot("86-albums")
        tap(By.text("1 of 4 songs"))
        find(By.text("1 of 4 songs downloaded"))
        find(By.text("3 more songs in this album"))
        shot("87-album")
        tap(By.desc("Back"))
        tap(By.text("Playlists"))
        shot("88-playlists")
        tap(By.text("Road trip"))
        find(By.text("3 more songs in this playlist"))
        shot("89-playlist")
        tap(By.text("Download"))
        find(By.text(starts("4 songs downloaded • ")), 240)
        assertTrue("Something is still missing", device.findObject(By.text(starts("3 more"))) == null)
        tap(By.desc("Back"))
        tap(By.text("Albums"))
        find(By.desc("Complete"))
        shot("90-complete")

        // Without a connection, endless play goes on with the downloads.
        device.executeShellCommand("cmd connectivity airplane-mode enable")
        try {
            Thread.sleep(5000)
            tap(By.text("4 songs"))
            find(By.text("4 songs downloaded"))
            tap(By.text("Play"))
            assertPlaying("a downloaded album without a connection")
            tap(By.desc(starts("Now playing:")))
            repeat(3) { tap(By.desc("Next song")); Thread.sleep(1500) }
            val last = playingTitle()
            tap(By.desc("Queue"))
            find(By.desc(starts("Remove ")))
            shot("91-endless-offline")
            tap(By.desc("Next song"))
            waitFor("another download") { playingTitle() != last }
            assertPlaying("another download without a connection")
        } finally {
            device.executeShellCommand("cmd connectivity airplane-mode disable")
        }
    }

    /** CI serves a newer version of the app for this one, see smoke.sh. Android's own screens ask before installing it. */
    @Test
    fun updating() {
        fun version() = Regex("versionName=(\\S+)").find(device.executeShellCommand("dumpsys package $PKG"))?.groupValues?.get(1)
        val old = version()
        connect()
        find(By.text("Subdroid 99.0.0"))
        shot("95-update-card")
        tap(By.desc("Not now"))
        assertTrue("The card stays", device.wait(Until.gone(By.text("Subdroid 99.0.0")), 10_000))

        tap(By.desc("Settings"))
        scrollTo("Look for updates")
        find(By.text("Subdroid $old"))
        find(By.text("99.0.0 is ready"))
        shot("96-update-settings")
        tap(By.text("See what's new"))
        find(By.text("A test release"))
        shot("97-whats-new")
        tap(By.text("Update"))

        val installer = Pattern.compile(".*packageinstaller")
        val end = System.currentTimeMillis() + 240_000
        var step = 0
        while (version() == old) {
            if (System.currentTimeMillis() > end) {
                shot("missing")
                throw AssertionError("Still version $old")
            }
            readAgain()
            val source = device.findObject(By.text("Allow from this source"))
            val button = device.findObject(By.pkg(installer).text("Settings")) ?: device.findObject(By.pkg(installer).text("Update"))
            try {
                if (source != null) {
                    shot("98-step-${step++}")
                    // The page takes a while to react and to leave, and a second tap would take the permission back.
                    if (device.findObject(By.checked(true)) != null) device.pressBack() else source.click()
                    Thread.sleep(4000)
                } else if (button != null) {
                    shot("98-step-${step++}")
                    button.click()
                }
            } catch (_: androidx.test.uiautomator.StaleObjectException) {
            }
            Thread.sleep(2000)
        }
        assertEquals("99.0.0", version())
        shot("99-installed")

        // Still signed in, and nothing left to update.
        launch()
        find(By.text("Shuffle everything"))
        tap(By.desc("Settings"))
        scrollTo("Look for updates")
        find(By.text("Subdroid 99.0.0"))
        find(By.text("Up to date"))
        shot("99-new-version")
    }

    @Test
    fun downloadsAndVolume() {
        connect()
        openAlbum()
        find(By.desc("Download album"))

        // Started without a connection, the download waits and then continues by itself.
        device.executeShellCommand("cmd connectivity airplane-mode enable")
        try {
            Thread.sleep(5000)
            tap(By.desc("Download album"))
            find(By.desc(starts("Downloading album")))
            shot("40-album-downloading")
            tap(By.desc(starts("Downloading album")))
            find(By.text("Waiting for a connection"))
            shot("41-waiting")
        } finally {
            device.executeShellCommand("cmd connectivity airplane-mode disable")
        }
        find(By.text(Pattern.compile("4 songs • .*")), 240)
        shot("42-downloads")

        // Without any connection, even after a restart.
        device.executeShellCommand("cmd connectivity airplane-mode enable")
        try {
            Thread.sleep(5000)
            device.executeShellCommand("am force-stop $PKG")
            launch()
            tapTab("Library")
            shot("43-library-offline")
            tap(By.text("Downloads"))
            tap(By.text("Play"))
            assertPlaying("a download without a connection")
            val (_, before) = playback()
            Thread.sleep(5000)
            assertTrue("A download stands still", playback().second > before)
            tap(By.desc(starts("Now playing:")))
            shot("44-player-offline")
            tap(By.desc("Next song"))
            assertPlaying("the next download without a connection")

            // The app's own volume.
            val loud = mixedVolume("volume-normal")
            tap(By.desc("More options"))
            val slider = find(By.desc("Volume in Subdroid")).visibleBounds
            find(By.text("50%"))
            shot("45-volume-normal")
            assertTrue("Amplified at normal volume", !boosted("volume-normal"))
            device.click(slider.left + slider.width() * 3 / 4, slider.centerY())
            find(By.text(Pattern.compile("7[0-9]%")))
            shot("46-volume-loud")
            assertEquals("The player itself stays at full volume", loud, mixedVolume("volume-loud"), 0.1f)
            assertTrue("Not amplified above normal volume", boosted("volume-loud"))
            device.click(slider.left + slider.width() / 4, slider.centerY())
            val percent = find(By.text(Pattern.compile("2[0-9]%"))).text
            shot("47-volume-quiet")
            val quiet = mixedVolume("volume-quiet")
            assertEquals("A quarter of the slider is 12 dB quieter", loud - 12f, quiet, 2f)
            assertTrue("Still amplified below normal volume", !boosted("volume-quiet"))
            find(By.text(percent))
            device.executeShellCommand("am force-stop $PKG")
            launch()
            tap(By.desc("Play"))
            assertPlaying("after a restart")
            assertEquals("The volume is applied after a restart", quiet, mixedVolume("volume-restarted"), 0.5f)
            tap(By.desc(starts("Now playing:")))
            tap(By.desc("More options"))
            find(By.text(percent))
            device.pressBack()
            tap(By.desc("Close player"))

            tap(By.desc("Settings"))
            val even = scrollTo("Even volume between songs")
            even.click()
            find(By.checked(true).hasDescendant(By.text("Even volume between songs")))
            shot("48-settings")
            assertTrue("Even volume changes nothing", mixedVolume("volume-even") != quiet)
            tap(By.desc("Back"))
        } finally {
            device.executeShellCommand("cmd connectivity airplane-mode disable")
        }

        tapTab("Library")
        tap(By.text("Downloads"))
        tap(By.desc("Remove all downloads"))
        tap(By.text("Remove"))
        find(By.text(starts("Tap the download button")))
    }

    /** A finger rarely lifts cleanly: it moves by [twitch] pixels in the same instant. [UiDevice.swipe] can't do that. */
    private fun dragAndTwitch(x: Int, from: Int, to: Int, twitch: Int) {
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, y: Int, wait: Boolean) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x.toFloat(), y.toFloat(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            InstrumentationRegistry.getInstrumentation().uiAutomation.injectInputEvent(event, wait)
        }
        send(MotionEvent.ACTION_DOWN, from, true)
        for (step in 1..20) {
            send(MotionEvent.ACTION_MOVE, from + (to - from) * step / 20, true)
            Thread.sleep(16)
        }
        Thread.sleep(200)
        send(MotionEvent.ACTION_MOVE, to + twitch, false)
        send(MotionEvent.ACTION_UP, to + twitch, false)
    }

    /** Letting go of the player partway must never leave it hanging there. */
    @Test
    fun draggingThePlayer() {
        connect()
        tap(By.text("Shuffle everything"))
        assertPlaying("before dragging")
        tap(By.desc(starts("Now playing:")))
        Thread.sleep(3000)
        val top = find(By.desc("Close player")).visibleBounds.top
        val x = device.displayWidth / 2
        val from = device.displayHeight / 4
        for (round in 1..12) {
            dragAndTwitch(x, from, from + device.displayHeight * (6 + round) / 100, twitch = round % 4 - 5)
            Thread.sleep(2500)
            if (round == 1) shot("50-after-dragging")
            assertEquals("Pixels the player hangs down after drag $round", 0, find(By.desc("Close player")).visibleBounds.top - top)
        }
        device.swipe(x, from, x, device.displayHeight * 3 / 4, 60)
        assertTrue("Player stays open", device.wait(Until.gone(By.desc("Close player")), 10_000))
    }

    /** Removes the app from recents, like swiping it away. */
    private fun swipeAway() {
        device.pressHome()
        val task = device.executeShellCommand("am stack list").lines().first { "$PKG/" in it }
        device.executeShellCommand("am stack remove " + Regex("taskId=(\\d+)").find(task)!!.groupValues[1])
        Thread.sleep(5000)
        assertTrue("Task still open", "$PKG/.MainActivity" !in device.executeShellCommand("am stack list"))
    }

    private fun service() = device.executeShellCommand("dumpsys activity services $PKG/.PlaybackService")

    /** By name, because that report also starts with the last frozen service of any other app. */
    private fun String.listsOurService() = Regex("ServiceRecord\\{\\S+ u0 \\Q$PKG/.PlaybackService\\E").containsMatchIn(this)

    @Test
    fun closingTheApp() {
        connect()
        tap(By.text("Shuffle everything"))
        assertPlaying("before closing")
        swipeAway()
        assertEquals("Music must go on by default", 3, playback().first)
        assertTrue("Service must keep running by default: ${service()}", service().listsOurService())

        launch()
        tap(By.desc("Settings"))
        val switch = scrollTo("Stop music when the app is closed")
        shot("30-close-setting")
        switch.click()
        find(By.checked(true).hasDescendant(By.text("Stop music when the app is closed")))
        shot("31-close-setting-on")
        val song = find(By.desc(starts("Now playing:"))).contentDescription
        device.pressHome()
        Thread.sleep(3000)
        assertEquals("Leaving with the home button must not stop the music", 3, playback().first)
        swipeAway()
        assertStopped(1)
        launch()
        find(By.desc(song)) // same song, waiting to be resumed

        // Shutting down races with the screen going away, so once is not enough.
        for (round in 2..6) {
            tap(By.desc("Play"))
            assertPlaying("round $round")
            val playing = find(By.desc(starts("Now playing:"))).contentDescription
            swipeAway()
            assertStopped(round)
            launch()
            find(By.desc(playing))
        }
        find(By.desc("Play"))
    }

    private fun assertStopped(round: Int) {
        val end = System.currentTimeMillis() + 20_000 // a slow emulator needs a while to close the activity
        while ((playback().first == 3 || service().listsOurService()) && System.currentTimeMillis() < end) Thread.sleep(1000)
        val state = playback().first
        val service = service()
        File(shots, "after-closing-$round.txt").writeText("playback state $state\n$service")
        assertTrue("Round $round: still playing after closing", state != 3)
        assertTrue("Round $round: service still there after closing: $service", !service.listsOurService())
    }

    @Test
    fun wrongPasswordAndLargeScreen() {
        connect(password = "wrong")
        find(By.text("Wrong username or password"))
        try {
            device.executeShellCommand("cmd uimode night yes")
            device.executeShellCommand("wm size 1600x1000")
            device.executeShellCommand("wm density 200")
            device.executeShellCommand("pm clear $PKG")
            launch()
            connect()
            tap(By.text("Shuffle everything"))
            assertPlaying("large screen")
            Thread.sleep(3000)
            shot("11-tablet-dark")
        } finally {
            device.executeShellCommand("wm size reset")
            device.executeShellCommand("wm density reset")
            device.executeShellCommand("cmd uimode night no")
        }
    }
}
