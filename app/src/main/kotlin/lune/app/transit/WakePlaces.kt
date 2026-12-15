package lune.app.transit

import lune.core.geo.LatLon
import lune.core.geo.distanceMeters
import lune.core.network.RerNetwork
import lune.core.place.PinPlace
import lune.core.place.Place
import lune.core.place.StationPlace
import lune.core.transit.LineStyle
import lune.core.transit.Mode
import lune.core.transit.Modes
import java.util.UUID

/**
 * Turns a stop picked in live data (a tracked vehicle or a planned journey) into a one-off wake-up place.
 * RER stations become station places, which keep working in tunnels; anything else is a GPS pin
 * with a wake distance that suits the mode.
 */
object WakePlaces {
    const val TRANSIENT_PREFIX = "live-"

    fun forStop(name: String, pos: LatLon?, line: LineStyle?, network: RerNetwork?): Place? {
        val mode = Modes.of(line?.mode)
        if (network != null && pos != null && (mode == Mode.RER || mode == Mode.TRAIN)) {
            val folded = RerNetwork.fold(name.substringBefore(" (")).replace("-", " ")
            val station = network.stations.values
                .filter { distanceMeters(it.pos, pos) < 400 }
                .minByOrNull { st ->
                    val f = RerNetwork.fold(st.name).replace("-", " ")
                    val nameBonus = if (f.contains(folded) || folded.contains(f)) 0.0 else 300.0
                    distanceMeters(st.pos, pos) + nameBonus
                }
            if (station != null) {
                return StationPlace(TRANSIENT_PREFIX + UUID.randomUUID(), name, station.id, wakeMinutes = 3)
            }
        }
        pos ?: return null
        val distance = when (mode) {
            Mode.BUS, Mode.TRAM, Mode.CABLE -> 600
            Mode.METRO -> 900
            else -> 1500
        }
        return PinPlace(TRANSIENT_PREFIX + UUID.randomUUID(), name, pos, wakeDistanceM = distance)
    }

    fun isTransient(place: Place) = place.id.startsWith(TRANSIENT_PREFIX)
}
