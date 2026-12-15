package lune.app.ui.stops

import androidx.compose.foundation.background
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

@Composable
fun StopBoardScreen(stop: StopRef, onBack: () -> Unit, onTrack: () -> Unit, onSettings: () -> Unit) {
    val app = LuneApp.instance
    val scope = rememberCoroutineScope()
    val settings by app.places.settings.collectAsStateWithLifecycle()
    val prefs by app.transit.prefs.collectAsStateWithLifecycle()
    val favorite = prefs.favoriteStops.any { it.id == stop.id }
    var result by remember { mutableStateOf<ApiResult<DeparturesBoard>?>(null) }
    var modeFilter by remember { mutableStateOf<Mode?>(null) }
    var refreshTick by remember { mutableStateOf(0) }
    var now by remember { mutableStateOf(parisNow()) }

    RepeatWhileVisible(30_000, stop.id, settings.primApiKey, refreshTick) {
        val r = app.navitia.departures(settings.primApiKey, stop.id)
        // Keep showing the last board if a refresh fails.
        if (r is ApiResult.Ok || result !is ApiResult.Ok) result = r
        now = parisNow()
    }
    RepeatWhileVisible(10_000) { now = parisNow() }

    StarfieldBackground {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
            ScreenHeader(stop.name, subtitle = stop.city ?: "Live departures", onBack = onBack) {
                IconButton(onClick = { refreshTick++ }) { Icon(Icons.Filled.Refresh, "Refresh", tint = Night.Text) }
                IconButton(onClick = { scope.launch { app.transit.toggleFavoriteStop(stop) } }) {
                    Icon(
                        if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        if (favorite) "Remove from favourites" else "Add to favourites",
                        tint = if (favorite) Tone.Bad else Night.Text,
                    )
                }
            }
            when (val r = result) {
                null -> Loading()
                is ApiResult.Ok -> Board(r.value, now, modeFilter, { modeFilter = it }) { dep ->
                    dep.toTrackRequest(stop.id, stop.name)?.let {
                        app.tracking.start(it)
                        onTrack()
                    }
                }
                ApiResult.NoKey, ApiResult.Unauthorized -> Banner(r.problem()!!, BannerTone.WARNING, "Settings", onAction = onSettings)
                is ApiResult.Failed -> Banner(r.message, BannerTone.ERROR, "Retry") { refreshTick++ }
            }
        }
    }
}

@Composable
private fun Board(
    board: DeparturesBoard,
    now: java.time.LocalDateTime,
    modeFilter: Mode?,
    onFilter: (Mode?) -> Unit,
    onTrack: (Departure) -> Unit,
) {
    val upcoming = board.departures.filter { !it.time.isBefore(now.minusMinutes(1)) }
    val modes = upcoming.map { Modes.of(it.line.mode) }.distinct().sorted()
    val shown = groupDepartures(upcoming.filter { modeFilter == null || Modes.of(it.line.mode) == modeFilter })
    val disruptions = board.disruptions.values.filter { it.status != "past" }.sortedByDescending { it.blocking }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        if (modes.size > 1) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip("All", modeFilter == null) { onFilter(null) }
                    modes.forEach { m -> FilterChip(m.title, modeFilter == m) { onFilter(m) } }
                }
            }
        }
        items(disruptions.take(3), key = { "d" + it.id }) { d ->
            var open by remember { mutableStateOf(false) }
            Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable { open = !open }) {
                Banner(d.title ?: d.message.lineSequence().first(), if (d.blocking) BannerTone.ERROR else BannerTone.WARNING)
                if (open) Text(d.message, style = LuneType.Small, modifier = Modifier.padding(10.dp))
            }
        }
        if (shown.isEmpty()) {
            item { EmptyState("No departures soon", "Nothing leaves this stop in the next while. Pull up the planner for other options.") }
        }
        items(shown, key = { it.key }) { g -> GroupRow(g, now, onTrack) }
        item {
            Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.LocationOn, null, tint = Night.Muted, modifier = Modifier.padding(end = 6.dp))
                Text("Tap a time to follow that vehicle live on the map.", style = LuneType.Small)
            }
        }
    }
}

@Composable
private fun GroupRow(g: DepartureGroup, now: java.time.LocalDateTime, onTrack: (Departure) -> Unit) {
    val first = g.first
    Panel(Modifier.fillMaxWidth(), onClick = { onTrack(first) }) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LineBadge(first.line)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(first.direction, style = LuneType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(hhmm(first.time) + "  ", style = LuneType.Small)
                        DelayTag(first.delayMinutes, first.realtime)
                        if (first.disruptionIds.isNotEmpty()) Text("  ·  disrupted", style = LuneType.Small.copy(color = Tone.Amber))
                    }
                }
                Countdown(first.minutesFrom(now), first.realtime)
            }
            if (g.departures.size > 1) {
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Then", style = LuneType.Small, modifier = Modifier.align(Alignment.CenterVertically))
                    g.departures.drop(1).take(3).forEach { d ->
                        val m = d.minutesFrom(now)
                        Text(
                            if (m <= 0) "now" else "$m min",
                            style = LuneType.Small.copy(color = if (d.realtime) Tone.Good else Night.Text, fontWeight = FontWeight.SemiBold),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Night.Lavender.copy(alpha = 0.10f))
                                .clickable { onTrack(d) }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }
    }
}
