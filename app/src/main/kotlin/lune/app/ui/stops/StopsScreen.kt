package lune.app.ui.stops

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Place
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import lune.app.LuneApp
import lune.app.ui.components.Banner
import lune.app.ui.components.BannerTone
import lune.app.ui.components.EmptyState
import lune.app.ui.components.GhostButton
import lune.app.ui.components.Loading
import lune.app.ui.components.Panel
import lune.app.ui.components.ScreenHeader
import lune.app.ui.components.SearchBox
import lune.app.ui.components.SectionLabel
import lune.app.ui.components.Tone
import lune.app.ui.components.rememberLocationRequest
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.app.ui.theme.StarfieldBackground
import lune.core.transit.ApiResult
import lune.core.transit.PlaceKind
import lune.core.transit.StopRef
import lune.core.transit.map
import lune.core.transit.problem

@Composable
fun StopsScreen(onOpenStop: (StopRef) -> Unit, onSettings: () -> Unit) {
    val app = LuneApp.instance
    val scope = rememberCoroutineScope()
    val settings by app.places.settings.collectAsStateWithLifecycle()
    val prefs by app.transit.prefs.collectAsStateWithLifecycle()
    val key = settings.primApiKey

    var query by remember { mutableStateOf("") }
    var searchResult by remember { mutableStateOf<ApiResult<List<StopRef>>?>(null) }
    var nearby by remember { mutableStateOf<ApiResult<List<StopRef>>?>(null) }
    var locating by remember { mutableStateOf(false) }
    var locationProblem by remember { mutableStateOf<String?>(null) }

    fun loadNearby() {
        scope.launch {
            locating = true
            locationProblem = null
            val pos = app.location.get()
            if (pos == null) {
                locationProblem = "Couldn't get your location. Turn location on and try again."
            } else {
                nearby = app.navitia.nearbyStops(key, pos)
            }
            locating = false
        }
    }
    val askLocation = rememberLocationRequest { ok -> if (ok) loadNearby() else locationProblem = "Allow location to see stops around you." }

    LaunchedEffect(Unit) { if (app.location.permitted() && nearby == null) loadNearby() }
    LaunchedEffect(query, key) {
        if (query.trim().length < 2) {
            searchResult = null
            return@LaunchedEffect
        }
        delay(350) // debounce typing
        searchResult = app.navitia.searchPlaces(key, query.trim(), stopsOnly = true)
            .map { hits -> hits.filter { it.kind == PlaceKind.STOP }.map { StopRef(it.id, it.name, it.pos) } }
    }

    StarfieldBackground {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { ScreenHeader("Stops", subtitle = "Live departures · bus, métro, tram, RER") }
            item { SearchBox(query, { query = it }, "Search a stop or station", Modifier.fillMaxWidth()) }
            if (key.isNullOrBlank()) {
                item {
                    Banner(
                        "Live departures need your free Île-de-France Mobilités key (the same one used for RER delays).",
                        BannerTone.WARNING, "Add key", onAction = onSettings,
                    )
                }
            }

            if (query.trim().length >= 2) {
                when (val r = searchResult) {
                    null -> item { Loading(text = "Searching…") }
                    is ApiResult.Ok -> {
                        if (r.value.isEmpty()) item { EmptyState("No stops found", "Try another spelling, or the town name.") }
                        items(r.value, key = { "s" + it.id }) { s -> StopRow(s, prefs.favoriteStops.any { it.id == s.id }) { onOpenStop(s) } }
                    }
                    else -> item { Banner(r.problem()!!, BannerTone.ERROR) }
                }
                return@LazyColumn
            }

            if (prefs.favoriteStops.isNotEmpty()) {
                item { SectionLabel("Favourite stops") }
                items(prefs.favoriteStops, key = { "f" + it.id }) { s -> StopRow(s, true) { onOpenStop(s) } }
            }

            item {
                SectionLabel("Around you", action = if (nearby != null) "Refresh" else null, onAction = { askLocation() })
            }
            when {
                locating -> item { Loading(text = "Finding stops around you…") }
                locationProblem != null -> item { Banner(locationProblem!!, BannerTone.WARNING, "Try again") { askLocation() } }
                nearby == null -> item {
                    Panel(Modifier.fillMaxWidth()) {
                        Column {
                            Text("See the stops within a short walk, with their next departures.", style = LuneType.Small)
                            Spacer(Modifier.size(10.dp))
                            GhostButton("Use my location", { askLocation() }, icon = Icons.Filled.LocationOn)
                        }
                    }
                }
                else -> when (val r = nearby) {
                    is ApiResult.Ok -> {
                        if (r.value.isEmpty()) item { EmptyState("No stops nearby", "Nothing within 600 m of you.") }
                        items(r.value, key = { "n" + it.id }) { s -> StopRow(s, prefs.favoriteStops.any { it.id == s.id }) { onOpenStop(s) } }
                    }
                    else -> item { Banner(r!!.problem()!!, BannerTone.WARNING, if (r == ApiResult.NoKey) "Add key" else null, onAction = onSettings) }
                }
            }
            item { Spacer(Modifier.size(24.dp)) }
        }
    }
}

@Composable
fun StopRow(stop: StopRef, favorite: Boolean, onClick: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (favorite) Icons.Filled.Favorite else Icons.Filled.Place, null, tint = if (favorite) Tone.Bad else Night.Lavender, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stop.name, style = LuneType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = listOfNotNull(stop.distanceM?.let { "$it m · ${(it / 80).coerceAtLeast(1)} min walk" }, stop.city).joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, style = LuneType.Small)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Night.Muted)
        }
    }
}
