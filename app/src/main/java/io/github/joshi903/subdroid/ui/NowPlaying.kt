package io.github.joshi903.subdroid.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import io.github.joshi903.subdroid.R
import io.github.joshi903.subdroid.SONG_START_MS
import io.github.joshi903.subdroid.Song
import io.github.joshi903.subdroid.app
import io.github.joshi903.subdroid.endlessFrom
import kotlin.math.abs

/** [onClose] is null when the player is a permanent side pane on large screens. */
@Composable
fun NowPlaying(modifier: Modifier, onClose: (() -> Unit)?) {
    val song = LocalUi.current.player.current ?: return
    var showQueue by rememberSaveable { mutableStateOf(false) }
    CoverThemeColors(song.coverArt) {
        androidx.compose.material3.Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainer) {
            BoxWithConstraints(Modifier.safeDrawingPadding()) {
                val stage: @Composable (Modifier) -> Unit = { m -> Stage(song, showQueue, m) }
                val controls: @Composable (Modifier) -> Unit = { m -> Controls(song, showQueue, { showQueue = !showQueue }, m) }
                if (maxWidth > maxHeight) Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (onClose != null) CloseButton(onClose)
                    stage(Modifier.weight(1f).fillMaxHeight())
                    controls(Modifier.weight(1f))
                } else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (onClose != null) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) { CloseButton(onClose) }
                    stage(Modifier.weight(1f).fillMaxWidth())
                    controls(Modifier.widthIn(max = 520.dp))
                }
            }
        }
    }
}

@Composable
private fun CloseButton(onClose: () -> Unit) =
    IconButton(onClose, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_keyboard_arrow_down, "Close player") }

/** The cover with its turning shape, or the queue. */
@Composable
private fun Stage(song: Song, showQueue: Boolean, modifier: Modifier) {
    val player = LocalUi.current.player
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    AnimatedContent(showQueue, modifier, transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) }, label = "stage") { queue ->
        if (queue) QueueList() else Box(Modifier.fillMaxSize().clipToBounds().padding(12.dp), contentAlignment = Alignment.Center) {
            val scale by animateFloatAsState(if (player.isPlaying) 1f else 0.9f, MaterialTheme.motionScheme.slowSpatialSpec(), label = "cover")
            Box(Modifier.fillMaxSize().aspectRatio(1f, matchHeightConstraintsFirst = false), contentAlignment = Alignment.Center) {
                Sonar(
                    song.id, player.isPlaying, MaterialTheme.colorScheme.tertiaryContainer,
                    Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale },
                )
                SwipeableCovers(song) { scale }
            }
        }
    }
}

/** Swiping left brings in the next song's cover. Right starts the song over, or goes back during its first 5 seconds. */
@Composable
private fun SwipeableCovers(song: Song, scale: () -> Float) {
    val player = LocalUi.current.player
    val scope = rememberCoroutineScope()
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val drag = remember { Drag(0f, scope, spec) }
    val haptics = LocalHapticFeedback.current
    val swipeDistance = with(LocalDensity.current) { 100.dp.toPx() }
    val gap = with(LocalDensity.current) { 48.dp.toPx() }
    var width by remember { mutableFloatStateOf(0f) }
    // What waits on the left: the song before this one, or this one again. Decided when the finger comes down.
    var goesBack by remember { mutableStateOf(false) }
    // After starting over, the cover that leaves to the right is still this song's.
    var startedOver by remember { mutableStateOf(false) }

    val before = player.queue.getOrNull(player.before)
    val after = player.queue.getOrNull(player.after)
    val covers = buildList {
        if (goesBack && before != null) add(Triple(-1, player.before, before)) else if (!startedOver) add(Triple(-1, AGAIN, song))
        add(Triple(0, player.index, song))
        if (startedOver) add(Triple(1, AGAIN, song)) else if (after != null) add(Triple(1, player.after, after))
    }
    Box(
        Modifier.fillMaxSize().onSizeChanged { width = it.width + gap }.draggable(
            rememberDraggableState { drag.moveTo(drag.offset + it, min = if (player.hasNext) Float.NEGATIVE_INFINITY else 0f) },
            Orientation.Horizontal,
            onDragStarted = {
                goesBack = player.before >= 0 && player.positionMs <= SONG_START_MS
                startedOver = false
            },
            onDragStopped = { velocity ->
                // The song changes at once. Its cover is already under the finger and only has to settle.
                if (abs(drag.offset) > swipeDistance) {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    val next = drag.offset < 0
                    when {
                        next -> player.next()
                        goesBack -> player.previousSong()
                        else -> player.seek(0)
                    }
                    startedOver = !next && !goesBack
                    goesBack = next
                    drag.moveTo(drag.offset + if (next) width else -width, min = Float.NEGATIVE_INFINITY)
                }
                drag.settle(0f, velocity) { startedOver = false }
            },
        ),
        contentAlignment = Alignment.Center,
    ) {
        covers.forEach { (side, place, shown) ->
            // Each cover keeps its picture while it moves over, so nothing loads or flashes on the way.
            key(place) {
                Cover(
                    shown.coverArt,
                    Modifier.fillMaxSize(0.7f).graphicsLayer {
                        translationX = drag.offset + side * width
                        alpha = if (side == 0 || drag.offset * side < 0f) 1f else 0f
                        scaleX = scale()
                        scaleY = scale()
                    },
                    MaterialTheme.shapes.extraLarge,
                    COVER_LARGE,
                )
            }
        }
    }
}

private const val AGAIN = -1

@Composable
private fun QueueList() {
    val player = LocalUi.current.player
    val state = rememberLazyListState(initialFirstVisibleItemIndex = player.index.coerceAtLeast(0))
    val queue = player.queue
    val from = endlessFrom(queue.size, player.index) { queue[it].suggested }
    val chosen = remember(queue, from) { queue.take(from) }
    val upcoming = remember(queue, from) { queue.drop(from).keyed() }
    val endless by app.prefs.endless.collectAsStateWithLifecycle()
    ReorderableSongs(
        chosen, player::move, Modifier.fillMaxSize(), state, PaddingValues(vertical = 8.dp),
        footer = {
            item("endless") {
                val seed = chosen.findLast { !it.suggested } ?: chosen.lastOrNull()
                // Without a connection, the songs come from the downloads, whatever their genre.
                val genre = seed?.genre?.takeIf { g -> upcoming.isEmpty() || upcoming.any { it.second.genre == g } }
                EndlessPlay(
                    endless,
                    when {
                        player.repeatMode != Player.REPEAT_MODE_OFF -> "Waits while repeat is on"
                        !endless -> "The music stops after the last song"
                        genre != null -> "More $genre when the queue ends"
                        else -> "Similar songs when the queue ends"
                    },
                    Modifier.animateItem(),
                )
            }
            itemsIndexed(upcoming, key = { _, it -> "endless-${it.first}" }) { i, (_, song) ->
                val remove = { player.remove(from + i) }
                SongRow(
                    song, i, upcoming.size, Modifier.animateItem(), onRemove = remove,
                    trailing = { IconButton(remove, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_close, "Remove ${song.title}") } },
                ) { player.jumpTo(from + i) }
            }
        },
    ) { i, count, song, handle ->
        SongRow(song, i, count, trailing = handle, onRemove = { player.remove(i) }) { player.jumpTo(i) }
    }
}

@Composable
private fun EndlessPlay(on: Boolean, text: String, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.padding(horizontal = 12.dp, vertical = 12.dp).fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(c.tertiaryContainer)
            .toggleable(on, role = Role.Switch, onValueChange = app.prefs::setEndless).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text("Endless play", color = c.onTertiaryContainer, style = MaterialTheme.typography.titleMediumEmphasized)
            Text(text, color = c.onTertiaryContainer, style = MaterialTheme.typography.bodyMedium)
        }
        Switch(on, null, colors = SwitchDefaults.colors(checkedTrackColor = c.onTertiaryContainer, checkedThumbColor = c.tertiaryContainer))
    }
}

@Composable
private fun Controls(song: Song, showQueue: Boolean, onQueue: () -> Unit, modifier: Modifier) {
    val ui = LocalUi.current
    val player = ui.player
    val haptics = LocalHapticFeedback.current
    val liked by app.store.liked.collectAsStateWithLifecycle()
    val isLiked = liked.any { it.id == song.id }
    Column(modifier.padding(horizontal = 24.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(song.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineSmallEmphasized)
                Text(
                    song.artist,
                    Modifier.clip(MaterialTheme.shapes.small).clickable(song.artistId != null) { ui.open(ArtistRoute(song.artistId!!)) }.padding(vertical = 4.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalIconToggleButton(
                isLiked,
                {
                    haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                    app.store.setLiked(song, it)
                },
                shapes = IconButtonDefaults.toggleableShapes(),
                modifier = Modifier.size(IconButtonDefaults.mediumContainerSize()),
            ) { Icon(if (isLiked) R.drawable.ic_favorite_filled else R.drawable.ic_favorite, if (isLiked) "Unlike" else "Like") }
        }

        SeekBar(song)
        Transport()

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            IconButton(player::shuffleUpcoming, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_shuffle, "Shuffle what's next") }
            FilledTonalIconToggleButton(player.repeatMode != Player.REPEAT_MODE_OFF, { player.cycleRepeat() }, shapes = IconButtonDefaults.toggleableShapes()) {
                when (player.repeatMode) {
                    Player.REPEAT_MODE_ONE -> Icon(R.drawable.ic_repeat_one, "Repeating this song")
                    Player.REPEAT_MODE_ALL -> Icon(R.drawable.ic_repeat, "Repeating the queue")
                    else -> Icon(R.drawable.ic_repeat, "Repeat is off")
                }
            }
            FilledTonalIconToggleButton(showQueue, { onQueue() }, shapes = IconButtonDefaults.toggleableShapes()) { Icon(R.drawable.ic_queue_music, "Queue") }
            IconButton({ ui.showMenu(song) }, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_more_vert, "More options") }
        }
    }
}

/** The wave runs while music plays and settles flat when it stops. */
@Composable
private fun SeekBar(song: Song) {
    val player = LocalUi.current.player
    val position = rememberPosition()
    val total = song.duration * 1000f
    var dragging by remember(song.id) { mutableStateOf<Float?>(null) }
    val fraction = dragging ?: if (total > 0) (position() / total).coerceIn(0f, 1f) else 0f
    val state = remember { SliderState() }
    SideEffect { state.value = fraction }
    // Hold the thumb where it was dropped until the player reports the new position.
    LaunchedEffect(position()) { if (!state.isDragging) dragging = null }
    val shown = clock((fraction * song.duration).toInt())
    Column {
        Slider(
            state = state,
            onValueChange = { dragging = it },
            onValueChangeFinished = { dragging?.let { player.seek((it * total).toLong()) } },
            enabled = total > 0,
            modifier = Modifier.semantics {
                contentDescription = "Song position"
                stateDescription = "$shown of ${clock(song.duration)}"
            },
            track = {
                LinearWavyProgressIndicator(
                    progress = { it.value },
                    modifier = Modifier.fillMaxWidth().height(20.dp),
                    amplitude = { if (player.isPlaying && !player.isBuffering) 1f else 0f },
                    trackColor = MaterialTheme.colorScheme.secondaryContainer,
                    wavelength = 40.dp,
                    waveSpeed = 20.dp,
                )
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(shown, style = MaterialTheme.typography.labelMediumEmphasized)
            Text(clock(song.duration), style = MaterialTheme.typography.labelMediumEmphasized)
        }
    }
}

/** Pressing one button squeezes its neighbors; play morphs from round to square. */
@Composable
private fun Transport() {
    val player = LocalUi.current.player
    val previous = remember { MutableInteractionSource() }
    val play = remember { MutableInteractionSource() }
    val next = remember { MutableInteractionSource() }
    ButtonGroup(overflowIndicator = {}, modifier = Modifier.fillMaxWidth().height(96.dp), verticalAlignment = Alignment.CenterVertically) {
        customItem({
            FilledTonalIconButton(player::previous, shapes = IconButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(80.dp).animateWidth(previous), interactionSource = previous) {
                Icon(painterResource(R.drawable.ic_skip_previous), "Previous song", Modifier.size(32.dp))
            }
        }, {})
        customItem({
            FilledIconButton(
                player::toggle,
                shapes = IconButtonDefaults.shapes(
                    shape = if (player.isPlaying) MaterialTheme.shapes.extraLarge else androidx.compose.foundation.shape.RoundedCornerShape(50),
                    pressedShape = MaterialTheme.shapes.medium,
                ),
                modifier = Modifier.weight(1.6f).height(96.dp).animateWidth(play),
                interactionSource = play,
            ) {
                if (player.isBuffering) LoadingIndicator(color = MaterialTheme.colorScheme.onPrimary)
                else Icon(painterResource(if (player.isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow), if (player.isPlaying) "Pause" else "Play", Modifier.size(44.dp))
            }
        }, {})
        customItem({
            FilledTonalIconButton(player::next, shapes = IconButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(80.dp).animateWidth(next), interactionSource = next) {
                Icon(painterResource(R.drawable.ic_skip_next), "Next song", Modifier.size(32.dp))
            }
        }, {})
    }
}
