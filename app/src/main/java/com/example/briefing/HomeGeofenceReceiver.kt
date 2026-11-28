package com.example.briefing

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent

private const val TAG = "HomeGeofenceReceiver"
private const val CHANNEL_ID = "rider_bol_leaving_home"
private const val NOTIF_ID = 4209

/**
 * Receives [Geofence.GEOFENCE_TRANSITION_EXIT] when the rider leaves their saved Home zone,
 * triggers the in-app Leaving Home Briefing bus, and posts a tap-to-open notification.
 */
class HomeGeofenceReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) {
            Log.w(TAG, "Geofencing error code=${event.errorCode}")
            return
        }
        if (event.geofenceTransition == Geofence.GEOFENCE_TRANSITION_EXIT) {
            Log.d(TAG, "Rider exited Home geofence — triggering Leaving Home Briefing.")
            LeavingHomeTriggerBus.emitHomeExit()
            postLeavingHomeNotification(context)
        }
    }

    private fun postLeavingHomeNotification(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Daily Route Briefing",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when leaving Home to start today's voice route briefing"
            }
            manager.createNotificationChannel(channel)
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_TRIGGER_LEAVING_HOME, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIF_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Leaving Home — Daily Route Briefing")
            .setContentText("Tap to hear battery, weather, fuel range & estimated traffic.")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .build()

        manager.notify(NOTIF_ID, notification)
    }

    companion object {
        const val EXTRA_TRIGGER_LEAVING_HOME = "extra_trigger_leaving_home"
    }
}
