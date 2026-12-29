package io.github.joshi903.subdroid

import android.app.Application
import android.net.ConnectivityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient

lateinit var app: App
    private set

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val http = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()
    lateinit var prefs: Prefs
        private set
    lateinit var store: Store
        private set

    lateinit var downloads: Downloads
        private set
    lateinit var updates: Updates
        private set

    /** Null while signed out. */
    var api by mutableStateOf<Api?>(null)
        private set

    val offline get() = getSystemService(ConnectivityManager::class.java).activeNetwork == null

    private val mediaDatabase by lazy { StandaloneDatabaseProvider(this) }

    val audioCache by lazy {
        SimpleCache(
            File(cacheDir, "audio"),
            LeastRecentlyUsedCacheEvictor(1024L * 1024 * 1024),
            mediaDatabase,
        )
    }

    override fun onCreate() {
        super.onCreate()
        app = this
        prefs = Prefs(this)
        store = Store(this, scope)
        api = prefs.session?.let { Api(http, it) }
        downloads = Downloads(this, scope, mediaDatabase)
        updates = Updates(this, scope)
        SingletonImageLoader.setSafe {
            ImageLoader.Builder(it).components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }.build()
        }
    }

    suspend fun signIn(address: String, user: String, password: String) {
        val salt = UUID.randomUUID().toString().take(12)
        val session = Api(http, Session.create(address, user, password, salt)).connect()
        prefs.session = session
        api = Api(http, session)
    }

    fun signOut() {
        prefs.session = null
        api = null
    }
}
