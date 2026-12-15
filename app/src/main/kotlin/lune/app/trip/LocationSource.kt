package lune.app.trip

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import lune.core.geo.LatLon
import lune.core.trip.Fix
import lune.core.trip.LocationSpec

interface LocationSource {
    fun start(spec: LocationSpec, onFix: (Fix) -> Unit)
    fun update(spec: LocationSpec)
    fun stop()
}

private fun Location.toFix() = Fix(LatLon(latitude, longitude), if (hasAccuracy()) accuracy else 999f, System.currentTimeMillis())

/** Fused provider from Play Services, falling back to the platform GPS provider without it. */
class FusedLocationSource(private val context: Context) : LocationSource {
    private val hasPlay = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(context) }
    private val manager by lazy { context.getSystemService(LocationManager::class.java) }
    private var onFix: ((Fix) -> Unit)? = null

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach { loc -> onFix?.invoke(loc.toFix()) }
        }
    }
    private val listener = LocationListener { loc -> onFix?.invoke(loc.toFix()) }

    override fun start(spec: LocationSpec, onFix: (Fix) -> Unit) {
        this.onFix = onFix
        request(spec)
    }

    override fun update(spec: LocationSpec) {
        if (onFix == null) return
        remove()
        request(spec)
    }

    @SuppressLint("MissingPermission") // checked before the trip starts
    private fun request(spec: LocationSpec) {
        try {
            if (hasPlay) {
                val priority = if (spec.highAccuracy) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY
                val req = LocationRequest.Builder(priority, spec.intervalMs)
                    .setMinUpdateIntervalMillis(spec.intervalMs / 2)
                    .build()
                fused.requestLocationUpdates(req, callback, Looper.getMainLooper())
            } else {
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, spec.intervalMs, 0f, listener, Looper.getMainLooper())
            }
        } catch (e: SecurityException) {
            // Permission revoked mid-trip: the engine's underground warning and the backup timer still apply.
        }
    }

    private fun remove() {
        if (hasPlay) fused.removeLocationUpdates(callback) else manager.removeUpdates(listener)
    }

    override fun stop() {
        if (onFix != null) remove()
        onFix = null
    }
}
