package lune.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import lune.app.ui.history.HistoryScreen
import lune.app.ui.home.HomeActions
import lune.app.ui.home.HomeScreen
import lune.app.ui.live.LineScreen
import lune.app.ui.live.LiveHomeScreen
import lune.app.ui.place.EditPlaceScreen
import lune.app.ui.plan.JourneyScreen
import lune.app.ui.plan.PlanScreen
import lune.app.ui.settings.SettingsScreen
import lune.app.ui.stops.StopBoardScreen
import lune.app.ui.stops.StopsScreen
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.app.ui.theme.NightSkyTheme
import lune.app.ui.track.TrackScreen
import lune.app.ui.traffic.MyLinesScreen
import lune.app.ui.traffic.TrafficScreen
import lune.app.ui.trip.LIVE_PLACE_ID
import lune.app.ui.trip.StartTripScreen
import lune.app.ui.trip.TripScreen
import lune.app.ui.update.worthShowingOnHome
import lune.core.geo.LatLon
import lune.core.network.RerNetwork
import lune.core.place.PinPlace
import lune.core.place.Place
import lune.core.place.StationPlace
import lune.core.transit.StopRef

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        takeOpenRequest(intent)
        setContent { NightSkyTheme { LuneNavHost() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeOpenRequest(intent)
    }

    private fun takeOpenRequest(intent: Intent?) {
        intent?.getStringExtra(EXTRA_OPEN)?.let { LuneApp.instance.pendingOpen.value = it }
        intent?.removeExtra(EXTRA_OPEN)
    }

    companion object {
        /** Screen to open on launch, used by notifications: "traffic". */
        const val EXTRA_OPEN = "lune.open"
    }
}

fun placeSubtitle(place: Place, network: RerNetwork?): String = when (place) {
    is StationPlace -> {
        val station = network?.stations?.get(place.stationId)
        if (network == null || station == null) "Station" else {
            val lines = network.linesServing(place.stationId).joinToString(", ") { "RER $it" }
            if (lines.isEmpty()) station.name else "${station.name} · $lines"
        }
    }
    is PinPlace -> "Map pin"
}

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    HOME("home", "Home", Icons.Filled.Home),
    PLAN("plan", "Plan", Icons.Filled.Search),
    MAP("map", "Live map", Icons.Filled.LocationOn),
    STOPS("stops", "Stops", Icons.Filled.Place),
    TRAFFIC("traffic", "Traffic", Icons.Filled.Warning),
}

/** Stop references travel through navigation as URL arguments. */
private fun stopRoute(s: StopRef): String {
    val pos = s.pos?.let { "&lat=${it.lat}&lon=${it.lon}" } ?: ""
    return "stop/${Uri.encode(s.id)}?name=${Uri.encode(s.name)}$pos" + (s.city?.let { "&city=${Uri.encode(it)}" } ?: "")
}

private fun NavHostController.openTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun LuneNavHost() {
    val app = LuneApp.instance
    val nav = rememberNavController()
    val places by app.places.places.collectAsStateWithLifecycle()
    val tripStatus by app.trip.state.collectAsStateWithLifecycle()
    val update by app.updater.state.collectAsStateWithLifecycle()
    var network by remember { mutableStateOf<RerNetwork?>(null) }
    LaunchedEffect(Unit) { network = app.network.network() }
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val tab = Tab.entries.firstOrNull { it.route == route }
    val openRequest by app.pendingOpen.collectAsStateWithLifecycle()
    LaunchedEffect(openRequest) {
        if (openRequest == "traffic") nav.openTab("traffic")
        if (openRequest != null) app.pendingOpen.value = null
    }

    val openStop: (StopRef) -> Unit = { nav.navigate(stopRoute(it)) }
    val openSettings: () -> Unit = { nav.navigate("settings") }

    Scaffold(
        containerColor = Night.Background,
        bottomBar = { if (tab != null) BottomBar(tab) { nav.openTab(it.route) } },
    ) { padding ->
        NavHost(nav, startDestination = "home", modifier = Modifier.padding(bottom = padding.calculateBottomPadding()).consumeWindowInsets(PaddingValues(bottom = padding.calculateBottomPadding()))) {
            composable("home") {
                HomeScreen(
                    places = places,
                    subtitle = { placeSubtitle(it, network) },
                    tripRunning = tripStatus != null,
                    showUpdate = update.worthShowingOnHome(),
                    actions = HomeActions(
                        onStartTrip = { nav.navigate("start/${it.id}") },
                        onEdit = { nav.navigate(if (it == null) "place/new" else "place/${it.id}") },
                        onOpenTrip = { nav.navigate("trip") },
                        onSettings = openSettings,
                        onOpenStop = openStop,
                        onOpenTrack = { nav.navigate("track") },
                        onHistory = { nav.navigate("history") },
                        onPlan = { nav.openTab("plan") },
                        onMap = { nav.openTab("map") },
                        onStops = { nav.openTab("stops") },
                        onTraffic = { nav.openTab("traffic") },
                    ),
                )
            }
            composable("plan") { PlanScreen(onOpenJourney = { nav.navigate("journey") }, onSettings = openSettings) }
            composable("map") {
                LiveHomeScreen(
                    onOpenLine = { nav.navigate("line") },
                    onOpenStop = openStop,
                    onPlan = { nav.openTab("plan") },
                    onOpenTrack = { nav.navigate("track") },
                    onSettings = openSettings,
                )
            }
            composable("line") {
                LineScreen(
                    onBack = { nav.popBackStack() },
                    onTrack = { nav.navigate("track") },
                    onWake = { nav.navigate("start/$LIVE_PLACE_ID") },
                    onOpenStop = openStop,
                )
            }
            composable("stops") { StopsScreen(onOpenStop = openStop, onSettings = openSettings) }
            composable("traffic") { TrafficScreen(onSettings = openSettings, onEditLines = { nav.navigate("mylines") }, onPlan = { nav.openTab("plan") }) }
            composable("mylines") { MyLinesScreen(onDone = { nav.popBackStack() }) }

            composable(
                "stop/{id}?name={name}&lat={lat}&lon={lon}&city={city}",
                arguments = listOf("name", "lat", "lon", "city").map { n ->
                    navArgument(n) { type = NavType.StringType; nullable = true; defaultValue = null }
                },
            ) { entry ->
                val a = entry.arguments
                val lat = a?.getString("lat")?.toDoubleOrNull()
                val lon = a?.getString("lon")?.toDoubleOrNull()
                val stop = StopRef(
                    id = a?.getString("id") ?: "",
                    name = a?.getString("name") ?: "Stop",
                    pos = if (lat != null && lon != null) LatLon(lat, lon) else null,
                    city = a?.getString("city"),
                )
                StopBoardScreen(stop, onBack = { nav.popBackStack() }, onOpenLine = { nav.navigate("line") }, onSettings = openSettings)
            }
            composable("track") { TrackScreen(onBack = { nav.popBackStack() }, onWake = { nav.navigate("start/$LIVE_PLACE_ID") }) }
            composable("journey") { JourneyScreen(onBack = { nav.popBackStack() }, onWake = { nav.navigate("start/$LIVE_PLACE_ID") }) }
            composable("history") { HistoryScreen(onBack = { nav.popBackStack() }) }

            composable("place/{id}") { entry ->
                val id = entry.arguments?.getString("id")
                EditPlaceScreen(placeId = id?.takeIf { it != "new" }, onDone = { nav.popBackStack() })
            }
            composable("start/{id}") { entry ->
                StartTripScreen(
                    placeId = entry.arguments?.getString("id") ?: "",
                    onStarted = { nav.navigate("trip") { popUpTo("home") } },
                    onBack = { nav.popBackStack() },
                )
            }
            composable("trip") { TripScreen(onClosed = { nav.popBackStack("home", inclusive = false) }) }
            composable("settings") { SettingsScreen(onBack = { nav.popBackStack() }) }
        }
    }
}

@Composable
private fun BottomBar(current: Tab, onSelect: (Tab) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Night.Background)
            .border(width = 1.dp, color = Night.Lavender.copy(alpha = 0.12f), shape = RoundedCornerShape(topStart = 0.dp, topEnd = 0.dp))
            .navigationBarsPadding()
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceAround,
    ) {
        Tab.entries.forEach { t ->
            val selected = t == current
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(remember { MutableInteractionSource() }, indication = null) { onSelect(t) }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) Night.Lavender.copy(alpha = 0.22f) else Color.Transparent)
                        .padding(horizontal = 18.dp, vertical = 5.dp),
                ) {
                    Icon(t.icon, t.label, tint = if (selected) Night.Lilac else Night.Muted, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    t.label,
                    style = LuneType.Small.copy(
                        fontSize = 11.sp,
                        color = if (selected) Night.Text else Night.Muted,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                )
            }
        }
    }
}

