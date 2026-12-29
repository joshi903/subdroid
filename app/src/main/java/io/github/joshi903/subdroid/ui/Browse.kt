package io.github.joshi903.subdroid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.joshi903.subdroid.Album
import io.github.joshi903.subdroid.Artist
import io.github.joshi903.subdroid.ArtistIndex
import io.github.joshi903.subdroid.Genre
import io.github.joshi903.subdroid.Loader
import io.github.joshi903.subdroid.PAGE
import io.github.joshi903.subdroid.Pager
import io.github.joshi903.subdroid.R
import io.github.joshi903.subdroid.Song
import io.github.joshi903.subdroid.app
import io.github.joshi903.subdroid.friendly
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Fetches random songs from the whole server or one genre and plays them. */
@Composable
private fun rememberShuffle(genre: String? = null): Pair<Boolean, () -> Unit> {
    val player = LocalUi.current.player
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    return busy to {
        if (!busy) scope.launch {
            busy = true
            try {
                player.play(app.api!!.randomSongs(100, genre))
            } catch (e: Exception) {
                player.messages.trySend(e.friendly())
            } finally {
                busy = false
            }
        }
    }
}

// --- Home ---

@Composable
fun HomeScreen() {
    val ui = LocalUi.current
    val api = app.api ?: return
    val genres = viewModel(key = "genres") { Loader { api.genres() } }
    val newest = viewModel(key = "newest") { Loader { api.albums("newest", 12) } }
    val popular = viewModel(key = "frequent") { Loader { api.albums("frequent", 5) } }
    val random = viewModel(key = "random") { Loader { api.albums("random", 12) } }
    val recent by app.store.recent.collectAsStateWithLifecycle()
    val recentAlbums = remember(recent) { recent.filter { it.albumId != null }.distinctBy { it.albumId }.take(12) }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Subdroid", Modifier.weight(1f), style = MaterialTheme.typography.headlineMediumEmphasized)
                IconButton({ ui.open(SettingsRoute) }, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_settings, "Settings") }
            }
        }
        item { UpdateCard(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) }
        item { ShuffleEverything() }
        item { genres.data?.let { GenreShapes(it.take(8)) } }
        if (recentAlbums.isNotEmpty()) {
            item { SectionTitle("Jump back in") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 14.dp)) {
                    items(recentAlbums, key = { it.albumId!! }) { song ->
                        AlbumTile(Album(song.albumId!!, song.album, song.artist, coverArt = song.coverArt), Modifier.width(144.dp))
                    }
                }
            }
        }
        item {
            SectionTitle("New on the server") {
                IconButton({ ui.open(AlbumsRoute()) }, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_chevron_right, "All albums") }
            }
        }
        item { Loaded(newest) { NewestCarousel(it) } }
        item { SectionTitle("Most played by everyone") }
        item { Loaded(popular) { Chart(it) } }
        item {
            SectionTitle("Something random") {
                IconButton(random::load, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_refresh, "Show other albums") }
            }
        }
        item {
            Loaded(random) { albums ->
                LazyRow(contentPadding = PaddingValues(horizontal = 14.dp)) {
                    items(albums, key = { it.id }) { AlbumTile(it, Modifier.width(168.dp).animateItem()) }
                }
            }
        }
    }
}

@Composable
private fun ShuffleEverything() {
    val api = app.api ?: return
    val tracks = viewModel(key = "tracks") { Loader { api.trackCount() ?: 0 } }
    val (busy, shuffle) = rememberShuffle()
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = shuffle,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.primaryContainer,
    ) {
        Box {
            // Bigger than the card on purpose; the card clips it and keeps its own height.
            Box(Modifier.matchParentSize().wrapContentSize(Alignment.CenterEnd, unbounded = true)) {
                Sonar("dive", spinning = true, colors.primary.copy(alpha = 0.14f), Modifier.offset(x = 70.dp).size(260.dp))
            }
            Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Shuffle everything", style = MaterialTheme.typography.headlineMediumEmphasized)
                    val n = tracks.data ?: 0
                    Text(if (n > 0) "A random mix from ${count(n, "track")}" else "A random mix from the whole server", style = MaterialTheme.typography.bodyLarge)
                }
                Box(Modifier.size(88.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(colors.primary), contentAlignment = Alignment.Center) {
                    if (busy) LoadingIndicator(color = colors.onPrimary)
                    else androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_shuffle), null, Modifier.size(36.dp), tint = colors.onPrimary)
                }
            }
        }
    }
}

private val GenreForms = listOf(
    MaterialShapes.PixelCircle, MaterialShapes.Clover4Leaf, MaterialShapes.Gem, MaterialShapes.Sunny,
    MaterialShapes.Puffy, MaterialShapes.Cookie6Sided, MaterialShapes.Flower, MaterialShapes.Pentagon,
)

@Composable
private fun GenreShapes(genres: List<Genre>) {
    val ui = LocalUi.current
    val c = MaterialTheme.colorScheme
    val tones = listOf(c.tertiaryContainer to c.onTertiaryContainer, c.secondaryContainer to c.onSecondaryContainer, c.surfaceContainerHighest to c.onSurface)
    LazyRow(Modifier.padding(top = 20.dp), contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        itemsIndexed(genres) { i, genre ->
            val (container, content) = tones[i % tones.size]
            Column(
                Modifier.width(96.dp).clip(MaterialTheme.shapes.large).clickable { ui.open(AlbumsRoute(genre.value)) }.padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(72.dp).clip(GenreForms[i % GenreForms.size].toShape()).background(container), contentAlignment = Alignment.Center) {
                    Text(genre.value.take(1).uppercase(), style = MaterialTheme.typography.headlineMediumEmphasized, color = content)
                }
                Text(genre.value, Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp), maxLines = 2, minLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun NewestCarousel(albums: List<Album>) {
    val ui = LocalUi.current
    HorizontalMultiBrowseCarousel(
        state = rememberCarouselState { albums.size },
        preferredItemWidth = 220.dp,
        itemSpacing = 8.dp,
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = Modifier.fillMaxWidth().height(220.dp),
    ) { i ->
        val album = albums[i]
        Box(
            Modifier.fillMaxSize().maskClip(MaterialTheme.shapes.extraLarge).clickable { ui.open(AlbumRoute(album.id)) }
                .semantics(mergeDescendants = true) { contentDescription = "${album.name} by ${album.artist}" },
        ) {
            Cover(album.coverArt, Modifier.fillMaxSize(), size = 600, shape = androidx.compose.ui.graphics.RectangleShape)
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .graphicsLayer {
                        // Narrow items would cut their titles, so those fade out as the item shrinks.
                        val info = carouselItemDrawInfo
                        translationX = info.maskRect.left
                        alpha = ((info.size - info.minSize) / (info.maxSize - info.minSize)).takeUnless(Float::isNaN)?.let { (it * 2 - 1).coerceIn(0f, 1f) } ?: 1f
                    }
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                    .padding(start = 16.dp, end = 16.dp, top = 40.dp, bottom = 14.dp),
            ) {
                Text(album.name, color = Color.White, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMediumEmphasized)
                Text(album.artist, color = Color.White, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** A ranking, so the numbers do the talking. */
@Composable
private fun Chart(albums: List<Album>) {
    val ui = LocalUi.current
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        albums.forEachIndexed { i, album ->
            SegmentedListItem(
                onClick = { ui.open(AlbumRoute(album.id)) },
                shapes = ListItemDefaults.segmentedShapes(i, albums.size),
                leadingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}", Modifier.width(36.dp), style = MaterialTheme.typography.headlineMediumEmphasized, color = MaterialTheme.colorScheme.tertiary)
                        Cover(album.coverArt, Modifier.size(56.dp))
                    }
                },
                supportingContent = { Text(album.artist, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            ) { Text(album.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMediumEmphasized) }
        }
    }
}

// --- Search ---

private enum class Kind { Songs, Albums, Artists }

@Composable
fun SearchScreen() {
    val focus = LocalFocusManager.current
    var text by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(Kind.Songs) }
    LaunchedEffect(text) {
        if (text.isNotBlank()) delay(350)
        query = text.trim()
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            placeholder = { Text("Songs, albums, artists") },
            leadingIcon = { Icon(R.drawable.ic_search, null) },
            trailingIcon = { if (text.isNotEmpty()) IconButton({ text = "" }) { Icon(R.drawable.ic_close, "Clear search") } },
            singleLine = true,
            shape = CircleShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
        if (query.isEmpty()) BrowseList() else {
            Choice(Kind.entries, kind, { it.name }, Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) { kind = it }
            Results(query, kind)
        }
    }
}

@Composable
private fun BrowseList() {
    val ui = LocalUi.current
    val api = app.api ?: return
    val genres = viewModel(key = "genres") { Loader { api.genres() } }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                NavItem("All albums", null, R.drawable.ic_album, 0, 2) { ui.open(AlbumsRoute()) }
                NavItem("All artists", null, R.drawable.ic_artist, 1, 2) { ui.open(ArtistsRoute) }
            }
        }
        item { SectionTitle("Genres") }
        item {
            Loaded(genres) { all ->
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    all.take(60).forEach { g -> SuggestionChip({ ui.open(AlbumsRoute(g.value)) }, { Text(g.value) }, shape = CircleShape) }
                }
            }
        }
    }
}

@Composable
fun NavItem(title: String, supporting: String?, icon: Int, index: Int, count: Int, onClick: () -> Unit) = SegmentedListItem(
    onClick = onClick,
    shapes = ListItemDefaults.segmentedShapes(index, count),
    leadingContent = { Icon(icon, null) },
    trailingContent = { Icon(R.drawable.ic_chevron_right, null) },
    supportingContent = supporting?.let { { Text(it) } },
) { Text(title, style = MaterialTheme.typography.titleMediumEmphasized) }

@Composable
private fun Results(query: String, kind: Kind) {
    val ui = LocalUi.current
    val api = app.api ?: return
    val focus = LocalFocusManager.current
    val state = rememberSaveable(query, kind, saver = LazyListState.Saver) { LazyListState() }
    LaunchedEffect(state.isScrollInProgress) { if (state.isScrollInProgress) focus.clearFocus() }
    val empty = "Nothing found for “$query”"
    when (kind) {
        Kind.Songs -> {
            val pager = viewModel(key = "search-songs-$query") { Pager<Song>({ it.id }) { api.searchSongs(query, it) } }
            LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 24.dp)) {
                itemsIndexed(pager.items, key = { _, it -> it.id }) { i, song ->
                    SongRow(song, i, pager.items.size, supporting = "${song.artist} • ${song.album}") { ui.player.play(pager.items.toList(), i) }
                }
                item { PagerFooter(pager, empty) }
            }
        }
        Kind.Albums -> {
            val pager = viewModel(key = "search-albums-$query") { Pager<Album>({ it.id }) { api.searchAlbums(query, it) } }
            LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 24.dp)) {
                itemsIndexed(pager.items, key = { _, it -> it.id }) { i, album ->
                    SegmentedListItem(
                        onClick = { ui.open(AlbumRoute(album.id)) },
                        shapes = ListItemDefaults.segmentedShapes(i, pager.items.size),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 1.dp),
                        leadingContent = { Cover(album.coverArt, Modifier.size(64.dp)) },
                        supportingContent = { Text(album.artist, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    ) { Text(album.name, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
                item { PagerFooter(pager, empty) }
            }
        }
        Kind.Artists -> {
            val pager = viewModel(key = "search-artists-$query") { Pager<Artist>({ it.id }) { api.searchArtists(query, it) } }
            LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 24.dp)) {
                itemsIndexed(pager.items, key = { _, it -> it.id }) { i, artist -> ArtistRow(artist, i, pager.items.size) }
                item { PagerFooter(pager, empty) }
            }
        }
    }
}

@Composable
private fun ArtistRow(artist: Artist, index: Int, count: Int) {
    val ui = LocalUi.current
    SegmentedListItem(
        onClick = { ui.open(ArtistRoute(artist.id)) },
        shapes = ListItemDefaults.segmentedShapes(index, count),
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 1.dp),
        leadingContent = {
            Box(Modifier.size(48.dp).clip(MaterialShapes.Cookie7Sided.toShape()).background(MaterialTheme.colorScheme.tertiaryContainer), contentAlignment = Alignment.Center) {
                Text(artist.name.take(1).uppercase(), style = MaterialTheme.typography.titleLargeEmphasized, color = MaterialTheme.colorScheme.onTertiaryContainer)
            }
        },
        supportingContent = if (artist.albumCount > 0) ({ Text(count(artist.albumCount, "album")) }) else null,
    ) { Text(artist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

// --- Full lists ---

private enum class Sort(val label: String, val type: String) {
    New("Newest", "newest"), Popular("Popular", "frequent"), Name("A–Z", "alphabeticalByName")
}

@Composable
fun AlbumsScreen(genre: String?) {
    val api = app.api ?: return
    var sort by rememberSaveable { mutableStateOf(Sort.New) }
    // The server sorts by genre or by date, not both, so a genre has one order.
    val type = if (genre != null) "byGenre" else sort.type
    val pager = viewModel(key = "albums-$type-$genre") { Pager<Album>({ it.id }) { api.albums(type, PAGE, it, genre) } }
    val (busy, shuffle) = rememberShuffle(genre)
    Page(genre ?: "All albums") { padding ->
        LazyVerticalGrid(GridCells.Adaptive(156.dp), contentPadding = padding.plusSides(10.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.padding(6.dp).padding(bottom = 10.dp)) {
                    if (genre == null) Choice(Sort.entries, sort, { it.label }) { sort = it }
                    else Button(shuffle, shapes = ButtonDefaults.shapesFor(ButtonDefaults.MediumContainerHeight), modifier = Modifier.fillMaxWidth().height(ButtonDefaults.MediumContainerHeight), enabled = !busy) {
                        Icon(R.drawable.ic_shuffle, null)
                        Text("Shuffle this genre", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMediumEmphasized)
                    }
                }
            }
            items(pager.items, key = { it.id }) { AlbumTile(it) }
            item(span = { GridItemSpan(maxLineSpan) }) { PagerFooter(pager, "No albums here") }
        }
    }
}

@Composable
fun ArtistsScreen() {
    val api = app.api ?: return
    val artists = viewModel(key = "artists") { Loader { api.artists() } }
    Page("All artists") { padding ->
        Loaded(artists, Modifier.padding(padding)) { index: List<ArtistIndex> ->
            LazyColumn(contentPadding = padding) {
                index.forEach { group ->
                    stickyHeader(key = "header-${group.name}") {
                        Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 24.dp, vertical = 8.dp)) {
                            Text(group.name, style = MaterialTheme.typography.titleLargeEmphasized, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    itemsIndexed(group.artist) { i, artist -> ArtistRow(artist, i, group.artist.size) }
                }
            }
        }
    }
}

@Composable
fun PaddingValues.plusSides(side: androidx.compose.ui.unit.Dp): PaddingValues {
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    return PaddingValues(
        start = calculateLeftPadding(direction) + side,
        end = calculateRightPadding(direction) + side,
        top = calculateTopPadding(),
        bottom = calculateBottomPadding() + 24.dp,
    )
}
