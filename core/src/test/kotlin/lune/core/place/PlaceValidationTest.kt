package lune.core.place

import lune.core.geo.LatLon
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlaceValidationTest {
    @Test fun blankName() = assertEquals("Give this place a name.", validatePlace("  ", PlaceKind.STATION, "S1", null))
    @Test fun stationMissing() = assertEquals("Pick a station.", validatePlace("School", PlaceKind.STATION, null, null))
    @Test fun pinMissing() = assertEquals("Tap the map to drop a pin.", validatePlace("Gym", PlaceKind.PIN, null, null))
    @Test fun validStation() = assertNull(validatePlace("School", PlaceKind.STATION, "S1", null))
    @Test fun validPin() = assertNull(validatePlace("Gym", PlaceKind.PIN, null, LatLon(1.0, 2.0)))
}
