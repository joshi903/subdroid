package io.github.joshi903.subdroid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.joshi903.subdroid.Album
import io.github.joshi903.subdroid.Loader
import io.github.joshi903.subdroid.R
import io.github.joshi903.subdroid.app
import io.github.joshi903.subdroid.friendly
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@Composable
fun AlbumScreen(id: String) {
    val ui = LocalUi.current
    val api = app.api ?: return
    val loader = viewModel(key = "album-$id") { Loader {
        try {
            api.album(id).also { album ->
                if (app.downloads.songs.value.values.any { it.song.albumId == id }) app.downloads.setAlbumSize(id, album.song.size)
            }
        } catch (e: IOException) {
            // Offline, the downloaded part of the album is better than nothing.
            val songs = app.downloads.songs.value.values.filter { it.done && it.song.albumId == id }.map { it.song }.sortedWith(AlbumOrder)
            val first = songs.firstOrNull() ?: throw e
            Album(id, first.album, first.artist, first.artistId, first.coverArt, songs.size, songs.sumOf { it.duration }, song = songs)
        }
    } }
    val saved by app.store.savedAlbums.collectAsStateWithLifecycle()
    val album = loader.data
    CoverTheme(album?.coverArt) {
        val behavior = TopAppBarDefaults.pinnedScrollBehavior()
        Scaffold(
            Modifier.nestedScroll(behavior.nestedScrollConnection),
            topBar = {
                TopAppBar(
                    title = {},
                    navigationIcon = { BackButton(ui::back) },
                    actions = {
                        if (album != null) {
                            DownloadButton(album.song, "album")
                            IconButton({ ui.player.addToQueue(album.song) }, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_queue_music, "Add album to queue") }
                            IconButton({ ui.addToPlaylist = album.song }, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_playlist_add, "Add album to playlist") }
                            val isSaved = saved.any { it.id == id }
                            FilledTonalIconToggleButton(isSaved, { app.store.setSaved(album, it) }, shapes = IconButtonDefaults.toggleableShapes()) {
                                Icon(if (isSaved) R.drawable.ic_favorite_filled else R.drawable.ic_favorite, if (isSaved) "Remove album from library" else "Save album to library")
                            }
                        }
                    },
                    scrollBehavior = behavior,
                )
            },
        ) { padding ->
            Loaded(loader, Modifier.padding(padding)) { a ->
                val discs = remember(a) { a.song.map { it.discNumber }.distinct().size }
                LazyColumn(contentPadding = padding.plusSides(0.dp)) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Cover(a.coverArt, Modifier.widthIn(max = 300.dp).fillMaxWidth(0.72f).aspectRatio(1f), MaterialTheme.shapes.extraLarge, COVER_LARGE)
                            Text(a.name, Modifier.padding(top = 20.dp).semantics { heading() }, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmallEmphasized)
                            Text(
                                a.artist,
                                Modifier.clip(MaterialTheme.shapes.small).clickable(a.artistId != null) { ui.open(ArtistRoute(a.artistId!!)) }.padding(8.dp),
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.titleMediumEmphasized,
                            )
                            Text(
                                listOfNotNull(a.year.takeIf { it > 0 }?.toString(), count(a.song.size, "song"), length(a.duration)).joinToString(" • "),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            PlayShuffle({ ui.player.play(a.song) }, { ui.player.play(a.song.shuffled()) }, Modifier.widthIn(max = 480.dp).padding(vertical = 20.dp))
                        }
                    }
                    itemsIndexed(a.song) { i, song ->
                        val newDisc = discs > 1 && (i == 0 || a.song[i - 1].discNumber != song.discNumber)
                        if (newDisc) SectionTitle("Disc ${song.discNumber}")
                        // Each disc is its own rounded group.
                        val first = remember(a, i) { a.song.indexOfFirst { it.discNumber == song.discNumber } }
                        val size = remember(a, i) { a.song.count { it.discNumber == song.discNumber } }
                        SongRow(
                            song, i - first, size,
                            number = if (song.track > 0) "${song.track}" else "•",
                            supporting = listOfNotNull(song.artist.takeIf { it != a.artist && it.isNotEmpty() }, clock(song.duration)).joinToString(" • "),
                        ) { ui.player.play(a.song, i) }
                    }
                }
            }
        }
    }
}

@Composable
fun ArtistScreen(id: String) {
    val ui = LocalUi.current
    val api = app.api ?: return
    val loader = viewModel(key = "artist-$id") { Loader { api.artist(id) } }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    CoverTheme(loader.data?.coverArt) {
        val behavior = TopAppBarDefaults.pinnedScrollBehavior()
        Scaffold(
            Modifier.nestedScroll(behavior.nestedScrollConnection),
            topBar = { TopAppBar(title = {}, navigationIcon = { BackButton(ui::back) }, scrollBehavior = behavior) },
        ) { padding ->
            Loaded(loader, Modifier.padding(padding)) { artist ->
                LazyVerticalGrid(GridCells.Adaptive(156.dp), contentPadding = padding.plusSides(10.dp)) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(220.dp), contentAlignment = Alignment.Center) {
                                Spacer(Modifier.fillMaxSize().clip(MaterialShapes.SoftBurst.toShape()).background(MaterialTheme.colorScheme.tertiaryContainer))
                                Cover(artist.coverArt, Modifier.size(176.dp), MaterialShapes.Cookie12Sided.toShape(), 600)
                            }
                            Text(artist.name, Modifier.padding(top = 16.dp).semantics { heading() }, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineMediumEmphasized)
                            Text(count(artist.album.size, "album"), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                            Button(
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        try {
                                            // Some artists have over a hundred albums, so mix from ten random ones.
                                            val songs = coroutineScope {
                                                artist.album.shuffled().take(10).map { async { api.album(it.id).song } }.awaitAll()
                                            }.flatten()
                                            ui.player.play(songs.shuffled())
                                        } catch (e: Exception) {
                                            ui.player.messages.trySend(e.friendly())
                                        } finally {
                                            busy = false
                                        }
                                    }
                                },
                                shapes = ButtonDefaults.shapesFor(ButtonDefaults.MediumContainerHeight),
                                modifier = Modifier.padding(vertical = 20.dp),
                                enabled = !busy && artist.album.isNotEmpty(),
                                contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MediumContainerHeight),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(R.drawable.ic_shuffle, null)
                                    Text("Shuffle artist", style = MaterialTheme.typography.titleMediumEmphasized)
                                }
                            }
                        }
                    }
                    items(artist.album, key = { it.id }) { AlbumTile(it) }
                }
            }
        }
    }
}
