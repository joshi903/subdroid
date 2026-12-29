package io.github.joshi903.subdroid.ui

import android.graphics.Matrix as AndroidMatrix
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toPath
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.joshi903.subdroid.Album
import io.github.joshi903.subdroid.Loader
import io.github.joshi903.subdroid.Pager
import io.github.joshi903.subdroid.R
import io.github.joshi903.subdroid.Song
import io.github.joshi903.subdroid.app
import io.github.joshi903.subdroid.moved

const val COVER_SMALL = 300
const val COVER_LARGE = 900

@Composable
fun Icon(@DrawableRes id: Int, description: String?, modifier: Modifier = Modifier) =
    Icon(painterResource(id), description, modifier)

@Composable
fun Cover(id: String?, modifier: Modifier = Modifier, shape: Shape = MaterialTheme.shapes.medium, size: Int = COVER_SMALL) {
    Box(
        modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Icon(R.drawable.ic_album, null, Modifier.fillMaxSize(0.4f), )
        if (id != null) AsyncImage(
            model = remember(id, size) { app.downloads.cover(id) ?: app.api?.session?.cover(id, size) },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

fun clock(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun length(seconds: Int): String =
    if (seconds >= 3600) "${seconds / 3600} h ${seconds / 60 % 60} min" else "${(seconds / 60).coerceAtLeast(1)} min"

fun count(n: Int, noun: String) = "%,d %s%s".format(n, noun, if (n == 1) "" else "s")

// --- Shapes that move ---

private val SonarShapes = listOf(
    MaterialShapes.SoftBurst, MaterialShapes.Cookie12Sided, MaterialShapes.Clover8Leaf, MaterialShapes.Sunny,
    MaterialShapes.PixelCircle, MaterialShapes.Flower, MaterialShapes.Cookie7Sided, MaterialShapes.Puffy,
)

/** Every song gets its own shape; it turns while the music plays and morphs when the song changes. */
@Composable
fun Sonar(seed: String, spinning: Boolean, color: Color, modifier: Modifier = Modifier) {
    val target = SonarShapes[Math.floorMod(seed.hashCode(), SonarShapes.size)]
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    val progress = remember { Animatable(1f) }
    val spec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(target) {
        if (target === to) return@LaunchedEffect
        from = to
        to = target
        progress.snapTo(0f)
        progress.animateTo(1f, spec)
    }
    val morph = remember(from, to) { Morph(from.normalizedToUnit(), to.normalizedToUnit()) }
    val angle = rememberSpin(spinning)
    val path = remember { Path() }
    Spacer(
        modifier.graphicsLayer { rotationZ = angle.value }.drawBehind {
            morph.toPath(progress.value, path)
            path.transform(Matrix().apply { scale(size.width, size.height) })
            drawPath(path, color)
        },
    )
}

private fun RoundedPolygon.normalizedToUnit() = normalized()

/** Keeps its angle when paused, instead of jumping back to zero. */
@Composable
private fun rememberSpin(spinning: Boolean): androidx.compose.runtime.State<Float> {
    val angle = remember { mutableFloatStateOf(0f) }
    val still = LocalReduceMotion.current
    LaunchedEffect(spinning, still) {
        if (!spinning || still) return@LaunchedEffect
        var last = androidx.compose.runtime.withFrameNanos { it }
        while (true) androidx.compose.runtime.withFrameNanos { now ->
            angle.floatValue = (angle.floatValue + (now - last) / 1e9f * 9f) % 360f
            last = now
        }
    }
    return angle
}

/** Three bouncing bars marking the song that's playing. */
@Composable
fun PlayingBars(playing: Boolean, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val moving = playing && !LocalReduceMotion.current
    val phase = if (moving) {
        rememberInfiniteTransition(label = "bars")
            .animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "bars").value
    } else 0.1f
    Spacer(
        modifier.size(20.dp).drawBehind {
            val w = size.width / 5
            repeat(3) { i ->
                val h = size.height * (0.55f + 0.4f * kotlin.math.sin((phase + i * 0.33f) * 2 * Math.PI).toFloat())
                drawRoundRect(
                    color,
                    topLeft = androidx.compose.ui.geometry.Offset(i * 2 * w, size.height - h),
                    size = androidx.compose.ui.geometry.Size(w, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2),
                )
            }
        },
    )
}

// --- Loading, errors, empty states ---

@Composable
fun Message(text: String, modifier: Modifier = Modifier, icon: Int = R.drawable.ic_cloud_off, action: String? = null, onAction: () -> Unit = {}) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            Modifier.size(96.dp).clip(MaterialShapes.Ghostish.toShape()).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) { Icon(painterResource(icon), null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer) }
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        if (action != null) Button(onAction, shapes = ButtonDefaults.shapes()) { Text(action) }
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
    LoadingIndicator(Modifier.size(56.dp))
}

/** Shows [content] once loaded, and a retry button when loading fails. */
@Composable
fun <T : Any> Loaded(loader: Loader<T>, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    val data = loader.data
    val error = loader.error
    when {
        data != null -> content(data)
        error != null -> Message(error, modifier, action = "Try again", onAction = loader::load)
        else -> Loading(modifier)
    }
}

@Composable
fun PagerFooter(pager: Pager<*>, empty: String) {
    val error = pager.error
    when {
        error != null -> Message(error, action = "Try again", onAction = pager::more)
        pager.done && pager.items.isEmpty() -> Message(empty, icon = R.drawable.ic_search)
        !pager.done -> {
            LaunchedEffect(pager.items.size) { pager.more() }
            Loading()
        }
    }
}

// --- Layout pieces ---

@Composable
fun Page(title: String, subtitle: String? = null, actions: @Composable () -> Unit = {}, content: @Composable (PaddingValues) -> Unit) {
    val ui = LocalUi.current
    val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        Modifier.nestedScroll(behavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = LocalTextStyle.current.loud()) },
                subtitle = subtitle?.let { { Text(it) } },
                navigationIcon = { BackButton(ui::back) },
                actions = { actions() },
                scrollBehavior = behavior,
            )
        },
        content = content,
    )
}

@Composable
fun BackButton(onClick: () -> Unit) = IconButton(onClick, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_arrow_back, "Back") }

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 28.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLargeEmphasized)
        action()
    }
}

/** One choice out of a few, as a connected button group. */
@Composable
fun <T> Choice(options: List<T>, selected: T, label: (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, option ->
            ToggleButton(
                checked = option == selected,
                onCheckedChange = { onSelect(option) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) { Text(label(option), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
fun PlayShuffle(onPlay: () -> Unit, onShuffle: () -> Unit, modifier: Modifier = Modifier) {
    val height = ButtonDefaults.MediumContainerHeight
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onPlay, shapes = ButtonDefaults.shapesFor(height), modifier = Modifier.weight(1f).height(height), contentPadding = PaddingValues(12.dp)) {
            Icon(R.drawable.ic_play_arrow, null)
            Text("Play", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMediumEmphasized)
        }
        FilledTonalButton(onShuffle, shapes = ButtonDefaults.shapesFor(height), modifier = Modifier.weight(1f).height(height), contentPadding = PaddingValues(12.dp)) {
            Icon(R.drawable.ic_shuffle, null)
            Text("Shuffle", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMediumEmphasized)
        }
    }
}

/** Downloads [songs], shows how far that is, and removes them again. [what] names them for screen readers. */
@Composable
fun DownloadButton(songs: List<Song>, what: String) {
    val ui = LocalUi.current
    val saved by app.downloads.songs.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf(false) }
    val states = songs.map { saved[it.id] }
    val done = states.count { it?.done == true }
    when {
        songs.isEmpty() -> return
        done == songs.size -> IconButton({ removing = true }, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_download_done, "Remove $what from downloads") }
        states.all { it != null && !it.failed } -> IconButton({ ui.open(DownloadsRoute) }, shapes = IconButtonDefaults.shapes(), modifier = Modifier.semantics { contentDescription = "Downloading $what, $done of ${songs.size}" }) {
            CircularWavyProgressIndicator({ done / songs.size.toFloat() }, Modifier.size(28.dp))
        }
        else -> IconButton({ app.downloads.add(songs) }, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_download, "Download $what") }
    }
    if (removing) ConfirmDialog("Remove from downloads?", "This frees the space on this phone. You can still stream the music.", "Remove", { removing = false }) {
        app.downloads.remove(songs.map { it.id })
    }
}

@Composable
fun AlbumTile(album: Album, modifier: Modifier = Modifier, route: Any = AlbumRoute(album.id), status: @Composable () -> Unit = {}) {
    val ui = LocalUi.current
    Column(
        modifier.clip(MaterialTheme.shapes.large).clickable { ui.open(route) }.padding(6.dp),
    ) {
        Cover(album.coverArt, Modifier.fillMaxWidth().aspectRatio(1f), MaterialTheme.shapes.large)
        Text(album.name, Modifier.padding(top = 8.dp, start = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmallEmphasized)
        Text(album.artist, Modifier.padding(start = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        status()
    }
}

/** A song in a list. [index] and [count] shape the group's corners. */
@Composable
fun SongRow(
    song: Song,
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    number: String? = null,
    supporting: String = song.artist,
    onRemove: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    current: Boolean = LocalUi.current.player.current?.id == song.id,
    onClick: () -> Unit,
) {
    val ui = LocalUi.current
    val saved by app.downloads.songs.collectAsStateWithLifecycle()
    val downloaded = saved[song.id]?.done == true
    SegmentedListItem(
        selected = current,
        onClick = onClick,
        onLongClick = { ui.showMenu(song, onRemove) },
        shapes = ListItemDefaults.segmentedShapes(index, count),
        modifier = modifier.padding(horizontal = 12.dp, vertical = 1.dp),
        leadingContent = {
            Box(Modifier.size(if (number == null) 48.dp else 32.dp), contentAlignment = Alignment.Center) {
                when {
                    number == null -> Cover(song.coverArt, Modifier.fillMaxSize(), RoundedCornerShape(12.dp))
                    current -> PlayingBars(ui.player.isPlaying)
                    else -> Text(number, style = MaterialTheme.typography.labelLarge)
                }
            }
        },
        supportingContent = if (supporting.isEmpty() && !downloaded) null else ({
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (downloaded) Icon(R.drawable.ic_download_done, "Downloaded", Modifier.size(16.dp))
                Text(supporting, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }),
        trailingContent = trailing ?: {
            IconButton({ ui.showMenu(song, onRemove) }, shapes = IconButtonDefaults.shapes()) {
                Icon(R.drawable.ic_more_vert, "More options for ${song.title}")
            }
        },
    ) {
        Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = if (current) MaterialTheme.typography.bodyLargeEmphasized else MaterialTheme.typography.bodyLarge)
    }
}

fun LazyListScope.songs(songs: List<Song>, onRemove: ((Int) -> Unit)? = null, supporting: (Int) -> String = { songs[it].artist }) =
    itemsIndexed(songs) { i, song ->
        val ui = LocalUi.current
        SongRow(song, i, songs.size, supporting = supporting(i), onRemove = onRemove?.let { { it(i) } }) { ui.player.play(songs, i) }
    }

/** The same song may appear twice, so this numbers the repeats to get unique keys. */
fun List<Song>.keyed(): List<Pair<String, Song>> {
    val seen = HashMap<String, Int>()
    return map { "${it.id}#${seen.merge(it.id, 1, Int::plus)}" to it }
}

/** A song list that can be reordered by its drag handles, or by accessibility actions. */
@Composable
fun ReorderableSongs(
    songs: List<Song>,
    onMove: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(),
    header: (LazyListScope.() -> Unit)? = null,
    footer: (LazyListScope.() -> Unit)? = null,
    row: @Composable LazyItemScope.(index: Int, count: Int, song: Song, handle: @Composable () -> Unit) -> Unit,
) {
    val keyed = remember(songs) { songs.keyed() }
    var list by remember(keyed) { mutableStateOf(keyed) }
    var dragged by remember(keyed) { mutableStateOf<String?>(null) }
    var start by remember { mutableIntStateOf(0) }
    var offset by remember { mutableFloatStateOf(0f) }
    val move by rememberUpdatedState(onMove)

    LazyColumn(modifier, state, contentPadding) {
        header?.invoke(this)
        itemsIndexed(list, key = { _, it -> it.first }) { i, (key, song) ->
            val handle: @Composable () -> Unit = {
                Box(
                    Modifier.size(48.dp).pointerInput(key, keyed) {
                        detectDragGestures(
                            onDragStart = {
                                dragged = key
                                offset = 0f
                                start = list.indexOfFirst { it.first == key }
                            },
                            onDragCancel = { dragged = null; list = keyed },
                            onDragEnd = {
                                val end = list.indexOfFirst { it.first == key }
                                dragged = null
                                if (end != start) move(start, end)
                            },
                        ) { change, amount ->
                            change.consume()
                            offset += amount.y
                            val visible = state.layoutInfo.visibleItemsInfo
                            val self = visible.find { it.key == key } ?: return@detectDragGestures
                            val middle = self.offset + offset + self.size / 2
                            val over = visible.find { it.key != key && middle.toInt() in it.offset..it.offset + it.size }
                            val to = list.indexOfFirst { it.first == over?.key }
                            if (over != null && to >= 0) {
                                list = list.moved(list.indexOfFirst { it.first == key }, to)
                                offset += self.offset - over.offset
                            }
                        }
                    },
                    contentAlignment = Alignment.Center,
                ) { Icon(R.drawable.ic_drag_handle, null) }
            }
            Box(
                (if (dragged == key) Modifier.zIndex(1f).graphicsLayer { translationY = offset } else Modifier.animateItem())
                    .semantics {
                        customActions = listOfNotNull(
                            if (i > 0) CustomAccessibilityAction("Move up") { move(i, i - 1); true } else null,
                            if (i < list.lastIndex) CustomAccessibilityAction("Move down") { move(i, i + 1); true } else null,
                        )
                    },
            ) { row(i, list.size, song, handle) }
        }
        footer?.invoke(this)
    }
}
