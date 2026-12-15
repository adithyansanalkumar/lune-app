package lune.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import lune.app.LuneApp
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.app.ui.theme.OrbCard
import lune.app.ui.theme.StarfieldBackground
import lune.app.ui.update.UpdateSection
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val app = LuneApp.instance
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val settings by app.places.settings.collectAsStateWithLifecycle()
    var key by remember { mutableStateOf(settings.primApiKey ?: "") }
    var keySaved by remember { mutableStateOf(false) }

    StarfieldBackground {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Settings", style = LuneType.Headline, modifier = Modifier.padding(top = 24.dp))

            Text("LIVE DATA KEY", style = LuneType.Label)
            Text(
                "With your own free Île-de-France Mobilités key, Lune shows live departures, follows your bus or train " +
                    "on the map, plans journeys, shows traffic alerts, and adjusts the wake-up when your train runs late.",
                style = LuneType.Small,
            )
            OutlinedTextField(
                value = key, onValueChange = { key = it.trim(); keySaved = false },
                label = { Text("PRIM API key") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(), textStyle = LuneType.Body,
            )
            OrbCard(Modifier.fillMaxWidth(), onClick = {
                scope.launch {
                    app.places.updateSettings { it.copy(primApiKey = key.ifBlank { null }) }
                    keySaved = true
                }
            }) {
                Text(if (keySaved) "Saved" else "Save key", style = LuneType.BodyStrong.copy(color = Night.Lilac), modifier = Modifier.align(Alignment.Center))
            }
            Text(
                "How to get a key: create a free account on the PRIM website, then copy the API key from " +
                    "\"Mon jeton d'authentification\". In the API catalogue, subscribe to \"Prochains passages\" " +
                    "(live RER delays) and to the Navitia \"Calculateur\" API (departures, live map, planner and traffic). " +
                    "The key stays on this phone and is never backed up.",
                style = LuneType.Small,
            )
            SelectionContainer { Text("prim.iledefrance-mobilites.fr", style = LuneType.BodyStrong.copy(color = Night.Lavender)) }

            Text("YOUR DATA", style = LuneType.Label, modifier = Modifier.padding(top = 12.dp))
            DataSection()

            Text("BACKUP", style = LuneType.Label, modifier = Modifier.padding(top = 12.dp))
            BackupSection()

            Text("UPDATES", style = LuneType.Label, modifier = Modifier.padding(top = 12.dp))
            UpdateSection()

            TextButton(onClick = onBack) { Text("Back", style = LuneType.Small) }
        }
    }
}

@Composable
private fun BackupSection() {
    val app = LuneApp.instance
    val backup = app.backup
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    if (!backup.available) {
        Text("Backup isn't set up in this build.", style = LuneType.Small)
        return
    }
    val sync = backup.sync ?: return
    val email by backup.email.collectAsStateWithLifecycle()
    val last by sync.lastBackupMs.collectAsStateWithLifecycle()
    var message by remember { mutableStateOf<String?>(null) }
    var confirmRestore by remember { mutableStateOf(false) }

    if (email == null) {
        Text("Back up your places with Google", style = LuneType.Body)
        OrbCard(Modifier.fillMaxWidth(), onClick = {
            scope.launch { message = backup.signIn(context) }
        }) {
            Text("Sign in with Google", style = LuneType.BodyStrong.copy(color = Night.Lilac), modifier = Modifier.align(Alignment.Center))
        }
    } else {
        Text(email ?: "", style = LuneType.BodyStrong)
        Text(
            last?.let { "Last backed up " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it)) }
                ?: "Not backed up yet on this phone",
            style = LuneType.Small,
        )
        OrbCard(Modifier.fillMaxWidth(), onClick = { scope.launch { sync.pushNow() } }) {
            Text("Back up now", style = LuneType.BodyStrong.copy(color = Night.Lilac), modifier = Modifier.align(Alignment.Center))
        }
        OrbCard(Modifier.fillMaxWidth(), onClick = {
            if (!confirmRestore) {
                confirmRestore = true
            } else {
                confirmRestore = false
                scope.launch {
                    val n = sync.restore()
                    message = if (n == 0) "No backup found for this account." else "Restored $n places."
                }
            }
        }) {
            Text(
                if (confirmRestore) "Tap again to replace your places on this phone" else "Restore from backup",
                style = LuneType.BodyStrong.copy(color = if (confirmRestore) Night.Warning else Night.Lilac),
                modifier = Modifier.align(Alignment.Center),
            )
        }
        TextButton(onClick = { scope.launch { backup.signOut() } }) { Text("Sign out", style = LuneType.Small) }
    }
    message?.let { Text(it, style = LuneType.Small.copy(color = Night.Warning)) }
}

@Composable
private fun DataSection() {
    val app = LuneApp.instance
    val scope = rememberCoroutineScope()
    val prefs by app.transit.prefs.collectAsStateWithLifecycle()
    val history by app.history.history.collectAsStateWithLifecycle()
    var done by remember { mutableStateOf<String?>(null) }
    Text(
        "${prefs.favoriteStops.size} favourite stops · ${prefs.favoriteLines.size} favourite lines · " +
            "${prefs.recentPlaces.size} recent searches · ${history.trips.size} trips in history. All kept on this phone only.",
        style = LuneType.Small,
    )
    OrbCard(Modifier.fillMaxWidth(), onClick = { scope.launch { app.transit.clearRecents(); done = "Recent searches cleared." } }) {
        Text("Clear recent searches", style = LuneType.BodyStrong.copy(color = Night.Lilac), modifier = Modifier.align(Alignment.Center))
    }
    OrbCard(Modifier.fillMaxWidth(), onClick = { scope.launch { app.history.clear(); done = "Trip history cleared." } }) {
        Text("Clear trip history", style = LuneType.BodyStrong.copy(color = Night.Lilac), modifier = Modifier.align(Alignment.Center))
    }
    done?.let { Text(it, style = LuneType.Small) }
}
