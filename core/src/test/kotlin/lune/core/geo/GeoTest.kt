package lune.core.geo

import kotlin.test.Test
import kotlin.test.assertTrue

class GeoTest {
    @Test
    fun parisToVersaillesDistance() {
        val d = distanceMeters(LatLon(48.8566, 2.3522), LatLon(48.8049, 2.1204))
        assertTrue(d in 17_700.0..18_100.0, "was $d")
    }

    @Test
    fun midpointProjectsToHalf() {
        val a = LatLon(48.85, 2.30)
        val b = LatLon(48.85, 2.32)
        val (fraction, offset) = projectOnSegment(LatLon(48.85, 2.31), a, b)
        assertTrue(kotlin.math.abs(fraction - 0.5) < 0.01, "fraction $fraction")
        assertTrue(offset < 1.0, "offset $offset")
    }
}
