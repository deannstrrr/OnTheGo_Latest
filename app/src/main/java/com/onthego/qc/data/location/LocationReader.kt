package com.onthego.qc.data.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.osmdroid.util.GeoPoint
import kotlin.coroutines.resume

sealed interface LocationFix {
    data class Found(val point: GeoPoint, val accuracyMetres: Int?) : LocationFix
    data object NoPermission : LocationFix
    data object ProvidersOff : LocationFix
    data object NoFix : LocationFix
}

fun hasLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

val LOCATION_PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

/** Requests a fresh fix from GPS then network; accepts only fixes younger than 30 seconds. */
suspend fun readCurrentLocation(context: Context): LocationFix {
    val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    if (!hasLocationPermission(context)) return LocationFix.NoPermission
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        .filter { (fine || it != LocationManager.GPS_PROVIDER) && runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
    if (providers.isEmpty()) return LocationFix.ProvidersOff
    for (provider in providers) {
        val fix = withTimeoutOrNull(12_000L) {
            suspendCancellableCoroutine<android.location.Location?> { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                try {
                    LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(context)) { location ->
                        if (continuation.isActive) continuation.resume(location)
                    }
                } catch (_: Exception) {
                    if (continuation.isActive) continuation.resume(null)
                }
            }
        }
        if (fix != null && SystemClock.elapsedRealtimeNanos() - fix.elapsedRealtimeNanos in 0L..30_000_000_000L) {
            return LocationFix.Found(GeoPoint(fix.latitude, fix.longitude), if (fix.hasAccuracy()) fix.accuracy.toInt() else null)
        }
    }
    return LocationFix.NoFix
}
