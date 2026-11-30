package com.example.voice

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.connector.RiderAppAction
import com.example.core.RiderLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

private const val FGS_TAG = "VoiceForegroundService"

enum class ContinuousVoiceMode {
    STOPPED,
    WAKE_STANDBY,
    AWAKE_LISTENING,
    AWAITING_ACCEPT_DECLINE,
    PAUSED_FOR_SPEECH,
    PAUSED_BY_USER,
    UNAVAILABLE
}

sealed interface ContinuousVoiceEvent {
    /** Rider called the assistant's wake name (e.g. "Rider Bol") without a trailing command. */
    data class WakeWordDetected(val assistantName: String) : ContinuousVoiceEvent

    /** Rider spoke a command after wake word, while awake, or Accept/Decline directly on an incoming order. */
    data class SpokenCommandReady(
        val commandText: String,
        val rawTranscript: String,
        val triggeredByWakeWord: Boolean
    ) : ContinuousVoiceEvent

    /** Rider tapped Accept or Decline right from the persistent notification action bar. */
    data class NotificationOrderAction(val action: RiderAppAction) : ContinuousVoiceEvent
}

/**
 * Play-policy compliant microphone Foreground Service (`FOREGROUND_SERVICE_TYPE_MICROPHONE`)
 * engineered for **zero-touch, first-try "Rider Bol" wake-word & hands-free Speech-to-Text**:
 *
 * 1. **Zero-Clip Direct Continuous Speech-to-Text**: Keeps Android's `SpeechRecognizer` directly
 *    armed on the microphone instead of gating behind a slow `AudioRecord -> release -> SpeechRecognizer`
 *    handoff that clips the first 700ms of "Rider Bol". Saying "Rider Bol" once wakes on the first try!
 * 2. **Instant Partial-Result Wake Commit**: Detects "Rider Bol" in real-time `onPartialResults` across
 *    all N-best hypotheses and commits the wake greeting within 650ms if the rider pauses, OR lets a
 *    full inline command ("Rider Bol go online") finish smoothly in a single pass.
 * 3. **Automatic On-Device Speech Fallback (Android 13+)**: If network STT returns `ERROR_NETWORK` /
 *    `ERROR_NETWORK_TIMEOUT` (e.g., basement parking or poor signal), seamlessly switches to Android's
 *    on-device `SpeechRecognizer` so wake-word & core commands keep working offline.
 * 4. **Self-Healing Recognizer Watchdog + Partial WakeLock**: Automatically recovers if an OEM speech
 *    binder silently stalls without firing `onResults`/`onError`, and holds a safe partial WakeLock
 *    while active so background listening over Blinkit/Zomato never drops.
 */
class VoiceForegroundService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var speechRecognizer: SpeechRecognizer? = null
    private var usingOnDeviceRecognizer = false
    private var isSpeechRecognizerBusy = false
    private var isManualPaused = false
    private var consecutiveErrorCount = 0
    private var awakeWindowUntilMs: Long = 0L

    private var partialWakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var currentLanguage: RiderLanguage = RiderLanguage.KANNADA

    @Volatile
    private var currentAssistantName: String = WakeWordMatcher.DEFAULT_WAKE_NAME

    @Volatile
    private var currentOrderSummary: String = ""

    private var lastRmsEmitMs: Long = 0L

    // Per-pass wake tracking to guarantee instant partial wake without double-firing
    private var partialWakeMatchedName: String? = null
    private var partialWakeEmittedInCurrentPass = false
    private var lastWakeEventEmittedAtMs: Long = 0L
    private var lastPartialTextInCurrentPass: String = ""

    private val resumeLoopRunnable = Runnable {
        if (_isRunning.value && !isManualPaused && !_ttsSpeakingGate.value && !_manualMicGate.value) {
            startSpeechRecognitionPass()
        }
    }

    private val awakeTimeoutRunnable = Runnable {
        if (_isRunning.value && !isManualPaused) {
            updateModeAndNotification()
            if (!isSpeechRecognizerBusy && !_ttsSpeakingGate.value && !_manualMicGate.value) {
                startSpeechRecognitionPass()
            }
        }
    }

    /**
     * Safety watchdog: if Android's SpeechRecognizer binder hangs without invoking onResults or onError
     * (a known OEM quirk during long background runs), cleanly recreate and re-arm the microphone.
     */
    private val recognizerWatchdogRunnable = Runnable {
        if (_isRunning.value && isSpeechRecognizerBusy && !isManualPaused && !_ttsSpeakingGate.value && !_manualMicGate.value) {
            Log.w(FGS_TAG, "SpeechRecognizer watchdog fired after ${RECOGNIZER_WATCHDOG_MS}ms — recreating recognizer")
            val pendingPartial = lastPartialTextInCurrentPass
            val pendingWake = partialWakeMatchedName
            val alreadyEmitted = partialWakeEmittedInCurrentPass
            destroySpeechRecognizer()
            if (pendingWake != null && !alreadyEmitted && System.currentTimeMillis() - lastWakeEventEmittedAtMs > 2_000L) {
                emitWakeOnlyNow(pendingWake)
            } else if (pendingPartial.isNotBlank() && System.currentTimeMillis() < awakeWindowUntilMs) {
                val assistantSnapshot = currentAssistantName
                serviceScope.launch(Dispatchers.Default) {
                    processContinuousTranscript(pendingPartial, listOf(pendingPartial), assistantSnapshot, wakeAlreadyEmitted = alreadyEmitted)
                }
            }
            scheduleResume(220L)
        }
    }

    /**
     * Fast wake commit: when the rider says "Rider Bol" in onPartialResults and pauses for 650ms,
     * wake up immediately instead of waiting 2+ seconds for Android end-of-speech silence timeout.
     */
    private val partialWakeCommitRunnable = Runnable {
        val matchedName = partialWakeMatchedName ?: return@Runnable
        if (!partialWakeEmittedInCurrentPass &&
            _isRunning.value &&
            !isManualPaused &&
            !_ttsSpeakingGate.value &&
            !_manualMicGate.value
        ) {
            // Confirm partial transcript still hasn't grown into a trailing command
            val latestCheck = WakeWordMatcher.match(lastPartialTextInCurrentPass, currentAssistantName)
            if (latestCheck is WakeWordMatchResult.WakeOnly) {
                partialWakeEmittedInCurrentPass = true
                stopSpeechRecognizerOnly()
                emitWakeOnlyNow(matchedName)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                shutdownServiceCleanly()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                isManualPaused = !isManualPaused
                if (isManualPaused) {
                    stopAllCaptureInternal()
                    releaseWakeLockSafe()
                    _continuousMode.value = ContinuousVoiceMode.PAUSED_BY_USER
                } else {
                    acquireWakeLockSafe()
                    consecutiveErrorCount = 0
                    scheduleResume(160L)
                }
                refreshPersistentNotification()
                return START_STICKY
            }
            ACTION_NOTIFICATION_ACCEPT -> {
                _events.tryEmit(ContinuousVoiceEvent.NotificationOrderAction(RiderAppAction.ACCEPT))
                return START_STICKY
            }
            ACTION_NOTIFICATION_DECLINE -> {
                _events.tryEmit(ContinuousVoiceEvent.NotificationOrderAction(RiderAppAction.DECLINE))
                return START_STICKY
            }
            ACTION_ARM_FOLLOW_UP -> {
                openAwakeWindowNow()
                updateModeAndNotification()
                if (!isManualPaused && !_ttsSpeakingGate.value && !_manualMicGate.value) {
                    if (!isSpeechRecognizerBusy) {
                        scheduleResume(110L)
                    }
                }
                return START_STICKY
            }
            ACTION_UPDATE_CONFIG -> {
                applyIntentExtras(intent)
                updateModeAndNotification()
                if (!isManualPaused && !_ttsSpeakingGate.value && !_manualMicGate.value && !isSpeechRecognizerBusy) {
                    scheduleResume(160L)
                }
                return START_STICKY
            }
            ACTION_SYNC_AUDIO_GATES -> {
                if (_ttsSpeakingGate.value || _manualMicGate.value) {
                    mainHandler.removeCallbacks(resumeLoopRunnable)
                    stopAllCaptureInternal()
                    _continuousMode.value = ContinuousVoiceMode.PAUSED_FOR_SPEECH
                } else if (!isManualPaused) {
                    // Instant 130ms handoff when awaiting confirmation or AI follow-up; fast 220ms on standby
                    val immediateFollowUp = _awaitingOrderConfirmation.value || System.currentTimeMillis() < awakeWindowUntilMs
                    scheduleResume(if (immediateFollowUp) 130L else 220L)
                }
                refreshPersistentNotification()
                return START_STICKY
            }
        }

        // Verify RECORD_AUDIO permission before starting microphone FGS (Android 14+ requirement).
        val hasMicPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPermission) {
            Log.w(FGS_TAG, "Cannot start microphone FGS without RECORD_AUDIO permission")
            _continuousMode.value = ContinuousVoiceMode.UNAVAILABLE
            stopSelf()
            return START_NOT_STICKY
        }

        val alreadyRunning = _isRunning.value
        applyIntentExtras(intent)
        ensureNotificationChannel()
        acquireWakeLockSafe()

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }

        _isRunning.value = true
        isManualPaused = false
        updateModeStateOnly()

        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), fgsType)

        if (!alreadyRunning || !isSpeechRecognizerBusy) {
            consecutiveErrorCount = 0
            scheduleResume(150L)
        }
        return START_STICKY
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireWakeLockSafe() {
        runCatching {
            if (partialWakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                partialWakeLock = pm?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "RiderBol::HandsFreeWakeWordLock"
                )?.apply {
                    setReferenceCounted(false)
                }
            }
            if (partialWakeLock?.isHeld == false) {
                partialWakeLock?.acquire()
            }
        }.onFailure {
            Log.w(FGS_TAG, "Partial wake lock unavailable: ${it.message}")
        }
    }

    private fun releaseWakeLockSafe() {
        runCatching {
            if (partialWakeLock?.isHeld == true) {
                partialWakeLock?.release()
            }
        }
    }

    private fun openAwakeWindowNow() {
        awakeWindowUntilMs = System.currentTimeMillis() + AWAKE_WINDOW_MS
        mainHandler.removeCallbacks(awakeTimeoutRunnable)
        mainHandler.postDelayed(awakeTimeoutRunnable, AWAKE_WINDOW_MS + 100L)
    }

    private fun emitWakeOnlyNow(matchedName: String) {
        lastWakeEventEmittedAtMs = System.currentTimeMillis()
        openAwakeWindowNow()
        updateModeAndNotification()
        _events.tryEmit(ContinuousVoiceEvent.WakeWordDetected(matchedName))
    }

    private fun applyIntentExtras(intent: Intent?) {
        intent?.getStringExtra(EXTRA_LANGUAGE_CODE)?.let { code ->
            currentLanguage = RiderLanguage.fromCode(code)
        }
        intent?.getStringExtra(EXTRA_ASSISTANT_NAME)?.takeIf { it.isNotBlank() }?.let { name ->
            currentAssistantName = name.trim()
        }
        if (intent?.hasExtra(EXTRA_ORDER_SUMMARY) == true) {
            currentOrderSummary = intent.getStringExtra(EXTRA_ORDER_SUMMARY).orEmpty()
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_AWAKE_WINDOW, false) == true) {
            openAwakeWindowNow()
        }
    }

    private fun ensureSpeechRecognizer(preferOnDevice: Boolean = usingOnDeviceRecognizer): SpeechRecognizer? {
        if (speechRecognizer != null && usingOnDeviceRecognizer == preferOnDevice) {
            return speechRecognizer
        }
        destroySpeechRecognizer()

        if (preferOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(applicationContext)
        ) {
            val onDevice = runCatching {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(applicationContext).apply {
                    setRecognitionListener(createRecognitionListener())
                }
            }.getOrNull()
            if (onDevice != null) {
                usingOnDeviceRecognizer = true
                speechRecognizer = onDevice
                return onDevice
            }
        }

        if (SpeechRecognizer.isRecognitionAvailable(applicationContext)) {
            usingOnDeviceRecognizer = false
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(applicationContext).apply {
                setRecognitionListener(createRecognitionListener())
            }
            return speechRecognizer
        }

        // Last resort: on-device recognizer on Android 13+ even if network recognition reports unavailable
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(applicationContext)
        ) {
            val onDevice = runCatching {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(applicationContext).apply {
                    setRecognitionListener(createRecognitionListener())
                }
            }.getOrNull()
            if (onDevice != null) {
                usingOnDeviceRecognizer = true
                speechRecognizer = onDevice
                return onDevice
            }
        }
        return null
    }

    private fun startSpeechRecognitionPass() {
        mainHandler.removeCallbacks(resumeLoopRunnable)
        mainHandler.removeCallbacks(partialWakeCommitRunnable)
        if (!_isRunning.value || isManualPaused || _ttsSpeakingGate.value || _manualMicGate.value) {
            updateModeAndNotification()
            return
        }
        if (isSpeechRecognizerBusy) return

        val recognizer = ensureSpeechRecognizer(preferOnDevice = usingOnDeviceRecognizer)
        if (recognizer == null) {
            _continuousMode.value = ContinuousVoiceMode.UNAVAILABLE
            _continuousPartial.value = "Speech recognition unavailable on this device"
            refreshPersistentNotification()
            return
        }

        partialWakeMatchedName = null
        partialWakeEmittedInCurrentPass = false
        lastPartialTextInCurrentPass = ""

        val isAwakeOrConfirm = _awaitingOrderConfirmation.value || System.currentTimeMillis() < awakeWindowUntilMs
        val completeSilenceMs = if (isAwakeOrConfirm) 2200L else 1400L
        val possiblyCompleteSilenceMs = if (isAwakeOrConfirm) 1400L else 950L
        val minSpeechLengthMs = if (isAwakeOrConfirm) 2200L else 1500L

        try {
            val recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, currentLanguage.bcp47)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, currentLanguage.bcp47)
                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 6)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, completeSilenceMs)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, possiblyCompleteSilenceMs)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, minSpeechLengthMs)
            }
            isSpeechRecognizerBusy = true
            updateModeAndNotification()
            armRecognizerWatchdog()
            recognizer.startListening(recognizerIntent)
        } catch (e: Exception) {
            Log.e(FGS_TAG, "Speech recognition pass failed", e)
            isSpeechRecognizerBusy = false
            cancelRecognizerWatchdog()
            destroySpeechRecognizer()
            scheduleResume(650L)
        }
    }

    private fun armRecognizerWatchdog() {
        mainHandler.removeCallbacks(recognizerWatchdogRunnable)
        mainHandler.postDelayed(recognizerWatchdogRunnable, RECOGNIZER_WATCHDOG_MS)
    }

    private fun cancelRecognizerWatchdog() {
        mainHandler.removeCallbacks(recognizerWatchdogRunnable)
    }

    private fun createRecognitionListener(): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            isSpeechRecognizerBusy = true
            consecutiveErrorCount = 0
            armRecognizerWatchdog()
            updateModeAndNotification()
        }

        override fun onBeginningOfSpeech() {
            isSpeechRecognizerBusy = true
            armRecognizerWatchdog()
        }

        override fun onRmsChanged(rmsdB: Float) {
            val clamped = rmsdB.coerceIn(0f, 12f)
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastRmsEmitMs >= 85L && abs(clamped - _continuousRmsDb.value) >= 0.6f) {
                lastRmsEmitMs = nowMs
                _continuousRmsDb.value = clamped
            }
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            _continuousRmsDb.value = 0f
        }

        override fun onError(error: Int) {
            isSpeechRecognizerBusy = false
            cancelRecognizerWatchdog()
            mainHandler.removeCallbacks(partialWakeCommitRunnable)
            _continuousRmsDb.value = 0f

            // If we already spotted "Rider Bol" in onPartialResults right before traffic noise caused
            // ERROR_NO_MATCH or ERROR_SPEECH_TIMEOUT, STILL wake the assistant immediately!
            val rescuedWake = partialWakeMatchedName
            val rescuedPartial = lastPartialTextInCurrentPass
            val wakeAlreadySent = partialWakeEmittedInCurrentPass
            partialWakeMatchedName = null
            partialWakeEmittedInCurrentPass = false
            lastPartialTextInCurrentPass = ""

            if (!_isRunning.value || isManualPaused || _ttsSpeakingGate.value || _manualMicGate.value) {
                updateModeAndNotification()
                return
            }

            if (rescuedWake != null && !wakeAlreadySent &&
                (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
            ) {
                val res = WakeWordMatcher.match(rescuedPartial, currentAssistantName)
                if (res is WakeWordMatchResult.WakeWithCommand) {
                    awakeWindowUntilMs = 0L
                    _events.tryEmit(
                        ContinuousVoiceEvent.SpokenCommandReady(
                            commandText = res.strippedCommand,
                            rawTranscript = rescuedPartial,
                            triggeredByWakeWord = true
                        )
                    )
                } else {
                    emitWakeOnlyNow(rescuedWake)
                }
                scheduleResume(220L)
                return
            }

            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    shutdownServiceCleanly()
                    return
                }
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                SpeechRecognizer.ERROR_SERVER -> {
                    // Seamlessly fail over to Android 13+ on-device speech recognizer when offline
                    if (!usingOnDeviceRecognizer && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        SpeechRecognizer.isOnDeviceRecognitionAvailable(applicationContext)
                    ) {
                        Log.w(FGS_TAG, "Network STT error=$error — switching to on-device SpeechRecognizer")
                        usingOnDeviceRecognizer = true
                        destroySpeechRecognizer()
                        scheduleResume(240L)
                    } else {
                        consecutiveErrorCount = (consecutiveErrorCount + 1).coerceAtMost(4)
                        destroySpeechRecognizer()
                        scheduleResume(600L * consecutiveErrorCount)
                    }
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                SpeechRecognizer.ERROR_CLIENT,
                SpeechRecognizer.ERROR_AUDIO -> {
                    destroySpeechRecognizer()
                    scheduleResume(550L)
                }
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    // Crisp, seamless restart in standby so saying "Rider Bol" anytime never hits a 5-second dead zone!
                    consecutiveErrorCount = 0
                    scheduleResume(180L)
                }
                else -> {
                    consecutiveErrorCount = (consecutiveErrorCount + 1).coerceAtMost(4)
                    destroySpeechRecognizer()
                    scheduleResume(500L * consecutiveErrorCount)
                }
            }
        }

        override fun onResults(results: Bundle?) {
            isSpeechRecognizerBusy = false
            cancelRecognizerWatchdog()
            mainHandler.removeCallbacks(partialWakeCommitRunnable)
            consecutiveErrorCount = 0
            _continuousRmsDb.value = 0f

            val wakeAlreadySent = partialWakeEmittedInCurrentPass
            partialWakeMatchedName = null
            partialWakeEmittedInCurrentPass = false
            lastPartialTextInCurrentPass = ""

            val candidates = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val best = WakeWordMatcher.pickBestCandidate(candidates, currentAssistantName)
            if (best.isNotBlank()) {
                _continuousPartial.value = best
                val assistantSnapshot = currentAssistantName
                serviceScope.launch(Dispatchers.Default) {
                    processContinuousTranscript(best, candidates, assistantSnapshot, wakeAlreadySent)
                }
            }
            if (_isRunning.value && !isManualPaused && !_ttsSpeakingGate.value && !_manualMicGate.value) {
                scheduleResume(190L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val candidates = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty()
                .map { it.trim() }
                .filter { it.isNotBlank() }
            if (candidates.isEmpty()) return

            val bestPartial = WakeWordMatcher.pickBestCandidate(candidates, currentAssistantName)
            if (bestPartial.isNotBlank()) {
                lastPartialTextInCurrentPass = bestPartial
                _continuousPartial.value = bestPartial
                armRecognizerWatchdog()
            }

            // Real-time partial wake-word detection across all N-best hypotheses!
            val now = System.currentTimeMillis()
            if (_wakeWordEnabled.value &&
                !_awaitingOrderConfirmation.value &&
                now >= awakeWindowUntilMs &&
                !partialWakeEmittedInCurrentPass
            ) {
                val (_, match) = WakeWordMatcher.matchBestCandidate(candidates, currentAssistantName)
                when (match) {
                    is WakeWordMatchResult.WakeOnly -> {
                        partialWakeMatchedName = match.matchedName
                        // If rider pauses for 650ms after "Rider Bol", wake up IMMEDIATELY!
                        mainHandler.removeCallbacks(partialWakeCommitRunnable)
                        mainHandler.postDelayed(partialWakeCommitRunnable, PARTIAL_WAKE_COMMIT_MS)
                    }
                    is WakeWordMatchResult.WakeWithCommand -> {
                        // Rider is continuing with an inline command ("Rider Bol go online") —
                        // cancel fast-wake commit so onResults executes the full command cleanly!
                        partialWakeMatchedName = match.matchedName
                        mainHandler.removeCallbacks(partialWakeCommitRunnable)
                    }
                    WakeWordMatchResult.NoWakeMatch -> Unit
                }
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun processContinuousTranscript(
        bestTranscript: String,
        allCandidates: List<String>,
        assistantName: String,
        wakeAlreadyEmitted: Boolean
    ) {
        val now = System.currentTimeMillis()
        val isAwaitingOrderConfirm = _awaitingOrderConfirmation.value
        val isWithinAwakeWindow = now < awakeWindowUntilMs

        // Always allow SOS immediately without wake word
        if (bestTranscript.contains("sos", ignoreCase = true) ||
            bestTranscript.contains("emergency", ignoreCase = true)
        ) {
            _events.tryEmit(
                ContinuousVoiceEvent.SpokenCommandReady(
                    commandText = bestTranscript,
                    rawTranscript = bestTranscript,
                    triggeredByWakeWord = false
                )
            )
            return
        }

        // Priority 1: Direct Accept / Decline flow when an order is waiting for confirmation
        if (isAwaitingOrderConfirm) {
            val cleaned = stripOptionalWakePrefix(bestTranscript, assistantName)
            _events.tryEmit(
                ContinuousVoiceEvent.SpokenCommandReady(
                    commandText = cleaned.ifBlank { bestTranscript },
                    rawTranscript = bestTranscript,
                    triggeredByWakeWord = false
                )
            )
            return
        }

        // Priority 2: Already awake after wake word or post-AI follow-up window
        if (isWithinAwakeWindow) {
            val cleaned = stripOptionalWakePrefix(bestTranscript, assistantName)
            if (cleaned.isNotBlank()) {
                awakeWindowUntilMs = 0L
                _events.tryEmit(
                    ContinuousVoiceEvent.SpokenCommandReady(
                        commandText = cleaned,
                        rawTranscript = bestTranscript,
                        triggeredByWakeWord = true
                    )
                )
                mainHandler.post { updateModeAndNotification() }
                return
            } else {
                // Rider repeated "Rider Bol" while already awake -> refresh awake window & don't swallow it!
                if (!wakeAlreadyEmitted && (now - lastWakeEventEmittedAtMs) > 2_000L) {
                    mainHandler.post { emitWakeOnlyNow(assistantName) }
                }
                return
            }
        }

        // Priority 3: Wake-word standby — scan all top N-best candidates
        if (!_wakeWordEnabled.value) return
        val (matchedCandidate, bestMatch) = WakeWordMatcher.matchBestCandidate(
            candidates = allCandidates.ifEmpty { listOf(bestTranscript) },
            assistantName = assistantName
        )
        when (bestMatch) {
            is WakeWordMatchResult.WakeWithCommand -> {
                awakeWindowUntilMs = 0L
                _events.tryEmit(
                    ContinuousVoiceEvent.SpokenCommandReady(
                        commandText = bestMatch.strippedCommand,
                        rawTranscript = matchedCandidate,
                        triggeredByWakeWord = true
                    )
                )
                mainHandler.post { updateModeAndNotification() }
            }
            is WakeWordMatchResult.WakeOnly -> {
                if (!wakeAlreadyEmitted && (now - lastWakeEventEmittedAtMs) > 2_000L) {
                    mainHandler.post { emitWakeOnlyNow(bestMatch.matchedName) }
                }
            }
            WakeWordMatchResult.NoWakeMatch -> Unit
        }
    }

    private fun stripOptionalWakePrefix(text: String, assistantName: String): String {
        return when (val match = WakeWordMatcher.match(text, assistantName)) {
            is WakeWordMatchResult.WakeWithCommand -> match.strippedCommand
            is WakeWordMatchResult.WakeOnly -> ""
            WakeWordMatchResult.NoWakeMatch -> text
        }
    }

    private fun scheduleResume(delayMs: Long) {
        mainHandler.removeCallbacks(resumeLoopRunnable)
        mainHandler.postDelayed(resumeLoopRunnable, delayMs)
    }

    private fun stopSpeechRecognizerOnly() {
        isSpeechRecognizerBusy = false
        cancelRecognizerWatchdog()
        mainHandler.removeCallbacks(partialWakeCommitRunnable)
        _continuousRmsDb.value = 0f
        runCatching { speechRecognizer?.cancel() }
    }

    private fun destroySpeechRecognizer() {
        isSpeechRecognizerBusy = false
        cancelRecognizerWatchdog()
        mainHandler.removeCallbacks(partialWakeCommitRunnable)
        _continuousRmsDb.value = 0f
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    private fun stopAllCaptureInternal() {
        stopSpeechRecognizerOnly()
    }

    private fun shutdownServiceCleanly() {
        mainHandler.removeCallbacksAndMessages(null)
        destroySpeechRecognizer()
        releaseWakeLockSafe()
        _isRunning.value = false
        _continuousMode.value = ContinuousVoiceMode.STOPPED
        _continuousPartial.value = ""
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        destroySpeechRecognizer()
        releaseWakeLockSafe()
        serviceScope.cancel()
        _isRunning.value = false
        _continuousMode.value = ContinuousVoiceMode.STOPPED
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun updateModeStateOnly() {
        val now = System.currentTimeMillis()
        _continuousMode.value = when {
            !_isRunning.value -> ContinuousVoiceMode.STOPPED
            isManualPaused -> ContinuousVoiceMode.PAUSED_BY_USER
            _ttsSpeakingGate.value || _manualMicGate.value -> ContinuousVoiceMode.PAUSED_FOR_SPEECH
            _awaitingOrderConfirmation.value -> ContinuousVoiceMode.AWAITING_ACCEPT_DECLINE
            now < awakeWindowUntilMs -> ContinuousVoiceMode.AWAKE_LISTENING
            else -> ContinuousVoiceMode.WAKE_STANDBY
        }
    }

    private fun updateModeAndNotification() {
        updateModeStateOnly()
        refreshPersistentNotification()
    }

    private fun refreshPersistentNotification() {
        if (!_isRunning.value) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Rider Bol Hands-Free Voice",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent notification for always-on hands-free 'Rider Bol' wake-word & voice control."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, VoiceForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val pauseIntent = Intent(this, VoiceForegroundService::class.java).apply {
            action = ACTION_TOGGLE_PAUSE
        }
        val pausePending = PendingIntent.getService(
            this,
            2,
            pauseIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val acceptIntent = Intent(this, VoiceForegroundService::class.java).apply {
            action = ACTION_NOTIFICATION_ACCEPT
        }
        val acceptPending = PendingIntent.getService(
            this,
            3,
            acceptIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val declineIntent = Intent(this, VoiceForegroundService::class.java).apply {
            action = ACTION_NOTIFICATION_DECLINE
        }
        val declinePending = PendingIntent.getService(
            this,
            4,
            declineIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val mode = _continuousMode.value
        val title = when (mode) {
            ContinuousVoiceMode.AWAITING_ACCEPT_DECLINE ->
                "Order Ready • Say \"Accept\" or \"Decline\""
            ContinuousVoiceMode.AWAKE_LISTENING ->
                "$currentAssistantName Listening • Speak Now"
            ContinuousVoiceMode.PAUSED_FOR_SPEECH ->
                "$currentAssistantName Speaking (${currentLanguage.nativeName})"
            ContinuousVoiceMode.PAUSED_BY_USER ->
                "$currentAssistantName Mic Paused"
            ContinuousVoiceMode.UNAVAILABLE ->
                "Rider Bol Hands-Free (Buttons Ready)"
            else ->
                "$currentAssistantName Always-On • Say \"$currentAssistantName\""
        }

        val body = when (mode) {
            ContinuousVoiceMode.AWAITING_ACCEPT_DECLINE ->
                currentOrderSummary.ifBlank { "Hands-free active — say Accept, Yes, Decline, or No." }
            ContinuousVoiceMode.AWAKE_LISTENING ->
                "Mic active — speak your command, Accept, Go Online, or ask AI."
            ContinuousVoiceMode.PAUSED_BY_USER ->
                "Tap Resume Mic to re-enable hands-free wake word listening."
            else ->
                "Always-on mic in ${currentLanguage.nativeName} · Say \"$currentAssistantName\" anytime."
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openPending)

        if (_awaitingOrderConfirmation.value) {
            builder.addAction(android.R.drawable.ic_input_add, "Accept", acceptPending)
            builder.addAction(android.R.drawable.ic_delete, "Decline", declinePending)
        } else {
            builder.addAction(
                if (isManualPaused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                if (isManualPaused) "Resume Mic" else "Pause Mic",
                pausePending
            )
        }
        builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPending)

        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "rider_bol_hands_free_voice"
        private const val NOTIFICATION_ID = 4201
        private const val AWAKE_WINDOW_MS = 18_000L
        private const val PARTIAL_WAKE_COMMIT_MS = 650L
        private const val RECOGNIZER_WATCHDOG_MS = 14_000L

        private const val ACTION_STOP = "com.example.voice.ACTION_STOP_VOICE_FGS"
        private const val ACTION_TOGGLE_PAUSE = "com.example.voice.ACTION_TOGGLE_PAUSE_VOICE_FGS"
        private const val ACTION_UPDATE_CONFIG = "com.example.voice.ACTION_UPDATE_CONFIG_VOICE_FGS"
        private const val ACTION_SYNC_AUDIO_GATES = "com.example.voice.ACTION_SYNC_AUDIO_GATES"
        private const val ACTION_ARM_FOLLOW_UP = "com.example.voice.ACTION_ARM_FOLLOW_UP_VOICE_FGS"
        private const val ACTION_NOTIFICATION_ACCEPT = "com.example.voice.ACTION_NOTIFICATION_ACCEPT"
        private const val ACTION_NOTIFICATION_DECLINE = "com.example.voice.ACTION_NOTIFICATION_DECLINE"

        private const val EXTRA_LANGUAGE_CODE = "extra_language_code"
        private const val EXTRA_ASSISTANT_NAME = "extra_assistant_name"
        private const val EXTRA_ORDER_SUMMARY = "extra_order_summary"
        private const val EXTRA_OPEN_AWAKE_WINDOW = "extra_open_awake_window"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _continuousMode = MutableStateFlow(ContinuousVoiceMode.STOPPED)
        val continuousMode: StateFlow<ContinuousVoiceMode> = _continuousMode.asStateFlow()

        private val _continuousRmsDb = MutableStateFlow(0f)
        val continuousRmsDb: StateFlow<Float> = _continuousRmsDb.asStateFlow()

        private val _continuousPartial = MutableStateFlow("")
        val continuousPartial: StateFlow<String> = _continuousPartial.asStateFlow()

        private val _awaitingOrderConfirmation = MutableStateFlow(false)
        private val _wakeWordEnabled = MutableStateFlow(true)
        private val _voiceMatchEnabled = MutableStateFlow(true)
        private val _roadNoiseSuppressionLevel = MutableStateFlow(2)
        private val _calibratedFloorRms = MutableStateFlow(460.0)
        private val _calibratedZcrMin = MutableStateFlow(0.03)
        private val _calibratedZcrMax = MutableStateFlow(0.35)
        private val _ttsSpeakingGate = MutableStateFlow(false)
        private val _manualMicGate = MutableStateFlow(false)

        fun updateVoiceMatchCalibration(
            voiceMatchEnabled: Boolean,
            roadNoiseSuppressionLevel: Int,
            floorRms: Double,
            zcrMin: Double,
            zcrMax: Double
        ) {
            _voiceMatchEnabled.value = voiceMatchEnabled
            _roadNoiseSuppressionLevel.value = roadNoiseSuppressionLevel.coerceIn(1, 3)
            _calibratedFloorRms.value = floorRms
            _calibratedZcrMin.value = zcrMin
            _calibratedZcrMax.value = zcrMax
        }

        private val _events = MutableSharedFlow<ContinuousVoiceEvent>(extraBufferCapacity = 16)
        val events: SharedFlow<ContinuousVoiceEvent> = _events.asSharedFlow()

        fun start(
            context: Context,
            language: RiderLanguage,
            assistantName: String,
            wakeWordEnabled: Boolean = true,
            awaitingConfirmation: Boolean = false,
            orderSummary: String = ""
        ) {
            _wakeWordEnabled.value = wakeWordEnabled
            _awaitingOrderConfirmation.value = awaitingConfirmation
            if (_isRunning.value) {
                updateRuntimeState(
                    context = context,
                    language = language,
                    assistantName = assistantName,
                    wakeWordEnabled = wakeWordEnabled,
                    awaitingConfirmation = awaitingConfirmation,
                    orderSummary = orderSummary
                )
                return
            }
            val intent = Intent(context, VoiceForegroundService::class.java).apply {
                putExtra(EXTRA_LANGUAGE_CODE, language.code)
                putExtra(EXTRA_ASSISTANT_NAME, assistantName.ifBlank { WakeWordMatcher.DEFAULT_WAKE_NAME })
                putExtra(EXTRA_ORDER_SUMMARY, orderSummary)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun updateRuntimeState(
            context: Context,
            language: RiderLanguage,
            assistantName: String,
            wakeWordEnabled: Boolean,
            awaitingConfirmation: Boolean,
            orderSummary: String = "",
            openAwakeWindow: Boolean = false
        ) {
            _wakeWordEnabled.value = wakeWordEnabled
            _awaitingOrderConfirmation.value = awaitingConfirmation
            if (!_isRunning.value) return
            val intent = Intent(context, VoiceForegroundService::class.java).apply {
                action = ACTION_UPDATE_CONFIG
                putExtra(EXTRA_LANGUAGE_CODE, language.code)
                putExtra(EXTRA_ASSISTANT_NAME, assistantName.ifBlank { WakeWordMatcher.DEFAULT_WAKE_NAME })
                putExtra(EXTRA_ORDER_SUMMARY, orderSummary)
                putExtra(EXTRA_OPEN_AWAKE_WINDOW, openAwakeWindow)
            }
            runCatching { context.startService(intent) }
        }

        /**
         * Opens a fresh awake listening window immediately after the AI finishes speaking
         * so the rider can reply hands-free without repeating the wake word or tapping the screen.
         */
        fun armImmediateFollowUp(context: Context) {
            if (!_isRunning.value) return
            val intent = Intent(context, VoiceForegroundService::class.java).apply {
                action = ACTION_ARM_FOLLOW_UP
            }
            runCatching { context.startService(intent) }
        }

        private val externalMicYieldRequested = AtomicBoolean(false)

        fun setTtsSpeakingGate(context: Context, speaking: Boolean) {
            if (speaking) {
                externalMicYieldRequested.set(true)
            } else if (!_manualMicGate.value) {
                externalMicYieldRequested.set(false)
            }
            if (_ttsSpeakingGate.value == speaking) return
            _ttsSpeakingGate.value = speaking
            if (!_isRunning.value) return
            val intent = Intent(context, VoiceForegroundService::class.java).apply {
                action = ACTION_SYNC_AUDIO_GATES
            }
            runCatching { context.startService(intent) }
        }

        fun setManualMicGate(context: Context, manualListening: Boolean) {
            if (manualListening) {
                externalMicYieldRequested.set(true)
            } else if (!_ttsSpeakingGate.value) {
                externalMicYieldRequested.set(false)
            }
            if (_manualMicGate.value == manualListening) return
            _manualMicGate.value = manualListening
            if (!_isRunning.value) return
            val intent = Intent(context, VoiceForegroundService::class.java).apply {
                action = ACTION_SYNC_AUDIO_GATES
            }
            runCatching { context.startService(intent) }
        }

        /**
         * Synchronously signals the background recognizer to yield the microphone before
         * foreground SpeechRecognizer starts. Returns true if the foreground service was actively
         * holding the microphone so the caller can allow a brief hardware audio settle window (~160ms).
         */
        fun yieldMicImmediately(context: Context): Boolean {
            val wasRunning = _isRunning.value
            val wasCapturing = wasRunning &&
                _continuousMode.value != ContinuousVoiceMode.PAUSED_FOR_SPEECH &&
                _continuousMode.value != ContinuousVoiceMode.PAUSED_BY_USER &&
                _continuousMode.value != ContinuousVoiceMode.STOPPED
            externalMicYieldRequested.set(true)
            _manualMicGate.value = true
            if (wasRunning) {
                val intent = Intent(context, VoiceForegroundService::class.java).apply {
                    action = ACTION_SYNC_AUDIO_GATES
                }
                runCatching { context.startService(intent) }
            }
            return wasCapturing
        }

        fun stop(context: Context) {
            if (!_isRunning.value) return
            val intent = Intent(context, VoiceForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}
