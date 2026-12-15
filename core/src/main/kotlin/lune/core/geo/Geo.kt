package lune.core.geo

import kotlinx.serialization.Serializable
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

@Serializable
data class LatLon(val lat: Double, val lon: Double)

private const val EARTH_RADIUS_M = 6_371_000.0

/** Great-circle (haversine) distance in metres. */
fun distanceMeters(a: LatLon, b: LatLon): Double {
    val dLat = Math.toRadians(b.lat - a.lat)
    val dLon = Math.toRadians(b.lon - a.lon)
    val h = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * EARTH_RADIUS_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

/**
 * Projects [p] onto segment [a]–[b] using a local equirectangular projection.
 * Returns the fraction along the segment (clamped to 0..1) and the distance in metres from [p]
 * to that closest point.
 */
fun projectOnSegment(p: LatLon, a: LatLon, b: LatLon): Pair<Double, Double> {
    val refLat = Math.toRadians((a.lat + b.lat) / 2)
    val mPerDegLat = Math.toRadians(1.0) * EARTH_RADIUS_M
    val mPerDegLon = mPerDegLat * cos(refLat)
    val bx = (b.lon - a.lon) * mPerDegLon
    val by = (b.lat - a.lat) * mPerDegLat
    val px = (p.lon - a.lon) * mPerDegLon
    val py = (p.lat - a.lat) * mPerDegLat
    val len2 = bx * bx + by * by
    val t = if (len2 == 0.0) 0.0 else ((px * bx + py * by) / len2).coerceIn(0.0, 1.0)
    return t to hypot(px - t * bx, py - t * by)
}
