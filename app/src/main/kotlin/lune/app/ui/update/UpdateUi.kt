package lune.app.ui.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import lune.app.LuneApp
import lune.app.update.UpdateState
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.app.ui.theme.OrbCard

/** True when the home screen should show the update card. */
fun UpdateState.worthShowingOnHome(): Boolean =
    this is UpdateState.Available || this is UpdateState.Downloading || this is UpdateState.ReadyToInstall

/** The update button: check, download, install. Used on the home screen and in Settings. */
@Composable
fun UpdateButton(modifier: Modifier = Modifier) {
    val app = LuneApp.instance
    val updater = app.updater
    val context = LocalContext.current
    val state by updater.state.collectAsStateWithLifecycle()
    val trip by app.trip.state.collectAsStateWithLifecycle()
    val tripRunning = trip != null

    val (label, action) = when (val s = state) {
        UpdateState.Idle, UpdateState.UpToDate, is UpdateState.Failed ->
            "Check for updates" to { updater.check() }
        UpdateState.Checking -> "Checking…" to {}
        is UpdateState.Available ->
            if (tripRunning) "Update after your trip" to {}
            else "Update to ${s.info.versionName}" to { updater.install(context, s.info) }
        is UpdateState.Downloading -> "Downloading… ${(s.progress * 100).toInt()}%" to {}
        is UpdateState.ReadyToInstall ->
            if (tripRunning) "Install after your trip" to {}
            else "Install ${s.info.versionName}" to { updater.openInstaller(context) }
    }
    Column(modifier) {
        OrbCard(Modifier.fillMaxWidth(), onClick = action) {
            Text(label, style = LuneType.BodyStrong.copy(color = Night.Lilac), modifier = Modifier.align(Alignment.Center))
        }
        when (val s = state) {
            is UpdateState.Downloading -> LinearProgressIndicator(
                progress = { s.progress }, modifier = Modifier.fillMaxWidth(), color = Night.Lavender,
            )
            UpdateState.UpToDate -> Text("Lune is up to date.", style = LuneType.Small)
            is UpdateState.Failed -> Text(s.message, style = LuneType.Small.copy(color = Night.Warning))
            is UpdateState.ReadyToInstall -> Text(
                "If Android asks, allow Lune to install apps, come back and tap Install.",
                style = LuneType.Small,
            )
            else -> {}
        }
        if (tripRunning && (state is UpdateState.Available || state is UpdateState.ReadyToInstall)) {
            Text("Installing restarts Lune, which would stop your trip.", style = LuneType.Small)
        }
    }
}

/** Settings section: current version, the update button and the GitHub token. */
@Composable
fun UpdateSection() {
    val app = LuneApp.instance
    val scope = rememberCoroutineScope()
    val settings by app.places.settings.collectAsStateWithLifecycle()
    var token by remember { mutableStateOf(settings.githubToken ?: "") }
    var saved by remember { mutableStateOf(false) }

    Text("This phone has Lune ${app.updater.currentVersion}.", style = LuneType.Small)
    UpdateButton(Modifier.fillMaxWidth())
    OutlinedTextField(
        value = token, onValueChange = { token = it.trim(); saved = false },
        label = { Text("GitHub token (private repository only)") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(), textStyle = LuneType.Body,
    )
    OrbCard(Modifier.fillMaxWidth(), onClick = {
        scope.launch {
            app.places.updateSettings { it.copy(githubToken = token.ifBlank { null }) }
            saved = true
            app.updater.check()
        }
    }) {
        Text(if (saved) "Saved" else "Save token", style = LuneType.BodyStrong.copy(color = Night.Lilac), modifier = Modifier.align(Alignment.Center))
    }
    Text(
        "Updates come from Lune's GitHub repository. If it's private, Lune needs a read-only token to see them. " +
            "The token stays on this phone and is never backed up. See the README for how to make one.",
        style = LuneType.Small,
    )
}
