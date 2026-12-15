package lune.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import lune.app.ui.home.HomeScreen
import lune.app.ui.place.EditPlaceScreen
import lune.app.ui.settings.SettingsScreen
import lune.app.ui.trip.StartTripScreen
import lune.app.ui.trip.TripScreen
import lune.app.ui.theme.NightSkyTheme
import lune.app.ui.update.worthShowingOnHome
import lune.core.network.RerNetwork
import lune.core.place.PinPlace
import lune.core.place.Place
import lune.core.place.StationPlace

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { NightSkyTheme { LuneNavHost() } }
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

@Composable
fun LuneNavHost() {
    val app = LuneApp.instance
    val nav = rememberNavController()
    val places by app.places.places.collectAsStateWithLifecycle()
    val tripStatus by app.trip.state.collectAsStateWithLifecycle()
    val update by app.updater.state.collectAsStateWithLifecycle()
    var network by remember { mutableStateOf<RerNetwork?>(null) }
    LaunchedEffect(Unit) { network = app.network.network() }

    NavHost(nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                places = places,
                subtitle = { placeSubtitle(it, network) },
                tripRunning = tripStatus != null,
                showUpdate = update.worthShowingOnHome(),
                onStartTrip = { nav.navigate("start/${it.id}") },
                onEdit = { nav.navigate(if (it == null) "place/new" else "place/${it.id}") },
                onOpenTrip = { nav.navigate("trip") },
                onSettings = { nav.navigate("settings") },
            )
        }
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
