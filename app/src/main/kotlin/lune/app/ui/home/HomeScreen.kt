package lune.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lune.app.LuneApp
import lune.app.transit.parisNow
import lune.app.ui.components.Banner
import lune.app.ui.components.BannerTone
import lune.app.ui.components.DelayTag
import lune.app.ui.components.LineBadge
import lune.app.ui.components.Panel
import lune.app.ui.components.RepeatWhileVisible
import lune.app.ui.components.SectionLabel
import lune.app.ui.components.Tone
import lune.app.ui.history.StatsPanel
import lune.app.ui.stops.groupDepartures
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.app.ui.theme.OrbCard
import lune.app.ui.theme.PlanetIcon
import lune.app.ui.theme.StarfieldBackground
import lune.app.ui.track.statusLine
import lune.app.ui.update.UpdateButton
import lune.core.history.TripStatsCalculator
import lune.core.place.Place
import lune.core.transit.DeparturesBoard
import lune.core.transit.LineReport
import lune.core.transit.StopRef
import lune.core.transit.sameLine
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

fun greetingFor(time: LocalTime): String = when (time.hour) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

class HomeActions(
    val onStartTrip: (Place) -> Unit,
    val onEdit: (Place?) -> Unit,
    val onOpenTrip: () -> Unit,
    val onSettings: () -> Unit,
    val onOpenStop: (StopRef) -> Unit,
    val onOpenTrack: () -> Unit,
    val onHistory: () -> Unit,
    val onPlan: () -> Unit,
    val onMap: () -> Unit,
    val onStops: () -> Unit,
    val onTraffic: () -> Unit,
)

@Composable
fun HomeScreen(
    places: List<Place>,
    subtitle: (Place) -> String,
    tripRunning: Boolean,
    showUpdate: Boolean,
    actions: HomeActions,
) {
    val app = LuneApp.instance
    val settings by app.places.settings.collectAsStateWithLifecycle()
    val prefs by app.transit.prefs.collectAsStateWithLifecycle()
    val tracking by app.tracking.state.collectAsStateWithLifecycle()
    val tripStatus by app.trip.state.collectAsStateWithLifecycle()
    val tripInfo by app.tripInfo.collectAsStateWithLifecycle()
    val history by app.history.history.collectAsStateWithLifecycle()
    val stats = remember(history) { TripStatsCalculator.compute(history.trips, Instant.now(), ZoneId.systemDefault()) }
    val hasKey = !settings.primApiKey.isNullOrBlank()

    val favStops = prefs.favoriteStops.take(3)
    var boards by remember { mutableStateOf<Map<String, DeparturesBoard>>(emptyMap()) }
    var alerts by remember { mutableStateOf<List<LineReport>>(emptyList()) }
    var now by remember { mutableStateOf(parisNow()) }

    RepeatWhileVisible(60_000, favStops.map { it.id }, settings.primApiKey) {
        now = parisNow()
        if (!hasKey) return@RepeatWhileVisible
        val next = boards.toMutableMap()
        favStops.forEach { s -> app.navitia.departures(settings.primApiKey, s.id, count = 12).valueOrNull()?.let { next[s.id] = it } }
        boards = next
    }
    RepeatWhileVisible(5 * 60_000L, prefs.favoriteLines, settings.primApiKey) {
        if (hasKey && prefs.favoriteLines.isNotEmpty()) {
            alerts = app.traffic.get().valueOrNull().orEmpty().filter { r -> prefs.favoriteLines.any { it.sameLine(r.line) } }
        }
    }
    RepeatWhileVisible(15_000) { if (tracking != null) app.tracking.tick() }

    StarfieldBackground {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(greetingFor(LocalTime.now()).uppercase(), style = LuneType.Label)
                        Text("Where to?", style = LuneType.Headline)
                    }
                    IconButton(onClick = actions.onSettings) { Icon(Icons.Filled.Settings, "Settings", tint = Night.Text) }
                }
            }
            if (showUpdate) {
                item {
                    Text("A NEW VERSION OF LUNE IS READY", style = LuneType.Label)
                    UpdateButton(Modifier.fillMaxWidth())
                }
            }
            if (tripRunning) {
                item {
                    OrbCard(Modifier.fillMaxWidth(), onClick = actions.onOpenTrip) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PlanetIcon(tripInfo?.placeName ?: "L")
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Trip to ${tripInfo?.placeName ?: ""}", style = LuneType.BodyStrong)
                                val left = tripStatus?.minutesLeft?.let { "$it min left" }
                                    ?: tripStatus?.distanceLeftM?.let { "%.1f km to go".format(it / 1000.0) }
                                    ?: "Tracking your trip"
                                Text("$left · tap to see it", style = LuneType.Small)
                            }
                        }
                    }
                }
            }
            tracking?.let { t ->
                item {
                    Panel(Modifier.fillMaxWidth(), onClick = actions.onOpenTrack, highlight = true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LineBadge(t.request.line)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Following · ${t.request.direction}", style = LuneType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(statusLine(t), style = LuneType.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            DelayTag(t.delaySeconds / 60, t.realtime)
                        }
                    }
                }
            }

            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickTile("Plan", Icons.Filled.Search, Modifier.weight(1f), actions.onPlan)
                    QuickTile("Live map", Icons.Filled.LocationOn, Modifier.weight(1f), actions.onMap)
                    QuickTile("Stops", Icons.Filled.Place, Modifier.weight(1f), actions.onStops)
                    QuickTile("Traffic", Icons.Filled.Warning, Modifier.weight(1f), actions.onTraffic)
                }
            }

            if (alerts.isNotEmpty()) {
                item { SectionLabel("Alerts on your lines", action = "All traffic", onAction = actions.onTraffic) }
                items(alerts, key = { "a" + (it.line.lineId ?: it.line.label) }) { r ->
                    Panel(Modifier.fillMaxWidth(), onClick = actions.onTraffic) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LineBadge(r.line)
                            Spacer(Modifier.width(12.dp))
                            val d = r.disruptions.first()
                            Text(
                                d.title ?: d.message.lineSequence().first(),
                                style = LuneType.Small.copy(color = if (d.blocking) Tone.Bad else Tone.Amber),
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            item { SectionLabel("Wake-up places", action = "+ Add", onAction = { actions.onEdit(null) }) }
            if (places.isEmpty()) {
                item {
                    OrbCard(Modifier.fillMaxWidth(), onClick = { actions.onEdit(null) }, dashed = true) {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("+ Add place · station or map pin", style = LuneType.BodyStrong.copy(color = Night.Lilac), textAlign = TextAlign.Center)
                            Text("Add Home, School and Work, then sleep on the way: Lune wakes you before your stop.", style = LuneType.Small, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
            items(places, key = { it.id }) { place ->
                OrbCard(Modifier.fillMaxWidth(), onClick = { actions.onStartTrip(place) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PlanetIcon(place.name)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(place.name, style = LuneType.BodyStrong)
                            Text(subtitle(place), style = LuneType.Small)
                        }
                        IconButton(onClick = { actions.onEdit(place) }) { Icon(Icons.Filled.Edit, "Edit ${place.name}", tint = Night.Muted, modifier = Modifier.size(18.dp)) }
                    }
                }
            }

            item { SectionLabel("Favourite stops", action = if (favStops.isEmpty()) "Find stops" else "All stops", onAction = actions.onStops) }
            if (favStops.isEmpty()) {
                item {
                    Panel(Modifier.fillMaxWidth(), onClick = actions.onStops) {
                        Text("Tap ♥ on any stop to see its next departures right here.", style = LuneType.Small)
                    }
                }
            } else if (!hasKey) {
                item { Banner("Add your free Île-de-France Mobilités key to see live departures.", BannerTone.WARNING, "Settings", onAction = actions.onSettings) }
            }
            items(favStops, key = { "fs" + it.id }) { stop -> FavoriteStopCard(stop, boards[stop.id], now, hasKey) { actions.onOpenStop(stop) } }

            item { SectionLabel("Your week", action = "History", onAction = actions.onHistory) }
            item { Box(Modifier.clickable(onClick = actions.onHistory)) { StatsPanel(stats, compact = true) } }
            item { Spacer(Modifier.height(20.dp)) }
        }
    }
}

@Composable
private fun QuickTile(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Tone.Surface.copy(alpha = 0.9f))
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(Night.Lavender.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Night.Lilac, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = LuneType.Small.copy(color = Night.Text, fontWeight = FontWeight.SemiBold))
    }
}

@Composable
private fun FavoriteStopCard(stop: StopRef, board: DeparturesBoard?, now: java.time.LocalDateTime, hasKey: Boolean, onClick: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), onClick = onClick) {
        Column {
            Text(stop.name, style = LuneType.BodyStrong)
            if (!hasKey) return@Column
            if (board == null) {
                Text("Loading…", style = LuneType.Small)
                return@Column
            }
            val groups = groupDepartures(board.departures.filter { !it.time.isBefore(now) }).take(3)
            if (groups.isEmpty()) Text("No departures soon", style = LuneType.Small)
            groups.forEach { g ->
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    LineBadge(g.first.line, height = 22.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(g.first.direction, style = LuneType.Small.copy(color = Night.Text), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(
                        g.departures.take(2).joinToString("  ") { d -> d.minutesFrom(now).let { if (it <= 0) "now" else "$it'" } },
                        style = LuneType.BodyStrong.copy(color = if (g.first.realtime) Tone.Good else Night.Text),
                    )
                }
            }
        }
    }
}
