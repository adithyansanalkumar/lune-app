package lune.core.transit

import kotlinx.serialization.Serializable
import lune.core.geo.LatLon
import java.time.Duration
import java.time.LocalDateTime

/** How a line is drawn: its short code ("B", "91", "T3a"), mode and official colours (hex, no '#'). */
@Serializable
data class LineStyle(
    val code: String,
    val mode: String,
    val color: String? = null,
    val textColor: String? = null,
    val network: String? = null,
    val lineId: String? = null,
) {
    /** "RER B", "Bus 91", "Métro 14", "Tram T3a". */
    val label: String get() = when (Modes.of(mode)) {
        Mode.RER -> "RER $code"
        Mode.METRO -> "Métro $code"
        Mode.TRAM -> if (code.startsWith("T", ignoreCase = true)) "Tram $code" else "Tram T$code"
        Mode.TRAIN -> if (code.isBlank()) mode else "Train $code"
        Mode.BUS -> "Bus $code"
        Mode.CABLE -> "Câble $code"
        Mode.OTHER -> listOf(mode, code).filter { it.isNotBlank() }.joinToString(" ")
    }
}

enum class Mode(val title: String) {
    RER("RER"), METRO("Métro"), TRAM("Tram"), TRAIN("Train"), BUS("Bus"), CABLE("Câble"), OTHER("Other")
}

object Modes {
    fun of(mode: String?): Mode {
        val m = mode.orEmpty().lowercase()
        return when {
            "rer" in m || "rapidtransit" in m -> Mode.RER
            "métro" in m || "metro" in m -> Mode.METRO
            "tram" in m -> Mode.TRAM
            "transilien" in m || "train" in m || "ter" == m || "localtrain" in m -> Mode.TRAIN
            "bus" in m || "noctilien" in m || "coach" in m -> Mode.BUS
            "cable" in m || "câble" in m || "funicul" in m -> Mode.CABLE
            else -> Mode.OTHER
        }
    }
}

/** A stop area found by search or nearby lookup. */
@Serializable
data class StopRef(
    val id: String,
    val name: String,
    val pos: LatLon? = null,
    val distanceM: Int? = null,
    val city: String? = null,
)

enum class PlaceKind { STOP, ADDRESS, POI, CITY, OTHER }

/** A search result usable as a journey origin or destination. */
@Serializable
data class PlaceHit(val id: String, val name: String, val kind: PlaceKind, val pos: LatLon?)

data class Departure(
    val line: LineStyle,
    val direction: String,
    val time: LocalDateTime,
    val baseTime: LocalDateTime?,
    val realtime: Boolean,
    val stopPointId: String?,
    val vehicleJourneyId: String?,
    val disruptionIds: List<String> = emptyList(),
    /** The line's route in this direction, whose shape can be drawn on a map. */
    val routeId: String? = null,
) {
    /** Minutes late (negative when early); 0 without real-time data. */
    val delayMinutes: Int get() = baseTime?.let { Duration.between(it, time).toMinutes().toInt() } ?: 0
    val delaySeconds: Int get() = baseTime?.let { Duration.between(it, time).seconds.toInt() } ?: 0

    fun minutesFrom(now: LocalDateTime): Long = Duration.between(now, time).toMinutes()
}

data class Disruption(
    val id: String,
    val title: String?,
    val message: String,
    val severity: String?,
    val effect: String?,
    val color: String?,
    val begin: LocalDateTime?,
    val end: LocalDateTime?,
    val status: String?,
) {
    /** True for disruptions that stop or heavily cut service, shown first and in red. */
    val blocking: Boolean get() = effect.orEmpty().uppercase().let { "NO_SERVICE" in it || "REDUCED_SERVICE" in it } ||
        severity.orEmpty().lowercase().let { "bloquant" in it || "interrompu" in it }
}

data class DeparturesBoard(val departures: List<Departure>, val disruptions: Map<String, Disruption>)

/** One call of a vehicle at a stop; times are seconds after the service day's midnight (can exceed 86 400). */
data class StopTime(
    val stopPointId: String,
    val name: String,
    val pos: LatLon?,
    val arrivalS: Int,
    val departureS: Int,
)

data class VehicleJourney(val id: String, val headsign: String?, val stopTimes: List<StopTime>)

sealed interface Section {
    val durationS: Int
    val departure: LocalDateTime?
    val arrival: LocalDateTime?
    val path: List<LatLon>

    data class Transit(
        val line: LineStyle,
        val direction: String,
        val from: StopRef,
        val to: StopRef,
        val stops: List<StopRef>,
        override val durationS: Int,
        override val departure: LocalDateTime?,
        override val arrival: LocalDateTime?,
        override val path: List<LatLon>,
        val baseDeparture: LocalDateTime? = null,
    ) : Section {
        val delayMinutes: Int get() = if (baseDeparture != null && departure != null) Duration.between(baseDeparture, departure).toMinutes().toInt() else 0
    }

    data class Walk(
        val fromName: String,
        val toName: String,
        val mode: String,
        override val durationS: Int,
        override val departure: LocalDateTime?,
        override val arrival: LocalDateTime?,
        override val path: List<LatLon>,
    ) : Section

    data class Wait(
        override val durationS: Int,
        override val departure: LocalDateTime?,
        override val arrival: LocalDateTime?,
    ) : Section {
        override val path: List<LatLon> get() = emptyList()
    }
}

data class Journey(
    val departure: LocalDateTime,
    val arrival: LocalDateTime,
    val durationS: Int,
    val transfers: Int,
    val walkingS: Int,
    val co2Grams: Double?,
    val type: String?,
    val sections: List<Section>,
) {
    val transitSections: List<Section.Transit> get() = sections.filterIsInstance<Section.Transit>()
}

data class LineReport(val line: LineStyle, val disruptions: List<Disruption>)

/** Outcome of a call to the live-data API. */
sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>
    data object NoKey : ApiResult<Nothing>
    data object Unauthorized : ApiResult<Nothing>
    data class Failed(val message: String) : ApiResult<Nothing>

    fun valueOrNull(): T? = (this as? Ok<T>)?.value
}

fun <T, R> ApiResult<T>.map(transform: (T) -> R): ApiResult<R> = when (this) {
    is ApiResult.Ok -> ApiResult.Ok(transform(value))
    ApiResult.NoKey -> ApiResult.NoKey
    ApiResult.Unauthorized -> ApiResult.Unauthorized
    is ApiResult.Failed -> this
}

/** Short user-facing text for an error result. */
fun ApiResult<*>.problem(): String? = when (this) {
    is ApiResult.Ok -> null
    ApiResult.NoKey -> "Add your free Île-de-France Mobilités key in Settings to see live data."
    ApiResult.Unauthorized -> "Your Île-de-France Mobilités key was refused. Check it in Settings, and that the Navitia API is in your PRIM subscriptions."
    is ApiResult.Failed -> message
}
