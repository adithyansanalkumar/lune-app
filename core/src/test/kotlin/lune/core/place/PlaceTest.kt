package lune.core.place

import kotlinx.serialization.builtins.ListSerializer
import lune.core.geo.LatLon
import kotlin.test.Test
import kotlin.test.assertEquals

class PlaceTest {
    @Test
    fun polymorphicRoundTrip() {
        val places = listOf<Place>(
            StationPlace("1", "School", "S3", backupMinutes = 25),
            PinPlace("2", "Gym", LatLon(48.9, 2.4)),
        )
        val json = PlaceJson.encodeToString(ListSerializer(Place.serializer()), places)
        assertEquals(places, PlaceJson.decodeFromString(ListSerializer(Place.serializer()), json))
    }

    @Test
    fun defaults() {
        assertEquals(3, StationPlace("1", "School", "S3").wakeMinutes)
        assertEquals(1500, PinPlace("2", "Gym", LatLon(0.0, 0.0)).wakeDistanceM)
    }
}
