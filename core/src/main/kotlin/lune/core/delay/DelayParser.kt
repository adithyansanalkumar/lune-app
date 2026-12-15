package lune.core.delay

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant

/** Reads delays from PRIM (Île-de-France Mobilités) SIRI-Lite StopMonitoring responses. */
object DelayParser {
    /** IDFM line ids for the RER lines. */
    private val RER_LINE_REFS = mapOf("A" to "C01742", "B" to "C01743", "C" to "C01727", "D" to "C01728", "E" to "C01729")

    fun lineRefFor(line: String): String? = RER_LINE_REFS[line]

    /**
     * Minimum delay (seconds, floored at 0) among the next 3 arrivals of [lineRef] after [now].
     * The minimum leans toward waking early. Returns null when nothing usable is found; never throws.
     */
    fun delaySeconds(siriJson: String, lineRef: String, now: Instant): Int? = try {
        val root = Json.parseToJsonElement(siriJson)
        val deliveries = root.obj("Siri")?.obj("ServiceDelivery")?.get("StopMonitoringDelivery") as? JsonArray
        val arrivals = deliveries.orEmpty().flatMap { d -> (d.obj()?.get("MonitoredStopVisit") as? JsonArray).orEmpty() }
            .mapNotNull { visit ->
                val journey = visit.obj("MonitoredVehicleJourney") ?: return@mapNotNull null
                val line = journey.obj("LineRef")?.get("value")?.jsonPrimitive?.content ?: return@mapNotNull null
                if (!line.contains(lineRef)) return@mapNotNull null
                val call = journey.obj("MonitoredCall") ?: return@mapNotNull null
                val aimed = call["AimedArrivalTime"]?.jsonPrimitive?.content?.let(Instant::parse) ?: return@mapNotNull null
                val expected = call["ExpectedArrivalTime"]?.jsonPrimitive?.content?.let(Instant::parse) ?: return@mapNotNull null
                if (!expected.isAfter(now)) return@mapNotNull null
                expected to (expected.epochSecond - aimed.epochSecond)
            }
            .sortedBy { it.first }
            .take(3)
        arrivals.minOfOrNull { it.second }?.coerceAtLeast(0)?.toInt()
    } catch (e: Exception) {
        null
    }

    private fun JsonElement.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement.obj(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject
}
