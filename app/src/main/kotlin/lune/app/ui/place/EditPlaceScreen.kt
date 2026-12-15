package lune.app.ui.place

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import lune.app.LuneApp
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.app.ui.theme.OrbCard
import lune.app.ui.theme.StarfieldBackground
import lune.core.geo.LatLon
import lune.core.network.RerNetwork
import lune.core.network.Station
import lune.core.place.PinPlace
import lune.core.place.PlaceKind
import lune.core.place.StationPlace
import lune.core.place.validatePlace
import java.util.UUID

const val PIN_WARNING = "Pin places may not work underground. Use a station if your stop is in a tunnel."
const val UNDERGROUND_STATION_HINT = "This stop is underground. Set a backup timer so you're always woken."

@Composable
fun EditPlaceScreen(placeId: String?, onDone: () -> Unit) {
    val app = LuneApp.instance
    val scope = rememberCoroutineScope()
    val existing = remember(placeId) { app.places.places.value.firstOrNull { it.id == placeId } }

    var network by remember { mutableStateOf<RerNetwork?>(null) }
    LaunchedEffect(Unit) { network = app.network.network() }

    var name by remember { mutableStateOf(existing?.name ?: "") }
    var kind by remember { mutableStateOf(if (existing is PinPlace) PlaceKind.PIN else PlaceKind.STATION) }
    var stationId by remember { mutableStateOf((existing as? StationPlace)?.stationId) }
    var pin by remember { mutableStateOf((existing as? PinPlace)?.pos) }
    var wakeMinutes by remember { mutableStateOf((existing as? StationPlace)?.wakeMinutes ?: 3) }
    var wakeHalfKm by remember { mutableStateOf(((existing as? PinPlace)?.wakeDistanceM ?: 1500) / 500) }
    var backupText by remember { mutableStateOf(existing?.backupMinutes?.toString() ?: "") }
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    StarfieldBackground {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(if (existing == null) "Add a place" else "Edit place", style = LuneType.Headline)

            OutlinedTextField(
                value = name, onValueChange = { name = it }, label = { Text("Name, for example School") },
                singleLine = true, modifier = Modifier.fillMaxWidth(), textStyle = LuneType.Body,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KindChip("Station", kind == PlaceKind.STATION) { kind = PlaceKind.STATION }
                KindChip("Map pin", kind == PlaceKind.PIN) { kind = PlaceKind.PIN }
            }

            when (kind) {
                PlaceKind.STATION -> {
                    val net = network
                    val chosen = stationId?.let { net?.stations?.get(it) }
                    if (net == null) {
                        Text("Loading stations…", style = LuneType.Small)
                    } else if (chosen != null) {
                        OrbCard(Modifier.fillMaxWidth(), onClick = { stationId = null }) {
                            Column {
                                Text(chosen.name, style = LuneType.BodyStrong)
                                Text(lines(net, chosen) + " · tap to change", style = LuneType.Small)
                            }
                        }
                        if (net.tunnelOnlyApproach(chosen.id)) Hint(UNDERGROUND_STATION_HINT)
                    } else {
                        OutlinedTextField(
                            value = query, onValueChange = { query = it }, label = { Text("Search RER stations") },
                            singleLine = true, modifier = Modifier.fillMaxWidth(), textStyle = LuneType.Body,
                        )
                        net.searchStations(query).take(8).forEach { s ->
                            OrbCard(Modifier.fillMaxWidth(), onClick = { stationId = s.id; query = "" }) {
                                Column {
                                    Text(s.name, style = LuneType.BodyStrong)
                                    Text(lines(net, s), style = LuneType.Small)
                                }
                            }
                        }
                    }
                    Stepper("Wake me", "$wakeMinutes min before", { if (wakeMinutes > 1) wakeMinutes-- }, { if (wakeMinutes < 10) wakeMinutes++ })
                }
                PlaceKind.PIN -> {
                    Hint(PIN_WARNING)
                    Box(Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(20.dp))) {
                        PinPicker(pin, onPick = { pin = it }, modifier = Modifier.fillMaxSize())
                    }
                    Stepper(
                        "Wake me", "%.1f km before".format(wakeHalfKm * 0.5),
                        { if (wakeHalfKm > 1) wakeHalfKm-- }, { if (wakeHalfKm < 10) wakeHalfKm++ },
                    )
                }
            }

            OutlinedTextField(
                value = backupText,
                onValueChange = { v -> backupText = v.filter(Char::isDigit).take(3) },
                label = { Text("Backup timer (minutes, optional)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                textStyle = LuneType.Body,
            )

            error?.let { Text(it, style = LuneType.Body.copy(color = Night.Warning)) }

            OrbCard(Modifier.fillMaxWidth(), onClick = {
                val problem = validatePlace(name, kind, stationId, pin)
                error = problem
                if (problem == null) {
                val id = existing?.id ?: UUID.randomUUID().toString()
                val backup = backupText.toIntOrNull()?.takeIf { it > 0 }
                val place = when (kind) {
                    PlaceKind.STATION -> StationPlace(id, name.trim(), stationId!!, wakeMinutes, backup)
                    PlaceKind.PIN -> PinPlace(id, name.trim(), pin!!, wakeHalfKm * 500, backup)
                }
                scope.launch { app.places.upsert(place); onDone() }
                }
            }) {
                Text("Save", style = LuneType.BodyStrong.copy(color = Night.Lilac), modifier = Modifier.align(Alignment.Center))
            }

            if (existing != null) {
                TextButton(onClick = {
                    if (confirmDelete) scope.launch { app.places.delete(existing.id); onDone() } else confirmDelete = true
                }) {
                    Text(if (confirmDelete) "Tap again to delete" else "Delete place", style = LuneType.Small.copy(color = Night.Warning))
                }
            }
            TextButton(onClick = onDone) { Text("Back", style = LuneType.Small) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun lines(net: RerNetwork, s: Station): String =
    net.linesServing(s.id).joinToString(", ") { "RER $it" }

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    OrbCard(onClick = onClick) {
        Text(label, style = if (selected) LuneType.BodyStrong.copy(color = Night.Lavender) else LuneType.Body.copy(color = Night.Muted))
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = LuneType.Small.copy(color = Night.Warning))
}

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    OrbCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label.uppercase(), style = LuneType.Label)
                Text(value, style = LuneType.BodyStrong)
            }
            TextButton(onClick = onMinus) { Text("−", style = LuneType.Title) }
            Spacer(Modifier.width(4.dp))
            TextButton(onClick = onPlus) { Text("+", style = LuneType.Title) }
        }
    }
}
