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
import android.speech.tts.Voice
import android.util.Log
import com.example.data.model.AssistantVoicePersona
import com.example.system.JarvisSystemBridge
import com.example.system.SilentSpeechAudioController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

private const val SPEECH_TAG = "JarvisSpeechManager"
private const val CODE_11_SERVER_DISCONNECTED = 11
private const val WARMUP_UTTERANCE_ID = "mars_tts_warmup_silent"

enum class VoiceActivationState {
    IDLE,
    STANDBY_WAKE_WORD,
    LISTENING_COMMAND,
    SPEAKING
}

data class TtsVoiceOption(
    val name: String,
    val displayLabel: String,
    val localeTag: String,
    val isHighQuality: Boolean,
    val requiresNetwork: Boolean,
    val qualityScore: Int = 0
)

/**
 * Pure JVM-testable selector that prefers high-quality en-NG / en-US English voices
 * and ensures Mars (deep male) and Luna (soft female) receive distinct voices when available.
 */
object TtsVoiceSelector {
    private val maleHints = listOf(
        "male", "#male", "-m-", "_m_", "en-us-x-tpd", "en-us-x-iom", "en-us-x-iol",
        "en-us-x-iob", "en-ng-x-tfb", "en-gb-x-gbb", "en-gb-x-gbd", "en-gb-x-rjs",
        "david", "daniel", "alex", "guy", "andrew", "brian", "christopher", "arthur", "man"
    )
    private val femaleHints = listOf(
        "female", "#female", "-f-", "_f_", "en-us-x-tpf", "en-us-x-iog", "en-us-x-sfg",
        "en-us-x-sfh", "en-us-x-sfb", "en-ng-x-tfn", "en-gb-x-gba", "en-gb-x-gbc",
        "samantha", "aria", "jenny", "emma", "ava", "zoe", "victoria", "karen", "serena", "woman"
    )

    fun pickDistinctVoiceNames(
        options: List<TtsVoiceOption>,
        preferredMars: String = "",
        preferredLuna: String = "",
        offlineOnly: Boolean = false
    ): Pair<String?, String?> {
        if (options.isEmpty()) return null to null
        val pool = if (offlineOnly) {
            options.filter { !it.requiresNetwork }.ifEmpty { options }
        } else {
            options
        }

        val chosenMars = preferredMars.trim()
            .takeIf { it.isNotEmpty() }
            ?.let { pref -> pool.firstOrNull { it.name == pref }?.name }
            ?: pool.maxByOrNull { scoreFor(it, isMars = true) }?.name

        val explicitLuna = preferredLuna.trim()
            .takeIf { it.isNotEmpty() }
            ?.let { pref -> pool.firstOrNull { it.name == pref }?.name }

        val chosenLuna = when {
            explicitLuna != null -> explicitLuna
            pool.size >= 2 -> pool
                .filter { it.name != chosenMars }
                .maxByOrNull { scoreFor(it, isMars = false) }
                ?.name
            else -> pool.first().name
        }

        return chosenMars to chosenLuna
    }

    fun sortForPicker(options: List<TtsVoiceOption>): List<TtsVoiceOption> {
        return options.sortedWith(
            compareByDescending<TtsVoiceOption> { localeRank(it.localeTag) }
                .thenByDescending { it.isHighQuality }
                .thenByDescending { it.qualityScore }
                .thenBy { it.requiresNetwork }
                .thenBy { it.displayLabel.lowercase() }
        )
    }

    private fun localeRank(tag: String): Int {
        val norm = tag.replace('_', '-').lowercase()
        return when {
            norm == "en-ng" || norm.startsWith("en-ng-") -> 40
            norm == "en-us" || norm.startsWith("en-us-") -> 32
            norm == "en-gb" || norm.startsWith("en-gb-") -> 22
            norm == "en" || norm.startsWith("en-") -> 12
            else -> 0
        }
    }

    private fun scoreFor(option: TtsVoiceOption, isMars: Boolean): Int {
        val lower = "${option.name} ${option.displayLabel}".lowercase()
        var score = localeRank(option.localeTag) * 2
        if (option.isHighQuality) score += 35
        score += (option.qualityScore / 40).coerceIn(0, 20)
        if (!option.requiresNetwork) score += 4

        val hasMale = maleHints.any { lower.contains(it) } && !lower.contains("female")
        val hasFemale = femaleHints.any { lower.contains(it) }
        if (isMars) {
            if (hasMale) score += 28
            if (hasFemale) score -= 24
        } else {
            if (hasFemale) score += 28
            if (hasMale) score -= 24
        }
        return score
    }
}

/**
 * Pure JVM-testable turn-taking helper enforcing a true 1.5s silence window,
 * RMS voice-active gating, hold-to-talk protection, overlap-free segment merging,
 * and immediate "Wait" / "Hold on" pause detection.
 */
object VoiceTurnGateHelper {
    const val SILENCE_COMMIT_DELAY_MS: Long = 1_500L
    const val VOICE_ACTIVE_RMS_THRESHOLD: Float = 0.28f
    const val PAUSE_EXTEND_LISTEN_MS: Long = 12_000L
    const val HOLD_RELEASE_FLUSH_MS: Long = 450L

    private val whitespaceRegex = Regex("\\s+")
    private val nonWordRegex = Regex("[^a-z0-9\\s']")

    private val pausePhrases = setOf(
        "wait",
        "wait a second",
        "wait a sec",
        "wait a minute",
        "wait a moment",
        "wait up",
        "wait please",
        "please wait",
        "hold on",
        "hold on a second",
        "hold on a sec",
        "hold on a minute",
        "hold on a moment",
        "hold on please",
        "please hold on",
        "one second",
        "one sec",
        "one moment",
        "just a second",
        "just a sec",
        "just a moment",
        "give me a second",
        "give me a sec",
        "give me a moment",
        "hang on",
        "pause"
    )

    fun shouldCommitSpeechTurn(
        accumulatedText: String,
        lastSpeechActivityMs: Long,
        nowMs: Long,
        currentNormalizedRms: Float,
        isHoldToTalkHeld: Boolean,
        silenceDelayMs: Long = SILENCE_COMMIT_DELAY_MS,
        voiceRmsThreshold: Float = VOICE_ACTIVE_RMS_THRESHOLD
    ): Boolean {
        if (accumulatedText.isBlank()) return false
        if (isHoldToTalkHeld) return false
        if (currentNormalizedRms >= voiceRmsThreshold) return false
        return (nowMs - lastSpeechActivityMs) >= silenceDelayMs
    }

    fun mergeSpeechSegments(existing: String, incoming: String): String {
        val left = whitespaceRegex.replace(existing.trim(), " ").trim()
        val right = whitespaceRegex.replace(incoming.trim(), " ").trim()
        if (left.isEmpty()) return right
        if (right.isEmpty()) return left

        val leftLower = left.lowercase(Locale.US)
        val rightLower = right.lowercase(Locale.US)
        if (rightLower == leftLower) {
            return if (right.count { it.isUpperCase() } > left.count { it.isUpperCase() }) right else left
        }
        if (rightLower.startsWith("$leftLower ")) return right
        if (leftLower.endsWith(" $rightLower")) return left

        val leftWords = left.split(' ')
        val rightWords = right.split(' ')
        val maxOverlap = minOf(leftWords.size, rightWords.size)
        var overlap = 0
        for (k in maxOverlap downTo 1) {
            var allMatch = true
            for (i in 0 until k) {
                if (!leftWords[leftWords.size - k + i].equals(rightWords[i], ignoreCase = true)) {
                    allMatch = false
                    break
                }
            }
            if (allMatch) {
                overlap = k
                break
            }
        }
        val tail = rightWords.drop(overlap)
        return if (tail.isEmpty()) left else "$left ${tail.joinToString(" ")}"
    }

    fun isPauseHoldOnPhrase(rawInput: String, wakeWord: String = "tony"): Boolean {
        var clean = rawInput.trim().lowercase(Locale.US)
        if (clean.isEmpty()) return false
        if (JarvisCommandProcessor.containsAnyWakeTrigger(clean, wakeWord)) {
            clean = JarvisCommandProcessor.stripAnyWakeTrigger(clean, wakeWord).lowercase(Locale.US)
        }
        clean = whitespaceRegex.replace(nonWordRegex.replace(clean, " "), " ").trim()
        return clean in pausePhrases
    }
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

    // Software 1.5s silence gate + manual hold-to-talk state (timers scheduled on confirmationHandler)
    @Volatile
    private var isHoldToTalkHeld = false
    private var awaitingHoldReleaseFlush = false
    private var accumulatedUtterance = ""
    private var currentRecognizerPartial = ""
    @Volatile
    private var lastSpeechActivityMs = 0L
    @Volatile
    private var currentNormalizedRms = 0f
    private var lastSilenceRescheduleMs = 0L
    private var silenceCommitRunnable: Runnable? = null
    private var holdReleaseFlushRunnable: Runnable? = null

    // Chunked TTS session state (ZERO speaking timeout / watchdog — always waits for final onDone)
    @Volatile
    private var isSpeakingSessionActive = false
    @Volatile
    private var isStreamingSpeechOpen = false
    private var streamChunksQueued = 0
    private var activeSpeechSessionId: String? = null
    private val activeSpeechChunkIds = LinkedHashSet<String>()
    private var activeSessionOrderedIds: MutableList<String> = mutableListOf()
    private var activeChunkTextById: MutableMap<String, String> = mutableMapOf()
    private var activeFinalUtteranceId: String? = null
    private var activeSessionPersona: AssistantVoicePersona = AssistantVoicePersona.MARS
    private var activeVoiceRequiresNetwork: Boolean = false
    private var activeSessionRetriedOffline: Boolean = false
    private var pendingUtteranceCallback: (() -> Unit)? = null
    private var pendingUtteranceLockMic: Boolean = false

    private var confirmationTimeoutRunnable: Runnable? = null
    private var followUpTimeoutRunnable: Runnable? = null
    private var activeListenTimeoutRunnable: Runnable? = null
    private var followUpTimeoutCallback: (() -> Unit)? = null

    @Volatile
    private var isMuted = false
    @Volatile
    private var currentSpeechRate = 0.95f
    @Volatile
    private var currentSpeechPitch = 1.0f
    @Volatile
    private var activeVoicePersona = AssistantVoicePersona.MARS
    @Volatile
    private var preferredMarsVoiceName = ""
    @Volatile
    private var preferredLunaVoiceName = ""
    @Volatile
    private var hasAudioPermission = false
    private var installedVoicesByName: Map<String, Voice> = emptyMap()

    private var lastAppliedVoicePersona: AssistantVoicePersona? = null
    private var lastAppliedVoiceName: String? = null
    private var lastAppliedSpeechRate: Float = Float.NaN
    private var lastAppliedSpeechPitch: Float = Float.NaN
    private var lastAppliedOfflineOnly: Boolean = false

    private val _activationState = MutableStateFlow(VoiceActivationState.IDLE)
    val activationState: StateFlow<VoiceActivationState> = _activationState.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    private val _isHoldToTalkActive = MutableStateFlow(false)
    val isHoldToTalkActive: StateFlow<Boolean> = _isHoldToTalkActive.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<TtsVoiceOption>>(emptyList())
    val availableVoices: StateFlow<List<TtsVoiceOption>> = _availableVoices.asStateFlow()

    val isRecognitionAvailable: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(context)

    val isActivelyCapturingTapSpeech: Boolean
        get() = isTapSessionActive && (isTapRecognizerOpen || silenceCommitRunnable != null) && !isAwaitingTapRetry

    init {
        initTts()
    }

    private fun initTts() {
        textToSpeech = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                textToSpeech?.language = Locale.US
                textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        mainHandler.post {
                            if (utteranceId == null || utteranceId !in activeSpeechChunkIds) return@post
                            isSpeakingSessionActive = true
                            JarvisSystemBridge.setTtsSpeaking(true)
                            _activationState.value = VoiceActivationState.SPEAKING
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        mainHandler.post {
                            handleTtsChunkDone(utteranceId)
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post {
                            handleTtsChunkError(utteranceId, TextToSpeech.ERROR)
                        }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        mainHandler.post {
                            handleTtsChunkError(utteranceId, errorCode)
                        }
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        mainHandler.post {
                            if (utteranceId != null && utteranceId in activeSpeechChunkIds && interrupted) {
                                // Only clear if still pointing at the same session (new speech clears before stop)
                                finishActiveSpeechSession(invokeCallback = false)
                            }
                        }
                    }
                })
                refreshAvailableVoices()
                applyPersonaVoice(activeVoicePersona, offlineOnly = false)
                ttsReady = true
                warmUpEngine()
            }
        }
    }

    /**
     * Preloads and keeps the TTS voice engine warm using an inaudible 1ms silent utterance.
     * Ignored by UtteranceProgressListener because WARMUP_UTTERANCE_ID is not tracked as active speech.
     */
    fun warmUpEngine() {
        mainHandler.post {
            if (!ttsReady || isSpeakingSessionActive || isStreamingSpeechOpen) return@post
            runCatching {
                textToSpeech?.playSilentUtterance(1L, TextToSpeech.QUEUE_ADD, WARMUP_UTTERANCE_ID)
            }
        }
    }

    private fun refreshAvailableVoices() {
        val rawVoices = runCatching { textToSpeech?.voices.orEmpty() }.getOrElse { emptySet() }
        val englishVoices = rawVoices.filter { voice ->
            voice.locale.language.equals("en", ignoreCase = true)
        }
        installedVoicesByName = englishVoices.associateBy { it.name }

        val options = englishVoices.mapIndexed { idx, voice ->
            val tag = voice.locale.toLanguageTag()
            val regionLabel = when {
                tag.equals("en-NG", ignoreCase = true) -> "English (Nigeria)"
                tag.equals("en-US", ignoreCase = true) -> "English (US)"
                tag.equals("en-GB", ignoreCase = true) -> "English (UK)"
                else -> voice.locale.displayName.ifBlank { tag }
            }
            val shortCode = voice.name
                .substringAfterLast("-x-", "")
                .substringBefore('-')
                .uppercase()
                .ifBlank { "V${idx + 1}" }
            val isHigh = voice.quality >= Voice.QUALITY_HIGH
            val qualityTag = if (isHigh) "HD" else "Standard"
            val netTag = if (voice.isNetworkConnectionRequired) "Online" else "Offline"
            TtsVoiceOption(
                name = voice.name,
                displayLabel = "$regionLabel • $shortCode ($qualityTag, $netTag)",
                localeTag = tag,
                isHighQuality = isHigh,
                requiresNetwork = voice.isNetworkConnectionRequired,
                qualityScore = voice.quality
            )
        }
        _availableVoices.value = TtsVoiceSelector.sortForPicker(options)
    }

    private fun applyPersonaVoice(
        persona: AssistantVoicePersona,
        offlineOnly: Boolean
    ) {
        val tts = textToSpeech ?: return
        val options = _availableVoices.value
        val (marsName, lunaName) = TtsVoiceSelector.pickDistinctVoiceNames(
            options = options,
            preferredMars = preferredMarsVoiceName,
            preferredLuna = preferredLunaVoiceName,
            offlineOnly = offlineOnly
        )
        val chosenName = if (persona == AssistantVoicePersona.MARS) marsName else lunaName
        val chosenVoice = chosenName?.let { installedVoicesByName[it] }

        val personaPitch = when (persona) {
            AssistantVoicePersona.MARS -> (currentSpeechPitch * 0.88f).coerceIn(0.60f, 1.50f)
            AssistantVoicePersona.LUNA -> (currentSpeechPitch * 1.14f).coerceIn(0.60f, 1.50f)
        }
        val safeRate = currentSpeechRate.coerceIn(0.65f, 1.60f)
        val sameConfig = lastAppliedVoicePersona == persona &&
            lastAppliedVoiceName == chosenName &&
            lastAppliedOfflineOnly == offlineOnly &&
            !lastAppliedSpeechRate.isNaN() && abs(lastAppliedSpeechRate - safeRate) < 0.005f &&
            !lastAppliedSpeechPitch.isNaN() && abs(lastAppliedSpeechPitch - personaPitch) < 0.005f
        if (sameConfig) return

        if (chosenVoice != null) {
            runCatching { tts.voice = chosenVoice }
            activeVoiceRequiresNetwork = chosenVoice.isNetworkConnectionRequired
        } else {
            runCatching { tts.language = Locale.US }
            activeVoiceRequiresNetwork = false
        }

        runCatching {
            tts.setSpeechRate(safeRate)
            tts.setPitch(personaPitch)
        }
        lastAppliedVoicePersona = persona
        lastAppliedVoiceName = chosenName
        lastAppliedSpeechRate = safeRate
        lastAppliedSpeechPitch = personaPitch
        lastAppliedOfflineOnly = offlineOnly
    }

    private fun handleTtsChunkDone(utteranceId: String?) {
        if (utteranceId == null || utteranceId !in activeSpeechChunkIds) return
        activeSpeechChunkIds.remove(utteranceId)
        if (!isStreamingSpeechOpen && (utteranceId == activeFinalUtteranceId || activeSpeechChunkIds.isEmpty())) {
            finishActiveSpeechSession(invokeCallback = true)
        }
    }

    private fun handleTtsChunkError(utteranceId: String?, errorCode: Int) {
        if (utteranceId == null || utteranceId !in activeSpeechChunkIds) return
        Log.w(SPEECH_TAG, "TTS chunk error id=$utteranceId code=$errorCode network=$activeVoiceRequiresNetwork")

        if (activeVoiceRequiresNetwork && !activeSessionRetriedOffline) {
            val failedIdx = activeSessionOrderedIds.indexOf(utteranceId).coerceAtLeast(0)
            val remainingChunks = activeSessionOrderedIds
                .drop(failedIdx)
                .mapNotNull { activeChunkTextById[it] }
                .filter { it.isNotBlank() }

            if (remainingChunks.isNotEmpty()) {
                val callback = pendingUtteranceCallback
                val lockMic = pendingUtteranceLockMic
                val persona = activeSessionPersona
                val wasStreaming = isStreamingSpeechOpen
                activeSessionRetriedOffline = true
                applyPersonaVoice(persona, offlineOnly = true)
                queueSpeechChunks(
                    chunks = remainingChunks,
                    persona = persona,
                    lockManualMicAfter = lockMic,
                    retriedOffline = true,
                    onComplete = callback
                )
                if (wasStreaming) {
                    isStreamingSpeechOpen = true
                    streamChunksQueued = remainingChunks.size
                }
                return
            }
        }

        activeSpeechChunkIds.remove(utteranceId)
        if (!isStreamingSpeechOpen && (utteranceId == activeFinalUtteranceId || activeSpeechChunkIds.isEmpty())) {
            finishActiveSpeechSession(invokeCallback = true)
        }
    }

    private fun finishActiveSpeechSession(invokeCallback: Boolean) {
        val cb = pendingUtteranceCallback
        val lockMic = pendingUtteranceLockMic
        clearActiveSpeechSessionState()
        JarvisSystemBridge.setTtsSpeaking(false)

        if (invokeCallback && cb != null) {
            if (lockMic) {
                JarvisSystemBridge.setManualListeningActive(true)
            }
            runCatching { cb.invoke() }
                .onFailure { Log.e("JarvisSpeechManager", "TTS completion callback failed: ${it.message}", it) }
            return
        }

        if (continuousEnabled && hasAudioPermission && !isConfirmationListenActive && !isFollowUpSessionActive && !isTapSessionActive) {
            scheduleRestartListening(delayMs = 350L)
        } else if (!isTapSessionActive && !isAwaitingTapRetry && !isConfirmationListenActive && !isFollowUpSessionActive) {
            _activationState.value = VoiceActivationState.IDLE
        }
    }

    private fun clearActiveSpeechSessionState() {
        isSpeakingSessionActive = false
        isStreamingSpeechOpen = false
        streamChunksQueued = 0
        activeSpeechSessionId = null
        activeSpeechChunkIds.clear()
        activeSessionOrderedIds.clear()
        activeChunkTextById.clear()
        activeFinalUtteranceId = null
        activeSessionRetriedOffline = false
        pendingUtteranceCallback = null
        pendingUtteranceLockMic = false
    }

    fun updateVoicePreferences(
        muted: Boolean,
        speechRate: Float,
        speechPitch: Float,
        hasPermission: Boolean,
        activePersona: AssistantVoicePersona = activeVoicePersona,
        marsVoiceName: String = preferredMarsVoiceName,
        lunaVoiceName: String = preferredLunaVoiceName
    ) {
        val nextRate = speechRate.coerceIn(0.65f, 1.60f)
        val nextPitch = speechPitch.coerceIn(0.65f, 1.50f)
        val voiceChanged = activePersona != activeVoicePersona ||
            marsVoiceName != preferredMarsVoiceName ||
            lunaVoiceName != preferredLunaVoiceName
        val rateOrPitchChanged = abs(nextRate - currentSpeechRate) >= 0.005f ||
            abs(nextPitch - currentSpeechPitch) >= 0.005f
        isMuted = muted
        currentSpeechRate = nextRate
        currentSpeechPitch = nextPitch
        hasAudioPermission = hasPermission
        activeVoicePersona = activePersona
        preferredMarsVoiceName = marsVoiceName
        preferredLunaVoiceName = lunaVoiceName

        if (ttsReady && !isSpeakingSessionActive && (voiceChanged || rateOrPitchChanged)) {
            mainHandler.post {
                if (ttsReady && !isSpeakingSessionActive) {
                    applyPersonaVoice(activeVoicePersona, offlineOnly = false)
                    if (voiceChanged) {
                        warmUpEngine()
                    }
                }
            }
        }
        if (muted) {
            mainHandler.post {
                val hadSession = isSpeakingSessionActive || _activationState.value == VoiceActivationState.SPEAKING
                clearActiveSpeechSessionState()
                runCatching { textToSpeech?.stop() }
                JarvisSystemBridge.setTtsSpeaking(false)
                if (hadSession && !isTapSessionActive && !isFollowUpSessionActive && !isConfirmationListenActive) {
                    _activationState.value = VoiceActivationState.IDLE
                }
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

            val wasTtsSpeaking = isSpeakingSessionActive || JarvisSystemBridge.ttsSpeaking.value || (textToSpeech?.isSpeaking == true)
            if (wasTtsSpeaking) {
                clearActiveSpeechSessionState()
                runCatching { textToSpeech?.stop() }
                JarvisSystemBridge.setTtsSpeaking(false)
            }

            resetTurnGateState()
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
            clearActiveSpeechSessionState()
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

            // 5-second initial-silence deadline -> NEVER cuts off while user is speaking or pausing mid-sentence
            val tapTimeoutTask = object : Runnable {
                override fun run() {
                    if (!isTapSessionActive || isFollowUpSessionActive || isConfirmationListenActive || isHoldToTalkHeld) return
                    val now = SystemClock.elapsedRealtime()
                    if (isUserCurrentlySpeakingOrPaused(now)) {
                        confirmationHandler.postDelayed(this, 1_000L)
                        return
                    }
                    if (hasPartialOrSpeechThisTap && isTapRecognizerOpen) {
                        confirmationHandler.postDelayed(this, 1_500L)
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

            val waitMs = if (wasTtsSpeaking) 260L else if (playWakeChime) 150L else 120L
            mainHandler.postDelayed({
                if (!isTapSessionActive) return@postDelayed
                startListeningInternal(isContinuous = false, createFresh = true)
            }, waitMs)
        }
    }

    /**
     * Manual hold-to-talk: keeps listening continuously across pauses and recognizer restarts
     * with ZERO auto-cut until [releaseHoldToTalk] is called.
     */
    fun startHoldToTalk(hasPermission: Boolean) {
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
            confirmationTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            confirmationTimeoutRunnable = null
            followUpTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            followUpTimeoutRunnable = null
            followUpTimeoutCallback = null

            val wasTtsSpeaking = isSpeakingSessionActive || JarvisSystemBridge.ttsSpeaking.value || (textToSpeech?.isSpeaking == true)
            if (wasTtsSpeaking) {
                clearActiveSpeechSessionState()
                runCatching { textToSpeech?.stop() }
                JarvisSystemBridge.setTtsSpeaking(false)
            }

            resetTurnGateState()
            isHoldToTalkHeld = true
            _isHoldToTalkActive.value = true
            isPushToTalkActive = true
            isTapSessionActive = true
            isConfirmationListenActive = false
            isFollowUpSessionActive = false
            isTapRecognizerOpen = false
            isAwaitingTapRetry = false
            tapRetryCount = 0
            tapSessionStartMs = SystemClock.elapsedRealtime()
            hasPartialOrSpeechThisTap = false
            _partialTranscript.value = ""
            _rmsLevel.value = 0f

            JarvisSystemBridge.setConversationModeActive(false)
            JarvisSystemBridge.setManualListeningActive(true)
            clearActiveSpeechSessionState()
            _activationState.value = VoiceActivationState.LISTENING_COMMAND

            destroyRecognizerNow()
            val waitMs = if (wasTtsSpeaking) 220L else 80L
            mainHandler.postDelayed({
                if (!isTapSessionActive || !isHoldToTalkHeld) return@postDelayed
                startListeningInternal(isContinuous = false, createFresh = true)
            }, waitMs)
        }
    }

    fun releaseHoldToTalk() {
        mainHandler.post {
            if (!isHoldToTalkHeld && !awaitingHoldReleaseFlush) return@post
            isHoldToTalkHeld = false
            _isHoldToTalkActive.value = false
            awaitingHoldReleaseFlush = true
            silenceCommitRunnable?.let { confirmationHandler.removeCallbacks(it) }
            silenceCommitRunnable = null

            if (isTapRecognizerOpen && speechRecognizer != null) {
                runCatching { speechRecognizer?.stopListening() }
            }

            holdReleaseFlushRunnable?.let { confirmationHandler.removeCallbacks(it) }
            val flushTask = Runnable {
                holdReleaseFlushRunnable = null
                if (!awaitingHoldReleaseFlush) return@Runnable
                commitHoldReleaseIfPending("")
            }
            holdReleaseFlushRunnable = flushTask
            confirmationHandler.postDelayed(flushTask, VoiceTurnGateHelper.HOLD_RELEASE_FLUSH_MS)
        }
    }

    private fun commitHoldReleaseIfPending(finalSegment: String) {
        holdReleaseFlushRunnable?.let { confirmationHandler.removeCallbacks(it) }
        holdReleaseFlushRunnable = null
        awaitingHoldReleaseFlush = false
        val mergedWithPartial = VoiceTurnGateHelper.mergeSpeechSegments(
            accumulatedUtterance,
            currentRecognizerPartial
        )
        val finalText = VoiceTurnGateHelper.mergeSpeechSegments(mergedWithPartial, finalSegment).trim()
        if (finalText.isNotBlank()) {
            completeTapWithTranscript(finalText)
        } else {
            returnCleanlyToStandby()
        }
    }

    private fun isUserCurrentlySpeakingOrPaused(nowMs: Long): Boolean {
        if (isHoldToTalkHeld) return true
        if (accumulatedUtterance.isNotBlank() || currentRecognizerPartial.isNotBlank()) return true
        if (silenceCommitRunnable != null) return true
        if (currentNormalizedRms >= VoiceTurnGateHelper.VOICE_ACTIVE_RMS_THRESHOLD) return true
        if (lastSpeechActivityMs > 0L && (nowMs - lastSpeechActivityMs) < VoiceTurnGateHelper.SILENCE_COMMIT_DELAY_MS) {
            return true
        }
        return false
    }

    private fun scheduleSilenceCommitCheck(nowMs: Long = SystemClock.elapsedRealtime()) {
        silenceCommitRunnable?.let { confirmationHandler.removeCallbacks(it) }
        val remaining = (VoiceTurnGateHelper.SILENCE_COMMIT_DELAY_MS - (nowMs - lastSpeechActivityMs))
            .coerceIn(150L, VoiceTurnGateHelper.SILENCE_COMMIT_DELAY_MS)
        lastSilenceRescheduleMs = nowMs
        val task = object : Runnable {
            override fun run() {
                if (!isTapSessionActive || isHoldToTalkHeld || awaitingHoldReleaseFlush) {
                    silenceCommitRunnable = null
                    return
                }
                val combined = VoiceTurnGateHelper.mergeSpeechSegments(
                    accumulatedUtterance,
                    currentRecognizerPartial
                ).trim()
                if (combined.isBlank()) {
                    silenceCommitRunnable = null
                    return
                }
                val checkNow = SystemClock.elapsedRealtime()
                if (VoiceTurnGateHelper.shouldCommitSpeechTurn(
                        accumulatedText = combined,
                        lastSpeechActivityMs = lastSpeechActivityMs,
                        nowMs = checkNow,
                        currentNormalizedRms = currentNormalizedRms,
                        isHoldToTalkHeld = isHoldToTalkHeld
                    )
                ) {
                    silenceCommitRunnable = null
                    completeTapWithTranscript(combined)
                } else {
                    val deferMs = if (currentNormalizedRms >= VoiceTurnGateHelper.VOICE_ACTIVE_RMS_THRESHOLD) {
                        VoiceTurnGateHelper.SILENCE_COMMIT_DELAY_MS
                    } else {
                        (VoiceTurnGateHelper.SILENCE_COMMIT_DELAY_MS - (checkNow - lastSpeechActivityMs))
                            .coerceIn(200L, VoiceTurnGateHelper.SILENCE_COMMIT_DELAY_MS)
                    }
                    lastSilenceRescheduleMs = checkNow
                    confirmationHandler.postDelayed(this, deferMs)
                }
            }
        }
        silenceCommitRunnable = task
        confirmationHandler.postDelayed(task, remaining)
    }

    private fun resetTurnGateState() {
        silenceCommitRunnable?.let { confirmationHandler.removeCallbacks(it) }
        silenceCommitRunnable = null
        holdReleaseFlushRunnable?.let { confirmationHandler.removeCallbacks(it) }
        holdReleaseFlushRunnable = null
        isHoldToTalkHeld = false
        awaitingHoldReleaseFlush = false
        accumulatedUtterance = ""
        currentRecognizerPartial = ""
        lastSpeechActivityMs = 0L
        currentNormalizedRms = 0f
        lastSilenceRescheduleMs = 0L
        _isHoldToTalkActive.value = false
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
            // Never interrupt active TTS — follow-up listening opens strictly after final TTS onDone()
            if (isSpeakingSessionActive || JarvisSystemBridge.ttsSpeaking.value) {
                Log.d(SPEECH_TAG, "Deferring/skipping follow-up listen while TTS is actively speaking")
                return@post
            }

            mainHandler.removeCallbacksAndMessages(null)
            activeListenTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            activeListenTimeoutRunnable = null
            confirmationTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            confirmationTimeoutRunnable = null
            followUpTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            followUpTimeoutRunnable = null
            clearActiveSpeechSessionState()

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

            val wasTtsSpeaking = false

            resetTurnGateState()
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
                    if (!isFollowUpSessionActive || isHoldToTalkHeld) return
                    val now = SystemClock.elapsedRealtime()
                    if (isUserCurrentlySpeakingOrPaused(now)) {
                        confirmationHandler.postDelayed(this, 1_000L)
                        return
                    }
                    if (hasPartialOrSpeechThisTap && isTapRecognizerOpen) {
                        confirmationHandler.postDelayed(this, 1_500L)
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
            val waitMs = if (wasTtsSpeaking) 260L else 150L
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
            resetTurnGateState()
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
            if (isSpeakingSessionActive || JarvisSystemBridge.ttsSpeaking.value) {
                Log.d(SPEECH_TAG, "Skipping confirmation listen while TTS is actively speaking")
                return@post
            }
            mainHandler.removeCallbacksAndMessages(null)
            activeListenTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
            activeListenTimeoutRunnable = null
            confirmationTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }

            val wasTtsSpeaking = false

            resetTurnGateState()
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

            val waitMs = if (wasTtsSpeaking) 260L else 150L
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
            resetTurnGateState()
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
            resetTurnGateState()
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

    fun testVoice(persona: AssistantVoicePersona) {
        val sample = when (persona) {
            AssistantVoicePersona.MARS -> "Hello, I am Mars."
            AssistantVoicePersona.LUNA -> "Hello, I am Luna."
        }
        speak(sample, personaOverride = persona, ignoreMute = true)
    }

    fun speak(
        text: String,
        personaOverride: AssistantVoicePersona? = null,
        ignoreMute: Boolean = false
    ) {
        if (text.isBlank()) return
        val cleaned = TtsCleaner.cleanForSpeech(text)
        if (cleaned.isBlank()) return
        val chunks = TtsCleaner.splitIntoSpeechChunks(cleaned, maxChunkChars = 360)
        if (chunks.isEmpty()) return

        mainHandler.post {
            if ((!ignoreMute && isMuted) || !ttsReady) {
                clearActiveSpeechSessionState()
                JarvisSystemBridge.setTtsSpeaking(false)
                return@post
            }
            cancelAllListeningBeforeSpeaking(releaseManualMic = true)
            val persona = personaOverride ?: activeVoicePersona
            applyPersonaVoice(persona, offlineOnly = false)
            queueSpeechChunks(
                chunks = chunks,
                persona = persona,
                lockManualMicAfter = false,
                retriedOffline = false,
                onComplete = null
            )
        }
    }

    fun speakAndThen(
        text: String,
        lockManualMicAfter: Boolean = true,
        personaOverride: AssistantVoicePersona? = null,
        onComplete: () -> Unit
    ) {
        val cleaned = TtsCleaner.cleanForSpeech(text)
        val chunks = TtsCleaner.splitIntoSpeechChunks(cleaned, maxChunkChars = 360)

        mainHandler.post {
            if (chunks.isEmpty() || isMuted || !ttsReady) {
                clearActiveSpeechSessionState()
                if (lockManualMicAfter) {
                    JarvisSystemBridge.setManualListeningActive(true)
                }
                JarvisSystemBridge.setTtsSpeaking(false)
                onComplete()
                return@post
            }

            cancelAllListeningBeforeSpeaking(releaseManualMic = false)
            if (lockManualMicAfter) {
                JarvisSystemBridge.setManualListeningActive(true)
            }
            val persona = personaOverride ?: activeVoicePersona
            applyPersonaVoice(persona, offlineOnly = false)
            queueSpeechChunks(
                chunks = chunks,
                persona = persona,
                lockManualMicAfter = lockManualMicAfter,
                retriedOffline = false,
                onComplete = onComplete
            )
        }
    }

    fun beginStreamingSpeech(
        lockManualMicAfter: Boolean = true,
        personaOverride: AssistantVoicePersona? = null
    ) {
        mainHandler.post {
            cancelAllListeningBeforeSpeaking(releaseManualMic = false)
            clearActiveSpeechSessionState()
            isStreamingSpeechOpen = true
            pendingUtteranceLockMic = lockManualMicAfter
            if (lockManualMicAfter) {
                JarvisSystemBridge.setManualListeningActive(true)
            }
            if (isMuted || !ttsReady) {
                JarvisSystemBridge.setTtsSpeaking(false)
                return@post
            }
            val persona = personaOverride ?: activeVoicePersona
            activeSessionPersona = persona
            activeSpeechSessionId = UUID.randomUUID().toString()
            applyPersonaVoice(persona, offlineOnly = false)
            SilentSpeechAudioController.ensureUnmutedNow(context)
            isSpeakingSessionActive = true
            JarvisSystemBridge.setTtsSpeaking(true)
            _activationState.value = VoiceActivationState.SPEAKING
        }
    }

    fun appendStreamingSpeechChunk(rawChunk: String) {
        if (rawChunk.isBlank()) return
        val cleaned = TtsCleaner.cleanForSpeech(rawChunk)
        if (cleaned.isBlank()) return
        val subChunks = TtsCleaner.splitIntoSpeechChunks(cleaned, maxChunkChars = 360)
        if (subChunks.isEmpty()) return

        mainHandler.post {
            if (!isStreamingSpeechOpen || isMuted || !ttsReady) return@post
            val tts = textToSpeech ?: return@post
            val sessionId = activeSpeechSessionId ?: UUID.randomUUID().toString().also {
                activeSpeechSessionId = it
            }
            isSpeakingSessionActive = true
            JarvisSystemBridge.setTtsSpeaking(true)
            _activationState.value = VoiceActivationState.SPEAKING

            for (piece in subChunks) {
                val id = "${sessionId}_s${streamChunksQueued}"
                val mode = if (streamChunksQueued == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                activeSpeechChunkIds.add(id)
                activeSessionOrderedIds.add(id)
                activeChunkTextById[id] = piece
                activeFinalUtteranceId = id
                val result = runCatching {
                    tts.speak(piece, mode, null, id)
                }.getOrDefault(TextToSpeech.ERROR)
                if (result == TextToSpeech.SUCCESS) {
                    streamChunksQueued++
                } else {
                    activeSpeechChunkIds.remove(id)
                    Log.w(SPEECH_TAG, "Streaming TTS speak() returned ERROR for piece=$id")
                }
            }
        }
    }

    fun finishStreamingSpeech(onComplete: () -> Unit) {
        mainHandler.post {
            if (!isStreamingSpeechOpen) {
                // Already interrupted/cancelled by user (e.g. orb tap) — do not hijack mic
                return@post
            }
            isStreamingSpeechOpen = false
            pendingUtteranceCallback = onComplete
            if (activeSpeechChunkIds.isEmpty()) {
                finishActiveSpeechSession(invokeCallback = true)
            }
        }
    }

    fun cancelStreamingSpeech() {
        mainHandler.post {
            if (!isStreamingSpeechOpen && !isSpeakingSessionActive) return@post
            clearActiveSpeechSessionState()
            runCatching { textToSpeech?.stop() }
            JarvisSystemBridge.setTtsSpeaking(false)
            if (!isTapSessionActive && !isFollowUpSessionActive && !isConfirmationListenActive) {
                _activationState.value = VoiceActivationState.IDLE
            }
        }
    }

    private fun cancelAllListeningBeforeSpeaking(releaseManualMic: Boolean) {
        mainHandler.removeCallbacksAndMessages(null)
        activeListenTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
        activeListenTimeoutRunnable = null
        confirmationTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
        confirmationTimeoutRunnable = null
        followUpTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
        followUpTimeoutRunnable = null
        followUpTimeoutCallback = null

        resetTurnGateState()
        isConfirmationListenActive = false
        isFollowUpSessionActive = false
        isPushToTalkActive = false
        isTapSessionActive = false
        isTapRecognizerOpen = false
        isAwaitingTapRetry = false
        JarvisSystemBridge.setConversationModeActive(false)
        if (releaseManualMic) {
            JarvisSystemBridge.setManualListeningActive(false)
        }
        _rmsLevel.value = 0f
        _partialTranscript.value = ""
        destroyRecognizerNow()
    }

    private fun queueSpeechChunks(
        chunks: List<String>,
        persona: AssistantVoicePersona,
        lockManualMicAfter: Boolean,
        retriedOffline: Boolean,
        onComplete: (() -> Unit)?
    ) {
        clearActiveSpeechSessionState()
        val tts = textToSpeech
        if (tts == null || chunks.isEmpty()) {
            JarvisSystemBridge.setTtsSpeaking(false)
            if (onComplete != null) onComplete()
            return
        }

        val sessionId = UUID.randomUUID().toString()
        val orderedIds = chunks.indices.map { idx -> "${sessionId}_$idx" }
        val textMap = orderedIds.zip(chunks).toMap()

        activeSpeechSessionId = sessionId
        activeSpeechChunkIds.addAll(orderedIds)
        activeSessionOrderedIds = orderedIds.toMutableList()
        activeChunkTextById = textMap.toMutableMap()
        activeFinalUtteranceId = orderedIds.last()
        activeSessionPersona = persona
        activeSessionRetriedOffline = retriedOffline
        pendingUtteranceCallback = onComplete
        pendingUtteranceLockMic = lockManualMicAfter
        isSpeakingSessionActive = true

        SilentSpeechAudioController.ensureUnmutedNow(context)
        JarvisSystemBridge.setTtsSpeaking(true)
        _activationState.value = VoiceActivationState.SPEAKING

        var firstChunkQueued = false
        for (i in chunks.indices) {
            val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val result = runCatching {
                tts.speak(chunks[i], mode, null, orderedIds[i])
            }.getOrDefault(TextToSpeech.ERROR)
            if (i == 0 && result == TextToSpeech.SUCCESS) {
                firstChunkQueued = true
            }
            if (result != TextToSpeech.SUCCESS) {
                Log.w(SPEECH_TAG, "TTS speak() returned ERROR for chunk $i/${chunks.size}")
                if (i == 0) {
                    if (activeVoiceRequiresNetwork && !retriedOffline) {
                        applyPersonaVoice(persona, offlineOnly = true)
                        queueSpeechChunks(chunks, persona, lockManualMicAfter, retriedOffline = true, onComplete = onComplete)
                        return
                    }
                    finishActiveSpeechSession(invokeCallback = true)
                    return
                }
            }
        }
        if (!firstChunkQueued) {
            finishActiveSpeechSession(invokeCallback = true)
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
                if (isTapSessionActive || isPushToTalkActive) {
                    hasPartialOrSpeechThisTap = true
                    lastSpeechActivityMs = SystemClock.elapsedRealtime()
                    if (silenceCommitRunnable != null && !isHoldToTalkHeld && !awaitingHoldReleaseFlush) {
                        scheduleSilenceCommitCheck(lastSpeechActivityMs)
                    }
                }
                _activationState.value = VoiceActivationState.LISTENING_COMMAND
            }

            override fun onRmsChanged(rmsdB: Float) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                currentNormalizedRms = normalized
                _rmsLevel.value = normalized
                if ((isTapSessionActive || isPushToTalkActive) &&
                    normalized >= VoiceTurnGateHelper.VOICE_ACTIVE_RMS_THRESHOLD
                ) {
                    val now = SystemClock.elapsedRealtime()
                    lastSpeechActivityMs = now
                    hasPartialOrSpeechThisTap = true
                    if (silenceCommitRunnable != null &&
                        !isHoldToTalkHeld &&
                        !awaitingHoldReleaseFlush &&
                        now - lastSilenceRescheduleMs >= 150L
                    ) {
                        scheduleSilenceCommitCheck(now)
                    }
                }
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                currentNormalizedRms = 0f
                _rmsLevel.value = 0f
            }

            override fun onError(error: Int) {
                currentNormalizedRms = 0f
                _rmsLevel.value = 0f
                val wasTapSession = isTapSessionActive || isPushToTalkActive
                isTapRecognizerOpen = false

                Log.w(SPEECH_TAG, "SpeechRecognizer onError code=$error tapSession=$wasTapSession held=$isHoldToTalkHeld retry=$tapRetryCount")

                if (wasTapSession) {
                    val isTransientConnectError =
                        error == CODE_11_SERVER_DISCONNECTED || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY

                    if (awaitingHoldReleaseFlush) {
                        commitHoldReleaseIfPending("")
                        return
                    }

                    if (isHoldToTalkHeld) {
                        if (currentRecognizerPartial.isNotBlank()) {
                            accumulatedUtterance = VoiceTurnGateHelper.mergeSpeechSegments(
                                accumulatedUtterance,
                                currentRecognizerPartial
                            )
                            currentRecognizerPartial = ""
                            _partialTranscript.value = accumulatedUtterance
                        }
                        destroyRecognizerNow()
                        JarvisSystemBridge.setManualListeningActive(true)
                        _activationState.value = VoiceActivationState.LISTENING_COMMAND
                        val restartDelay = if (isTransientConnectError) 400L else 200L
                        mainHandler.postDelayed({
                            if (isTapSessionActive && isHoldToTalkHeld) {
                                startListeningInternal(isContinuous = false, createFresh = true)
                            }
                        }, restartDelay)
                        return
                    }

                    if (currentRecognizerPartial.isNotBlank()) {
                        accumulatedUtterance = VoiceTurnGateHelper.mergeSpeechSegments(
                            accumulatedUtterance,
                            currentRecognizerPartial
                        )
                        currentRecognizerPartial = ""
                        _partialTranscript.value = accumulatedUtterance
                    }

                    if (accumulatedUtterance.isNotBlank()) {
                        if (isConfirmationListenActive || VoiceTurnGateHelper.isPauseHoldOnPhrase(accumulatedUtterance)) {
                            completeTapWithTranscript(accumulatedUtterance)
                            return
                        }
                        activeListenTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
                        activeListenTimeoutRunnable = null
                        followUpTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
                        followUpTimeoutRunnable = null
                        destroyRecognizerNow()
                        _activationState.value = VoiceActivationState.LISTENING_COMMAND
                        if (silenceCommitRunnable == null) {
                            val now = SystemClock.elapsedRealtime()
                            if (lastSpeechActivityMs == 0L) lastSpeechActivityMs = now
                            if (VoiceTurnGateHelper.shouldCommitSpeechTurn(
                                    accumulatedText = accumulatedUtterance,
                                    lastSpeechActivityMs = lastSpeechActivityMs,
                                    nowMs = now,
                                    currentNormalizedRms = currentNormalizedRms,
                                    isHoldToTalkHeld = false
                                )
                            ) {
                                completeTapWithTranscript(accumulatedUtterance)
                            } else {
                                scheduleSilenceCommitCheck(now)
                            }
                        }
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
                currentNormalizedRms = 0f
                _rmsLevel.value = 0f
                val wasTapSession = isTapSessionActive || isPushToTalkActive
                isTapRecognizerOpen = false

                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val recognizerSegment = matches?.firstOrNull()?.trim().orEmpty()
                    .ifBlank { currentRecognizerPartial.trim() }

                if (wasTapSession) {
                    if (awaitingHoldReleaseFlush) {
                        commitHoldReleaseIfPending(recognizerSegment)
                        return
                    }

                    val previousPublished = VoiceTurnGateHelper.mergeSpeechSegments(
                        accumulatedUtterance,
                        currentRecognizerPartial
                    )
                    if (recognizerSegment.isNotBlank()) {
                        accumulatedUtterance = VoiceTurnGateHelper.mergeSpeechSegments(
                            accumulatedUtterance,
                            recognizerSegment
                        )
                    }
                    currentRecognizerPartial = ""
                    _partialTranscript.value = accumulatedUtterance

                    if (isHoldToTalkHeld) {
                        destroyRecognizerNow()
                        JarvisSystemBridge.setManualListeningActive(true)
                        _activationState.value = VoiceActivationState.LISTENING_COMMAND
                        mainHandler.postDelayed({
                            if (isTapSessionActive && isHoldToTalkHeld) {
                                startListeningInternal(isContinuous = false, createFresh = true)
                            }
                        }, 120L)
                        return
                    }

                    if (accumulatedUtterance.isNotBlank()) {
                        if (isConfirmationListenActive || VoiceTurnGateHelper.isPauseHoldOnPhrase(accumulatedUtterance)) {
                            completeTapWithTranscript(accumulatedUtterance)
                            return
                        }
                        activeListenTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
                        activeListenTimeoutRunnable = null
                        followUpTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
                        followUpTimeoutRunnable = null

                        val now = SystemClock.elapsedRealtime()
                        if (lastSpeechActivityMs == 0L ||
                            !accumulatedUtterance.equals(previousPublished, ignoreCase = true)
                        ) {
                            lastSpeechActivityMs = now
                        }
                        val remaining = (VoiceTurnGateHelper.SILENCE_COMMIT_DELAY_MS - (now - lastSpeechActivityMs))
                            .coerceAtLeast(0L)
                        if (remaining == 0L &&
                            currentNormalizedRms < VoiceTurnGateHelper.VOICE_ACTIVE_RMS_THRESHOLD
                        ) {
                            completeTapWithTranscript(accumulatedUtterance)
                            return
                        }
                        scheduleSilenceCommitCheck(now)
                        destroyRecognizerNow()
                        _activationState.value = VoiceActivationState.LISTENING_COMMAND
                        if (remaining >= 350L && recognizerSegment.isNotBlank()) {
                            mainHandler.postDelayed({
                                if (isTapSessionActive &&
                                    silenceCommitRunnable != null &&
                                    !isSpeakingSessionActive &&
                                    !JarvisSystemBridge.ttsSpeaking.value
                                ) {
                                    startListeningInternal(isContinuous = false, createFresh = true)
                                }
                            }, 100L)
                        }
                        return
                    }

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

                _partialTranscript.value = ""
                val wasContinuous = continuousEnabled
                isPushToTalkActive = false
                JarvisSystemBridge.setManualListeningActive(false)
                if (recognizerSegment.isNotBlank()) {
                    onTranscript(recognizerSegment, wasContinuous)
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
                    if (isTapSessionActive || isPushToTalkActive) {
                        val now = SystemClock.elapsedRealtime()
                        hasPartialOrSpeechThisTap = true
                        lastSpeechActivityMs = now
                        currentRecognizerPartial = partial
                        _partialTranscript.value = VoiceTurnGateHelper.mergeSpeechSegments(
                            accumulatedUtterance,
                            currentRecognizerPartial
                        )
                        if (silenceCommitRunnable != null && !isHoldToTalkHeld && !awaitingHoldReleaseFlush) {
                            scheduleSilenceCommitCheck(now)
                        }
                    } else {
                        _partialTranscript.value = partial
                    }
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
        resetTurnGateState()
        destroyRecognizerNow()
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
        runCatching { onTranscript(transcript, false) }
            .onFailure { Log.e("JarvisSpeechManager", "onTranscript callback failed: ${it.message}", it) }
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
        followUpTimeoutRunnable?.let { confirmationHandler.removeCallbacks(it) }
        followUpTimeoutRunnable = null
        followUpTimeoutCallback = null
        resetTurnGateState()
        destroyRecognizerNow()
        _partialTranscript.value = ""
        _rmsLevel.value = 0f
        isTapSessionActive = false
        isPushToTalkActive = false
        isTapRecognizerOpen = false
        isAwaitingTapRetry = false
        isConfirmationListenActive = false
        isFollowUpSessionActive = false
        JarvisSystemBridge.setConversationModeActive(false)
        JarvisSystemBridge.setManualListeningActive(false)
        _activationState.value = VoiceActivationState.IDLE
        onTapListenNeedsRetry("")
    }

    private fun startListeningInternal(isContinuous: Boolean, createFresh: Boolean) {
        if (isSpeakingSessionActive || JarvisSystemBridge.ttsSpeaking.value) {
            return
        }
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
                } else if (isHoldToTalkHeld) {
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 30_000L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 10_000L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 10_000L)
                } else {
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 2_000L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, VoiceTurnGateHelper.SILENCE_COMMIT_DELAY_MS)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, VoiceTurnGateHelper.SILENCE_COMMIT_DELAY_MS)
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
        currentNormalizedRms = 0f
        _rmsLevel.value = 0f
        _partialTranscript.value = ""
        destroyRecognizerNow()
    }

    private fun scheduleRestartListening(delayMs: Long) {
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({
            if (continuousEnabled && hasAudioPermission &&
                !isTapSessionActive && !isSpeakingSessionActive &&
                !JarvisSystemBridge.ttsSpeaking.value &&
                _activationState.value != VoiceActivationState.SPEAKING
            ) {
                startListeningInternal(isContinuous = true, createFresh = false)
            }
        }, delayMs)
    }

    fun destroy() {
        mainHandler.removeCallbacksAndMessages(null)
        confirmationHandler.removeCallbacksAndMessages(null)
        resetTurnGateState()
        clearActiveSpeechSessionState()
        SilentSpeechAudioController.ensureUnmutedNow(context)
        destroyRecognizerNow()
        runCatching {
            textToSpeech?.stop()
            textToSpeech?.shutdown()
        }
        textToSpeech = null
    }
}
