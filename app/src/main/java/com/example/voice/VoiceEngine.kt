package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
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

private const val TAG = "RiderVoiceEngine"

enum class VoiceState {
    IDLE,
    LISTENING,
    SPEAKING
}

class VoiceEngine(private val context: Context) {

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
    private val completionCallbacks = ConcurrentHashMap<String, () -> Unit>()

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var currentLanguage: RiderLanguage = RiderLanguage.KANNADA

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                applyLanguageToTts(currentLanguage)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _voiceState.value = VoiceState.SPEAKING
                    }

                    override fun onDone(utteranceId: String?) {
                        if (_voiceState.value == VoiceState.SPEAKING) {
                            _voiceState.value = VoiceState.IDLE
                        }
                        val cb = utteranceId?.let { completionCallbacks.remove(it) }
                        if (cb != null) {
                            mainHandler.post { cb() }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (_voiceState.value == VoiceState.SPEAKING) {
                            _voiceState.value = VoiceState.IDLE
                        }
                        val cb = utteranceId?.let { completionCallbacks.remove(it) }
                        if (cb != null) {
                            mainHandler.post { cb() }
                        }
                    }
                })
            } else {
                Log.w(TAG, "TextToSpeech initialization failed with status $status")
            }
        }
    }

    fun setLanguage(language: RiderLanguage) {
        currentLanguage = language
        if (ttsReady) {
            applyLanguageToTts(language)
        }
    }

    /**
     * Returns true if the requested language's voice is installed and ready on this phone.
     * If missing, sets [missingTtsLanguage] so the UI can guide the rider to install it.
     */
    private fun applyLanguageToTts(language: RiderLanguage): Boolean {
        val result = tts?.setLanguage(language.toLocale())
            ?: TextToSpeech.LANG_NOT_SUPPORTED
        return if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            Log.w(TAG, "TTS voice data missing for ${language.bcp47}")
            _missingTtsLanguage.value = language
            tts?.setLanguage(RiderLanguage.ENGLISH.toLocale())
            tts?.setSpeechRate(1.0f)
            false
        } else {
            _missingTtsLanguage.value = null
            tts?.setSpeechRate(1.02f)
            true
        }
    }

    fun previewGreetingIfInstalled(language: RiderLanguage): Boolean {
        currentLanguage = language
        if (!ttsReady) {
            _missingTtsLanguage.value = language
            return false
        }
        val installed = applyLanguageToTts(language)
        if (!installed) {
            // Skip preview gracefully when that language voice is not installed on the phone.
            return false
        }
        speak(language.greeting, language)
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

    fun speak(
        text: String,
        language: RiderLanguage = currentLanguage,
        onDone: (() -> Unit)? = null
    ) {
        if (text.isBlank()) {
            onDone?.let { mainHandler.post(it) }
            return
        }
        stopListening()
        if (!ttsReady) {
            _voiceError.value = "Text-to-Speech engine is initializing."
            onDone?.let { mainHandler.postDelayed(it, 600L) }
            return
        }
        applyLanguageToTts(language)
        _voiceError.value = null
        val utteranceId = UUID.randomUUID().toString()
        if (onDone != null) {
            completionCallbacks[utteranceId] = onDone
        }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    fun stopSpeaking() {
        completionCallbacks.clear()
        tts?.stop()
        if (_voiceState.value == VoiceState.SPEAKING) {
            _voiceState.value = VoiceState.IDLE
        }
    }

    fun startListening(
        language: RiderLanguage,
        onFinalResult: (String) -> Unit
    ) {
        currentLanguage = language
        stopSpeaking()
        _voiceError.value = null
        _offlineSpeechPackHint.value = null
        _partialTranscript.value = ""

        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            val msg = "Voice recognition is unavailable on this phone. Tap the big action buttons or install Google Speech Services."
            _voiceError.value = msg
            _offlineSpeechPackHint.value = "Tip: Install offline ${language.englishName} pack in Android Settings → System → Languages → Speech."
            speak("Voice recognition is not available right now. Please use the buttons when safe.", language)
            _voiceState.value = VoiceState.IDLE
            return
        }

        try {
            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _voiceState.value = VoiceState.LISTENING
                    }

                    override fun onBeginningOfSpeech() {
                        _voiceState.value = VoiceState.LISTENING
                    }

                    override fun onRmsChanged(rmsdB: Float) {
                        _rmsDb.value = rmsdB.coerceIn(0f, 12f)
                    }

                    override fun onBufferReceived(buffer: ByteArray?) = Unit

                    override fun onEndOfSpeech() {
                        _rmsDb.value = 0f
                    }

                    override fun onError(error: Int) {
                        _rmsDb.value = 0f
                        _voiceState.value = VoiceState.IDLE
                        val (displayMsg, spokenMsg, showOfflineHint) = when (error) {
                            SpeechRecognizer.ERROR_AUDIO -> Triple(
                                "Microphone audio error — check helmet headset connection.",
                                "Microphone audio error. Check your headset.",
                                false
                            )
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> Triple(
                                "Microphone permission required.",
                                "Please allow microphone permission.",
                                false
                            )
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> Triple(
                                "Network needed for speech recognition.",
                                "Network needed to hear you. Download the offline language pack in phone speech settings.",
                                true
                            )
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Triple(
                                "No speech heard over road noise. Tap orb, headset, or volume key and speak clearly.",
                                "I didn't hear that. Press your headset or volume key and try again.",
                                true
                            )
                            else -> Triple(
                                "Voice recognition interrupted (code $error).",
                                "Voice listener paused. Try again when ready.",
                                true
                            )
                        }
                        _voiceError.value = displayMsg
                        if (showOfflineHint) {
                            _offlineSpeechPackHint.value =
                                "Offline tip: Open Android Settings → Google → Voice → Offline speech recognition and download ${language.englishName} (${language.nativeName})."
                        }
                        speak(spokenMsg, language)
                    }

                    override fun onResults(results: Bundle?) {
                        _rmsDb.value = 0f
                        _voiceState.value = VoiceState.IDLE
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val spoken = matches?.firstOrNull().orEmpty().trim()
                        _partialTranscript.value = spoken
                        if (spoken.isNotBlank()) {
                            onFinalResult(spoken)
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            .orEmpty()
                        if (partial.isNotBlank()) {
                            _partialTranscript.value = partial
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.bcp47)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.bcp47)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            _voiceState.value = VoiceState.LISTENING
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start SpeechRecognizer", e)
            _voiceState.value = VoiceState.IDLE
            _voiceError.value = e.localizedMessage ?: "Unable to start microphone."
        }
    }

    fun stopListening() {
        runCatching { speechRecognizer?.stopListening() }
        _rmsDb.value = 0f
        if (_voiceState.value == VoiceState.LISTENING) {
            _voiceState.value = VoiceState.IDLE
        }
    }

    fun clearError() {
        _voiceError.value = null
        _offlineSpeechPackHint.value = null
    }

    fun release() {
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
    }
}
