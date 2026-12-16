package lune.core.transit

import java.time.LocalDateTime

/** How one of the user's lines is running right now. */
enum class LineHealth { INTERRUPTED, DISRUPTED, NORMAL }

/** One of the user's lines with whatever is reported on it. */
data class MyLine(val line: LineStyle, val disruptions: List<Disruption>) {
    val health: LineHealth get() = when {
        disruptions.any { it.blocking } -> LineHealth.INTERRUPTED
        disruptions.isNotEmpty() -> LineHealth.DISRUPTED
        else -> LineHealth.NORMAL
    }
}

/** A notification to send: a line and the disruptions on it that the user hasn't been told about. */
data class LineAlert(val line: LineStyle, val disruptions: List<Disruption>)

/** Pure logic behind "My lines" in Traffic and the twice-a-day problem notifications. */
object LineAlerts {
    val DEFAULT_TIMES = listOf(7 * 60, 17 * 60)
    const val MAX_TIMES = 6

    /** The user's lines, problems first (interrupted, then disrupted), otherwise in the order they chose. */
    fun myLines(favorites: List<LineStyle>, reports: List<LineReport>): List<MyLine> =
        favorites.map { fav ->
            MyLine(fav, reports.filter { it.line.sameLine(fav) }.flatMap { it.disruptions }.distinctBy { it.id }.sortedByDescending { it.blocking })
        }.withIndex().sortedWith(compareBy({ it.value.health.ordinal }, { it.index })).map { it.value }

    /**
     * What to notify: disruptions on the user's lines that are happening now or start within [lookAheadHours],
     * and that weren't notified before. Works that only start next month wait until they are close.
     */
    fun newAlerts(
        favorites: List<LineStyle>,
        reports: List<LineReport>,
        alreadySent: Collection<String>,
        now: LocalDateTime,
        lookAheadHours: Long = 36,
    ): List<LineAlert> = myLines(favorites, reports).mapNotNull { my ->
        val fresh = my.disruptions.filter { d ->
            d.id !in alreadySent &&
                (d.end == null || d.end.isAfter(now)) &&
                (d.begin == null || !d.begin.isAfter(now.plusHours(lookAheadHours)))
        }
        if (fresh.isEmpty()) null else LineAlert(my.line, fresh)
    }

    /** The next check after [now] at one of [times] (minutes after midnight), or null when there are none. */
    fun nextCheck(times: List<Int>, now: LocalDateTime): LocalDateTime? {
        val clean = cleanTimes(times).ifEmpty { return null }
        val today = now.toLocalDate().atStartOfDay()
        return (clean.map { today.plusMinutes(it.toLong()) } + clean.map { today.plusDays(1).plusMinutes(it.toLong()) })
            .first { it.isAfter(now) }
    }

    fun cleanTimes(times: List<Int>): List<Int> = times.filter { it in 0 until 24 * 60 }.distinct().sorted().take(MAX_TIMES)

    /** "07:00". */
    fun format(minutes: Int): String = "%02d:%02d".format(minutes / 60, minutes % 60)

    /** Short notification text, e.g. "No trains between Gare du Nord and CDG 2" (+1 more). */
    fun summary(alert: LineAlert): String {
        val first = alert.disruptions.first()
        val text = first.title ?: first.message.lineSequence().first()
        return if (alert.disruptions.size > 1) "$text (+${alert.disruptions.size - 1} more)" else text
    }
}
