package io.github.joshi903.subdroid

import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

val json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    isLenient = true
}

@Serializable
data class Song(
    val id: String,
    val title: String = "Untitled",
    val artist: String = "",
    val album: String = "",
    val albumId: String? = null,
    val artistId: String? = null,
    val coverArt: String? = null,
    val duration: Int = 0,
    val track: Int = 0,
    val discNumber: Int = 1,
    val replayGain: ReplayGain? = null,
    val genre: String? = null,
    /** Endless play picked it, not the user. Only means something in the queue. */
    val suggested: Boolean = false,
)

/** How many decibels to turn a song up or down so that all sound equally loud. Empty if nobody measured it. */
@Serializable data class ReplayGain(val trackGain: Float? = null, val albumGain: Float? = null, val trackPeak: Float? = null) {
    /** Navidrome sends exactly these values instead of leaving them out. */
    val measured get() = !(trackGain == 0f && trackPeak == 1f)
}

@Serializable
data class Album(
    val id: String,
    val name: String = "Untitled",
    val artist: String = "",
    val artistId: String? = null,
    val coverArt: String? = null,
    val songCount: Int = 0,
    val duration: Int = 0,
    val year: Int = 0,
    val song: List<Song> = emptyList(),
)

@Serializable
data class Artist(
    val id: String,
    val name: String = "Unknown artist",
    val albumCount: Int = 0,
    val coverArt: String? = null,
    val album: List<Album> = emptyList(),
)

@Serializable data class Genre(val value: String, val albumCount: Int = 0)

@Serializable data class ArtistIndex(val name: String, val artist: List<Artist> = emptyList())

/** Stream quality. The library is mostly FLAC, so MP3 options are transcoded by the server. */
enum class Quality(val label: String, val kbps: Int?) {
    Original("Original", null),
    High("320", 320),
    Medium("192", 192),
    Low("128", 128),
}

class SubsonicException(val code: Int, message: String) : IOException(message)

/** The password itself is never kept: Subsonic only needs md5(password + salt). */
data class Session(val server: String, val user: String, val salt: String, val token: String) {
    fun url(endpoint: String, vararg params: Pair<String, Any?>): HttpUrl {
        val base = server.toHttpUrlOrNull() ?: throw IOException("That server address isn't valid")
        return base.newBuilder()
            .addPathSegment("rest").addPathSegment("$endpoint.view")
            .addQueryParameter("u", user)
            .addQueryParameter("t", token)
            .addQueryParameter("s", salt)
            .addQueryParameter("v", "1.16.1")
            .addQueryParameter("c", "Subdroid")
            .addQueryParameter("f", "json")
            .apply { params.forEach { (k, v) -> if (v != null) addQueryParameter(k, v.toString()) } }
            .build()
    }

    fun cover(id: String, size: Int) = url("getCoverArt", "id" to id, "size" to size).toString()

    fun stream(id: String, quality: Quality) =
        if (quality.kbps == null) url("stream", "id" to id, "format" to "raw").toString()
        else url("stream", "id" to id, "format" to "mp3", "maxBitRate" to quality.kbps).toString()

    companion object {
        fun create(address: String, user: String, password: String, salt: String): Session {
            val trimmed = address.trim().trimEnd('/').removeSuffix("/rest")
            val server = if ("://" in trimmed) trimmed else "https://$trimmed"
            val token = MessageDigest.getInstance("MD5").digest((password + salt).toByteArray())
                .joinToString("") { "%02x".format(it) }
            return Session(server, user.trim(), salt, token)
        }
    }
}

/** Unwraps a Subsonic reply. Errors arrive as HTTP 200 with a "failed" status. */
fun parseReply(body: String): JsonObject {
    val reply = try {
        json.parseToJsonElement(body).jsonObject["subsonic-response"]?.jsonObject
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } ?: throw IOException("That address didn't answer like a Subsonic server")
    if (reply["status"]?.jsonPrimitive?.content == "ok") return reply
    val error = reply["error"]?.jsonObject
    throw SubsonicException(
        error?.get("code")?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
        error?.get("message")?.jsonPrimitive?.content ?: "The server reported an error",
    )
}

/** Navidrome leaves out empty lists entirely, so a missing key means "none". */
inline fun <reified T> JsonObject.list(container: String, key: String): List<T> =
    this[container]?.jsonObject?.get(key)?.jsonArray?.map { json.decodeFromJsonElement<T>(it) }.orEmpty()

/** Read-only client. Nothing here may change the server: a login can be shared by many people. */
class Api(private val http: OkHttpClient, val session: Session) {

    private suspend fun get(endpoint: String, vararg params: Pair<String, Any?>): JsonObject =
        fetch(session.url(endpoint, *params)).second

    private suspend fun fetch(url: HttpUrl): Pair<HttpUrl, JsonObject> = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url).build()).execute().use {
            if (!it.isSuccessful) throw IOException("The server answered with error ${it.code}")
            it.request.url to parseReply(it.body.string())
        }
    }

    /** Checks the login and returns the session with redirects resolved (example.com -> www.example.com). */
    suspend fun connect(): Session {
        val (url, _) = fetch(session.url("ping"))
        val final = url.newBuilder().query(null).build().toString().removeSuffix("/rest/ping.view")
        return session.copy(server = final)
    }

    suspend fun albums(type: String, size: Int, offset: Int = 0, genre: String? = null): List<Album> =
        get("getAlbumList2", "type" to type, "size" to size, "offset" to offset, "genre" to genre)
            .list("albumList2", "album")

    suspend fun song(id: String): Song = one(get("getSong", "id" to id)["song"])

    suspend fun album(id: String): Album = one(get("getAlbum", "id" to id)["album"])

    suspend fun artist(id: String): Artist = one(get("getArtist", "id" to id)["artist"])

    suspend fun artists(): List<ArtistIndex> = get("getArtists").list("artists", "index")

    suspend fun genres(): List<Genre> =
        get("getGenres").list<Genre>("genres", "genre").sortedByDescending { it.albumCount }

    suspend fun randomSongs(size: Int, genre: String? = null): List<Song> =
        get("getRandomSongs", "size" to size, "genre" to genre).list("randomSongs", "song")

    suspend fun trackCount(): Int? =
        get("getScanStatus")["scanStatus"]?.jsonObject?.get("count")?.jsonPrimitive?.content?.toIntOrNull()

    suspend fun searchSongs(query: String, offset: Int): List<Song> = search(query, "song", offset).list("searchResult3", "song")
    suspend fun searchAlbums(query: String, offset: Int): List<Album> = search(query, "album", offset).list("searchResult3", "album")
    suspend fun searchArtists(query: String, offset: Int): List<Artist> = search(query, "artist", offset).list("searchResult3", "artist")

    private suspend fun search(query: String, kind: String, offset: Int) = get(
        "search3",
        "query" to query,
        *listOf("song", "album", "artist").map { "${it}Count" to if (it == kind) PAGE else 0 }.toTypedArray(),
        "${kind}Offset" to offset,
    )

    private inline fun <reified T> one(element: JsonElement?): T =
        json.decodeFromJsonElement(element ?: throw IOException("The server sent an empty reply"))
}

const val PAGE = 50
