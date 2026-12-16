package lune.app.ui.traffic

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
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
import lune.app.ui.components.PrimaryButton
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
import lune.core.transit.Disruption
import lune.core.transit.LineAlerts
import lune.core.transit.LineHealth
import lune.core.transit.LineReport
import lune.core.transit.Mode
import lune.core.transit.Modes
import lune.core.transit.MyLine
import lune.core.transit.problem
import lune.core.transit.sameLine
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun TrafficScreen(onSettings: () -> Unit, onEditLines: () -> Unit, onPlan: () -> Unit) {
    val app = LuneApp.instance
    val prefs by app.transit.prefs.collectAsStateWithLifecycle()
    var result by remember { mutableStateOf<ApiResult<List<LineReport>>?>(null) }
    var force by remember { mutableIntStateOf(0) }
    var mine by rememberSaveable { mutableStateOf(true) }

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
            item { Segmented(mine) { mine = it } }
            when (val r = result) {
                null -> item { Loading() }
                is ApiResult.Ok -> if (mine) myLines(r.value, onEditLines, onPlan, onSettings) else allLines(r.value)
                else -> item { Banner(r.problem()!!, BannerTone.WARNING, "Settings", onAction = onSettings) }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun Segmented(mine: Boolean, onChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Tone.Surface).border(1.dp, Night.Lavender.copy(alpha = 0.18f), shape).padding(4.dp),
    ) {
        listOf(true to "My lines", false to "All lines").forEach { (value, label) ->
            val on = value == mine
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (on) Night.Lavender else Color.Transparent)
                    .clickable { onChange(value) }.padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = LuneType.BodyStrong.copy(color = if (on) Night.Background else Night.Muted))
            }
        }
    }
}

// ---- My lines ----

private fun androidx.compose.foundation.lazy.LazyListScope.myLines(
    reports: List<LineReport>,
    onEditLines: () -> Unit,
    onPlan: () -> Unit,
    onSettings: () -> Unit,
) {
    item {
        val app = LuneApp.instance
        val prefs by app.transit.prefs.collectAsStateWithLifecycle()
        if (prefs.favoriteLines.isEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                EmptyState(
                    "Choose the lines you take",
                    "Pick your bus, métro, tram or RER lines. Their problems show here first, and Lune can tell you about them.",
                )
                PrimaryButton("Choose my lines", onEditLines, Modifier.fillMaxWidth(), icon = Icons.Filled.Add)
            }
            return@item
        }
        val lines = LineAlerts.myLines(prefs.favoriteLines, reports)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Summary(lines)
            SectionLabel("My lines", action = "Edit my lines", onAction = onEditLines)
            lines.forEach { MyLineCard(it, onPlan) }
            AlertsRow(prefs.lineAlerts, prefs.alertTimes, onSettings)
        }
    }
}

@Composable
private fun Summary(lines: List<MyLine>) {
    val bad = lines.count { it.health != LineHealth.NORMAL }
    val interrupted = lines.any { it.health == LineHealth.INTERRUPTED }
    val color = when {
        bad == 0 -> Tone.Good
        interrupted -> Tone.Bad
        else -> Tone.Amber
    }
    val text = when {
        bad == 0 -> if (lines.size == 1) "Your line is running normally" else "All your lines are running normally"
        lines.size == 1 -> "Your line has a problem right now"
        else -> "$bad of your ${lines.size} lines ${if (bad == 1) "has a problem" else "have problems"} right now"
    }
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(color.copy(alpha = 0.10f)).border(1.dp, color.copy(alpha = 0.4f), shape).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (bad == 0) Icons.Filled.CheckCircle else Icons.Filled.Warning, null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = LuneType.BodyStrong.copy(color = Night.Text))
    }
}

private fun healthColor(h: LineHealth) = when (h) {
    LineHealth.INTERRUPTED -> Tone.Bad
    LineHealth.DISRUPTED -> Tone.Amber
    LineHealth.NORMAL -> Tone.Good
}

private fun healthLabel(my: MyLine): String = when (my.health) {
    LineHealth.INTERRUPTED -> "INTERRUPTED"
    LineHealth.NORMAL -> "Normal"
    LineHealth.DISRUPTED -> if (my.disruptions.all { isWorks(it) }) "WORKS" else "DISRUPTED"
}

private fun isWorks(d: Disruption): Boolean {
    val text = (d.title.orEmpty() + " " + d.severity.orEmpty() + " " + d.message.take(200)).lowercase()
    return listOf("travaux", "works", "work", "chantier").any { it in text }
}

@Composable
private fun MyLineCard(my: MyLine, onPlan: () -> Unit) {
    var open by rememberSaveable(my.line.lineId ?: my.line.label) { mutableStateOf(false) }
    val color = healthColor(my.health)
    if (my.health == LineHealth.NORMAL) {
        Panel(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LineBadge(my.line)
                Spacer(Modifier.width(12.dp))
                Text(my.line.label, style = LuneType.BodyStrong, modifier = Modifier.weight(1f))
                Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(6.dp))
                Text("Normal", style = LuneType.Small.copy(color = color))
            }
        }
        return
    }
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Tone.SurfaceHigh).border(1.dp, color.copy(alpha = 0.55f), shape)
            .clickable { open = !open }.padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            LineBadge(my.line)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(my.line.label, style = LuneType.BodyStrong, modifier = Modifier.weight(1f))
                    Text(healthLabel(my), style = LuneType.Label.copy(color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold))
                }
                val first = my.disruptions.first()
                Text(
                    first.title ?: first.message,
                    style = LuneType.Small.copy(color = Night.Text),
                    maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp),
                )
                if (!open) {
                    period(first)?.let { Text(it, style = LuneType.Small.copy(fontSize = 12.sp), modifier = Modifier.padding(top = 4.dp)) }
                    val more = my.disruptions.size - 1
                    Text(
                        if (more > 0) "+$more more · tap for details" else "Tap for details",
                        style = LuneType.Small.copy(fontSize = 12.sp, color = Night.Lilac), modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        if (open) {
            my.disruptions.forEachIndexed { i, d ->
                Column(Modifier.padding(top = 12.dp)) {
                    if (i > 0) d.title?.let { Text(it, style = LuneType.BodyStrong.copy(color = if (d.blocking) Tone.Bad else Night.Text)) }
                    if (d.message != d.title) Text(d.message, style = LuneType.Small.copy(color = Night.Text))
                    period(d)?.let { Text(it, style = LuneType.Small.copy(color = Night.Lilac), modifier = Modifier.padding(top = 4.dp)) }
                }
            }
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("Plan another way", onPlan, icon = Icons.Filled.Search)
            }
        }
    }
}

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

/** "Sat 20 Dec, 00:30 to Sun 21 Dec, 23:59", "Since 07:02" or "Until Sun 21 Dec, 23:59". */
private fun period(d: Disruption, now: LocalDateTime = LocalDateTime.now()): String? {
    fun at(t: LocalDateTime) = if (t.toLocalDate() == now.toLocalDate()) hhmm(t) else "${DAY.format(t)}, ${hhmm(t)}"
    val b = d.begin
    val e = d.end?.takeIf { it.year < 2100 }
    return when {
        b != null && b.isAfter(now) && e != null -> "${at(b)} to ${at(e)}"
        b != null && b.isAfter(now) -> "From ${at(b)}"
        e != null && b != null && b.toLocalDate() == now.toLocalDate() -> "Since ${hhmm(b)}, until ${at(e)}"
        e != null -> "Until ${at(e)}"
        b != null -> "Since ${at(b)}"
        else -> null
    }
}

@Composable
private fun AlertsRow(on: Boolean, times: List<Int>, onSettings: () -> Unit) {
    val app = LuneApp.instance
    val scope = rememberCoroutineScope()
    val askPermission = rememberNotificationPermission { granted -> scope.launch { app.transit.setLineAlerts(granted) } }
    Panel(Modifier.fillMaxWidth(), onClick = onSettings) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Notifications, null, tint = Night.Lilac, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Notify me about my lines", style = LuneType.Body)
                Text(
                    if (on && times.isNotEmpty()) "Checked at ${times.joinToString(" and ") { LineAlerts.format(it) }} · tap to change" else "Off · tap to set times",
                    style = LuneType.Small.copy(fontSize = 12.sp),
                )
            }
            Switch(
                checked = on,
                onCheckedChange = { want -> if (want) askPermission() else scope.launch { app.transit.setLineAlerts(false) } },
                colors = SwitchDefaults.colors(checkedTrackColor = Night.Lavender, checkedThumbColor = Night.Background),
            )
        }
    }
}

/** Asks for the notification permission when Android needs it; calls back with whether notifications may be shown. */
@Composable
fun rememberNotificationPermission(onResult: (Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onResult(it) }
    return {
        if (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) onResult(true) else launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

// ---- All lines ----

private fun androidx.compose.foundation.lazy.LazyListScope.allLines(reports: List<LineReport>) {
    item { AllLinesFilters(reports) }
}

@Composable
private fun AllLinesFilters(reports: List<LineReport>) {
    val app = LuneApp.instance
    val scope = rememberCoroutineScope()
    val prefs by app.transit.prefs.collectAsStateWithLifecycle()
    var mode by remember { mutableStateOf<Mode?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val modes = reports.map { Modes.of(it.line.mode) }.distinct().sorted()
    val q = RerNetwork.fold(query.trim())
    val shown = reports.filter { rep ->
        (mode == null || Modes.of(rep.line.mode) == mode) &&
            (q.isEmpty() || RerNetwork.fold(rep.line.code).contains(q) || RerNetwork.fold(rep.line.label).contains(q))
    }.sortedWith(compareBy({ !it.disruptions.any { d -> d.blocking } }, { Modes.of(it.line.mode).ordinal }, { it.line.code.padStart(4, '0') }))

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip("All", mode == null) { mode = null }
            modes.forEach { m -> FilterChip(m.title, mode == m) { mode = m } }
        }
        SearchBox(query, { query = it }, "Find a line, e.g. 91 or B", Modifier.fillMaxWidth())
        SectionLabel(if (shown.isEmpty()) "No disruptions" else "${shown.size} line${if (shown.size > 1) "s" else ""} affected")
        if (shown.isEmpty()) EmptyState("All clear", "No reported disruptions for these lines right now.")
        shown.forEach { rep ->
            ReportCard(rep, prefs.favoriteLines.any { it.sameLine(rep.line) }) {
                scope.launch { app.transit.toggleFavoriteLine(rep.line) }
            }
        }
    }
}

@Composable
private fun ReportCard(rep: LineReport, mine: Boolean, onToggleMine: () -> Unit) {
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
                IconButton(onClick = onToggleMine) {
                    Icon(
                        if (mine) Icons.Filled.Star else Icons.Outlined.Star,
                        if (mine) "Remove from my lines" else "Add to my lines",
                        tint = if (mine) Tone.Amber else Night.Muted,
                    )
                }
            }
            if (open) {
                rep.disruptions.forEach { d ->
                    Spacer(Modifier.height(10.dp))
                    d.title?.let { Text(it, style = LuneType.BodyStrong.copy(color = if (d.blocking) Tone.Bad else Night.Text)) }
                    Text(d.message, style = LuneType.Small.copy(color = Night.Text))
                    period(d)?.let { Text(it, style = LuneType.Small) }
                }
            } else if (rep.disruptions.size > 1) {
                Text("+${rep.disruptions.size - 1} more · tap for details", style = LuneType.Small, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}
