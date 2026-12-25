package io.github.joshi903.subdroid.smoke

import android.graphics.Rect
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

    private fun find(what: BySelector, seconds: Int = 40): UiObject2 {
        val end = System.currentTimeMillis() + seconds * 1000L
        while (System.currentTimeMillis() < end) {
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

    private fun starts(text: String) = Pattern.compile(Pattern.quote(text) + ".*", Pattern.DOTALL)

    /** Our media session's (state, position), as the system sees it. */
    private fun playback(): Pair<Int, Long> {
        val mine = device.executeShellCommand("dumpsys media_session").substringAfter("package=$PKG", "")
        val state = Regex("state=PlaybackState \\{state=(?:\\w+\\()?(\\d+)\\)?, position=(\\d+)").find(mine) ?: return 0 to 0
        return state.groupValues[1].toInt() to state.groupValues[2].toLong()
    }

    private fun assertPlaying(context: String) {
        Thread.sleep(1500) // the last tap may not have reached the player yet
        val end = System.currentTimeMillis() + 45_000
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

    /** Seconds shown at the left of the seek bar, e.g. "1:23". */
    private fun shownSeconds(): Int {
        val clocks = device.findObjects(By.text(Pattern.compile("(\\d+:)?\\d+:\\d\\d")))
        return clocks.minBy { it.visibleBounds.left }.text.split(":").fold(0) { total, part -> total * 60 + part.toInt() }
    }

    @Test
    fun listenToSquidify() {
        find(By.text("Connect"))
        shot("01-connect")
        tap(By.text("Connect"))

        find(By.text("Shuffle everything"))
        find(By.text("New on the server"))
        Thread.sleep(3000)
        shot("02-home")

        // Original quality from the shared server.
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
        tap(By.text("Search"))
        shot("05-browse")
        find(By.clazz("android.widget.EditText")).text = "zelda"
        find(By.desc(starts("More options for")))
        shot("06-search")
        tap(By.text("Albums"))
        assertTrue("Song results stay", device.wait(Until.gone(By.desc(starts("More options for"))), 10_000))
        tap(By.text(Pattern.compile(".*Zelda.*")))
        find(By.text("Play"))
        shot("07-album")
        tap(By.desc("Add album to playlist"))
        tap(By.text("New playlist"))
        find(By.clazz("android.widget.EditText")).text = "Hyrule"
        tap(By.text("Create"))
        tap(By.desc("Save album to library"))
        tap(By.text("Play"))
        assertPlaying("album")
        device.pressBack()

        Thread.sleep(32_000) // long enough to count as a listen
        tap(By.text("Library"))
        find(By.text("1 song"))
        find(By.text("Hyrule"))
        find(By.text("Recent and most played"))
        shot("09-library")
        tap(By.text("Hyrule"))
        find(By.desc("Rename playlist"))
        shot("10-playlist")

        // Everything survives a restart, and the queue is ready to resume.
        device.executeShellCommand("am force-stop $PKG")
        launch()
        find(By.desc(starts("Now playing:")))
        tap(By.desc("Play"))
        assertPlaying("resumed after a restart")
        tap(By.text("Library"))
        find(By.text("Hyrule"))
    }

    /** Lower quality is transcoded while it streams, so it arrives without a length. */
    @Test
    fun transcodedQuality() {
        device.executeShellCommand("cmd uimode night yes")
        tap(By.text("Connect"))
        find(By.text("New on the server"))
        shot("20-home-dark")
        tap(By.desc("Settings"))
        find(By.text("On Wi-Fi"))
        shot("21-settings-dark")
        device.findObjects(By.text("192")).minBy { it.visibleBounds.top }.click()
        tap(By.desc("Back"))
        tap(By.text("Shuffle everything"))
        assertPlaying("transcoded")
        tap(By.desc(starts("Now playing:")))
        seekTo(0.7f)
        Thread.sleep(3000)
        assertPlaying("after seeking in a live transcode")
        val total = device.findObjects(By.text(Pattern.compile("(\\d+:)?\\d+:\\d\\d"))).maxBy { it.visibleBounds.left }
            .text.split(":").fold(0) { t, p -> t * 60 + p.toInt() }
        val (_, position) = playback()
        assertTrue("Seek landed at $position ms of $total s", position > total * 500L)
        shot("22-player-dark")
        device.openNotification()
        shot("23-system-controls")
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
        tap(By.text("Connect"))
        tap(By.text("Shuffle everything"))
        assertPlaying("before closing")
        swipeAway()
        assertEquals("Music must go on by default", 3, playback().first)
        assertTrue("Service must keep running by default: ${service()}", service().listsOurService())

        launch()
        tap(By.desc("Settings"))
        val switch = find(By.text("Stop music when the app is closed"))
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
            swipeAway()
            assertStopped(round)
            launch()
        }
        find(By.desc("Play"))
    }

    private fun assertStopped(round: Int) {
        val state = playback().first
        val service = service()
        File(shots, "after-closing-$round.txt").writeText("playback state $state\n$service")
        assertTrue("Round $round: still playing after closing", state != 3)
        assertTrue("Round $round: service still there after closing: $service", !service.listsOurService())
    }

    @Test
    fun wrongPasswordAndLargeScreen() {
        find(By.text("Connect"))
        val fields = device.wait(Until.findObjects(By.clazz("android.widget.EditText")), 20_000)
        fields[2].text = "wrong"
        tap(By.text("Connect"))
        find(By.text("Wrong username or password"))
        try {
            device.executeShellCommand("cmd uimode night yes")
            device.executeShellCommand("wm size 1600x1000")
            device.executeShellCommand("wm density 200")
            device.executeShellCommand("pm clear $PKG")
            launch()
            tap(By.text("Connect"))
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
