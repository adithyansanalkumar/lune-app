package lune.core.history

import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

class TripHistoryTest {
    private val zone = ZoneId.of("Europe/Paris")
    private fun ms(t: LocalDateTime) = t.atZone(zone).toInstant().toEpochMilli()

    @Test
    fun storeAddsUpdatesAndPersists() = runTest {
        val file = Files.createTempDirectory("lune").resolve("history.json").toFile()
        val store = TripHistoryStore(file)
        store.add(TripRecord("1", "Work", false, 1_000))
        store.update("1") { it.copy(endMs = 1_000 + 25 * 60_000, outcome = TripOutcome.WOKEN, alarmed = true) }
        val reopened = TripHistoryStore(file).history.value.trips.single()
        assertEquals(25, reopened.minutes)
        assertEquals(TripOutcome.WOKEN, reopened.outcome)
    }

    @Test
    fun weeklyStatsAndStreak() {
        // Tuesday 15 Dec 2026, 20:00.
        val now = LocalDateTime.of(2026, 12, 15, 20, 0).atZone(zone).toInstant()
        fun trip(id: String, start: LocalDateTime, min: Int, place: String, alarmed: Boolean = false) =
            TripRecord(id, place, false, ms(start), ms(start) + min * 60_000L, TripOutcome.WOKEN, alarmed)
        val trips = listOf(
            trip("a", LocalDateTime.of(2026, 12, 15, 8, 0), 30, "Work", alarmed = true),
            trip("b", LocalDateTime.of(2026, 12, 14, 8, 0), 40, "Work"),
            trip("c", LocalDateTime.of(2026, 12, 13, 18, 0), 20, "Home"), // Sunday: last week
            trip("d", LocalDateTime.of(2026, 12, 10, 8, 0), 10, "School"),
            TripRecord("e", "Work", false, ms(LocalDateTime.of(2026, 12, 15, 19, 0))), // still running
        )
        val s = TripStatsCalculator.compute(trips, now, zone)
        assertEquals(2, s.tripsThisWeek)
        assertEquals(70, s.minutesThisWeek)
        assertEquals(4, s.totalTrips)
        assertEquals(25, s.averageMinutes)
        assertEquals(1, s.wakeUps)
        assertEquals("Work", s.topPlace)
        assertEquals(listOf(1, 1, 0, 0, 0, 0, 0), s.weekByDay)
        assertEquals(3, s.streakDays)
        assertEquals(0, TripStatsCalculator.compute(emptyList(), now, zone).streakDays)
    }
}
