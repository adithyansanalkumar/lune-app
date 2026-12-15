package lune.app.ui.map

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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by app.places.settings.collectAsStateWithLifecycle()
    val tracking by app.tracking.state.collectAsStateWithLifecycle()
    var network by remember { mutableStateOf<RerNetwork?>(null) }
    LaunchedEffect(Unit) { network = app.network.network() }

    var layers by remember { mutableStateOf<MapLayers?>(null) }
    var shownLines by remember { mutableStateOf(setOf("A", "B", "C", "D", "E")) }
    var pick by remember { mutableStateOf<MapPick?>(null) }
    var nearby by remember { mutableStateOf<List<StopRef>>(emptyList()) }
    var loadingStops by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var myLocation by remember { mutableStateOf<MyLocationNewOverlay?>(null) }
    var resolving by remember { mutableStateOf(false) }

    fun enableMyLocation(center: Boolean) {
        val l = layers ?: return
        val overlay = myLocation ?: MyLocationNewOverlay(GpsMyLocationProvider(context), l.map).also {
            myLocation = it
            l.set("me", listOf(it))
        }
        overlay.enableMyLocation()
        if (center) {
            overlay.runOnFirstFix {
                l.map.post {
                    overlay.myLocation?.let { p ->
                        l.map.controller.animateTo(p)
                        l.map.controller.setZoom(15.5)
                    }
                }
            }
            overlay.myLocation?.let { l.map.controller.animateTo(it) }
        }
    }
    val askLocation = rememberLocationRequest { ok -> if (ok) enableMyLocation(center = true) else message = "Allow location to see where you are." }

    DisposableEffect(Unit) { onDispose { myLocation?.disableMyLocation() } }
    LaunchedEffect(layers) { if (layers != null && app.location.permitted()) enableMyLocation(center = false) }

    RepeatWhileVisible(30_000, tracking?.request?.vehicleJourneyId) { if (tracking != null) app.tracking.refresh() }
    RepeatWhileVisible(3_000) { app.tracking.tick() }

    fun searchArea() {
        val l = layers ?: return
        val c = l.map.mapCenter
        scope.launch {
            loadingStops = true
            when (val r = app.navitia.nearbyStops(settings.primApiKey, lune.core.geo.LatLon(c.latitude, c.longitude), 800)) {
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
        OsmMap(
            Modifier.fillMaxSize(),
            zoom = 11.5,
            onReady = {
                it.prepare("rer-lines", "rer-stations", "nearby", "tracked-route", "me", "tracked")
                layers = it
            },
            update = { l -> drawTracked(l, tracking) },
        )
        LaunchedEffect(layers, network, shownLines) {
            val l = layers ?: return@LaunchedEffect
            network?.let { drawNetwork(l, it, shownLines) { p -> pick = p } }
        }
        LaunchedEffect(layers, nearby) {
            layers?.let { l -> drawNearby(l, nearby) { s -> pick = MapPick.Stop(s) } }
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

private fun drawNetwork(l: MapLayers, network: RerNetwork, shown: Set<String>, onPick: (MapPick) -> Unit) {
    val map = l.map
    val d = map.context.resources.displayMetrics.density
    val lines = uniqueBranches(network).filter { it.line in shown }.mapNotNull { b ->
        val pts = b.stationIds.mapNotNull { network.stations[it]?.pos }
        if (pts.size < 2) null else polyline(map, pts, rerColor(b.line), 4f * d)
    }
    l.set("rer-lines", lines)
    val icon = MapIcons.dot(map.context, android.graphics.Color.parseColor("#0F0B22"), 10f, android.graphics.Color.WHITE, 2f)
    val stations = network.stations.values.filter { st -> network.linesServing(st.id).any { it in shown } }.map { st ->
        Marker(map).apply {
            position = GeoPoint(st.pos.lat, st.pos.lon)
            this.icon = icon
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            title = st.name
            setOnMarkerClickListener { _, _ ->
                onPick(MapPick.Rer(st, network.linesServing(st.id)))
                true
            }
        }
    }
    l.set("rer-stations", stations)
}

private fun drawNearby(l: MapLayers, stops: List<StopRef>, onPick: (StopRef) -> Unit) {
    val map = l.map
    val icon = MapIcons.dot(map.context, android.graphics.Color.parseColor("#B8A3F5"), 14f, android.graphics.Color.parseColor("#0F0B22"), 3f)
    l.set("nearby", stops.mapNotNull { s ->
        s.pos?.let { p ->
            Marker(map).apply {
                position = p.geo()
                this.icon = icon
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                title = s.name
                setOnMarkerClickListener { _, _ -> onPick(s); true }
            }
        }
    })
}

private fun drawTracked(l: MapLayers, s: TrackState?) {
    val map = l.map
    if (s == null) {
        l.clear("tracked-route"); l.clear("tracked")
        return
    }
    val color = hexColor(s.request.line.color)
    val pts = s.journey?.stopTimes.orEmpty().mapNotNull { it.pos }
    val d = map.context.resources.displayMetrics.density
    l.set("tracked-route", if (pts.size >= 2) listOf(polyline(map, pts, color, 5f * d, dashed = true)) else emptyList())
    l.set("tracked", listOfNotNull(s.position?.pos?.let { p ->
        Marker(map).apply {
            position = p.geo()
            icon = MapIcons.vehicle(map.context, s.request.line.code.ifBlank { "•" }, color, hexColor(s.request.line.textColor, android.graphics.Color.WHITE))
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            title = s.request.line.label
        }
    }))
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
