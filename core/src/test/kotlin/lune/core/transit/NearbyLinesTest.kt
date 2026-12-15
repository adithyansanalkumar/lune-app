package lune.core.transit

import lune.core.geo.LatLon
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class NearbyLinesTest {
    private val now = LocalDateTime.of(2026, 12, 15, 22, 41)
    private val bus613 = LineStyle("613", "Bus", color = "00814F", lineId = "line:613")
    private val bus700 = LineStyle("700", "Bus", color = "82C8E6", lineId = "line:700")

    private fun dep(line: LineStyle, dir: String, inMin: Long) = Departure(line, dir, now.plusMinutes(inMin), null, true, "sp", "vj$inMin")
    private fun stop(id: String, m: Int) = StopRef(id, id, LatLon(48.9, 2.5), distanceM = m)

    @Test
    fun eachLineAndDirectionComesFromTheClosestStop() {
        val near = StopDepartures(stop("Vauban", 120), listOf(dep(bus613, "Aulnay", 3), dep(bus613, "Aulnay", 23)))
        val far = StopDepartures(stop("Freinville", 600), listOf(dep(bus613, "Aulnay", 1), dep(bus613, "Bondy", 4)))
        val lines = NearbyLines.group(listOf(far, near), now)
        assertEquals(listOf("Vauban|Aulnay", "Freinville|Bondy"), lines.map { it.stop.id + "|" + it.direction })
        assertEquals(listOf(3L, 23L), lines[0].departures.map { it.minutesFrom(now) })
    }

    @Test
    fun dropsDeparturesThatLeftAndKeepsThreePerLine() {
        val board = StopDepartures(stop("Vauban", 100), listOf(-5L, 2L, 9L, 20L, 40L).map { dep(bus700, "CDG", it) })
        val line = NearbyLines.group(listOf(board), now).single()
        assertEquals(listOf(2L, 9L, 20L), line.departures.map { it.minutesFrom(now) })
    }

    @Test
    fun equallyCloseStopsAreOrderedByNextDeparture() {
        val a = StopDepartures(stop("A", 100), listOf(dep(bus700, "CDG", 5)))
        val b = StopDepartures(stop("B", 140), listOf(dep(bus613, "Aulnay", 2)))
        assertEquals(listOf("613", "700"), NearbyLines.group(listOf(a, b), now).map { it.line.code })
    }

    @Test
    fun directionsOfFindsTheSameLineOnly() {
        val lines = NearbyLines.group(
            listOf(StopDepartures(stop("A", 50), listOf(dep(bus613, "Aulnay", 2), dep(bus613, "Bondy", 3), dep(bus700, "CDG", 4)))),
            now,
        )
        assertEquals(setOf("Aulnay", "Bondy"), NearbyLines.directionsOf(lines, bus613).map { it.direction }.toSet())
    }
}
