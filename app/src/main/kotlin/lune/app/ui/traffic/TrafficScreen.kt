package lune.app.ui.traffic

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import lune.app.LuneApp
import lune.app.ui.components.Banner
import lune.app.ui.components.BannerTone
import lune.app.ui.components.EmptyState
import lune.app.ui.components.FilterChip
import lune.app.ui.components.LineBadge
import lune.app.ui.components.Loading
import lune.app.ui.components.Panel
import lune.app.ui.components.RepeatWhileVisible
import lune.app.ui.components.ScreenHeader
import lune.app.ui.components.SearchBox
import lune.app.ui.components.SectionLabel
import lune.app.ui.components.Tone
import lune.app.ui.components.hhmm
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.app.ui.theme.StarfieldBackground
import lune.core.network.RerNetwork
import lune.core.transit.ApiResult
import lune.core.transit.LineReport
import lune.core.transit.Mode
import lune.core.transit.Modes
import lune.core.transit.problem
import lune.core.transit.sameLine

@Composable
fun TrafficScreen(onSettings: () -> Unit) {
    val app = LuneApp.instance
    val scope = rememberCoroutineScope()
    val prefs by app.transit.prefs.collectAsStateWithLifecycle()
    var result by remember { mutableStateOf<ApiResult<List<LineReport>>?>(null) }
    var mode by remember { mutableStateOf<Mode?>(null) }
    var query by remember { mutableStateOf("") }
    var force by remember { mutableStateOf(0) }

    RepeatWhileVisible(120_000, force) {
        result = app.traffic.get(force = force > 0)
    }

    StarfieldBackground {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                ScreenHeader("Traffic", subtitle = "Disruptions & works") {
                    IconButton(onClick = { result = null; force++ }) { Icon(Icons.Filled.Refresh, "Refresh", tint = Night.Text) }
                }
            }
            when (val r = result) {
                null -> item { Loading() }
                is ApiResult.Ok -> {
                    val reports = r.value
                    val modes = reports.map { Modes.of(it.line.mode) }.distinct().sorted()
                    item {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip("All", mode == null) { mode = null }
                            modes.forEach { m -> FilterChip(m.title, mode == m) { mode = m } }
                        }
                    }
                    item { SearchBox(query, { query = it }, "Find a line, e.g. 91 or B", Modifier.fillMaxWidth()) }
                    val q = RerNetwork.fold(query.trim())
                    val shown = reports.filter { rep ->
                        (mode == null || Modes.of(rep.line.mode) == mode) &&
                            (q.isEmpty() || RerNetwork.fold(rep.line.code).contains(q) || RerNetwork.fold(rep.line.label).contains(q))
                    }.sortedWith(compareBy({ rep -> prefs.favoriteLines.none { it.sameLine(rep.line) } }, { !it.disruptions.any { d -> d.blocking } }, { Modes.of(it.line.mode).ordinal }, { it.line.code.padStart(4, '0') }))

                    val favs = prefs.favoriteLines
                    if (favs.isNotEmpty() && q.isEmpty() && mode == null) {
                        item { SectionLabel("Your lines") }
                        item {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                favs.forEach { line ->
                                    val disrupted = reports.any { it.line.sameLine(line) }
                                    Panel {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            LineBadge(line, height = 22.dp)
                                            Spacer(Modifier.width(8.dp))
                                            Icon(
                                                if (disrupted) Icons.Filled.Warning else Icons.Filled.CheckCircle, null,
                                                tint = if (disrupted) Tone.Amber else Tone.Good, modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item { SectionLabel(if (shown.isEmpty()) "No disruptions" else "${shown.size} line${if (shown.size > 1) "s" else ""} affected") }
                    if (shown.isEmpty()) item { EmptyState("All clear", "No reported disruptions for these lines right now.") }
                    items(shown, key = { (it.line.lineId ?: it.line.label) + it.disruptions.first().id }) { rep ->
                        ReportCard(rep, prefs.favoriteLines.any { it.sameLine(rep.line) }) {
                            scope.launch { app.transit.toggleFavoriteLine(rep.line) }
                        }
                    }
                }
                else -> item { Banner(r.problem()!!, BannerTone.WARNING, "Settings", onAction = onSettings) }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun ReportCard(rep: LineReport, favorite: Boolean, onFavorite: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val blocking = rep.disruptions.any { it.blocking }
    Panel(Modifier.fillMaxWidth(), onClick = { open = !open }, highlight = blocking) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LineBadge(rep.line)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(rep.line.label, style = LuneType.BodyStrong)
                    val first = rep.disruptions.first()
                    Text(
                        first.title ?: first.message.lineSequence().first(),
                        style = LuneType.Small.copy(color = if (blocking) Tone.Bad else Tone.Amber),
                        maxLines = if (open) 4 else 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onFavorite) {
                    Icon(if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Favourite line", tint = if (favorite) Tone.Bad else Night.Muted)
                }
            }
            if (open) {
                rep.disruptions.forEach { d ->
                    Spacer(Modifier.height(10.dp))
                    d.title?.let { Text(it, style = LuneType.BodyStrong.copy(color = if (d.blocking) Tone.Bad else Night.Text)) }
                    Text(d.message, style = LuneType.Small.copy(color = Night.Text))
                    val period = listOfNotNull(d.begin?.let { "from ${it.toLocalDate()} ${hhmm(it)}" }, d.end?.let { "until ${it.toLocalDate()} ${hhmm(it)}" })
                    if (period.isNotEmpty()) Text(period.joinToString(" "), style = LuneType.Small)
                }
            } else if (rep.disruptions.size > 1) {
                Text("+${rep.disruptions.size - 1} more · tap for details", style = LuneType.Small, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}
