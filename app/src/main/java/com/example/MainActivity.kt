package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.example.briefing.BriefingTriggerSource
import com.example.briefing.HomeGeofenceReceiver
import com.example.core.configureAppCheck
import com.example.ui.RiderBolApp
import com.example.ui.RiderBolViewModel

class MainActivity : ComponentActivity() {

    private val riderViewModel: RiderBolViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or Firebase calls.
        configureAppCheck(this, intent)

        // STEP 2: Enable edge-to-edge rendering and mount Rider Bol UI.
        enableEdgeToEdge()
        setContent {
            RiderBolApp(viewModel = riderViewModel)
        }

        handleGeofenceTrigger(intent)
    }

    override fun onResume() {
        super.onResume()
        if (riderViewModel.profile.value.isAuthenticated) {
            riderViewModel.ensureAutoHandsFreeMicStarted()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleGeofenceTrigger(intent)
    }

    private fun handleGeofenceTrigger(launchIntent: Intent?) {
        if (launchIntent?.getBooleanExtra(HomeGeofenceReceiver.EXTRA_TRIGGER_LEAVING_HOME, false) == true) {
            launchIntent.removeExtra(HomeGeofenceReceiver.EXTRA_TRIGGER_LEAVING_HOME)
            riderViewModel.startLeavingHomeBriefing(BriefingTriggerSource.HOME_GEOFENCE_EXIT)
        }
    }

    /**
     * Bike-safe hands-free hardware trigger:
     * Pressing a Bluetooth/wired headset button or volume key starts/stops voice listening
     * when microphone permission is granted and the rider is signed in.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val isTriggerKey = keyCode == KeyEvent.KEYCODE_HEADSETHOOK ||
            keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
            (riderViewModel.isVoiceForegroundActive.value &&
                (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN))

        if (isTriggerKey && riderViewModel.profile.value.isAuthenticated) {
            val hasMic = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasMic) {
                riderViewModel.toggleVoiceListening()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}
