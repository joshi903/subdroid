package io.github.joshi903.subdroid

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.content.edit
import androidx.core.database.sqlite.transaction
import java.io.File
import java.io.IOException
import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

data class PlaylistInfo(val id: Long, val name: String, val count: Int, val covers: List<String>)

data class PlayCount(val song: Song, val plays: Int)

/** Everything personal lives here, on the phone: likes, saved albums, playlists and listening history. */
class Store(private val context: Context, private val scope: CoroutineScope) :
    SQLiteOpenHelper(context, "library.db", null, 1) {

    private val writer = Dispatchers.IO.limitedParallelism(1)

    val liked = MutableStateFlow<List<Song>>(emptyList())
    val savedAlbums = MutableStateFlow<List<Album>>(emptyList())
    val playlists = MutableStateFlow<List<PlaylistInfo>>(emptyList())
    val recent = MutableStateFlow<List<Song>>(emptyList())
    val mostPlayed = MutableStateFlow<List<PlayCount>>(emptyList())

    /** Bumped when the songs inside any playlist change. */
    val playlistVersion = MutableStateFlow(0)

    init {
        write { }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE song(id TEXT PRIMARY KEY, json TEXT NOT NULL)")
        db.execSQL("CREATE TABLE liked(song TEXT PRIMARY KEY, at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE album(id TEXT PRIMARY KEY, json TEXT NOT NULL, at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE playlist(id INTEGER PRIMARY KEY, name TEXT NOT NULL, at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE playlist_song(playlist INTEGER NOT NULL, position INTEGER NOT NULL, song TEXT NOT NULL)")
        db.execSQL("CREATE INDEX playlist_song_order ON playlist_song(playlist, position)")
        db.execSQL("CREATE TABLE history(song TEXT NOT NULL, at INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX history_song ON history(song, at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit

    fun setLiked(song: Song, on: Boolean) = write {
        if (on) {
            remember(song)
            insertOrIgnore("liked", "song" to song.id, "at" to now())
        } else delete("liked", "song=?", arrayOf(song.id))
    }

    fun setSaved(album: Album, on: Boolean) = write {
        if (on) insertOrIgnore(
            "album",
            "id" to album.id,
            "json" to json.encodeToString(album.copy(song = emptyList())),
            "at" to now(),
        ) else delete("album", "id=?", arrayOf(album.id))
    }

    fun addToHistory(song: Song) = write {
        remember(song)
        insertOrIgnore("history", "song" to song.id, "at" to now())
    }

    /** Fills in what the server has learned about a song since it was stored. */
    fun refresh(song: Song) = write { update("song", values("json" to json.encodeToString(song)), "id=?", arrayOf(song.id)) }

    fun clearHistory() = write { delete("history", null, null) }

    fun createPlaylist(name: String, songs: List<Song>) = write {
        val id = insertOrThrow("playlist", null, values("name" to name, "at" to now()))
        setSongs(id, songs)
    }

    fun renamePlaylist(id: Long, name: String) = write {
        update("playlist", values("name" to name), "id=?", arrayOf("$id"))
    }

    fun deletePlaylist(id: Long) = write {
        delete("playlist", "id=?", arrayOf("$id"))
        delete("playlist_song", "playlist=?", arrayOf("$id"))
    }

    fun addToPlaylist(id: Long, songs: List<Song>) = write { setSongs(id, songsIn(id) + songs) }

    fun removeFromPlaylist(id: Long, index: Int) = write {
        setSongs(id, songsIn(id).filterIndexed { i, _ -> i != index })
    }

    fun movePlaylistSong(id: Long, from: Int, to: Int) = write { setSongs(id, songsIn(id).moved(from, to)) }

    fun playlistSongs(id: Long): List<Song> = readableDatabase.songsIn(id)

    /** Runs [block] in one transaction, then republishes what the UI observes. */
    private fun write(block: SQLiteDatabase.() -> Unit) = scope.launch(writer) {
        val db = writableDatabase
        db.transaction { block() }
        liked.value = db.rows("SELECT json FROM liked JOIN song ON song.id=liked.song ORDER BY at DESC") { song(0) }
        savedAlbums.value = db.rows("SELECT json FROM album ORDER BY at DESC") { json.decodeFromString<Album>(getString(0)) }
        recent.value = db.rows(
            "SELECT json, MAX(at) last FROM history JOIN song ON song.id=history.song GROUP BY history.song ORDER BY last DESC LIMIT 200",
        ) { song(0) }
        mostPlayed.value = db.rows(
            "SELECT json, COUNT(*) plays FROM history JOIN song ON song.id=history.song GROUP BY history.song ORDER BY plays DESC, MAX(at) DESC LIMIT 200",
        ) { PlayCount(song(0), getInt(1)) }
        playlists.value = db.rows("SELECT id, name FROM playlist ORDER BY at DESC") { getLong(0) to getString(1) }
            .map { (id, name) ->
                val songs = db.songsIn(id)
                PlaylistInfo(id, name, songs.size, songs.mapNotNull { it.coverArt }.distinct().take(4))
            }
        playlistVersion.value++
    }

    private fun SQLiteDatabase.songsIn(id: Long) = rows(
        "SELECT json FROM playlist_song JOIN song ON song.id=playlist_song.song WHERE playlist=$id ORDER BY position",
    ) { song(0) }

    private fun SQLiteDatabase.setSongs(id: Long, songs: List<Song>) {
        delete("playlist_song", "playlist=?", arrayOf("$id"))
        songs.forEachIndexed { i, song ->
            remember(song)
            insertOrThrow("playlist_song", null, values("playlist" to id, "position" to i, "song" to song.id))
        }
    }

    private fun SQLiteDatabase.remember(song: Song) =
        insertWithOnConflict("song", null, values("id" to song.id, "json" to json.encodeToString(song)), SQLiteDatabase.CONFLICT_REPLACE)

    private fun SQLiteDatabase.insertOrIgnore(table: String, vararg v: Pair<String, Any>) =
        insertWithOnConflict(table, null, values(*v), SQLiteDatabase.CONFLICT_IGNORE)

    private fun values(vararg v: Pair<String, Any>) = ContentValues().apply {
        v.forEach { (k, x) -> if (x is Number) put(k, x.toLong()) else put(k, x.toString()) }
    }

    private fun <T> SQLiteDatabase.rows(sql: String, map: Cursor.() -> T): List<T> =
        rawQuery(sql, null).use { c -> List(c.count) { c.moveToNext(); c.map() } }

    private fun Cursor.song(column: Int) = json.decodeFromString<Song>(getString(column))

    private fun now() = System.currentTimeMillis()

    // --- The play queue survives restarts, also only on this phone. ---

    private val queueFile = File(context.filesDir, "queue.json")
    private val queuePrefs = context.getSharedPreferences("queue", Context.MODE_PRIVATE)

    fun saveQueue(songs: List<Song>) = scope.launch(writer) {
        val temp = File(context.filesDir, "queue.tmp")
        temp.writeText(json.encodeToString(songs))
        temp.renameTo(queueFile)
    }

    fun saveQueuePosition(index: Int, positionMs: Long) =
        queuePrefs.edit { putInt("index", index).putLong("position", positionMs) }

    fun loadQueue(): Triple<List<Song>, Int, Long> {
        val songs = try {
            json.decodeFromString<List<Song>>(queueFile.readText())
        } catch (_: IOException) {
            emptyList()
        } catch (_: SerializationException) {
            emptyList()
        }
        val index = queuePrefs.getInt("index", 0)
        return if (index in songs.indices) Triple(songs, index, queuePrefs.getLong("position", 0)) else Triple(songs, 0, 0)
    }
}

/** A play counts once half the song, or 30 seconds of it, has actually been heard. */
fun playCountsAfter(durationSeconds: Int) = if (durationSeconds in 1..59) (durationSeconds / 2).coerceAtLeast(1) else 30

/** The middle value of 1,500 random songs, so the many songs without a measurement don't stick out. */
private const val TYPICAL_GAIN = -5f

/** Slider position at which songs play as they are. */
const val NORMAL_VOLUME = 0.5f

/**
 * How much to amplify a song for a position of the volume slider, 0 to 1. Above 1 it gets louder than it is, up to
 * 4 (12 dB). Hearing isn't linear, so the slider is squared, which gives finer steps where it's quiet.
 * [gain] is null when songs should keep their own loudness.
 */
fun loudness(slider: Float, gain: ReplayGain?): Float {
    val decibels = if (gain == null) 0f else gain.takeIf { it.measured }?.run { trackGain ?: albumGain } ?: TYPICAL_GAIN
    return ((slider / NORMAL_VOLUME).pow(2) * 10f.pow(decibels / 20)).coerceIn(0f, 4f)
}

/**
 * Where the songs that endless play has lined up begin. They are always the last ones in the queue. Once they play, they
 * count as part of the queue like any other.
 */
fun endlessFrom(size: Int, current: Int, suggested: (Int) -> Boolean): Int {
    var from = size
    while (from > current + 1 && suggested(from - 1)) from--
    return from
}

fun <T> List<T>.moved(from: Int, to: Int): List<T> = toMutableList().apply { add(to, removeAt(from)) }

class Prefs(context: Context) {
    private val login = context.getSharedPreferences("session", Context.MODE_PRIVATE)
    private val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var session: Session?
        get() = login.getString("server", null)?.let {
            Session(it, login.getString("user", "")!!, login.getString("salt", "")!!, login.getString("token", "")!!)
        }
        set(value) = login.edit {
            clear()
            if (value != null) {
                putString("server", value.server).putString("user", value.user)
                putString("salt", value.salt).putString("token", value.token)
            }
        }

    val wifiQuality = MutableStateFlow(quality("wifi", Quality.Original))
    val mobileQuality = MutableStateFlow(quality("mobile", Quality.Medium))

    fun setQuality(metered: Boolean, value: Quality) {
        (if (metered) mobileQuality else wifiQuality).value = value
        settings.edit { putString(if (metered) "mobile" else "wifi", value.name) }
    }

    val downloadQuality = MutableStateFlow(quality("download", Quality.High))

    fun setDownloadQuality(value: Quality) {
        downloadQuality.value = value
        settings.edit { putString("download", value.name) }
    }

    val mobileDownloads = MutableStateFlow(settings.getBoolean("mobileDownloads", false))

    fun setMobileDownloads(on: Boolean) {
        mobileDownloads.value = on
        settings.edit { putBoolean("mobileDownloads", on) }
    }

    /** Position of the app's own volume slider, on top of the phone's volume. */
    // Until 1.2.0, "volume" had its normal level at the end of the slider instead of the middle.
    val volume = MutableStateFlow(settings.getFloat("appVolume", settings.getFloat("volume", 1f) * NORMAL_VOLUME))

    fun setVolume(value: Float) {
        volume.value = value
        settings.edit { putFloat("appVolume", value) }
    }

    val evenVolume = MutableStateFlow(settings.getBoolean("evenVolume", false))

    fun setEvenVolume(on: Boolean) {
        evenVolume.value = on
        settings.edit { putBoolean("evenVolume", on) }
    }

    val stopOnClose = MutableStateFlow(settings.getBoolean("stopOnClose", false))

    fun setStopOnClose(on: Boolean) {
        stopOnClose.value = on
        settings.edit { putBoolean("stopOnClose", on) }
    }

    val endless = MutableStateFlow(settings.getBoolean("endless", true))

    fun setEndless(on: Boolean) {
        endless.value = on
        settings.edit { putBoolean("endless", on) }
    }

    val undoClose = MutableStateFlow(settings.getBoolean("undoClose", true))

    fun setUndoClose(on: Boolean) {
        undoClose.value = on
        settings.edit { putBoolean("undoClose", on) }
    }

    val lookForUpdates = MutableStateFlow(settings.getBoolean("lookForUpdates", true))

    fun setLookForUpdates(on: Boolean) {
        lookForUpdates.value = on
        settings.edit { putBoolean("lookForUpdates", on) }
    }

    private fun quality(key: String, default: Quality) =
        Quality.entries.find { it.name == settings.getString(key, null) } ?: default
}
