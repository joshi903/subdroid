package io.github.joshi903.subdroid.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.joshi903.subdroid.PlayerViewModel
import io.github.joshi903.subdroid.R
import io.github.joshi903.subdroid.Song
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable object HomeRoute
@Serializable object SearchRoute
@Serializable object LibraryRoute
@Serializable data class AlbumRoute(val id: String)
@Serializable data class ArtistRoute(val id: String)
@Serializable data class AlbumsRoute(val genre: String? = null)
@Serializable object ArtistsRoute
@Serializable object LikedRoute
@Serializable object HistoryRoute
@Serializable object DownloadsRoute
@Serializable data class PlaylistRoute(val id: Long)
@Serializable data class DownloadedAlbumRoute(val id: String)
@Serializable data class DownloadedPlaylistRoute(val id: Long)
@Serializable object SettingsRoute

/** What any screen may need: the player, navigation and the song menu. */
class Ui(val player: PlayerViewModel, private val nav: NavHostController, playerOpen: MutableState<Boolean>) {
    var menu by mutableStateOf<SongMenu?>(null)
    var addToPlaylist by mutableStateOf<List<Song>?>(null)
    var playerOpen by playerOpen
    var updating by mutableStateOf(false)

    fun open(route: Any) {
        playerOpen = false
        nav.navigate(route) { launchSingleTop = true }
    }

    fun back() {
        nav.popBackStack()
    }

    fun showMenu(song: Song, onRemove: (() -> Unit)? = null) {
        menu = SongMenu(song, onRemove)
    }
}

class SongMenu(val song: Song, val onRemove: (() -> Unit)?)

val LocalUi = staticCompositionLocalOf<Ui> { error("No Ui") }

private class Tab(val route: Any, val label: String, val icon: Int, val activeIcon: Int)

private val Tabs = listOf(
    Tab(HomeRoute, "Home", R.drawable.ic_home, R.drawable.ic_home_filled),
    Tab(SearchRoute, "Search", R.drawable.ic_search, R.drawable.ic_search_filled),
    Tab(LibraryRoute, "Library", R.drawable.ic_library_music, R.drawable.ic_library_music_filled),
)

@Composable
fun Shell() {
    val player = viewModel<PlayerViewModel>()
    val nav = rememberNavController()
    val playerOpen = rememberSaveable { mutableStateOf(false) } // survives rotation
    val ui = remember(player, nav) { Ui(player, nav, playerOpen) }
    val snackbar = remember { SnackbarHostState() }
    val entry by nav.currentBackStackEntryAsState()
    val selected = { tab: Tab -> entry?.destination?.hierarchy?.any { it.hasRoute(tab.route::class) } == true }
    val select = { tab: Tab ->
        nav.navigate(tab.route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
        // Keeps the tab's search text and scroll position, but closes the pages opened from it.
        nav.popBackStack(tab.route, inclusive = false)
    }
    LaunchedEffect(player) { for (message in player.messages) snackbar.showSnackbar(message) }
    val undo = remember { SnackbarHostState() }
    val closed = player.closed
    LaunchedEffect(closed) {
        if (closed == null) return@LaunchedEffect
        val answer = undo.showSnackbar("Player closed", "Undo", duration = SnackbarDuration.Long)
        if (answer == SnackbarResult.ActionPerformed) player.undoClose() else player.forgetClosed()
    }

    CompositionLocalProvider(LocalUi provides ui) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val medium = maxWidth >= 600.dp
            val expanded = maxWidth >= 1000.dp
            val hasSong = player.current != null
            Row {
                if (medium) WideNavigationRail(arrangement = Arrangement.Center) {
                    Tabs.forEach { tab ->
                        val on = selected(tab)
                        WideNavigationRailItem(
                            selected = on,
                            onClick = { select(tab) },
                            icon = { Icon(if (on) tab.activeIcon else tab.icon, null) },
                            label = { Text(tab.label) },
                            railExpanded = false,
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    val covered = !medium || (hasSong && !expanded)
                    Box(
                        Modifier.weight(1f).consumeWindowInsets(
                            if (covered) WindowInsets.navigationBars.only(WindowInsetsSides.Bottom) else WindowInsets(0),
                        ),
                    ) {
                        Screens(nav)
                        // Where the mini player was, so the thumb is already there.
                        SnackbarHost(undo, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) { Snackbar(it, shape = CircleShape) }
                    }
                    AnimatedVisibility(hasSong && !expanded) {
                        MiniPlayer(if (medium) Modifier.navigationBarsPadding() else Modifier) { ui.playerOpen = true }
                    }
                    if (!medium) ShortNavigationBar {
                        Tabs.forEach { tab ->
                            val on = selected(tab)
                            ShortNavigationBarItem(
                                selected = on,
                                onClick = { select(tab) },
                                icon = { Icon(if (on) tab.activeIcon else tab.icon, null) },
                                label = { Text(tab.label) },
                            )
                        }
                    }
                }
                if (expanded && hasSong) NowPlaying(Modifier.width(400.dp).fillMaxHeight(), onClose = null)
            }
            if (!expanded && hasSong) PlayerSheet(constraints.maxHeight.toFloat())
            // At the top, clear of the player controls and the mini player.
            SnackbarHost(snackbar, Modifier.align(Alignment.TopCenter).statusBarsPadding())
        }
        SongMenuSheet()
        AddToPlaylistSheet()
        UpdateSheet()
    }
}

/** Something dragged along one axis. A touch stops its animation, and every release starts one, so it can't get stuck halfway. */
class Drag(start: Float, private val scope: CoroutineScope, private val spec: FiniteAnimationSpec<Float>) {
    var offset by mutableFloatStateOf(start)
        private set
    private var settling: Job? = null

    fun moveTo(target: Float, min: Float = 0f) {
        settling?.cancel()
        offset = target.coerceAtLeast(min)
    }

    fun settle(target: Float, velocity: Float = 0f, then: () -> Unit = {}) {
        settling?.cancel()
        settling = scope.launch {
            animate(offset, target, velocity, spec) { value, _ -> offset = value }
            then()
        }
    }
}

/** The full player: opens over everything, follows a downward drag, and previews the back gesture. */
@Composable
private fun PlayerSheet(height: Float) {
    val ui = LocalUi.current
    val scope = rememberCoroutineScope()
    val spec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    val drag = remember { Drag(if (ui.playerOpen) 0f else height, scope, spec) }
    LaunchedEffect(ui.playerOpen, height) { drag.settle(if (ui.playerOpen) 0f else height) }
    if (!ui.playerOpen && drag.offset >= height) return

    PredictiveBackHandler(ui.playerOpen) { progress ->
        try {
            progress.collect { drag.moveTo(it.progress * height * 0.3f) }
            ui.playerOpen = false
        } catch (_: CancellationException) {
            drag.settle(0f)
        }
    }
    NowPlaying(
        Modifier
            .fillMaxSize()
            .offset { IntOffset(0, drag.offset.coerceAtLeast(0f).roundToInt()) }
            .draggable(
                rememberDraggableState { drag.moveTo(drag.offset + it) },
                Orientation.Vertical,
                onDragStopped = { velocity ->
                    ui.playerOpen = drag.offset <= height * 0.25f && velocity <= 1500f
                    drag.settle(if (ui.playerOpen) 0f else height, velocity)
                },
            ),
        onClose = { ui.playerOpen = false },
    )
}

@Composable
private fun Screens(nav: NavHostController) {
    val fade = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    val move = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    NavHost(
        nav,
        startDestination = HomeRoute,
        enterTransition = { fadeIn(fade) + scaleIn(move, 0.94f) },
        exitTransition = { fadeOut(fade) },
        popEnterTransition = { fadeIn(fade) },
        popExitTransition = { fadeOut(fade) + scaleOut(move, 0.94f) },
    ) {
        composable<HomeRoute> { HomeScreen() }
        composable<SearchRoute> { SearchScreen() }
        composable<LibraryRoute> { LibraryScreen() }
        composable<AlbumRoute> { AlbumScreen(it.toRoute<AlbumRoute>().id) }
        composable<ArtistRoute> { ArtistScreen(it.toRoute<ArtistRoute>().id) }
        composable<AlbumsRoute> { AlbumsScreen(it.toRoute<AlbumsRoute>().genre) }
        composable<ArtistsRoute> { ArtistsScreen() }
        composable<LikedRoute> { LikedScreen() }
        composable<HistoryRoute> { HistoryScreen() }
        composable<DownloadsRoute> { DownloadsScreen() }
        composable<PlaylistRoute> { PlaylistScreen(it.toRoute<PlaylistRoute>().id) }
        composable<DownloadedAlbumRoute> { DownloadedAlbumScreen(it.toRoute<DownloadedAlbumRoute>().id) }
        composable<DownloadedPlaylistRoute> { DownloadedPlaylistScreen(it.toRoute<DownloadedPlaylistRoute>().id) }
        composable<SettingsRoute> { SettingsScreen() }
    }
}

/** Swiping it down ends playback and empties the queue (which can be undone), left skips to the next song, right starts the song over or goes back. */
@Composable
private fun MiniPlayer(modifier: Modifier, onOpen: () -> Unit) {
    val player = LocalUi.current.player
    val song = player.current ?: return
    val scope = rememberCoroutineScope()
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val drag = remember { Drag(0f, scope, spec) }
    val sideways = remember { Drag(0f, scope, spec) }
    val haptics = LocalHapticFeedback.current
    val swipeDistance = with(LocalDensity.current) { 100.dp.toPx() }
    var height by remember { mutableIntStateOf(0) }
    CoverThemeColors(song.coverArt) {
        Surface(
            onClick = onOpen,
            modifier = modifier
                .onSizeChanged { height = it.height }
                .offset { IntOffset(sideways.offset.roundToInt(), drag.offset.roundToInt()) }
                .draggable(
                    rememberDraggableState { drag.moveTo(drag.offset + it) },
                    Orientation.Vertical,
                    onDragStopped = { velocity ->
                        if (drag.offset > height / 2 || velocity > 1500f) drag.settle(height.toFloat(), velocity, player::close) else drag.settle(0f, velocity)
                    },
                )
                .draggable(
                    // Without a next song, it doesn't move to the left.
                    rememberDraggableState { sideways.moveTo(sideways.offset + it, min = if (player.hasNext) Float.NEGATIVE_INFINITY else 0f) },
                    Orientation.Horizontal,
                    onDragStopped = {
                        if (abs(sideways.offset) > swipeDistance) {
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            if (sideways.offset < 0) player.next() else player.previous()
                        }
                        sideways.settle(0f)
                    },
                )
                .fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)
                .semantics {
                    contentDescription = "Now playing: ${song.title}, ${song.artist}. Open player"
                    dismiss("Stop and close") { player.close(); true }
                    customActions = listOf(CustomAccessibilityAction("Start over or previous song") { player.previous(); true })
                },
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Column {
                Row(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Cover(song.coverArt, Modifier.size(48.dp), MaterialShapes.Cookie9Sided.toShape())
                    Column(Modifier.weight(1f)) {
                        Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmallEmphasized)
                        Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                    FilledIconButton(
                        player::toggle,
                        shapes = IconButtonDefaults.shapes(),
                        colors = IconButtonDefaults.filledIconButtonColors(LocalContentColor.current, MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        Icon(if (player.isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow, if (player.isPlaying) "Pause" else "Play")
                    }
                    IconButton(player::next, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_skip_next, "Next song") }
                }
                val position = rememberPosition()
                LinearWavyProgressIndicator(
                    progress = { (position() / (song.duration * 1000f)).coerceIn(0f, 1f).takeUnless(Float::isNaN) ?: 0f },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 6.dp),
                    color = LocalContentColor.current,
                    trackColor = LocalContentColor.current.copy(alpha = 0.25f),
                    amplitude = { if (player.isPlaying) 1f else 0f },
                )
            }
        }
    }
}

/** Playback position in ms, refreshed while the app is on screen. */
@Composable
fun rememberPosition(): () -> Long {
    val player = LocalUi.current.player
    val lifecycle = LocalLifecycleOwner.current
    val position = produceState(0L, player.current, player.isPlaying) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = player.positionMs
                delay(250)
            }
        }
    }
    return { position.value }
}
