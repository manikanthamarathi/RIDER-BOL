package com.example.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.core.RiderLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

private const val TAG = "RiderVoiceEngine"
private const val POST_TTS_MIC_SETTLE_MS = 160L
private const val MIC_HANDOFF_SETTLE_MS = 160L
private const val TTS_COLD_START_TIMEOUT_MS = 2400L
private const val MAX_TTS_CHAR_LENGTH = 2200

enum class VoiceState {
    IDLE,
    LISTENING,
    SPEAKING
}

/**
 * Thread-safe, low-latency VoiceEngine managing TextToSpeech and SpeechRecognizer lifecycles:
 *
 * - **Background Audio Worker (`HandlerThread`)**: Offloads `TextToSpeech` initialization,
 *   language switching, `tts.speak()`, and `AudioManager` focus transitions off the Android
 *   Main Thread to eliminate UI lag and frame drops.
 * - **Utterance Safety Watchdog**: Guards against OEM/emulator TTS binders silently dropping
 *   `onDone()` so `_voiceState` and microphone handoff never stall.
 * - **Zero-Collision `SpeechRecognizer` Lifecycle**: Yields the background foreground service
 *   synchronously and applies a brief audio settle window before acquiring the mic, plus
 *   automatically retries once on transient `ERROR_RECOGNIZER_BUSY`/`ERROR_CLIENT`/`ERROR_AUDIO`.
 * - **Session-Guarded Instant Post-TTS Mic Handoff**: Uses monotonic session IDs and
 *   utterance IDs so stale callbacks never race, triggering follow-up listening smoothly after
 *   AI speech completes without manual user input.
 */
class VoiceEngine(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val _voiceState = MutableStateFlow(VoiceState.IDLE)
    val voiceState: StateFlow<VoiceState> = _voiceState.asStateFlow()

    private val _rmsDb = MutableStateFlow(0f)
    val rmsDb: StateFlow<Float> = _rmsDb.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _voiceError = MutableStateFlow<String?>(null)
    val voiceError: StateFlow<String?> = _voiceError.asStateFlow()

    private val _missingTtsLanguage = MutableStateFlow<RiderLanguage?>(null)
    val missingTtsLanguage: StateFlow<RiderLanguage?> = _missingTtsLanguage.asStateFlow()

    private val _offlineSpeechPackHint = MutableStateFlow<String?>(null)
    val offlineSpeechPackHint: StateFlow<String?> = _offlineSpeechPackHint.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val workerThread = HandlerThread("RiderBol-VoiceAudioWorker").apply { start() }
    private val workerHandler = Handler(workerThread.looper)

    private val completionCallbacks = ConcurrentHashMap<String, () -> Unit>()
    private val activeUtteranceId = AtomicReference<String?>(null)
    private val listenSessionId = AtomicLong(0L)
    private val released = AtomicBoolean(false)

    // Accessed strictly on workerHandler
    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false
    private var ttsInitializing = false
    private var pendingSpeakAfterInit: Triple<String, RiderLanguage, (() -> Unit)?>? = null
    private var ttsWatchdogRunnable: Runnable? = null
    private var pendingWarmupTimeoutRunnable: Runnable? = null

    @Volatile
    private var currentLanguage: RiderLanguage = RiderLanguage.KANNADA

    private var ttsFocusRequest: AudioFocusRequest? = null

    // Accessed strictly on mainHandler (Android SpeechRecognizer contract)
    private var speechRecognizer: SpeechRecognizer? = null
    private var usingOnDeviceRecognizer = false
    private var recognizerListening = false
    private var activeListenCallback: ((String) -> Unit)? = null
    private var activeListenErrorCallback: ((Int) -> Unit)? = null
    private var activeListenLanguage: RiderLanguage = RiderLanguage.KANNADA
    private var activeListenRetryCount: Int = 0
    private var pendingStartListenRunnable: Runnable? = null
    private var listenWatchdogRunnable: Runnable? = null
    private var lastRmsEmitMs: Long = 0L

    init {
        workerHandler.post { initTtsOnWorker() }
    }

    private fun initTtsOnWorker() {
        if (released.get() || ttsInitializing) return
        ttsInitializing = true
        runCatching {
            val engine = TextToSpeech(appContext) { status ->
                workerHandler.post {
                    ttsInitializing = false
                    if (released.get()) return@post
                    ttsReady = status == TextToSpeech.SUCCESS
                    cancelWarmupTimeoutOnWorker()
                    if (ttsReady) {
                        configureTtsAudioAttributes()
                        applyLanguageToTtsOnWorker(currentLanguage)
                        tts?.setOnUtteranceProgressListener(createUtteranceListener())
                        pendingSpeakAfterInit?.let { (text, lang, onDone) ->
                            pendingSpeakAfterInit = null
                            speakOnWorker(text, lang, onDone)
                        }
                    } else {
                        Log.w(TAG, "TextToSpeech initialization failed with status $status")
                        runCatching { tts?.shutdown() }
                        tts = null
                        pendingSpeakAfterInit?.let { (_, _, onDone) ->
                            pendingSpeakAfterInit = null
                            _voiceError.value = null
                            onDone?.let { cb -> mainHandler.post(cb) }
                        }
                    }
                }
            }
            tts = engine
        }.onFailure { err ->
            ttsInitializing = false
            tts = null
            Log.e(TAG, "TextToSpeech constructor failed", err)
        }
    }

    private fun configureTtsAudioAttributes() {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        runCatching { tts?.setAudioAttributes(attrs) }
    }

    private fun requestTtsAudioFocus() {
        val am = audioManager ?: return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .setAcceptsDelayedFocusGain(false)
            .build()
        ttsFocusRequest = req
        runCatching { am.requestAudioFocus(req) }
    }

    private fun abandonTtsAudioFocus() {
        val am = audioManager ?: return
        val req = ttsFocusRequest ?: return
        ttsFocusRequest = null
        runCatching { am.abandonAudioFocusRequest(req) }
    }

    private fun cancelTtsWatchdogOnWorker() {
        ttsWatchdogRunnable?.let { workerHandler.removeCallbacks(it) }
        ttsWatchdogRunnable = null
    }

    private fun cancelWarmupTimeoutOnWorker() {
        pendingWarmupTimeoutRunnable?.let { workerHandler.removeCallbacks(it) }
        pendingWarmupTimeoutRunnable = null
    }

    private fun createUtteranceListener(): UtteranceProgressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            if (released.get()) return
            if (utteranceId != null && activeUtteranceId.get() == utteranceId) {
                _voiceState.value = VoiceState.SPEAKING
            }
        }

        override fun onDone(utteranceId: String?) {
            handleUtteranceFinished(utteranceId, interrupted = false)
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            handleUtteranceFinished(utteranceId, interrupted = false)
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            Log.w(TAG, "TTS utterance error code=$errorCode id=$utteranceId")
            handleUtteranceFinished(utteranceId, interrupted = false)
        }

        override fun onStop(utteranceId: String?, interrupted: Boolean) {
            handleUtteranceFinished(utteranceId, interrupted = interrupted)
        }
    }

    private fun handleUtteranceFinished(utteranceId: String?, interrupted: Boolean) {
        workerHandler.post {
            if (utteranceId != null && activeUtteranceId.get() != utteranceId) {
                // Stale utterance already superseded by newer speak() call
                completionCallbacks.remove(utteranceId)
                return@post
            }
            cancelTtsWatchdogOnWorker()
            activeUtteranceId.set(null)
            abandonTtsAudioFocus()
            VoiceForegroundService.setTtsSpeakingGate(appContext, false)
            if (_voiceState.value == VoiceState.SPEAKING) {
                _voiceState.value = VoiceState.IDLE
            }
            val cb = utteranceId?.let { completionCallbacks.remove(it) }
            if (cb != null && !interrupted && !released.get()) {
                // Acoustic settle prevents mic from picking up tail TTS speaker echo
                mainHandler.postDelayed({
                    if (!released.get() && _voiceState.value != VoiceState.SPEAKING) {
                        cb()
                    }
                }, POST_TTS_MIC_SETTLE_MS)
            }
        }
    }

    fun setLanguage(language: RiderLanguage) {
        currentLanguage = language
        workerHandler.post {
            if (ttsReady && !released.get()) {
                applyLanguageToTtsOnWorker(language)
            }
        }
    }

    /**
     * Returns true if the requested language's voice is installed and ready on this phone.
     * Runs on [workerHandler] to keep the UI thread completely free of IPC stalls.
     */
    private fun applyLanguageToTtsOnWorker(language: RiderLanguage): Boolean {
        val engine = tts ?: return false
        val targetLocale = language.toLocale()
        val result = runCatching { engine.setLanguage(targetLocale) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        return if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            Log.w(TAG, "TTS voice data missing for ${language.bcp47}")
            _missingTtsLanguage.value = language
            runCatching {
                engine.setLanguage(RiderLanguage.ENGLISH.toLocale())
                selectMostNaturalVoice(engine, RiderLanguage.ENGLISH.toLocale())
                engine.setSpeechRate(0.98f)
                engine.setPitch(1.0f)
            }
            false
        } else {
            _missingTtsLanguage.value = null
            runCatching {
                selectMostNaturalVoice(engine, targetLocale)
                // Warm, natural human conversational pacing for road clarity
                engine.setSpeechRate(0.98f)
                engine.setPitch(1.0f)
            }
            true
        }
    }

    private fun selectMostNaturalVoice(engine: TextToSpeech, locale: java.util.Locale) {
        val available = runCatching { engine.voices }.getOrNull().orEmpty()
        if (available.isEmpty()) return
        val matching = available.filter { voice ->
            voice.locale.language.equals(locale.language, ignoreCase = true) &&
                !voice.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        }
        val best = matching
            .sortedWith(
                compareByDescending<android.speech.tts.Voice> {
                    it.locale.country.equals(locale.country, ignoreCase = true)
                }
                    .thenByDescending { !it.isNetworkConnectionRequired }
                    .thenByDescending { it.quality }
            )
            .firstOrNull()
        if (best != null) {
            runCatching { engine.voice = best }
        }
    }

    fun previewGreetingIfInstalled(language: RiderLanguage): Boolean {
        currentLanguage = language
        if (!ttsReady) {
            workerHandler.post {
                if (!ttsReady && !ttsInitializing) initTtsOnWorker()
                speakOnWorker(language.greeting, language, onDone = null)
            }
            return true
        }
        workerHandler.post {
            if (released.get()) return@post
            val installed = applyLanguageToTtsOnWorker(language)
            if (installed) {
                speakOnWorker(language.greeting, language, onDone = null)
            }
        }
        return true
    }

    fun openInstallTtsVoiceSettings(targetContext: Context) {
        runCatching {
            val installIntent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            targetContext.startActivity(installIntent)
        }.onFailure {
            Log.w(TAG, "Could not launch TTS voice installer", it)
        }
    }

    /**
     * Speaks [text] on the background audio worker thread and invokes [onDone] on the main
     * thread immediately after playback completes (after a short echo-settle window).
     */
    fun speak(
        text: String,
        language: RiderLanguage = currentLanguage,
        onDone: (() -> Unit)? = null
    ) {
        if (released.get()) return
        val cleaned = sanitizeForTts(text)
        if (cleaned.isBlank()) {
            onDone?.let { mainHandler.post(it) }
            return
        }
        stopListening()
        workerHandler.post {
            speakOnWorker(cleaned, language, onDone)
        }
    }

    /**
     * Atomically speaks an AI response and immediately opens the microphone once TTS ends,
     * requiring zero manual user input.
     */
    fun speakAndThenListen(
        text: String,
        language: RiderLanguage = currentLanguage,
        onError: ((Int) -> Unit)? = null,
        onFinalResult: (String) -> Unit
    ) {
        speak(text, language) {
            if (!released.get()) {
                startListening(
                    language = language,
                    onErrorCallback = onError,
                    onFinalResult = onFinalResult
                )
            }
        }
    }

    private fun speakOnWorker(
        text: String,
        language: RiderLanguage,
        onDone: (() -> Unit)?
    ) {
        if (released.get()) return
        val cleaned = sanitizeForTts(text)
        if (cleaned.isBlank()) {
            onDone?.let { mainHandler.post(it) }
            return
        }

        if (!ttsReady || tts == null) {
            pendingSpeakAfterInit = Triple(cleaned, language, onDone)
            if (!ttsInitializing) {
                initTtsOnWorker()
            }
            _voiceError.value = "Voice engine warming up…"
            cancelWarmupTimeoutOnWorker()
            val timeoutTask = Runnable {
                if (pendingSpeakAfterInit?.first == cleaned && !ttsReady) {
                    val pendingCb = pendingSpeakAfterInit?.third
                    pendingSpeakAfterInit = null
                    _voiceError.value = null
                    pendingCb?.let { cb -> mainHandler.post(cb) }
                }
            }
            pendingWarmupTimeoutRunnable = timeoutTask
            workerHandler.postDelayed(timeoutTask, TTS_COLD_START_TIMEOUT_MS)
            return
        }

        // Cancel any previous pending completion callback and watchdog cleanly
        cancelTtsWatchdogOnWorker()
        completionCallbacks.clear()
        applyLanguageToTtsOnWorker(language)
        _voiceError.value = null

        val utteranceId = UUID.randomUUID().toString()
        activeUtteranceId.set(utteranceId)
        if (onDone != null) {
            completionCallbacks[utteranceId] = onDone
        }

        VoiceForegroundService.setTtsSpeakingGate(appContext, true)
        requestTtsAudioFocus()
        _voiceState.value = VoiceState.SPEAKING

        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        val queued = runCatching {
            tts?.speak(cleaned, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        }.getOrDefault(TextToSpeech.ERROR)

        if (queued != TextToSpeech.SUCCESS) {
            Log.w(TAG, "tts.speak returned error ($queued) — releasing gates immediately")
            handleUtteranceFinished(utteranceId, interrupted = false)
            return
        }

        // Safety watchdog ensures TTS can never hang forever if an OEM engine drops onDone()
        val watchdogMs = estimateWatchdogTimeoutMs(cleaned)
        val watchdog = Runnable {
            if (activeUtteranceId.get() == utteranceId) {
                Log.w(TAG, "TTS watchdog fired after ${watchdogMs}ms — releasing voice gate")
                handleUtteranceFinished(utteranceId, interrupted = false)
            }
        }
        ttsWatchdogRunnable = watchdog
        workerHandler.postDelayed(watchdog, watchdogMs)
    }

    fun stopSpeaking() {
        completionCallbacks.clear()
        activeUtteranceId.set(null)
        workerHandler.post {
            pendingSpeakAfterInit = null
            cancelWarmupTimeoutOnWorker()
            cancelTtsWatchdogOnWorker()
            runCatching { tts?.stop() }
            abandonTtsAudioFocus()
            VoiceForegroundService.setTtsSpeakingGate(appContext, false)
            if (_voiceState.value == VoiceState.SPEAKING) {
                _voiceState.value = VoiceState.IDLE
            }
        }
    }

    fun startListening(
        language: RiderLanguage,
        onErrorCallback: ((Int) -> Unit)? = null,
        onFinalResult: (String) -> Unit
    ) {
        if (released.get()) return
        currentLanguage = language
        // Stop any active TTS cleanly before taking microphone ownership
        completionCallbacks.clear()
        activeUtteranceId.set(null)
        workerHandler.post {
            pendingSpeakAfterInit = null
            cancelWarmupTimeoutOnWorker()
            cancelTtsWatchdogOnWorker()
            runCatching { tts?.stop() }
            abandonTtsAudioFocus()
            VoiceForegroundService.setTtsSpeakingGate(appContext, false)
        }

        mainHandler.post {
            startListeningOnMain(language, onErrorCallback, onFinalResult, retryCount = 0)
        }
    }

    private fun startListeningOnMain(
        language: RiderLanguage,
        onErrorCallback: ((Int) -> Unit)?,
        onFinalResult: (String) -> Unit,
        retryCount: Int
    ) {
        if (released.get()) return
        pendingStartListenRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingStartListenRunnable = null

        _voiceError.value = null
        _offlineSpeechPackHint.value = null
        _partialTranscript.value = ""

        val canUseNetworkStt = SpeechRecognizer.isRecognitionAvailable(appContext)
        val canUseOnDeviceStt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)

        if (!canUseNetworkStt && !canUseOnDeviceStt) {
            val msg = "Voice recognition is unavailable on this phone. Tap the big action buttons or install Google Speech Services."
            _voiceError.value = msg
            _offlineSpeechPackHint.value = "Tip: Install offline ${language.englishName} pack in Android Settings → System → Languages → Speech."
            _voiceState.value = VoiceState.IDLE
            onErrorCallback?.invoke(SpeechRecognizer.ERROR_CLIENT)
            return
        }

        val sessionId = listenSessionId.incrementAndGet()
        activeListenCallback = onFinalResult
        activeListenErrorCallback = onErrorCallback
        activeListenLanguage = language
        activeListenRetryCount = retryCount

        // Synchronously yield background FGS Recognizer so two mic clients never collide
        val serviceWasCapturing = VoiceForegroundService.yieldMicImmediately(appContext)
        val wasLocallyListening = recognizerListening
        if (wasLocallyListening) {
            runCatching { speechRecognizer?.cancel() }
            recognizerListening = false
        }

        val settleMs = when {
            serviceWasCapturing -> MIC_HANDOFF_SETTLE_MS
            wasLocallyListening -> 120L
            else -> 0L
        }

        val launchBlock = Runnable {
            pendingStartListenRunnable = null
            if (released.get() || listenSessionId.get() != sessionId) return@Runnable
            try {
                val preferOnDevice = !canUseNetworkStt || usingOnDeviceRecognizer
                val recognizer = ensureRecognizerOnMain(preferOnDevice)
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.bcp47)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.bcp47)
                    putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 6)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 2200L)
                }
                recognizerListening = true
                _voiceState.value = VoiceState.LISTENING
                armListenWatchdogOnMain(sessionId)
                recognizer.startListening(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start SpeechRecognizer", e)
                cancelListenWatchdogOnMain()
                recognizerListening = false
                destroyRecognizerOnMain()
                VoiceForegroundService.setManualMicGate(appContext, false)
                _voiceState.value = VoiceState.IDLE
                _voiceError.value = e.localizedMessage ?: "Unable to start microphone."
                activeListenErrorCallback?.invoke(SpeechRecognizer.ERROR_AUDIO)
            }
        }

        if (settleMs > 0L) {
            _voiceState.value = VoiceState.LISTENING
            pendingStartListenRunnable = launchBlock
            mainHandler.postDelayed(launchBlock, settleMs)
        } else {
            launchBlock.run()
        }
    }

    private fun armListenWatchdogOnMain(sessionId: Long) {
        cancelListenWatchdogOnMain()
        val watchdog = Runnable {
            if (!released.get() && recognizerListening && listenSessionId.get() == sessionId) {
                Log.w(TAG, "Manual SpeechRecognizer watchdog fired — resetting mic cleanly")
                val partial = _partialTranscript.value.trim()
                val cb = activeListenCallback
                val errCb = activeListenErrorCallback
                activeListenCallback = null
                activeListenErrorCallback = null
                destroyRecognizerOnMain()
                VoiceForegroundService.setManualMicGate(appContext, false)
                if (_voiceState.value == VoiceState.LISTENING) {
                    _voiceState.value = VoiceState.IDLE
                }
                if (partial.isNotBlank()) {
                    cb?.invoke(partial)
                } else {
                    errCb?.invoke(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                }
            }
        }
        listenWatchdogRunnable = watchdog
        mainHandler.postDelayed(watchdog, 15_000L)
    }

    private fun cancelListenWatchdogOnMain() {
        listenWatchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        listenWatchdogRunnable = null
    }

    private fun ensureRecognizerOnMain(preferOnDevice: Boolean = usingOnDeviceRecognizer): SpeechRecognizer {
        val existing = speechRecognizer
        if (existing != null && usingOnDeviceRecognizer == preferOnDevice) return existing
        if (existing != null) destroyRecognizerOnMain()

        val created = if (preferOnDevice &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
        ) {
            usingOnDeviceRecognizer = true
            SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
        } else {
            usingOnDeviceRecognizer = false
            SpeechRecognizer.createSpeechRecognizer(appContext)
        }

        return created.apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (released.get()) return
                    recognizerListening = true
                    _voiceState.value = VoiceState.LISTENING
                }

                override fun onBeginningOfSpeech() {
                    if (released.get()) return
                    recognizerListening = true
                    _voiceState.value = VoiceState.LISTENING
                }

                override fun onRmsChanged(rmsdB: Float) {
                    val clamped = rmsdB.coerceIn(0f, 12f)
                    val now = System.currentTimeMillis()
                    if (now - lastRmsEmitMs >= 75L && abs(clamped - _rmsDb.value) >= 0.5f) {
                        lastRmsEmitMs = now
                        _rmsDb.value = clamped
                    }
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    _rmsDb.value = 0f
                }

                override fun onError(error: Int) {
                    val currentSession = listenSessionId.get()
                    cancelListenWatchdogOnMain()
                    recognizerListening = false
                    _rmsDb.value = 0f

                    val isTransientBinderError = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                        error == SpeechRecognizer.ERROR_CLIENT ||
                        error == SpeechRecognizer.ERROR_AUDIO

                    val isNetworkError = error == SpeechRecognizer.ERROR_NETWORK ||
                        error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT

                    if (isTransientBinderError || isNetworkError) {
                        destroyRecognizerOnMain()
                    }

                    // Automatic silent recovery:
                    // 1) Network error on Android 13+ -> fail over to on-device SpeechRecognizer
                    // 2) Transient binder busy/audio error -> recreate & retry once cleanly
                    val savedResultCb = activeListenCallback
                    val savedErrorCb = activeListenErrorCallback
                    val savedLang = activeListenLanguage
                    val canFailoverOnDevice = isNetworkError &&
                        !usingOnDeviceRecognizer &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)

                    if ((isTransientBinderError || canFailoverOnDevice) &&
                        activeListenRetryCount < 1 &&
                        savedResultCb != null &&
                        !released.get() &&
                        listenSessionId.get() == currentSession
                    ) {
                        if (canFailoverOnDevice) {
                            usingOnDeviceRecognizer = true
                        }
                        Log.w(TAG, "SpeechRecognizer error=$error — auto-retrying (onDevice=$usingOnDeviceRecognizer)")
                        mainHandler.postDelayed({
                            if (!released.get() && listenSessionId.get() == currentSession) {
                                startListeningOnMain(
                                    language = savedLang,
                                    onErrorCallback = savedErrorCb,
                                    onFinalResult = savedResultCb,
                                    retryCount = 1
                                )
                            }
                        }, 240L)
                        return
                    }

                    if (_voiceState.value == VoiceState.LISTENING) {
                        _voiceState.value = VoiceState.IDLE
                    }
                    VoiceForegroundService.setManualMicGate(appContext, false)

                    val (displayMsg, showOfflineHint) = when (error) {
                        SpeechRecognizer.ERROR_AUDIO ->
                            "Microphone busy — check headset or tap mic again." to false
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                            "Microphone permission required." to false
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Network needed for speech recognition." to true
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                            "Didn't catch that. Tap mic or say Rider Bol." to false
                        else ->
                            "Voice listener paused (code $error). Tap mic to retry." to false
                    }
                    if (listenSessionId.get() == currentSession) {
                        _voiceError.value = displayMsg
                        if (showOfflineHint) {
                            _offlineSpeechPackHint.value =
                                "Offline tip: Open Android Settings → Google → Voice → Offline speech recognition and download ${savedLang.englishName} (${savedLang.nativeName})."
                        }
                        activeListenCallback = null
                        activeListenErrorCallback = null
                        savedErrorCb?.invoke(error)
                    }
                }

                override fun onResults(results: Bundle?) {
                    val currentSession = listenSessionId.get()
                    cancelListenWatchdogOnMain()
                    recognizerListening = false
                    _rmsDb.value = 0f
                    if (_voiceState.value == VoiceState.LISTENING) {
                        _voiceState.value = VoiceState.IDLE
                    }
                    VoiceForegroundService.setManualMicGate(appContext, false)

                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    val spoken = WakeWordMatcher.pickBestCandidate(matches, WakeWordMatcher.DEFAULT_WAKE_NAME)
                    _partialTranscript.value = spoken
                    if (listenSessionId.get() == currentSession) {
                        val cb = activeListenCallback
                        val errCb = activeListenErrorCallback
                        activeListenCallback = null
                        activeListenErrorCallback = null
                        if (spoken.isNotBlank()) {
                            cb?.invoke(spoken)
                        } else {
                            errCb?.invoke(SpeechRecognizer.ERROR_NO_MATCH)
                        }
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                        .trim()
                    if (partial.isNotBlank()) {
                        _partialTranscript.value = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            speechRecognizer = this
        }
    }

    private fun destroyRecognizerOnMain() {
        cancelListenWatchdogOnMain()
        recognizerListening = false
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    fun stopListening() {
        listenSessionId.incrementAndGet()
        mainHandler.post {
            pendingStartListenRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingStartListenRunnable = null
            cancelListenWatchdogOnMain()
            activeListenCallback = null
            activeListenErrorCallback = null
            if (recognizerListening) {
                runCatching { speechRecognizer?.cancel() }
                recognizerListening = false
            }
            VoiceForegroundService.setManualMicGate(appContext, false)
            _rmsDb.value = 0f
            if (_voiceState.value == VoiceState.LISTENING) {
                _voiceState.value = VoiceState.IDLE
            }
        }
    }

    fun clearError() {
        _voiceError.value = null
        _offlineSpeechPackHint.value = null
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        listenSessionId.incrementAndGet()
        completionCallbacks.clear()
        activeUtteranceId.set(null)

        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            pendingStartListenRunnable = null
            activeListenCallback = null
            activeListenErrorCallback = null
            destroyRecognizerOnMain()
        }

        workerHandler.removeCallbacksAndMessages(null)
        workerHandler.post {
            pendingSpeakAfterInit = null
            cancelWarmupTimeoutOnWorker()
            cancelTtsWatchdogOnWorker()
            abandonTtsAudioFocus()
            runCatching {
                tts?.stop()
                tts?.shutdown()
            }
            tts = null
            ttsReady = false
            ttsInitializing = false
            workerThread.quitSafely()
        }
    }

    companion object {
        /**
         * Strips markdown/formatting symbols and caps length so Android TTS engines
         * speak cleanly and never reject an utterance due to length limits.
         */
        fun sanitizeForTts(raw: String): String {
            return raw
                .replace(Regex("[*`#>_~]"), " ")
                .replace("•", ", ")
                .replace("·", ", ")
                .replace(Regex("\\s+"), " ")
                .replace(Regex("\\s+,"), ",")
                .trim()
                .take(MAX_TTS_CHAR_LENGTH)
        }

        /**
         * Computes a generous safety watchdog duration (3.8s to 18s) so TTS never locks
         * the voice pipeline if an OEM TTS binder drops `onDone()`.
         */
        fun estimateWatchdogTimeoutMs(cleanedText: String): Long {
            return (cleanedText.length * 95L + 2200L).coerceIn(3800L, 18000L)
        }
    }
}
