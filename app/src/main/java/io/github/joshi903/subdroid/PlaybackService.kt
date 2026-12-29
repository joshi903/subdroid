package io.github.joshi903.subdroid

import android.app.PendingIntent
import android.content.Intent
import android.media.audiofx.LoudnessEnhancer
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.IOException
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

private const val SONG = "song"
private val LIKE = SessionCommand("like", Bundle.EMPTY)

fun Song.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(id)
    .setUri(internalUri("song", id))
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title).setArtist(artist).setAlbumTitle(album)
            .setDurationMs(duration * 1000L)
            .setArtworkUri(coverArt?.let { internalUri("cover", it) })
            .setExtras(Bundle().apply { putString(SONG, json.encodeToString(this@toMediaItem)) })
            .build(),
    ).build()

fun MediaItem.toSong(): Song? = mediaMetadata.extras?.getString(SONG)?.let { json.decodeFromString(it) }

fun endlessFrom(player: Player) =
    endlessFrom(player.mediaItemCount, player.currentMediaItemIndex) { player.getMediaItemAt(it).toSong()?.suggested == true }

/** Later than this into a song, going back starts it over instead of playing the one before. */
const val SONG_START_MS = 5000L

/** Endless play looks for more once only this many songs are left. */
private const val FEW_LEFT = 2
private const val ENDLESS = 10

class PlaybackService : MediaSessionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var session: MediaSession
    private lateinit var player: ExoPlayer

    override fun onCreate() {
        super.onCreate()
        val connectivity = getSystemService(ConnectivityManager::class.java)
        // ExoPlayer makes one source per song, so quality stays fixed for a whole song even when the network changes.
        val audio = DataSource.Factory {
            val quality = (if (connectivity.isActiveNetworkMetered) app.prefs.mobileQuality else app.prefs.wifiQuality).value
            CacheDataSource.Factory()
                .setCache(app.audioCache)
                .setCacheKeyFactory { "${it.uri.lastPathSegment}@$quality" }
                .setUpstreamDataSourceFactory(serverSource(this, quality))
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
        }
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(SongSourceFactory(audio))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setMaxSeekToPreviousPositionMs(SONG_START_MS)
            .build()
        val (songs, index, position) = app.store.loadQueue()
        if (songs.isNotEmpty()) player.setMediaItems(songs.map { it.toMediaItem() }, index, position)
        player.addListener(listener)
        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) openBooster(player.audioSessionId)

        session = MediaSession.Builder(this, ignoringLateStop(player))
            .setCallback(callback)
            .setBitmapLoader(
                CacheBitmapLoader(DataSourceBitmapLoader.Builder(this).setDataSourceFactory(serverSource(this, Quality.Original)).build()),
            )
            .setSessionActivity(
                PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
            .build()
        scope.launch { app.store.liked.collect { updateLikeButton() } }
        scope.launch { trackListening() }
        scope.launch { app.prefs.volume.collect { applyVolume() } }
        scope.launch { app.prefs.evenVolume.collect { measure() } }
        scope.launch { app.prefs.endless.collect { keepGoing() } }
    }

    /** When the queue was last filled after being empty. */
    private var refilledAt = Long.MIN_VALUE / 2

    /**
     * Closing the player makes Android remove its controls for it, and then it stops the session once more. That may come
     * so late that new music is playing, above all after an undo.
     */
    private fun ignoringLateStop(player: Player) = object : ForwardingPlayer(player) {
        override fun stop() {
            val late = isPlaying && SystemClock.elapsedRealtime() - refilledAt < 60_000 &&
                session.controllerForCurrentRequest?.packageName == "com.android.systemui"
            if (!late) super.stop()
        }
    }

    private val listener = object : Player.Listener {
        private var empty = true
        private var skipped = 0

        override fun onAudioSessionIdChanged(audioSessionId: Int) = openBooster(audioSessionId)

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (timeline.isEmpty) stopSelf() // nothing left to keep running for once the app is off the screen
            if (empty && !timeline.isEmpty) refilledAt = SystemClock.elapsedRealtime()
            empty = timeline.isEmpty
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                app.store.saveQueue(List(player.mediaItemCount) { player.getMediaItemAt(it) }.mapNotNull { it.toSong() })
                keepGoing()
            }
        }

        override fun onRepeatModeChanged(repeatMode: Int) = keepGoing()

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            heardSeconds = 0
            savePosition()
            updateLikeButton()
            measure()
            keepGoing()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) skipped = 0
            savePosition()
            if (isPlaying) keepGoing()
        }

        override fun onPlayerError(error: PlaybackException) {
            val broken = error.errorCode != PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED &&
                error.errorCode != PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
            // Without a connection, go on with the next song that's on the phone.
            if (!broken && app.offline) playNextDownload()
            // Skip a song the server can't deliver, but stop if several in a row fail.
            if (broken && player.hasNextMediaItem() && skipped++ < 3) {
                player.seekToNextMediaItem()
                player.prepare()
            }
        }
    }

    private fun playNextDownload() {
        val saved = app.downloads.songs.value
        val upcoming = player.currentMediaItemIndex + 1 until player.mediaItemCount
        val next = upcoming.find { saved[player.getMediaItemAt(it).mediaId]?.done == true }
        if (next != null) {
            player.seekTo(next, 0)
            player.prepare()
        } else if (endlessFrom(player) == upcoming.first) {
            // Endless play has only lined up songs from the server. Let it look among the downloads instead.
            if (upcoming.isEmpty()) keepGoing() else player.removeMediaItems(upcoming.first, player.mediaItemCount)
        }
    }

    private var picking: Job? = null
    private var pickingFor: String? = null

    /** Endless play: shortly before the queue ends, lines up more songs like the last one the user chose. */
    private fun keepGoing() {
        if (!app.prefs.endless.value || player.repeatMode != Player.REPEAT_MODE_OFF) {
            picking?.cancel()
            val from = endlessFrom(player)
            if (from < player.mediaItemCount) player.removeMediaItems(from, player.mediaItemCount)
            return
        }
        val left = player.mediaItemCount - 1 - player.currentMediaItemIndex
        // A queue that already ended stays that way until the user presses play.
        if (player.mediaItemCount == 0 || left > FEW_LEFT || player.playbackState == Player.STATE_ENDED) return
        val seed = lastChosen() ?: return
        if (picking?.isActive == true && pickingFor == seed.id) return
        picking?.cancel()
        pickingFor = seed.id
        picking = scope.launch {
            val queued = List(player.mediaItemCount) { player.getMediaItemAt(it).mediaId }.toSet()
            val songs = similar(seed, queued)
            if (songs.isEmpty() || lastChosen()?.id != seed.id) return@launch
            player.addMediaItems(songs.map { it.copy(suggested = true).toMediaItem() })
            if (player.playbackState == Player.STATE_ENDED) player.seekToNextMediaItem() // the last song was over sooner
            else if (player.playerError != null && app.offline) playNextDownload()
        }
    }

    private fun lastChosen(): Song? {
        val songs = (player.mediaItemCount - 1 downTo 0).asSequence().mapNotNull { player.getMediaItemAt(it).toSong() }
        return songs.find { !it.suggested } ?: songs.firstOrNull()
    }

    /** From the same genre on the server, or from the downloads when it can't be reached. */
    private suspend fun similar(song: Song, queued: Set<String>): List<Song> {
        val api = app.api
        if (api != null && !app.offline) try {
            val genre = song.genre ?: api.song(song.id).genre
            val fresh = api.randomSongs(ENDLESS * 2, genre).filter { it.id !in queued }
                .ifEmpty { api.randomSongs(ENDLESS).filter { it.id !in queued } } // a tiny genre is soon used up
            if (fresh.isNotEmpty()) return fresh.take(ENDLESS)
        } catch (_: IOException) {
        } catch (_: SerializationException) {
        }
        // With few downloads, songs come again, but never right after themselves.
        if (player.mediaItemCount == 0) return emptyList() // closed while waiting for the server
        val last = player.getMediaItemAt(player.mediaItemCount - 1).mediaId
        val saved = app.downloads.songs.value.values.filter { it.done && it.song.id != last }.map { it.song }
        return saved.filter { it.id !in queued }.ifEmpty { saved }.shuffled()
            .sortedByDescending { it.genre != null && it.genre == song.genre }.take(ENDLESS)
    }

    private var heardSeconds = 0

    private suspend fun trackListening() {
        while (true) {
            delay(1000)
            if (!player.isPlaying) continue
            heardSeconds++
            val song = player.currentMediaItem?.toSong() ?: continue
            if (heardSeconds == playCountsAfter(song.duration)) app.store.addToHistory(song)
            if (heardSeconds % 10 == 0) savePosition()
        }
    }

    /** Loudness of songs that were stored on the phone before the app kept it. */
    private val gains = HashMap<String, ReplayGain>()

    /** Android's own amplifier. It also keeps loud passages from distorting. */
    private var booster: LoudnessEnhancer? = null

    private fun openBooster(audioSession: Int) {
        booster?.release()
        booster = try {
            LoudnessEnhancer(audioSession)
        } catch (_: RuntimeException) {
            null // some phones don't have it
        }
        applyVolume()
    }

    private fun gainOf(song: Song?) = song?.replayGain ?: gains[song?.id]

    private fun applyVolume() {
        val gain = if (app.prefs.evenVolume.value) gainOf(player.currentMediaItem?.toSong()) ?: ReplayGain() else null
        val factor = loudness(app.prefs.volume.value, gain)
        player.volume = factor.coerceAtMost(1f)
        // The player itself can only turn songs down.
        booster?.setTargetGain((2000 * log10(factor.coerceAtLeast(1f))).roundToInt()) // hundredths of a decibel
        booster?.enabled = factor > 1f
    }

    /** Sets the volume for a new song, asking the server for its loudness if that isn't known yet. */
    private fun measure() {
        applyVolume()
        val song = player.currentMediaItem?.toSong() ?: return
        if (!app.prefs.evenVolume.value || gainOf(song) != null) return
        scope.launch {
            val fresh = try {
                app.api?.song(song.id)
            } catch (_: Exception) {
                null
            } ?: return@launch
            gains[song.id] = fresh.replayGain ?: ReplayGain()
            app.store.refresh(fresh)
            applyVolume()
        }
    }

    private fun savePosition() = app.store.saveQueuePosition(player.currentMediaItemIndex, player.currentPosition)

    private fun updateLikeButton() {
        val liked = app.store.liked.value.any { it.id == player.currentMediaItem?.mediaId }
        session.setMediaButtonPreferences(
            listOf(
                CommandButton.Builder(if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
                    .setDisplayName(if (liked) "Unlike" else "Like")
                    .setSessionCommand(LIKE)
                    .build(),
            ),
        )
    }

    private val callback = object : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo) =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(LIKE).build(),
                ).build()

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            val song = player.currentMediaItem?.toSong()
            if (customCommand == LIKE && song != null) {
                app.store.setLiked(song, app.store.liked.value.none { it.id == song.id })
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        /** URIs don't cross the session boundary, so rebuild them from the id. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> =
            Futures.immediateFuture(mediaItems.map { it.buildUpon().setUri(internalUri("song", it.mediaId)).build() })

        /** Lets a headset button or the system player resume after a reboot. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val (songs, index, position) = app.store.loadQueue()
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(songs.map { it.toMediaItem() }, index, position),
            )
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    private var closing = false

    /** The app was swiped away from the recent apps. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        closing = app.prefs.stopOnClose.value
        if (closing) pauseAllPlayersAndStopSelf() else super.onTaskRemoved(rootIntent)
    }

    /** When a song begins just as the app closes, its notification is still on the way and starts the service again. */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val result = super.onStartCommand(intent, flags, startId)
        if (player.playWhenReady) closing = false else if (closing) stopSelf()
        return result
    }

    override fun onDestroy() {
        savePosition()
        player.removeListener(listener) // a slow release reports an error, which would skip to the next song
        scope.cancel()
        session.release()
        player.release()
        booster?.release()
        super.onDestroy()
    }
}
