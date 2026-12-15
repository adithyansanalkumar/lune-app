package lune.core.network

import lune.core.geo.LatLon
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

fun fixtureNetwork(): RerNetwork =
    RerNetwork.fromJson(RerNetworkTest::class.java.getResource("/network-fixture.json")!!.readText())

class RerNetworkTest {
    private val net = fixtureNetwork()

    private fun midpoint(a: String, b: String, latOffset: Double = 0.0): LatLon {
        val pa = net.stations.getValue(a).pos
        val pb = net.stations.getValue(b).pos
        return LatLon((pa.lat + pb.lat) / 2 + latOffset, (pa.lon + pb.lon) / 2)
    }

    @Test
    fun snapNearSegmentFindsBothDirections() {
        // ~50 m north of the S2-S3 midpoint (0.00045 deg lat ≈ 50 m)
        val snaps = net.snap(midpoint("S2", "S3", 0.00045))
        val east = snaps.first { it.branch.id == "A-E1" }
        assertEquals(1, east.segmentIndex)
        assertTrue(kotlin.math.abs(east.fraction - 0.5) < 0.05)
        assertTrue(east.offsetM in 30.0..70.0, "offset ${east.offsetM}")
        assertTrue(snaps.any { it.branch.id == "A-W1" })
    }

    @Test
    fun snapFarAwayFindsNothing() {
        assertTrue(net.snap(midpoint("S2", "S3", 0.009 * 3)).isEmpty())
    }

    @Test
    fun scheduledSecondsFromMidSegment() {
        val branch = net.branch("A-E1")
        assertEquals(300, net.scheduledSecondsBetween(branch, 1.5, 4))
    }

    @Test
    fun branchesServingSharedStation() {
        val ids = net.branchesServing("S3").map { it.id }.toSet()
        assertEquals(setOf("A-E1", "A-W1", "D-N1"), ids)
    }

    @Test
    fun tunnelOnlyApproach() {
        assertTrue(net.tunnelOnlyApproach("S5"))
        assertFalse(net.tunnelOnlyApproach("S2"))
    }

    @Test
    fun searchIsAccentInsensitive() {
        assertEquals(listOf("S3"), net.searchStations("chatelet").map { it.id })
    }

    @Test
    fun rejectsBadRunSeconds() {
        val bad = """{"version":1,"generated":"x","stations":[],"branches":[
            {"id":"B","line":"A","stationIds":["a","b","c"],"runSeconds":[1]}]}"""
        assertFailsWith<IllegalArgumentException> { RerNetwork.fromJson(bad) }
    }
}
