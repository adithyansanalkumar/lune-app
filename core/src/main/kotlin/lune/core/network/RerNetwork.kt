package lune.core.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import lune.core.geo.LatLon
import lune.core.geo.projectOnSegment
import java.text.Normalizer

@Serializable
data class Station(val id: String, val name: String, val pos: LatLon, val underground: Boolean)

/** One direction of travel along a line; [runSeconds] has one entry per consecutive station pair. */
@Serializable
data class Branch(val id: String, val line: String, val stationIds: List<String>, val runSeconds: List<Int>)

@Serializable
data class NetworkFile(val version: Int, val generated: String, val stations: List<Station>, val branches: List<Branch>)

/** A position matched onto a branch: progress along the branch is `segmentIndex + fraction`. */
data class Snap(val branch: Branch, val segmentIndex: Int, val fraction: Double, val offsetM: Double) {
    val progress: Double get() = segmentIndex + fraction
}

class RerNetwork(file: NetworkFile) {
    val stations: Map<String, Station> = file.stations.associateBy { it.id }
    val branches: List<Branch> = file.branches

    init {
        for (b in branches) {
            require(b.runSeconds.size == b.stationIds.size - 1) {
                "Branch ${b.id}: runSeconds has ${b.runSeconds.size} entries for ${b.stationIds.size} stations"
            }
        }
    }

    fun branch(id: String): Branch = branches.first { it.id == id }

    fun branchesServing(stationId: String): List<Branch> = branches.filter { stationId in it.stationIds }

    /** Lines serving a station, e.g. ["A", "D"]. */
    fun linesServing(stationId: String): List<String> = branchesServing(stationId).map { it.line }.distinct().sorted()

    fun snap(p: LatLon, maxOffsetM: Double = 300.0): List<Snap> {
        val out = mutableListOf<Snap>()
        for (b in branches) {
            for (i in 0 until b.stationIds.size - 1) {
                val a = stations[b.stationIds[i]] ?: continue
                val c = stations[b.stationIds[i + 1]] ?: continue
                val (fraction, offset) = projectOnSegment(p, a.pos, c.pos)
                if (offset <= maxOffsetM) out += Snap(b, i, fraction, offset)
            }
        }
        return out.sortedBy { it.offsetM }
    }

    /** Scheduled seconds from [fromProgress] (segmentIndex + fraction) to the station at [toStationIndex]. */
    fun scheduledSecondsBetween(branch: Branch, fromProgress: Double, toStationIndex: Int): Int {
        if (fromProgress >= toStationIndex) return 0
        val startSeg = fromProgress.toInt()
        val frac = fromProgress - startSeg
        var total = branch.runSeconds[startSeg] * (1 - frac)
        for (s in startSeg + 1 until toStationIndex) total += branch.runSeconds[s]
        return Math.round(total).toInt()
    }

    /** True when on every branch arriving at the station, it and the two stations before it are underground. */
    fun tunnelOnlyApproach(stationId: String): Boolean {
        val approaches = branchesServing(stationId).filter { it.stationIds.indexOf(stationId) > 0 }
        if (approaches.isEmpty()) return stations[stationId]?.underground == true
        return approaches.all { b ->
            val idx = b.stationIds.indexOf(stationId)
            (maxOf(0, idx - 2)..idx).all { stations[b.stationIds[it]]?.underground == true }
        }
    }

    fun searchStations(query: String): List<Station> {
        val q = fold(query.trim())
        if (q.isEmpty()) return emptyList()
        return stations.values.filter { fold(it.name).contains(q) }.sortedBy { it.name }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun fromJson(text: String): RerNetwork = RerNetwork(json.decodeFromString(NetworkFile.serializer(), text))

        fun fold(s: String): String =
            Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
    }
}
