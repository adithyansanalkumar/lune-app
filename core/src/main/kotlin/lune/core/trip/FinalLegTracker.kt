package lune.core.trip

import lune.core.geo.LatLon
import lune.core.geo.distanceMeters
import lune.core.network.Branch
import lune.core.network.RerNetwork
import kotlin.math.ceil
import kotlin.math.max

data class Fix(val pos: LatLon, val accuracyM: Float, val timeMs: Long)

enum class EstimateSource { GPS, DEAD_RECKONING, NONE }

data class Estimate(val secondsToArrival: Int?, val stopsLeft: Int?, val source: EstimateSource)

/**
 * Watches GPS fixes for the train that arrives at [destStationId] (the final leg of a trip that may
 * include changes) and estimates the time left to arrival.
 *
 * - Fixes worse than [MAX_ACCURACY_M] are ignored.
 * - The leg is confirmed after two fixes at least [MIN_CONFIRM_GAP_MS] apart on the same branch, with
 *   progress toward the destination increasing by at least [MIN_PROGRESS_GAIN].
 * - A fresh fix (under [GPS_FRESH_MS] old) gives a GPS estimate that ignores live delay; older ones
 *   are dead-reckoned from the timetable, where delay may be added.
 */
class FinalLegTracker(private val network: RerNetwork, private val destStationId: String) {

    val destinationName: String = network.stations[destStationId]?.name ?: destStationId

    private val destPos: LatLon? = network.stations[destStationId]?.pos

    private val candidates: List<Branch> =
        network.branchesServing(destStationId).filter { it.stationIds.indexOf(destStationId) > 0 }

    private data class Obs(val progress: Double, val timeMs: Long, val pos: LatLon, val accuracyM: Float)

    private val anchors = mutableMapOf<String, Obs>()

    private var confirmed: Branch? = null
    private var lastProgress = 0.0
    private var lastFixMs = 0L
    private var remainingAtLastFix = 0
    private var pastDestination = false
    private var currentDelaySeconds = 0
    private var delayAtLastFix = 0
    private var missesOffBranch = 0

    /** Latest live delay; lateness known at a fix is already in that fix's position, so it is not added again. */
    fun setDelay(seconds: Int) {
        currentDelaySeconds = seconds.coerceAtLeast(0)
    }

    val finalLegSeen: Boolean get() = confirmed != null

    fun onFix(fix: Fix) {
        if (fix.accuracyM > MAX_ACCURACY_M) return
        val current = confirmed
        if (current == null) detect(fix) else follow(current, fix)
    }

    private fun destIndex(branch: Branch) = branch.stationIds.indexOf(destStationId)

    private fun detect(fix: Fix) {
        val snaps = network.snap(fix.pos)
            .filter { s -> s.branch in candidates && s.segmentIndex < destIndex(s.branch) }
            .groupBy { it.branch.id }
            .mapValues { (_, list) -> list.minBy { it.offsetM } }

        var best: Pair<Branch, Double>? = null
        for ((id, snap) in snaps) {
            val prev = anchors[id]
            if (prev == null) {
                anchors[id] = Obs(snap.progress, fix.timeMs, fix.pos, fix.accuracyM)
                continue
            }
            if (fix.timeMs - prev.timeMs < MIN_CONFIRM_GAP_MS) continue
            val gain = snap.progress - prev.progress
            // Real movement: more than the two accuracy circles (and at least 150 m), not GPS jitter.
            val movedM = distanceMeters(prev.pos, fix.pos)
            val enough = movedM >= maxOf(MIN_CONFIRM_MOVE_M, (prev.accuracyM + fix.accuracyM).toDouble())
            if (gain >= MIN_PROGRESS_GAIN && enough) {
                if (best == null || gain > best.second) best = snap.branch to gain
            } else if (gain < MIN_PROGRESS_GAIN) {
                anchors[id] = Obs(snap.progress, fix.timeMs, fix.pos, fix.accuracyM)
            }
        }
        best?.let { (branch, _) ->
            confirmed = branch
            val snap = snaps.getValue(branch.id)
            record(branch, snap.progress, fix)
        }
    }

    private fun follow(branch: Branch, fix: Fix) {
        val snap = network.snap(fix.pos).filter { it.branch.id == branch.id }.minByOrNull { it.offsetM }
        if (snap == null) {
            // Fixes keep falling off the confirmed branch: it was the wrong one (e.g. a parallel line). Look again.
            if (++missesOffBranch >= MAX_MISSES_OFF_BRANCH) {
                confirmed = null
                anchors.clear()
                missesOffBranch = 0
                detect(fix)
            }
            return
        }
        missesOffBranch = 0
        record(branch, snap.progress, fix)
    }

    private fun record(branch: Branch, progress: Double, fix: Fix) {
        val dIdx = destIndex(branch)
        lastProgress = progress
        lastFixMs = fix.timeMs
        remainingAtLastFix = network.scheduledSecondsBetween(branch, progress, dIdx)
        delayAtLastFix = currentDelaySeconds
        pastDestination = progress > dIdx &&
            destPos != null && distanceMeters(fix.pos, destPos) > PASSED_MARGIN_M
    }

    fun estimate(nowMs: Long, delaySeconds: Int = 0): Estimate {
        val branch = confirmed ?: return Estimate(null, null, EstimateSource.NONE)
        val elapsedS = ((nowMs - lastFixMs) / 1000).toInt()
        val stopsLeft = max(0, destIndex(branch) - ceil(lastProgress).toInt())
        return if (nowMs - lastFixMs < GPS_FRESH_MS) {
            Estimate(max(0, remainingAtLastFix - elapsedS), stopsLeft, EstimateSource.GPS)
        } else {
            val addedDelay = (delaySeconds - delayAtLastFix).coerceAtLeast(0)
            Estimate(max(0, remainingAtLastFix - elapsedS + addedDelay), stopsLeft, EstimateSource.DEAD_RECKONING)
        }
    }

    fun lastProgressPastDestination(): Boolean = pastDestination

    companion object {
        const val MAX_ACCURACY_M = 250f
        const val MIN_CONFIRM_GAP_MS = 20_000L
        const val MIN_PROGRESS_GAIN = 0.05
        /** Longer than the slowest location interval (120 s in low-battery mode), so a normal gap isn't "dead reckoning". */
        const val GPS_FRESH_MS = 150_000L
        const val MIN_CONFIRM_MOVE_M = 150.0
        const val MAX_MISSES_OFF_BRANCH = 2
        const val PASSED_MARGIN_M = 300.0
    }
}
