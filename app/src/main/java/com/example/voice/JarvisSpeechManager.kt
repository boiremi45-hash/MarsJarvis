package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.system.JarvisSystemBridge
import com.example.system.SilentSpeechAudioController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

private const val SPEECH_TAG = "JarvisSpeechManager"
private const val CODE_11_SERVER_DISCONNECTED = 11

enum class VoiceActivationState {
    IDLE,
    STANDBY_WAKE_WORD,
    LISTENING_COMMAND,
    SPEAKING
}

class JarvisSpeechManager(
    private val context: Context,
    private val onTranscript: (transcript: String, isContinuousMode: Boolean) -> Unit,
    private val onErrorMessage: (String) -> Unit,
    private val onTapListenNeedsRetry: (String) -> Unit = {}
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val confirmationHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false

    private var continuousEnabled = false
    private var isPushToTalkActive = false
    private var isTapSessionActive = false
    private var isTapRecognizerOpen = false
    private var isAwaitingTapRetry = false
    private var isConfirmationListenActive = false
    private var isFollowUpSessionActive = false
    private var tapRetryCount = 0
    private var tapSessionStartMs = 0L
    private var confirmationDurationMs = 10_000L
    private var followUpDurationMs = 5_000L
    private var activeListenWindowMs = 5_000L
    private var hasPartialOrSpeechThisTap = false

    private var pendingUtteranceId: String? = null
    private var pendingUtteranceCallback: (() -> Unit)? = null
    private var pendingUtteranceLockMic: Boolean = false
    private var pendingUtteranceWatchdog: Runnable? = null
    private var confirmationTimeoutRunnable: Runnable? = null
    private var followUpTimeoutRunnable: Runnable? = null
    private var activeListenTimeoutRunnable: Runnable? = null
    private var followUpTimeoutCallback: (() -> Unit)? = null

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

    val isActivelyCapturingTapSpeech: Boolean
        get() = isTapSessionActive && isTapRecognizerOpen && !isAwaitingTapRetry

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
                        mainHandler.post {
                            handleTtsComplete(utteranceId)
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post {
                            handleTtsComplete(utteranceId)
                        }
                    }
                })
                ttsReady = true
            }
        }
    }

    private fun handleTtsComplete(utteranceId: String? = null) {
        val cb = if (utteranceId == null || utteranceId == pendingUtteranceId) {
            val found = pendingUtteranceCallback
            val lockMic = pendingUtteranceLockMic
            clearPendingUtteranceCallback()
            if (found != null) {
                if (lockMic) {
                    JarvisSystemBridge.setManualListeningActive(true)
                }
                JarvisSystemBridge.setTtsSpeaking(false)
                found.invoke()
                return
            }
            null
        } else {
            null
        }
        if (cb == null) {
            JarvisSystemBridge.setTtsSpeaking(false)
            if (continuousEnabled && hasAudioPermission && !isConfirmationListenActive && !isFollowUpSessionActive && !isTapSessionActive) {
                scheduleRestartListening(delayMs = 350L)
            } else if (!isTapSessionActive && !isAwaitingTapRetry && !isConfirmationListenActive && !isFollowUpSessionActive) {
                _activationState.value = VoiceActivationState.IDLE
            }
        }
    }

    private fun clearPendingUtteranceCallback() {
        pendingUtteranceWatchdog?.let { confirmationHandler.removeCallbacks(it) }
        pendingUtteranceWatchdog = null
        pendingUtteranceId = null
        pendingUtteranceCallback = null
        pendingUtteranceLockMic = false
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
                isTapSessionActive = false
                isTapRecognizerOpen = false
                isAwaitingTapRetry = false
                startListeningInternal(isContinuous = true, createFresh = true)
            } else {
                isPushToTalkActive = false
                isTapSessionActive = false
                isTapRecognizerOpen = false
                isAwaitingTapRetry = false
                stopListeningInternal()
                _activationState.value = VoiceActivationState.IDLE
            }
        }
    }

    fun startPushToTalk(hasPermission: Boolean, playWakeChime: Boolean = true) {
        hasAudioPermission = hasPermission
        mainHandler.post {
            if (!hasPermission) {
                onErrorMessage("Grant microphone permission to activate voice listening.")
                return@post
            }
            if (!isRecognitionAvailable) {
                onErrorMessage("Speech recognition service unavailable on this device. Use typed command console.")
                return@post
            }

            mainHandler.removeCallbacksAndMessages(null)
            activeListenTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            activeListenTimeoutRunnable = null

            val wasTtsSpeaking = JarvisSystemBridge.ttsSpeaking.value || (textToSpeech?.isSpeaking == true)
            if (wasTtsSpeaking) {
                runCatching { textToSpeech?.stop() }
                JarvisSystemBridge.setTtsSpeaking(false)
            }

            isPushToTalkActive = true
            isTapSessionActive = true
            isConfirmationListenActive = false
            isFollowUpSessionActive = false
            confirmationTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            confirmationTimeoutRunnable = null
            followUpTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            followUpTimeoutRunnable = null
            followUpTimeoutCallback = null
            JarvisSystemBridge.setConversationModeActive(false)
            clearPendingUtteranceCallback()
            isTapRecognizerOpen = false
            isAwaitingTapRetry = false
            tapRetryCount = 0
            tapSessionStartMs = SystemClock.elapsedRealtime()
            activeListenWindowMs = 5_000L
            hasPartialOrSpeechThisTap = false
            _partialTranscript.value = ""
            _rmsLevel.value = 0f

            // Synchronously pause JarvisWakeService silent mic before creating a fresh recognizer
            JarvisSystemBridge.setManualListeningActive(true)
            // Switch Orb immediately from Green Face -> Yellow Listening Particle Ball
            _activationState.value = VoiceActivationState.LISTENING_COMMAND

            // Play ONE brief soft chime ONCE on trigger/tap (never in a loop)
            if (playWakeChime) {
                SilentSpeechAudioController.playWakeChimeOnce(context, isMuted)
            }

            // 5-second listening silence deadline -> cleanly return to Green Face IDLE if no speech
            val tapTimeoutTask = object : Runnable {
                override fun run() {
                    if (!isTapSessionActive || isFollowUpSessionActive || isConfirmationListenActive) return
                    val partial = _partialTranscript.value.trim()
                    if (partial.isNotBlank()) {
                        completeTapWithTranscript(partial)
                        return
                    }
                    if (hasPartialOrSpeechThisTap && isTapRecognizerOpen) {
                        confirmationHandler.postDelayed(this, 3_000L)
                        hasPartialOrSpeechThisTap = false
                        return
                    }
                    returnCleanlyToStandby()
                }
            }
            activeListenTimeoutRunnable = tapTimeoutTask
            confirmationHandler.postDelayed(tapTimeoutTask, activeListenWindowMs)

            // Completely destroy any old SpeechRecognizer instance first
            destroyRecognizerNow()

            val waitMs = if (wasTtsSpeaking) 300L else if (playWakeChime) 180L else 140L
            mainHandler.postDelayed({
                if (!isTapSessionActive) return@postDelayed
                startListeningInternal(isContinuous = false, createFresh = true)
            }, waitMs)
        }
    }

    /**
     * Opens a silent 5-second follow-up conversation window after Jarvis asks a question
     * or finishes a command, keeping the mic ready without requiring the wake word or orb tap.
     */
    fun startFollowUpConversationListening(
        hasPermission: Boolean,
        timeoutMs: Long = 5_000L,
        onTimeout: () -> Unit
    ) {
        hasAudioPermission = hasPermission
        mainHandler.post {
            mainHandler.removeCallbacksAndMessages(null)
            activeListenTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            activeListenTimeoutRunnable = null
            confirmationTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            confirmationTimeoutRunnable = null
            followUpTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            followUpTimeoutRunnable = null
            clearPendingUtteranceCallback()

            if (!hasPermission || !isRecognitionAvailable) {
                isFollowUpSessionActive = false
                isTapSessionActive = false
                isPushToTalkActive = false
                JarvisSystemBridge.setConversationModeActive(false)
                JarvisSystemBridge.setManualListeningActive(false)
                _activationState.value = VoiceActivationState.IDLE
                onTimeout()
                return@post
            }

            val wasTtsSpeaking = JarvisSystemBridge.ttsSpeaking.value || (textToSpeech?.isSpeaking == true)
            if (wasTtsSpeaking) {
                runCatching { textToSpeech?.stop() }
                JarvisSystemBridge.setTtsSpeaking(false)
            }

            isFollowUpSessionActive = true
            isConfirmationListenActive = false
            isPushToTalkActive = true
            isTapSessionActive = true
            isTapRecognizerOpen = false
            isAwaitingTapRetry = false
            tapRetryCount = 0
            followUpDurationMs = timeoutMs
            tapSessionStartMs = SystemClock.elapsedRealtime()
            hasPartialOrSpeechThisTap = false
            _partialTranscript.value = ""
            _rmsLevel.value = 0f
            followUpTimeoutCallback = onTimeout

            JarvisSystemBridge.setManualListeningActive(true)
            JarvisSystemBridge.setConversationModeActive(true)
            _activationState.value = VoiceActivationState.LISTENING_COMMAND

            val timeoutTask = object : Runnable {
                override fun run() {
                    if (!isFollowUpSessionActive) return
                    val partial = _partialTranscript.value.trim()
                    if (partial.isNotBlank()) {
                        completeTapWithTranscript(partial)
                        return
                    }
                    if (hasPartialOrSpeechThisTap && isTapRecognizerOpen) {
                        // Give user a short 3.5s grace window if they started talking near second 15
                        confirmationHandler.postDelayed(this, 3_500L)
                        hasPartialOrSpeechThisTap = false
                        return
                    }
                    val cb = followUpTimeoutCallback
                    finishFollowUpConversationListening()
                    cb?.invoke()
                }
            }
            followUpTimeoutRunnable = timeoutTask
            confirmationHandler.postDelayed(timeoutTask, timeoutMs)

            destroyRecognizerNow()
            val waitMs = if (wasTtsSpeaking) 280L else 180L
            mainHandler.postDelayed({
                if (!isFollowUpSessionActive) return@postDelayed
                startListeningInternal(isContinuous = false, createFresh = true)
            }, waitMs)
        }
    }

    fun finishFollowUpConversationListening() {
        mainHandler.post {
            activeListenTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            activeListenTimeoutRunnable = null
            followUpTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            followUpTimeoutRunnable = null
            followUpTimeoutCallback = null
            isFollowUpSessionActive = false
            isConfirmationListenActive = false
            isPushToTalkActive = false
            isTapSessionActive = false
            isTapRecognizerOpen = false
            isAwaitingTapRetry = false
            JarvisSystemBridge.setConversationModeActive(false)
            JarvisSystemBridge.setManualListeningActive(false)
            stopListeningInternal()
            if (_activationState.value != VoiceActivationState.SPEAKING) {
                _activationState.value = VoiceActivationState.IDLE
            }
        }
    }

    fun startVoiceConfirmationListening(
        hasPermission: Boolean,
        timeoutMs: Long = 10_000L,
        onTimeout: () -> Unit
    ) {
        hasAudioPermission = hasPermission
        mainHandler.post {
            mainHandler.removeCallbacksAndMessages(null)
            activeListenTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            activeListenTimeoutRunnable = null
            confirmationTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }

            val wasTtsSpeaking = JarvisSystemBridge.ttsSpeaking.value || (textToSpeech?.isSpeaking == true)
            if (wasTtsSpeaking) {
                runCatching { textToSpeech?.stop() }
                JarvisSystemBridge.setTtsSpeaking(false)
            }

            isConfirmationListenActive = true
            isPushToTalkActive = true
            isTapSessionActive = true
            isTapRecognizerOpen = false
            isAwaitingTapRetry = false
            tapRetryCount = 0
            confirmationDurationMs = timeoutMs
            tapSessionStartMs = SystemClock.elapsedRealtime()
            hasPartialOrSpeechThisTap = false
            _partialTranscript.value = ""
            _rmsLevel.value = 0f

            JarvisSystemBridge.setManualListeningActive(true)
            _activationState.value = VoiceActivationState.LISTENING_COMMAND

            val timeoutTask = Runnable {
                if (!isConfirmationListenActive) return@Runnable
                finishVoiceConfirmationListening()
                onTimeout()
            }
            confirmationTimeoutRunnable = timeoutTask
            confirmationHandler.postDelayed(timeoutTask, timeoutMs)

            destroyRecognizerNow()
            if (!hasPermission || !isRecognitionAvailable) {
                return@post
            }

            val waitMs = if (wasTtsSpeaking) 280L else 180L
            mainHandler.postDelayed({
                if (!isConfirmationListenActive) return@postDelayed
                startListeningInternal(isContinuous = false, createFresh = true)
            }, waitMs)
        }
    }

    fun finishVoiceConfirmationListening() {
        mainHandler.post {
            confirmationTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            confirmationTimeoutRunnable = null
            if (!isConfirmationListenActive && !isTapSessionActive) return@post
            isConfirmationListenActive = false
            isPushToTalkActive = false
            isTapSessionActive = false
            isTapRecognizerOpen = false
            isAwaitingTapRetry = false
            JarvisSystemBridge.setManualListeningActive(false)
            stopListeningInternal()
            if (_activationState.value != VoiceActivationState.SPEAKING) {
                _activationState.value = VoiceActivationState.IDLE
            }
        }
    }

    fun stopPushToTalk() {
        mainHandler.post {
            activeListenTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            activeListenTimeoutRunnable = null
            confirmationTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            confirmationTimeoutRunnable = null
            followUpTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            followUpTimeoutRunnable = null
            followUpTimeoutCallback = null
            isConfirmationListenActive = false
            isFollowUpSessionActive = false
            isPushToTalkActive = false
            isTapSessionActive = false
            isTapRecognizerOpen = false
            isAwaitingTapRetry = false
            JarvisSystemBridge.setConversationModeActive(false)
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
        clearPendingUtteranceCallback()
        if (isMuted || !ttsReady) {
            JarvisSystemBridge.setTtsSpeaking(false)
            return
        }
        mainHandler.post {
            if (continuousEnabled || isPushToTalkActive || isTapSessionActive || isAwaitingTapRetry || isConfirmationListenActive || isFollowUpSessionActive) {
                isConfirmationListenActive = false
                isFollowUpSessionActive = false
                confirmationTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
                confirmationTimeoutRunnable = null
                followUpTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
                followUpTimeoutRunnable = null
                followUpTimeoutCallback = null
                JarvisSystemBridge.setConversationModeActive(false)
                isPushToTalkActive = false
                isTapSessionActive = false
                isTapRecognizerOpen = false
                isAwaitingTapRetry = false
                JarvisSystemBridge.setManualListeningActive(false)
                stopListeningInternal()
            }
            SilentSpeechAudioController.ensureUnmutedNow(context)
            val utteranceId = UUID.randomUUID().toString()
            JarvisSystemBridge.setTtsSpeaking(true)
            _activationState.value = VoiceActivationState.SPEAKING
            textToSpeech?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        }
    }

    fun speakAndThen(
        text: String,
        lockManualMicAfter: Boolean = true,
        onComplete: () -> Unit
    ) {
        mainHandler.post {
            clearPendingUtteranceCallback()
            if (text.isBlank() || isMuted || !ttsReady) {
                if (lockManualMicAfter) {
                    JarvisSystemBridge.setManualListeningActive(true)
                }
                JarvisSystemBridge.setTtsSpeaking(false)
                onComplete()
                return@post
            }

            if (continuousEnabled || isPushToTalkActive || isTapSessionActive || isAwaitingTapRetry || isConfirmationListenActive || isFollowUpSessionActive) {
                isConfirmationListenActive = false
                isFollowUpSessionActive = false
                followUpTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
                followUpTimeoutRunnable = null
                followUpTimeoutCallback = null
                isPushToTalkActive = false
                isTapSessionActive = false
                isTapRecognizerOpen = false
                isAwaitingTapRetry = false
                stopListeningInternal()
            }
            if (lockManualMicAfter) {
                JarvisSystemBridge.setManualListeningActive(true)
            }
            SilentSpeechAudioController.ensureUnmutedNow(context)
            val utteranceId = UUID.randomUUID().toString()
            pendingUtteranceId = utteranceId
            pendingUtteranceCallback = onComplete
            pendingUtteranceLockMic = lockManualMicAfter

            val watchdogMs = (text.length * 90L).coerceIn(8_000L, 28_000L)
            val watchdog = Runnable {
                if (pendingUtteranceId == utteranceId) {
                    handleTtsComplete(utteranceId)
                }
            }
            pendingUtteranceWatchdog = watchdog
            confirmationHandler.postDelayed(watchdog, watchdogMs)

            JarvisSystemBridge.setTtsSpeaking(true)
            _activationState.value = VoiceActivationState.SPEAKING
            textToSpeech?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        }
    }

    private fun destroyRecognizerNow() {
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    private fun createFreshRecognizer(): SpeechRecognizer {
        destroyRecognizerNow()
        val created = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
        created.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (isTapSessionActive || isPushToTalkActive) {
                    isTapRecognizerOpen = true
                    _activationState.value = VoiceActivationState.LISTENING_COMMAND
                } else {
                    _activationState.value = VoiceActivationState.STANDBY_WAKE_WORD
                }
            }

            override fun onBeginningOfSpeech() {
                if (isTapSessionActive) {
                    hasPartialOrSpeechThisTap = true
                }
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
                val wasTapSession = isTapSessionActive || isPushToTalkActive
                isTapRecognizerOpen = false

                Log.w(SPEECH_TAG, "SpeechRecognizer onError code=$error tapSession=$wasTapSession retry=$tapRetryCount")

                if (wasTapSession) {
                    val salvagedPartial = _partialTranscript.value.trim()
                    if (salvagedPartial.isNotBlank() &&
                        (error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT || error == SpeechRecognizer.ERROR_NO_MATCH)
                    ) {
                        completeTapWithTranscript(salvagedPartial)
                        return
                    }

                    if (isConfirmationListenActive) {
                        val elapsedMs = SystemClock.elapsedRealtime() - tapSessionStartMs
                        if (elapsedMs < confirmationDurationMs - 400L) {
                            _partialTranscript.value = ""
                            destroyRecognizerNow()
                            JarvisSystemBridge.setManualListeningActive(true)
                            _activationState.value = VoiceActivationState.LISTENING_COMMAND
                            mainHandler.postDelayed({
                                if (isConfirmationListenActive) {
                                    startListeningInternal(isContinuous = false, createFresh = true)
                                }
                            }, 300L)
                        }
                        return
                    }

                    if (isFollowUpSessionActive) {
                        val elapsedMs = SystemClock.elapsedRealtime() - tapSessionStartMs
                        if (elapsedMs < followUpDurationMs - 450L) {
                            _partialTranscript.value = ""
                            destroyRecognizerNow()
                            JarvisSystemBridge.setManualListeningActive(true)
                            JarvisSystemBridge.setConversationModeActive(true)
                            _activationState.value = VoiceActivationState.LISTENING_COMMAND
                            mainHandler.postDelayed({
                                if (isFollowUpSessionActive) {
                                    startListeningInternal(isContinuous = false, createFresh = true)
                                }
                            }, 280L)
                        } else {
                            val cb = followUpTimeoutCallback
                            finishFollowUpConversationListening()
                            cb?.invoke()
                        }
                        return
                    }

                    // Silently retry ONCE after 500ms on error 11 / busy in the same tap session
                    val isTransientConnectError =
                        error == CODE_11_SERVER_DISCONNECTED || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                    if (isTransientConnectError && tapRetryCount < 1) {
                        tapRetryCount++
                        _partialTranscript.value = ""
                        destroyRecognizerNow()
                        isPushToTalkActive = true
                        isTapSessionActive = true
                        JarvisSystemBridge.setManualListeningActive(true)
                        _activationState.value = VoiceActivationState.LISTENING_COMMAND
                        mainHandler.postDelayed({
                            if (isTapSessionActive) {
                                startListeningInternal(isContinuous = false, createFresh = true)
                            }
                        }, 500L)
                        return
                    }

                    // Keep listening silently inside the 5-second window if user hasn't started talking yet
                    val elapsedMs = SystemClock.elapsedRealtime() - tapSessionStartMs
                    val isTimeoutOrNoMatch =
                        error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    if (isTimeoutOrNoMatch && !hasPartialOrSpeechThisTap && elapsedMs < 4_200L && tapRetryCount < 1) {
                        tapRetryCount++
                        _partialTranscript.value = ""
                        destroyRecognizerNow()
                        isPushToTalkActive = true
                        isTapSessionActive = true
                        JarvisSystemBridge.setManualListeningActive(true)
                        _activationState.value = VoiceActivationState.LISTENING_COMMAND
                        mainHandler.postDelayed({
                            if (isTapSessionActive) {
                                startListeningInternal(isContinuous = false, createFresh = true)
                            }
                        }, 250L)
                        return
                    }

                    // 5-second timeout or failure: silently return to Green Face IDLE standby
                    returnCleanlyToStandby()
                    return
                }

                // Non-tap continuous background mode
                _partialTranscript.value = ""
                isPushToTalkActive = false
                JarvisSystemBridge.setManualListeningActive(false)
                if (continuousEnabled && hasAudioPermission) {
                    val delay = if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 900L else 550L
                    scheduleRestartListening(delay)
                } else {
                    _activationState.value = VoiceActivationState.IDLE
                }
            }

            override fun onResults(results: Bundle?) {
                _rmsLevel.value = 0f
                val wasTapSession = isTapSessionActive || isPushToTalkActive
                isTapRecognizerOpen = false

                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val transcript = matches?.firstOrNull()?.trim().orEmpty()
                    .ifBlank { _partialTranscript.value.trim() }
                _partialTranscript.value = ""

                if (wasTapSession) {
                    if (transcript.isBlank()) {
                        val elapsedMs = SystemClock.elapsedRealtime() - tapSessionStartMs
                        if (isConfirmationListenActive && elapsedMs < confirmationDurationMs - 400L) {
                            destroyRecognizerNow()
                            _activationState.value = VoiceActivationState.LISTENING_COMMAND
                            mainHandler.postDelayed({
                                if (isConfirmationListenActive) {
                                    startListeningInternal(isContinuous = false, createFresh = true)
                                }
                            }, 280L)
                            return
                        }
                        if (isFollowUpSessionActive) {
                            if (elapsedMs < followUpDurationMs - 450L) {
                                destroyRecognizerNow()
                                _activationState.value = VoiceActivationState.LISTENING_COMMAND
                                mainHandler.postDelayed({
                                    if (isFollowUpSessionActive) {
                                        startListeningInternal(isContinuous = false, createFresh = true)
                                    }
                                }, 260L)
                            } else {
                                val cb = followUpTimeoutCallback
                                finishFollowUpConversationListening()
                                cb?.invoke()
                            }
                            return
                        }
                        if (elapsedMs < 4_200L && tapRetryCount < 1) {
                            tapRetryCount++
                            destroyRecognizerNow()
                            _activationState.value = VoiceActivationState.LISTENING_COMMAND
                            mainHandler.postDelayed({
                                if (isTapSessionActive) {
                                    startListeningInternal(isContinuous = false, createFresh = true)
                                }
                            }, 300L)
                            return
                        }
                        returnCleanlyToStandby()
                        return
                    }
                    completeTapWithTranscript(transcript)
                    return
                }

                val wasContinuous = continuousEnabled
                isPushToTalkActive = false
                JarvisSystemBridge.setManualListeningActive(false)
                if (transcript.isNotBlank()) {
                    onTranscript(transcript, wasContinuous)
                }
                if (continuousEnabled && hasAudioPermission && _activationState.value != VoiceActivationState.SPEAKING) {
                    scheduleRestartListening(450L)
                } else if (_activationState.value != VoiceActivationState.SPEAKING) {
                    _activationState.value = VoiceActivationState.IDLE
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (partial.isNotBlank()) {
                    if (isTapSessionActive) {
                        hasPartialOrSpeechThisTap = true
                    }
                    _partialTranscript.value = partial
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        speechRecognizer = created
        return created
    }

    private fun completeTapWithTranscript(transcript: String) {
        val wasConfirmation = isConfirmationListenActive
        activeListenTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
        activeListenTimeoutRunnable = null
        followUpTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
        followUpTimeoutRunnable = null
        followUpTimeoutCallback = null
        isFollowUpSessionActive = false
        JarvisSystemBridge.setConversationModeActive(false)
        if (!wasConfirmation) {
            isTapSessionActive = false
            isPushToTalkActive = false
            JarvisSystemBridge.setManualListeningActive(false)
            _activationState.value = VoiceActivationState.IDLE
        } else {
            isTapRecognizerOpen = false
        }
        isTapRecognizerOpen = false
        isAwaitingTapRetry = false
        _partialTranscript.value = ""
        onTranscript(transcript, false)
    }

    fun rearmConfirmationListeningIfActive() {
        mainHandler.post {
            if (!isConfirmationListenActive || !hasAudioPermission || !isRecognitionAvailable) return@post
            val elapsedMs = SystemClock.elapsedRealtime() - tapSessionStartMs
            if (elapsedMs < confirmationDurationMs - 400L) {
                destroyRecognizerNow()
                _activationState.value = VoiceActivationState.LISTENING_COMMAND
                mainHandler.postDelayed({
                    if (isConfirmationListenActive) {
                        startListeningInternal(isContinuous = false, createFresh = true)
                    }
                }, 250L)
            }
        }
    }

    private fun returnCleanlyToStandby() {
        activeListenTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
        activeListenTimeoutRunnable = null
        confirmationTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
        confirmationTimeoutRunnable = null
        destroyRecognizerNow()
        _partialTranscript.value = ""
        _rmsLevel.value = 0f
        isTapSessionActive = false
        isPushToTalkActive = false
        isTapRecognizerOpen = false
        isAwaitingTapRetry = false
        isConfirmationListenActive = false
        JarvisSystemBridge.setManualListeningActive(false)
        _activationState.value = VoiceActivationState.IDLE
        onTapListenNeedsRetry("")
    }

    private fun startListeningInternal(isContinuous: Boolean, createFresh: Boolean) {
        mainHandler.removeCallbacksAndMessages(null)
        runCatching {
            SilentSpeechAudioController.muteBriefly(context, durationMs = 480L)
            val recognizer = if (createFresh || speechRecognizer == null) {
                createFreshRecognizer()
            } else {
                speechRecognizer!!.also { it.cancel() }
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                if (isContinuous) {
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 20_000L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 8_000L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 6_000L)
                } else {
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 5_000L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 5_000L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4_000L)
                }
            }
            _activationState.value = if (isContinuous) {
                VoiceActivationState.STANDBY_WAKE_WORD
            } else {
                VoiceActivationState.LISTENING_COMMAND
            }
            isTapRecognizerOpen = !isContinuous
            recognizer.startListening(intent)
        }.onFailure { err ->
            Log.e(SPEECH_TAG, "Unable to start SpeechRecognizer: ${err.message}")
            if (isTapSessionActive) {
                returnCleanlyToStandby()
            } else {
                _activationState.value = VoiceActivationState.IDLE
                onErrorMessage("Unable to start microphone recognizer.")
            }
        }
    }

    private fun stopListeningInternal() {
        mainHandler.removeCallbacksAndMessages(null)
        _rmsLevel.value = 0f
        _partialTranscript.value = ""
        destroyRecognizerNow()
    }

    private fun scheduleRestartListening(delayMs: Long) {
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({
            if (continuousEnabled && hasAudioPermission &&
                !isTapSessionActive && _activationState.value != VoiceActivationState.SPEAKING
            ) {
                startListeningInternal(isContinuous = true, createFresh = false)
            }
        }, delayMs)
    }

    fun destroy() {
        mainHandler.removeCallbacksAndMessages(null)
        confirmationHandler.removeCallbacksAndMessages(null)
        clearPendingUtteranceCallback()
        SilentSpeechAudioController.ensureUnmutedNow(context)
        destroyRecognizerNow()
        runCatching {
            textToSpeech?.stop()
            textToSpeech?.shutdown()
        }
        textToSpeech = null
    }
}
