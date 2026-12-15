package lune.core.trip

data class LocationSpec(val intervalMs: Long, val highAccuracy: Boolean)

/**
 * Always GPS-level accuracy (balanced Wi-Fi/cell fixes on a moving train are too coarse to use);
 * battery is saved by checking rarely when far away and stretching intervals when the battery is low.
 */
object LocationPolicy {
    fun choose(secondsToArrival: Int?, lowBattery: Boolean): LocationSpec {
        val interval = when {
            secondsToArrival == null -> 30_000L
            secondsToArrival > 600 -> 60_000L
            else -> 10_000L
        }
        return LocationSpec(if (lowBattery) interval * 2 else interval, true)
    }
}
