package lune.app.ui.trip

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lune.app.LuneApp
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.app.ui.theme.OrbCard
import lune.app.ui.theme.StarfieldBackground

const val UNDERGROUND_WARNING = "Can't see your train underground. Your backup timer is your safety net."

private fun km(m: Int) = "%.1f km".format(m / 1000.0)

@Composable
fun TripScreen(onClosed: () -> Unit) {
    val app = LuneApp.instance
    val status by app.trip.state.collectAsStateWithLifecycle()
    val info by app.tripInfo.collectAsStateWithLifecycle()

    StarfieldBackground {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val i = info
            if (i == null) {
                Text("No trip running.", style = LuneType.Title, modifier = Modifier.padding(top = 48.dp))
                TextButton(onClick = onClosed) { Text("Back", style = LuneType.Small) }
                return@Column
            }
            Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
                Text("TRIP TO", style = LuneType.Label)
                Text(i.placeName, style = LuneType.Headline)
            }

            Box(
                Modifier
                    .padding(vertical = 12.dp)
                    .size(190.dp)
                    .shadow(48.dp, CircleShape, ambientColor = Night.Lavender, spotColor = Night.Lavender)
                    .border(1.dp, Night.Lavender.copy(alpha = 0.5f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val s = status
                    val big = when {
                        i.isPin -> s?.distanceLeftM?.let { km(it) } ?: "--"
                        else -> s?.minutesLeft?.toString() ?: "--"
                    }
                    Text(big, style = if (i.isPin) LuneType.Headline else LuneType.Big)
                    Text(if (i.isPin) "to go" else "min left", style = LuneType.Small)
                }
            }

            OrbCard(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val s = status
                    if (i.isPin) {
                        Text(s?.distanceLeftM?.let { "${km(it)} to go" } ?: "Waiting for GPS", style = LuneType.Body)
                        Text("Wake ${km(i.wakeDistanceM ?: 1500)} before", style = LuneType.Body)
                    } else {
                        Text(s?.stopsLeft?.let { "$it stops to go" } ?: "Looking for your train", style = LuneType.Body)
                        Text("Wake ${i.wakeMinutes ?: 3} min before", style = LuneType.Body)
                    }
                }
            }

            if (status?.positionEstimated == true) {
                Text("Estimated from the timetable", style = LuneType.Small)
            }
            if (status?.showUndergroundWarning == true) {
                Text(UNDERGROUND_WARNING, style = LuneType.Body.copy(color = Night.Warning), textAlign = TextAlign.Center)
            }
            i.lowBatteryPercent?.let {
                Text(
                    "Battery is low ($it%). Lune will check your position less often to save power.",
                    style = LuneType.Small.copy(color = Night.Warning),
                    textAlign = TextAlign.Center,
                )
            }

            Text("Sleep well", style = LuneType.Title.copy(color = Night.Muted))

            OrbCard(Modifier.fillMaxWidth(), onClick = {
                app.trip.cancel()
                onClosed()
            }) {
                Text("Cancel trip", style = LuneType.BodyStrong.copy(color = Night.Lilac), modifier = Modifier.align(Alignment.Center))
            }
            TextButton(onClick = onClosed) { Text("Back to places", style = LuneType.Small) }
        }
    }
}
