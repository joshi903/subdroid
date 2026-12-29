package io.github.joshi903.subdroid

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

/** Loads one thing from the server and keeps it while its screen is on the back stack. */
class Loader<T>(private val fetch: suspend () -> T) : ViewModel() {
    var data by mutableStateOf<T?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    init {
        load()
    }

    fun load() {
        error = null
        viewModelScope.launch {
            try {
                data = fetch()
            } catch (e: Exception) {
                error = e.friendly()
            }
        }
    }
}

/** An endless list, fetched page by page. */
class Pager<T>(private val key: (T) -> Any, private val fetch: suspend (offset: Int) -> List<T>) : ViewModel() {
    val items = mutableStateListOf<T>()
    var error by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var done by mutableStateOf(false)
        private set
    private var offset = 0
    private val seen = HashSet<Any>()

    init {
        more()
    }

    fun more() {
        if (loading || done) return
        loading = true
        error = null
        viewModelScope.launch {
            try {
                val page = fetch(offset)
                offset += page.size
                done = page.isEmpty()
                items += page.filter { seen.add(key(it)) }
            } catch (e: Exception) {
                error = e.friendly()
            }
            loading = false
        }
    }
}

fun Exception.friendly(): String = when (this) {
    is kotlin.coroutines.cancellation.CancellationException -> throw this
    is SubsonicException -> message!!
    is SerializationException -> "The server sent something Subdroid can't read"
    is java.net.UnknownHostException, is java.net.ConnectException -> "Can't reach the server. Check your connection."
    is java.net.SocketTimeoutException -> "The server took too long to answer"
    is java.net.UnknownServiceException -> "Subdroid needs a secure address, one that starts with https://"
    is IOException -> message ?: "The connection failed"
    else -> throw this
}
