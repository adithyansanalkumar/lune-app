package lune.core.transit

import kotlinx.coroutines.test.runTest
import lune.core.geo.LatLon
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class NavitiaClientTest {
    private val server = MockWebServer().apply { start() }
    private val client = NavitiaClient(
        OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).build(),
        server.url("/marketplace/v2/navitia/"),
    )
    private fun res(name: String) = javaClass.getResource("/$name")!!.readText()

    @AfterTest fun stop() = server.shutdown()

    @Test
    fun noKeyMakesNoRequest() = runTest {
        assertEquals(ApiResult.NoKey, client.departures(null, "stop_area:IDFM:1"))
        assertEquals(ApiResult.NoKey, client.lineReports(" "))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun departuresRequest() = runTest {
        server.enqueue(MockResponse().setBody(res("navitia-departures.json")))
        val r = client.departures("k", "stop_area:IDFM:71264")
        assertEquals(2, assertIs<ApiResult.Ok<DeparturesBoard>>(r).value.departures.size)
        val req = server.takeRequest()
        assertEquals("k", req.getHeader("apikey"))
        assertEquals("/marketplace/v2/navitia/stop_areas/stop_area:IDFM:71264/departures", req.requestUrl!!.encodedPath)
        assertEquals("realtime", req.requestUrl!!.queryParameter("data_freshness"))
    }

    @Test
    fun journeyRequestUsesLonLatOrder() = runTest {
        server.enqueue(MockResponse().setBody(res("navitia-journeys.json")))
        client.journeys("k", Endpoint.Coord(LatLon(48.85, 2.36)), Endpoint.Id("stop_area:IDFM:1"), LocalDateTime.of(2026, 12, 15, 8, 0), arriveBy = true)
        val url = server.takeRequest().requestUrl!!
        assertEquals("2.360000;48.850000", url.queryParameter("from"))
        assertEquals("stop_area:IDFM:1", url.queryParameter("to"))
        assertEquals("20261215T080000", url.queryParameter("datetime"))
        assertEquals("arrival", url.queryParameter("datetime_represents"))
    }

    @Test
    fun nearbyPath() = runTest {
        server.enqueue(MockResponse().setBody(res("navitia-nearby.json")))
        val r = client.nearbyStops("k", LatLon(48.86, 2.35))
        assertEquals(2, assertIs<ApiResult.Ok<List<StopRef>>>(r).value.size)
        assertEquals("/marketplace/v2/navitia/coord/2.350000;48.860000/places_nearby", server.takeRequest().requestUrl!!.encodedPath)
    }

    @Test
    fun errorsAreResults() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        assertEquals(ApiResult.Unauthorized, client.lineReports("bad"))
        server.enqueue(MockResponse().setResponseCode(404).setBody("{\"error\":{\"id\":\"no_solution\"}}"))
        assertTrue(client.journeys("k", Endpoint.Id("a"), Endpoint.Id("b"), null, false).problem()!!.contains("No route"))
        server.enqueue(MockResponse().setResponseCode(500))
        assertIs<ApiResult.Failed>(client.departures("k", "x"))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        assertIs<ApiResult.Failed>(client.departures("k", "x"))
        server.enqueue(MockResponse().setBody("{\"vehicle_journeys\": []}"))
        assertIs<ApiResult.Failed>(client.vehicleJourney("k", "vj"))
    }
}
