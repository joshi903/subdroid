package io.github.joshi903.subdroid

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.media3.database.DatabaseProvider
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request

/** A song that is on the phone, or on its way. */
class SavedSong(val download: Download) {
    val song: Song = json.decodeFromString(download.request.data.decodeToString())
    val done get() = download.state == Download.STATE_COMPLETED
    val failed get() = download.state == Download.STATE_FAILED
}

/** Songs kept on the phone until the user removes them, unlike the cache of recently played music. */
class Downloads(private val context: Context, private val scope: CoroutineScope, database: DatabaseProvider) {
    // Android's backup skips this folder. A few albums would exceed its limit, and then nothing gets backed up.
    private val files = SimpleCache(File(context.noBackupFilesDir, "songs"), NoOpCacheEvictor(), database)
    private val covers = File(context.noBackupFilesDir, "covers")
    val manager =
        DownloadManager(context, database, files, serverSource(context, Quality.Original), Executors.newFixedThreadPool(2))

    val songs = MutableStateFlow<Map<String, SavedSong>>(emptyMap())
    val size get() = files.cacheSpace

    /** Reads finished downloads only. */
    val source: CacheDataSource.Factory = CacheDataSource.Factory().setCache(files)
        .setCacheKeyFactory { it.uri.lastPathSegment!! }
        .setCacheWriteDataSinkFactory(null)

    // Not immediately: a fast answer from the disk would let it go on before this object is complete.
    private val loading: Job = scope.launch(Dispatchers.Main) {
        val stored = withContext(Dispatchers.IO) {
            manager.downloadIndex.getDownloads().use { c -> List(c.count) { c.moveToPosition(it); c.download } }
        }
        songs.update { live -> stored.filter { it.state != Download.STATE_REMOVING }.associate { it.request.id to SavedSong(it) } + live }
        syncCovers()
    }

    init {
        manager.maxParallelDownloads = 2 // the server is shared
        manager.addListener(object : DownloadManager.Listener {
            override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
                val id = download.request.id
                songs.update { if (download.state == Download.STATE_REMOVING) it - id else it + (id to SavedSong(download)) }
                if (download.state == Download.STATE_COMPLETED) syncCovers()
            }

            override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
                songs.update { it - download.request.id }
                syncCovers()
            }
        })
        scope.launch {
            app.prefs.mobileDownloads.collect {
                manager.requirements = Requirements(if (it) Requirements.NETWORK else Requirements.NETWORK_UNMETERED)
            }
        }
    }

    fun add(songs: List<Song>) {
        val known = this.songs.value
        songs.distinctBy { it.id }.forEach { song ->
            val old = known[song.id]
            // A retry keeps its first quality, because it continues the same file.
            if (old == null) manager.addDownload(request(song)) else if (old.failed) manager.addDownload(old.download.request)
        }
        DownloadService.start(context, SongDownloadService::class.java)
    }

    fun remove(ids: Collection<String>) = ids.forEach(manager::removeDownload)

    /** Continues what was interrupted when the app was closed. Call while the app is on screen. */
    fun resume() = scope.launch {
        loading.join()
        if (songs.value.values.any { !it.done && !it.failed }) try {
            DownloadService.start(context, SongDownloadService::class.java)
        } catch (_: IllegalStateException) {
            // The app has left the screen in the meantime. The next start continues.
        }
    }

    /** Asks the index on disk, so it is right even before [songs] has loaded. Not for the main thread. */
    fun has(id: String) = manager.downloadIndex.getDownload(id)?.state == Download.STATE_COMPLETED

    /** What to show below each unfinished song. */
    fun status(): Map<String, String> {
        val waiting = when {
            manager.notMetRequirements == 0 -> "Waiting"
            app.offline || app.prefs.mobileDownloads.value -> "Waiting for a connection"
            else -> "Waiting for Wi-Fi"
        }
        val active = manager.currentDownloads.associateBy { it.request.id }
        return songs.value.filterValues { !it.done }.mapValues { (id, saved) ->
            val live = active[id]
            when {
                saved.failed -> "Couldn't be downloaded"
                live?.state != Download.STATE_DOWNLOADING -> waiting
                live.percentDownloaded >= 0 -> "Downloading, ${live.percentDownloaded.toInt()}%"
                else -> "Downloading, ${"%.1f".format(live.bytesDownloaded / 1e6)} MB" // still being converted, so no total yet
            }
        }
    }

    fun cover(id: String): File? = coverFile(id).takeIf { it.exists() }

    private fun coverFile(id: String) = File(covers, Uri.encode(id))

    private fun request(song: Song) =
        DownloadRequest.Builder(song.id, internalUri("song", song.id, app.prefs.downloadQuality.value))
            .setCustomCacheKey(song.id)
            .setData(json.encodeToString(song).encodeToByteArray())
            .build()

    private val coverLock = Mutex()

    /** Fetches missing covers and drops unused ones. Runs again after every change, so a lost connection heals itself. */
    private fun syncCovers() = scope.launch(Dispatchers.IO) {
        coverLock.withLock {
            loading.join()
            val wanted = songs.value.values.mapNotNull { it.song.coverArt }.associateBy { coverFile(it).name }
            covers.mkdirs()
            covers.listFiles().orEmpty().filter { it.name !in wanted }.forEach { it.delete() }
            val session = app.api?.session ?: return@withLock
            try {
                wanted.values.filter { cover(it) == null }.forEach { id ->
                    app.http.newCall(Request.Builder().url(session.cover(id, 600)).build()).execute().use { reply ->
                        if (reply.isSuccessful && reply.body.contentType()?.type == "image") {
                            val temp = File(covers, "new.tmp")
                            temp.outputStream().use { reply.body.byteStream().copyTo(it) }
                            temp.renameTo(coverFile(id))
                        }
                    }
                }
            } catch (_: IOException) {
            }
        }
    }
}

/** Keeps downloads going while the app is in the background, with a progress notification. */
class SongDownloadService : DownloadService(2, DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL, "downloads", R.string.downloads, 0) {
    override fun getDownloadManager() = app.downloads.manager

    // shortcut: once Android has closed the app, waiting downloads continue at its next start. A scheduler can't do
    // better from Android 12 on, where it may not start this service from the background.
    override fun getScheduler() = null

    override fun getForegroundNotification(downloads: List<Download>, notMetRequirements: Int): Notification =
        DownloadNotificationHelper(this, "downloads").buildProgressNotification(
            this, R.drawable.ic_download,
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
            null, downloads, notMetRequirements,
        )
}
