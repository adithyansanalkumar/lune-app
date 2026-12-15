package lune.core.place

import lune.core.geo.LatLon

enum class PlaceKind { STATION, PIN }

/** Returns the message to show for an incomplete place, or null when it can be saved. */
fun validatePlace(name: String, kind: PlaceKind, stationId: String?, pin: LatLon?): String? = when {
    name.isBlank() -> "Give this place a name."
    kind == PlaceKind.STATION && stationId == null -> "Pick a station."
    kind == PlaceKind.PIN && pin == null -> "Tap the map to drop a pin."
    else -> null
}
