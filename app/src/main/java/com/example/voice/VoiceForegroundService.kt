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
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.sqrt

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
 * with non-blocking coroutine audio processing and instant post-AI microphone activation:
 *
 * 1. **Zero-Lag Background Audio Coroutine**: Runs adaptive noise-floor `AudioRecord` PCM VAD
 *    on a dedicated single-thread `Dispatchers.IO.limitedParallelism(1)` dispatcher with zero
 *    `Thread.join()` blocking on the Main Thread.
 * 2. **Instant Post-AI Follow-Up Trigger**: Calling [armImmediateFollowUp] opens an awake
 *    window so the exact moment TTS clears (`160ms` acoustic settle), `SpeechRecognizer`
 *    activates automatically without manual user input.
 * 3. **Off-Main-Thread Intent/Wake Matching**: Runs N-best `WakeWordMatcher` parsing on
 *    `Dispatchers.Default` so Compose frame rendering stays smooth even during continuous speech.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VoiceForegroundService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val audioIoDispatcher = Dispatchers.IO.limitedParallelism(1)

    private var speechRecognizer: SpeechRecognizer? = null
    private var isSpeechRecognizerBusy = false
    private var isManualPaused = false
    private var consecutiveErrorCount = 0
    private var awakeWindowUntilMs: Long = 0L

    @Volatile
    private var currentLanguage: RiderLanguage = RiderLanguage.KANNADA

    @Volatile
    private var currentAssistantName: String = WakeWordMatcher.DEFAULT_WAKE_NAME

    @Volatile
    private var currentOrderSummary: String = ""

    private var lastRmsEmitMs: Long = 0L

    // Non-blocking coroutine VAD monitor (never calls Thread.join on Main Thread)
    private val vadActive = AtomicBoolean(false)
    private var vadJob: Job? = null
    private var vadUnavailableOnDevice = false

    private val resumeLoopRunnable = Runnable {
        if (_isRunning.value && !isManualPaused && !_ttsSpeakingGate.value && !_manualMicGate.value) {
            enterAppropriateListeningStage()
        }
    }

    private val awakeTimeoutRunnable = Runnable {
        if (_isRunning.value && !isManualPaused) {
            updateModeAndNotification()
            if (!isSpeechRecognizerBusy && !vadActive.get() && !_ttsSpeakingGate.value && !_manualMicGate.value) {
                enterAppropriateListeningStage()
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
                    _continuousMode.value = ContinuousVoiceMode.PAUSED_BY_USER
                } else {
                    consecutiveErrorCount = 0
                    scheduleResume(250L)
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
                    stopVadMonitorAsync()
                    scheduleResume(140L)
                }
                return START_STICKY
            }
            ACTION_UPDATE_CONFIG -> {
                val prevAwaiting = _awaitingOrderConfirmation.value
                applyIntentExtras(intent)
                updateModeAndNotification()
                val needsImmediateSpeech = _awaitingOrderConfirmation.value || System.currentTimeMillis() < awakeWindowUntilMs
                if (!isManualPaused && !_ttsSpeakingGate.value && !_manualMicGate.value) {
                    if (needsImmediateSpeech && !isSpeechRecognizerBusy) {
                        stopVadMonitorAsync()
                        scheduleResume(160L)
                    } else if (!prevAwaiting && !isSpeechRecognizerBusy && !vadActive.get()) {
                        scheduleResume(260L)
                    }
                }
                return START_STICKY
            }
            ACTION_SYNC_AUDIO_GATES -> {
                if (_ttsSpeakingGate.value || _manualMicGate.value) {
                    mainHandler.removeCallbacks(resumeLoopRunnable)
                    stopAllCaptureInternal()
                    _continuousMode.value = ContinuousVoiceMode.PAUSED_FOR_SPEECH
                } else if (!isManualPaused) {
                    // Instant 160ms handoff when awaiting confirmation or AI follow-up; calm 320ms on standby
                    val immediateFollowUp = _awaitingOrderConfirmation.value || System.currentTimeMillis() < awakeWindowUntilMs
                    scheduleResume(if (immediateFollowUp) 160L else 320L)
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

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }

        _isRunning.value = true
        isManualPaused = false
        updateModeStateOnly()

        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), fgsType)

        if (!alreadyRunning || (!isSpeechRecognizerBusy && !vadActive.get())) {
            consecutiveErrorCount = 0
            scheduleResume(220L)
        }
        return START_STICKY
    }

    private fun openAwakeWindowNow() {
        awakeWindowUntilMs = System.currentTimeMillis() + AWAKE_WINDOW_MS
        mainHandler.removeCallbacks(awakeTimeoutRunnable)
        mainHandler.postDelayed(awakeTimeoutRunnable, AWAKE_WINDOW_MS + 100L)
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

    private fun enterAppropriateListeningStage() {
        mainHandler.removeCallbacks(resumeLoopRunnable)
        if (!_isRunning.value || isManualPaused || _ttsSpeakingGate.value || _manualMicGate.value) {
            updateModeAndNotification()
            return
        }

        val needsDirectSpeech = _awaitingOrderConfirmation.value || System.currentTimeMillis() < awakeWindowUntilMs
        if (needsDirectSpeech) {
            stopVadMonitorAsync {
                if (_isRunning.value && !isManualPaused && !_ttsSpeakingGate.value && !_manualMicGate.value) {
                    startSpeechRecognitionPass()
                }
            }
        } else if (!vadUnavailableOnDevice) {
            stopSpeechRecognizerOnly()
            startSteadyVadStandby()
        } else {
            startSpeechRecognitionPass()
        }
    }

    /**
     * Runs a single steady, silent `AudioRecord` PCM monitor on [audioIoDispatcher].
     * Uses an adaptive ambient noise floor so traffic wind doesn't false-trigger while
     * human speech wakes `SpeechRecognizer` within ~190ms — with zero main-thread blocking.
     */
    @SuppressLint("MissingPermission")
    private fun startSteadyVadStandby() {
        if (vadActive.get() || isSpeechRecognizerBusy) return
        if (!_isRunning.value || isManualPaused || _ttsSpeakingGate.value || _manualMicGate.value) return

        vadActive.set(true)
        updateModeAndNotification()

        vadJob?.cancel()
        vadJob = serviceScope.launch(audioIoDispatcher) {
            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) {
                vadUnavailableOnDevice = true
                vadActive.set(false)
                mainHandler.post { startSpeechRecognitionPass() }
                return@launch
            }

            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            }.getOrNull()

            if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { recorder?.release() }
                vadUnavailableOnDevice = true
                vadActive.set(false)
                mainHandler.post { startSpeechRecognitionPass() }
                return@launch
            }

            val buffer = ShortArray(1024) // ~64ms at 16kHz
            var consecutiveVoiceFrames = 0
            var ambientFloorRms = 420.0
            var handoffTriggered = false

            try {
                recorder.startRecording()
                while (
                    isActive &&
                    vadActive.get() &&
                    !externalMicYieldRequested.get() &&
                    _isRunning.value &&
                    !isManualPaused &&
                    !_ttsSpeakingGate.value &&
                    !_manualMicGate.value
                ) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read <= 0) {
                        delay(30L)
                        continue
                    }
                    var sumSquares = 0.0
                    for (i in 0 until read) {
                        val s = buffer[i].toDouble()
                        sumSquares += s * s
                    }
                    val rms = sqrt(sumSquares / read)
                    val dynamicThreshold = maxOf(1050.0, ambientFloorRms * 1.9).coerceAtMost(3200.0)

                    if (rms > dynamicThreshold) {
                        consecutiveVoiceFrames++
                        val normalizedDb = ((rms / 3000.0) * 10.0).toFloat().coerceIn(1.5f, 10f)
                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastRmsEmitMs >= 100L) {
                            lastRmsEmitMs = nowMs
                            _continuousRmsDb.value = normalizedDb
                        }
                        if (consecutiveVoiceFrames >= 3) {
                            handoffTriggered = true
                            vadActive.set(false)
                            break
                        }
                    } else {
                        consecutiveVoiceFrames = 0
                        // Gently track background engine/wind floor so threshold adapts outdoors
                        ambientFloorRms = (ambientFloorRms * 0.94) + (rms * 0.06)
                        if (_continuousRmsDb.value != 0f) {
                            _continuousRmsDb.value = 0f
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(FGS_TAG, "VAD standby stopped: ${e.message}")
            } finally {
                vadActive.set(false)
                _continuousRmsDb.value = 0f
                runCatching {
                    if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        recorder.stop()
                    }
                    recorder.release()
                }
            }

            // AudioRecord is now 100% released -> safe to hand off to SpeechRecognizer on main thread
            if (handoffTriggered && _isRunning.value && !isManualPaused && !_ttsSpeakingGate.value && !_manualMicGate.value) {
                mainHandler.post {
                    if (_isRunning.value && !isManualPaused && !_ttsSpeakingGate.value && !_manualMicGate.value) {
                        startSpeechRecognitionPass()
                    }
                }
            }
        }
    }

    /**
     * Cancels the background VAD coroutine without blocking the Main Thread.
     * If [onReleased] is supplied, invokes it on [mainHandler] as soon as `AudioRecord` is freed.
     */
    private fun stopVadMonitorAsync(onReleased: (() -> Unit)? = null) {
        vadActive.set(false)
        val runningJob = vadJob
        vadJob = null
        if (runningJob == null || !runningJob.isActive) {
            onReleased?.let { mainHandler.post(it) }
            return
        }
        runningJob.cancel()
        if (onReleased != null) {
            runningJob.invokeOnCompletion {
                mainHandler.post(onReleased)
            }
        }
    }

    private fun ensureSpeechRecognizer(): SpeechRecognizer? {
        if (!SpeechRecognizer.isRecognitionAvailable(applicationContext)) {
            return null
        }
        if (speechRecognizer == null) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(applicationContext).apply {
                setRecognitionListener(createRecognitionListener())
            }
        }
        return speechRecognizer
    }

    private fun startSpeechRecognitionPass() {
        mainHandler.removeCallbacks(resumeLoopRunnable)
        if (!_isRunning.value || isManualPaused || _ttsSpeakingGate.value || _manualMicGate.value) {
            updateModeAndNotification()
            return
        }
        if (isSpeechRecognizerBusy) return

        val recognizer = ensureSpeechRecognizer()
        if (recognizer == null) {
            _continuousMode.value = ContinuousVoiceMode.UNAVAILABLE
            _continuousPartial.value = "Speech recognition unavailable on this device"
            refreshPersistentNotification()
            return
        }

        try {
            val recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, currentLanguage.bcp47)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, currentLanguage.bcp47)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 4)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2600L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 3000L)
            }
            isSpeechRecognizerBusy = true
            updateModeAndNotification()
            recognizer.startListening(recognizerIntent)
        } catch (e: Exception) {
            Log.e(FGS_TAG, "Speech recognition pass failed", e)
            isSpeechRecognizerBusy = false
            destroySpeechRecognizer()
            scheduleResume(1200L)
        }
    }

    private fun createRecognitionListener(): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            isSpeechRecognizerBusy = true
            consecutiveErrorCount = 0
            updateModeAndNotification()
        }

        override fun onBeginningOfSpeech() {
            isSpeechRecognizerBusy = true
        }

        override fun onRmsChanged(rmsdB: Float) {
            val clamped = rmsdB.coerceIn(0f, 12f)
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastRmsEmitMs >= 90L && abs(clamped - _continuousRmsDb.value) >= 0.7f) {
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
            _continuousRmsDb.value = 0f
            if (!_isRunning.value || isManualPaused || _ttsSpeakingGate.value || _manualMicGate.value) {
                updateModeAndNotification()
                return
            }
            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    shutdownServiceCleanly()
                    return
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                SpeechRecognizer.ERROR_CLIENT,
                SpeechRecognizer.ERROR_AUDIO -> {
                    destroySpeechRecognizer()
                    scheduleResume(1200L)
                }
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    val stillDirect = _awaitingOrderConfirmation.value || System.currentTimeMillis() < awakeWindowUntilMs
                    val delay = when {
                        !vadUnavailableOnDevice && !stillDirect -> 260L
                        stillDirect -> 320L
                        else -> {
                            consecutiveErrorCount = (consecutiveErrorCount + 1).coerceAtMost(4)
                            (1500L * consecutiveErrorCount).coerceAtMost(5000L)
                        }
                    }
                    scheduleResume(delay)
                }
                else -> {
                    consecutiveErrorCount = (consecutiveErrorCount + 1).coerceAtMost(4)
                    scheduleResume(1600L * consecutiveErrorCount)
                }
            }
        }

        override fun onResults(results: Bundle?) {
            isSpeechRecognizerBusy = false
            consecutiveErrorCount = 0
            _continuousRmsDb.value = 0f
            val candidates = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val best = candidates.firstOrNull().orEmpty().trim()
            if (best.isNotBlank()) {
                _continuousPartial.value = best
                // Offload wake-word & intent matching onto background computation thread
                val assistantSnapshot = currentAssistantName
                serviceScope.launch(Dispatchers.Default) {
                    processContinuousTranscript(best, candidates, assistantSnapshot)
                }
            }
            if (_isRunning.value && !isManualPaused && !_ttsSpeakingGate.value && !_manualMicGate.value) {
                scheduleResume(350L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                .orEmpty()
                .trim()
            if (partial.isNotBlank()) {
                _continuousPartial.value = partial
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun processContinuousTranscript(
        bestTranscript: String,
        allCandidates: List<String>,
        assistantName: String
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
            awakeWindowUntilMs = 0L
            val cleaned = stripOptionalWakePrefix(bestTranscript, assistantName)
            if (cleaned.isNotBlank()) {
                _events.tryEmit(
                    ContinuousVoiceEvent.SpokenCommandReady(
                        commandText = cleaned,
                        rawTranscript = bestTranscript,
                        triggeredByWakeWord = true
                    )
                )
                mainHandler.post { updateModeAndNotification() }
                return
            }
        }

        // Priority 3: Wake-word standby — scan all top N-best candidates
        if (!_wakeWordEnabled.value) return
        for (candidate in allCandidates.ifEmpty { listOf(bestTranscript) }) {
            when (val match = WakeWordMatcher.match(candidate, assistantName)) {
                is WakeWordMatchResult.WakeWithCommand -> {
                    awakeWindowUntilMs = 0L
                    _events.tryEmit(
                        ContinuousVoiceEvent.SpokenCommandReady(
                            commandText = match.strippedCommand,
                            rawTranscript = candidate,
                            triggeredByWakeWord = true
                        )
                    )
                    mainHandler.post { updateModeAndNotification() }
                    return
                }
                is WakeWordMatchResult.WakeOnly -> {
                    mainHandler.post {
                        openAwakeWindowNow()
                        updateModeAndNotification()
                    }
                    _events.tryEmit(ContinuousVoiceEvent.WakeWordDetected(match.matchedName))
                    return
                }
                WakeWordMatchResult.NoWakeMatch -> Unit
            }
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
        _continuousRmsDb.value = 0f
        runCatching { speechRecognizer?.cancel() }
    }

    private fun destroySpeechRecognizer() {
        isSpeechRecognizerBusy = false
        _continuousRmsDb.value = 0f
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    private fun stopAllCaptureInternal() {
        stopVadMonitorAsync()
        stopSpeechRecognizerOnly()
    }

    private fun shutdownServiceCleanly() {
        mainHandler.removeCallbacksAndMessages(null)
        stopVadMonitorAsync()
        destroySpeechRecognizer()
        _isRunning.value = false
        _continuousMode.value = ContinuousVoiceMode.STOPPED
        _continuousPartial.value = ""
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        stopVadMonitorAsync()
        destroySpeechRecognizer()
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
            description = "Persistent notification for steady hands-free wake-word & Accept/Decline voice control."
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
                "$currentAssistantName Ready • Say \"$currentAssistantName\""
        }

        val body = when (mode) {
            ContinuousVoiceMode.AWAITING_ACCEPT_DECLINE ->
                currentOrderSummary.ifBlank { "Hands-free active — say Accept, Yes, Decline, or No." }
            ContinuousVoiceMode.AWAKE_LISTENING ->
                "Mic active — speak your follow-up, Accept, Navigate, or ask AI."
            ContinuousVoiceMode.PAUSED_BY_USER ->
                "Tap Resume Mic to re-enable hands-free wake word listening."
            else ->
                "Steady standby in ${currentLanguage.nativeName} · Say \"$currentAssistantName\"."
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
        private const val AWAKE_WINDOW_MS = 14_000L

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
        private val _ttsSpeakingGate = MutableStateFlow(false)
        private val _manualMicGate = MutableStateFlow(false)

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
         * Synchronously signals the background VAD loop to exit before foreground SpeechRecognizer
         * starts. Returns true if the foreground service was actively holding the microphone so
         * the caller can allow a brief hardware audio settle window (~160ms).
         */
        fun yieldMicImmediately(context: Context): Boolean {
            val wasRunning = _isRunning.value
            val wasCapturing = wasRunning &&
                _continuousMode.value != ContinuousVoiceMode.PAUSED_FOR_SPEECH &&
                _continuousMode.value != ContinuousVoiceMode.PAUSED_BY_USER &&
                _continuousMode.value != ContinuousVoiceMode.STOPPED
            setManualMicGate(context, true)
            return wasCapturing
        }

        fun stop(context: Context) {
            val intent = Intent(context, VoiceForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}
