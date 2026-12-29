package io.github.joshi903.subdroid.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.joshi903.subdroid.Quality
import io.github.joshi903.subdroid.R
import io.github.joshi903.subdroid.app
import io.github.joshi903.subdroid.friendly
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ConnectScreen() {
    val scope = rememberCoroutineScope()
    var server by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val connect: () -> Unit = {
        scope.launch {
            busy = true
            error = null
            try {
                app.signIn(server, user, password)
            } catch (e: Exception) {
                error = e.friendly()
            }
            busy = false
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Sonar("connect", spinning = true, MaterialTheme.colorScheme.primaryContainer, Modifier.size(420.dp).offset(x = 120.dp, y = (-90).dp))
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).widthIn(max = 480.dp).fillMaxWidth().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Image(painterResource(R.drawable.ic_launcher_monochrome), null, Modifier.size(220.dp).offset(x = (-67).dp), colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary))
            Text("Dive into the music", style = MaterialTheme.typography.displaySmallEmphasized)
            Text(
                "Subdroid plays the music on your Subsonic server, such as Navidrome or Gonic. Sign in to start listening.",
                Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(server, { server = it }, Modifier.fillMaxWidth(), label = { Text("Server") }, placeholder = { Text("music.example.com") }, singleLine = true, shape = MaterialTheme.shapes.large, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next))
            OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text("Username") }, singleLine = true, shape = MaterialTheme.shapes.large, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true, shape = MaterialTheme.shapes.large, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            val height = ButtonDefaults.LargeContainerHeight
            Button(connect, shapes = ButtonDefaults.shapesFor(height), modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(height), enabled = !busy && server.isNotBlank() && user.isNotBlank()) {
                if (busy) LoadingIndicator() else Text("Connect", style = MaterialTheme.typography.headlineSmallEmphasized)
            }
        }
    }
}

@Composable
fun SettingsScreen() {
    val ui = LocalUi.current
    val scope = rememberCoroutineScope()
    val wifi by app.prefs.wifiQuality.collectAsStateWithLifecycle()
    val mobile by app.prefs.mobileQuality.collectAsStateWithLifecycle()
    val download by app.prefs.downloadQuality.collectAsStateWithLifecycle()
    var cached by remember { mutableStateOf(app.audioCache.cacheSpace) }
    var clearing by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    Page("Settings") { padding ->
        Column(Modifier.verticalScroll(rememberScrollState()).padding(padding).padding(bottom = 24.dp)) {
            SectionTitle("Sound quality")
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("On Wi-Fi", style = MaterialTheme.typography.titleMediumEmphasized)
                Choice(Quality.entries, wifi, { it.label }) { app.prefs.setQuality(false, it) }
                Text("On mobile data", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMediumEmphasized)
                Choice(Quality.entries, mobile, { it.label }) { app.prefs.setQuality(true, it) }
                Text("For downloads", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMediumEmphasized)
                Choice(Quality.entries, download, { it.label }) { app.prefs.setDownloadQuality(it) }
                Body("Original is the file as it is, often FLAC at around 25 MB per song. The numbers are MP3 in kbps; 320 needs about 8 MB per song and 192 about 5 MB. Changes apply from the next song or download.")
            }
            SectionTitle("Playback and downloads")
            val stopOnClose by app.prefs.stopOnClose.collectAsStateWithLifecycle()
            val evenVolume by app.prefs.evenVolume.collectAsStateWithLifecycle()
            val mobileDownloads by app.prefs.mobileDownloads.collectAsStateWithLifecycle()
            val endless by app.prefs.endless.collectAsStateWithLifecycle()
            val undoClose by app.prefs.undoClose.collectAsStateWithLifecycle()
            Setting("Endless play", "When the queue ends, similar songs from the server keep playing. Without a connection, your downloads do.", endless, 0, 5, app.prefs::setEndless)
            Setting("Even volume between songs", "Turns loud songs down and quiet ones up. Works best for songs with loudness data. The others are turned down by a typical amount.", evenVolume, 1, 5, app.prefs::setEvenVolume)
            Setting("Stop music when the app is closed", "Swiping Subdroid away from recent apps ends playback. Your queue and position are kept.", stopOnClose, 2, 5, app.prefs::setStopOnClose)
            Setting("Undo after closing the player", "Swiping the player away shows a short message that can bring it back.", undoClose, 3, 5, app.prefs::setUndoClose)
            Setting("Download on mobile data", "When this is off, downloads wait for Wi-Fi.", mobileDownloads, 4, 5, app.prefs::setMobileDownloads)
            SectionTitle("Updates")
            UpdateStatus(Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp))
            val lookForUpdates by app.prefs.lookForUpdates.collectAsStateWithLifecycle()
            Setting("Look for updates", "Asks GitHub once a day. Nothing is installed without your OK.", lookForUpdates, 0, 1, app.prefs::setLookForUpdates)
            SectionTitle("On this phone")
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Body("Likes, playlists, saved albums, history and the queue are stored only here. Subdroid never sends them to the server.")
                FilledTonalButton(
                    {
                        scope.launch {
                            withContext(Dispatchers.IO) { app.audioCache.run { keys.toList().forEach(::removeResource) } }
                            cached = app.audioCache.cacheSpace
                        }
                    },
                    shapes = ButtonDefaults.shapes(), enabled = cached > 0,
                ) { Text("Clear cached music (${cached / 1_000_000} MB)") }
                FilledTonalButton({ clearing = true }, shapes = ButtonDefaults.shapes()) { Text("Clear listening history") }
            }
            SectionTitle("Server")
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                app.api?.session?.let { Body("${it.server}\nSigned in as ${it.user}") }
                OutlinedButton({ leaving = true }, shapes = ButtonDefaults.shapes()) { Text("Disconnect") }
            }
        }
    }
    if (clearing) ConfirmDialog("Clear listening history?", "This removes recent songs and play counts from this phone.", "Clear", { clearing = false }) { app.store.clearHistory() }
    if (leaving) ConfirmDialog("Disconnect?", "Your likes, playlists and downloads stay on this phone.", "Disconnect", { leaving = false }) {
        ui.player.stop()
        app.signOut()
    }
}

/** One of [count] switches in a group. */
@Composable
private fun Setting(title: String, text: String, on: Boolean, index: Int, count: Int, onChange: (Boolean) -> Unit) = SegmentedListItem(
    checked = on,
    onCheckedChange = onChange,
    shapes = ListItemDefaults.segmentedShapes(index, count),
    modifier = Modifier.padding(horizontal = 12.dp, vertical = 1.dp),
    supportingContent = { Text(text) },
    trailingContent = { Switch(on, onCheckedChange = null) },
) { Text(title) }

@Composable
private fun Body(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
