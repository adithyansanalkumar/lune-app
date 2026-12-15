package lune.core.transit

import java.time.LocalDateTime

/** The departures board of one stop, as fetched for the "near you" list. */
data class StopDepartures(val stop: StopRef, val departures: List<Departure>)

/** One line in one direction, at the closest stop where you can catch it, with its next departures. */
data class NearbyLine(
    val line: LineStyle,
    val direction: String,
    val stop: StopRef,
    val departures: List<Departure>,
) {
    val key: String get() = NearbyLines.lineKey(line) + "|" + direction
}

object NearbyLines {
    /** Identifies a line across stops and directions. */
    fun lineKey(line: LineStyle): String = line.lineId ?: (Modes.of(line.mode).name + ":" + line.code)

    /**
     * Turns the boards of nearby stops into one entry per line and direction, each at the closest stop
     * that serves it (stops are taken in order of distance). Departures that have already left are dropped,
     * and each entry keeps at most [perLine] departures. Entries are sorted by how far their stop is
     * (in [bucketM] steps, so stops a few metres apart count as equally close), then by the next departure.
     */
    fun group(boards: List<StopDepartures>, now: LocalDateTime, perLine: Int = 3, bucketM: Int = 150): List<NearbyLine> {
        val byKey = LinkedHashMap<String, NearbyLine>()
        val ordered = boards.sortedBy { it.stop.distanceM ?: Int.MAX_VALUE }
        for (board in ordered) {
            val fresh = board.departures.filter { !it.time.isBefore(now.minusSeconds(30)) }.sortedBy { it.time }
            for ((key, deps) in fresh.groupBy { lineKey(it.line) + "|" + it.direction }) {
                if (key in byKey) continue
                val first = deps.first()
                byKey[key] = NearbyLine(first.line, first.direction, board.stop, deps.take(perLine))
            }
        }
        return byKey.values.sortedWith(
            compareBy<NearbyLine> { (it.stop.distanceM ?: Int.MAX_VALUE) / bucketM }.thenBy { it.departures.first().time },
        )
    }

    /** The same line's other directions among [all], so a line's screen can switch between them. */
    fun directionsOf(all: List<NearbyLine>, line: LineStyle): List<NearbyLine> =
        all.filter { lineKey(it.line) == lineKey(line) }
}
