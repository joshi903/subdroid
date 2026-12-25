package io.github.joshi903.subdroid

import android.app.PendingIntent
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SONG = "song"
private val LIKE = SessionCommand("like", Bundle.EMPTY)

/** Internal addresses, so login tokens never end up in media metadata that other apps can read. */
private fun internalUri(kind: String, id: String): Uri =
    Uri.Builder().scheme("subdroid").authority(kind).appendPath(id).build()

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
        val http = OkHttpDataSource.Factory(app.http)
            // Errors come back as HTTP 200 with JSON. Refuse them, or they'd be cached as audio.
            .setContentTypePredicate { it == null || "json" !in it }
        val resolving = { quality: Quality ->
            ResolvingDataSource.Factory(http) { spec ->
                val api = app.api ?: throw IOException("Signed out")
                val id = spec.uri.lastPathSegment!!
                spec.withUri((if (spec.uri.host == "cover") api.session.cover(id, 600) else api.session.stream(id, quality)).toUri())
            }
        }
        val connectivity = getSystemService(ConnectivityManager::class.java)
        // ExoPlayer makes one source per song, so quality stays fixed for a whole song even when the network changes.
        val audio = DataSource.Factory {
            val quality = (if (connectivity.isActiveNetworkMetered) app.prefs.mobileQuality else app.prefs.wifiQuality).value
            CacheDataSource.Factory()
                .setCache(app.audioCache)
                .setCacheKeyFactory { "${it.uri.lastPathSegment}@$quality" }
                .setUpstreamDataSourceFactory(resolving(quality))
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
        }
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                // Live transcodes have no length or seek table, so seek by constant bitrate.
                DefaultMediaSourceFactory(audio, DefaultExtractorsFactory().setConstantBitrateSeekingAlwaysEnabled(true)),
            )
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        val (songs, index, position) = app.store.loadQueue()
        if (songs.isNotEmpty()) player.setMediaItems(songs.map { it.toMediaItem() }, index, position)
        player.addListener(listener)

        session = MediaSession.Builder(this, player)
            .setCallback(callback)
            .setBitmapLoader(
                CacheBitmapLoader(DataSourceBitmapLoader.Builder(this).setDataSourceFactory(resolving(Quality.Original)).build()),
            )
            .setSessionActivity(
                PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
            .build()
        scope.launch { app.store.liked.collect { updateLikeButton() } }
        scope.launch { trackListening() }
    }

    private val listener = object : Player.Listener {
        private var skipped = 0

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                app.store.saveQueue(List(player.mediaItemCount) { player.getMediaItemAt(it) }.mapNotNull { it.toSong() })
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            heardSeconds = 0
            savePosition()
            updateLikeButton()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) skipped = 0
            savePosition()
        }

        override fun onPlayerError(error: PlaybackException) {
            val broken = error.errorCode != PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED &&
                error.errorCode != PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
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

    override fun onDestroy() {
        savePosition()
        scope.cancel()
        session.release()
        player.release()
        super.onDestroy()
    }
}
