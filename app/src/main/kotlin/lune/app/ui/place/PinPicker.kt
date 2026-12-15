package lune.app.ui.place

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import lune.core.geo.LatLon
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.TilesOverlay

private val PARIS = GeoPoint(48.8566, 2.3522)

/** OpenStreetMap view (dark-filtered); a tap drops the pin. */
@Composable
fun PinPicker(pin: LatLon?, onPick: (LatLon) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val map = remember {
        Configuration.getInstance().userAgentValue = "lune.app"
        Configuration.getInstance().osmdroidBasePath = context.cacheDir
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            overlayManager.tilesOverlay.setColorFilter(TilesOverlay.INVERT_COLORS)
            controller.setZoom(if (pin == null) 11.0 else 15.0)
            controller.setCenter(pin?.let { GeoPoint(it.lat, it.lon) } ?: PARIS)
        }
    }
    val marker = remember { Marker(map).apply { setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM) } }

    DisposableEffect(map) {
        map.onResume()
        onDispose { map.onPause(); map.onDetach() }
    }

    AndroidView(
        factory = {
            map.overlays.add(
                MapEventsOverlay(object : MapEventsReceiver {
                    override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                        onPick(LatLon(p.latitude, p.longitude))
                        return true
                    }

                    override fun longPressHelper(p: GeoPoint): Boolean = false
                }),
            )
            map
        },
        update = { view ->
            if (pin != null) {
                marker.position = GeoPoint(pin.lat, pin.lon)
                if (marker !in view.overlays) view.overlays.add(marker)
            } else {
                view.overlays.remove(marker)
            }
            view.invalidate()
        },
        modifier = modifier,
    )
}
