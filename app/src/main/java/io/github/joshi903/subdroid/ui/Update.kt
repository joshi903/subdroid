package io.github.joshi903.subdroid.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.joshi903.subdroid.R
import io.github.joshi903.subdroid.app
import io.github.joshi903.subdroid.friendly
import kotlinx.coroutines.launch

private fun megabytes(bytes: Long) = "%.1f".format(bytes / 1e6)

/** On the home screen while there's a new version the user hasn't waved away. */
@Composable
fun UpdateCard(modifier: Modifier) {
    val ui = LocalUi.current
    val release by app.updates.release.collectAsStateWithLifecycle()
    val dismissed by app.updates.dismissed.collectAsStateWithLifecycle()
    val wanted by app.prefs.lookForUpdates.collectAsStateWithLifecycle()
    val c = MaterialTheme.colorScheme
    // Keeps its text while it folds away.
    val version = remember { mutableStateOf("") }.apply { release?.let { value = it.version } }.value
    AnimatedVisibility(wanted && release != null && release?.version != dismissed) {
        Surface({ ui.updating = true }, modifier, shape = MaterialTheme.shapes.extraLarge, color = c.tertiaryContainer) {
            Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Badge(R.drawable.ic_download, c.onTertiaryContainer, c.tertiaryContainer)
                Column(Modifier.weight(1f)) {
                    Text("Subdroid $version", style = MaterialTheme.typography.titleMediumEmphasized)
                    Text("See what's new", style = MaterialTheme.typography.bodyMedium)
                }
                IconButton({ app.updates.dismiss(version) }, shapes = IconButtonDefaults.shapes()) { Icon(R.drawable.ic_close, "Not now") }
            }
        }
    }
}

@Composable
private fun Badge(icon: Int, container: Color, content: Color) =
    Box(Modifier.size(48.dp).clip(MaterialShapes.SoftBurst.toShape()).background(container), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, tint = content)
    }

/** In the settings: which version this is, and whether there's a newer one. */
@Composable
fun UpdateStatus(modifier: Modifier) {
    val ui = LocalUi.current
    val scope = rememberCoroutineScope()
    val release by app.updates.release.collectAsStateWithLifecycle()
    val checked by app.updates.checked.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val c = MaterialTheme.colorScheme
    val height = ButtonDefaults.MinHeight
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = c.primaryContainer) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Badge(if (release != null) R.drawable.ic_download else if (checked && error == null) R.drawable.ic_download_done else R.drawable.ic_refresh, c.primary, c.onPrimary)
            Column(Modifier.weight(1f)) {
                Text("Subdroid ${app.updates.installed}", style = MaterialTheme.typography.titleMediumEmphasized)
                Text(
                    error ?: release?.let { "${it.version} is ready" } ?: if (checked) "Up to date" else "Not checked yet",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (release != null) Button({ ui.updating = true }, shapes = ButtonDefaults.shapes()) { Text("See what's new") }
            else Button(
                {
                    scope.launch {
                        busy = true
                        error = null
                        try {
                            app.updates.check()
                        } catch (e: Exception) {
                            error = e.friendly()
                        } finally {
                            busy = false
                        }
                    }
                },
                shapes = ButtonDefaults.shapes(), enabled = !busy,
            ) { if (busy) LoadingIndicator(Modifier.size(height / 2)) else Text("Check") }
        }
    }
}

/** What's new, then the download. After that, Android asks whether to install it. */
@Composable
fun UpdateSheet() {
    val ui = LocalUi.current
    if (!ui.updating) return
    val newest by app.updates.release.collectAsStateWithLifecycle()
    val release = newest ?: return
    val progress by app.updates.progress.collectAsStateWithLifecycle()
    val error by app.updates.error.collectAsStateWithLifecycle()
    val total = release.apk?.size ?: 0
    val arrived = progress
    val c = MaterialTheme.colorScheme
    ModalBottomSheet({ ui.updating = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(152.dp), contentAlignment = Alignment.Center) {
                Sonar("update", spinning = arrived != null, c.tertiaryContainer, Modifier.fillMaxSize())
                Text(release.version, color = c.onTertiaryContainer, maxLines = 1, style = MaterialTheme.typography.headlineMediumEmphasized)
            }
            Text(
                if (arrived == null) "What's new" else "Getting ${release.version}",
                Modifier.padding(top = 16.dp).semantics { heading() },
                textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmallEmphasized,
            )
            Text(
                if (arrived == null) "You have ${app.updates.installed} • ${megabytes(total)} MB" else "Android will then ask if you want to update.",
                Modifier.padding(top = 4.dp, bottom = 20.dp),
                textAlign = TextAlign.Center, color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
            )
            val height = ButtonDefaults.MediumContainerHeight
            val label = MaterialTheme.typography.titleMediumEmphasized
            if (arrived == null) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    release.notes.forEach { note ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("•", style = MaterialTheme.typography.bodyLarge)
                            Text(note, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                error?.let { Text(it, Modifier.padding(top = 20.dp), color = c.error, style = MaterialTheme.typography.bodyMedium) }
                Row(Modifier.padding(top = 24.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton({ ui.updating = false }, shapes = ButtonDefaults.shapesFor(height), modifier = Modifier.weight(1f).height(height)) { Text("Later", style = label) }
                    Button({ app.updates.install(release) }, shapes = ButtonDefaults.shapesFor(height), modifier = Modifier.weight(1.6f).height(height)) { Text("Update", style = label) }
                }
            } else {
                val part = if (total > 0) (arrived / total.toFloat()).coerceIn(0f, 1f) else 0f
                LinearWavyProgressIndicator({ part }, Modifier.fillMaxWidth())
                Row(Modifier.padding(top = 8.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${(part * 100).toInt()}%", style = MaterialTheme.typography.labelLargeEmphasized)
                    Text("${megabytes(arrived)} of ${megabytes(total)} MB", style = MaterialTheme.typography.labelLargeEmphasized)
                }
                FilledTonalButton(app.updates::cancel, shapes = ButtonDefaults.shapesFor(height), modifier = Modifier.padding(top = 24.dp).fillMaxWidth().height(height)) { Text("Cancel", style = label) }
            }
        }
    }
}
