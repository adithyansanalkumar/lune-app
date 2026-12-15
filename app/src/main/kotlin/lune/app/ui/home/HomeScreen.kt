package lune.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.app.ui.theme.OrbCard
import lune.app.ui.theme.PlanetIcon
import lune.app.ui.theme.StarfieldBackground
import lune.app.ui.update.UpdateButton
import lune.core.place.Place
import java.time.LocalTime

fun greetingFor(time: LocalTime): String = when (time.hour) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

@Composable
fun HomeScreen(
    places: List<Place>,
    subtitle: (Place) -> String,
    tripRunning: Boolean,
    showUpdate: Boolean,
    onStartTrip: (Place) -> Unit,
    onEdit: (Place?) -> Unit,
    onOpenTrip: () -> Unit,
    onSettings: () -> Unit,
) {
    StarfieldBackground {
        LazyColumn(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth().padding(top = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(greetingFor(LocalTime.now()).uppercase(), style = LuneType.Label)
                        Text("Where to?", style = LuneType.Headline)
                    }
                    TextButton(onClick = onSettings) { Text("Settings", style = LuneType.Small) }
                }
                Spacer(Modifier.padding(4.dp))
            }
            if (showUpdate) {
                item {
                    Text("A NEW VERSION OF LUNE IS READY", style = LuneType.Label)
                    UpdateButton(Modifier.fillMaxWidth())
                }
            }
            if (tripRunning) {
                item {
                    OrbCard(Modifier.fillMaxWidth(), onClick = onOpenTrip) {
                        Text("A trip is running. Tap to see it.", style = LuneType.BodyStrong)
                    }
                }
            }
            if (places.isEmpty()) {
                item {
                    Text("Add Home, School and Work to get started.", style = LuneType.Body.copy(color = Night.Muted))
                }
            }
            items(places, key = { it.id }) { place ->
                OrbCard(Modifier.fillMaxWidth(), onClick = { onStartTrip(place) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PlanetIcon(place.name)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(place.name, style = LuneType.BodyStrong)
                            Text(subtitle(place), style = LuneType.Small)
                        }
                        TextButton(onClick = { onEdit(place) }) { Text("Edit", style = LuneType.Small) }
                    }
                }
            }
            item {
                OrbCard(Modifier.fillMaxWidth(), onClick = { onEdit(null) }, dashed = true) {
                    Text(
                        "+ Add place · station or map pin",
                        style = LuneType.BodyStrong.copy(color = Night.Lilac),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
