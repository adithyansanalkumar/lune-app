package lune.app.ui.live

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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lune.app.LuneApp
import lune.app.transit.LineView
import lune.app.transit.estimate
import lune.app.transit.parisNow
import lune.app.ui.components.Banner
import lune.app.ui.components.BannerTone
import lune.app.ui.components.RepeatWhileVisible
import lune.app.ui.components.RoundIcon
import lune.app.ui.components.rememberLocationRequest
import lune.app.ui.map.LuneMap
import lune.app.ui.map.MapDot
import lune.app.ui.map.MapLine
import lune.app.ui.map.MapScene
import lune.app.ui.map.PARIS_CENTER
import lune.app.ui.map.VehicleMark
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Sora
import lune.core.geo.LatLon
import lune.core.transit.ApiResult
import lune.core.transit.NearbyLine
import lune.core.transit.NearbyLines
import lune.core.transit.StopRef
import lune.core.transit.VehicleJourney
import lune.core.transit.VehicleState
import lune.core.transit.problem
import java.time.LocalDateTime

/**
 * The Live map tab: a map of where you are, and below it every line you can catch nearby, each at its
 * closest stop with the next departure live. Tapping a line opens it; tapping a stop shows its vehicles.
 */
@Composable
fun LiveHomeScreen(
    onOpenLine: () -> Unit,
    onOpenStop: (StopRef) -> Unit,
    onPlan: () -> Unit,
    onOpenTrack: () -> Unit,
    onSettings: () -> Unit,
) {
    val app = LuneApp.instance
    val settings by app.places.settings.collectAsStateWithLifecycle()
    val tracking by app.tracking.state.collectAsStateWithLifecycle()
    val key = settings.primApiKey

    var scene by remember { mutableStateOf<MapScene?>(null) }
    var origin by remember { mutableStateOf<LatLon?>(null) }
    var located by remember { mutableStateOf(false) }
    var lines by remember { mutableStateOf<List<NearbyLine>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var moved by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(parisNow()) }
    var journeys by remember { mutableStateOf<Map<String, VehicleJourney>>(emptyMap()) }

    suspend fun locate() {
        val me = app.location.get()
        located = me != null
        origin = me ?: origin ?: PARIS_CENTER
    }
    val askLocation = rememberLocationRequest { ok ->
        if (ok) {
            scene?.showMyLocation(center = false)
            origin = null
        } else {
            message = "Allow location to see the lines around you."
        }
    }
    LaunchedEffect(origin == null) { if (origin == null) locate() }

    RepeatWhileVisible(45_000, origin, key) {
        val at = origin ?: return@RepeatWhileVisible
        if (key.isNullOrBlank()) {
            message = ApiResult.NoKey.problem()
            return@RepeatWhileVisible
        }
        loading = lines.isEmpty()
        when (val r = app.liveLines.nearby(at)) {
            is ApiResult.Ok -> {
                lines = r.value
                message = if (r.value.isEmpty()) "No departures near here right now." else null
            }
            else -> message = r.problem()
        }
        loading = false
    }
    RepeatWhileVisible(3_000) { now = parisNow() }

    // The vehicles of the closest lines, so they can be shown moving on the map.
    LaunchedEffect(lines) {
        val ids = lines.take(8).mapNotNull { it.departures.firstOrNull()?.vehicleJourneyId }
        if (ids.isNotEmpty()) journeys = app.liveLines.journeys(ids)
    }

    LaunchedEffect(scene, origin) {
        val s = scene ?: return@LaunchedEffect
        val at = origin ?: return@LaunchedEffect
        if (app.location.permitted()) s.showMyLocation(center = false)
        s.flyTo(at, 15.2)
        moved = false
    }
    LaunchedEffect(scene, lines) {
        val s = scene ?: return@LaunchedEffect
        s.dots("stops", lines.map { it.stop }.distinctBy { it.id }.mapNotNull { st ->
            st.pos?.let { MapDot(it, st.id, st.name, color = 0xFF2B2E33.toInt(), stroke = 0xFFE4E5E8.toInt()) }
        }, radius = 5f)
        val shown = lines.take(8).mapNotNull { l -> l.departures.firstOrNull()?.routeId?.let { it to l } }.distinctBy { it.first }
        val drawn = shown.flatMap { (routeId, l) -> app.liveLines.shape(routeId).map { MapLine(it, l.line.tint().argb()) } }
        s.lines("routes", drawn, width = 3.5f, casing = true)
    }
    LaunchedEffect(scene, now, journeys, lines) {
        val s = scene ?: return@LaunchedEffect
        s.vehicles("buses", vehicleMarks(lines.take(8), journeys, now)) { k ->
            lines.firstOrNull { it.departures.firstOrNull()?.vehicleJourneyId == k }?.let { open(app, lines, it, onOpenLine) }
        }
    }

    Column(Modifier.fillMaxSize().background(Live.Base)) {
        Box(Modifier.fillMaxWidth().weight(0.5f)) {
            LuneMap(Modifier.fillMaxSize(), zoom = 14.5, compassTopDp = 128) { s ->
                // Created in drawing order, lowest first.
                s.lines("routes", emptyList(), width = 3.5f, casing = true)
                s.dots("stops", emptyList(), radius = 5f, labelMinZoom = 15.5f) { id ->
                    lines.firstOrNull { it.stop.id == id }?.stop?.let(onOpenStop)
                }
                s.onUserMove = { moved = true }
                scene = s
            }
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                RoundIcon(Icons.Filled.Settings, "Settings", onSettings)
                RoundIcon(Icons.Filled.LocationOn, "Lines around me", { askLocation() }, tint = if (located) Color(0xFF4A90E2) else Live.Text)
            }
            if (moved) {
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp)
                        .clip(RoundedCornerShape(50)).background(Live.Sheet)
                        .clickable { scene?.center()?.let { origin = it; located = false } ; moved = false }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Refresh, null, tint = Live.Text, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Lines in this area", style = LuneType.BodyStrong.copy(color = Live.Text, fontSize = 14.sp))
                }
            }
        }
        Column(Modifier.fillMaxWidth().weight(0.5f).background(Live.Sheet)) {
            WhereTo(onPlan)
            tracking?.let { t ->
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onOpenTrack).background(t.request.line.rowTint(0.22f))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(t.request.line.code, style = LuneType.Title.copy(color = t.request.line.readable(), fontWeight = FontWeight.Bold))
                    Spacer(Modifier.width(10.dp))
                    Text("Following → ${t.request.direction}", style = LuneType.BodyStrong.copy(color = Live.Text), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    LiveSignal(t.request.line.readable())
                }
            }
            message?.let {
                Banner(it, BannerTone.WARNING, if (key.isNullOrBlank()) "Add key" else null, Modifier.padding(12.dp)) { onSettings() }
            }
            when {
                loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Live.Muted, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(lines, key = { it.key }) { l ->
                        LineRow(l.line, l.direction, l.stop.name + (l.stop.distanceM?.let { " · ${distanceText(it)}" } ?: ""), l.departures, now) {
                            open(app, lines, l, onOpenLine)
                        }
                    }
                    if (!located && lines.isNotEmpty()) item {
                        Text(
                            "Showing lines around the map. Tap the location button for lines around you.",
                            style = LuneType.Small.copy(color = Live.Muted),
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
        }
    }
}

internal fun open(app: LuneApp, all: List<NearbyLine>, line: NearbyLine, onOpenLine: () -> Unit) {
    val options = NearbyLines.directionsOf(all, line.line)
    app.lineView.value = LineView(options, options.indexOfFirst { it.key == line.key }.coerceAtLeast(0))
    onOpenLine()
}

/** Badges for each line's next vehicle, where it is estimated to be now (only ones already on their way). */
fun vehicleMarks(lines: List<NearbyLine>, journeys: Map<String, VehicleJourney>, now: LocalDateTime): List<VehicleMark> =
    lines.mapNotNull { l ->
        val dep = l.departures.firstOrNull() ?: return@mapNotNull null
        val id = dep.vehicleJourneyId ?: return@mapNotNull null
        val j = journeys[id] ?: return@mapNotNull null
        val p = estimate(j, dep, now)
        if (p.state == VehicleState.NOT_STARTED || p.state == VehicleState.FINISHED) return@mapNotNull null
        p.pos?.let { VehicleMark(id, it, l.line.code, l.line.tint().argb(), l.line.onTint().argb()) }
    }

@Composable
private fun WhereTo(onPlan: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(16.dp)).background(Live.Raised)
            .clickable(onClick = onPlan).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, null, tint = Live.Text, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Text("Where to?", style = LuneType.Body.copy(color = Live.Text, fontSize = 19.sp))
    }
}

fun distanceText(m: Int): String = if (m < 1000) "$m m" else String.format(java.util.Locale.FRANCE, "%.1f km", m / 1000.0)
