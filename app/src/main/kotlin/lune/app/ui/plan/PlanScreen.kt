@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package lune.app.ui.plan

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import lune.app.LuneApp
import lune.app.transit.parisNow
import lune.app.ui.components.Banner
import lune.app.ui.components.BannerTone
import lune.app.ui.components.EmptyState
import lune.app.ui.components.FilterChip
import lune.app.ui.components.LineBadge
import lune.app.ui.components.Loading
import lune.app.ui.components.Panel
import lune.app.ui.components.ScreenHeader
import lune.app.ui.components.SearchBox
import lune.app.ui.components.SectionLabel
import lune.app.ui.components.Tone
import lune.app.ui.components.durationText
import lune.app.ui.components.hhmm
import lune.app.ui.components.rememberLocationRequest
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.app.ui.theme.StarfieldBackground
import lune.core.network.RerNetwork
import lune.core.place.PinPlace
import lune.core.place.Place
import lune.core.place.StationPlace
import lune.core.transit.ApiResult
import lune.core.transit.Endpoint
import lune.core.transit.Journey
import lune.core.transit.PlaceHit
import lune.core.transit.PlaceKind
import lune.core.transit.Section
import lune.core.transit.problem
import java.time.LocalDateTime
import java.time.LocalTime

enum class TimeMode(val label: String) { NOW("Leave now"), DEPART("Depart at"), ARRIVE("Arrive by") }

/** The planner form. Kept for the app's lifetime, so switching tabs doesn't lose it. */
data class PlanForm(
    val from: PlaceHit? = null, // null = my location
    val to: PlaceHit? = null,
    val mode: TimeMode = TimeMode.NOW,
    val time: LocalTime = LocalTime.now(lune.app.transit.PARIS).withSecond(0).withNano(0),
)

object PlanMemory {
    var form = PlanForm()
    var results: ApiResult<List<Journey>>? = null
}

private const val SAVED_PREFIX = "lune:"

fun savedPlaceHit(place: Place, network: RerNetwork?): PlaceHit? {
    val pos = when (place) {
        is StationPlace -> network?.stations?.get(place.stationId)?.pos
        is PinPlace -> place.pos
    } ?: return null
    return PlaceHit(SAVED_PREFIX + place.id, place.name, PlaceKind.OTHER, pos)
}

private fun endpoint(hit: PlaceHit): Endpoint =
    if (hit.id.startsWith(SAVED_PREFIX) && hit.pos != null) Endpoint.Coord(hit.pos!!) else Endpoint.Id(hit.id)

private enum class Editing { FROM, TO }

@Composable
fun PlanScreen(onOpenJourney: () -> Unit, onSettings: () -> Unit) {
    val app = LuneApp.instance
    val scope = rememberCoroutineScope()
    val settings by app.places.settings.collectAsStateWithLifecycle()
    val places by app.places.places.collectAsStateWithLifecycle()
    val prefs by app.transit.prefs.collectAsStateWithLifecycle()
    var network by remember { mutableStateOf<RerNetwork?>(null) }
    LaunchedEffect(Unit) { network = app.network.network() }

    var form by remember { mutableStateOf(PlanMemory.form) }
    var results by remember { mutableStateOf(PlanMemory.results) }
    var loading by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Editing?>(if (PlanMemory.form.to == null) Editing.TO else null) }
    var query by remember { mutableStateOf("") }
    var suggestions by remember { mutableStateOf<ApiResult<List<PlaceHit>>?>(null) }
    var pickTime by remember { mutableStateOf(false) }
    var locationProblem by remember { mutableStateOf<String?>(null) }

    fun update(f: PlanForm) {
        form = f
        PlanMemory.form = f
    }

    fun search() {
        val to = form.to ?: return
        scope.launch {
            loading = true
            locationProblem = null
            val from: Endpoint? = form.from?.let(::endpoint) ?: app.location.get()?.let { Endpoint.Coord(it) }
            if (from == null) {
                locationProblem = "Couldn't get your location. Choose a starting point, or turn location on."
                loading = false
                return@launch
            }
            val at: LocalDateTime? = when (form.mode) {
                TimeMode.NOW -> null
                else -> {
                    val today = parisNow()
                    var t = today.toLocalDate().atTime(form.time)
                    if (t.isBefore(today.minusMinutes(30))) t = t.plusDays(1) // a time earlier than now means tomorrow
                    t
                }
            }
            val r = app.navitia.journeys(settings.primApiKey, from, endpoint(to), at, form.mode == TimeMode.ARRIVE)
            results = r
            PlanMemory.results = r
            loading = false
        }
    }
    val askLocation = rememberLocationRequest { ok ->
        if (ok) search() else locationProblem = "Allow location to plan from where you are, or choose a starting point."
    }
    fun go() {
        if (form.from == null && !app.location.permitted()) askLocation() else search()
    }

    LaunchedEffect(query, editing, settings.primApiKey) {
        if (editing == null || query.trim().length < 2) {
            suggestions = null
            return@LaunchedEffect
        }
        delay(350)
        suggestions = app.navitia.searchPlaces(settings.primApiKey, query.trim(), stopsOnly = false)
    }

    fun choose(hit: PlaceHit?) {
        val f = when (editing) {
            Editing.FROM -> form.copy(from = hit)
            Editing.TO -> form.copy(to = hit)
            null -> form
        }
        update(f)
        if (hit != null && !hit.id.startsWith(SAVED_PREFIX)) scope.launch { app.transit.addRecent(hit) }
        editing = null
        query = ""
        if (f.to != null) go()
    }

    StarfieldBackground {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { ScreenHeader("Plan a trip", subtitle = "All of Île-de-France, with live times") }
            if (settings.primApiKey.isNullOrBlank()) {
                item { Banner("Journey planning needs your free Île-de-France Mobilités key.", BannerTone.WARNING, "Add key", onAction = onSettings) }
            }
            item {
                Panel(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            EndRow("From", form.from?.name ?: "My location", Icons.Filled.LocationOn, editing == Editing.FROM) {
                                editing = Editing.FROM; query = ""
                            }
                            Box(Modifier.padding(start = 46.dp).fillMaxWidth().height(1.dp).background(Night.Lavender.copy(alpha = 0.15f)))
                            EndRow("To", form.to?.name ?: "Where to?", Icons.Filled.Place, editing == Editing.TO, placeholder = form.to == null) {
                                editing = Editing.TO; query = ""
                            }
                        }
                        IconButton(onClick = {
                            if (form.from != null || form.to != null) {
                                update(form.copy(from = form.to, to = form.from))
                                if (form.to != null) go()
                            }
                        }) { Icon(Icons.Filled.Refresh, "Swap", tint = Night.Lilac) }
                    }
                }
            }

            if (editing != null) {
                item {
                    SearchBox(
                        query, { query = it },
                        if (editing == Editing.FROM) "Starting point: address, stop, place" else "Destination: address, stop, place",
                        Modifier.fillMaxWidth(),
                    )
                }
                if (query.trim().length >= 2) {
                    when (val r = suggestions) {
                        null -> item { Loading(text = "Searching…") }
                        is ApiResult.Ok -> {
                            if (r.value.isEmpty()) item { EmptyState("Nothing found", "Try a street, a stop or a town.") }
                            items(r.value, key = { "q" + it.id }) { hit -> HitRow(hit) { choose(hit) } }
                        }
                        else -> item { Banner(r.problem()!!, BannerTone.ERROR) }
                    }
                } else {
                    if (editing == Editing.FROM) item { HitRow(null, "My location") { choose(null) } }
                    val saved = places.mapNotNull { savedPlaceHit(it, network) }
                    if (saved.isNotEmpty()) {
                        item { SectionLabel("Your places") }
                        items(saved, key = { "p" + it.id }) { hit -> HitRow(hit, icon = Icons.Filled.Home) { choose(hit) } }
                    }
                    if (prefs.favoriteStops.isNotEmpty()) {
                        item { SectionLabel("Favourite stops") }
                        items(prefs.favoriteStops, key = { "f" + it.id }) { s ->
                            val hit = PlaceHit(s.id, s.name, PlaceKind.STOP, s.pos)
                            HitRow(hit, icon = Icons.Filled.Star) { choose(hit) }
                        }
                    }
                    if (prefs.recentPlaces.isNotEmpty()) {
                        item { SectionLabel("Recent", action = "Clear", onAction = { scope.launch { app.transit.clearRecents() } }) }
                        items(prefs.recentPlaces, key = { "r" + it.id }) { hit -> HitRow(hit, icon = Icons.Filled.DateRange) { choose(hit) } }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
                return@LazyColumn
            }

            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TimeMode.entries.forEach { m ->
                        FilterChip(m.label, form.mode == m) {
                            update(form.copy(mode = m))
                            if (m == TimeMode.NOW) go() else pickTime = true
                        }
                    }
                    if (form.mode != TimeMode.NOW) {
                        Text(
                            hhmm(LocalDateTime.of(java.time.LocalDate.now(), form.time)),
                            style = LuneType.BodyStrong.copy(color = Night.Lilac),
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { pickTime = true }.padding(8.dp),
                        )
                    }
                }
            }
            locationProblem?.let { item { Banner(it, BannerTone.WARNING) } }
            when {
                form.to == null -> item { EmptyState("Where are you going?", "Pick a destination: an address, a stop, or one of your places.") }
                loading -> item { Loading(text = "Finding the best routes…") }
                else -> when (val r = results) {
                    null -> item {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            lune.app.ui.components.PrimaryButton("Find routes", { go() }, icon = Icons.Filled.Search)
                        }
                    }
                    is ApiResult.Ok -> {
                        if (r.value.isEmpty()) item { EmptyState("No routes found", "Try another time or a nearby stop.") }
                        items(r.value) { j ->
                            JourneyCard(j) {
                                app.selectedJourney.value = j
                                onOpenJourney()
                            }
                        }
                    }
                    else -> item { Banner(r.problem()!!, BannerTone.ERROR, if (r == ApiResult.NoKey) "Add key" else "Retry") { if (r == ApiResult.NoKey) onSettings() else go() } }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (pickTime) {
        val state = rememberTimePickerState(form.time.hour, form.time.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            containerColor = Tone.Surface,
            confirmButton = {
                TextButton(onClick = {
                    update(form.copy(time = LocalTime.of(state.hour, state.minute)))
                    pickTime = false
                    go()
                }) { Text("Done", style = LuneType.BodyStrong.copy(color = Night.Lilac)) }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancel", style = LuneType.Small) } },
            title = { Text(form.mode.label, style = LuneType.Title) },
            text = {
                TimePicker(
                    state,
                    colors = TimePickerDefaults.colors(
                        clockDialColor = Tone.SurfaceHigh,
                        selectorColor = Night.Lavender,
                        timeSelectorSelectedContainerColor = Night.Lavender.copy(alpha = 0.3f),
                        timeSelectorUnselectedContainerColor = Tone.SurfaceHigh,
                    ),
                )
            },
        )
    }
}

@Composable
private fun EndRow(label: String, value: String, icon: ImageVector, active: Boolean, placeholder: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)
            .background(if (active) Night.Lavender.copy(alpha = 0.08f) else androidx.compose.ui.graphics.Color.Transparent)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Night.Lavender, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column {
            Text(label.uppercase(), style = LuneType.Label.copy(fontSize = 9.sp))
            Text(value, style = LuneType.BodyStrong.copy(color = if (placeholder) Night.Muted else Night.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun HitRow(hit: PlaceHit?, title: String? = null, icon: ImageVector? = null, onClick: () -> Unit) {
    val ic = icon ?: when (hit?.kind) {
        null -> Icons.Filled.LocationOn
        PlaceKind.STOP -> Icons.Filled.Place
        else -> Icons.Filled.Search
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(Tone.Surface), contentAlignment = Alignment.Center) {
            Icon(ic, null, tint = Night.Lavender, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title ?: hit?.name ?: "", style = LuneType.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val kind = when (hit?.kind) {
                PlaceKind.STOP -> "Stop"
                PlaceKind.ADDRESS -> "Address"
                PlaceKind.POI -> "Place"
                PlaceKind.CITY -> "Town"
                else -> null
            }
            kind?.let { Text(it, style = LuneType.Small) }
        }
    }
}

@Composable
fun JourneyCard(j: Journey, onClick: () -> Unit) {
    val now = parisNow()
    val leaveIn = java.time.Duration.between(now, j.departure).toMinutes()
    val delayed = j.transitSections.maxOfOrNull { it.delayMinutes } ?: 0
    Panel(Modifier.fillMaxWidth(), onClick = onClick) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${hhmm(j.departure)} → ${hhmm(j.arrival)}", style = LuneType.Title, modifier = Modifier.weight(1f))
                Text(durationText(j.durationS), style = LuneType.Title.copy(color = Night.Lilac))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                j.sections.filter { it !is Section.Wait && (it !is Section.Walk || it.durationS >= 60) }.forEachIndexed { i, s ->
                    if (i > 0) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Night.Muted, modifier = Modifier.size(16.dp))
                    when (s) {
                        is Section.Transit -> LineBadge(s.line, height = 24.dp)
                        is Section.Walk -> Text("Walk ${(s.durationS + 59) / 60}", style = LuneType.Small.copy(fontWeight = FontWeight.SemiBold))
                        else -> Unit
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            val parts = buildList {
                add(if (j.transfers == 0) "Direct" else if (j.transfers == 1) "1 change" else "${j.transfers} changes")
                if (j.walkingS > 0) add("${(j.walkingS + 59) / 60} min walk")
                j.co2Grams?.let { add("%.0f g CO₂".format(it)) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(parts.joinToString(" · "), style = LuneType.Small, modifier = Modifier.weight(1f))
                if (leaveIn in 0..90) Text(if (leaveIn <= 0) "Leave now" else "Leave in $leaveIn min", style = LuneType.Small.copy(color = Tone.Good, fontWeight = FontWeight.SemiBold))
            }
            if (delayed > 0) Text("Running up to $delayed min late", style = LuneType.Small.copy(color = Tone.Amber))
        }
    }
}

/** Last stop of the last vehicle ride: where a sleeper wants to be woken. */
fun Journey.finalRide(): Section.Transit? = transitSections.lastOrNull()
