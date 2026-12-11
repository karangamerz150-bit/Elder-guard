package com.example.hardware

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.domain.LocationSnapshot
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

sealed interface LocationFetchResult {
    data class Available(val snapshot: LocationSnapshot) : LocationFetchResult
    data class Unavailable(val reason: String) : LocationFetchResult
}

/**
 * Obtains real Android device GPS / network location (both continuous live stream and on-demand
 * fresh fixes) without ever fabricating mock coordinates.
 */
class LocationTracker(private val context: Context) {

    private val appContext = context.applicationContext
    private val fusedClient: FusedLocationProviderClient by lazy {
        LocationServices.getFusedLocationProviderClient(appContext)
    }

    @Volatile
    private var latestStreamLocation: LocationSnapshot? = null

    private var fusedCallback: LocationCallback? = null
    private var platformListener: LocationListener? = null
    private var activeIntervalMs: Long = -1L

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun isLocationEnabled(): Boolean {
        val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return false
        return try {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        } catch (_: Exception) {
            false
        }
    }

    fun isStreaming(): Boolean = fusedCallback != null || platformListener != null

    /**
     * Starts continuous real-time GPS/Network location streaming using FusedLocationProviderClient
     * plus Android LocationManager fallback so live coordinates stay fresh even when Google Play
     * Services is slow or unavailable.
     */
    @SuppressLint("MissingPermission")
    fun startLiveLocationUpdates(
        intervalMs: Long = 15_000L,
        onLocation: (LocationSnapshot) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        if (!hasLocationPermission()) {
            stopLiveLocationUpdates()
            onError("Location permission is not granted.")
            return false
        }
        if (!isLocationEnabled()) {
            stopLiveLocationUpdates()
            onError("Device GPS / Location services are turned off.")
            return false
        }

        // Avoid tearing down and restarting if already streaming at the requested cadence
        if (isStreaming() && activeIntervalMs == intervalMs) {
            return true
        }
        stopLiveLocationUpdates()
        activeIntervalMs = intervalMs

        var anyStarted = false

        // 1. Primary: FusedLocationProviderClient high-accuracy updates
        try {
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
                .setMinUpdateIntervalMillis((intervalMs / 2L).coerceAtLeast(3_000L))
                .setWaitForAccurateLocation(false)
                .build()

            val callback = object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) {
                    val best = result.lastLocation ?: result.locations.maxByOrNull { it.time } ?: return
                    val snapshot = best.toSnapshot()
                    latestStreamLocation = snapshot
                    onLocation(snapshot)
                }
            }
            fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
            fusedCallback = callback
            anyStarted = true
        } catch (e: Exception) {
            Log.w(TAG, "Fused live updates unavailable: ${e.message}")
        }

        // 2. Redundant native Android LocationManager stream (GPS + Network) for devices without GMS
        val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (lm != null) {
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    val snapshot = location.toSnapshot()
                    val current = latestStreamLocation
                    // Prefer newer or significantly more accurate fixes
                    if (current == null ||
                        snapshot.timestampMs >= current.timestampMs - 2_000L ||
                        (snapshot.accuracyMeters != null &&
                            current.accuracyMeters != null &&
                            snapshot.accuracyMeters < current.accuracyMeters)
                    ) {
                        latestStreamLocation = snapshot
                        onLocation(snapshot)
                    }
                }

                @Deprecated("Required on older Android APIs")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }

            var lmAttached = false
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { provider ->
                try {
                    if (lm.isProviderEnabled(provider)) {
                        lm.requestLocationUpdates(
                            provider,
                            intervalMs,
                            2f,
                            listener,
                            Looper.getMainLooper()
                        )
                        lmAttached = true
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "LocationManager stream failed for $provider: ${e.message}")
                }
            }
            if (lmAttached) {
                platformListener = listener
                anyStarted = true
            }
        }

        if (!anyStarted) {
            onError("Unable to start GPS location updates on this device.")
        }
        return anyStarted
    }

    fun stopLiveLocationUpdates() {
        fusedCallback?.let { cb ->
            try {
                fusedClient.removeLocationUpdates(cb)
            } catch (_: Exception) {
            }
        }
        fusedCallback = null

        platformListener?.let { listener ->
            try {
                val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                lm?.removeUpdates(listener)
            } catch (_: Exception) {
            }
        }
        platformListener = null
        activeIntervalMs = -1L
    }

    @SuppressLint("MissingPermission")
    suspend fun fetchBestRealLocation(
        timeoutMs: Long = 8_000L,
        allowRecentStreamMaxAgeSec: Long = 12L
    ): LocationFetchResult {
        if (!hasLocationPermission()) {
            return LocationFetchResult.Unavailable("Location permission is not granted.")
        }
        val gpsEnabled = isLocationEnabled()

        // 0. If live stream already delivered a very fresh fix, use it immediately for zero-lag SOS
        val recentStream = latestStreamLocation
        if (recentStream != null && recentStream.ageSeconds(System.currentTimeMillis()) <= allowRecentStreamMaxAgeSec) {
            return LocationFetchResult.Available(recentStream)
        }

        // 1. Attempt fresh high-accuracy fix via FusedLocationProviderClient when location is ON
        if (gpsEnabled) {
            val fresh = withTimeoutOrNull(timeoutMs) {
                val cts = CancellationTokenSource()
                try {
                    fusedClient.getCurrentLocation(
                        Priority.PRIORITY_HIGH_ACCURACY,
                        cts.token
                    ).await()
                } catch (_: Exception) {
                    null
                } finally {
                    cts.cancel()
                }
            }
            if (fresh != null) {
                val snapshot = fresh.toSnapshot()
                latestStreamLocation = snapshot
                return LocationFetchResult.Available(snapshot)
            }

            // 2. Fallback active single GPS/Network fix via native Android LocationManager
            val activeLm = fetchSinglePlatformLocation(timeoutMs = 4_500L)
            if (activeLm != null) {
                val snapshot = activeLm.toSnapshot()
                latestStreamLocation = snapshot
                return LocationFetchResult.Available(snapshot)
            }
        }

        // 3. Fallback to FusedLocationProviderClient last known real fix
        val lastFused = try {
            withTimeoutOrNull(2_500L) { fusedClient.lastLocation.await() }
        } catch (_: Exception) {
            null
        }
        if (lastFused != null) {
            return LocationFetchResult.Available(lastFused.toSnapshot())
        }

        // 4. Fallback to Android LocationManager last known fix across real providers
        val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val lmCandidates = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        ).mapNotNull { provider ->
            try {
                lm?.getLastKnownLocation(provider)
            } catch (_: Exception) {
                null
            }
        }
        val bestLm = lmCandidates.maxByOrNull { it.time }
        if (bestLm != null) {
            return LocationFetchResult.Available(bestLm.toSnapshot())
        }

        if (recentStream != null) {
            return LocationFetchResult.Available(recentStream)
        }

        return if (!gpsEnabled) {
            LocationFetchResult.Unavailable("Device GPS / Location services are turned off.")
        } else {
            LocationFetchResult.Unavailable("No GPS fix available yet (indoors or weak signal).")
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchSinglePlatformLocation(timeoutMs: Long): Location? {
        val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val provider = when {
            runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false) ->
                LocationManager.GPS_PROVIDER
            runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false) ->
                LocationManager.NETWORK_PROVIDER
            else -> return null
        }

        return withTimeoutOrNull(timeoutMs) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                suspendCancellableCoroutine { cont ->
                    val signal = CancellationSignal()
                    cont.invokeOnCancellation { signal.cancel() }
                    try {
                        lm.getCurrentLocation(provider, signal, appContext.mainExecutor) { loc ->
                            if (cont.isActive) cont.resume(loc)
                        }
                    } catch (_: Exception) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            } else {
                suspendCancellableCoroutine { cont ->
                    val listener = object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            runCatching { lm.removeUpdates(this) }
                            if (cont.isActive) cont.resume(location)
                        }
                        @Deprecated("Required on older Android APIs")
                        override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
                        override fun onProviderEnabled(p: String) {}
                        override fun onProviderDisabled(p: String) {}
                    }
                    cont.invokeOnCancellation { runCatching { lm.removeUpdates(listener) } }
                    try {
                        lm.requestLocationUpdates(provider, 1_000L, 0f, listener, Looper.getMainLooper())
                    } catch (_: Exception) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        }
    }

    private fun Location.toSnapshot(): LocationSnapshot = LocationSnapshot(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = if (hasAccuracy()) accuracy else null,
        timestampMs = if (time > 0L) time else System.currentTimeMillis(),
        provider = provider ?: "fused"
    )

    companion object {
        private const val TAG = "LocationTracker"
    }
}
