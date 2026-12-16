package lune.core.transit

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LineAlertsTest {
    private val now = LocalDateTime.of(2026, 12, 16, 7, 0)
    private val rerB = LineStyle("B", "RER", lineId = "line:B")
    private val bus613 = LineStyle("613", "Bus", lineId = "line:613")
    private val m13 = LineStyle("13", "Métro", lineId = "line:13")

    private fun d(id: String, blocking: Boolean = false, begin: LocalDateTime? = null, end: LocalDateTime? = null) = Disruption(
        id, "Title $id", "Message $id", null, if (blocking) "NO_SERVICE" else "SIGNIFICANT_DELAYS", null, begin, end, "active",
    )

    @Test
    fun myLinesPutProblemsFirstAndKeepOrderOtherwise() {
        val reports = listOf(
            LineReport(LineStyle("B", "RER", lineId = "line:B"), listOf(d("works"))),
            LineReport(LineStyle("13", "Metro", lineId = "line:13"), listOf(d("incident", blocking = true))),
            LineReport(LineStyle("91", "Bus", lineId = "line:91"), listOf(d("other"))),
        )
        val mine = LineAlerts.myLines(listOf(bus613, rerB, m13), reports)
        assertEquals(listOf("13", "B", "613"), mine.map { it.line.code })
        assertEquals(listOf(LineHealth.INTERRUPTED, LineHealth.DISRUPTED, LineHealth.NORMAL), mine.map { it.health })
    }

    @Test
    fun newAlertsSkipSentEndedAndFarFuture() {
        val reports = listOf(
            LineReport(rerB, listOf(
                d("sent"),
                d("ended", end = now.minusHours(1)),
                d("next-month", begin = now.plusDays(30)),
                d("tonight", begin = now.plusHours(14)),
            )),
            LineReport(bus613, listOf(d("sent"))),
        )
        val alerts = LineAlerts.newAlerts(listOf(rerB, bus613), reports, alreadySent = setOf("sent"), now = now)
        assertEquals(1, alerts.size)
        assertEquals("B", alerts.single().line.code)
        assertEquals(listOf("tonight"), alerts.single().disruptions.map { it.id })
        assertTrue(LineAlerts.newAlerts(emptyList(), reports, emptySet(), now).isEmpty())
    }

    @Test
    fun nextCheckIsLaterTodayOrTomorrow() {
        val times = listOf(17 * 60, 7 * 60)
        assertEquals(LocalDateTime.of(2026, 12, 16, 17, 0), LineAlerts.nextCheck(times, now))
        assertEquals(LocalDateTime.of(2026, 12, 17, 7, 0), LineAlerts.nextCheck(times, now.withHour(18)))
        assertEquals(LocalDateTime.of(2026, 12, 17, 7, 0), LineAlerts.nextCheck(times, now.withHour(17)))
        assertNull(LineAlerts.nextCheck(emptyList(), now))
    }

    @Test
    fun timesAreCleanedAndFormatted() {
        assertEquals(listOf(420, 1020), LineAlerts.cleanTimes(listOf(1020, 420, 420, -5, 1440)))
        assertEquals("07:05", LineAlerts.format(425))
        val alert = LineAlert(rerB, listOf(d("a"), d("b")))
        assertEquals("Title a (+1 more)", LineAlerts.summary(alert))
    }
}
