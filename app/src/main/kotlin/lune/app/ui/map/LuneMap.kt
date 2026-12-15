package lune.app.ui.map

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Gravity
import android.view.animation.LinearInterpolator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.doOnLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import lune.core.geo.LatLon
import lune.core.geo.distanceMeters
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

val PARIS_CENTER = LatLon(48.8566, 2.3522)

/** A line to draw, such as an RER branch or a leg of a journey. [alpha] dims it (passed part of a route). */
data class MapLine(val points: List<LatLon>, val color: Int, val alpha: Float = 1f)

/** A tappable dot with an optional label, such as a station or a stop. [key] comes back in the click callback. */
data class MapDot(
    val pos: LatLon,
    val key: String,
    val label: String? = null,
    val color: Int = 0xFF120D2B.toInt(),
    val stroke: Int = android.graphics.Color.WHITE,
    val alpha: Float = 1f,
)

private const val FONT = "Noto Sans Regular"
private const val NIGHT = 0xFF150F33.toInt()

private fun LatLon.ll() = LatLng(lat, lon)
private fun LatLng.lune() = LatLon(latitude, longitude)
private fun LatLon.point() = Point.fromLngLat(lon, lat)
private fun hex(color: Int) = String.format("#%06X", 0xFFFFFF and color)
private fun withAlpha(color: Int, alpha: Int) = (color and 0xFFFFFF) or (alpha shl 24)

private object NightStyle {
    @Volatile private var json: String? = null
    fun json(context: Context): String = json ?: context.assets.open("map/lune-night.json").bufferedReader().use { it.readText() }.also { json = it }
}

/**
 * The live map shown on every screen that has one: a vector map (OpenFreeMap tiles, no key needed)
 * in Lune's night colours. [onReady] runs once, when the style has loaded, with the [MapScene]
 * that screens draw on. The map follows the screen's lifecycle, so nothing runs while it is hidden.
 */
@Composable
fun LuneMap(
    modifier: Modifier = Modifier,
    center: LatLon = PARIS_CENTER,
    zoom: Double = 12.0,
    compassTopDp: Int = 72,
    attributionGravity: Int = Gravity.BOTTOM or Gravity.START,
    onReady: (MapScene) -> Unit,
) {
    val context = LocalContext.current
    val ready by rememberUpdatedState(onReady)
    val view = remember {
        MapLibre.getInstance(context)
        val options = MapLibreMapOptions.createFromAttributes(context)
            .camera(CameraPosition.Builder().target(center.ll()).zoom(zoom).build())
            .logoEnabled(false)
            .attributionEnabled(true)
            .attributionTintColor(0xFFA996E8.toInt())
            .attributionGravity(attributionGravity)
            .compassEnabled(true)
            .compassGravity(Gravity.TOP or Gravity.END)
            .minZoomPreference(6.0)
            .maxZoomPreference(19.0)
            .foregroundLoadColor(NIGHT)
        MapView(context, options).also { it.onCreate(null) }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(view, owner) {
        var scene: MapScene? = null
        var disposed = false
        val d = context.resources.displayMetrics.density
        view.getMapAsync { map ->
            if (disposed) return@getMapAsync
            map.uiSettings.setCompassMargins(0, (compassTopDp * d).toInt(), (16 * d).toInt(), 0)
            map.uiSettings.setAttributionMargins((10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt())
            map.uiSettings.isTiltGesturesEnabled = false
            map.setStyle(Style.Builder().fromJson(NightStyle.json(context))) { style ->
                if (disposed) return@setStyle
                scene = MapScene(view, map, style, context).also(ready)
            }
        }
        // 0 = created, 1 = started, 2 = resumed: step the map through each state in order.
        var state = 0
        fun moveTo(target: Int) {
            while (state < target) {
                state++
                if (state == 1) { view.onStart(); scene?.resume() } else view.onResume()
            }
            while (state > target) {
                if (state == 2) view.onPause() else { scene?.pause(); view.onStop() }
                state--
            }
        }
        fun sync() = moveTo(
            when {
                owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) -> 2
                owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) -> 1
                else -> 0
            },
        )
        val observer = LifecycleEventObserver { _, _ -> sync() }
        owner.lifecycle.addObserver(observer)
        sync()
        onDispose {
            disposed = true
            owner.lifecycle.removeObserver(observer)
            moveTo(0)
            scene?.dispose()
            view.onDestroy()
        }
    }
    AndroidView(factory = { view }, modifier = modifier)
}

/**
 * What a screen draws on the map. Each `lines`/`dots` id is created the first time it is used and
 * only has its data replaced after that, so call them once in drawing order (lowest first) when the
 * map is ready, then again whenever the data changes.
 */
class MapScene internal constructor(
    val view: MapView,
    val map: MapLibreMap,
    private val style: Style,
    private val context: Context,
) {
    private val density = context.resources.displayMetrics.density
    private val sources = HashMap<String, GeoJsonSource>()
    private val clickable = ArrayList<Pair<String, (String) -> Unit>>()
    private val vehicles = HashMap<String, Vehicle>()
    private val flows = HashMap<String, ValueAnimator>()
    private var running = true

    /** Called with the place tapped when no tappable dot was hit. */
    var onTap: ((LatLon) -> Unit)? = null

    /** Called when the person pans or zooms the map themselves (for example to stop following). */
    var onUserMove: (() -> Unit)? = null

    init {
        map.addOnMapClickListener { latLng ->
            val p = map.projection.toScreenLocation(latLng)
            val r = 14 * density
            val box = RectF(p.x - r, p.y - r, p.x + r, p.y + r)
            // Later layers are drawn on top, so check them first.
            for ((layer, onClick) in clickable.asReversed()) {
                val hit = map.queryRenderedFeatures(box, layer).firstOrNull()
                val key = hit?.getStringProperty("key")
                if (key != null) {
                    onClick(key)
                    return@addOnMapClickListener true
                }
            }
            onTap?.let { it(latLng.lune()); true } ?: false
        }
        map.addOnCameraMoveStartedListener { reason ->
            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) onUserMove?.invoke()
        }
    }

    private fun source(id: String, lineMetrics: Boolean = false, create: (String) -> Unit = {}): GeoJsonSource =
        sources.getOrPut(id) {
            val options = if (lineMetrics) GeoJsonOptions().withLineMetrics(true) else GeoJsonOptions()
            GeoJsonSource("$id-src", FeatureCollection.fromFeatures(emptyList()), options).also {
                style.addSource(it)
                create("$id-src")
            }
        }

    /** Lines with round ends. [glow] adds a soft blurred halo in the same colour underneath. */
    fun lines(id: String, lines: List<MapLine>, width: Float, glow: Boolean = false, dashed: Boolean = false) {
        val src = source(id) { s ->
            val alpha = Expression.get("alpha")
            val color = Expression.toColor(Expression.get("color"))
            if (glow) {
                style.addLayer(
                    LineLayer("$id-glow", s).withProperties(
                        PropertyFactory.lineColor(color),
                        PropertyFactory.lineWidth(width * 3.6f),
                        PropertyFactory.lineBlur(width * 2.4f),
                        PropertyFactory.lineOpacity(Expression.product(Expression.literal(0.6f), alpha)),
                        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                    ),
                )
            }
            style.addLayer(
                LineLayer(id, s).withProperties(
                    PropertyFactory.lineColor(color),
                    PropertyFactory.lineWidth(width),
                    PropertyFactory.lineOpacity(alpha),
                    PropertyFactory.lineCap(if (dashed) Property.LINE_CAP_BUTT else Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ).also { if (dashed) it.setProperties(PropertyFactory.lineDasharray(arrayOf(1.2f, 1.4f))) },
            )
        }
        src.setGeoJson(
            FeatureCollection.fromFeatures(
                lines.filter { it.points.size >= 2 }.map { l ->
                    Feature.fromGeometry(LineString.fromLngLats(l.points.map { it.point() })).apply {
                        addStringProperty("color", hex(l.color))
                        addNumberProperty("alpha", l.alpha)
                    }
                },
            ),
        )
    }

    /** White dashes that run along [points] in the direction of travel. */
    fun flow(id: String, points: List<LatLon>, width: Float) {
        val src = source(id) { s ->
            style.addLayer(
                LineLayer(id, s).withProperties(
                    PropertyFactory.lineColor(android.graphics.Color.WHITE),
                    PropertyFactory.lineWidth(width),
                    PropertyFactory.lineOpacity(0.75f),
                    PropertyFactory.lineDasharray(DASHES[0]),
                ),
            )
            flows[id] = ValueAnimator.ofInt(0, DASHES.size).apply {
                duration = 1100
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                var last = -1
                addUpdateListener {
                    val step = (it.animatedValue as Int).coerceAtMost(DASHES.lastIndex)
                    if (step != last) {
                        last = step
                        style.getLayer(id)?.setProperties(PropertyFactory.lineDasharray(DASHES[step]))
                    }
                }
                if (running) start()
            }
        }
        src.setGeoJson(
            if (points.size < 2) FeatureCollection.fromFeatures(emptyList())
            else FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(points.map { it.point() }))),
        )
    }

    /** Ringed dots. [labelMinZoom] shows each dot's label from that zoom in; [onClick] makes them tappable. */
    fun dots(
        id: String,
        dots: List<MapDot>,
        radius: Float,
        stroke: Float = 2f,
        labelMinZoom: Float? = null,
        onClick: ((String) -> Unit)? = null,
    ) {
        val src = source(id) { s ->
            val alpha = Expression.get("alpha")
            style.addLayer(
                CircleLayer(id, s).withProperties(
                    PropertyFactory.circleRadius(radius),
                    PropertyFactory.circleColor(Expression.toColor(Expression.get("color"))),
                    PropertyFactory.circleStrokeColor(Expression.toColor(Expression.get("stroke"))),
                    PropertyFactory.circleStrokeWidth(stroke),
                    PropertyFactory.circleOpacity(alpha),
                    PropertyFactory.circleStrokeOpacity(alpha),
                    PropertyFactory.circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP),
                ),
            )
            if (labelMinZoom != null) {
                style.addLayer(
                    SymbolLayer("$id-label", s).withProperties(
                        PropertyFactory.textField(Expression.get("label")),
                        PropertyFactory.textFont(arrayOf(FONT)),
                        PropertyFactory.textSize(11.5f),
                        PropertyFactory.textColor(0xFFECE6FF.toInt()),
                        PropertyFactory.textHaloColor(NIGHT),
                        PropertyFactory.textHaloWidth(1.6f),
                        PropertyFactory.textOpacity(alpha),
                        PropertyFactory.textVariableAnchor(arrayOf(Property.TEXT_ANCHOR_LEFT, Property.TEXT_ANCHOR_RIGHT, Property.TEXT_ANCHOR_TOP, Property.TEXT_ANCHOR_BOTTOM)),
                        PropertyFactory.textRadialOffset(radius / 9f + 0.4f),
                        PropertyFactory.textOptional(true),
                    ).also { it.minZoom = labelMinZoom },
                )
            }
            if (onClick != null) clickable.add(id to onClick)
        }
        src.setGeoJson(
            FeatureCollection.fromFeatures(
                dots.map { d ->
                    Feature.fromGeometry(d.pos.point()).apply {
                        addStringProperty("key", d.key)
                        addStringProperty("label", d.label ?: "")
                        addStringProperty("color", hex(d.color))
                        addStringProperty("stroke", hex(d.stroke))
                        addNumberProperty("alpha", d.alpha)
                    }
                },
            ),
        )
    }

    /**
     * Shows a vehicle badge (such as "B" or "91") at [pos]. A new position glides from the last one over
     * about one refresh, leaving a fading trail. With [follow] the camera glides along with it.
     * A null [pos] hides the vehicle.
     */
    fun vehicle(id: String, pos: LatLon?, label: String, bg: Int, fg: Int, follow: Boolean = false) {
        val v = vehicles.getOrPut(id) { Vehicle(id) }
        v.follow = follow
        v.moveTo(pos, label.ifBlank { "•" }, bg, fg)
    }

    fun follow(id: String, follow: Boolean) {
        val v = vehicles[id] ?: return
        v.follow = follow
        if (follow) v.shown?.let { map.animateCamera(CameraUpdateFactory.newLatLng(it), 700) }
    }

    fun center(): LatLon = map.cameraPosition.target?.lune() ?: PARIS_CENTER

    fun flyTo(pos: LatLon, zoom: Double? = null, durationMs: Int = 900) {
        val camera = CameraPosition.Builder().target(pos.ll())
        zoom?.let { camera.zoom(it) }
        map.animateCamera(CameraUpdateFactory.newCameraPosition(camera.build()), durationMs)
    }

    /** Frames [points]; waits for the map to be laid out if it is not yet. */
    fun fit(points: List<LatLon>, paddingDp: Int = 56, durationMs: Int = 900) {
        if (points.isEmpty()) return
        if (points.size == 1 || points.all { distanceMeters(it, points[0]) < 50.0 }) {
            flyTo(points[0], 15.5, durationMs)
            return
        }
        val bounds = LatLngBounds.Builder().includes(points.map { it.ll() }).build()
        val pad = (paddingDp * density).toInt()
        view.doOnLayout { map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, pad, pad, pad, pad), durationMs) }
    }

    /** Turns on the pulsing "you are here" dot. The caller checks the location permission first. */
    @SuppressLint("MissingPermission")
    fun showMyLocation(center: Boolean) {
        val lc = map.locationComponent
        if (!lc.isLocationComponentActivated) {
            val options = LocationComponentOptions.builder(context)
                .foregroundTintColor(0xFF7FB6F0.toInt())
                .backgroundTintColor(android.graphics.Color.WHITE)
                .bearingTintColor(0xFF7FB6F0.toInt())
                .accuracyColor(0xFF7FB6F0.toInt())
                .accuracyAlpha(0.12f)
                .pulseEnabled(true)
                .pulseFadeEnabled(true)
                .pulseColor(0xFF7FB6F0.toInt())
                .pulseMaxRadius(38f)
                .pulseSingleDuration(2200f)
                .build()
            lc.activateLocationComponent(
                LocationComponentActivationOptions.builder(context, style)
                    .locationComponentOptions(options)
                    .useDefaultLocationEngine(true)
                    .build(),
            )
        }
        lc.isLocationComponentEnabled = true
        lc.renderMode = RenderMode.COMPASS
        // With center, the camera glides to the person and keeps them in view until they pan the map.
        if (center) lc.setCameraMode(CameraMode.TRACKING, 900, 15.5, null, null, null)
        else lc.cameraMode = CameraMode.NONE
    }

    internal fun pause() {
        running = false
        flows.values.forEach { it.pause() }
        vehicles.values.forEach { it.pause() }
    }

    internal fun resume() {
        running = true
        flows.values.forEach { if (it.isPaused) it.resume() else if (!it.isStarted) it.start() }
    }

    internal fun dispose() {
        running = false
        flows.values.forEach { it.cancel() }
        vehicles.values.forEach { it.stop() }
    }

    private inner class Vehicle(val id: String) {
        var follow = false
        var shown: LatLng? = null
        private var color = 0
        private var icon = ""
        private var animator: ValueAnimator? = null
        private val trail = ArrayDeque<Pair<LatLng, Long>>()
        private val trailSrc = source("$id-trail", lineMetrics = true) { s ->
            style.addLayer(
                LineLayer("$id-trail", s).withProperties(
                    PropertyFactory.lineWidth(7f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
            )
        }
        private val pointSrc = source(id) { s ->
            style.addLayer(
                CircleLayer("$id-halo", s).withProperties(
                    PropertyFactory.circleRadius(24f),
                    PropertyFactory.circleBlur(1f),
                    PropertyFactory.circleOpacity(0.55f),
                ),
            )
            style.addLayer(
                SymbolLayer(id, s).withProperties(
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                ),
            )
        }

        fun moveTo(pos: LatLon?, label: String, bg: Int, fg: Int) {
            restyle(label, bg, fg)
            animator?.cancel()
            if (pos == null) {
                shown = null
                trail.clear()
                pointSrc.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
                trailSrc.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
                return
            }
            val from = shown
            val to = pos.ll()
            // First sighting, or a jump too big to be travel (new trip, refreshed estimate): place it directly.
            if (from == null || from.distanceTo(to) > 5_000 || !running) {
                trail.clear()
                place(to)
                if (follow) map.animateCamera(CameraUpdateFactory.newLatLng(to), 800)
                return
            }
            // Glide over roughly one refresh period so the badge keeps moving instead of jumping.
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 2_900
                interpolator = LinearInterpolator()
                addUpdateListener {
                    val f = it.animatedValue as Float
                    place(LatLng(from.latitude + (to.latitude - from.latitude) * f, from.longitude + (to.longitude - from.longitude) * f))
                }
                start()
            }
        }

        /** Jumps to where the vehicle is heading, so it is in the right place when the map comes back. */
        fun pause() {
            animator?.end()
        }

        fun stop() {
            animator?.cancel()
        }

        private fun place(p: LatLng) {
            shown = p
            pointSrc.setGeoJson(Point.fromLngLat(p.longitude, p.latitude))
            val now = System.currentTimeMillis()
            if (trail.isEmpty() || now - trail.last().second > 120) trail.addLast(p to now)
            while (trail.isNotEmpty() && (now - trail.first().second > 25_000 || trail.size > 200)) trail.removeFirst()
            val pts = trail.map { it.first } + p
            trailSrc.setGeoJson(
                if (pts.size < 2) FeatureCollection.fromFeatures(emptyList())
                else FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(pts.map { Point.fromLngLat(it.longitude, it.latitude) }))),
            )
            if (follow) map.moveCamera(CameraUpdateFactory.newLatLng(p))
        }

        private fun restyle(label: String, bg: Int, fg: Int) {
            val name = "vehicle|$label|$bg|$fg"
            if (name != icon) {
                icon = name
                if (style.getImage(name) == null) style.addImage(name, badge(label, bg, fg))
                style.getLayer(id)?.setProperties(PropertyFactory.iconImage(name))
            }
            if (bg != color) {
                color = bg
                style.getLayer("$id-halo")?.setProperties(PropertyFactory.circleColor(bg))
                style.getLayer("$id-trail")?.setProperties(
                    PropertyFactory.lineGradient(
                        Expression.interpolate(
                            Expression.linear(), Expression.lineProgress(),
                            Expression.stop(0f, Expression.color(withAlpha(bg, 0))),
                            Expression.stop(1f, Expression.color(withAlpha(bg, 230))),
                        ),
                    ),
                )
            }
        }
    }

    /** Rounded vehicle badge with a white ring, drawn in code so no image assets are needed. */
    private fun badge(text: String, bg: Int, fg: Int): Bitmap {
        val d = density
        val h = 30 * d
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 14 * d
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val w = maxOf(h + 4 * d, p.measureText(text) + 20 * d)
        val ring = 3 * d
        val bmp = Bitmap.createBitmap((w + ring * 2).toInt(), (h + ring * 2).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.color = android.graphics.Color.WHITE
        c.drawRoundRect(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat(), bmp.height / 2f, bmp.height / 2f, fill)
        fill.color = bg
        c.drawRoundRect(ring, ring, ring + w, ring + h, h / 2, h / 2, fill)
        p.color = fg
        c.drawText(text, ring + w / 2, ring + h / 2 - (p.descent() + p.ascent()) / 2, p)
        return bmp
    }

    private companion object {
        // Dash patterns that, stepped through in order, make the dashes appear to travel along the line.
        val DASHES: List<Array<Float>> = listOf(
            arrayOf(0f, 4f, 3f), arrayOf(0.5f, 4f, 2.5f), arrayOf(1f, 4f, 2f), arrayOf(1.5f, 4f, 1.5f),
            arrayOf(2f, 4f, 1f), arrayOf(2.5f, 4f, 0.5f), arrayOf(3f, 4f, 0f), arrayOf(0f, 0.5f, 3f, 3.5f),
            arrayOf(0f, 1f, 3f, 3f), arrayOf(0f, 1.5f, 3f, 2.5f), arrayOf(0f, 2f, 3f, 2f), arrayOf(0f, 2.5f, 3f, 1.5f),
            arrayOf(0f, 3f, 3f, 1f), arrayOf(0f, 3.5f, 3f, 0.5f),
        )
    }
}

/** Official RER colours, for drawing the bundled network. */
fun rerColor(line: String): Int = android.graphics.Color.parseColor(
    when (line) {
        "A" -> "#E3051C"
        "B" -> "#5291CE"
        "C" -> "#FFCE00"
        "D" -> "#00814F"
        "E" -> "#C04191"
        else -> "#B8A3F5"
    },
)

fun hexColor(hex: String?, fallback: Int = android.graphics.Color.parseColor("#B8A3F5")): Int = try {
    if (hex == null || hex.length != 6) fallback else android.graphics.Color.parseColor("#$hex")
} catch (e: IllegalArgumentException) {
    fallback
}
