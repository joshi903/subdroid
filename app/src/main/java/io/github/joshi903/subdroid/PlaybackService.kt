package io.github.joshi903.subdroid

import android.app.PendingIntent
import android.content.Intent
import android.media.audiofx.LoudnessEnhancer
import android.net.ConnectivityManager
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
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
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
            .setMaxSeekToPreviousPositionMs(5000) // later than that, "previous" starts the song over
            .build()
        val (songs, index, position) = app.store.loadQueue()
        if (songs.isNotEmpty()) player.setMediaItems(songs.map { it.toMediaItem() }, index, position)
        player.addListener(listener)
        if (player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) openBooster(player.audioSessionId)

        session = MediaSession.Builder(this, player)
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
    }

    private val listener = object : Player.Listener {
        private var skipped = 0

        override fun onAudioSessionIdChanged(audioSessionId: Int) = openBooster(audioSessionId)

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (timeline.isEmpty) stopSelf() // nothing left to keep running for once the app is off the screen
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                app.store.saveQueue(List(player.mediaItemCount) { player.getMediaItemAt(it) }.mapNotNull { it.toSong() })
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            heardSeconds = 0
            savePosition()
            updateLikeButton()
            measure()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) skipped = 0
            savePosition()
        }

        override fun onPlayerError(error: PlaybackException) {
            val broken = error.errorCode != PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED &&
                error.errorCode != PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
            // Without a connection, go on with the next song that's on the phone.
            if (!broken && app.offline) {
                val saved = app.downloads.songs.value
                val next = (player.currentMediaItemIndex + 1 until player.mediaItemCount).find { saved[player.getMediaItemAt(it).mediaId]?.done == true }
                if (next != null) {
                    player.seekTo(next, 0)
                    player.prepare()
                }
            }
            // Skip a song the server can't deliver, but stop if several in a row fail.
            if (broken && player.hasNextMediaItem() && skipped++ < 3) {
                player.seekToNextMediaItem()
                player.prepare()
            }
        }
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
