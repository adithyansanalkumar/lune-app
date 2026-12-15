package lune.core.transit

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavitiaParserTest {
    private fun res(name: String) = javaClass.getResource("/$name")!!.readText()

    @Test
    fun departuresAreParsedSortedAndBrokenEntriesSkipped() {
        val board = NavitiaParser.departures(res("navitia-departures.json"))
        assertEquals(2, board.departures.size)
        val (metro, rer) = board.departures
        assertEquals("14", metro.line.code)
        assertEquals(Mode.METRO, Modes.of(metro.line.mode))
        assertFalse(metro.realtime)
        assertEquals(0, metro.delayMinutes)

        assertEquals("RER B", rer.line.label)
        assertEquals("5291CE", rer.line.color)
        assertEquals("line:IDFM:C01743", rer.line.lineId)
        assertEquals(LocalDateTime.of(2026, 12, 15, 8, 32), rer.time)
        assertEquals(2, rer.delayMinutes)
        assertEquals(120, rer.delaySeconds)
        assertTrue(rer.realtime)
        assertEquals("vehicle_journey:IDFM:TN:SNCF:abc", rer.vehicleJourneyId)
        assertEquals("stop_point:IDFM:22101", rer.stopPointId)
        assertEquals(listOf("d-1"), rer.disruptionIds)
    }

    @Test
    fun disruptionTextIsPlainAndTitled() {
        val d = NavitiaParser.departures(res("navitia-departures.json")).disruptions.getValue("d-1")
        assertEquals("RER B : trafic perturbé", d.title)
        assertEquals("Trafic perturbé entre Gare du Nord et Châtelet en raison d'un incident.\nReprise estimée 9h00.", d.message)
        assertEquals("FF9900", d.color)
        assertEquals(LocalDateTime.of(2026, 12, 15, 10, 0), d.end)
        assertFalse(d.blocking)
    }

    @Test
    fun vehicleJourneySkipsSkippedStopsAndWrapsPastMidnight() {
        val vj = assertNotNull(NavitiaParser.vehicleJourney(res("navitia-vehicle-journey.json")))
        assertEquals("Massy-Palaiseau", vj.headsign)
        assertEquals(listOf("sp-a", "sp-b", "sp-c"), vj.stopTimes.map { it.stopPointId })
        assertEquals(23 * 3600 + 30 * 60, vj.stopTimes[0].departureS)
        assertEquals(86_400 + 10 * 60, vj.stopTimes[2].arrivalS)
        assertEquals(48.862, vj.stopTimes[1].pos!!.lat, 1e-9)
    }

    @Test
    fun journeysHaveWalkWaitAndTransitSections() {
        val js = NavitiaParser.journeys(res("navitia-journeys.json"))
        assertEquals(1, js.size)
        val j = js[0]
        assertEquals(2100, j.durationS)
        assertEquals(1, j.transfers)
        assertEquals(420, j.walkingS)
        assertEquals(151.3, j.co2Grams!!, 1e-9)
        assertEquals(5, j.sections.size)
        assertTrue(j.sections[0] is Section.Walk)
        assertTrue(j.sections[1] is Section.Wait)
        val metro = j.sections[2] as Section.Transit
        assertEquals("Métro 1", metro.line.label)
        assertEquals("Châtelet", metro.to.name)
        assertEquals(3, metro.stops.size)
        assertEquals(2, metro.delayMinutes)
        assertEquals("line:IDFM:C01371", metro.line.lineId)
        val rer = j.transitSections.last()
        assertEquals("Cité Universitaire", rer.to.name)
        // No geojson and no stops: path falls back to nothing rather than crashing.
        assertTrue(rer.path.isEmpty())
        assertEquals(2, j.sections[0].path.size)
    }

    @Test
    fun lineReportsDropPastDisruptionsAndLinesWithout() {
        val reports = NavitiaParser.lineReports(res("navitia-line-reports.json"))
        assertEquals(1, reports.size)
        val r = reports[0]
        assertEquals("RER B", r.line.label)
        assertEquals(listOf("d-b", "d-a"), r.disruptions.map { it.id })
        assertTrue(r.disruptions[0].blocking)
    }

    @Test
    fun placesAndNearby() {
        val places = NavitiaParser.places(res("navitia-places.json"))
        assertEquals(listOf(PlaceKind.STOP, PlaceKind.ADDRESS, PlaceKind.CITY), places.map { it.kind })
        assertEquals(48.862, places[0].pos!!.lat, 1e-9)

        val nearby = NavitiaParser.nearbyStops(res("navitia-nearby.json"))
        assertEquals(listOf("Near stop", "Far stop"), nearby.map { it.name })
        assertEquals(80, nearby[0].distanceM)
        assertEquals("Paris", nearby[1].city)
    }

    @Test
    fun garbageNeverThrows() {
        assertTrue(NavitiaParser.departures("not json").departures.isEmpty())
        assertTrue(NavitiaParser.journeys("{}").isEmpty())
        assertNull(NavitiaParser.vehicleJourney("[]"))
        assertTrue(NavitiaParser.lineReports("{\"line_reports\": 3}").isEmpty())
    }

    @Test
    fun timesAndLabels() {
        assertEquals(LocalDateTime.of(2026, 1, 2, 3, 4, 5), NavitiaParser.parseDateTime("20260102T030405"))
        assertEquals("20260102T030405", NavitiaParser.formatDateTime(LocalDateTime.of(2026, 1, 2, 3, 4, 5)))
        assertNull(NavitiaParser.parseTimeOfDay("12"))
        assertEquals(3723, NavitiaParser.parseTimeOfDay("010203"))
        assertEquals("Tram T3a", LineStyle("T3a", "Tramway").label)
        assertEquals("Bus 91", LineStyle("91", "Bus").label)
        assertEquals(Mode.TRAIN, Modes.of("Transilien"))
    }
}

class ApiResultTest {
    @Test
    fun mapKeepsErrors() {
        assertEquals(ApiResult.Ok(2), ApiResult.Ok(1).map { it + 1 })
        assertEquals(ApiResult.NoKey, (ApiResult.NoKey as ApiResult<Int>).map { it + 1 })
        assertEquals(ApiResult.Failed("x"), (ApiResult.Failed("x") as ApiResult<Int>).map { it + 1 })
        assertTrue(ApiResult.Unauthorized.problem()!!.contains("refused"))
        assertNull(ApiResult.Ok(1).problem())
    }
}
