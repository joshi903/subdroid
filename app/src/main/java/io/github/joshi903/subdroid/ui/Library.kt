package io.github.joshi903.subdroid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.joshi903.subdroid.NORMAL_VOLUME
import io.github.joshi903.subdroid.R
import io.github.joshi903.subdroid.Song
import io.github.joshi903.subdroid.app
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun LibraryScreen() {
    val ui = LocalUi.current
    val liked by app.store.liked.collectAsStateWithLifecycle()
    val playlists by app.store.playlists.collectAsStateWithLifecycle()
    val albums by app.store.savedAlbums.collectAsStateWithLifecycle()
    val recent by app.store.recent.collectAsStateWithLifecycle()
    val downloads by app.downloads.songs.collectAsStateWithLifecycle()
    val c = MaterialTheme.colorScheme
    var naming by remember { mutableStateOf(false) }

    LazyVerticalGrid(
        GridCells.Adaptive(156.dp),
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 24.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Library", Modifier.padding(horizontal = 10.dp, vertical = 16.dp), style = MaterialTheme.typography.headlineMediumEmphasized)
        }
        item {
            LibraryCard("Liked songs", count(liked.size, "song"), R.drawable.ic_favorite_filled, c.tertiaryContainer, c.onTertiaryContainer) { ui.open(LikedRoute) }
        }
        item {
            LibraryCard("History", if (recent.isEmpty()) "Nothing yet" else "Recent and most played", R.drawable.ic_history, c.secondaryContainer, c.onSecondaryContainer) { ui.open(HistoryRoute) }
        }
        item(span = { GridItemSpan(if (maxLineSpan == 2) 2 else 1) }) {
            LibraryCard("Downloads", if (downloads.isEmpty()) "Listen without a connection" else count(downloads.values.count { it.done }, "song"), R.drawable.ic_download, c.primaryContainer, c.onPrimaryContainer) { ui.open(DownloadsRoute) }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            SectionTitle("Playlists", Modifier.offset(x = (-10).dp)) {
                IconButton({ naming = true }, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_add, "New playlist") }
            }
        }
        if (playlists.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Hint("Collect songs from different soundtracks in one list. Playlists stay on this phone.")
        }
        items(playlists, key = { "playlist-${it.id}" }) { p ->
            Column(Modifier.clip(MaterialTheme.shapes.large).clickable { ui.open(PlaylistRoute(p.id)) }.padding(6.dp)) {
                Mosaic(p.covers, Modifier.fillMaxWidth().aspectRatio(1f))
                Text(p.name, Modifier.padding(top = 8.dp, start = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmallEmphasized)
                Text(count(p.count, "song"), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Saved albums", Modifier.offset(x = (-10).dp)) }
        if (albums.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Hint("Tap the heart on an album to keep it here.") }
        items(albums, key = { it.id }) { AlbumTile(it) }
    }
    if (naming) NameDialog("New playlist", "", "Create", { naming = false }) { app.store.createPlaylist(it, emptyList()) }
}

@Composable
private fun Hint(text: String) =
    Text(text, Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun LibraryCard(title: String, subtitle: String, icon: Int, container: Color, content: Color, onClick: () -> Unit) {
    Surface(onClick, Modifier.padding(6.dp), shape = MaterialTheme.shapes.extraLarge, color = container, contentColor = content) {
        Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.padding(bottom = 16.dp).size(48.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(content), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(icon), null, tint = container)
            }
            Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Up to four covers in one square. */
@Composable
private fun Mosaic(covers: List<String>, modifier: Modifier = Modifier) {
    Box(modifier.clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        when {
            covers.isEmpty() -> Icon(R.drawable.ic_queue_music, null, Modifier.size(48.dp))
            covers.size < 4 -> Cover(covers[0], Modifier.fillMaxSize(), RectangleShape)
            else -> Column {
                covers.chunked(2).forEach { pair ->
                    Row(Modifier.weight(1f)) { pair.forEach { Cover(it, Modifier.weight(1f).fillMaxSize(), RectangleShape) } }
                }
            }
        }
    }
}

@Composable
fun LikedScreen() {
    val ui = LocalUi.current
    val liked by app.store.liked.collectAsStateWithLifecycle()
    Page(
        "Liked songs",
        if (liked.isEmpty()) null else "${count(liked.size, "song")} • ${length(liked.sumOf { it.duration })}",
        actions = { DownloadButton(liked, "liked songs") },
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            if (liked.isEmpty()) item { Message("Songs you like show up here. Tap the heart in the player.", icon = R.drawable.ic_favorite) }
            else item { PlayShuffle({ ui.player.play(liked) }, { ui.player.play(liked.shuffled()) }, Modifier.padding(16.dp)) }
            songs(liked)
        }
    }
}

/** Songs of an album stay together and in order. */
val AlbumOrder = compareBy<Song>({ it.album }, { it.albumId }, { it.discNumber }, { it.track })

@Composable
fun DownloadsScreen() {
    val ui = LocalUi.current
    val saved by app.downloads.songs.collectAsStateWithLifecycle()
    val (done, open) = remember(saved) { saved.values.partition { it.done }.let { (a, b) -> a.map { it.song }.sortedWith(AlbumOrder) to b.map { it.song }.sortedWith(AlbumOrder) } }
    val status by produceState(emptyMap<String, String>(), saved) {
        while (open.isNotEmpty()) {
            value = app.downloads.status()
            delay(1000)
        }
    }
    val size by produceState(0L, saved) { value = withContext(Dispatchers.IO) { app.downloads.size } }
    var removing by remember { mutableStateOf(false) }
    Page(
        "Downloads",
        if (saved.isEmpty()) null else "${count(done.size, "song")} • ${size / 1_000_000} MB",
        actions = {
            if (saved.isNotEmpty()) IconButton({ removing = true }, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_delete, "Remove all downloads") }
        },
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            if (saved.isEmpty()) item { Message("Tap the download button on an album, a playlist or your liked songs to hear them without a connection.", icon = R.drawable.ic_download) }
            if (done.isNotEmpty()) item { PlayShuffle({ ui.player.play(done) }, { ui.player.play(done.shuffled()) }, Modifier.padding(16.dp)) }
            if (open.isNotEmpty()) {
                item {
                    SectionTitle("On the way") {
                        if (saved.values.any { it.failed }) TextButton({ app.downloads.add(open) }, shapes = ButtonDefaults.shapes()) { Text("Try again") }
                    }
                }
                songs(open) { status[open[it].id].orEmpty() }
                if (done.isNotEmpty()) item { SectionTitle("Ready") }
            }
            songs(done)
        }
    }
    if (removing) ConfirmDialog("Remove all downloads?", "This frees the space on this phone. You can still stream the music.", "Remove", { removing = false }) {
        app.downloads.remove(saved.keys)
    }
}

private enum class HistoryTab(val label: String) { Recent("Recent"), Most("Most played") }

@Composable
fun HistoryScreen() {
    val recent by app.store.recent.collectAsStateWithLifecycle()
    val most by app.store.mostPlayed.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(HistoryTab.Recent) }
    Page("History") { padding ->
        LazyColumn(contentPadding = padding) {
            item { Choice(HistoryTab.entries, tab, { it.label }, Modifier.padding(16.dp)) { tab = it } }
            when {
                recent.isEmpty() -> item { Message("Songs you listen to show up here. Your history stays on this phone.", icon = R.drawable.ic_history) }
                tab == HistoryTab.Recent -> songs(recent)
                else -> songs(most.map { it.song }) { "${count(most[it].plays, "play")} • ${most[it].song.artist}" }
            }
        }
    }
}

@Composable
fun PlaylistScreen(id: Long) {
    val ui = LocalUi.current
    val playlists by app.store.playlists.collectAsStateWithLifecycle()
    val version by app.store.playlistVersion.collectAsStateWithLifecycle()
    val songs by produceState<List<Song>?>(null, id, version) { value = withContext(Dispatchers.IO) { app.store.playlistSongs(id) } }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val info = playlists.find { it.id == id }
    val list = songs ?: return
    Page(
        info?.name ?: "Playlist",
        if (list.isEmpty()) null else "${count(list.size, "song")} • ${length(list.sumOf { it.duration })}",
        actions = {
            Row {
                DownloadButton(list, "playlist")
                IconButton({ renaming = true }, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_edit, "Rename playlist") }
                IconButton({ deleting = true }, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_delete, "Delete playlist") }
            }
        },
    ) { padding ->
        ReorderableSongs(
            list,
            onMove = { from, to -> app.store.movePlaylistSong(id, from, to) },
            contentPadding = padding,
            header = {
                if (list.isEmpty()) item { Message("This playlist is empty. Open a song's menu and choose “Add to playlist”.", icon = R.drawable.ic_queue_music) }
                else item { PlayShuffle({ ui.player.play(list) }, { ui.player.play(list.shuffled()) }, Modifier.padding(16.dp)) }
            },
        ) { i, count, song, handle ->
            SongRow(song, i, count, trailing = handle, onRemove = { app.store.removeFromPlaylist(id, i) }) { ui.player.play(list, i) }
        }
    }
    if (renaming) NameDialog("Rename playlist", info?.name.orEmpty(), "Rename", { renaming = false }) { app.store.renamePlaylist(id, it) }
    if (deleting) ConfirmDialog("Delete “${info?.name}”?", "The playlist is only stored on this phone, so this can't be undone.", "Delete", { deleting = false }) {
        app.store.deletePlaylist(id)
        ui.back()
    }
}

// --- Dialogs and sheets ---

@Composable
fun ConfirmDialog(title: String, text: String, action: String, onClose: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { Button({ onClose(); onConfirm() }, shapes = ButtonDefaults.shapes()) { Text(action) } },
    dismissButton = { TextButton(onClose, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
)

@Composable
fun NameDialog(title: String, initial: String, action: String, onClose: () -> Unit, onName: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, Modifier.focusRequester(focus), label = { Text("Name") }, singleLine = true) },
        confirmButton = {
            Button({ onClose(); onName(name.trim()) }, shapes = ButtonDefaults.shapes(), enabled = name.isNotBlank()) { Text(action) }
        },
        dismissButton = { TextButton(onClose, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
    )
}

@Composable
private fun SheetRow(text: String, icon: Int, onClick: () -> Unit) = ListItem(
    onClick = onClick,
    leadingContent = { Icon(icon, null) },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
) { Text(text) }

@Composable
fun SongMenuSheet() {
    val ui = LocalUi.current
    val menu = ui.menu ?: return
    val song = menu.song
    val liked by app.store.liked.collectAsStateWithLifecycle()
    val isLiked = liked.any { it.id == song.id }
    val pick = { action: () -> Unit -> { ui.menu = null; action() } }
    val downloads by app.downloads.songs.collectAsStateWithLifecycle()
    val download = downloads[song.id]
    ModalBottomSheet({ ui.menu = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Row(Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Cover(song.coverArt, Modifier.size(64.dp))
                Column {
                    Text(song.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMediumEmphasized)
                    Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            VolumeSlider(Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp))
            SheetRow(if (isLiked) "Unlike" else "Like", if (isLiked) R.drawable.ic_favorite_filled else R.drawable.ic_favorite, pick { app.store.setLiked(song, !isLiked) })
            SheetRow("Play next", R.drawable.ic_playlist_play, pick { ui.player.playNext(song) })
            SheetRow("Add to queue", R.drawable.ic_queue_music, pick { ui.player.addToQueue(listOf(song)) })
            SheetRow("Add to playlist", R.drawable.ic_playlist_add, pick { ui.addToPlaylist = listOf(song) })
            when {
                download == null -> SheetRow("Download", R.drawable.ic_download, pick { app.downloads.add(listOf(song)) })
                download.failed -> SheetRow("Try to download again", R.drawable.ic_download, pick { app.downloads.add(listOf(song)) })
                else -> SheetRow(if (download.done) "Remove download" else "Cancel download", R.drawable.ic_download_done, pick { app.downloads.remove(listOf(song.id)) })
            }
            song.albumId?.let { SheetRow("Go to album", R.drawable.ic_album, pick { ui.open(AlbumRoute(it)) }) }
            song.artistId?.let { SheetRow("Go to artist", R.drawable.ic_artist, pick { ui.open(ArtistRoute(it)) }) }
            menu.onRemove?.let { SheetRow("Remove from this list", R.drawable.ic_playlist_remove, pick(it)) }
        }
    }
}

/** The app's own volume, on top of the phone's. */
@Composable
private fun VolumeSlider(modifier: Modifier) {
    val volume by app.prefs.volume.collectAsStateWithLifecycle()
    val percent = "${(volume * 100).roundToInt()}%"
    val mute = painterResource(if (volume == 0f) R.drawable.ic_volume_off else R.drawable.ic_volume_up)
    val onActive = MaterialTheme.colorScheme.onPrimary
    val onInactive = MaterialTheme.colorScheme.onSecondaryContainer
    Column(modifier) {
        Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Volume in Subdroid", Modifier.weight(1f), style = MaterialTheme.typography.titleSmallEmphasized)
            Text(percent, style = MaterialTheme.typography.titleSmallEmphasized.copy(fontFeatureSettings = "tnum"))
        }
        val touch = remember { MutableInteractionSource() }
        val state = remember { SliderState() }
        SideEffect { state.value = volume }
        Slider(
            state = state,
            onValueChange = { app.prefs.setVolume(if (abs(it - NORMAL_VOLUME) < 0.01f) NORMAL_VOLUME else it) }, // easy to find again
            modifier = Modifier.semantics {
                contentDescription = "Volume in Subdroid"
                stateDescription = percent
            },
            interactionSource = touch,
            thumb = { SliderDefaults.Thumb(touch, thumbSize = DpSize(4.dp, 68.dp)) },
            track = {
                SliderDefaults.Track(
                    it,
                    trackCornerSize = 16.dp,
                    modifier = Modifier.height(56.dp).drawWithContent {
                        drawContent()
                        // The icon sits in the filled part and moves over to the empty part when there's no room left.
                        val icon = 24.dp.toPx()
                        val margin = 16.dp.toPx()
                        val filled = size.width * state.value
                        // Marks the normal volume, unless the handle is there.
                        if (abs(state.value - NORMAL_VOLUME) > 0.03f) drawCircle(if (state.value > NORMAL_VOLUME) onActive else onInactive, 2.dp.toPx())
                        val fits = filled > icon + margin * 2
                        translate(if (fits) margin else filled + margin, (size.height - icon) / 2) {
                            with(mute) { draw(Size(icon, icon), colorFilter = ColorFilter.tint(if (fits) onActive else onInactive)) }
                        }
                    },
                )
            },
        )
    }
}

@Composable
fun AddToPlaylistSheet() {
    val ui = LocalUi.current
    val songs = ui.addToPlaylist ?: return
    val playlists by app.store.playlists.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    fun done(name: String) {
        ui.addToPlaylist = null
        ui.player.messages.trySend("Added to $name")
    }
    if (naming) NameDialog("New playlist", "", "Create", { naming = false }) {
        app.store.createPlaylist(it, songs)
        done(it)
    } else ModalBottomSheet({ ui.addToPlaylist = null }) {
        Text("Add to playlist", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLargeEmphasized)
        LazyColumn(Modifier.navigationBarsPadding()) {
            item { SheetRow("New playlist", R.drawable.ic_add) { naming = true } }
            items(playlists, key = { it.id }) { p ->
                SheetRow("${p.name} (${p.count})", R.drawable.ic_queue_music) {
                    app.store.addToPlaylist(p.id, songs)
                    done(p.name)
                }
            }
        }
    }
}
