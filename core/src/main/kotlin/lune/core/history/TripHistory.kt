package lune.core.history

import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import lune.core.store.JsonFileStore
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

enum class TripOutcome { RUNNING, WOKEN, CANCELLED, ENDED }

@Serializable
data class TripRecord(
    val id: String,
    val placeName: String,
    val isPin: Boolean,
    val startMs: Long,
    val endMs: Long? = null,
    val outcome: TripOutcome = TripOutcome.RUNNING,
    /** True when Lune had to ring (alarm or backup timer). */
    val alarmed: Boolean = false,
) {
    val minutes: Int? get() = endMs?.let { ((it - startMs) / 60_000).toInt().coerceAtLeast(0) }
}

@Serializable
data class TripHistory(val trips: List<TripRecord> = emptyList())

/** Log of past trips, newest first, capped so the file stays small. */
class TripHistoryStore(file: File) {
    private val store = JsonFileStore(file, TripHistory.serializer()) { TripHistory() }
    val history: StateFlow<TripHistory> = store.value

    suspend fun add(record: TripRecord) = store.update { f ->
        TripHistory((listOf(record) + f.trips.filterNot { it.id == record.id }).take(MAX_TRIPS))
    }

    suspend fun update(id: String, transform: (TripRecord) -> TripRecord) = store.update { f ->
        TripHistory(f.trips.map { if (it.id == id) transform(it) else it })
    }

    suspend fun clear() = store.update { TripHistory() }

    companion object {
        const val MAX_TRIPS = 500
    }
}

data class TripStats(
    val tripsThisWeek: Int,
    val minutesThisWeek: Int,
    val totalTrips: Int,
    val averageMinutes: Int?,
    val wakeUps: Int,
    val topPlace: String?,
    /** Trips per day, Monday first, for the current week. */
    val weekByDay: List<Int>,
    /** Consecutive days, ending today or yesterday, with at least one trip. */
    val streakDays: Int,
)

object TripStatsCalculator {
    fun compute(trips: List<TripRecord>, now: Instant, zone: ZoneId): TripStats {
        val done = trips.filter { it.outcome != TripOutcome.RUNNING }
        val today = now.atZone(zone).toLocalDate()
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        fun dayOf(t: TripRecord): LocalDate = Instant.ofEpochMilli(t.startMs).atZone(zone).toLocalDate()
        val week = done.filter { !dayOf(it).isBefore(monday) && !dayOf(it).isAfter(today) }
        val durations = done.mapNotNull { it.minutes }
        val days = done.map(::dayOf).toSet()
        var streak = 0
        var d = if (today in days) today else today.minusDays(1)
        while (d in days) {
            streak++
            d = d.minusDays(1)
        }
        return TripStats(
            tripsThisWeek = week.size,
            minutesThisWeek = week.sumOf { it.minutes ?: 0 },
            totalTrips = done.size,
            averageMinutes = if (durations.isEmpty()) null else durations.average().toInt(),
            wakeUps = done.count { it.alarmed },
            topPlace = done.groupingBy { it.placeName }.eachCount().maxByOrNull { it.value }?.key,
            weekByDay = (0 until 7).map { i -> week.count { dayOf(it) == monday.plusDays(i.toLong()) } },
            streakDays = streak,
        )
    }
}
