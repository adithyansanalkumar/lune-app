package lune.core.delay

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PrimClientTest {
    private val server = MockWebServer().apply { start() }
    private val body = javaClass.getResource("/prim-stop-monitoring.json")!!.readText()
    private val now = Instant.parse("2026-11-25T08:00:00Z")
    private val client = PrimClient(
        OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).build(),
        server.url("/marketplace/"),
        clock = { now },
    )

    @AfterTest fun stop() = server.shutdown()

    @Test
    fun sendsKeyAndMonitoringRef() = runTest {
        server.enqueue(MockResponse().setBody(body))
        client.stopDelay("my-key", "IDFM:71264", "C01742")
        val req = server.takeRequest()
        assertEquals("my-key", req.getHeader("apikey"))
        assertEquals("/marketplace/stop-monitoring", req.requestUrl!!.encodedPath)
        assertEquals("STIF:StopArea:SP:71264:", req.requestUrl!!.queryParameter("MonitoringRef"))
    }

    @Test
    fun parsesDelay() = runTest {
        server.enqueue(MockResponse().setBody(body))
        assertEquals(60, client.stopDelay("k", "IDFM:71264", "C01742"))
    }

    @Test
    fun unauthorizedGivesNull() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        assertNull(client.stopDelay("bad", "IDFM:71264", "C01742"))
    }

    @Test
    fun timeoutGivesNull() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        assertNull(client.stopDelay("k", "IDFM:71264", "C01742"))
    }

    @Test
    fun stopAreaRefFromGtfsId() {
        assertEquals("STIF:StopArea:SP:71264:", PrimClient.monitoringRef("IDFM:71264"))
        assertEquals("STIF:StopArea:SP:71264:", PrimClient.monitoringRef("71264"))
    }
}
