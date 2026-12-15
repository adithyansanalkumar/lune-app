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
private const val NIGHT = 0xFF1D1E21.toInt()

private fun LatLon.ll() = LatLng(lat, lon)
private fun LatLng.lune() = LatLon(latitude, longitude)
private fun LatLon.point() = Point.fromLngLat(lon, lat)
private fun hex(color: Int) = String.format("#%06X", 0xFFFFFF and color)

private object NightStyle {
    @Volatile private var json: String? = null
    fun json(context: Context): String = json ?: context.assets.open("map/lune-night.json").bufferedReader().use { it.readText() }.also { json = it }
}

/**
 * The live map shown on every screen that has one: a vector map (OpenFreeMap tiles, no key needed)
 * in calm, solid dark colours. [onReady] runs once, when the style has loaded, with the [MapScene]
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
            .attributionTintColor(0xFF8D8F95.toInt())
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
    private val fleets = HashMap<String, Fleet>()
    private var running = true

    /** Called with the place tapped when nothing tappable was hit. */
    var onTap: ((LatLon) -> Unit)? = null

    /** Called when the person pans or zooms the map themselves (for example to stop following). */
    var onUserMove: (() -> Unit)? = null

    init {
        map.addOnMapClickListener { latLng ->
            val p = map.projection.toScreenLocation(latLng)
            val r = 16 * density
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

    private fun source(id: String, create: (String) -> Unit = {}): GeoJsonSource =
        sources.getOrPut(id) {
            GeoJsonSource("$id-src", FeatureCollection.fromFeatures(emptyList()), GeoJsonOptions()).also {
                style.addSource(it)
                create("$id-src")
            }
        }

    /** Solid lines with round ends. [casing] adds a darker outline so a line stands out from the streets. */
    fun lines(id: String, lines: List<MapLine>, width: Float, casing: Boolean = false, dashed: Boolean = false) {
        val src = source(id) { s ->
            val alpha = Expression.get("alpha")
            if (casing) {
                style.addLayer(
                    LineLayer("$id-casing", s).withProperties(
                        PropertyFactory.lineColor(Expression.toColor(Expression.get("casing"))),
                        PropertyFactory.lineWidth(width + 3f),
                        PropertyFactory.lineOpacity(alpha),
                        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                    ),
                )
            }
            style.addLayer(
                LineLayer(id, s).withProperties(
                    PropertyFactory.lineColor(Expression.toColor(Expression.get("color"))),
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
                        addStringProperty("casing", hex(darker(l.color)))
                        addNumberProperty("alpha", l.alpha)
                    }
                },
            ),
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
                        PropertyFactory.textColor(0xFFE4E5E8.toInt()),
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
     * Shows vehicle badges (such as "B" or "613"). Each one is matched to the previous call by its key,
     * and a new position glides from the old one over about one refresh, so vehicles move instead of
     * jumping. A vehicle missing from [marks] disappears. With [follow] set to a key, the camera glides along
     * with that vehicle. [onClick] makes the badges tappable.
     */
    fun vehicles(id: String, marks: List<VehicleMark>, follow: String? = null, onClick: ((String) -> Unit)? = null) {
        val fleet = fleets.getOrPut(id) { Fleet(id, onClick) }
        fleet.show(marks, follow)
    }

    /** One vehicle; a null [pos] hides it. */
    fun vehicle(id: String, pos: LatLon?, label: String, bg: Int, fg: Int, follow: Boolean = false) {
        vehicles(id, listOfNotNull(pos?.let { VehicleMark(id, it, label, bg, fg) }), if (follow) id else null)
    }

    fun follow(id: String, follow: Boolean) {
        val fleet = fleets[id] ?: return
        fleet.followKey = if (follow) fleet.only() else null
        if (follow) fleet.followed()?.shown?.let { map.animateCamera(CameraUpdateFactory.newLatLng(it), 700) }
    }

    fun center(): LatLon = map.cameraPosition.target?.lune() ?: PARIS_CENTER

    fun flyTo(pos: LatLon, zoom: Double? = null, durationMs: Int = 900) {
        val camera = CameraPosition.Builder().target(pos.ll())
        zoom?.let { camera.zoom(it) }
        map.animateCamera(CameraUpdateFactory.newCameraPosition(camera.build()), durationMs)
    }

    /** Frames [points] with [paddingDp] around them (more at the bottom with [bottomDp]); waits for layout if needed. */
    fun fit(points: List<LatLon>, paddingDp: Int = 56, durationMs: Int = 900, bottomDp: Int = paddingDp, maxZoom: Double = 16.0) {
        if (points.isEmpty()) return
        if (points.size == 1 || points.all { distanceMeters(it, points[0]) < 50.0 }) {
            flyTo(points[0], 15.5, durationMs)
            return
        }
        val bounds = LatLngBounds.Builder().includes(points.map { it.ll() }).build()
        val pad = (paddingDp * density).toInt()
        val bottom = (bottomDp * density).toInt()
        view.doOnLayout {
            val camera = map.getCameraForLatLngBounds(bounds, intArrayOf(pad, pad, pad, bottom)) ?: return@doOnLayout
            val capped = CameraPosition.Builder(camera).zoom(minOf(camera.zoom, maxZoom)).build()
            map.animateCamera(CameraUpdateFactory.newCameraPosition(capped), durationMs)
        }
    }

    /** Turns on the "you are here" dot. The caller checks the location permission first. */
    @SuppressLint("MissingPermission")
    fun showMyLocation(center: Boolean) {
        val lc = map.locationComponent
        if (!lc.isLocationComponentActivated) {
            val options = LocationComponentOptions.builder(context)
                .foregroundTintColor(0xFF4A90E2.toInt())
                .backgroundTintColor(android.graphics.Color.WHITE)
                .bearingTintColor(0xFF4A90E2.toInt())
                .accuracyColor(0xFF4A90E2.toInt())
                .accuracyAlpha(0.10f)
                .pulseEnabled(true)
                .pulseFadeEnabled(true)
                .pulseColor(0xFF4A90E2.toInt())
                .pulseMaxRadius(30f)
                .pulseSingleDuration(2400f)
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
        fleets.values.forEach { it.settle() }
    }

    internal fun resume() {
        running = true
    }

    internal fun dispose() {
        running = false
        fleets.values.forEach { it.stop() }
    }

    /** A set of vehicle badges, each in its own layer slot, reused as vehicles come and go. */
    private inner class Fleet(val id: String, val onClick: ((String) -> Unit)?) {
        private val byKey = LinkedHashMap<String, Vehicle>()
        private val spare = ArrayList<Vehicle>()
        private var slots = 0
        var followKey: String? = null

        fun only(): String? = byKey.keys.singleOrNull()
        fun followed(): Vehicle? = followKey?.let { byKey[it] }

        fun show(marks: List<VehicleMark>, follow: String?) {
            followKey = follow
            val keep = marks.map { it.key }.toSet()
            byKey.keys.filter { it !in keep }.forEach { k -> byKey.remove(k)?.let { it.hide(); spare.add(it) } }
            for (m in marks) {
                val v = byKey.getOrPut(m.key) { spare.removeLastOrNull() ?: Vehicle("$id-${slots++}", this) }
                v.moveTo(m)
            }
        }

        fun settle() = byKey.values.forEach { it.settle() }
        fun stop() = (byKey.values + spare).forEach { it.stop() }
    }

    private inner class Vehicle(val id: String, val fleet: Fleet) {
        var shown: LatLng? = null
        private var key = ""
        private var icon = ""
        private var animator: ValueAnimator? = null
        private val src = source(id) { s ->
            style.addLayer(
                SymbolLayer(id, s).withProperties(
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                ),
            )
            fleet.onClick?.let { clickable.add(id to it) }
        }

        fun moveTo(m: VehicleMark) {
            key = m.key
            restyle(m)
            animator?.cancel()
            val from = shown
            val to = m.pos.ll()
            // First sighting, or a jump too big to be travel (new trip, refreshed estimate): place it directly.
            if (from == null || from.distanceTo(to) > 5_000 || !running) {
                place(to)
                if (fleet.followKey == key) map.animateCamera(CameraUpdateFactory.newLatLng(to), 800)
                return
            }
            if (from.distanceTo(to) < 0.5) return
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

        fun hide() {
            animator?.cancel()
            shown = null
            src.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        }

        /** Jumps to where the vehicle is heading, so it is in the right place when the map comes back. */
        fun settle() {
            animator?.end()
        }

        fun stop() {
            animator?.cancel()
        }

        private fun place(p: LatLng) {
            shown = p
            src.setGeoJson(Feature.fromGeometry(Point.fromLngLat(p.longitude, p.latitude)).apply { addStringProperty("key", key) })
            if (fleet.followKey == key) map.moveCamera(CameraUpdateFactory.newLatLng(p))
        }

        private fun restyle(m: VehicleMark) {
            val label = m.label.ifBlank { "•" }
            val name = "vehicle|$label|${m.bg}|${m.fg}"
            if (name != icon) {
                icon = name
                if (style.getImage(name) == null) style.addImage(name, badge(label, m.bg, m.fg))
                style.getLayer(id)?.setProperties(PropertyFactory.iconImage(name))
            }
            style.getLayer(id)?.setProperties(PropertyFactory.iconOpacity(m.alpha))
        }
    }

    /** Rounded vehicle badge with a white ring, drawn in code so no image assets are needed. */
    private fun badge(text: String, bg: Int, fg: Int): Bitmap {
        val d = density
        val h = 26 * d
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 13 * d
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val w = maxOf(h + 6 * d, p.measureText(text) + 16 * d)
        val ring = 2.5f * d
        val shadow = 2 * d
        val bmp = Bitmap.createBitmap((w + ring * 2).toInt(), (h + ring * 2 + shadow).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val outer = h / 2 + ring
        fill.color = android.graphics.Color.argb(90, 0, 0, 0)
        c.drawRoundRect(0f, shadow, w + ring * 2, h + ring * 2 + shadow, outer, outer, fill)
        fill.color = android.graphics.Color.WHITE
        c.drawRoundRect(0f, 0f, w + ring * 2, h + ring * 2, outer, outer, fill)
        fill.color = bg
        c.drawRoundRect(ring, ring, ring + w, ring + h, h / 2, h / 2, fill)
        p.color = fg
        c.drawText(text, ring + w / 2, ring + h / 2 - (p.descent() + p.ascent()) / 2, p)
        return bmp
    }
}

/** A vehicle on the map: [key] identifies it between updates (and comes back when it is tapped). */
data class VehicleMark(val key: String, val pos: LatLon, val label: String, val bg: Int, val fg: Int, val alpha: Float = 1f)

/** A darker shade of [color], for outlines. */
fun darker(color: Int, factor: Float = 0.55f): Int {
    val r = ((color shr 16 and 0xFF) * factor).toInt()
    val g = ((color shr 8 and 0xFF) * factor).toInt()
    val b = ((color and 0xFF) * factor).toInt()
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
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
