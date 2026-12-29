package io.github.joshi903.subdroid

import android.app.Application
import android.content.ComponentName
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.channels.Channel

/** Compose-friendly view of the playback service. */
class PlayerViewModel(application: Application) : AndroidViewModel(application) {
    private val connecting = MediaController.Builder(
        application,
        SessionToken(application, ComponentName(application, PlaybackService::class.java)),
    ).buildAsync()
    private var controller: MediaController? = null

    var queue by mutableStateOf<List<Song>>(emptyList())
        private set
    var index by mutableIntStateOf(0)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isBuffering by mutableStateOf(false)
        private set
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set
    var hasNext by mutableStateOf(false)
        private set
    val current: Song? get() = queue.getOrNull(index)

    /** Positions in the queue of the songs before and after this one, or -1. */
    var before by mutableIntStateOf(-1)
        private set
    var after by mutableIntStateOf(-1)
        private set

    /** What played until the user closed the player, as long as that can be undone. */
    var closed by mutableStateOf<Closed?>(null)
        private set

    /** One-off messages for the snackbar. */
    val messages = Channel<String>(Channel.CONFLATED)

    init {
        connecting.addListener({
            val c = connecting.get()
            controller = c
            readQueue(c)
            readState(c)
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    if (events.contains(Player.EVENT_TIMELINE_CHANGED)) readQueue(player)
                    readState(player)
                }

                override fun onPlayerError(error: PlaybackException) {
                    messages.trySend(
                        if (app.offline) "You're offline. Downloaded songs still play."
                        else if (error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                        ) "Connection lost. Press play to try again." else "The server couldn't play this song.",
                    )
                }
            })
        }, ContextCompat.getMainExecutor(application))
    }

    private fun readQueue(player: Player) {
        queue = List(player.mediaItemCount) { player.getMediaItemAt(it) }.map { it.toSong() ?: Song(it.mediaId) }
        if (queue.isNotEmpty()) closed = null
    }

    private fun readState(player: Player) {
        index = player.currentMediaItemIndex
        isPlaying = !Util.shouldShowPlayButton(player)
        isBuffering = player.playbackState == Player.STATE_BUFFERING && player.playWhenReady
        repeatMode = player.repeatMode
        hasNext = player.hasNextMediaItem()
        before = player.previousMediaItemIndex
        after = player.nextMediaItemIndex
    }

    val positionMs: Long get() = controller?.currentPosition ?: 0

    fun play(songs: List<Song>, start: Int = 0) = with { c ->
        if (songs.isEmpty()) {
            messages.trySend("Nothing to play here")
            return@with
        }
        c.setMediaItems(songs.map { it.chosen() }, start, 0)
        c.prepare()
        c.play()
    }

    fun playNext(song: Song) = with { c ->
        c.addMediaItem(if (c.mediaItemCount == 0) 0 else c.currentMediaItemIndex + 1, song.chosen())
        messages.trySend("Playing next")
    }

    fun addToQueue(songs: List<Song>) = with { c ->
        c.addMediaItems(endlessFrom(c), songs.map { it.chosen() })
        messages.trySend("Added to queue")
    }

    fun toggle() = with { Util.handlePlayPauseButtonAction(it) }
    fun next() = with {
        it.seekToNext()
        readState(it) // right away, so that a swiped cover and its song change in the same frame
    }

    /** Starts the song over, or goes to the one before it during the first 5 seconds. */
    fun previous() = with { it.seekToPrevious() }
    fun previousSong() = with {
        it.seekToPreviousMediaItem()
        readState(it)
    }
    fun seek(ms: Long) = with { it.seekTo(ms) }
    fun jumpTo(i: Int) = with { c ->
        c.seekTo(i, 0)
        Util.handlePlayButtonAction(c)
    }
    fun move(from: Int, to: Int) = with { it.moveMediaItem(from, to) }
    fun remove(i: Int) = with { it.removeMediaItem(i) }
    fun stop() = with { c ->
        c.stop()
        c.clearMediaItems()
    }

    /** Stops because the user swiped the player away, which can be undone for a few seconds. */
    fun close() = with { c ->
        val last = Closed(queue, c.currentMediaItemIndex, c.currentPosition, c.playWhenReady)
        stop()
        if (app.prefs.undoClose.value) closed = last
    }

    fun undoClose() = with { c ->
        val last = closed ?: return@with
        closed = null
        c.setMediaItems(last.songs.map { it.toMediaItem() }, last.index, last.positionMs)
        c.playWhenReady = last.playing
        c.prepare()
    }

    fun forgetClosed() {
        closed = null
    }

    /** Mixes everything after the current song, so what you see in the queue is what plays. */
    fun shuffleUpcoming() = with { c ->
        val next = c.currentMediaItemIndex + 1
        // Songs from endless play stay behind the user's own.
        val end = endlessFrom(c).takeIf { it > next } ?: c.mediaItemCount
        if (next < end) c.replaceMediaItems(next, end, List(end - next) { c.getMediaItemAt(next + it) }.shuffled())
        messages.trySend("Shuffled what's next")
    }

    fun cycleRepeat() = with {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    private fun Song.chosen() = copy(suggested = false).toMediaItem()

    private fun with(block: (MediaController) -> Unit) {
        controller?.let(block)
    }

    override fun onCleared() = MediaController.releaseFuture(connecting)
}

class Closed(val songs: List<Song>, val index: Int, val positionMs: Long, val playing: Boolean)
