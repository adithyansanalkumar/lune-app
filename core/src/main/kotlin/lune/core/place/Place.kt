package lune.core.place

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import lune.core.geo.LatLon

/** A saved destination. Stations work underground (timetable); pins rely on GPS only. */
@Serializable
sealed interface Place {
    val id: String
    val name: String
    val backupMinutes: Int?
}

@Serializable
@SerialName("station")
data class StationPlace(
    override val id: String,
    override val name: String,
    val stationId: String,
    val wakeMinutes: Int = 3,
    override val backupMinutes: Int? = null,
) : Place

@Serializable
@SerialName("pin")
data class PinPlace(
    override val id: String,
    override val name: String,
    val pos: LatLon,
    val wakeDistanceM: Int = 1500,
    override val backupMinutes: Int? = null,
) : Place

@Serializable
data class Settings(
    val primApiKey: String? = null,
    val backupEnabled: Boolean = false,
    /** Read-only GitHub token for in-app updates. Stays on the phone, like the PRIM key. */
    val githubToken: String? = null,
)

/** Shared JSON configuration for places and settings. */
val PlaceJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}
