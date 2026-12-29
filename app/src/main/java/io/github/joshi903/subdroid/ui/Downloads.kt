package io.github.joshi903.subdroid.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.joshi903.subdroid.Album
import io.github.joshi903.subdroid.R
import io.github.joshi903.subdroid.SavedSong
import io.github.joshi903.subdroid.Song
import io.github.joshi903.subdroid.app
import io.github.joshi903.subdroid.friendly
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Songs of an album stay together and in order. */
val AlbumOrder = compareBy<Song>({ it.album }, { it.albumId }, { it.discNumber }, { it.track })

/** The albums [songs] belong to, each with only these songs of it. */
fun albumsOf(songs: List<Song>): List<Album> = songs.filter { it.albumId != null }.groupBy { it.albumId!! }.map { (id, part) ->
    val sorted = part.sortedWith(AlbumOrder)
    val first = sorted.first()
    val artist = sorted.map { it.artist }.distinct().singleOrNull()
    Album(
        id, first.album, artist ?: "Various artists", first.artistId.takeIf { artist != null }, first.coverArt,
        sorted.size, sorted.sumOf { it.duration }, song = sorted,
    )
}

/** Stands for the liked songs where a playlist's id is expected. */
private const val LIKED = -1L

private enum class DownloadsTab { Songs, Albums, Playlists }

@Composable
fun DownloadsScreen() {
    val saved by app.downloads.songs.collectAsStateWithLifecycle()
    val (done, open) = remember(saved) { saved.values.partition { it.done }.let { (a, b) -> a.map { it.song }.sortedWith(AlbumOrder) to b.sortedWith(compareBy(AlbumOrder) { it.song }) } }
    val size by produceState(0L, saved) { value = withContext(Dispatchers.IO) { app.downloads.size } }
    var removing by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(DownloadsTab.Songs) }
    val songsState = rememberLazyListState()
    val albumsState = rememberLazyGridState()
    val playlistsState = rememberLazyListState()
    Page(
        "Downloads",
        if (saved.isEmpty()) null else "${count(done.size, "song")} • ${size / 1_000_000} MB",
        actions = {
            if (saved.isNotEmpty()) IconButton({ removing = true }, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_delete, "Remove all downloads") }
        },
    ) { padding ->
        if (saved.isEmpty()) {
            LazyColumn(contentPadding = padding) {
                item { Message("Tap the download button on an album, a playlist or your liked songs to hear them without a connection.", icon = R.drawable.ic_download) }
            }
            return@Page
        }
        Column(Modifier.padding(top = padding.calculateTopPadding())) {
            Choice(DownloadsTab.entries, tab, { it.name }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { tab = it }
            val rest = PaddingValues(bottom = padding.calculateBottomPadding() + 16.dp)
            val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
            AnimatedContent(tab, Modifier.weight(1f), transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) }, label = "tab") { shown ->
                when (shown) {
                    DownloadsTab.Songs -> DownloadedSongs(done, open, songsState, rest)
                    DownloadsTab.Albums -> DownloadedAlbums(done, albumsState, rest)
                    DownloadsTab.Playlists -> DownloadedPlaylists(saved, playlistsState, rest)
                }
            }
        }
    }
    if (removing) ConfirmDialog("Remove all downloads?", "This frees the space on this phone. You can still stream the music.", "Remove", { removing = false }) {
        app.downloads.remove(saved.keys)
    }
}

// --- Songs ---

@Composable
private fun DownloadedSongs(done: List<Song>, open: List<SavedSong>, state: LazyListState, padding: PaddingValues) {
    val ui = LocalUi.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val status by produceState(emptyMap<String, String>(), open) {
        while (open.isNotEmpty()) {
            value = app.downloads.status()
            delay(1000)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state, padding) {
        if (done.isNotEmpty()) item(key = "play") { PlayShuffle({ ui.player.play(done) }, { ui.player.play(done.shuffled()) }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        if (open.isNotEmpty()) {
            item(key = "open") { OnTheWay(open, expanded, Modifier.animateItem()) { expanded = !expanded } }
            if (expanded) songs(open.map { it.song }) { status[open[it].song.id].orEmpty() }
        }
        songs(done)
    }
}

/** One card for everything that isn't here yet. Tapping it shows the songs. */
@Composable
private fun OnTheWay(open: List<SavedSong>, expanded: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val failed = open.count { it.failed }
    val moving = open.size - failed
    val now by produceState<Pair<String, Float?>>("" to null, open) {
        while (true) {
            val running = app.downloads.running()
            val percent = running?.percentDownloaded?.takeIf { it >= 0 }
            val title = open.find { it.song.id == running?.request?.id }?.song?.title
            value = when {
                moving == 0 -> "Tap to see which" to null
                title == null -> app.downloads.waiting to null
                percent == null -> title to null // still being converted, so nobody knows how long it will be
                else -> "$title • ${percent.toInt()}%" to percent / 100
            }
            delay(1000)
        }
    }
    val c = MaterialTheme.colorScheme
    val turn by animateFloatAsState(if (expanded) 180f else 0f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "arrow")
    Surface(onClick, modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), shape = MaterialTheme.shapes.extraLarge, color = c.tertiaryContainer) {
        Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(R.drawable.ic_download, null)
                Column(Modifier.weight(1f)) {
                    Text(
                        if (moving > 0) "${count(moving, "song")} on the way" else "${count(failed, "song")} couldn't be downloaded",
                        style = MaterialTheme.typography.titleMediumEmphasized,
                    )
                    Text(now.first, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                }
                if (failed > 0) TextButton(
                    { app.downloads.add(open.map { it.song }) },
                    shapes = ButtonDefaults.shapes(), colors = ButtonDefaults.textButtonColors(contentColor = c.onTertiaryContainer),
                ) { Text("Try again") }
                Icon(R.drawable.ic_keyboard_arrow_down, if (expanded) "Hide the songs" else "Show the songs", Modifier.rotate(turn))
            }
            now.second?.let { part ->
                LinearWavyProgressIndicator({ part }, Modifier.fillMaxWidth().padding(top = 8.dp, end = 8.dp), color = c.onTertiaryContainer, trackColor = c.onTertiaryContainer.copy(alpha = 0.25f))
            }
        }
    }
}

// --- Albums ---

@Composable
private fun DownloadedAlbums(done: List<Song>, state: LazyGridState, padding: PaddingValues) {
    val albums = remember(done) { albumsOf(done) }
    val sizes by app.downloads.albumSizes.collectAsStateWithLifecycle()
    LaunchedEffect(albums.size) { app.downloads.askAlbumSizes() }
    LazyVerticalGrid(
        GridCells.Adaptive(156.dp), Modifier.fillMaxSize(), state,
        PaddingValues(start = 10.dp, end = 10.dp, top = 4.dp, bottom = padding.calculateBottomPadding()),
    ) {
        if (albums.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Message("An album shows up here as soon as one of its songs is on this phone.", icon = R.drawable.ic_album) }
        items(albums, key = { it.id }) { album ->
            AlbumTile(album, Modifier.animateItem(), DownloadedAlbumRoute(album.id)) {
                Portion(album.songCount, sizes[album.id], Modifier.padding(start = 4.dp, top = 2.dp))
            }
        }
    }
}

/** "3 of 10 songs", or a tick when everything is here. */
@Composable
private fun Portion(here: Int, all: Int?, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, suffix: String = "") {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val partial = all != null && here < all
        if (!partial && all != null) Icon(R.drawable.ic_download_done, "Complete", Modifier.size(16.dp))
        Text(if (partial) "$here of ${count(all, "song")}$suffix" else count(here, "song") + suffix, color = color, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun DownloadedAlbumScreen(id: String) {
    val ui = LocalUi.current
    val saved by app.downloads.songs.collectAsStateWithLifecycle()
    val sizes by app.downloads.albumSizes.collectAsStateWithLifecycle()
    val part = remember(saved) { saved.values.filter { it.song.albumId == id } }
    val album = remember(part) { albumsOf(part.filter { it.done }.map { it.song }).singleOrNull() }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(id) { app.downloads.askAlbumSizes() }
    CoverTheme(album?.coverArt) {
        val behavior = TopAppBarDefaults.pinnedScrollBehavior()
        Scaffold(
            Modifier.nestedScroll(behavior.nestedScrollConnection),
            topBar = {
                TopAppBar(title = {}, navigationIcon = { BackButton(ui::back) }, actions = { if (album != null) RemoveThese(album.song) }, scrollBehavior = behavior)
            },
        ) { padding ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding.plusSides(0.dp)) {
                if (album == null) {
                    item { Message("Nothing from this album is on this phone.", icon = R.drawable.ic_album) }
                    return@LazyColumn
                }
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        // Smaller than on the album's own page, so that the songs are in view at once.
                        Cover(album.coverArt, Modifier.widthIn(max = 220.dp).fillMaxWidth(0.5f).aspectRatio(1f), MaterialTheme.shapes.extraLarge, COVER_LARGE)
                        Text(album.name, Modifier.padding(top = 16.dp).semantics { heading() }, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmallEmphasized)
                        Text(
                            album.artist,
                            Modifier.clip(MaterialTheme.shapes.small).clickable(album.artistId != null) { ui.open(ArtistRoute(album.artistId!!)) }.padding(8.dp),
                            color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMediumEmphasized,
                        )
                        Portion(album.songCount, sizes[id], color = MaterialTheme.colorScheme.onSurfaceVariant, suffix = " downloaded")
                        PlayShuffle({ ui.player.play(album.song) }, { ui.player.play(album.song.shuffled()) }, Modifier.widthIn(max = 480.dp).padding(vertical = 16.dp))
                    }
                }
                itemsIndexed(album.song) { i, song ->
                    SongRow(
                        song, i, album.song.size,
                        number = if (song.track > 0) "${song.track}" else "•",
                        supporting = listOfNotNull(song.artist.takeIf { it != album.artist && it.isNotEmpty() }, clock(song.duration)).joinToString(" • "),
                    ) { ui.player.play(album.song, i) }
                }
                val missing = (sizes[id] ?: 0) - album.songCount
                if (missing > 0) item {
                    MoreSongs(
                        missing, "album", part.count { !it.done && !it.failed }, busy,
                        onDownload = {
                            scope.launch {
                                busy = true
                                try {
                                    app.downloads.add(app.api!!.album(id).song)
                                } catch (e: Exception) {
                                    ui.player.messages.trySend(e.friendly())
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        onShowAll = { ui.open(AlbumRoute(id)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun RemoveThese(songs: List<Song>) {
    val ui = LocalUi.current
    var removing by remember { mutableStateOf(false) }
    IconButton({ removing = true }, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_delete, "Remove these downloads") }
    if (removing) ConfirmDialog("Remove ${count(songs.size, "download")}?", "This frees the space on this phone. You can still stream the music.", "Remove", { removing = false }) {
        ui.back()
        app.downloads.remove(songs.map { it.id }.toSet())
    }
}

/** Below the downloaded part: what else there is, and how to get it. */
@Composable
private fun MoreSongs(missing: Int, what: String, onTheWay: Int, busy: Boolean, onDownload: () -> Unit, onShowAll: () -> Unit) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 16.dp), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(20.dp)) {
            Text("$missing more ${if (missing == 1) "song" else "songs"} in this $what", style = MaterialTheme.typography.titleMediumEmphasized)
            Text(
                when {
                    onTheWay > 0 -> "$onTheWay on the way"
                    missing == 1 -> "It isn't on this phone yet."
                    else -> "They aren't on this phone yet."
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
            )
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onDownload, modifier = Modifier.weight(1f), enabled = !busy && onTheWay < missing, shapes = ButtonDefaults.shapes()) {
                    Icon(R.drawable.ic_download, null, Modifier.size(20.dp))
                    Text("Download", Modifier.padding(start = 8.dp), maxLines = 1)
                }
                FilledTonalButton(onShowAll, modifier = Modifier.weight(1f), shapes = ButtonDefaults.shapes()) { Text("Show all", maxLines = 1) }
            }
        }
    }
}

// --- Playlists ---

/** Playlists and the liked songs with everything that's in them. Null until they're read. */
@Composable
private fun rememberPlaylists(): List<Triple<Long, String, List<Song>>>? {
    val liked by app.store.liked.collectAsStateWithLifecycle()
    val playlists by app.store.playlists.collectAsStateWithLifecycle()
    val version by app.store.playlistVersion.collectAsStateWithLifecycle()
    val lists by produceState<List<Triple<Long, String, List<Song>>>?>(null, playlists, version) {
        value = withContext(Dispatchers.IO) { playlists.map { Triple(it.id, it.name, app.store.playlistSongs(it.id)) } }
    }
    return lists?.let { listOf(Triple(LIKED, "Liked songs", liked)) + it }
}

private val PlaylistForms = listOf(MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.SoftBurst, MaterialShapes.Pentagon)

@Composable
private fun DownloadedPlaylists(saved: Map<String, SavedSong>, state: LazyListState, padding: PaddingValues) {
    val ui = LocalUi.current
    val c = MaterialTheme.colorScheme
    val all = rememberPlaylists() ?: return
    val lists = remember(all, saved) { all.map { it to it.third.count { song -> saved[song.id]?.done == true } }.filter { it.second > 0 } }
    LazyColumn(Modifier.fillMaxSize(), state, padding) {
        if (lists.isEmpty()) item { Message("A playlist shows up here as soon as one of its songs is on this phone. So do your liked songs.", icon = R.drawable.ic_queue_music) }
        itemsIndexed(lists, key = { _, it -> it.first.first }) { i, (list, here) ->
            val (id, name, songs) = list
            val isLiked = id == LIKED
            val content = if (isLiked) c.onTertiaryContainer else c.onSurface
            // A complete list needs no page of its own.
            val route: Any = when {
                here < songs.size -> DownloadedPlaylistRoute(id)
                isLiked -> LikedRoute
                else -> PlaylistRoute(id)
            }
            Surface(
                { ui.open(route) }, Modifier.animateItem().fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                shape = MaterialTheme.shapes.extraLarge, color = if (isLiked) c.tertiaryContainer else c.surfaceContainer, contentColor = content,
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    val shape = PlaylistForms[i % PlaylistForms.size].toShape()
                    if (isLiked) Box(Modifier.size(72.dp).clip(shape).background(c.onTertiaryContainer), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_favorite_filled), null, Modifier.size(28.dp), tint = c.tertiaryContainer)
                    } else Cover(songs.firstNotNullOfOrNull { it.coverArt }, Modifier.size(72.dp), shape)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLargeEmphasized)
                        Portion(here, songs.size, color = if (isLiked) content else c.primary)
                    }
                    Icon(R.drawable.ic_chevron_right, null)
                }
            }
        }
    }
}

@Composable
fun DownloadedPlaylistScreen(id: Long) {
    val ui = LocalUi.current
    val saved by app.downloads.songs.collectAsStateWithLifecycle()
    val (_, name, all) = rememberPlaylists()?.find { it.first == id } ?: return
    val songs = remember(all, saved) { all.filter { saved[it.id]?.done == true } }
    val what = if (id == LIKED) "list" else "playlist"
    Page(
        name,
        "${if (songs.size < all.size) "${songs.size} of ${count(all.size, "song")}" else count(all.size, "song")} downloaded • ${length(songs.sumOf { it.duration })}",
        actions = { if (songs.isNotEmpty()) RemoveThese(songs) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            if (songs.isEmpty()) item { Message("Nothing from this $what is on this phone.", icon = R.drawable.ic_queue_music) }
            else item { PlayShuffle({ ui.player.play(songs) }, { ui.player.play(songs.shuffled()) }, Modifier.padding(16.dp)) }
            songs(songs)
            val missing = all.filter { saved[it.id]?.done != true }.distinctBy { it.id }
            if (missing.isNotEmpty()) item {
                MoreSongs(
                    missing.size, what, missing.count { saved[it.id]?.failed == false }, busy = false,
                    onDownload = { app.downloads.add(missing) },
                    onShowAll = { ui.open(if (id == LIKED) LikedRoute else PlaylistRoute(id)) },
                )
            }
        }
    }
}
