package com.example.voice

import android.Manifest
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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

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
    /** Rider called her name (e.g. "Hey Diya") without a trailing command. */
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
 * with a live persistent notification that runs a continuous hands-free SpeechRecognizer loop:
 *
 * 1. **Zero-Touch Wake Word ("Just Say Her Name")**: Listens continuously in standby and wakes
 *    when the rider says the assistant's name (e.g. "Hey Diya", "Diya accept", "Rider Bol brief").
 * 2. **Direct Accept / Decline Command Flow**: Whenever an order brief or confirmation is active,
 *    bypasses the wake word so saying "Accept" / "Yes" / "Decline" / "No" executes hands-free immediately.
 * 3. **TTS Echo Prevention**: Automatically pauses microphone capture while Rider Bol is speaking
 *    and resumes smoothly as soon as speech finishes.
 */
class VoiceForegroundService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var isListeningLoopActive = false
    private var isManualPaused = false
    private var consecutiveErrorCount = 0
    private var awakeWindowUntilMs: Long = 0L

    private var currentLanguage: RiderLanguage = RiderLanguage.KANNADA
    private var currentAssistantName: String = "Diya"
    private var currentOrderSummary: String = ""

    private val restartRunnable = Runnable {
        if (_isRunning.value && !isManualPaused && !_ttsSpeakingGate.value && !_manualMicGate.value) {
            startContinuousRecognitionPass()
        }
    }

    private val awakeTimeoutRunnable = Runnable {
        if (_isRunning.value && !isManualPaused) {
            updateModeAndNotification()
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
                    stopRecognizerInternal()
                    _continuousMode.value = ContinuousVoiceMode.PAUSED_BY_USER
                } else {
                    consecutiveErrorCount = 0
                    scheduleRestart(250L)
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
            ACTION_UPDATE_CONFIG -> {
                applyIntentExtras(intent)
                refreshPersistentNotification()
                if (!isManualPaused && !_ttsSpeakingGate.value && !_manualMicGate.value && !isListeningLoopActive) {
                    scheduleRestart(250L)
                }
                return START_STICKY
            }
            ACTION_SYNC_AUDIO_GATES -> {
                if (_ttsSpeakingGate.value || _manualMicGate.value) {
                    stopRecognizerInternal()
                    _continuousMode.value = ContinuousVoiceMode.PAUSED_FOR_SPEECH
                } else if (!isManualPaused) {
                    scheduleRestart(320L)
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

        applyIntentExtras(intent)
        ensureNotificationChannel()

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }

        _isRunning.value = true
        isManualPaused = false
        consecutiveErrorCount = 0
        updateModeStateOnly()

        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), fgsType)
        scheduleRestart(200L)
        return START_STICKY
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
            awakeWindowUntilMs = System.currentTimeMillis() + AWAKE_WINDOW_MS
            mainHandler.removeCallbacks(awakeTimeoutRunnable)
            mainHandler.postDelayed(awakeTimeoutRunnable, AWAKE_WINDOW_MS + 100L)
        }
    }

    private fun startContinuousRecognitionPass() {
        mainHandler.removeCallbacks(restartRunnable)
        if (!_isRunning.value || isManualPaused || _ttsSpeakingGate.value || _manualMicGate.value) {
            updateModeAndNotification()
            return
        }

        if (!SpeechRecognizer.isRecognitionAvailable(applicationContext)) {
            _continuousMode.value = ContinuousVoiceMode.UNAVAILABLE
            _continuousPartial.value = "Speech recognition unavailable on this device"
            refreshPersistentNotification()
            return
        }

        try {
            stopRecognizerInternal()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(applicationContext).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        isListeningLoopActive = true
                        consecutiveErrorCount = 0
                        updateModeAndNotification()
                    }

                    override fun onBeginningOfSpeech() {
                        isListeningLoopActive = true
                    }

                    override fun onRmsChanged(rmsdB: Float) {
                        _continuousRmsDb.value = rmsdB.coerceIn(0f, 12f)
                    }

                    override fun onBufferReceived(buffer: ByteArray?) = Unit

                    override fun onEndOfSpeech() {
                        _continuousRmsDb.value = 0f
                    }

                    override fun onError(error: Int) {
                        isListeningLoopActive = false
                        _continuousRmsDb.value = 0f
                        if (!_isRunning.value || isManualPaused || _ttsSpeakingGate.value || _manualMicGate.value) {
                            updateModeAndNotification()
                            return
                        }
                        val backoffMs = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH,
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 350L
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                            SpeechRecognizer.ERROR_CLIENT -> 750L
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                                shutdownServiceCleanly()
                                return
                            }
                            else -> {
                                consecutiveErrorCount = (consecutiveErrorCount + 1).coerceAtMost(5)
                                600L * consecutiveErrorCount
                            }
                        }
                        scheduleRestart(backoffMs)
                    }

                    override fun onResults(results: Bundle?) {
                        isListeningLoopActive = false
                        _continuousRmsDb.value = 0f
                        val candidates = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                        val best = candidates.firstOrNull().orEmpty().trim()
                        if (best.isNotBlank()) {
                            _continuousPartial.value = best
                            processContinuousTranscript(best, candidates)
                        }
                        if (_isRunning.value && !isManualPaused && !_ttsSpeakingGate.value && !_manualMicGate.value) {
                            scheduleRestart(400L)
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
                })
            }

            val recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, currentLanguage.bcp47)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, currentLanguage.bcp47)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 4)
            }
            updateModeAndNotification()
            speechRecognizer?.startListening(recognizerIntent)
        } catch (e: Exception) {
            Log.e(FGS_TAG, "Continuous speech pass failed", e)
            isListeningLoopActive = false
            scheduleRestart(1200L)
        }
    }

    /**
     * Evaluates heard speech in priority order:
     * 1. Active Accept/Decline confirmation window -> passes straight through without wake word!
     * 2. Active awake command window (within 12s after saying her name) -> passes straight through!
     * 3. Standby mode -> checks [WakeWordMatcher] across all recognition candidates so saying her name
     *    wakes Rider Bol without touching the screen!
     */
    private fun processContinuousTranscript(bestTranscript: String, allCandidates: List<String>) {
        val now = System.currentTimeMillis()
        val isAwaitingOrderConfirm = _awaitingOrderConfirmation.value
        val isWithinAwakeWindow = now < awakeWindowUntilMs

        // Always allow SOS immediately without wake word!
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

        // Priority 1: Direct Accept / Decline flow when an order is waiting for spoken yes/no/accept/decline
        if (isAwaitingOrderConfirm) {
            val cleaned = stripOptionalWakePrefix(bestTranscript)
            _events.tryEmit(
                ContinuousVoiceEvent.SpokenCommandReady(
                    commandText = cleaned.ifBlank { bestTranscript },
                    rawTranscript = bestTranscript,
                    triggeredByWakeWord = false
                )
            )
            return
        }

        // Priority 2: Already awake after rider called her name
        if (isWithinAwakeWindow) {
            awakeWindowUntilMs = 0L
            val cleaned = stripOptionalWakePrefix(bestTranscript)
            if (cleaned.isNotBlank()) {
                _events.tryEmit(
                    ContinuousVoiceEvent.SpokenCommandReady(
                        commandText = cleaned,
                        rawTranscript = bestTranscript,
                        triggeredByWakeWord = true
                    )
                )
                updateModeAndNotification()
                return
            }
        }

        // Priority 3: Wake-word standby — scan all top N-best candidates for her name!
        if (!_wakeWordEnabled.value) return
        for (candidate in allCandidates.ifEmpty { listOf(bestTranscript) }) {
            when (val match = WakeWordMatcher.match(candidate, currentAssistantName)) {
                is WakeWordMatchResult.WakeWithCommand -> {
                    awakeWindowUntilMs = 0L
                    _events.tryEmit(
                        ContinuousVoiceEvent.SpokenCommandReady(
                            commandText = match.strippedCommand,
                            rawTranscript = candidate,
                            triggeredByWakeWord = true
                        )
                    )
                    updateModeAndNotification()
                    return
                }
                is WakeWordMatchResult.WakeOnly -> {
                    awakeWindowUntilMs = now + AWAKE_WINDOW_MS
                    mainHandler.removeCallbacks(awakeTimeoutRunnable)
                    mainHandler.postDelayed(awakeTimeoutRunnable, AWAKE_WINDOW_MS + 100L)
                    _events.tryEmit(ContinuousVoiceEvent.WakeWordDetected(match.matchedName))
                    updateModeAndNotification()
                    return
                }
                WakeWordMatchResult.NoWakeMatch -> Unit
            }
        }
    }

    private fun stripOptionalWakePrefix(text: String): String {
        return when (val match = WakeWordMatcher.match(text, currentAssistantName)) {
            is WakeWordMatchResult.WakeWithCommand -> match.strippedCommand
            is WakeWordMatchResult.WakeOnly -> ""
            WakeWordMatchResult.NoWakeMatch -> text
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun stopRecognizerInternal() {
        isListeningLoopActive = false
        _continuousRmsDb.value = 0f
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    private fun shutdownServiceCleanly() {
        mainHandler.removeCallbacksAndMessages(null)
        stopRecognizerInternal()
        _isRunning.value = false
        _continuousMode.value = ContinuousVoiceMode.STOPPED
        _continuousPartial.value = ""
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        stopRecognizerInternal()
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
            description = "Persistent notification for continuous hands-free wake-word & Accept/Decline voice control."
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
                "$currentAssistantName Listening • Speak Your Command"
            ContinuousVoiceMode.PAUSED_FOR_SPEECH ->
                "$currentAssistantName Speaking (${currentLanguage.nativeName})"
            ContinuousVoiceMode.PAUSED_BY_USER ->
                "$currentAssistantName Mic Paused"
            ContinuousVoiceMode.UNAVAILABLE ->
                "Rider Bol Hands-Free (Buttons Ready)"
            else ->
                "$currentAssistantName Hands-Free • Say \"Hey $currentAssistantName\""
        }

        val body = when (mode) {
            ContinuousVoiceMode.AWAITING_ACCEPT_DECLINE ->
                currentOrderSummary.ifBlank { "Continuous mic active — say Accept, Yes, Decline, or No without touching screen." }
            ContinuousVoiceMode.AWAKE_LISTENING ->
                "Heard wake word! Say Accept, Read brief, Navigate, I'm leaving, or SOS."
            ContinuousVoiceMode.PAUSED_BY_USER ->
                "Tap Resume Mic to re-enable zero-touch wake word & Accept/Decline listening."
            else ->
                "Listening in ${currentLanguage.nativeName} · No tap needed — just say \"$currentAssistantName\"."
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
        private const val AWAKE_WINDOW_MS = 12_000L

        private const val ACTION_STOP = "com.example.voice.ACTION_STOP_VOICE_FGS"
        private const val ACTION_TOGGLE_PAUSE = "com.example.voice.ACTION_TOGGLE_PAUSE_VOICE_FGS"
        private const val ACTION_UPDATE_CONFIG = "com.example.voice.ACTION_UPDATE_CONFIG_VOICE_FGS"
        private const val ACTION_SYNC_AUDIO_GATES = "com.example.voice.ACTION_SYNC_AUDIO_GATES"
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
            val intent = Intent(context, VoiceForegroundService::class.java).apply {
                putExtra(EXTRA_LANGUAGE_CODE, language.code)
                putExtra(EXTRA_ASSISTANT_NAME, assistantName.ifBlank { "Diya" })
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
                putExtra(EXTRA_ASSISTANT_NAME, assistantName.ifBlank { "Diya" })
                putExtra(EXTRA_ORDER_SUMMARY, orderSummary)
                putExtra(EXTRA_OPEN_AWAKE_WINDOW, openAwakeWindow)
            }
            runCatching { context.startService(intent) }
        }

        fun setTtsSpeakingGate(context: Context, speaking: Boolean) {
            if (_ttsSpeakingGate.value == speaking) return
            _ttsSpeakingGate.value = speaking
            if (!_isRunning.value) return
            val intent = Intent(context, VoiceForegroundService::class.java).apply {
                action = ACTION_SYNC_AUDIO_GATES
            }
            runCatching { context.startService(intent) }
        }

        fun setManualMicGate(context: Context, manualListening: Boolean) {
            if (_manualMicGate.value == manualListening) return
            _manualMicGate.value = manualListening
            if (!_isRunning.value) return
            val intent = Intent(context, VoiceForegroundService::class.java).apply {
                action = ACTION_SYNC_AUDIO_GATES
            }
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, VoiceForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}
