package lune.app.ui.stops

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.sp
import lune.app.transit.LineView
import lune.app.transit.estimate
import lune.app.ui.components.RoundIcon
import lune.app.ui.live.Live
import lune.app.ui.live.LineRow
import lune.app.ui.live.argb
import lune.app.ui.live.onTint
import lune.app.ui.live.tint
import lune.app.ui.map.LuneMap
import lune.app.ui.map.MapDot
import lune.app.ui.map.MapLine
import lune.app.ui.map.MapScene
import lune.app.ui.map.PARIS_CENTER
import lune.app.ui.map.VehicleMark
import lune.core.geo.distanceMeters
import lune.core.transit.NearbyLine
import lune.core.transit.NearbyLines
import lune.core.transit.VehicleJourney
import lune.core.transit.VehicleState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import lune.app.LuneApp
import lune.app.transit.parisNow
import lune.app.transit.toTrackRequest
import lune.app.ui.components.Banner
import lune.app.ui.components.BannerTone
import lune.app.ui.components.Countdown
import lune.app.ui.components.DelayTag
import lune.app.ui.components.EmptyState
import lune.app.ui.components.FilterChip
import lune.app.ui.components.LineBadge
import lune.app.ui.components.Loading
import lune.app.ui.components.Panel
import lune.app.ui.components.RepeatWhileVisible
import lune.app.ui.components.ScreenHeader
import lune.app.ui.components.Tone
import lune.app.ui.components.hhmm
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.app.ui.theme.StarfieldBackground
import lune.core.transit.ApiResult
import lune.core.transit.Departure
import lune.core.transit.DeparturesBoard
import lune.core.transit.Mode
import lune.core.transit.Modes
import lune.core.transit.StopRef
import lune.core.transit.problem

/** Departures grouped the way people read a station screen: one row per line and direction. */
data class DepartureGroup(val key: String, val departures: List<Departure>) {
    val first get() = departures.first()
}

fun groupDepartures(deps: List<Departure>): List<DepartureGroup> =
    deps.groupBy { "${Modes.of(it.line.mode)}|${it.line.code}|${it.direction}" }
        .map { (k, v) -> DepartureGroup(k, v.sortedBy { it.time }) }
        .sortedWith(compareBy({ Modes.of(it.first.line.mode).ordinal }, { it.first.line.code.padStart(4, '0') }, { it.first.time }))

/**
 * A stop, live: a map of the vehicles on their way to it and the ones that have just left, and below it
 * every line leaving from here. Tapping a line (or a vehicle on the map) opens that line.
 */
@Composable
fun StopBoardScreen(stop: StopRef, onBack: () -> Unit, onOpenLine: () -> Unit, onSettings: () -> Unit) {
    val app = LuneApp.instance
    val scope = rememberCoroutineScope()
    val settings by app.places.settings.collectAsStateWithLifecycle()
    val prefs by app.transit.prefs.collectAsStateWithLifecycle()
    val favorite = prefs.favoriteStops.any { it.id == stop.id }
    var result by remember { mutableStateOf<ApiResult<DeparturesBoard>?>(null) }
    var modeFilter by remember { mutableStateOf<Mode?>(null) }
    var refreshTick by remember { mutableStateOf(0) }
    var now by remember { mutableStateOf(parisNow()) }
    var scene by remember { mutableStateOf<MapScene?>(null) }
    var fitted by remember { mutableStateOf(false) }
    var journeys by remember { mutableStateOf<Map<String, VehicleJourney>>(emptyMap()) }
    // Vehicles seen on the board, so ones that have just left can still be shown driving away.
    val seen = remember { LinkedHashMap<String, Departure>() }

    RepeatWhileVisible(30_000, stop.id, settings.primApiKey, refreshTick) {
        val t = parisNow()
        val r = app.navitia.departures(settings.primApiKey, stop.id, count = 40, from = t.minusMinutes(JUST_LEFT_MIN))
        // Keep showing the last board if a refresh fails.
        if (r is ApiResult.Ok || result !is ApiResult.Ok) result = r
        (r as? ApiResult.Ok)?.value?.departures?.forEach { d -> d.vehicleJourneyId?.let { seen[it] = d } }
        seen.entries.removeAll { it.value.time.isBefore(t.minusMinutes(JUST_LEFT_MIN)) }
        now = t
    }
    RepeatWhileVisible(3_000) { now = parisNow() }

    val board = (result as? ApiResult.Ok)?.value
    val upcoming = board?.departures.orEmpty().filter { !it.time.isBefore(now.minusSeconds(30)) }
    val incoming = upcoming.filter { it.time.isBefore(now.plusMinutes(40)) }.take(8)
    val departed = seen.values.filter { it.time.isBefore(now.minusSeconds(30)) }.sortedByDescending { it.time }.take(4)
    val onMap = incoming + departed

    LaunchedEffect(onMap.mapNotNull { it.vehicleJourneyId }.toSet()) {
        val ids = onMap.mapNotNull { it.vehicleJourneyId }
        if (ids.isNotEmpty()) journeys = journeys + app.liveLines.journeys(ids.filter { it !in journeys })
    }
    // Each line's route through the stop.
    LaunchedEffect(scene, onMap.map { NearbyLines.lineKey(it.line) + it.direction }.toSet(), journeys.size) {
        val s = scene ?: return@LaunchedEffect
        val routes = onMap.distinctBy { NearbyLines.lineKey(it.line) + "|" + it.direction }.flatMap { d ->
            val shape = d.routeId?.let { app.liveLines.shape(it) }.orEmpty()
            val path = shape.ifEmpty { listOfNotNull(d.vehicleJourneyId?.let { journeys[it] }?.stopTimes?.mapNotNull { it.pos }) }
            path.map { MapLine(it, d.line.tint().argb(), 0.85f) }
        }
        s.lines("routes", routes, width = 4f, casing = true)
    }
    LaunchedEffect(scene, now, journeys) {
        val s = scene ?: return@LaunchedEffect
        val marks = onMap.mapNotNull { d ->
            val id = d.vehicleJourneyId ?: return@mapNotNull null
            val j = journeys[id] ?: return@mapNotNull null
            val p = estimate(j, d, now)
            if (p.state == VehicleState.FINISHED || p.state == VehicleState.NOT_STARTED) return@mapNotNull null
            val left = d.time.isBefore(now.minusSeconds(30))
            p.pos?.let { VehicleMark(id, it, d.line.code, d.line.tint().argb(), d.line.onTint().argb(), if (left) 0.45f else 1f) }
        }
        s.vehicles("buses", marks) { id -> onMap.firstOrNull { it.vehicleJourneyId == id }?.let { openLine(app, stop, upcoming, it, onOpenLine) } }
        if (!fitted && stop.pos != null && journeys.isNotEmpty()) {
            val near = marks.filter { it.alpha == 1f }.map { it.pos }
                .sortedBy { distanceMeters(it, stop.pos!!) }.take(3).filter { distanceMeters(it, stop.pos!!) < 4_000 }
            s.fit(listOf(stop.pos!!) + near, paddingDp = 60, maxZoom = 15.5)
            fitted = true
        }
    }

    Column(Modifier.fillMaxSize().background(Live.Base)) {
        Box(Modifier.fillMaxWidth().weight(0.46f)) {
            LuneMap(Modifier.fillMaxSize(), center = stop.pos ?: PARIS_CENTER, zoom = 15.0, compassTopDp = 72) { s ->
                s.lines("routes", emptyList(), width = 4f, casing = true)
                s.dots("stop", listOfNotNull(stop.pos?.let { MapDot(it, stop.id, stop.name, color = android.graphics.Color.WHITE, stroke = 0xFF1D1E21.toInt()) }), radius = 8f, stroke = 3f, labelMinZoom = 11f)
                if (app.location.permitted()) s.showMyLocation(center = false)
                scene = s
            }
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoundIcon(Icons.Filled.Refresh, "Refresh", { refreshTick++ })
                    RoundIcon(
                        if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        if (favorite) "Remove from favourites" else "Add to favourites",
                        { scope.launch { app.transit.toggleFavoriteStop(stop) } },
                        tint = if (favorite) Tone.Bad else Live.Text,
                    )
                }
            }
            Row(
                Modifier.align(Alignment.BottomStart).padding(12.dp).clip(RoundedCornerShape(12.dp)).background(Live.Sheet.copy(alpha = 0.92f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Live.Text))
                Text("  coming in    ", style = LuneType.Small.copy(color = Live.Text, fontSize = 12.sp))
                Box(Modifier.size(10.dp).clip(CircleShape).background(Live.Text.copy(alpha = 0.4f)))
                Text("  just left", style = LuneType.Small.copy(color = Live.Text, fontSize = 12.sp))
            }
        }
        Column(Modifier.fillMaxWidth().weight(0.54f).background(Live.Sheet).navigationBarsPadding()) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp)) {
                Text(stop.name, style = LuneType.Title.copy(color = Live.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(stop.city ?: "Live departures", style = LuneType.Small.copy(color = Live.Muted))
            }
            when (val r = result) {
                null -> Loading()
                is ApiResult.Ok -> Board(r.value, upcoming, now, modeFilter, { modeFilter = it }) { dep -> openLine(app, stop, upcoming, dep, onOpenLine) }
                ApiResult.NoKey, ApiResult.Unauthorized -> Banner(r.problem()!!, BannerTone.WARNING, "Settings", Modifier.padding(12.dp), onAction = onSettings)
                is ApiResult.Failed -> Banner(r.message, BannerTone.ERROR, "Retry", Modifier.padding(12.dp)) { refreshTick++ }
            }
        }
    }
}

private const val JUST_LEFT_MIN = 8L

/** Opens [dep]'s line from this stop, with its other directions here to switch to. */
private fun openLine(app: LuneApp, stop: StopRef, upcoming: List<Departure>, dep: Departure, onOpenLine: () -> Unit) {
    val lineKey = NearbyLines.lineKey(dep.line)
    val options = upcoming.filter { NearbyLines.lineKey(it.line) == lineKey }.groupBy { it.direction }
        .map { (dir, deps) -> NearbyLine(deps.first().line, dir, stop, deps.take(3)) }
        .ifEmpty { listOf(NearbyLine(dep.line, dep.direction, stop, listOf(dep))) }
    app.lineView.value = LineView(options, options.indexOfFirst { it.direction == dep.direction }.coerceAtLeast(0))
    onOpenLine()
}

@Composable
private fun Board(
    board: DeparturesBoard,
    upcoming: List<Departure>,
    now: java.time.LocalDateTime,
    modeFilter: Mode?,
    onFilter: (Mode?) -> Unit,
    onOpen: (Departure) -> Unit,
) {
    val modes = upcoming.map { Modes.of(it.line.mode) }.distinct().sorted()
    val shown = groupDepartures(upcoming.filter { modeFilter == null || Modes.of(it.line.mode) == modeFilter })
    val disruptions = board.disruptions.values.filter { it.status != "past" }.sortedByDescending { it.blocking }

    LazyColumn(modifier = Modifier.fillMaxSize()) {
        if (modes.size > 1) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip("All", modeFilter == null) { onFilter(null) }
                    modes.forEach { m -> FilterChip(m.title, modeFilter == m) { onFilter(m) } }
                }
            }
        }
        items(disruptions.take(3), key = { "d" + it.id }) { d ->
            var open by remember { mutableStateOf(false) }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(14.dp)).clickable { open = !open }) {
                Banner(d.title ?: d.message.lineSequence().first(), if (d.blocking) BannerTone.ERROR else BannerTone.WARNING)
                if (open) Text(d.message, style = LuneType.Small, modifier = Modifier.padding(10.dp))
            }
        }
        if (shown.isEmpty()) {
            item { EmptyState("No departures soon", "Nothing leaves this stop in the next while. Try the planner for other options.", Modifier.padding(16.dp)) }
        }
        items(shown, key = { it.key }) { g ->
            val first = g.first
            val then = g.departures.drop(1).take(2).joinToString("  ·  ") { hhmm(it.time) }
            LineRow(first.line, first.direction, if (then.isEmpty()) first.line.label else "${first.line.label} · then $then", g.departures, now) { onOpen(first) }
        }
    }
}
