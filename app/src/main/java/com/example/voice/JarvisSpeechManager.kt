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
import com.example.system.JarvisSystemBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

enum class VoiceActivationState {
    IDLE,
    STANDBY_WAKE_WORD,
    LISTENING_COMMAND,
    SPEAKING
}

class JarvisSpeechManager(
    private val context: Context,
    private val onTranscript: (transcript: String, isContinuousMode: Boolean) -> Unit,
    private val onErrorMessage: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false

    private var continuousEnabled = false
    private var isPushToTalkActive = false
    private var isMuted = false
    private var currentSpeechRate = 1.05f
    private var currentSpeechPitch = 0.95f
    private var hasAudioPermission = false

    private val _activationState = MutableStateFlow(VoiceActivationState.IDLE)
    val activationState: StateFlow<VoiceActivationState> = _activationState.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    val isRecognitionAvailable: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(context)

    init {
        initTts()
    }

    private fun initTts() {
        textToSpeech = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                textToSpeech?.language = Locale.US
                textToSpeech?.setSpeechRate(currentSpeechRate)
                textToSpeech?.setPitch(currentSpeechPitch)
                textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        JarvisSystemBridge.setTtsSpeaking(true)
                        mainHandler.post {
                            _activationState.value = VoiceActivationState.SPEAKING
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        JarvisSystemBridge.setTtsSpeaking(false)
                        mainHandler.post {
                            handleTtsComplete()
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        JarvisSystemBridge.setTtsSpeaking(false)
                        mainHandler.post {
                            handleTtsComplete()
                        }
                    }
                })
                ttsReady = true
            }
        }
    }

    private fun handleTtsComplete() {
        JarvisSystemBridge.setTtsSpeaking(false)
        if (continuousEnabled && hasAudioPermission) {
            scheduleRestartListening(delayMs = 350L)
        } else {
            _activationState.value = VoiceActivationState.IDLE
        }
    }

    fun updateVoicePreferences(
        muted: Boolean,
        speechRate: Float,
        speechPitch: Float,
        hasPermission: Boolean
    ) {
        isMuted = muted
        currentSpeechRate = speechRate
        currentSpeechPitch = speechPitch
        hasAudioPermission = hasPermission
        textToSpeech?.setSpeechRate(speechRate)
        textToSpeech?.setPitch(speechPitch)
        if (muted) {
            textToSpeech?.stop()
            if (_activationState.value == VoiceActivationState.SPEAKING) {
                handleTtsComplete()
            }
        }
    }

    fun setContinuousListening(enabled: Boolean, hasPermission: Boolean) {
        hasAudioPermission = hasPermission
        continuousEnabled = enabled
        mainHandler.post {
            if (enabled) {
                if (!hasPermission) {
                    onErrorMessage("Microphone permission is required for continuous listening.")
                    continuousEnabled = false
                    _activationState.value = VoiceActivationState.IDLE
                    return@post
                }
                if (!isRecognitionAvailable) {
                    onErrorMessage("On-device speech recognition service is unavailable; use the command input bar.")
                    continuousEnabled = false
                    _activationState.value = VoiceActivationState.IDLE
                    return@post
                }
                isPushToTalkActive = false
                startListeningInternal(isContinuous = true)
            } else {
                isPushToTalkActive = false
                stopListeningInternal()
                _activationState.value = VoiceActivationState.IDLE
            }
        }
    }

    fun startPushToTalk(hasPermission: Boolean) {
        hasAudioPermission = hasPermission
        mainHandler.post {
            if (!hasPermission) {
                onErrorMessage("Grant microphone permission to activate Push-to-Talk.")
                return@post
            }
            if (!isRecognitionAvailable) {
                onErrorMessage("Speech recognition service unavailable on this device. Use typed command console.")
                return@post
            }
            textToSpeech?.stop()
            JarvisSystemBridge.setTtsSpeaking(false)
            isPushToTalkActive = true
            JarvisSystemBridge.setManualListeningActive(true)
            startListeningInternal(isContinuous = false)
        }
    }

    fun stopPushToTalk() {
        mainHandler.post {
            isPushToTalkActive = false
            JarvisSystemBridge.setManualListeningActive(false)
            stopListeningInternal()
            if (continuousEnabled && hasAudioPermission) {
                scheduleRestartListening(300L)
            } else {
                _activationState.value = VoiceActivationState.IDLE
            }
        }
    }

    fun speak(text: String) {
        if (text.isBlank()) return
        if (isMuted || !ttsReady) {
            JarvisSystemBridge.setTtsSpeaking(false)
            return
        }
        mainHandler.post {
            if (continuousEnabled || isPushToTalkActive) {
                stopListeningInternal()
            }
            val utteranceId = UUID.randomUUID().toString()
            JarvisSystemBridge.setTtsSpeaking(true)
            _activationState.value = VoiceActivationState.SPEAKING
            textToSpeech?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        }
    }

    private fun ensureRecognizer(): SpeechRecognizer {
        val existing = speechRecognizer
        if (existing != null) return existing
        val created = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
        created.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _activationState.value = if (isPushToTalkActive) {
                    VoiceActivationState.LISTENING_COMMAND
                } else {
                    VoiceActivationState.STANDBY_WAKE_WORD
                }
            }

            override fun onBeginningOfSpeech() {
                _activationState.value = VoiceActivationState.LISTENING_COMMAND
            }

            override fun onRmsChanged(rmsdB: Float) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                _rmsLevel.value = normalized
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                _rmsLevel.value = 0f
            }

            override fun onError(error: Int) {
                _rmsLevel.value = 0f
                _partialTranscript.value = ""
                val wasPushToTalk = isPushToTalkActive
                isPushToTalkActive = false
                JarvisSystemBridge.setManualListeningActive(false)

                if (wasPushToTalk && error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    onErrorMessage("Speech capture interrupted (code $error). You can type commands below.")
                }

                if (continuousEnabled && hasAudioPermission) {
                    val delay = if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 900L else 450L
                    scheduleRestartListening(delay)
                } else {
                    _activationState.value = VoiceActivationState.IDLE
                }
            }

            override fun onResults(results: Bundle?) {
                _rmsLevel.value = 0f
                _partialTranscript.value = ""
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val transcript = matches?.firstOrNull()?.trim().orEmpty()
                val wasContinuous = !isPushToTalkActive && continuousEnabled
                isPushToTalkActive = false
                JarvisSystemBridge.setManualListeningActive(false)

                if (transcript.isNotBlank()) {
                    onTranscript(transcript, wasContinuous)
                }

                if (continuousEnabled && hasAudioPermission && _activationState.value != VoiceActivationState.SPEAKING) {
                    scheduleRestartListening(400L)
                } else if (_activationState.value != VoiceActivationState.SPEAKING) {
                    _activationState.value = VoiceActivationState.IDLE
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

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        speechRecognizer = created
        return created
    }

    private fun startListeningInternal(isContinuous: Boolean) {
        mainHandler.removeCallbacksAndMessages(null)
        runCatching {
            val recognizer = ensureRecognizer()
            recognizer.cancel()
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            _activationState.value = if (isContinuous) {
                VoiceActivationState.STANDBY_WAKE_WORD
            } else {
                VoiceActivationState.LISTENING_COMMAND
            }
            recognizer.startListening(intent)
        }.onFailure {
            _activationState.value = VoiceActivationState.IDLE
            onErrorMessage("Unable to start microphone recognizer.")
        }
    }

    private fun stopListeningInternal() {
        mainHandler.removeCallbacksAndMessages(null)
        _rmsLevel.value = 0f
        _partialTranscript.value = ""
        runCatching {
            speechRecognizer?.cancel()
        }
    }

    private fun scheduleRestartListening(delayMs: Long) {
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({
            if (continuousEnabled && hasAudioPermission && _activationState.value != VoiceActivationState.SPEAKING) {
                startListeningInternal(isContinuous = true)
            }
        }, delayMs)
    }

    fun destroy() {
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
        runCatching {
            textToSpeech?.stop()
            textToSpeech?.shutdown()
        }
        textToSpeech = null
    }
}
