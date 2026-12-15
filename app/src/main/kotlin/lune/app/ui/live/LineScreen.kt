package lune.app.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import lune.app.LuneApp
import lune.app.transit.WakePlaces
import lune.app.transit.arrivalsFor
import lune.app.transit.boardingIndex
import lune.app.transit.estimate
import lune.app.transit.parisNow
import lune.app.transit.toTrackRequest
import lune.app.ui.components.LineBadge
import lune.app.ui.components.RepeatWhileVisible
import lune.app.ui.components.RoundIcon
import lune.app.ui.components.hhmm
import lune.app.ui.map.LuneMap
import lune.app.ui.map.MapDot
import lune.app.ui.map.MapLine
import lune.app.ui.map.MapScene
import lune.app.ui.map.VehicleMark
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Sora
import lune.core.geo.LatLon
import lune.core.geo.distanceMeters
import lune.core.network.RerNetwork
import lune.core.transit.Departure
import lune.core.transit.LineStyle
import lune.core.transit.Modes
import lune.core.transit.NearbyLines
import lune.core.transit.StopRef
import lune.core.transit.VehicleJourney
import lune.core.transit.VehicleState
import lune.core.transit.sameLine
import java.time.LocalDateTime
import kotlin.math.ceil

/**
 * One line, in one direction, from one stop: the route on a map with its vehicles moving live, the next
 * departures, and every stop still to come with its time. GO follows the chosen vehicle.
 */
@Composable
fun LineScreen(onBack: () -> Unit, onTrack: () -> Unit, onWake: () -> Unit, onOpenStop: (StopRef) -> Unit) {
    val app = LuneApp.instance
    val view by app.lineView.collectAsStateWithLifecycle()
    val v = view
    if (v == null || v.options.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val settings by app.places.settings.collectAsStateWithLifecycle()
    val prefs by app.transit.prefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val cur = v.current
    val line = cur.line
    val stop = cur.stop
    val tint = line.tint()
    val accent = line.readable()

    var deps by remember(cur.key) { mutableStateOf(cur.departures) }
    var otherLines by remember(cur.key) { mutableStateOf<List<LineStyle>>(emptyList()) }
    var selectedId by remember(cur.key) { mutableStateOf<String?>(null) }
    var journeys by remember { mutableStateOf<Map<String, VehicleJourney>>(emptyMap()) }
    var me by remember { mutableStateOf<LatLon?>(null) }
    var now by remember { mutableStateOf(parisNow()) }
    var scene by remember { mutableStateOf<MapScene?>(null) }
    var fittedFor by remember { mutableStateOf<String?>(null) }
    var wakeMode by remember { mutableStateOf(false) }
    var network by remember { mutableStateOf<RerNetwork?>(null) }
    LaunchedEffect(Unit) {
        network = app.network.network()
        if (app.location.permitted()) me = app.location.get()
    }

    RepeatWhileVisible(30_000, stop.id, cur.key) {
        val board = app.navitia.departures(settings.primApiKey, stop.id, count = 40).valueOrNull() ?: return@RepeatWhileVisible
        val t = parisNow()
        val mine = board.departures.filter {
            NearbyLines.lineKey(it.line) == NearbyLines.lineKey(line) && it.direction == cur.direction && !it.time.isBefore(t.minusSeconds(30))
        }
        if (mine.isNotEmpty()) deps = mine
        otherLines = board.departures.map { it.line }.filter { NearbyLines.lineKey(it) != NearbyLines.lineKey(line) }
            .distinctBy { NearbyLines.lineKey(it) }.take(8)
    }
    RepeatWhileVisible(3_000) { now = parisNow() }

    val shown = deps.take(3)
    val selected = shown.firstOrNull { it.vehicleJourneyId == selectedId } ?: shown.firstOrNull()
    val journey = selected?.vehicleJourneyId?.let { journeys[it] }

    LaunchedEffect(shown.mapNotNull { it.vehicleJourneyId }) {
        val ids = shown.mapNotNull { it.vehicleJourneyId }
        if (ids.isNotEmpty()) journeys = journeys + app.liveLines.journeys(ids)
    }

    // Route, stops and the walk to the stop.
    LaunchedEffect(scene, selected?.routeId, journey?.id) {
        val s = scene ?: return@LaunchedEffect
        val shape = selected?.routeId?.let { app.liveLines.shape(it) }.orEmpty()
        val path = shape.ifEmpty { listOfNotNull(journey?.stopTimes?.mapNotNull { it.pos }) }
        s.lines("route", path.map { MapLine(it, tint.argb()) }, width = 6f, casing = true)
        s.dots("stops", journey?.stopTimes.orEmpty().mapIndexedNotNull { i, st ->
            st.pos?.let { MapDot(it, i.toString(), st.name, color = 0xFF1D1E21.toInt(), stroke = tint.argb()) }
        }, radius = 3.5f)
    }
    LaunchedEffect(scene, me, stop.pos) {
        val s = scene ?: return@LaunchedEffect
        val a = me
        val b = stop.pos
        s.lines("walk", if (a != null && b != null && distanceMeters(a, b) < 3_000) listOf(MapLine(listOf(a, b), 0xFFB9BCC2.toInt())) else emptyList(), width = 3f, dashed = true)
        s.dots("board", listOfNotNull(b?.let { MapDot(it, stop.id, stop.name, color = android.graphics.Color.WHITE, stroke = tint.argb()) }), radius = 7f, stroke = 3f)
    }
    // Vehicles: the next three on this line, estimated where they are now.
    LaunchedEffect(scene, now, journeys, shown, selected?.vehicleJourneyId) {
        val s = scene ?: return@LaunchedEffect
        val marks = shown.mapNotNull { d ->
            val id = d.vehicleJourneyId ?: return@mapNotNull null
            val j = journeys[id] ?: return@mapNotNull null
            val p = estimate(j, d, now)
            if (p.state == VehicleState.FINISHED) return@mapNotNull null
            p.pos?.let { VehicleMark(id, it, line.code, tint.argb(), line.onTint().argb(), if (d === selected) 1f else 0.7f) }
        }
        s.vehicles("line", marks) { id -> selectedId = id }
        if (fittedFor != cur.key && (journey != null || shown.isEmpty())) {
            val focus = listOfNotNull(stop.pos, me?.takeIf { m -> stop.pos?.let { distanceMeters(m, it) < 2_000 } == true }) +
                marks.firstOrNull { it.key == selected?.vehicleJourneyId }?.pos.let { listOfNotNull(it) }
            if (focus.isNotEmpty()) {
                s.fit(focus, paddingDp = 70, maxZoom = 15.5)
                fittedFor = cur.key
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Live.Base)) {
        Box(Modifier.fillMaxWidth().weight(0.44f)) {
            LuneMap(Modifier.fillMaxSize(), center = stop.pos ?: lune.app.ui.map.PARIS_CENTER, zoom = 14.5, compassTopDp = 200) { s ->
                s.lines("walk", emptyList(), width = 3f, dashed = true)
                s.lines("route", emptyList(), width = 6f, casing = true)
                s.dots("stops", emptyList(), radius = 3.5f, labelMinZoom = 14.5f)
                s.dots("board", emptyList(), radius = 7f, stroke = 3f, labelMinZoom = 12f)
                if (app.location.permitted()) s.showMyLocation(center = false)
                scene = s
            }
            Column(Modifier.statusBarsPadding().padding(12.dp)) {
                RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
                Spacer(Modifier.height(6.dp))
                Text(
                    line.code.ifBlank { line.label },
                    style = LuneType.Big.copy(
                        color = accent, fontSize = 64.sp, lineHeight = 66.sp, fontFamily = Sora,
                        shadow = Shadow(Color.Black.copy(alpha = 0.55f), blurRadius = 10f),
                    ),
                    maxLines = 1,
                )
                Text(
                    Modes.of(line.mode).title.uppercase(),
                    style = LuneType.Label.copy(color = line.onTint(), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(tint).padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Column(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val fav = prefs.favoriteLines.any { it.sameLine(line) }
                RoundIcon(Icons.Filled.Star, if (fav) "Remove from favourites" else "Add to favourites", {
                    scope.launch { app.transit.toggleFavoriteLine(line) }
                }, tint = if (fav) Color(0xFFFFC857) else Live.Text)
                RoundIcon(Icons.Filled.Notifications, "Wake me before my stop", { wakeMode = !wakeMode }, tint = if (wakeMode) accent else Live.Text)
                RoundIcon(Icons.Filled.LocationOn, "Show me and the stop", {
                    scene?.fit(listOfNotNull(stop.pos, me), paddingDp = 70, maxZoom = 16.0)
                })
            }
        }

        val arrivals = remember(journey, selected) { if (journey != null && selected != null) arrivalsFor(journey, selected) else emptyList() }
        val from = if (journey != null && selected != null) boardingIndex(journey, selected, stop.name) else 0
        val walkMin = me?.let { m -> stop.pos?.let { p -> ceil(distanceMeters(m, p) * 1.25 / 80.0).toInt().coerceAtLeast(1) } }

        LazyColumn(Modifier.fillMaxWidth().weight(0.56f).background(Live.Sheet).navigationBarsPadding()) {
            item {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                    if (v.options.size > 1) {
                        Row(
                            Modifier.clip(RoundedCornerShape(50)).background(Live.Raised).padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            v.options.forEachIndexed { i, _ ->
                                Box(
                                    Modifier.size(12.dp).clip(CircleShape).background(if (i == v.index) accent else Live.Muted.copy(alpha = 0.5f))
                                        .clickable { app.lineView.value = v.copy(index = i) },
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f).clickable(enabled = v.options.size > 1) {
                                app.lineView.value = v.copy(index = (v.index + 1) % v.options.size)
                            },
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(Modifier.padding(top = 4.dp).size(26.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
                                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Live.Base, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(cur.direction, style = LuneType.Title.copy(color = accent, fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold), maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(12.dp))
                        Box(
                            Modifier.size(width = 104.dp, height = 72.dp).clip(RoundedCornerShape(20.dp)).background(tint)
                                .clickable(enabled = selected?.vehicleJourneyId != null) {
                                    selected?.toTrackRequest(stop.id, stop.name)?.let {
                                        app.tracking.start(it)
                                        onTrack()
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("GO", style = LuneType.Big.copy(color = line.onTint(), fontSize = 36.sp, fontStyle = FontStyle.Italic, fontFamily = Sora))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    if (shown.isEmpty()) {
                        Text("No more departures from ${stop.name} in this direction for now.", style = LuneType.Body.copy(color = Live.Muted))
                    } else {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            shown.forEach { d ->
                                DepartureCard(d, now, line, selected = d === selected) { selectedId = d.vehicleJourneyId }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    selected?.let { StatusChip(it, accent) }
                    if (wakeMode) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Tap the stop where you get off, and Lune will wake you before it.",
                            style = LuneType.BodyStrong.copy(color = accent, fontSize = 14.sp),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }
            val stops = journey?.stopTimes.orEmpty()
            if (journey == null && shown.isNotEmpty()) {
                item { Text("Loading the stops…", style = LuneType.Small.copy(color = Live.Muted), modifier = Modifier.padding(16.dp)) }
            }
            itemsIndexed(stops.drop(from), key = { i, st -> "${i + from}|${st.stopPointId}" }) { i, st ->
                val index = i + from
                TimelineRow(
                    name = st.name,
                    time = arrivals.getOrNull(index),
                    accent = accent,
                    tint = tint,
                    first = i == 0,
                    last = index == stops.lastIndex,
                    walkMin = if (i == 0) walkMin else null,
                    badges = if (i == 0) otherLines else emptyList(),
                    onClick = {
                        if (wakeMode) {
                            WakePlaces.forStop(st.name, st.pos, line, network)?.let {
                                app.pendingPlace.value = it
                                wakeMode = false
                                onWake()
                            }
                        } else if (i == 0) {
                            onOpenStop(stop)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun DepartureCard(d: Departure, now: LocalDateTime, line: LineStyle, selected: Boolean, onClick: () -> Unit) {
    val w = whenOf(d, now)
    val bg = if (selected) line.tint() else line.rowTint(0.24f)
    val fg = if (selected) line.onTint() else line.readable()
    Column(
        Modifier.width(112.dp).heightIn(min = 120.dp).clip(RoundedCornerShape(20.dp)).background(bg).clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (w.unit.isNotEmpty() && !w.unit.startsWith("minute")) {
            Text(w.unit, style = LuneType.BodyStrong.copy(color = fg, fontSize = 13.sp), maxLines = 1)
        }
        Row(verticalAlignment = Alignment.Top) {
            Text(w.value, style = LuneType.Big.copy(color = fg, fontSize = if (w.value.length > 3) 28.sp else 44.sp, lineHeight = 46.sp), maxLines = 1)
            if (d.realtime) LiveSignal(fg, Modifier.padding(start = 2.dp, top = 6.dp), 14.dp)
        }
        if (w.unit.startsWith("minute")) Text(w.unit, style = LuneType.Small.copy(color = fg, fontSize = 13.sp))
        if (!d.realtime) {
            Spacer(Modifier.height(6.dp))
            Text(
                "SCHEDULED",
                style = LuneType.Label.copy(color = Live.Base, fontSize = 10.sp, fontWeight = FontWeight.Bold),
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(fg).padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun StatusChip(d: Departure, accent: Color) {
    val text = when {
        !d.realtime -> "Timetable time, no live data"
        d.delayMinutes >= 1 -> "${d.delayMinutes} min late"
        d.delayMinutes <= -1 -> "${-d.delayMinutes} min early"
        else -> "On time"
    }
    Row(
        Modifier.clip(RoundedCornerShape(14.dp)).background(Live.Raised).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (d.realtime) LiveSignal(accent, size = 12.dp)
        if (d.realtime) Spacer(Modifier.width(6.dp))
        Text(text + " · leaves " + hhmm(d.time), style = LuneType.BodyStrong.copy(color = Live.Text, fontSize = 14.sp))
    }
}

@Composable
private fun TimelineRow(
    name: String,
    time: LocalDateTime?,
    accent: Color,
    tint: Color,
    first: Boolean,
    last: Boolean,
    walkMin: Int?,
    badges: List<LineStyle>,
    onClick: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable(onClick = onClick).padding(horizontal = 16.dp)) {
        // The line's colour runs down the left like a track, with a dot for each stop.
        Box(Modifier.width(30.dp).heightIn(min = 58.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            Box(
                Modifier.width(12.dp).fillMaxHeight()
                    .padding(top = if (first) 18.dp else 0.dp, bottom = if (last) 40.dp else 0.dp)
                    .background(tint),
            )
            val dot = if (first || last) 22.dp else 12.dp
            Box(
                Modifier.padding(top = if (first || last) 16.dp else 21.dp).size(dot).clip(CircleShape)
                    .background(Color.White).border(if (first || last) 4.dp else 2.dp, tint, CircleShape),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
            walkMin?.let {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Person, null, tint = accent, modifier = Modifier.size(16.dp))
                    Text(" $it min walk", style = LuneType.BodyStrong.copy(color = accent, fontSize = 15.sp))
                }
            }
            Text(
                name,
                style = (if (first || last) LuneType.BodyStrong.copy(fontSize = 19.sp) else LuneType.Body).copy(color = Live.Text),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (badges.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    badges.take(6).forEach { LineBadge(it, height = 24.dp) }
                }
            }
        }
        Text(
            time?.let(::hhmm) ?: "",
            style = LuneType.BodyStrong.copy(color = accent, fontSize = 17.sp),
            modifier = Modifier.padding(top = if (walkMin != null) 34.dp else 14.dp),
        )
    }
}
