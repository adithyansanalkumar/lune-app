package lune.app.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import lune.app.LuneApp
import lune.app.ui.components.EmptyState
import lune.app.ui.components.GhostButton
import lune.app.ui.components.Panel
import lune.app.ui.components.ScreenHeader
import lune.app.ui.components.SectionLabel
import lune.app.ui.components.Tone
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.app.ui.theme.PlanetIcon
import lune.app.ui.theme.StarfieldBackground
import lune.core.history.TripOutcome
import lune.core.history.TripStats
import lune.core.history.TripStatsCalculator
import java.text.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date

@Composable
fun HistoryScreen(onBack: () -> Unit) {
    val app = LuneApp.instance
    val scope = rememberCoroutineScope()
    val history by app.history.history.collectAsStateWithLifecycle()
    val stats = remember(history) { TripStatsCalculator.compute(history.trips, Instant.now(), ZoneId.systemDefault()) }
    var confirmClear by remember { mutableStateOf(false) }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    StarfieldBackground {
        LazyColumn(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { ScreenHeader("Your trips", subtitle = "History & stats", onBack = onBack) }
            item { StatsPanel(stats) }
            item { SectionLabel("Recent trips") }
            if (history.trips.isEmpty()) item { EmptyState("No trips yet", "Trips you start with Lune show up here.") }
            items(history.trips.take(100), key = { it.id }) { t ->
                Panel(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PlanetIcon(t.placeName, size = 34.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.placeName, style = LuneType.BodyStrong)
                            Text(fmt.format(Date(t.startMs)) + (t.minutes?.let { " · $it min" } ?: ""), style = LuneType.Small)
                        }
                        val (label, color) = when (t.outcome) {
                            TripOutcome.WOKEN -> "Woken" to Tone.Good
                            TripOutcome.CANCELLED -> "Cancelled" to Night.Muted
                            TripOutcome.RUNNING -> "Running" to Night.Lilac
                            TripOutcome.ENDED -> "Ended" to Night.Muted
                        }
                        Text(label, style = LuneType.Small.copy(color = color))
                    }
                }
            }
            if (history.trips.isNotEmpty()) {
                item {
                    GhostButton(
                        if (confirmClear) "Tap again to delete all history" else "Clear history",
                        {
                            if (confirmClear) scope.launch { app.history.clear() }
                            confirmClear = !confirmClear
                        },
                        color = if (confirmClear) Tone.Bad else Night.Muted,
                    )
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
fun StatsPanel(stats: TripStats, compact: Boolean = false) {
    Panel(Modifier.fillMaxWidth(), highlight = true) {
        Column {
            Row {
                Stat("This week", stats.tripsThisWeek.toString(), "trips", Modifier.weight(1f))
                Stat("On board", (stats.minutesThisWeek / 60).let { h -> if (h > 0) "${h}h${"%02d".format(stats.minutesThisWeek % 60)}" else "${stats.minutesThisWeek}" }, if (stats.minutesThisWeek >= 60) "" else "min", Modifier.weight(1f))
                Stat("Streak", stats.streakDays.toString(), if (stats.streakDays == 1) "day" else "days", Modifier.weight(1f))
            }
            Spacer(Modifier.height(14.dp))
            WeekBars(stats.weekByDay)
            if (!compact) {
                Spacer(Modifier.height(14.dp))
                Row {
                    Stat("All time", stats.totalTrips.toString(), "trips", Modifier.weight(1f))
                    Stat("Average", stats.averageMinutes?.toString() ?: "–", "min", Modifier.weight(1f))
                    Stat("Wake-ups", stats.wakeUps.toString(), "", Modifier.weight(1f))
                }
                stats.topPlace?.let {
                    Spacer(Modifier.height(10.dp))
                    Text("Most travelled to: $it", style = LuneType.Small)
                }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, unit: String, modifier: Modifier) {
    Column(modifier) {
        Text(label.uppercase(), style = LuneType.Label)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = LuneType.Title)
            if (unit.isNotEmpty()) Text(" $unit", style = LuneType.Small, modifier = Modifier.padding(bottom = 2.dp))
        }
    }
}

@Composable
private fun WeekBars(days: List<Int>) {
    val max = (days.maxOrNull() ?: 0).coerceAtLeast(1)
    val today = java.time.LocalDate.now().dayOfWeek.value - 1
    Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { i, d ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val h = (40f * days.getOrElse(i) { 0 } / max).coerceAtLeast(3f)
                Box(
                    Modifier.fillMaxWidth().height(h.dp).clip(RoundedCornerShape(4.dp))
                        .background(if (i == today) Night.Lilac else Night.Lavender.copy(alpha = if (days.getOrElse(i) { 0 } > 0) 0.6f else 0.15f)),
                )
                Spacer(Modifier.height(4.dp))
                Text(d, style = LuneType.Label.copy(color = if (i == today) Night.Lilac else Night.Muted))
            }
        }
    }
}
