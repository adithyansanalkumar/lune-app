package lune.core.transit

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import lune.core.geo.LatLon
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Tolerant readers for Navitia responses (the journey planner Île-de-France Mobilités serves on PRIM).
 * Every reader skips entries it can't understand instead of failing the whole response.
 */
object NavitiaParser {
    private val DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    fun formatDateTime(t: LocalDateTime): String = DATE_TIME.format(t)

    fun parseDateTime(s: String?): LocalDateTime? = try {
        s?.let { LocalDateTime.parse(it.take(15), DATE_TIME) }
    } catch (e: Exception) {
        null
    }

    /** "HHMMSS" (Navitia local time of day) to seconds; null when malformed. */
    fun parseTimeOfDay(s: String?): Int? {
        if (s == null || s.length < 6) return null
        val h = s.substring(0, 2).toIntOrNull() ?: return null
        val m = s.substring(2, 4).toIntOrNull() ?: return null
        val sec = s.substring(4, 6).toIntOrNull() ?: return null
        return h * 3600 + m * 60 + sec
    }

    // ---- places ----

    fun places(json: String): List<PlaceHit> = root(json)?.arr("places").orEmpty().mapNotNull { placeHit(it) }

    fun nearbyStops(json: String): List<StopRef> = root(json)?.arr("places_nearby").orEmpty().mapNotNull { e ->
        val o = e.o() ?: return@mapNotNull null
        if (o.str("embedded_type") != "stop_area") return@mapNotNull null
        val sa = o.obj("stop_area") ?: return@mapNotNull null
        stopRef(sa)?.copy(distanceM = o.str("distance")?.toDoubleOrNull()?.toInt())
    }.sortedBy { it.distanceM ?: Int.MAX_VALUE }

    private fun placeHit(e: JsonElement): PlaceHit? {
        val o = e.o() ?: return null
        val id = o.str("id") ?: return null
        val type = o.str("embedded_type")
        val inner = type?.let { o.obj(it) }
        val kind = when (type) {
            "stop_area", "stop_point" -> PlaceKind.STOP
            "address" -> PlaceKind.ADDRESS
            "poi" -> PlaceKind.POI
            "administrative_region" -> PlaceKind.CITY
            else -> PlaceKind.OTHER
        }
        val name = o.str("name") ?: inner?.str("label") ?: inner?.str("name") ?: return null
        return PlaceHit(id, name, kind, inner?.obj("coord")?.let(::coord))
    }

    private fun stopRef(o: JsonObject): StopRef? {
        val id = o.str("id") ?: return null
        val name = o.str("name") ?: o.str("label") ?: return null
        val city = o.arr("administrative_regions")?.firstOrNull()?.o()?.str("name")
        return StopRef(id, name, o.obj("coord")?.let(::coord), city = city)
    }

    // ---- departures ----

    fun departures(json: String): DeparturesBoard {
        val r = root(json) ?: return DeparturesBoard(emptyList(), emptyMap())
        val disruptions = disruptions(r)
        val deps = r.arr("departures").orEmpty().mapNotNull { e ->
            val o = e.o() ?: return@mapNotNull null
            val di = o.obj("display_informations") ?: return@mapNotNull null
            val sdt = o.obj("stop_date_time") ?: return@mapNotNull null
            val time = parseDateTime(sdt.str("departure_date_time")) ?: return@mapNotNull null
            val base = parseDateTime(sdt.str("base_departure_date_time"))
            val links = o.arr("links").orEmpty().mapNotNull { it.o() }
            val lineId = o.obj("route")?.obj("line")?.str("id") ?: links.firstOrNull { it.str("type") == "line" }?.str("id")
            Departure(
                line = lineStyle(di, lineId),
                direction = di.str("direction") ?: di.str("headsign") ?: "",
                time = time,
                baseTime = base,
                realtime = sdt.str("data_freshness") == "realtime",
                stopPointId = o.obj("stop_point")?.str("id"),
                vehicleJourneyId = links.firstOrNull { it.str("type") == "vehicle_journey" }?.str("id"),
                disruptionIds = (di.arr("links").orEmpty() + sdt.arr("links").orEmpty())
                    .mapNotNull { it.o() }
                    .filter { it.str("type") == "disruption" }
                    .mapNotNull { it.str("id") }
                    .distinct(),
                routeId = o.obj("route")?.str("id") ?: links.firstOrNull { it.str("type") == "route" }?.str("id"),
            )
        }.sortedBy { it.time }
        return DeparturesBoard(deps, disruptions)
    }

    private fun lineStyle(di: JsonObject, lineId: String? = null): LineStyle = LineStyle(
        code = di.str("code") ?: di.str("label") ?: "",
        mode = di.str("commercial_mode") ?: di.str("physical_mode") ?: "",
        color = di.str("color")?.trimStart('#')?.takeIf { it.length == 6 },
        textColor = di.str("text_color")?.trimStart('#')?.takeIf { it.length == 6 },
        network = di.str("network"),
        lineId = lineId,
    )

    // ---- route shapes ----

    /** The drawn shape of a route (one or more polylines), or empty when Navitia has none. */
    fun routeShape(json: String): List<List<LatLon>> {
        val geo = root(json)?.arr("routes")?.firstOrNull()?.o()?.obj("geojson") ?: return emptyList()
        fun line(e: JsonElement): List<LatLon> = (e as? JsonArray).orEmpty().mapNotNull { p ->
            val xy = p as? JsonArray ?: return@mapNotNull null
            val lon = (xy.getOrNull(0) as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
            val lat = (xy.getOrNull(1) as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
            LatLon(lat, lon)
        }
        val coords = geo.arr("coordinates") ?: return emptyList()
        val lines = when (geo.str("type")) {
            "LineString" -> listOf(line(coords))
            "MultiLineString" -> coords.map(::line)
            else -> emptyList()
        }
        return lines.filter { it.size >= 2 }
    }

    // ---- vehicle journeys ----

    fun vehicleJourney(json: String): VehicleJourney? {
        val vj = root(json)?.arr("vehicle_journeys")?.firstOrNull()?.o() ?: return null
        val id = vj.str("id") ?: return null
        var dayOffset = 0
        var last = -1
        val stopTimes = vj.arr("stop_times").orEmpty().mapNotNull { e ->
            val o = e.o() ?: return@mapNotNull null
            if (o.bool("skipped_stop") == true) return@mapNotNull null
            val sp = o.obj("stop_point") ?: return@mapNotNull null
            val rawArr = parseTimeOfDay(o.str("arrival_time"))
            val rawDep = parseTimeOfDay(o.str("departure_time"))
            val a0 = rawArr ?: rawDep ?: return@mapNotNull null
            val d0 = rawDep ?: a0
            // Times are local times of day: a journey that runs past midnight wraps back to 00:xx.
            if (a0 + dayOffset < last - 12 * 3600) dayOffset += 86_400
            var a = a0 + dayOffset
            var d = d0 + dayOffset
            if (d < a) d += 86_400
            if (a < last) a = last
            if (d < a) d = a
            last = d
            StopTime(
                stopPointId = sp.str("id") ?: "",
                name = sp.str("name") ?: sp.str("label") ?: "",
                pos = sp.obj("coord")?.let(::coord),
                arrivalS = a,
                departureS = d,
            )
        }
        return VehicleJourney(id, vj.str("headsign") ?: vj.str("name"), stopTimes)
    }

    // ---- journeys ----

    fun journeys(json: String): List<Journey> = root(json)?.arr("journeys").orEmpty().mapNotNull { e ->
        val o = e.o() ?: return@mapNotNull null
        val dep = parseDateTime(o.str("departure_date_time")) ?: return@mapNotNull null
        val arr = parseDateTime(o.str("arrival_date_time")) ?: return@mapNotNull null
        val sections = o.arr("sections").orEmpty().mapNotNull { section(it) }
        Journey(
            departure = dep,
            arrival = arr,
            durationS = o.int("duration") ?: java.time.Duration.between(dep, arr).seconds.toInt(),
            transfers = o.int("nb_transfers") ?: (sections.count { it is Section.Transit } - 1).coerceAtLeast(0),
            walkingS = o.obj("durations")?.int("walking") ?: sections.filterIsInstance<Section.Walk>().sumOf { it.durationS },
            co2Grams = o.obj("co2_emission")?.str("value")?.toDoubleOrNull(),
            type = o.str("type"),
            sections = sections,
        )
    }

    private fun section(e: JsonElement): Section? {
        val o = e.o() ?: return null
        val dur = o.int("duration") ?: 0
        val dep = parseDateTime(o.str("departure_date_time"))
        val arr = parseDateTime(o.str("arrival_date_time"))
        val path = o.obj("geojson")?.arr("coordinates").orEmpty().mapNotNull { pt ->
            val a = pt as? JsonArray ?: return@mapNotNull null
            val lon = (a.getOrNull(0) as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
            val lat = (a.getOrNull(1) as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
            LatLon(lat, lon)
        }
        return when (o.str("type")) {
            "public_transport", "on_demand_transport" -> {
                val di = o.obj("display_informations") ?: return null
                val from = endpointStop(o.obj("from")) ?: return null
                val to = endpointStop(o.obj("to")) ?: return null
                val stops = o.arr("stop_date_times").orEmpty().mapNotNull { s -> s.o()?.obj("stop_point")?.let(::stopRef) }
                val baseDep = parseDateTime(o.str("base_departure_date_time"))
                val lineId = o.arr("links").orEmpty().mapNotNull { it.o() }.firstOrNull { it.str("type") == "line" }?.str("id")
                Section.Transit(
                    line = lineStyle(di, lineId),
                    direction = di.str("direction") ?: di.str("headsign") ?: "",
                    from = from, to = to, stops = stops,
                    durationS = dur, departure = dep, arrival = arr,
                    path = path.ifEmpty { stops.mapNotNull { it.pos } },
                    baseDeparture = baseDep,
                )
            }
            "street_network", "transfer", "crow_fly" -> {
                if (dur == 0 && o.str("type") == "crow_fly") return null
                Section.Walk(
                    fromName = endpointName(o.obj("from")),
                    toName = endpointName(o.obj("to")),
                    mode = o.str("mode") ?: o.str("transfer_type") ?: "walking",
                    durationS = dur, departure = dep, arrival = arr, path = path,
                )
            }
            "waiting" -> Section.Wait(dur, dep, arr)
            else -> null
        }
    }

    private fun endpointStop(o: JsonObject?): StopRef? {
        o ?: return null
        val type = o.str("embedded_type") ?: return null
        val inner = o.obj(type) ?: return null
        val name = o.str("name") ?: inner.str("name") ?: return null
        return StopRef(inner.str("id") ?: o.str("id") ?: name, name, inner.obj("coord")?.let(::coord))
    }

    private fun endpointName(o: JsonObject?): String = o?.str("name") ?: ""

    // ---- disruptions and line reports ----

    /** Lines from a pt_objects search, without duplicates. */
    fun lines(json: String): List<LineStyle> = root(json)?.arr("pt_objects").orEmpty().mapNotNull { e ->
        val o = e.o() ?: return@mapNotNull null
        if (o.str("embedded_type") != "line") return@mapNotNull null
        o.obj("line")?.let(::navitiaLine)?.takeIf { it.code.isNotBlank() }
    }.distinctBy { it.lineId ?: "${it.mode}:${it.code}" }

    private fun navitiaLine(line: JsonObject): LineStyle = LineStyle(
        code = line.str("code") ?: line.str("name") ?: "",
        mode = line.obj("commercial_mode")?.str("name") ?: line.arr("physical_modes")?.firstOrNull()?.o()?.str("name") ?: "",
        color = line.str("color")?.trimStart('#')?.takeIf { it.length == 6 },
        textColor = line.str("text_color")?.trimStart('#')?.takeIf { it.length == 6 },
        network = line.obj("network")?.str("name"),
        lineId = line.str("id"),
    )

    fun lineReports(json: String): List<LineReport> {
        val r = root(json) ?: return emptyList()
        val all = disruptions(r)
        return r.arr("line_reports").orEmpty().mapNotNull { e ->
            val o = e.o() ?: return@mapNotNull null
            val line = o.obj("line") ?: return@mapNotNull null
            val ids = (line.arr("links").orEmpty() + o.arr("pt_objects").orEmpty().flatMap { p -> p.o()?.arr("links").orEmpty() })
                .mapNotNull { it.o() }
                .filter { it.str("type") == "disruption" }
                .mapNotNull { it.str("id") }
                .distinct()
            val ds = ids.mapNotNull { all[it] }.filter { it.status != "past" }
            if (ds.isEmpty()) return@mapNotNull null
            LineReport(navitiaLine(line), ds.sortedByDescending { it.blocking })
        }
    }

    private fun disruptions(r: JsonObject): Map<String, Disruption> = r.arr("disruptions").orEmpty().mapNotNull { e ->
        val o = e.o() ?: return@mapNotNull null
        val id = o.str("id") ?: o.str("disruption_id") ?: return@mapNotNull null
        val messages = o.arr("messages").orEmpty().mapNotNull { it.o() }
        fun channel(m: JsonObject) = m.obj("channel")?.arr("types").orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
        val title = messages.firstOrNull { "title" in channel(it) }?.str("text")
        val body = messages.firstOrNull { "web" in channel(it) }?.str("text")
            ?: messages.firstOrNull { "title" !in channel(it) }?.str("text")
            ?: title
            ?: return@mapNotNull null
        val period = o.arr("application_periods")?.firstOrNull()?.o()
        val sev = o.obj("severity")
        id to Disruption(
            id = id,
            title = title?.let(::stripHtml),
            message = stripHtml(body),
            severity = sev?.str("name"),
            effect = sev?.str("effect"),
            color = sev?.str("color")?.trimStart('#')?.takeIf { it.length == 6 },
            begin = parseDateTime(period?.str("begin")),
            end = parseDateTime(period?.str("end")),
            status = o.str("status"),
        )
    }.toMap()

    /** Disruption texts come as HTML; the app shows plain text. */
    fun stripHtml(s: String): String = s
        .replace(Regex("(?i)<br\\s*/?>|</p>|</li>"), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&#39;", "'").replace("&quot;", "\"").replace("&rsquo;", "’").replace("&eacute;", "é").replace("&egrave;", "è")
        .replace(Regex("[ \\t]+"), " ")
        .replace(Regex("\\n\\s*\\n+"), "\n")
        .trim()

    // ---- JSON helpers ----

    private val json = Json { ignoreUnknownKeys = true }

    private fun root(s: String): JsonObject? = try {
        json.parseToJsonElement(s) as? JsonObject
    } catch (e: Exception) {
        null
    }

    private fun coord(o: JsonObject): LatLon? {
        val lat = o.str("lat")?.toDoubleOrNull() ?: return null
        val lon = o.str("lon")?.toDoubleOrNull() ?: return null
        if (lat == 0.0 && lon == 0.0) return null
        return LatLon(lat, lon)
    }

    private fun JsonElement.o(): JsonObject? = this as? JsonObject
    private fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject
    private fun JsonObject.arr(k: String): JsonArray? = this[k] as? JsonArray
    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeUnless { it is kotlinx.serialization.json.JsonNull }?.content
    private fun JsonObject.int(k: String): Int? = str(k)?.toDoubleOrNull()?.toInt()
    private fun JsonObject.bool(k: String): Boolean? = str(k)?.toBooleanStrictOrNull()
}
