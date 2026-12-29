package io.github.joshi903.subdroid

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.core.content.edit
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import okhttp3.Request

private const val DAY = 24 * 60 * 60 * 1000L

@Serializable
data class Release(@SerialName("tag_name") val tag: String, val body: String = "", val assets: List<Asset> = emptyList()) {
    val version get() = tag.removePrefix("v")
    val apk get() = assets.find { it.name.endsWith(".apk") }

    /** The points of the release notes, without their Markdown. */
    val notes get() = body.lines().map { it.trim().trimStart('-', '*', '#', ' ').replace("**", "").replace("`", "") }.filter { it.isNotEmpty() }
}

@Serializable
data class Asset(
    val name: String,
    val size: Long = 0,
    val digest: String? = null,
    @SerialName("browser_download_url") val url: String,
)

/** Whether version [a] is newer than [b], number by number: 1.10.0 comes after 1.9.2. */
fun isNewer(a: String, b: String): Boolean {
    val (x, y) = listOf(a, b).map { v -> v.split('.').map { part -> part.takeWhile(Char::isDigit).toIntOrNull() ?: 0 } }
    for (i in 0 until maxOf(x.size, y.size)) {
        val difference = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
        if (difference != 0) return difference > 0
    }
    return false
}

/** Finds new versions on GitHub and hands them to Android, which asks the user and accepts only our own signature. */
class Updates(private val context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val folder = File(context.cacheDir, "updates")
    val installed = BuildConfig.VERSION_NAME

    /** The newest version, if it's newer than this one. */
    val release = MutableStateFlow(prefs.getString("release", null)?.let(::read))

    /** The version whose card the user has closed on the home screen. */
    val dismissed = MutableStateFlow(prefs.getString("dismissed", null))
    val checked = MutableStateFlow(prefs.getLong("checked", 0) > 0)

    /** Bytes that have arrived, or null when nothing is being downloaded. */
    val progress = MutableStateFlow<Long?>(null)
    val error = MutableStateFlow<String?>(null)
    private var job: Job? = null

    init {
        if (release.value == null) scope.launch(Dispatchers.IO) { folder.deleteRecursively() } // the update went through
    }

    private fun read(text: String): Release? = try {
        json.decodeFromString<Release>(text).takeIf { it.apk != null && isNewer(it.version, installed) }
    } catch (_: SerializationException) {
        null
    }

    fun checkDaily() {
        if (!app.prefs.lookForUpdates.value || System.currentTimeMillis() - prefs.getLong("checked", 0) in 0 until DAY) return
        scope.launch {
            try {
                check()
            } catch (_: IOException) {
                // Nobody asked for this, so nobody needs to know. The next start tries again.
            }
        }
    }

    suspend fun check() {
        val (code, text) = runInterruptible(Dispatchers.IO) {
            app.http.newCall(Request.Builder().url(BuildConfig.RELEASES).header("Accept", "application/vnd.github+json").build())
                .execute().use { it.code to it.body.string() }
        }
        when (code) {
            200 -> Unit
            404 -> throw IOException("There's no public release on GitHub")
            else -> throw IOException("GitHub answered with error $code")
        }
        val found = read(text)
        release.value = found
        checked.value = true
        prefs.edit { putLong("checked", System.currentTimeMillis()).putString("release", found?.let(json::encodeToString)) }
    }

    fun dismiss(version: String) {
        dismissed.value = version
        prefs.edit { putString("dismissed", version) }
    }

    fun install(release: Release) {
        val apk = release.apk ?: return
        if (job?.isActive == true) return
        job = scope.launch {
            error.value = null
            progress.value = 0
            try {
                val file = File(folder, "Subdroid-${release.version}.apk")
                runInterruptible(Dispatchers.IO) { if (!file.exists()) fetch(apk, file) }
                hand(file)
            } catch (e: Exception) {
                ensureActive() // cancelling also interrupts the connection
                error.value = e.friendly()
            } finally {
                progress.value = null
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    private fun fetch(apk: Asset, file: File) {
        folder.deleteRecursively()
        folder.mkdirs()
        val part = File(folder, "part")
        val hash = MessageDigest.getInstance("SHA-256")
        app.http.newCall(Request.Builder().url(apk.url).build()).execute().use { reply ->
            if (!reply.isSuccessful) throw IOException("GitHub answered with error ${reply.code}")
            part.outputStream().use { out ->
                val input = reply.body.byteStream()
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    hash.update(buffer, 0, n)
                    total += n
                    progress.value = total
                }
            }
        }
        val digest = "sha256:" + hash.digest().joinToString("") { "%02x".format(it) }
        if (apk.digest != null && apk.digest != digest) throw IOException("The download arrived damaged. Try again.")
        if (!part.renameTo(file)) throw IOException("The update couldn't be stored")
    }

    /** Android takes over from here: it asks the user, and the first time also for the permission to install apps. */
    private fun hand(file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        val install = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(install)
        } catch (_: ActivityNotFoundException) {
            throw IOException("This phone doesn't let apps install updates")
        }
    }
}
