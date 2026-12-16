package lune.app.ui.traffic

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import lune.app.LuneApp
import lune.app.ui.components.Banner
import lune.app.ui.components.BannerTone
import lune.app.ui.components.FilterChip
import lune.app.ui.components.LineBadge
import lune.app.ui.components.Loading
import lune.app.ui.components.PrimaryButton
import lune.app.ui.components.ScreenHeader
import lune.app.ui.components.SearchBox
import lune.app.ui.components.SectionLabel
import lune.app.ui.components.Tone
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.app.ui.theme.StarfieldBackground
import lune.core.transit.ApiResult
import lune.core.transit.LineStyle
import lune.core.transit.Mode
import lune.core.transit.Modes
import lune.core.transit.NearbyLines
import lune.core.transit.problem
import lune.core.transit.sameLine

/** A line offered in the picker, with why it's suggested ("Stop 120 m away"). */
private data class Choice(val line: LineStyle, val note: String?)

private val PICKER_MODES = listOf(Mode.BUS, Mode.RER, Mode.METRO, Mode.TRAM, Mode.TRAIN)

/** Choose the lines whose problems show first in Traffic and get notified. */
@Composable
fun MyLinesScreen(onDone: () -> Unit) {
    val app = LuneApp.instance
    val scope = rememberCoroutineScope()
    val selected = remember { mutableStateListOf<LineStyle>().apply { addAll(app.transit.prefs.value.favoriteLines) } }
    var query by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf<Mode?>(null) }
    var results by remember { mutableStateOf<ApiResult<List<LineStyle>>?>(null) }
    var nearby by remember { mutableStateOf<List<Choice>?>(null) }

    // Search as you type, a moment after the last key.
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isEmpty()) { results = null; return@LaunchedEffect }
        delay(300)
        results = null
        results = app.navitia.searchLines(app.places.settings.value.primApiKey, q)
    }
    // Lines that stop near you, closest first.
    LaunchedEffect(Unit) {
        val pos = if (app.location.permitted()) app.location.get() else null
        if (pos == null) { nearby = emptyList(); return@LaunchedEffect }
        val r = app.liveLines.nearby(pos, radiusM = 600, stops = 6)
        nearby = (r as? ApiResult.Ok)?.value.orEmpty()
            .sortedBy { it.stop.distanceM ?: Int.MAX_VALUE }
            .distinctBy { NearbyLines.lineKey(it.line) }
            .map { Choice(it.line, listOfNotNull(it.stop.name, it.stop.distanceM?.let { m -> "$m m" }).joinToString(" · ")) }
    }

    val askPermission = rememberNotificationPermission { granted ->
        scope.launch {
            if (!granted) app.transit.setLineAlerts(false)
            onDone()
        }
    }
    fun isOn(l: LineStyle) = selected.any { it.sameLine(l) }
    fun toggle(l: LineStyle) { if (isOn(l)) selected.removeAll { it.sameLine(l) } else selected.add(l) }
    fun shown(l: LineStyle) = mode == null || Modes.of(l.mode) == mode

    StarfieldBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            LazyColumn(
                Modifier.weight(1f).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item { ScreenHeader("My lines", onBack = onDone) }
                item {
                    Text(
                        "Problems on these lines show first in Traffic, and Lune notifies you about them at the times set in Settings.",
                        style = LuneType.Small,
                    )
                }
                item { SearchBox(query, { query = it }, "Find a line, e.g. 91 or B", Modifier.fillMaxWidth()) }
                item {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip("All", mode == null) { mode = null }
                        PICKER_MODES.forEach { m -> FilterChip(m.title, mode == m) { mode = m } }
                    }
                }
                if (selected.isNotEmpty()) {
                    item { SectionLabel("Selected · ${selected.size}") }
                    item {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            selected.toList().forEach { l -> SelectedChip(l) { toggle(l) } }
                        }
                    }
                }
                if (query.isNotBlank()) {
                    item { SectionLabel("Results") }
                    when (val r = results) {
                        null -> item { Loading(text = "Searching lines…") }
                        is ApiResult.Ok -> {
                            val list = r.value.filter(::shown)
                            if (list.isEmpty()) item { Text("No line matches \"${query.trim()}\".", style = LuneType.Small) }
                            else item { ChoiceList(list.map { Choice(it, it.network) }, ::isOn, ::toggle) }
                        }
                        else -> item { Banner(r.problem()!!, BannerTone.WARNING) }
                    }
                } else {
                    item { SectionLabel("Near you") }
                    when (val n = nearby) {
                        null -> item { Loading(text = "Finding lines near you…") }
                        else -> {
                            val list = n.filter { shown(it.line) }
                            if (list.isEmpty()) item {
                                Text(
                                    if (app.location.permitted()) "No lines found near you. Search for a line above." else "Search for a line above, or allow location to see lines near you.",
                                    style = LuneType.Small,
                                )
                            } else item { ChoiceList(list, ::isOn, ::toggle) }
                        }
                    }
                    val others = selected.filter { s -> shown(s) && nearby.orEmpty().none { it.line.sameLine(s) } }
                    if (others.isNotEmpty()) {
                        item { SectionLabel("Your other lines") }
                        item { ChoiceList(others.map { Choice(it, null) }, ::isOn, ::toggle) }
                    }
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
            PrimaryButton(
                when (selected.size) {
                    0 -> "Save (no lines)"
                    1 -> "Save 1 line"
                    else -> "Save ${selected.size} lines"
                },
                onClick = {
                    scope.launch {
                        app.transit.setFavoriteLines(selected.toList())
                        if (selected.isNotEmpty() && app.transit.prefs.value.lineAlerts) askPermission() else onDone()
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
        }
    }
}

@Composable
private fun SelectedChip(line: LineStyle, onRemove: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Tone.SurfaceHigh).clickable(onClick = onRemove)
            .padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineBadge(line, height = 24.dp)
        Spacer(Modifier.width(6.dp))
        Icon(Icons.Filled.Close, "Remove ${line.label}", tint = Night.Muted, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun ChoiceList(choices: List<Choice>, isOn: (LineStyle) -> Boolean, toggle: (LineStyle) -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Tone.Surface).border(1.dp, Night.Lavender.copy(alpha = 0.14f), shape),
    ) {
        choices.forEachIndexed { i, c ->
            val on = isOn(c.line)
            Row(
                Modifier.fillMaxWidth().clickable { toggle(c.line) }.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LineBadge(c.line)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.line.label, style = LuneType.BodyStrong)
                    c.note?.takeIf { it.isNotBlank() }?.let { Text(it, style = LuneType.Small.copy(fontSize = 12.sp), maxLines = 1) }
                }
                Box(
                    Modifier.size(24.dp).clip(CircleShape)
                        .background(if (on) Night.Lavender else androidx.compose.ui.graphics.Color.Transparent)
                        .border(2.dp, if (on) Night.Lavender else Night.Lavender.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (on) Icon(Icons.Filled.Check, "Selected", tint = Night.Background, modifier = Modifier.size(16.dp))
                }
            }
            if (i < choices.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(Night.Lavender.copy(alpha = 0.08f)))
        }
    }
}
