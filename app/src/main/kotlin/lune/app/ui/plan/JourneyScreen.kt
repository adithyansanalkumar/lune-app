package lune.app.ui.plan

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lune.app.LuneApp
import lune.app.transit.WakePlaces
import lune.app.ui.components.DelayTag
import lune.app.ui.components.LineBadge
import lune.app.ui.components.PrimaryButton
import lune.app.ui.components.RoundIcon
import lune.app.ui.components.Tone
import lune.app.ui.components.durationText
import lune.app.ui.components.hhmm
import lune.app.ui.components.parseHex
import lune.app.ui.map.LuneMap
import lune.app.ui.map.MapDot
import lune.app.ui.map.MapLine
import lune.app.ui.map.hexColor
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.core.network.RerNetwork
import lune.core.transit.Journey
import lune.core.transit.Section

fun journeyShareText(j: Journey): String {
    val rides = j.transitSections.joinToString(", then ") { "${it.line.label} from ${it.from.name} to ${it.to.name}" }
    return "My trip: leaving ${hhmm(j.departure)}, arriving ${hhmm(j.arrival)} (${durationText(j.durationS)}). $rides."
}

@Composable
fun JourneyScreen(onBack: () -> Unit, onWake: () -> Unit) {
    val app = LuneApp.instance
    val context = LocalContext.current
    val journey by app.selectedJourney.collectAsStateWithLifecycle()
    val j = journey
    if (j == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    var network by remember { mutableStateOf<RerNetwork?>(null) }
    LaunchedEffect(Unit) { network = app.network.network() }
    val last = j.finalRide()

    Box(Modifier.fillMaxSize().background(Night.Background)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().weight(0.42f)) {
                LuneMap(Modifier.fillMaxSize()) { m ->
                    val drawn = j.sections.filter { it.path.size >= 2 }
                    m.lines("walk", drawn.filter { it !is Section.Transit }.map { MapLine(it.path, 0xFFC9B8FF.toInt()) }, width = 3f, dashed = true)
                    m.lines("ride", drawn.filterIsInstance<Section.Transit>().map { MapLine(it.path, hexColor(it.line.color)) }, width = 5.5f, casing = true)
                    m.dots(
                        "stops",
                        j.transitSections.flatMap { listOf(it.from, it.to) }.mapIndexedNotNull { i, st -> st.pos?.let { MapDot(it, i.toString(), st.name) } },
                        radius = 5.5f,
                        labelMinZoom = 10f,
                    )
                    m.fit(j.sections.flatMap { it.path }.ifEmpty { j.transitSections.flatMap { listOfNotNull(it.from.pos, it.to.pos) } }, durationMs = 1000)
                }
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
                    RoundIcon(Icons.Filled.Share, "Share", {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, journeyShareText(j)), "Share"))
                    })
                }
            }
            Column(Modifier.fillMaxWidth().weight(0.58f).background(Tone.Surface).padding(horizontal = 16.dp).navigationBarsPadding()) {
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${hhmm(j.departure)} → ${hhmm(j.arrival)}", style = LuneType.Title, modifier = Modifier.weight(1f))
                    Text(durationText(j.durationS), style = LuneType.Title.copy(color = Night.Lilac))
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.weight(1f)) {
                    items(j.sections) { s -> SectionRow(s) }
                }
                if (last != null) {
                    PrimaryButton(
                        "Wake me before ${last.to.name}",
                        {
                            WakePlaces.forStop(last.to.name, last.to.pos, last.line, network)?.let {
                                app.pendingPlace.value = it
                                onWake()
                            }
                        },
                        Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        icon = Icons.Filled.Notifications,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionRow(s: Section) {
    Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).padding(vertical = 2.dp)) {
        Column(Modifier.width(52.dp).padding(top = 10.dp)) {
            s.departure?.let { Text(hhmm(it), style = LuneType.Small.copy(fontWeight = FontWeight.SemiBold, color = Night.Text)) }
        }
        val barColor = when (s) {
            is Section.Transit -> parseHex(s.line.color, Night.Lavender)
            else -> Night.Muted.copy(alpha = 0.4f)
        }
        Box(Modifier.width(if (s is Section.Transit) 6.dp else 3.dp).fillMaxHeight().padding(vertical = 4.dp).background(barColor))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            when (s) {
                is Section.Transit -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LineBadge(s.line)
                        Spacer(Modifier.width(10.dp))
                        Text("towards ${s.direction}", style = LuneType.Small, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        DelayTag(s.delayMinutes, s.baseDeparture != null)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(s.from.name, style = LuneType.BodyStrong)
                    val stopsCount = (s.stops.size - 1).coerceAtLeast(1)
                    Text("$stopsCount stop${if (stopsCount > 1) "s" else ""} · ${durationText(s.durationS)}", style = LuneType.Small)
                    Text("Get off at ${s.to.name}" + (s.arrival?.let { " · ${hhmm(it)}" } ?: ""), style = LuneType.Body.copy(color = Night.Lilac))
                }
                is Section.Walk -> Text(
                    "Walk ${durationText(s.durationS)}" + if (s.toName.isNotBlank()) " to ${s.toName}" else "",
                    style = LuneType.Body.copy(color = Color(0xFFD9D0FF)),
                )
                is Section.Wait -> Text("Wait ${durationText(s.durationS)}", style = LuneType.Small)
            }
        }
    }
}
