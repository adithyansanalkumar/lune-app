package lune.app.ui.trip

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import lune.app.LuneApp
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.app.ui.theme.OrbCard
import lune.app.ui.theme.StarfieldBackground
import lune.core.trip.TripEngine

/** Route id for a one-off place built from live data (see LuneApp.pendingPlace). */
const val LIVE_PLACE_ID = "live"

const val LOCATION_NEEDED = "Lune needs your precise location to know when to wake you. Allow location, with \"Precise\" switched on."

@Composable
fun StartTripScreen(placeId: String, onStarted: () -> Unit, onBack: () -> Unit) {
    val app = LuneApp.instance
    val context = LocalContext.current
    val place = remember(placeId) {
        if (placeId == LIVE_PLACE_ID) app.pendingPlace.value else app.places.places.value.firstOrNull { it.id == placeId }
    }
    if (place == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    var needsPrompt by remember { mutableStateOf(false) }
    var destinationKnown by remember { mutableStateOf(true) }
    val exactAlarmsOk = remember { lune.app.trip.AndroidAlarmScheduler(context).canScheduleExact() }
    var backupText by remember { mutableStateOf(place.backupMinutes?.toString() ?: "") }
    LaunchedEffect(place) {
        val engine = TripEngine(place, app.network.network())
        destinationKnown = engine.destinationKnown
        val prompt = engine.needsBackupPrompt
        needsPrompt = prompt
        if (prompt && backupText.isBlank()) backupText = "30"
    }
    var denied by remember { mutableStateOf(false) }

    fun start() {
        app.trip.start(place, backupText.toIntOrNull())
        onStarted()
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        // Approximate location is too coarse to follow a train: precise is required.
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            denied = false
            start()
        } else {
            denied = true
        }
    }

    StarfieldBackground {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("TRIP TO", style = LuneType.Label, modifier = Modifier.padding(top = 24.dp))
            Text(place.name, style = LuneType.Headline)
            if (lune.app.transit.WakePlaces.isTransient(place)) {
                Text(
                    when (place) {
                        is lune.core.place.StationPlace -> "One-off wake-up at this RER station, ${place.wakeMinutes} min before arrival. Works in tunnels."
                        is lune.core.place.PinPlace -> "One-off wake-up by GPS, about ${"%.1f".format(place.wakeDistanceM / 1000.0)} km before this stop. Set a backup timer if the route runs underground."
                    },
                    style = LuneType.Small,
                )
            }

            OutlinedTextField(
                value = backupText,
                onValueChange = { v -> backupText = v.filter(Char::isDigit).take(3) },
                label = { Text("Backup timer: wake me in … minutes no matter what") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                textStyle = LuneType.Body,
            )
            if (needsPrompt) {
                Text(
                    "This stop is underground, so GPS may not see your train. Keep a backup timer set.",
                    style = LuneType.Small.copy(color = Night.Warning),
                )
            }
            if (!destinationKnown) {
                Text(
                    "This station isn't in Lune's station list any more. Edit the place and pick the station again.",
                    style = LuneType.Body.copy(color = Night.Warning),
                )
            }
            if (!exactAlarmsOk) {
                Text(
                    "Alarms & reminders is off for Lune, so the backup timer may be late. Turn it on in Settings → Apps → Lune.",
                    style = LuneType.Small.copy(color = Night.Warning),
                )
            }
            if (denied) {
                Text(LOCATION_NEEDED, style = LuneType.Body.copy(color = Night.Warning))
                TextButton(onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                }) { Text("Open settings", style = LuneType.BodyStrong.copy(color = Night.Lilac)) }
            }

            if (destinationKnown) OrbCard(Modifier.fillMaxWidth(), onClick = {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
                val notificationsOk = Build.VERSION.SDK_INT < 33 ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                if (granted && notificationsOk) {
                    start()
                } else {
                    val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                    if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
                    launcher.launch(perms.toTypedArray())
                }
            }) {
                Text("Start trip", style = LuneType.Title.copy(color = Night.Lilac), modifier = Modifier.align(Alignment.Center))
            }
            TextButton(onClick = onBack) { Text("Back", style = LuneType.Small) }
        }
    }
}
