package com.vaanilink.ai.emergency

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executor

/**
 * Offline GPS/location capture manager using Android's native LocationManager.
 * Operates completely without internet access or Google Play Services, preserves
 * honest accuracy status (never marks an unknown fix as accurate), and tracks
 * live movement updates while an emergency SOS is active.
 */
class LocationCaptureManager(
    private val context: Context,
    private val mainExecutor: Executor = ContextCompat.getMainExecutor(context),
    private val timeProviderMs: () -> Long = { System.currentTimeMillis() }
) {
    private val locationManager: LocationManager? =
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private val _currentLocation = MutableStateFlow(OfflineLocationFix())
    val currentLocation: StateFlow<OfflineLocationFix> = _currentLocation.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private var activeListener: LocationListener? = null
    private var manualLandmarkOverride: String? = null

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun isLocationServiceEnabled(): Boolean {
        val manager = locationManager ?: return false
        return LocationManagerCompat.isLocationEnabled(manager)
    }

    fun updateManualLandmark(landmark: String) {
        val trimmed = landmark.trim().ifBlank { null }
        manualLandmarkOverride = trimmed
        _currentLocation.update { current ->
            current.copy(
                manualLandmark = trimmed,
                statusNote = when {
                    current.hasCoordinates -> current.statusNote
                    trimmed != null -> "Manual landmark recorded (GPS unavailable)"
                    else -> current.statusNote
                }
            )
        }
    }

    /**
     * Captures the best immediately available offline location without blocking.
     * Falls back to last-known GPS/network fix if fresh GPS is not yet locked,
     * clearly flagging [OfflineLocationFix.isLastKnownFallback] and keeping
     * [OfflineLocationFix.accuracyMeters] null when unverified.
     */
    @SuppressLint("MissingPermission")
    fun captureSnapshot(): OfflineLocationFix {
        val manager = locationManager
        if (manager == null) {
            return publishUnavailable("Location hardware unavailable on this device.")
        }
        if (!hasLocationPermission()) {
            return publishUnavailable("Location permission missing. Grant Fine Location or enter a landmark.")
        }

        val candidates = mutableListOf<Location>()
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            runCatching { manager.getLastKnownLocation(provider) }
                .getOrNull()
                ?.let { candidates += it }
        }

        val best = candidates.maxWithOrNull(
            compareBy<Location> { it.time }
                .thenBy { if (it.hasAccuracy()) -it.accuracy else -Float.MAX_VALUE }
        )

        if (best != null) {
            val ageMs = (timeProviderMs() - best.time).coerceAtLeast(0L)
            val isStaleLastKnown = ageMs > FRESH_FIX_WINDOW_MS
            val fix = fromAndroidLocation(
                location = best,
                isLastKnown = isStaleLastKnown,
                note = if (isStaleLastKnown) {
                    "Last known location (${ageMs / 1000L}s old)"
                } else {
                    "Offline GPS location locked"
                }
            )
            _currentLocation.value = fix
            return fix
        }

        val msg = if (isLocationServiceEnabled()) {
            "Waiting for offline GPS satellite lock..."
        } else {
            "GPS / Location services are turned off. Enter a landmark or enable Location."
        }
        return publishUnavailable(msg)
    }

    @SuppressLint("MissingPermission")
    fun startContinuousUpdates(onLocationUpdated: (OfflineLocationFix) -> Unit = {}) {
        val manager = locationManager
        if (manager == null || !hasLocationPermission()) {
            captureSnapshot()
            return
        }
        captureSnapshot()
        stopContinuousUpdates()

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val fix = fromAndroidLocation(
                    location = location,
                    isLastKnown = false,
                    note = "Live offline GPS tracking active"
                )
                _currentLocation.value = fix
                onLocationUpdated(fix)
            }

            @Deprecated("Deprecated in Android API 29")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) {
                if (!isLocationServiceEnabled()) {
                    publishUnavailable("Location provider disabled during active tracking.")
                }
            }
        }

        var registeredAny = false
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            val enabled = runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
            if (!enabled) continue
            runCatching {
                manager.requestLocationUpdates(
                    provider,
                    UPDATE_MIN_TIME_MS,
                    UPDATE_MIN_DISTANCE_METERS,
                    listener,
                    Looper.getMainLooper()
                )
                registeredAny = true
            }
        }

        // Request an immediate one-shot hardware fix on API 30+ if GPS is enabled.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            runCatching { manager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
        ) {
            runCatching {
                manager.getCurrentLocation(
                    LocationManager.GPS_PROVIDER,
                    null,
                    mainExecutor
                ) { loc ->
                    if (loc != null) {
                        val fix = fromAndroidLocation(
                            location = loc,
                            isLastKnown = false,
                            note = "Live offline GPS fix locked"
                        )
                        _currentLocation.value = fix
                        onLocationUpdated(fix)
                    }
                }
            }
        }

        if (registeredAny) {
            activeListener = listener
            _isListening.value = true
        }
    }

    fun stopContinuousUpdates() {
        val listener = activeListener ?: return
        activeListener = null
        _isListening.value = false
        runCatching { locationManager?.removeUpdates(listener) }
    }

    private fun fromAndroidLocation(
        location: Location,
        isLastKnown: Boolean,
        note: String
    ): OfflineLocationFix {
        val validAccuracy = if (location.hasAccuracy() && location.accuracy > 0f && !location.accuracy.isNaN()) {
            location.accuracy
        } else {
            null
        }
        return OfflineLocationFix(
            latitude = location.latitude,
            longitude = location.longitude,
            accuracyMeters = validAccuracy,
            capturedAtMs = location.time.takeIf { it > 0L } ?: timeProviderMs(),
            providerName = location.provider ?: LocationManager.GPS_PROVIDER,
            isLastKnownFallback = isLastKnown,
            manualLandmark = manualLandmarkOverride,
            statusNote = note
        )
    }

    private fun publishUnavailable(note: String): OfflineLocationFix {
        val fix = OfflineLocationFix(
            latitude = null,
            longitude = null,
            accuracyMeters = null,
            capturedAtMs = null,
            providerName = null,
            isLastKnownFallback = false,
            manualLandmark = manualLandmarkOverride,
            statusNote = note
        )
        _currentLocation.value = fix
        return fix
    }

    companion object {
        private const val FRESH_FIX_WINDOW_MS = 120_000L
        private const val UPDATE_MIN_TIME_MS = 5_000L
        private const val UPDATE_MIN_DISTANCE_METERS = 5f
    }
}
