package lune.app.ui.map

import android.view.Gravity
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import lune.app.LuneApp
import lune.app.transit.TrackState
import lune.app.ui.components.Banner
import lune.app.ui.components.BannerTone
import lune.app.ui.components.DelayTag
import lune.app.ui.components.FilterChip
import lune.app.ui.components.GhostButton
import lune.app.ui.components.LineBadge
import lune.app.ui.components.Panel
import lune.app.ui.components.PrimaryButton
import lune.app.ui.components.RepeatWhileVisible
import lune.app.ui.components.RoundIcon
import lune.app.ui.components.rememberLocationRequest
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.app.ui.track.statusLine
import lune.core.geo.distanceMeters
import lune.core.network.RerNetwork
import lune.core.network.Station
import lune.core.transit.ApiResult
import lune.core.transit.LineStyle
import lune.core.transit.StopRef
import lune.core.transit.problem

private sealed interface MapPick {
    data class Rer(val station: Station, val lines: List<String>) : MapPick
    data class Stop(val stop: StopRef) : MapPick
}

/** Draws each physical stretch of track once (branches come in both directions). */
private fun uniqueBranches(network: RerNetwork) =
    network.branches.distinctBy { b -> b.line + "|" + b.stationIds.toSortedSet().joinToString(",") }

@Composable
fun LiveMapScreen(onOpenStop: (StopRef) -> Unit, onOpenTrack: () -> Unit, onSettings: () -> Unit) {
    val app = LuneApp.instance
    val scope = rememberCoroutineScope()
    val settings by app.places.settings.collectAsStateWithLifecycle()
    val tracking by app.tracking.state.collectAsStateWithLifecycle()
    var network by remember { mutableStateOf<RerNetwork?>(null) }
    LaunchedEffect(Unit) { network = app.network.network() }

    var scene by remember { mutableStateOf<MapScene?>(null) }
    var shownLines by remember { mutableStateOf(setOf("A", "B", "C", "D", "E")) }
    var pick by remember { mutableStateOf<MapPick?>(null) }
    var nearby by remember { mutableStateOf<List<StopRef>>(emptyList()) }
    var loadingStops by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var resolving by remember { mutableStateOf(false) }

    val askLocation = rememberLocationRequest { ok -> if (ok) scene?.showMyLocation(center = true) else message = "Allow location to see where you are." }
    LaunchedEffect(scene) { if (scene != null && app.location.permitted()) scene?.showMyLocation(center = false) }

    RepeatWhileVisible(30_000, tracking?.request?.vehicleJourneyId) { if (tracking != null) app.tracking.refresh() }
    RepeatWhileVisible(3_000) { app.tracking.tick() }

    fun searchArea() {
        val c = scene?.center() ?: return
        scope.launch {
            loadingStops = true
            when (val r = app.navitia.nearbyStops(settings.primApiKey, c, 800)) {
                is ApiResult.Ok -> {
                    nearby = r.value
                    message = if (r.value.isEmpty()) "No stops around here." else null
                }
                else -> message = r.problem()
            }
            loadingStops = false
        }
    }

    Box(Modifier.fillMaxSize().background(Night.Background)) {
        LuneMap(
            Modifier.fillMaxSize(),
            zoom = 11.5,
            compassTopDp = 132,
            attributionGravity = Gravity.END or Gravity.CENTER_VERTICAL,
        ) { s ->
            // Created in drawing order, lowest first.
            s.lines("rer", emptyList(), width = 4.5f, glow = true)
            s.lines("tracked-route", emptyList(), width = 3f, dashed = true)
            s.dots("stations", emptyList(), radius = 4.5f, stroke = 2f, labelMinZoom = 12.5f) { id ->
                val n = network ?: return@dots
                val st = n.stations[id] ?: return@dots
                pick = MapPick.Rer(st, n.linesServing(st.id))
                s.flyTo(st.pos)
            }
            s.dots("nearby", emptyList(), radius = 6.5f, stroke = 2.5f, labelMinZoom = 14.5f) { id ->
                nearby.firstOrNull { it.id == id }?.let { stop ->
                    pick = MapPick.Stop(stop)
                    stop.pos?.let { s.flyTo(it) }
                }
            }
            scene = s
        }
        LaunchedEffect(scene, network, shownLines) {
            val s = scene ?: return@LaunchedEffect
            val n = network ?: return@LaunchedEffect
            s.lines("rer", uniqueBranches(n).filter { it.line in shownLines }.mapNotNull { b ->
                val pts = b.stationIds.mapNotNull { n.stations[it]?.pos }
                if (pts.size < 2) null else MapLine(pts, rerColor(b.line))
            }, width = 4.5f, glow = true)
            s.dots("stations", n.stations.values.filter { st -> n.linesServing(st.id).any { it in shownLines } }.map { st ->
                MapDot(st.pos, st.id, st.name)
            }, radius = 4.5f)
        }
        LaunchedEffect(scene, nearby) {
            scene?.dots("nearby", nearby.mapNotNull { st ->
                st.pos?.let { MapDot(it, st.id, st.name, color = 0xFFB8A3F5.toInt(), stroke = 0xFF120D2B.toInt()) }
            }, radius = 6.5f)
        }
        val t = tracking
        LaunchedEffect(scene, t?.journey, t?.request?.line) {
            val color = t?.let { hexColor(it.request.line.color) } ?: 0
            scene?.lines("tracked-route", listOfNotNull(t?.journey?.stopTimes?.mapNotNull { it.pos }?.let { MapLine(it, color, 0.8f) }), width = 3f)
        }
        LaunchedEffect(scene, t?.position?.pos, t?.request?.line) {
            val s = scene ?: return@LaunchedEffect
            if (t == null) {
                s.vehicle("vehicle", null, "", 0, 0)
            } else {
                val line = t.request.line
                s.vehicle("vehicle", t.position?.pos, line.code, hexColor(line.color), hexColor(line.textColor, android.graphics.Color.WHITE))
            }
        }

        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Panel(Modifier.weight(1f), padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
                    Column {
                        Text("LIVE MAP", style = LuneType.Label)
                        Text("RER network · stops · your vehicle", style = LuneType.Small)
                    }
                }
                Spacer(Modifier.width(8.dp))
                RoundIcon(Icons.Filled.LocationOn, "My location", { askLocation() }, tint = Night.Lilac)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("A", "B", "C", "D", "E").forEach { line ->
                    FilterChip("RER $line", line in shownLines) {
                        shownLines = if (line in shownLines) shownLines - line else shownLines + line
                    }
                }
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            message?.let { Banner(it, BannerTone.WARNING, if (settings.primApiKey.isNullOrBlank()) "Add key" else "OK") { if (settings.primApiKey.isNullOrBlank()) onSettings() else message = null } }
            tracking?.let { TrackedCard(it, onOpenTrack) { app.tracking.stop() } }
            when (val p = pick) {
                is MapPick.Rer -> PickCard(
                    title = p.station.name,
                    subtitle = if (p.station.underground) "Underground station" else "Station",
                    lines = p.lines.map { LineStyle(it, "RER", color = rerHex(it), textColor = "FFFFFF") },
                    busy = resolving,
                    onClose = { pick = null },
                ) {
                    scope.launch {
                        resolving = true
                        val stop = resolveStation(app, settings.primApiKey, p.station)
                        resolving = false
                        if (stop != null) onOpenStop(stop) else message = "Couldn't find live departures for this station."
                    }
                }
                is MapPick.Stop -> PickCard(
                    title = p.stop.name,
                    subtitle = listOfNotNull(p.stop.distanceM?.let { "$it m from the map centre" }, p.stop.city).joinToString(" · ").ifEmpty { "Stop" },
                    lines = emptyList(),
                    busy = false,
                    onClose = { pick = null },
                ) { onOpenStop(p.stop) }
                null -> Row(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                    if (loadingStops) {
                        Panel { Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.height(16.dp).width(16.dp), color = Night.Lavender, strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Finding stops…", style = LuneType.Small)
                        } }
                    } else {
                        PrimaryButton("Stops in this area", { searchArea() }, icon = Icons.Filled.Search)
                    }
                }
            }
        }
    }
}

private fun rerHex(line: String) = when (line) {
    "A" -> "E3051C"; "B" -> "5291CE"; "C" -> "FFCE00"; "D" -> "00814F"; "E" -> "C04191"; else -> null
}

/** Finds the live-data stop area for a bundled RER station: the nearest stop area with a matching name. */
private suspend fun resolveStation(app: LuneApp, key: String?, station: Station): StopRef? {
    val nearby = app.navitia.nearbyStops(key, station.pos, 350).valueOrNull()
    if (nearby.isNullOrEmpty()) return null
    val name = RerNetwork.fold(station.name).replace("-", " ")
    return nearby.minByOrNull { s ->
        val f = RerNetwork.fold(s.name).replace("-", " ")
        val nameScore = if (f.contains(name) || name.contains(f)) 0.0 else 400.0
        (s.pos?.let { distanceMeters(it, station.pos) } ?: 300.0) + nameScore
    }
}

@Composable
private fun TrackedCard(s: TrackState, onOpen: () -> Unit, onStop: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), onClick = onOpen, highlight = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LineBadge(s.request.line)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Following · " + s.request.direction, style = LuneType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(statusLine(s), style = LuneType.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DelayTag(s.delaySeconds / 60, s.realtime)
            IconButton(onClick = onStop) { Icon(Icons.Filled.Close, "Stop following", tint = Night.Muted) }
        }
    }
}

@Composable
private fun PickCard(
    title: String,
    subtitle: String,
    lines: List<LineStyle>,
    busy: Boolean,
    onClose: () -> Unit,
    onDepartures: () -> Unit,
) {
    Panel(Modifier.fillMaxWidth(), highlight = true) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Place, null, tint = Night.Lavender)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = LuneType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, style = LuneType.Small)
                }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close", tint = Night.Muted) }
            }
            if (lines.isNotEmpty()) {
                Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { lines.forEach { LineBadge(it, height = 22.dp) } }
            }
            Spacer(Modifier.height(6.dp))
            if (busy) {
                CircularProgressIndicator(Modifier.height(18.dp).width(18.dp), color = Night.Lavender, strokeWidth = 2.dp)
            } else {
                GhostButton("Live departures", onDepartures, color = Color(0xFFC9B8FF))
            }
        }
    }
}
