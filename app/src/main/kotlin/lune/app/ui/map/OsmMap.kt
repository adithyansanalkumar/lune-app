package lune.app.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import lune.core.geo.LatLon
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.FolderOverlay
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.TilesOverlay

val PARIS_CENTER = GeoPoint(48.8566, 2.3522)

fun LatLon.geo() = GeoPoint(lat, lon)

/** Named overlay groups on a map, so each screen can replace one layer without touching the others. */
class MapLayers(val map: MapView) {
    private val folders = linkedMapOf<String, FolderOverlay>()

    fun set(name: String, overlays: List<Overlay>) {
        val folder = folders.getOrPut(name) { FolderOverlay().also { map.overlays.add(it) } }
        folder.items.clear()
        overlays.forEach { folder.add(it) }
        map.invalidate()
    }

    fun clear(name: String) = set(name, emptyList())

    /** Creates empty layers in drawing order (first is lowest), so later updates keep that order. */
    fun prepare(vararg names: String) = names.forEach { if (it !in folders) set(it, emptyList()) }
}

/**
 * Dark OpenStreetMap view for Compose. [onReady] runs once with the map and its layer helper;
 * [update] runs on every recomposition. The map follows the screen's lifecycle.
 */
@Composable
fun OsmMap(
    modifier: Modifier = Modifier,
    center: GeoPoint = PARIS_CENTER,
    zoom: Double = 12.0,
    onReady: (MapLayers) -> Unit = {},
    update: (MapLayers) -> Unit = {},
) {
    val context = LocalContext.current
    val layers = remember {
        Configuration.getInstance().userAgentValue = "lune.app"
        Configuration.getInstance().osmdroidBasePath = context.cacheDir
        Configuration.getInstance().osmdroidTileCache = context.cacheDir.resolve("tiles")
        val map = MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            overlayManager.tilesOverlay.setColorFilter(TilesOverlay.INVERT_COLORS)
            overlayManager.tilesOverlay.loadingBackgroundColor = android.graphics.Color.parseColor("#0F0B22")
            overlayManager.tilesOverlay.loadingLineColor = android.graphics.Color.parseColor("#1A1436")
            isTilesScaledToDpi = true
            minZoomLevel = 8.0
            maxZoomLevel = 19.0
            controller.setZoom(zoom)
            controller.setCenter(center)
        }
        MapLayers(map).also(onReady)
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> layers.map.onResume()
                Lifecycle.Event.ON_PAUSE -> layers.map.onPause()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) layers.map.onResume()
        onDispose {
            owner.lifecycle.removeObserver(observer)
            layers.map.onPause()
            layers.map.onDetach()
        }
    }
    AndroidView(factory = { layers.map }, update = { update(layers) }, modifier = modifier)
}

fun MapView.fit(points: List<LatLon>, paddingPx: Int = 120) {
    if (points.isEmpty()) return
    if (points.size == 1) {
        controller.setZoom(16.0)
        controller.setCenter(points[0].geo())
        return
    }
    val box = BoundingBox.fromGeoPoints(points.map { it.geo() })
    // Before the first layout the view has no size; wait for it.
    post { zoomToBoundingBox(box.increaseByScale(1.15f), false, paddingPx) }
}

fun polyline(map: MapView, points: List<LatLon>, color: Int, widthPx: Float, dashed: Boolean = false): Polyline =
    Polyline(map).apply {
        setPoints(points.map { it.geo() })
        outlinePaint.color = color
        outlinePaint.strokeWidth = widthPx
        outlinePaint.strokeCap = Paint.Cap.ROUND
        outlinePaint.isAntiAlias = true
        if (dashed) outlinePaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(widthPx * 1.5f, widthPx * 1.5f), 0f)
        infoWindow = null
    }

/** Bitmap marker icons drawn in code (no image assets needed). */
object MapIcons {
    private fun px(context: Context, dp: Float) = dp * context.resources.displayMetrics.density

    // Screens redraw markers every few seconds; reuse the bitmaps instead of drawing new ones each time.
    private val cache = HashMap<String, Drawable>()

    fun dot(context: Context, fill: Int, sizeDp: Float = 12f, stroke: Int = android.graphics.Color.WHITE, strokeDp: Float = 2f): Drawable =
        cache.getOrPut("dot|$fill|$sizeDp|$stroke|$strokeDp") { drawDot(context, fill, sizeDp, stroke, strokeDp) }

    fun vehicle(context: Context, text: String, bg: Int, fg: Int): Drawable =
        cache.getOrPut("veh|$text|$bg|$fg") { drawVehicle(context, text, bg, fg) }

    private fun drawDot(context: Context, fill: Int, sizeDp: Float, stroke: Int, strokeDp: Float): Drawable {
        val size = px(context, sizeDp).toInt().coerceAtLeast(4)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val r = size / 2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = stroke
        c.drawCircle(r, r, r, p)
        p.color = fill
        c.drawCircle(r, r, r - px(context, strokeDp), p)
        return BitmapDrawable(context.resources, bmp)
    }

    /** Rounded label with a glow ring, used for vehicles ("B", "91"). */
    private fun drawVehicle(context: Context, text: String, bg: Int, fg: Int): Drawable {
        val h = px(context, 34f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = px(context, 14f)
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val w = maxOf(h, p.measureText(text) + px(context, 20f))
        val ring = px(context, 5f)
        val bmp = Bitmap.createBitmap((w + ring * 2).toInt(), (h + ring * 2).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.color = android.graphics.Color.argb(90, 201, 184, 255)
        c.drawRoundRect(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat(), (h + ring * 2) / 2, (h + ring * 2) / 2, fill)
        fill.color = android.graphics.Color.WHITE
        c.drawRoundRect(ring - 2, ring - 2, ring + w + 2, ring + h + 2, h / 2 + 2, h / 2 + 2, fill)
        fill.color = bg
        c.drawRoundRect(ring, ring, ring + w, ring + h, h / 2, h / 2, fill)
        p.color = fg
        val y = ring + h / 2 - (p.descent() + p.ascent()) / 2
        c.drawText(text, ring + w / 2, y, p)
        return BitmapDrawable(context.resources, bmp)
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
