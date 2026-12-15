package lune.app.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import lune.core.geo.LatLon

/** One-off "where am I" for search and nearby stops. Nothing keeps running afterwards. */
class CurrentLocation(private val context: Context) {
    fun permitted(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun get(): LatLon? {
        if (!permitted()) return null
        return try {
            val hasPlay = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
            if (hasPlay) {
                val client = LocationServices.getFusedLocationProviderClient(context)
                val fresh = withTimeoutOrNull(8_000) {
                    val cts = CancellationTokenSource()
                    try {
                        client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token).await()
                    } finally {
                        cts.cancel()
                    }
                }
                val loc = fresh ?: client.lastLocation.await()
                loc?.let { LatLon(it.latitude, it.longitude) }
            } else {
                val lm = context.getSystemService(LocationManager::class.java)
                listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                    .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
                    .maxByOrNull { it.time }
                    ?.let { LatLon(it.latitude, it.longitude) }
            }
        } catch (e: Exception) {
            null
        }
    }
}
