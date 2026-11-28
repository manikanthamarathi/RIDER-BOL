package com.example.briefing

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

private const val TAG = "HomeGeofenceManager"

/**
 * Runtime event bus connecting [HomeGeofenceReceiver] to [com.example.ui.RiderBolViewModel]
 * so leaving the Home geofence automatically triggers the spoken Leaving Home Briefing.
 */
object LeavingHomeTriggerBus {
    private val _geofenceExitEvents = MutableSharedFlow<Long>(extraBufferCapacity = 4)
    val geofenceExitEvents: SharedFlow<Long> = _geofenceExitEvents.asSharedFlow()

    fun emitHomeExit(timestampMillis: Long = System.currentTimeMillis()) {
        _geofenceExitEvents.tryEmit(timestampMillis)
    }
}

/**
 * Registers or removes a 200-meter Home Exit geofence using Play Services [LocationServices].
 * Strictly requires explicit user consent and runtime foreground + background location permission.
 */
class HomeGeofenceManager(private val context: Context) {

    private val geofencingClient = LocationServices.getGeofencingClient(context)

    fun hasFineLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    fun hasBackgroundLocationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            hasFineLocationPermission()
        }
    }

    private fun buildGeofencePendingIntent(): PendingIntent {
        val intent = Intent(context, HomeGeofenceReceiver::class.java)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
    }

    @SuppressLint("MissingPermission")
    fun registerHomeExitGeofence(
        homeLat: Double,
        homeLon: Double,
        radiusMeters: Float = 200f,
        onResult: (success: Boolean, message: String) -> Unit
    ) {
        if (!hasFineLocationPermission() || !hasBackgroundLocationPermission()) {
            onResult(false, "Background location permission is required for automatic Home exit geofence.")
            return
        }
        if (homeLat == 0.0 && homeLon == 0.0) {
            onResult(false, "Please save your Home location first.")
            return
        }

        val geofence = Geofence.Builder()
            .setRequestId(HOME_GEOFENCE_ID)
            .setCircularRegion(homeLat, homeLon, radiusMeters)
            .setExpirationDuration(Geofence.NEVER_EXPIRE)
            .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_EXIT)
            .build()

        val request = GeofencingRequest.Builder()
            .setInitialTrigger(0) // Only fire when actually leaving Home
            .addGeofence(geofence)
            .build()

        geofencingClient.addGeofences(request, buildGeofencePendingIntent())
            .addOnSuccessListener {
                Log.d(TAG, "Registered Home exit geofence at ($homeLat, $homeLon) radius=${radiusMeters}m")
                onResult(true, "Home exit geofence active (200 m radius).")
            }
            .addOnFailureListener { err ->
                Log.w(TAG, "Failed to register Home geofence: ${err.message}")
                onResult(false, "Could not activate geofence on this device (${err.localizedMessage ?: "location unavailable"}). You can still tap Start Day or say \"I'm leaving\".")
            }
    }

    fun removeHomeGeofence(onComplete: () -> Unit = {}) {
        geofencingClient.removeGeofences(listOf(HOME_GEOFENCE_ID))
            .addOnCompleteListener { onComplete() }
    }

    companion object {
        const val HOME_GEOFENCE_ID = "rider_bol_home_exit_geofence"
        private const val REQUEST_CODE = 4208
    }
}
