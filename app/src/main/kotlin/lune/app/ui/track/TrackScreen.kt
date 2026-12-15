package lune.app.ui.track

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lune.app.LuneApp
import lune.app.transit.TrackState
import lune.app.transit.WakePlaces
import lune.app.ui.components.Banner
import lune.app.ui.components.BannerTone
import lune.app.ui.components.DelayTag
import lune.app.ui.components.LineBadge
import lune.app.ui.components.Loading
import lune.app.ui.components.RepeatWhileVisible
import lune.app.ui.components.RoundIcon
import lune.app.ui.components.Tone
import lune.app.ui.components.hhmm
import lune.app.ui.components.parseHex
import lune.app.ui.map.LuneMap
import lune.app.ui.map.MapDot
import lune.app.ui.map.MapLine
import lune.app.ui.map.MapScene
import lune.app.ui.map.hexColor
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.core.transit.VehicleState

fun statusLine(s: TrackState): String {
    val p = s.position ?: return "Locating the vehicle…"
    val stops = s.journey?.stopTimes ?: return ""
    fun mins(sec: Int) = ((sec + 59) / 60).let { if (it <= 1) "under a minute" else "$it min" }
    return when (p.state) {
        VehicleState.NOT_STARTED -> "Leaves ${stops.first().name} in ${mins(p.secondsToNext)}"
        VehicleState.AT_STOP -> "At ${stops[p.lastIndex].name}"
        VehicleState.MOVING -> "Next: ${stops[p.nextIndex].name} in ${mins(p.secondsToNext)}"
        VehicleState.FINISHED -> "Arrived at ${stops.last().name}"
    }
}

fun shareText(s: TrackState, stopIndex: Int?): String {
    val stops = s.journey?.stopTimes.orEmpty()
    val label = s.request.line.label
    val i = stopIndex ?: stops.lastIndex
    val eta = s.arrivals.getOrNull(i)?.let(::hhmm)
    val late = (s.delaySeconds / 60).takeIf { it > 0 }?.let { " (running $it min late)" } ?: ""
    return if (eta != null && i >= 0) "I'm on the $label towards ${s.request.direction}. Arriving at ${stops[i].name} around $eta$late."
    else "I'm on the $label towards ${s.request.direction}."
}

@Composable
fun TrackScreen(onBack: () -> Unit, onWake: () -> Unit) {
    val app = LuneApp.instance
    val context = LocalContext.current
    val state by app.tracking.state.collectAsStateWithLifecycle()
    val s = state
    if (s == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    var network by remember { mutableStateOf<lune.core.network.RerNetwork?>(null) }
    LaunchedEffect(Unit) { network = app.network.network() }
    RepeatWhileVisible(30_000, s.request.vehicleJourneyId) { app.tracking.refresh() }
    RepeatWhileVisible(3_000) { app.tracking.tick() }

    val line = s.request.line
    val lineColor = hexColor(line.color)
    var fitted by remember { mutableStateOf(false) }
    var follow by remember { mutableStateOf(true) }
    var scene by remember { mutableStateOf<MapScene?>(null) }
    val stops = s.journey?.stopTimes.orEmpty()
    val passedUntil = s.position?.lastIndex ?: -1
    // The route is split at the last stop passed (not at the estimate), so it never runs ahead of the gliding badge.
    LaunchedEffect(scene, s.journey, passedUntil) {
        val m = scene ?: return@LaunchedEffect
        val cut = passedUntil.coerceIn(0, (stops.size - 1).coerceAtLeast(0))
        val passed = stops.take(cut + 1).mapNotNull { it.pos }
        val ahead = stops.drop(cut).mapNotNull { it.pos }
        m.lines("route", listOf(MapLine(passed, PASSED, 0.55f), MapLine(ahead, lineColor)), width = 5f, glow = true)
        m.flow("route-flow", ahead, width = 2f)
        m.dots("stops", stops.mapIndexedNotNull { i, st ->
            st.pos?.let { p ->
                if (i <= passedUntil) MapDot(p, i.toString(), st.name, color = PASSED, stroke = 0xFFB9B2D6.toInt(), alpha = 0.7f)
                else MapDot(p, i.toString(), st.name, color = 0xFF120D2B.toInt(), stroke = android.graphics.Color.WHITE)
            }
        }, radius = 5f)
    }
    LaunchedEffect(scene, s.journey != null) {
        val m = scene ?: return@LaunchedEffect
        val points = stops.mapNotNull { it.pos }
        if (fitted || points.isEmpty()) return@LaunchedEffect
        val focus = s.position?.let { pos ->
            val from = (pos.lastIndex - 2).coerceAtLeast(0)
            val to = (pos.nextIndex + 4).coerceAtMost(stops.lastIndex)
            stops.subList(from, to + 1).mapNotNull { it.pos }
        }.orEmpty()
        m.fit(focus.ifEmpty { points }, durationMs = 1200)
        kotlinx.coroutines.delay(1300)
        fitted = true
    }
    LaunchedEffect(scene, s.position?.pos) {
        scene?.vehicle("vehicle", s.position?.pos, line.code, lineColor, hexColor(line.textColor, android.graphics.Color.WHITE), follow && fitted)
    }
    LaunchedEffect(scene, follow, fitted) { scene?.follow("vehicle", follow && fitted) }

    Box(Modifier.fillMaxSize().background(Night.Background)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().weight(0.46f)) {
                LuneMap(Modifier.fillMaxSize(), zoom = 13.0) { m ->
                    m.lines("route", emptyList(), width = 5f, glow = true)
                    m.flow("route-flow", emptyList(), width = 2f)
                    m.dots("stops", emptyList(), radius = 5f, stroke = 2f, labelMinZoom = 11.5f)
                    // Panning the map yourself stops the camera following the vehicle.
                    m.onUserMove = { follow = false }
                    if (app.location.permitted()) m.showMyLocation(center = false)
                    scene = m
                }
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RoundIcon(Icons.Filled.LocationOn, if (follow) "Stop following" else "Follow vehicle", { follow = !follow }, tint = if (follow) Night.Lilac else Night.Text)
                        RoundIcon(Icons.Filled.Share, "Share arrival time", {
                            context.startActivity(
                                Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText(s, null)), "Share"),
                            )
                        })
                        RoundIcon(Icons.Filled.Close, "Stop tracking", { app.tracking.stop(); onBack() })
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().weight(0.54f)
                    .background(Tone.Surface)
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding(),
            ) {
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LineBadge(line, height = 30.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.request.direction, style = LuneType.Title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(statusLine(s), style = LuneType.Small.copy(color = Night.Lilac))
                    }
                    DelayTag(s.delaySeconds / 60, s.realtime)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Position estimated from live arrival times" + (s.updatedAt?.let { " · updated ${hhmm(it)}" } ?: ""),
                    style = LuneType.Label.copy(letterSpacing = androidx.compose.ui.unit.TextUnit.Unspecified),
                )
                Spacer(Modifier.height(10.dp))
                when {
                    s.error != null && s.journey == null -> Banner(s.error, BannerTone.ERROR)
                    s.journey == null -> Loading(text = "Loading the route…")
                    else -> StopTimeline(s) { index ->
                        val st = s.journey.stopTimes[index]
                        val place = WakePlaces.forStop(st.name, st.pos, line, network)
                        if (place != null) {
                            app.pendingPlace.value = place
                            onWake()
                        }
                    }
                }
            }
        }
    }
}

private val PASSED = 0xFF6E6690.toInt()

@Composable
private fun StopTimeline(s: TrackState, onWake: (Int) -> Unit) {
    val stops = s.journey!!.stopTimes
    val pos = s.position
    val listState = rememberLazyListState()
    val mine = stops.indexOfFirst { it.stopPointId == s.request.stopPointId }
    LaunchedEffect(pos?.lastIndex) {
        pos?.let { listState.animateScrollToItem((it.lastIndex - 1).coerceAtLeast(0)) }
    }
    val lineColor = parseHex(s.request.line.color, Night.Lavender)
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        itemsIndexed(stops) { i, st ->
            val passed = pos != null && (i < pos.lastIndex || (i == pos.lastIndex && pos.state == VehicleState.MOVING) || pos.state == VehicleState.FINISHED && i < stops.lastIndex)
            val current = pos != null && i == pos.lastIndex && pos.state == VehicleState.AT_STOP
            val next = pos != null && i == pos.nextIndex && pos.state == VehicleState.MOVING
            Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(28.dp).fillMaxSize(), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(4.dp).fillMaxSize().background(if (passed) Night.Muted.copy(alpha = 0.3f) else lineColor))
                    Box(
                        Modifier.size(if (current || next) 16.dp else 11.dp)
                            .clip(CircleShape)
                            .background(if (passed) Tone.Surface else Night.Background)
                            .border(3.dp, if (current || next) Night.Lilac else if (passed) Night.Muted.copy(alpha = 0.5f) else lineColor, CircleShape),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        st.name,
                        style = (if (current || next || i == mine) LuneType.BodyStrong else LuneType.Body).copy(
                            color = if (passed) Night.Muted.copy(alpha = 0.6f) else Night.Text,
                        ),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    val tag = when {
                        current -> "Vehicle is here"
                        next -> "Next stop"
                        i == mine -> "Your stop"
                        else -> null
                    }
                    tag?.let { Text(it, style = LuneType.Small.copy(color = Night.Lilac, fontWeight = FontWeight.SemiBold)) }
                }
                Text(
                    s.arrivals.getOrNull(i)?.let(::hhmm) ?: "",
                    style = LuneType.Small.copy(color = if (passed) Night.Muted.copy(alpha = 0.5f) else Night.Text, fontWeight = FontWeight.SemiBold),
                )
                if (!passed) {
                    IconButton(onClick = { onWake(i) }) {
                        Icon(Icons.Filled.Notifications, "Wake me before ${st.name}", tint = Night.Lavender, modifier = Modifier.size(20.dp))
                    }
                } else {
                    Spacer(Modifier.width(48.dp))
                }
            }
        }
        item {
            Text(
                "Tap the bell next to a stop and Lune wakes you before it, even with the phone on silent.",
                style = LuneType.Small,
                modifier = Modifier.padding(vertical = 14.dp).clip(RoundedCornerShape(10.dp)),
            )
        }
    }
}
