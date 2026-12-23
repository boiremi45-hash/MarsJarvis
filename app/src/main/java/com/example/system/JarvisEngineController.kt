package com.example.system

import android.Manifest
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.biometrics.BiometricManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.example.ai.AiManager
import com.example.ai.AiResponseCacheHelper
import com.example.ai.ClipboardCommandHelper
import com.example.ai.ConversationMemoryHelper
import com.example.ai.ConversationMemorySnapshot
import com.example.ai.ConversationMemoryStore
import com.example.ai.CopyCommandKind
import com.example.ai.CopyCommandRequest
import com.example.ai.DuplicateCommandGuard
import com.example.ai.ExplainAndDoPlanner
import com.example.ai.ExplainAndDoRequest
import com.example.ai.ExplainControlCommand
import com.example.ai.ExplainDoStep
import com.example.ai.ExplainModeHelper
import com.example.ai.ExplainRequest
import com.example.ai.PlanStepStatus
import com.example.ai.ScreenSuggestionOption
import com.example.ai.StreamSpeechBuffer
import com.example.ai.SuggestedReplyOption
import com.example.ai.UniversalCommandPlanner
import com.example.ai.UniversalExecutionPlan
import com.example.ai.UniversalPlanStep
import com.example.ai.UniversalVerb
import com.example.ai.UiStyleRebuilder
import com.example.ai.VideoCommandLearner
import com.example.ai.VisionLocator
import com.example.data.model.AssistantVoicePersona
import com.example.data.model.AutoChatAppScope
import com.example.data.model.ContextStepMemory
import com.example.data.model.ConversationEntry
import com.example.data.model.JarvisMemoryData
import com.example.data.model.JarvisNote
import com.example.data.model.JarvisSettings
import com.example.data.model.JarvisTask
import com.example.data.model.ResearchItem
import com.example.data.model.TaskPriority
import com.example.data.model.UniversalCommandRun
import com.example.data.repository.AiProviderPreference
import com.example.data.repository.ApiKeyRepository
import com.example.data.repository.CopyHistoryRepository
import com.example.data.repository.FloatingOrbBackground
import com.example.data.repository.JarvisMemoryRepository
import com.example.data.repository.OrbBorderColorOption
import com.example.data.repository.OrbPreferencesRepository
import com.example.ui.viewmodel.AiRoutingState
import com.example.ui.viewmodel.IncomingMessageAlert
import com.example.ui.viewmodel.JarvisUiState
import com.example.ui.viewmodel.MemoryTab
import com.example.ui.viewmodel.TaskStatusFilter
import com.example.ui.theme.CustomUiStyle
import com.example.ui.theme.UiRebuildKeyVerifier
import com.example.ui.theme.UiRebuildState
import com.example.voice.AppSection
import com.example.voice.JarvisCommandProcessor
import com.example.voice.JarvisSpeechManager
import com.example.voice.LocalDeviceAction
import com.example.voice.ScreenActionRequest
import com.example.voice.ScreenActionVerb
import com.example.voice.ScreenCommandHelper
import com.example.voice.VoiceActivationState
import com.example.voice.VoiceConfirmationDecision
import com.example.voice.VoiceTurnGateHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.abs

private const val TAG = "JarvisEngineController"

class JarvisEngineController private constructor(
    private val appContext: Context
) {
    private val scopeExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable is CancellationException) return@CoroutineExceptionHandler
        Log.e(TAG, "Uncaught engine coroutine error: ${throwable.message}", throwable)
        runCatching {
            _uiState.update { it.copy(aiRoutingState = AiRoutingState.Idle) }
            showBanner("Mars caught an error and stayed active.")
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + scopeExceptionHandler)

    private val repository = JarvisMemoryRepository(appContext)
    private val orbPreferencesRepository = OrbPreferencesRepository(appContext)
    private val conversationMemoryStore = ConversationMemoryStore(appContext)
    private val copyHistoryRepository = CopyHistoryRepository(appContext)
    private val aiManager = AiManager.getInstance(appContext)
    private val apiKeyRepository = aiManager.apiKeyRepository
    private val deviceExecutor = DeviceControlExecutor(appContext)
    private val visionLocator = VisionLocator(appContext)
    private val storageScanner = StorageScanner(appContext)
    private val universalPlanner = UniversalCommandPlanner(appContext)
    private val videoCommandLearner = VideoCommandLearner(appContext)
    private val uiStyleRebuilder = UiStyleRebuilder(appContext)
    private val stepExecutor = UniversalStepExecutor(appContext, deviceExecutor, visionLocator)
    private val taskCheckpointManager = TaskCheckpointManager(appContext)
    private val autoChatManager = AutoChatManager(
        appContext = appContext,
        scope = scope,
        aiManager = aiManager,
        deviceExecutor = deviceExecutor,
        operatorNameProvider = { _uiState.value.memory.settings.operatorName.ifBlank { "Tony" } },
        wakeWordProvider = { _uiState.value.memory.settings.wakeWord.ifBlank { "tony" } },
        appScopeProvider = { AutoChatAppScope.fromStored(_uiState.value.memory.settings.autoChatAppScope) },
        replyToAllProvider = { _uiState.value.memory.settings.autoChatReplyToAllInGroup }
    ) { caption, spoken, playTone ->
        if (caption.isNotBlank()) {
            updateLiveCaption(caption)
        } else if (spoken.isNullOrBlank()) {
            _uiState.update { it.copy(liveActionCaption = "", liveCaptionIsDone = false) }
        }
        if (!spoken.isNullOrBlank()) {
            _uiState.update { it.copy(lastSpokenResponse = spoken) }
            // Speak once without opening follow-up listening so Auto Chat stays quiet with no loops
            speechManager.speak(spoken)
        }
        if (playTone) {
            SilentSpeechAudioController.playSingleConfirmationTone(
                appContext,
                _uiState.value.memory.settings.voiceMuted
            )
        }
    }

    private var planExecutionJob: Job? = null
    private var workingAnnouncementJob: Job? = null
    private var statusRefreshJob: Job? = null
    private var captionClearJob: Job? = null
    private var storageScanJob: Job? = null
    private var liveShareJob: Job? = null
    private var silentScreenWatcherJob: Job? = null
    private var uiTransformJob: Job? = null
    private var explainDoJob: Job? = null
    @Volatile
    private var isExplainSpotlightActive = false
    @Volatile
    private var activeExplainDoSteps: List<ExplainDoStep> = emptyList()
    @Volatile
    private var activeExplainDoIndex: Int = 0
    @Volatile
    private var activeExplainDoTask: String = ""
    @Volatile
    private var waitingForFinalUserTap: Boolean = false
    @Volatile
    private var pendingFinalStepNode: JarvisAccessibilityService.ResolvedScreenNode? = null
    @Volatile
    private var waitingForCandidateConfirm: Boolean = false
    @Volatile
    private var pendingCandidateNode: JarvisAccessibilityService.ResolvedScreenNode? = null
    @Volatile
    private var isForceClosedByUser = false
    private var pendingLiveShareAfterConsent = false
    private var lastAutoScanEpochMs = 0L
    private var lastExternalAppBeforeAction = ""
    private var latestMemorySnapshot = ConversationMemorySnapshot()
    private var pendingUnlockAction: (suspend () -> Unit)? = null
    private var isAwaitingSystemUnlock = false
    private val duplicateCommandGuard = DuplicateCommandGuard()
    private var lastUiRmsEmitMs = 0L
    private var lastUiRmsValue = 0f

    private val _uiState = MutableStateFlow(JarvisUiState())
    val uiState: StateFlow<JarvisUiState> = _uiState.asStateFlow()

    private val speechManager = JarvisSpeechManager(
        context = appContext,
        onTranscript = { transcript, isContinuous ->
            handleTranscript(transcript, isContinuous)
        },
        onErrorMessage = { message ->
            showBanner(message)
            clearLiveCaptionSoon(message)
        },
        onTapListenNeedsRetry = { retryMsg ->
            if (retryMsg.isBlank()) {
                _uiState.update { it.copy(liveActionCaption = "", liveCaptionIsDone = false) }
            } else {
                updateLiveCaption(retryMsg)
                _uiState.update { it.copy(lastSpokenResponse = retryMsg) }
            }
        }
    )

    val rmsLevel: StateFlow<Float> = speechManager.rmsLevel

    init {
        stepExecutor.showMousePointerProvider = { _uiState.value.memory.settings.showMousePointer }
        scope.launch {
            orbPreferencesRepository.orbConfigFlow.collect { config ->
                _uiState.update { it.copy(orbConfig = config) }
            }
        }
        scope.launch {
            JarvisSystemBridge.unlockResultEvents.collect { unlocked ->
                handleSystemUnlockResult(unlocked)
            }
        }
        scope.launch {
            conversationMemoryStore.snapshotFlow.collect { snap ->
                latestMemorySnapshot = snap
                _uiState.update {
                    it.copy(
                        rememberedEntityLabel = snap.primaryEntityLabel,
                        conversationTurnCount = snap.turns.size
                    )
                }
            }
        }
        scope.launch {
            autoChatManager.stateFlow.collect { acState ->
                JarvisSystemBridge.setAutoChatActive(acState.isActive)
                _uiState.update { it.copy(autoChatState = acState) }
            }
        }
        scope.launch {
            autoChatManager.imageGenState.collect { imgState ->
                _uiState.update { it.copy(imageGenState = imgState) }
            }
        }
        scope.launch {
            copyHistoryRepository.historyFlow.collect { history ->
                _uiState.update { it.copy(copyHistory = history) }
            }
        }
        scope.launch {
            JarvisSystemBridge.requestAccessibilityPopupFlow.collect {
                _uiState.update { it.copy(showAccessibilityRequiredPopup = true) }
            }
        }
        scope.launch {
            speechManager.activationState.collect { state ->
                _uiState.update { it.copy(voiceActivationState = state) }
                when (state) {
                    VoiceActivationState.LISTENING_COMMAND -> {
                        updateLiveCaption(
                            when {
                                _uiState.value.isHoldToTalkActive -> "Hold to speak..."
                                _uiState.value.pendingConfirmationStep != null -> "Waiting for Yes/No..."
                                else -> "Listening..."
                            }
                        )
                    }
                    VoiceActivationState.SPEAKING -> {
                        if (_uiState.value.aiRoutingState != AiRoutingState.Processing) {
                            updateLiveCaption("Speaking...")
                        }
                    }
                    VoiceActivationState.IDLE -> {
                        val cap = _uiState.value.liveActionCaption
                        if (cap == "Speaking..." ||
                            cap == "Hold to speak..." ||
                            cap == "Listening..." ||
                            cap == "Listening (5s)..."
                        ) {
                            _uiState.update { it.copy(liveActionCaption = "", liveCaptionIsDone = false) }
                        }
                    }
                    else -> Unit
                }
            }
        }
        scope.launch {
            speechManager.isHoldToTalkActive.collect { held ->
                _uiState.update { it.copy(isHoldToTalkActive = held) }
                if (held) {
                    updateLiveCaption("Hold to speak...")
                }
            }
        }
        scope.launch {
            speechManager.availableVoices.collect { voices ->
                _uiState.update { it.copy(availableTtsVoices = voices) }
            }
        }
        scope.launch {
            speechManager.partialTranscript.collect { partial ->
                _uiState.update { it.copy(partialTranscript = partial) }
                if (partial.isNotBlank() &&
                    _uiState.value.voiceActivationState == VoiceActivationState.LISTENING_COMMAND
                ) {
                    updateLiveCaption(partial)
                }
            }
        }
        scope.launch {
            speechManager.rmsLevel.collect { rms ->
                val now = SystemClock.elapsedRealtime()
                val shouldEmit = (rms == 0f && lastUiRmsValue != 0f) ||
                    (now - lastUiRmsEmitMs >= 80L && abs(rms - lastUiRmsValue) >= 0.08f)
                if (shouldEmit) {
                    lastUiRmsEmitMs = now
                    lastUiRmsValue = rms
                    _uiState.update { it.copy(rmsLevel = rms) }
                }
            }
        }
        scope.launch {
            JarvisSystemBridge.accessibilityConnected.collect {
                refreshDeviceSystemStatus()
            }
        }
        scope.launch {
            JarvisSystemBridge.notificationConnected.collect {
                refreshDeviceSystemStatus()
            }
        }
        scope.launch {
            JarvisSystemBridge.screenCaptureReady.collect { ready ->
                _uiState.update { it.copy(screenCaptureReady = ready) }
                if (ready && pendingLiveShareAfterConsent) {
                    pendingLiveShareAfterConsent = false
                    startLiveScreenSharingLoop()
                } else if (!ready && _uiState.value.isLiveScreenSharing) {
                    stopLiveScreenSharing(announce = false)
                }
            }
        }
        scope.launch {
            JarvisSystemBridge.activeNotifications.collect { items ->
                _uiState.update { it.copy(activeNotifications = items) }
            }
        }
        scope.launch {
            JarvisSystemBridge.incomingMessageEvents.collect { info ->
                handleIncomingMessage(info)
            }
        }
        scope.launch {
            JarvisSystemBridge.lastScreenLines.collect { lines ->
                _uiState.update { it.copy(lastScreenLines = lines) }
            }
        }
        scope.launch {
            JarvisSystemBridge.activeScreenPackage.collect { pkg ->
                if (pkg.isNotBlank() && pkg != appContext.packageName) {
                    lastExternalAppBeforeAction = pkg
                }
                _uiState.update { it.copy(activeScreenPackage = pkg) }
            }
        }
        scope.launch {
            JarvisSystemBridge.flashlightOn.collect { on ->
                _uiState.update { it.copy(flashlightOn = on) }
            }
        }
        scope.launch {
            JarvisSystemBridge.latestScreenshot.collect { bmp ->
                _uiState.update { it.copy(latestScreenshot = bmp) }
            }
        }
        scope.launch {
            JarvisSystemBridge.lastVisionTarget.collect { pt ->
                _uiState.update { it.copy(lastVisionTarget = pt) }
            }
        }
        scope.launch {
            apiKeyRepository.credentialsFlow.collect { creds ->
                _uiState.update {
                    it.copy(
                        savedGeminiApiKey = creds.userGeminiKey.orEmpty(),
                        hasSavedGeminiApiKey = creds.hasUserGeminiKey,
                        savedOpenRouterApiKey = creds.userOpenRouterKey.orEmpty(),
                        hasSavedOpenRouterApiKey = creds.hasOpenRouterKey,
                        preferredAiProvider = creds.preferredProvider,
                        openRouterModel = creds.openRouterModel,
                        customImageApiUrl = creds.customImageApiUrl
                    )
                }
            }
        }
        scope.launch {
            aiManager.activeProviderStatus.collect { status ->
                _uiState.update { it.copy(currentProviderLabel = status) }
            }
        }
        scope.launch {
            JarvisSystemBridge.wakeServiceRunning.collect { running ->
                _uiState.update { it.copy(isWakeServiceRunning = running) }
            }
        }
        scope.launch {
            JarvisSystemBridge.passiveListeningActive.collect { passive ->
                _uiState.update { it.copy(isPassiveListeningActive = passive) }
            }
        }
        scope.launch {
            JarvisSystemBridge.conversationModeActive.collect { active ->
                _uiState.update { it.copy(isConversationModeActive = active) }
            }
        }
        loadMemory()
        refreshDeviceSystemStatus()
        startSilentScreenWatcher()
    }

    fun saveUserGeminiApiKey(rawKey: String) {
        scope.launch {
            apiKeyRepository.saveApiKey(rawKey)
            _uiState.update {
                it.copy(
                    savedGeminiApiKey = rawKey.trim(),
                    hasSavedGeminiApiKey = rawKey.trim().isNotBlank(),
                    apiKeyTestResult = null
                )
            }
        }
    }

    fun testUserGeminiApiKey(enteredKey: String) {
        scope.launch {
            _uiState.update {
                it.copy(
                    isTestingApiKey = true,
                    apiKeyTestResult = null
                )
            }
            val result = aiManager.testGeminiKey(enteredKey)
            _uiState.update {
                it.copy(
                    isTestingApiKey = false,
                    apiKeyTestResult = result
                )
            }
        }
    }

    fun clearUserGeminiApiKey() {
        scope.launch {
            apiKeyRepository.clearApiKey()
            _uiState.update {
                it.copy(
                    savedGeminiApiKey = "",
                    hasSavedGeminiApiKey = false,
                    apiKeyTestResult = null
                )
            }
        }
    }

    fun saveUserOpenRouterApiKey(rawKey: String) {
        scope.launch {
            apiKeyRepository.saveOpenRouterKey(rawKey)
            _uiState.update {
                it.copy(
                    savedOpenRouterApiKey = rawKey.trim(),
                    hasSavedOpenRouterApiKey = rawKey.trim().isNotBlank(),
                    openRouterTestResult = null
                )
            }
        }
    }

    fun testUserOpenRouterApiKey(enteredKey: String, model: String) {
        scope.launch {
            _uiState.update {
                it.copy(
                    isTestingOpenRouterKey = true,
                    openRouterTestResult = null
                )
            }
            val cleanModel = ApiKeyRepository.sanitizeFreeOpenRouterModel(model)
            val result = aiManager.testOpenRouterKey(enteredKey, cleanModel)
            _uiState.update {
                it.copy(
                    isTestingOpenRouterKey = false,
                    openRouterTestResult = result
                )
            }
        }
    }

    fun clearUserOpenRouterApiKey() {
        scope.launch {
            apiKeyRepository.clearOpenRouterKey()
            _uiState.update {
                it.copy(
                    savedOpenRouterApiKey = "",
                    hasSavedOpenRouterApiKey = false,
                    openRouterTestResult = null
                )
            }
        }
    }

    fun savePreferredAiProvider(provider: AiProviderPreference) {
        scope.launch {
            apiKeyRepository.savePreferredProvider(provider)
            _uiState.update { it.copy(preferredAiProvider = provider) }
        }
    }

    fun saveOpenRouterModel(model: String) {
        scope.launch {
            val sanitized = ApiKeyRepository.sanitizeFreeOpenRouterModel(model)
            apiKeyRepository.saveOpenRouterModel(sanitized)
            _uiState.update { it.copy(openRouterModel = sanitized) }
        }
    }

    fun saveCustomImageApiUrl(rawUrl: String) {
        scope.launch {
            val cleaned = rawUrl.trim()
            apiKeyRepository.saveCustomImageApiUrl(cleaned)
            _uiState.update { it.copy(customImageApiUrl = cleaned) }
        }
    }

    // --- Live Typewriting Caption Lifecycle ---

    private fun updateLiveCaption(text: String) {
        captionClearJob?.cancel()
        _uiState.update {
            it.copy(
                liveActionCaption = text,
                liveCaptionIsDone = false
            )
        }
    }

    private fun finishLiveCaption(captionText: String = "Done.") {
        if (_uiState.value.voiceActivationState == VoiceActivationState.SPEAKING ||
            JarvisSystemBridge.ttsSpeaking.value
        ) {
            return
        }
        captionClearJob?.cancel()
        _uiState.update {
            it.copy(
                liveActionCaption = captionText,
                liveCaptionIsDone = true
            )
        }
        captionClearJob = scope.launch {
            delay(2000L)
            _uiState.update {
                it.copy(
                    liveActionCaption = "",
                    liveCaptionIsDone = false
                )
            }
        }
    }

    private fun clearLiveCaptionSoon(statusText: String? = null) {
        captionClearJob?.cancel()
        if (!statusText.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    liveActionCaption = statusText,
                    liveCaptionIsDone = false
                )
            }
        }
        captionClearJob = scope.launch {
            delay(2500L)
            _uiState.update {
                it.copy(
                    liveActionCaption = "",
                    liveCaptionIsDone = false
                )
            }
        }
    }

    /**
     * Speaks a question, answer, or action completion message in full (no cutoff timeout),
     * then strictly after the final TTS chunk's onDone() opens a silent 5-second Yellow Orb
     * follow-up conversation window so the user can reply naturally without waking again.
     */
    private fun speakWithFollowUp(text: String, playConfirmationAfter: Boolean = false) {
        val clean = text.trim()
        if (clean.isBlank()) {
            if (playConfirmationAfter) {
                SilentSpeechAudioController.playSingleConfirmationTone(
                    appContext,
                    _uiState.value.memory.settings.voiceMuted
                )
            }
            return
        }
        val state = _uiState.value
        if (!state.memory.settings.voiceMuted) {
            updateLiveCaption("Speaking...")
        }
        if (!state.hasAudioPermission || !speechManager.isRecognitionAvailable) {
            if (playConfirmationAfter) {
                speechManager.speakAndThen(clean, lockManualMicAfter = false) {
                    SilentSpeechAudioController.playSingleConfirmationTone(
                        appContext,
                        _uiState.value.memory.settings.voiceMuted
                    )
                    finishLiveCaption()
                }
            } else {
                speechManager.speak(clean)
            }
            return
        }
        speechManager.speakAndThen(clean, lockManualMicAfter = true) {
            openFiveSecondFollowUp(playConfirmationAfter = playConfirmationAfter)
        }
    }

    private fun openFiveSecondFollowUp(playConfirmationAfter: Boolean = false) {
        if (playConfirmationAfter) {
            SilentSpeechAudioController.playSingleConfirmationTone(
                appContext,
                _uiState.value.memory.settings.voiceMuted
            )
        }
        val state = _uiState.value
        if (state.pendingConfirmationStep != null || isAwaitingSystemUnlock) return
        if (state.autoChatState.isActive) {
            // Keep Mars quiet during Auto Chat instead of looping Listening -> Speaking
            JarvisSystemBridge.setManualListeningActive(false)
            _uiState.update { it.copy(liveActionCaption = "", liveCaptionIsDone = false) }
            return
        }
        if (!state.hasAudioPermission || !speechManager.isRecognitionAvailable) {
            JarvisSystemBridge.setManualListeningActive(false)
            finishLiveCaption()
            return
        }
        updateLiveCaption("Listening (5s)...")
        speechManager.startFollowUpConversationListening(
            hasPermission = state.hasAudioPermission,
            timeoutMs = 5_000L,
            onTimeout = {
                if (_uiState.value.voiceActivationState == VoiceActivationState.IDLE) {
                    _uiState.update {
                        it.copy(
                            liveActionCaption = "",
                            liveCaptionIsDone = false
                        )
                    }
                }
            }
        )
    }

    fun warmupTtsEngine() {
        speechManager.warmUpEngine()
    }

    private fun isPhoneLocked(): Boolean {
        val km = appContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return km?.isKeyguardLocked == true
    }

    private fun hasBiometricUnlock(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bm = appContext.getSystemService(BiometricManager::class.java)
            if (bm != null) {
                val res = runCatching {
                    bm.canAuthenticate(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG or
                            BiometricManager.Authenticators.BIOMETRIC_WEAK
                    )
                }.getOrDefault(BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE)
                return res == BiometricManager.BIOMETRIC_SUCCESS
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val bm = appContext.getSystemService(BiometricManager::class.java)
            if (bm != null) {
                @Suppress("DEPRECATION")
                val res = runCatching { bm.canAuthenticate() }.getOrDefault(BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE)
                return res == BiometricManager.BIOMETRIC_SUCCESS
            }
        }
        return appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
    }

    private suspend fun requestSystemUnlockThenResume(
        checkpointCommand: String,
        checkpointTotalSteps: Int,
        checkpointAppName: String,
        onUnlocked: suspend () -> Unit
    ) {
        if (checkpointTotalSteps > 0) {
            taskCheckpointManager.saveSilent(
                TaskCheckpoint(
                    planId = UUID.randomUUID().toString(),
                    rawCommand = checkpointCommand,
                    lastCompletedStepIndex = -1,
                    nextStepIndex = 0,
                    totalSteps = checkpointTotalSteps,
                    targetAppName = checkpointAppName.trim()
                )
            )
        }
        pendingUnlockAction = onUnlocked
        isAwaitingSystemUnlock = true
        val prompt = ExplainModeHelper.unlockPromptMessage(hasBiometricUnlock())
        updateLiveCaption("Unlock phone to continue...")
        _uiState.update {
            it.copy(
                aiRoutingState = AiRoutingState.Idle,
                isPlanRunning = false,
                lastSpokenResponse = prompt
            )
        }
        speechManager.speak(prompt)
        runCatching {
            val unlockIntent = Intent(appContext, LockScreenUnlockActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
            }
            appContext.startActivity(unlockIntent)
        }.onFailure { err ->
            Log.e(TAG, "Unable to launch system unlock handoff", err)
            handleSystemUnlockResult(unlocked = false)
        }
    }

    private fun handleSystemUnlockResult(unlocked: Boolean) {
        val action = pendingUnlockAction
        if (!isAwaitingSystemUnlock && action == null) return
        pendingUnlockAction = null
        isAwaitingSystemUnlock = false

        if (unlocked && action != null) {
            planExecutionJob?.cancel()
            planExecutionJob = scope.launch {
                updateLiveCaption("Unlocked. Continuing...")
                delay(450L)
                action()
            }
        } else {
            scope.launch { taskCheckpointManager.clearSilent() }
            JarvisSystemBridge.emitVisualGuide(VisualGuideCommand.HideAll)
            _uiState.update {
                it.copy(
                    aiRoutingState = AiRoutingState.Idle,
                    isPlanRunning = false,
                    liveActionCaption = "",
                    liveCaptionIsDone = false
                )
            }
        }
    }

    fun loadMemory() {
        scope.launch {
            val loaded = repository.loadMemory()
            val raw = repository.getRawJson()
            val meta = repository.getStorageMeta()
            val hasMic = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            _uiState.update {
                it.copy(
                    isLoading = false,
                    memory = loaded,
                    rawJson = raw,
                    storageMeta = meta,
                    hasAudioPermission = hasMic,
                    hasStoragePermission = storageScanner.hasStorageReadPermission(),
                    hasContactsPermission = deviceExecutor.hasContactsPermission(),
                    hasCallPhonePermission = deviceExecutor.hasCallPhonePermission(),
                    isSpeechServiceAvailable = speechManager.isRecognitionAvailable
                )
            }
            syncSpeechPreferences()
            autoChatManager.syncPreferences(
                appScope = AutoChatAppScope.fromStored(loaded.settings.autoChatAppScope),
                replyToAllInGroup = loaded.settings.autoChatReplyToAllInGroup
            )
            if (loaded.settings.autoStorageScan) {
                maybeRunAutoStorageScan()
            }
        }
    }

    private fun hasMicPermissionFast(): Boolean {
        val granted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (_uiState.value.hasAudioPermission != granted) {
            _uiState.update { it.copy(hasAudioPermission = granted) }
        }
        return granted
    }

    private fun cancelActiveThinkingForVoiceInput() {
        workingAnnouncementJob?.cancel()
        workingAnnouncementJob = null
        if (_uiState.value.aiRoutingState == AiRoutingState.Processing) {
            planExecutionJob?.cancel()
            planExecutionJob = null
            speechManager.cancelStreamingSpeech()
            _uiState.update {
                it.copy(
                    aiRoutingState = AiRoutingState.Idle,
                    isPlanRunning = false
                )
            }
        }
    }

    fun refreshDeviceSystemStatus(forceRefreshApps: Boolean = false) {
        statusRefreshJob?.cancel()
        statusRefreshJob = scope.launch(Dispatchers.IO) {
            val apps = runCatching {
                deviceExecutor.getInstalledLauncherApps(forceRefresh = forceRefreshApps)
            }.getOrElse { emptyList() }
            val accEnabled = JarvisSystemBridge.isAccessibilityEnabledInSettings(appContext)
            val notifEnabled = JarvisSystemBridge.isNotificationAccessEnabledInSettings(appContext)
            val overlayEnabled = Settings.canDrawOverlays(appContext)
            val hasMic = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            val hasStorage = storageScanner.hasStorageReadPermission()
            val hasContacts = deviceExecutor.hasContactsPermission()
            val hasCallPhone = deviceExecutor.hasCallPhonePermission()
            val volSummary = deviceExecutor.getVolumeSummary()
            _uiState.update {
                it.copy(
                    installedApps = apps,
                    accessibilityEnabled = accEnabled,
                    notificationAccessEnabled = notifEnabled,
                    overlayPermissionGranted = overlayEnabled,
                    hasAudioPermission = hasMic,
                    hasStoragePermission = hasStorage,
                    hasContactsPermission = hasContacts,
                    hasCallPhonePermission = hasCallPhone,
                    screenCaptureReady = JarvisSystemBridge.screenCaptureReady.value,
                    mediaVolumeSummary = volSummary
                )
            }
        }
    }

    fun setAudioPermissionGranted(granted: Boolean) {
        _uiState.update { it.copy(hasAudioPermission = granted) }
        syncSpeechPreferences()
    }

    fun setFloatingOrbState(active: Boolean, minimized: Boolean) {
        _uiState.update {
            it.copy(
                floatingOrbActive = active,
                floatingOrbMinimized = minimized
            )
        }
    }

    fun pauseFromMinimizedOrb() {
        _uiState.update {
            it.copy(
                floatingOrbMinimized = true,
                floatingOrbAlertPulse = false
            )
        }
        speechManager.stopPushToTalk()
    }

    fun activateFromFloatingOrb() {
        runCatching {
            _uiState.update {
                it.copy(
                    floatingOrbMinimized = false,
                    floatingOrbAlertPulse = false
                )
            }
            if (!hasMicPermissionFast()) {
                val msg = "Please grant Microphone permission inside Mars Jarvis to speak to the Floating Orb."
                showBanner(msg)
                speechManager.speak(msg)
                return
            }
            JarvisSystemBridge.emitVisualGuide(VisualGuideCommand.HideAll)
            if (speechManager.isActivelyCapturingTapSpeech) {
                speechManager.stopPushToTalk()
            } else {
                cancelActiveThinkingForVoiceInput()
                speechManager.startPushToTalk(true)
            }
            refreshDeviceSystemStatus()
        }.onFailure { err ->
            Log.e(TAG, "activateFromFloatingOrb failed: ${err.message}", err)
            showBanner("Could not activate voice right now.")
        }
    }

    fun startHoldToTalkFromOverlay() {
        runCatching {
            _uiState.update {
                it.copy(
                    floatingOrbMinimized = false,
                    floatingOrbAlertPulse = false
                )
            }
            if (!hasMicPermissionFast()) {
                val msg = "Please grant Microphone permission inside Mars Jarvis to speak to the Floating Orb."
                showBanner(msg)
                speechManager.speak(msg)
                return
            }
            JarvisSystemBridge.emitVisualGuide(VisualGuideCommand.HideAll)
            cancelActiveThinkingForVoiceInput()
            speechManager.startHoldToTalk(true)
        }.onFailure { err ->
            Log.e(TAG, "startHoldToTalkFromOverlay failed: ${err.message}", err)
            showBanner("Could not start Hold to Speak right now.")
        }
    }

    fun releaseHoldToTalkFromOverlay() {
        runCatching { speechManager.releaseHoldToTalk() }
            .onFailure { Log.e(TAG, "releaseHoldToTalkFromOverlay failed: ${it.message}", it) }
    }

    private fun syncSpeechPreferences() {
        val state = _uiState.value
        val settings = state.memory.settings
        speechManager.updateVoicePreferences(
            muted = settings.voiceMuted,
            speechRate = settings.speechRate,
            speechPitch = settings.speechPitch,
            hasPermission = state.hasAudioPermission,
            activePersona = AssistantVoicePersona.fromStored(settings.activeVoicePersona),
            marsVoiceName = settings.marsVoiceName,
            lunaVoiceName = settings.lunaVoiceName
        )
    }

    fun testVoice(persona: AssistantVoicePersona) {
        syncSpeechPreferences()
        speechManager.testVoice(persona)
    }

    fun navigateTo(section: AppSection) {
        if (section == AppSection.DEVICE || section == AppSection.TASKS || section == AppSection.HOME) {
            refreshDeviceSystemStatus()
        }
        _uiState.update { it.copy(activeSection = section) }
    }

    fun selectMemoryTab(tab: MemoryTab) {
        _uiState.update { it.copy(activeMemoryTab = tab) }
    }

    fun updateNoteSearchQuery(query: String) {
        _uiState.update { it.copy(noteSearchQuery = query) }
    }

    fun setTaskPriorityFilter(priority: TaskPriority?) {
        _uiState.update { it.copy(taskPriorityFilter = priority) }
    }

    fun setTaskStatusFilter(filter: TaskStatusFilter) {
        _uiState.update { it.copy(taskStatusFilter = filter) }
    }

    fun clearBanner() {
        _uiState.update { it.copy(statusBannerMessage = null) }
    }

    fun clearAiError() {
        _uiState.update { it.copy(aiRoutingState = AiRoutingState.Idle) }
    }

    private fun showBanner(message: String) {
        _uiState.update { it.copy(statusBannerMessage = message) }
    }

    // --- 1. Smart Suggestions When User Cannot Find Button ---

    fun scanScreenSuggestionsNow() {
        scope.launch {
            updateLiveCaption("Scanning your screen for options...")
            val options = visionLocator.extractScreenOptions(5)
            if (options.isEmpty()) {
                val msg = "I could not find any interactive buttons on the current screen. Ensure Accessibility or Screen Vision is enabled."
                _uiState.update {
                    it.copy(
                        screenSuggestions = emptyList(),
                        suggestionPrompt = null,
                        lastSpokenResponse = msg
                    )
                }
                speakWithFollowUp(msg)
                finishLiveCaption()
                return@launch
            }
            val listText = options.joinToString(", ") { "${it.number}. ${it.label}" }
            val prompt = "I can see ${options.size} options. Which one did you mean? $listText"
            _uiState.update {
                it.copy(
                    screenSuggestions = options,
                    suggestionPrompt = "Did you mean one of these?",
                    lastSpokenResponse = prompt
                )
            }
            speakWithFollowUp(prompt)
            finishLiveCaption()
        }
    }

    fun selectScreenSuggestion(option: ScreenSuggestionOption) {
        scope.launch {
            updateLiveCaption("Opening ${option.label}...")
            val accService = JarvisSystemBridge.getAccessibilityService()
            val clicked = accService?.clickNodeByTarget(option.label) == true ||
                (accService != null && option.xPx > 0 && option.yPx > 0 &&
                    accService.tapAtCoordinates(option.xPx.toFloat(), option.yPx.toFloat()))

            _uiState.update {
                it.copy(
                    screenSuggestions = emptyList(),
                    suggestionPrompt = null,
                    lastSpokenResponse = if (clicked) "Selected ${option.label}." else "Could not tap ${option.label}."
                )
            }
            if (clicked) {
                val idx = _uiState.value.currentPlanStepIndex
                if (_uiState.value.recoveryStep != null && idx >= 0) {
                    speechManager.speak("Selected ${option.label}.")
                    finishLiveCaption()
                    updatePlanStep(idx, PlanStepStatus.DONE, "Selected suggestion: ${option.label}")
                    _uiState.update { it.copy(recoveryStep = null, recoveryPromptMessage = null, isPlanRunning = true) }
                    planExecutionJob?.cancel()
                    planExecutionJob = scope.launch {
                        delay(450L)
                        executePlanFromIndex(startIndex = idx + 1)
                    }
                } else {
                    speakWithFollowUp("Selected ${option.label}.")
                    finishLiveCaption()
                }
            } else {
                speakWithFollowUp("I could not tap ${option.label}.")
                finishLiveCaption()
            }
        }
    }

    fun dismissScreenSuggestions() {
        _uiState.update {
            it.copy(
                screenSuggestions = emptyList(),
                suggestionPrompt = null
            )
        }
    }

    // --- 2. Auto Task: Incoming Message Alert ---

    private fun handleIncomingMessage(info: ActiveNotificationInfo) {
        if (_uiState.value.autoChatState.isActive || autoChatManager.shouldSuppressAlertFor(info)) return
        if (!_uiState.value.memory.settings.autoMessageAlert) return
        val alert = IncomingMessageAlert(
            key = info.key,
            appPackage = info.appPackage,
            appLabel = info.appLabel,
            senderName = info.title,
            messageText = info.text,
            canDirectReply = info.canDirectReply,
            postTime = info.postTime
        )
        updateLiveCaption("Reading your new message...")
        vibrateGently()

        // Expand/glow orb so user sees card & light pulse at edge
        _uiState.update {
            it.copy(
                incomingMessageAlert = alert,
                suggestedReplies = emptyList(),
                isGeneratingReplies = false,
                floatingOrbAlertPulse = true,
                floatingOrbMinimized = false
            )
        }
        val expandIntent = Intent(appContext, MarsFloatingService::class.java).apply {
            action = MarsFloatingService.ACTION_EXPAND
        }
        if (Settings.canDrawOverlays(appContext) && _uiState.value.floatingOrbActive) {
            runCatching { appContext.startService(expandIntent) }
        }

        val spoken = "You have a new message from ${info.title} on ${info.appLabel}. Would you like me to suggest a reply or will you type it yourself?"
        _uiState.update { it.copy(lastSpokenResponse = spoken) }
        speakWithFollowUp(spoken)
        finishLiveCaption()
    }

    fun suggestRepliesForAlert() {
        val alert = _uiState.value.incomingMessageAlert ?: return
        scope.launch {
            updateLiveCaption("Preparing reply suggestions...")
            _uiState.update { it.copy(isGeneratingReplies = true) }
            val replies = visionLocator.suggestMessageReplies(
                appLabel = alert.appLabel,
                senderName = alert.senderName,
                messageText = alert.messageText
            )
            _uiState.update {
                it.copy(
                    isGeneratingReplies = false,
                    suggestedReplies = replies
                )
            }
            val summary = "Here are three reply options. " +
                replies.joinToString(". ") { "${it.tone}: ${it.text}" } +
                ". Please select one."
            speakWithFollowUp(summary)
            finishLiveCaption()
        }
    }

    fun sendSuggestedReply(reply: SuggestedReplyOption) {
        val alert = _uiState.value.incomingMessageAlert ?: return
        scope.launch {
            updateLiveCaption("Sending your reply...")
            val sentDirect = JarvisSystemBridge.sendDirectReply(appContext, alert.key, reply.text)
            if (sentDirect) {
                _uiState.update {
                    it.copy(
                        incomingMessageAlert = null,
                        suggestedReplies = emptyList(),
                        floatingOrbAlertPulse = false,
                        lastSpokenResponse = "Reply sent to ${alert.senderName}: ${reply.text}"
                    )
                }
                speakWithFollowUp("Reply sent to ${alert.senderName}.")
                finishLiveCaption()
                return@launch
            }

            // Fallback: open notification app and type/send via Accessibility
            val opened = JarvisSystemBridge.openNotificationContent(alert.key) ||
                deviceExecutor.openAppByPackage(alert.appPackage)
            if (opened) {
                delay(900L)
                val acc = JarvisSystemBridge.getAccessibilityService()
                val typed = acc?.typeIntoField(reply.text, "message") == true ||
                    acc?.typeIntoFocusedField(reply.text) == true
                if (typed) {
                    delay(350L)
                    acc.clickNodeByTarget("Send")
                }
            }
            _uiState.update {
                it.copy(
                    incomingMessageAlert = null,
                    suggestedReplies = emptyList(),
                    floatingOrbAlertPulse = false,
                    lastSpokenResponse = "Prepared reply in ${alert.appLabel}."
                )
            }
            speakWithFollowUp("I have entered your reply in ${alert.appLabel}.")
            finishLiveCaption()
        }
    }

    fun openAppForUserReply() {
        val alert = _uiState.value.incomingMessageAlert ?: return
        updateLiveCaption("Opening ${alert.appLabel}...")
        JarvisSystemBridge.openNotificationContent(alert.key) ||
            deviceExecutor.openAppByPackage(alert.appPackage)
        _uiState.update {
            it.copy(
                incomingMessageAlert = null,
                suggestedReplies = emptyList(),
                floatingOrbAlertPulse = false
            )
        }
        finishLiveCaption()
    }

    fun dismissMessageAlert() {
        _uiState.update {
            it.copy(
                incomingMessageAlert = null,
                suggestedReplies = emptyList(),
                isGeneratingReplies = false,
                floatingOrbAlertPulse = false
            )
        }
    }

    private fun vibrateGently() {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(180L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(180L)
            }
        }
    }

    // --- 3. Real Green Scan Animation — Phone Storage Scan ---

    private fun maybeRunAutoStorageScan() {
        val now = System.currentTimeMillis()
        if (now - lastAutoScanEpochMs < 6 * 60 * 60 * 1000L) return
        lastAutoScanEpochMs = now
        startStorageScan()
    }

    fun startStorageScan() {
        storageScanJob?.cancel()
        val currentPkg = _uiState.value.activeScreenPackage
        if (currentPkg.isNotBlank() && currentPkg != appContext.packageName) {
            lastExternalAppBeforeAction = currentPkg
        }

        storageScanJob = scope.launch {
            _uiState.update {
                it.copy(
                    isStorageScanning = true,
                    storageScanProgress = 5,
                    storageScanResult = null
                )
            }
            updateLiveCaption("Scanning your storage... 5%...")
            val result = storageScanner.scanStorage { pct, caption ->
                _uiState.update { it.copy(storageScanProgress = pct) }
                updateLiveCaption(caption)
            }
            _uiState.update {
                it.copy(
                    isStorageScanning = false,
                    storageScanProgress = 100,
                    storageScanResult = result,
                    lastSpokenResponse = result.summarySpeech
                )
            }
            speakWithFollowUp(result.summarySpeech)
            finishLiveCaption()
        }
    }

    fun clearScannedStorageCache() {
        scope.launch {
            updateLiveCaption("Clearing cached files...")
            val freed = storageScanner.clearSafeCacheOnly()
            val formatted = StorageScanner.formatSize(freed)
            val msg = "I have cleared $formatted of cached data. Your personal photos and videos remain safe."
            _uiState.update {
                it.copy(
                    storageScanResult = null,
                    lastSpokenResponse = msg
                )
            }
            speakWithFollowUp(msg)
            finishLiveCaption()
        }
    }

    fun leaveStorageAsIs() {
        _uiState.update {
            it.copy(
                storageScanResult = null,
                isStorageScanning = false
            )
        }
        val returnPkg = lastExternalAppBeforeAction
        if (returnPkg.isNotBlank() && returnPkg != appContext.packageName) {
            deviceExecutor.openAppByPackage(returnPkg)
        }
        speakWithFollowUp("Storage left unchanged.")
    }

    // --- 4. Share Screen Like Gemini — Live Screen Assist ---

    fun toggleLiveScreenSharing() {
        if (_uiState.value.isLiveScreenSharing) {
            stopLiveScreenSharing(announce = true)
        } else {
            startLiveScreenSharing()
        }
    }

    fun startLiveScreenSharing() {
        if (!JarvisSystemBridge.screenCaptureReady.value) {
            pendingLiveShareAfterConsent = true
            updateLiveCaption("Requesting screen share permission...")
            speechManager.speak("Please approve screen sharing to allow me to see your screen.")
            JarvisSystemBridge.requestMediaProjectionFromOverlay()
            return
        }
        startLiveScreenSharingLoop()
    }

    private fun startLiveScreenSharingLoop() {
        liveShareJob?.cancel()
        _uiState.update {
            it.copy(
                isLiveScreenSharing = true,
                liveScreenObservation = "Live screen assist active."
            )
        }
        updateLiveCaption("Live screen sharing active...")
        speechManager.speak("Screen sharing is active. I can see your screen now.")

        liveShareJob = scope.launch {
            var lastSpokenObservation = ""
            while (true) {
                delay(4500L)
                val current = _uiState.value
                if (!current.isLiveScreenSharing) break
                if (current.isPlanRunning ||
                    current.voiceActivationState == VoiceActivationState.LISTENING_COMMAND ||
                    current.voiceActivationState == VoiceActivationState.SPEAKING
                ) {
                    continue
                }
                val bmp = visionLocator.captureCurrentScreen() ?: continue
                updateLiveCaption("Analyzing your current screen...")
                val obs = visionLocator.describeLiveScreen(
                    bitmap = bmp,
                    activePackage = current.activeScreenPackage,
                    screenLines = current.lastScreenLines,
                    previousSummary = lastSpokenObservation
                )
                if (obs.isNotBlank() && obs != "SAME_SCREEN" &&
                    !obs.equals(lastSpokenObservation, ignoreCase = true)
                ) {
                    lastSpokenObservation = obs
                    _uiState.update {
                        it.copy(
                            liveScreenObservation = obs,
                            lastSpokenResponse = obs
                        )
                    }
                    speechManager.speak(obs)
                }
                finishLiveCaption()
            }
        }
    }

    fun stopLiveScreenSharing(announce: Boolean = true) {
        pendingLiveShareAfterConsent = false
        liveShareJob?.cancel()
        liveShareJob = null
        JarvisSystemBridge.updateLatestScreenshot(null, null)
        val stopIntent = Intent(appContext, JarvisScreenCaptureService::class.java).apply {
            action = JarvisScreenCaptureService.ACTION_STOP
        }
        runCatching { appContext.startService(stopIntent) }
        _uiState.update {
            it.copy(
                isLiveScreenSharing = false,
                liveScreenObservation = "",
                latestScreenshot = null
            )
        }
        if (announce) {
            speechManager.speak("Screen sharing stopped. I can no longer see your screen.")
        }
        finishLiveCaption()
    }

    // --- Voice Controls ---

    fun triggerPushToTalk() {
        val hasMic = hasMicPermissionFast()
        JarvisSystemBridge.emitVisualGuide(VisualGuideCommand.HideAll)
        if (speechManager.isActivelyCapturingTapSpeech) {
            speechManager.stopPushToTalk()
        } else {
            cancelActiveThinkingForVoiceInput()
            speechManager.startPushToTalk(hasMic)
        }
        refreshDeviceSystemStatus()
    }

    fun startHoldToTalk() {
        val hasMic = hasMicPermissionFast()
        JarvisSystemBridge.emitVisualGuide(VisualGuideCommand.HideAll)
        cancelActiveThinkingForVoiceInput()
        speechManager.startHoldToTalk(hasMic)
    }

    fun releaseHoldToTalk() {
        speechManager.releaseHoldToTalk()
    }

    fun stopPushToTalk() {
        speechManager.stopPushToTalk()
    }

    fun toggleContinuousListening() {
        val current = _uiState.value.memory.settings.continuousListening
        val next = !current
        scope.launch {
            if (next && !_uiState.value.hasAudioPermission) {
                showBanner("Microphone permission is required for passive always-listen mode.")
                return@launch
            }
            val updated = repository.editMemory { mem ->
                mem.copy(settings = mem.settings.copy(continuousListening = next))
            }
            refreshAfterMemoryChange(updated)
            syncWakeServiceState(enabled = next, wakeWord = updated.settings.wakeWord)
            showBanner(
                if (next) {
                    "Silent mic wake trigger active for '${updated.settings.wakeWord}' (zero beeps)."
                } else {
                    "Manual Mode active — tap Orb or Mic anytime to wake."
                }
            )
        }
    }

    fun syncWakeServiceWithCurrentSettings() {
        val state = _uiState.value
        syncWakeServiceState(
            enabled = state.memory.settings.continuousListening && state.hasAudioPermission,
            wakeWord = state.memory.settings.wakeWord
        )
    }

    private fun syncWakeServiceState(enabled: Boolean, wakeWord: String) {
        if (!_uiState.value.hasAudioPermission) {
            runCatching { appContext.stopService(Intent(appContext, JarvisWakeService::class.java)) }
            return
        }
        // Keep JarvisWakeService running in either Silent Mic Wake Trigger or Manual Mode
        val intent = Intent(appContext, JarvisWakeService::class.java).apply {
            action = JarvisWakeService.ACTION_SET_PASSIVE_MODE
            putExtra(JarvisWakeService.EXTRA_WAKE_WORD, wakeWord)
            putExtra(JarvisWakeService.EXTRA_PASSIVE_ENABLED, enabled)
        }
        runCatching { ContextCompat.startForegroundService(appContext, intent) }
            .onFailure { Log.w(TAG, "Deferred JarvisWakeService start: ${it.message}") }
    }

    /**
     * Gemini-style wake: lights up the screen edge glow immediately and opens a single
     * clean command-listening window without annoying TTS delays or repeated beeps.
     */
    fun wakeWithEdgeGlowAndListen(wakeWord: String) {
        val hasMic = hasMicPermissionFast()
        if (Settings.canDrawOverlays(appContext) && JarvisSystemBridge.wakeServiceRunning.value) {
            val glowIntent = Intent(appContext, JarvisWakeService::class.java).apply {
                action = JarvisWakeService.ACTION_PULSE_EDGE_GLOW
                putExtra(JarvisWakeService.EXTRA_WAKE_WORD, wakeWord)
            }
            runCatching { appContext.startService(glowIntent) }
        }
        cancelActiveThinkingForVoiceInput()
        _uiState.update {
            it.copy(
                floatingOrbMinimized = false,
                floatingOrbAlertPulse = false,
                partialTranscript = "",
                liveActionCaption = "Listening...",
                liveCaptionIsDone = false
            )
        }
        speechManager.startPushToTalk(hasMic, playWakeChime = true)
        refreshDeviceSystemStatus()
    }

    fun handleWakeServicePromptOnly(wakeWord: String) {
        wakeWithEdgeGlowAndListen(wakeWord)
    }

    fun handleWakeServiceCommand(transcript: String, fromActiveConversation: Boolean) {
        if (transcript.isBlank()) {
            if (!fromActiveConversation) {
                handleWakeServicePromptOnly(_uiState.value.memory.settings.wakeWord)
            }
            return
        }
        processAndPersistCommand(
            rawInput = transcript,
            source = if (fromActiveConversation) "CONVERSATION" else "WAKE_VOICE",
            requireWakeWord = false
        )
    }

    fun toggleMute() {
        val nextMuted = !_uiState.value.memory.settings.voiceMuted
        scope.launch {
            val updated = repository.editMemory { mem ->
                mem.copy(settings = mem.settings.copy(voiceMuted = nextMuted))
            }
            refreshAfterMemoryChange(updated)
            syncSpeechPreferences()
            showBanner(if (nextMuted) "Spoken responses muted." else "Spoken responses active.")
        }
    }

    fun executeTextCommand(command: String) {
        if (command.isBlank()) return
        processAndPersistCommand(command, source = "TEXT", requireWakeWord = false)
    }

    private fun handleTranscript(transcript: String, isContinuousMode: Boolean) {
        processAndPersistCommand(
            rawInput = transcript,
            source = "VOICE",
            requireWakeWord = isContinuousMode
        )
    }

    private fun pauseForUserWait() {
        workingAnnouncementJob?.cancel()
        workingAnnouncementJob = null
        planExecutionJob?.cancel()
        planExecutionJob = null
        speechManager.cancelStreamingSpeech()
        val hasMic = hasMicPermissionFast()
        val reply = "I'm listening"
        _uiState.update {
            it.copy(
                aiRoutingState = AiRoutingState.Idle,
                isPlanRunning = false,
                lastSpokenResponse = reply,
                liveActionCaption = reply,
                liveCaptionIsDone = false
            )
        }
        syncSpeechPreferences()
        speechManager.speakAndThen(reply, lockManualMicAfter = true) {
            if (!hasMic || !speechManager.isRecognitionAvailable) {
                JarvisSystemBridge.setManualListeningActive(false)
                return@speakAndThen
            }
            updateLiveCaption("I'm listening...")
            speechManager.startFollowUpConversationListening(
                hasPermission = true,
                timeoutMs = VoiceTurnGateHelper.PAUSE_EXTEND_LISTEN_MS,
                onTimeout = {
                    if (_uiState.value.voiceActivationState == VoiceActivationState.IDLE) {
                        _uiState.update {
                            it.copy(liveActionCaption = "", liveCaptionIsDone = false)
                        }
                    }
                }
            )
        }
    }

    private fun processAndPersistCommand(
        rawInput: String,
        source: String,
        requireWakeWord: Boolean
    ) {
        val currentMem = _uiState.value.memory
        val currentWake = currentMem.settings.wakeWord.ifBlank { "tony" }
        val isAutoChatActive = _uiState.value.autoChatState.isActive

        // 0. Immediate force-stop / close Mars Jarvis ("Close now")
        if (ScreenCommandHelper.isCloseNowCommand(rawInput, currentWake)) {
            closeMarsNow()
            return
        }

        // 0A. Auto Chat Mode Commands (Start / Scope / Group Reply / Inject / Stop)
        when (val acCmd = AutoChatParser.parseCommand(rawInput, currentWake, isAutoChatActive)) {
            AutoChatCommand.Stop -> {
                if (isAutoChatActive) {
                    stopAutoChat()
                    return
                }
            }
            is AutoChatCommand.SetReplyToAllInGroup -> {
                setAutoChatReplyToAllInGroup(acCmd.enabled, announce = true)
                return
            }
            is AutoChatCommand.InjectMessage -> {
                if (isAutoChatActive) {
                    autoChatManager.injectUserMessage(acCmd.message)
                    return
                }
            }
            is AutoChatCommand.StartAppScope -> {
                speechManager.finishFollowUpConversationListening()
                val chosenScope = acCmd.appScope ?: AutoChatAppScope.fromStored(currentMem.settings.autoChatAppScope)
                if (acCmd.appScope != null) {
                    updateAutoChatAppScope(chosenScope)
                }
                autoChatManager.startForAppScope(chosenScope)
                return
            }
            AutoChatCommand.StartCurrentScreen -> {
                speechManager.finishFollowUpConversationListening()
                autoChatManager.startCurrentScreenChat()
                return
            }
            is AutoChatCommand.StartNamedContact -> {
                speechManager.finishFollowUpConversationListening()
                autoChatManager.startNamedContactChat(acCmd.contactName, acCmd.appHint)
                return
            }
            null -> Unit
        }

        // 0B. Persistent Conversation Memory wipe ("Mars forget everything")
        if (ConversationMemoryHelper.isForgetEverythingCommand(rawInput, currentWake)) {
            forgetEverything()
            return
        }

        val inFollowUp = JarvisSystemBridge.conversationModeActive.value
        val addressedMars = JarvisCommandProcessor.containsAnyWakeTrigger(rawInput, currentWake)

        // 0C. Immediate pause when user says "Wait" or "Hold on"
        if ((!requireWakeWord || inFollowUp || addressedMars) &&
            VoiceTurnGateHelper.isPauseHoldOnPhrase(rawInput, currentWake)
        ) {
            pauseForUserWait()
            return
        }
        if ((!requireWakeWord || inFollowUp) &&
            JarvisCommandProcessor.isStopConversationPhrase(rawInput, currentWake)
        ) {
            speechManager.finishFollowUpConversationListening()
            val farewell = "Okay, listening stopped. Say 'Mars' or '$currentWake' whenever you need me."
            _uiState.update {
                it.copy(
                    aiRoutingState = AiRoutingState.Idle,
                    isPlanRunning = false,
                    currentPlanStepIndex = -1,
                    pendingConfirmationStep = null,
                    recoveryStep = null,
                    recoveryPromptMessage = null,
                    lastSpokenResponse = farewell
                )
            }
            speechManager.speak(farewell)
            clearLiveCaptionSoon("Standing by")
            return
        }

        val lowerTrimmed = rawInput.trim().lowercase()

        // Interactive Smart Suggestions voice selection ("1", "option 2", "Settings", etc.)
        val suggestions = _uiState.value.screenSuggestions
        // Live Explain / Spotlight voice controls (Next, Back, Stop, Cancel, Exit Explain, Tap it for me)
        val explainCtrl = if (
            isExplainSpotlightActive ||
            explainDoJob?.isActive == true ||
            waitingForFinalUserTap ||
            waitingForCandidateConfirm
        ) {
            ExplainAndDoPlanner.parseControlCommand(rawInput)
        } else {
            null
        }
        if (explainCtrl != null) {
            handleExplainControlCommand(explainCtrl)
            return
        }

        if (suggestions.isNotEmpty()) {
            val matchedByNumber = parseSpokenOptionIndex(lowerTrimmed)
                ?.let { idx -> suggestions.getOrNull(idx - 1) }
            val matchedByLabel = suggestions.firstOrNull {
                lowerTrimmed.contains(it.label.lowercase())
            }
            val hit = matchedByNumber ?: matchedByLabel
            if (hit != null) {
                selectScreenSuggestion(hit)
                return
            }
        }

        // Interactive Incoming Message Alert voice shortcuts
        if (_uiState.value.incomingMessageAlert != null) {
            when {
                lowerTrimmed.contains("suggest") -> {
                    suggestRepliesForAlert()
                    return
                }
                lowerTrimmed.contains("type it") || lowerTrimmed.contains("myself") -> {
                    openAppForUserReply()
                    return
                }
                _uiState.value.suggestedReplies.isNotEmpty() -> {
                    val replies = _uiState.value.suggestedReplies
                    val picked = when {
                        lowerTrimmed.contains("short") || lowerTrimmed == "1" -> replies.getOrNull(0)
                        lowerTrimmed.contains("funny") || lowerTrimmed == "2" -> replies.getOrNull(1)
                        lowerTrimmed.contains("formal") || lowerTrimmed == "3" -> replies.getOrNull(2)
                        else -> null
                    }
                    if (picked != null) {
                        sendSuggestedReply(picked)
                        return
                    }
                }
            }
        }

        // Interactive Storage Scan voice shortcuts
        if (_uiState.value.storageScanResult != null) {
            when {
                lowerTrimmed.contains("clear") -> {
                    clearScannedStorageCache()
                    return
                }
                lowerTrimmed.contains("leave") || lowerTrimmed == "no" -> {
                    leaveStorageAsIs()
                    return
                }
            }
        }

        if (_uiState.value.recoveryStep != null) {
            when {
                lowerTrimmed.contains("try again") || lowerTrimmed == "retry" -> {
                    retryRecoveryStep()
                    return
                }
                lowerTrimmed.contains("skip") -> {
                    skipRecoveryStep()
                    return
                }
                lowerTrimmed.contains("cancel") || lowerTrimmed.contains("stop") || lowerTrimmed.contains("abort") -> {
                    abortActivePlan()
                    return
                }
            }
        }
        if (_uiState.value.pendingConfirmationStep != null) {
            val wakeWord = _uiState.value.memory.settings.wakeWord.ifBlank { "tony" }
            when (JarvisCommandProcessor.parseVoiceConfirmationDecision(rawInput, wakeWord)) {
                VoiceConfirmationDecision.YES -> {
                    confirmPendingStep()
                    return
                }
                VoiceConfirmationDecision.NO -> {
                    cancelPendingConfirmation(spokenMsg = "Cancelled.")
                    return
                }
                VoiceConfirmationDecision.SKIP -> {
                    skipPendingStep()
                    return
                }
                VoiceConfirmationDecision.UNKNOWN -> {
                    // Keep listening in the active 10-second confirmation window until Yes/No or timeout
                    speechManager.rearmConfirmationListeningIfActive()
                    return
                }
            }
        }

        scope.launch {
            val current = _uiState.value.memory
            val wakeWord = current.settings.wakeWord.ifBlank { "tony" }
            if (requireWakeWord && !JarvisCommandProcessor.containsAnyWakeTrigger(rawInput, wakeWord)) {
                return@launch
            }

            val cleanPrompt = if (JarvisCommandProcessor.containsAnyWakeTrigger(rawInput, wakeWord)) {
                JarvisCommandProcessor.stripAnyWakeTrigger(rawInput, wakeWord)
            } else {
                rawInput.trim()
            }

            if (cleanPrompt.isBlank()) {
                handleWakeServicePromptOnly(wakeWord)
                return@launch
            }

            // Resolve pronouns & active entity references ("play it", "call him", "open am")
            val resolvedQuery = ConversationMemoryHelper.resolveEntityReference(
                rawInput = cleanPrompt,
                snapshot = latestMemorySnapshot
            )
            if (resolvedQuery.directYouTubePlayQuery != null) {
                executeDirectMemoryYouTubePlay(
                    userUtterance = cleanPrompt,
                    mediaQuery = resolvedQuery.directYouTubePlayQuery,
                    source = source
                )
                return@launch
            }
            val effectivePrompt = resolvedQuery.resolvedPrompt.ifBlank { cleanPrompt }

            val cleanLower = effectivePrompt.lowercase()
            when {
                cleanLower in listOf(
                    "i cannot see it", "i can't see it", "cannot see it", "can't see it",
                    "where is it", "i cannot find it", "i can't find it", "cannot find it",
                    "can't find it", "show options", "scan options", "scan screen options"
                ) -> {
                    scanScreenSuggestionsNow()
                    return@launch
                }
                cleanLower in listOf(
                    "scan phone storage", "scan storage", "check storage",
                    "scan my storage", "clean storage", "scan files"
                ) -> {
                    startStorageScan()
                    return@launch
                }
                cleanLower in listOf("share screen", "start sharing screen", "start screen share", "live screen assist") -> {
                    startLiveScreenSharing()
                    return@launch
                }
                cleanLower in listOf("stop sharing", "stop sharing screen", "stop screen share") -> {
                    stopLiveScreenSharing(announce = true)
                    return@launch
                }
                JarvisCommandProcessor.isHideOrbPhrase(rawInput, wakeWord) -> {
                    MarsFloatingService.cancelRestartAndMarkStopped(appContext)
                    updateSettings { it.copy(floatingOrbEnabled = false) }
                    runCatching {
                        val stopIntent = Intent(appContext, MarsFloatingService::class.java).apply {
                            action = MarsFloatingService.ACTION_STOP
                        }
                        appContext.startService(stopIntent)
                    }
                    setFloatingOrbState(active = false, minimized = false)
                    val msg = "Floating orb hidden."
                    _uiState.update { it.copy(lastSpokenResponse = msg) }
                    speechManager.speak(msg)
                    return@launch
                }
                JarvisCommandProcessor.isShowOrbPhrase(rawInput, wakeWord) -> {
                    updateSettings { it.copy(floatingOrbEnabled = true) }
                    if (Settings.canDrawOverlays(appContext)) {
                        runCatching {
                            val startIntent = Intent(appContext, MarsFloatingService::class.java).apply {
                                action = MarsFloatingService.ACTION_EXPAND
                            }
                            ContextCompat.startForegroundService(appContext, startIntent)
                        }
                        val msg = "Floating orb shown."
                        _uiState.update { it.copy(lastSpokenResponse = msg) }
                        speakWithFollowUp(msg)
                    } else {
                        val msg = "Please grant display over other apps permission in Settings to show the floating orb."
                        _uiState.update { it.copy(lastSpokenResponse = msg) }
                        showBanner(msg)
                        speechManager.speak(msg)
                    }
                    return@launch
                }
            }

            // Replay any learned screen-recording skill matching this spoken or typed command
            val matchedSkill = JarvisCommandProcessor.findMatchingLearnedSkill(
                rawPrompt = effectivePrompt,
                skills = current.learnedCommands
            )
            if (matchedSkill != null) {
                executeLearnedSkill(matchedSkill.id, source = source)
                return@launch
            }

            // Instant local fast-path for phone calls, contacts lookup, and *number# ("star") dialing
            val fastCheck = JarvisCommandProcessor.processCommand(
                rawCommand = effectivePrompt,
                currentMemory = current,
                requireWakeWord = false
            )
            if (fastCheck.intentName == "DEVICE_CALL_OR_DIAL" && fastCheck.deviceAction != null) {
                val out = executeLocalDeviceAction(fastCheck.deviceAction)
                conversationMemoryStore.recordTurn(cleanPrompt, out.message)
                persistCommandResult(
                    rawInput = cleanPrompt,
                    source = source,
                    intentName = "DEVICE_CALL_OR_DIAL",
                    spokenResponse = out.message,
                    updatedMemory = _uiState.value.memory,
                    navigateTo = null,
                    noteSearchQuery = null
                )
                if (out.success) {
                    SilentSpeechAudioController.playSingleConfirmationTone(
                        appContext,
                        _uiState.value.memory.settings.voiceMuted
                    )
                    finishLiveCaption(out.message)
                } else {
                    if (!deviceExecutor.hasContactsPermission() || !deviceExecutor.hasCallPhonePermission()) {
                        JarvisSystemBridge.requestPhoneContactsPermissionFromOverlay()
                    }
                    clearLiveCaptionSoon(out.message)
                }
                return@launch
            }

            // Jarvis-style Copy Text to Keyboard / Clipboard
            val copyRequest = ClipboardCommandHelper.parseCopyCommand(cleanPrompt)
            if (copyRequest != null) {
                handleCopyCommand(copyRequest, rawInput = cleanPrompt, source = source)
                return@launch
            }

            // Jarvis-style Paste from Clipboard into focused/best input box
            if (ClipboardCommandHelper.isPasteCommand(cleanPrompt)) {
                handlePasteCommand(rawInput = cleanPrompt, source = source)
                return@launch
            }

            // Explain & Do Mode ("Show me how to [TASK] in [APP]", "Explain how to [TASK]")
            val explainDoRequest = ExplainAndDoPlanner.parseExplainAndDoRequest(cleanPrompt)
            if (explainDoRequest != null) {
                startExplainAndDoMode(
                    request = explainDoRequest,
                    rawInput = cleanPrompt,
                    source = source
                )
                return@launch
            }

            // Direct action on whatever is currently visible on the screen ("[action] on the current screen")
            val screenAction = ScreenCommandHelper.extractScreenAction(cleanPrompt, wakeWord)
            if (screenAction != null) {
                executeCurrentScreenAction(screenAction, rawInput = cleanPrompt, source = source)
                return@launch
            }

            // Universal Explain Mode for anything visible on screen (text, buttons, icons, toggles, images, etc.)
            val explainRequest = ExplainModeHelper.parseExplainRequest(cleanPrompt)
            if (explainRequest != null) {
                runExplainMode(
                    request = explainRequest,
                    rawInput = cleanPrompt,
                    source = source
                )
                return@launch
            }

            if (duplicateCommandGuard.shouldSuppress(effectivePrompt)) {
                return@launch
            }

            // Route EVERY other user message through General AI Brain (Streaming + 1h Cache + 30-Turn Memory + Screen Context + Actions)
            runGeneralAssistantOrAction(
                command = effectivePrompt,
                displayUserText = cleanPrompt,
                source = source,
                switchToTasksTab = false,
                hasPronounReference = resolvedQuery.matchedEntity != null
            )
        }
    }

    private suspend fun executeDirectMemoryYouTubePlay(
        userUtterance: String,
        mediaQuery: String,
        source: String
    ) {
        val steps = listOf(
            UniversalPlanStep(
                stepNumber = 1,
                verb = UniversalVerb.OPEN,
                target = "YouTube",
                description = "Open YouTube"
            ),
            UniversalPlanStep(
                stepNumber = 2,
                verb = UniversalVerb.SEARCH,
                target = "YouTube",
                value = mediaQuery,
                description = "Search YouTube for $mediaQuery"
            ),
            UniversalPlanStep(
                stepNumber = 3,
                verb = UniversalVerb.PLAY,
                target = "first video",
                description = "Play $mediaQuery on YouTube"
            )
        )
        val summary = "Playing $mediaQuery on YouTube."
        val plan = UniversalExecutionPlan(
            rawCommand = userUtterance,
            summary = summary,
            steps = steps
        )
        conversationMemoryStore.recordTurn(userUtterance, summary)
        _uiState.update {
            it.copy(
                aiRoutingState = AiRoutingState.Idle,
                activePlan = plan,
                currentPlanStepIndex = 0,
                isPlanRunning = true,
                lastSpokenResponse = summary
            )
        }
        val needsUnlock = isPhoneLocked() && ExplainModeHelper.planRequiresUnlock(steps)
        persistCommandResult(
            rawInput = userUtterance,
            source = "$source (Memory)",
            intentName = "MEMORY_PLAY_MEDIA",
            spokenResponse = summary,
            updatedMemory = _uiState.value.memory,
            navigateTo = null,
            noteSearchQuery = null,
            useFollowUp = false,
            suppressSpeech = needsUnlock
        )
        executePlanFromIndex(startIndex = 0)
    }

    private fun parseSpokenOptionIndex(input: String): Int? {
        return when {
            Regex("\\b(1|one|first)\\b").containsMatchIn(input) -> 1
            Regex("\\b(2|two|second)\\b").containsMatchIn(input) -> 2
            Regex("\\b(3|three|third)\\b").containsMatchIn(input) -> 3
            Regex("\\b(4|four|fourth)\\b").containsMatchIn(input) -> 4
            Regex("\\b(5|five|fifth)\\b").containsMatchIn(input) -> 5
            else -> null
        }
    }

    private fun isScreenContextQuestion(prompt: String): Boolean {
        val lower = prompt.lowercase()
        return lower.contains("what is on my screen") ||
            lower.contains("what's on my screen") ||
            lower.contains("what is this") ||
            lower.contains("what am i looking at") ||
            lower.contains("read my screen") ||
            lower.contains("read screen") ||
            lower.contains("describe my screen") ||
            lower.contains("explain this screen") ||
            lower.contains("on my screen")
    }

    private fun runExplainMode(
        request: ExplainRequest,
        rawInput: String,
        source: String
    ) {
        planExecutionJob?.cancel()
        planExecutionJob = scope.launch {
            if (isPhoneLocked()) {
                requestSystemUnlockThenResume(
                    checkpointCommand = rawInput,
                    checkpointTotalSteps = 1,
                    checkpointAppName = "Browser"
                ) {
                    runExplainMode(request, rawInput, source)
                }
                return@launch
            }

            if (JarvisSystemBridge.getAccessibilityService() == null) {
                notifyAccessibilityRequiredForExplain()
                return@launch
            }

            isExplainSpotlightActive = true
            _uiState.update {
                it.copy(
                    aiRoutingState = AiRoutingState.Processing,
                    isPlanRunning = true,
                    pendingConfirmationStep = null,
                    recoveryStep = null,
                    recoveryPromptMessage = null
                )
            }

            try {
                val query = request.searchQuery?.trim().orEmpty()
                if (query.isNotBlank()) {
                    updateLiveCaption("Searching for \"$query\"...")
                    val accService = JarvisSystemBridge.getAccessibilityService()
                    val openedBrowser = if (accService != null) {
                        deviceExecutor.openAppByName("Google").success ||
                            deviceExecutor.openAppByName("Chrome").success
                    } else {
                        false
                    }
                    var searchedViaPointer = false
                    if (openedBrowser && accService != null) {
                        delay(1_100L)
                        val searchStep = UniversalPlanStep(
                            stepNumber = 1,
                            verb = UniversalVerb.SEARCH,
                            target = "Google",
                            value = query,
                            description = "Search for $query"
                        )
                        searchedViaPointer = stepExecutor.executeStep(searchStep).success
                    }
                    if (!searchedViaPointer) {
                        deviceExecutor.webSearch(query)
                        delay(2_200L)
                    }

                    if (accService != null) {
                        val waitStart = System.currentTimeMillis()
                        while (System.currentTimeMillis() - waitStart < 7_000L) {
                            val elsNow = accService.collectAllVisibleExplainElements(12)
                            if (elsNow.size >= 2 && !accService.hasLoadingIndicator()) {
                                break
                            }
                            delay(500L)
                        }
                    }
                }

                updateLiveCaption("Explaining...")
                val accService = JarvisSystemBridge.getAccessibilityService()
                    ?: run {
                        notifyAccessibilityRequiredForExplain()
                        return@launch
                    }

                // Universal collector: text, buttons, icons, inputs, toggles, images, menu items, profile pics
                var elements = accService.collectAllVisibleExplainElements(20)
                val visibleLines = elements.map { el ->
                    if (el.elementType == "text") el.label else "[${el.elementType}] ${el.label}"
                }.ifEmpty { accService.collectVisibleTextTree(40) }
                    .ifEmpty { _uiState.value.lastScreenLines }

                val screenBmp = if (JarvisSystemBridge.screenCaptureReady.value || visibleLines.size < 3) {
                    visionLocator.captureCurrentScreen()
                } else {
                    null
                }
                val operatorName = _uiState.value.memory.settings.operatorName.ifBlank { "Tony" }

                val explanation = aiManager.askExplainScreenContent(
                    screenTextLines = visibleLines,
                    screenBitmap = screenBmp,
                    topicHint = query.takeIf { it.isNotBlank() },
                    operatorName = operatorName
                ).ifBlank {
                    "I could not read enough content on this screen to explain it yet."
                }

                conversationMemoryStore.recordTurn(rawInput, explanation)
                persistCommandResult(
                    rawInput = rawInput,
                    source = "$source (Explain)",
                    intentName = "EXPLAIN_MODE",
                    spokenResponse = explanation,
                    updatedMemory = _uiState.value.memory,
                    navigateTo = null,
                    noteSearchQuery = null,
                    useFollowUp = false,
                    suppressSpeech = true
                )

                val segments = ExplainModeHelper.splitExplainSegments(explanation, maxChars = 220)
                    .ifEmpty { listOf(explanation) }

                val dm = appContext.resources.displayMetrics
                val screenW = dm.widthPixels.toFloat().coerceAtLeast(480f)
                val screenH = dm.heightPixels.toFloat().coerceAtLeast(800f)
                var elIdx = 0

                _uiState.update { it.copy(aiRoutingState = AiRoutingState.Idle) }

                for (i in segments.indices) {
                    currentCoroutineContext().ensureActive()
                    val segment = segments[i]
                    val currentSettings = _uiState.value.memory.settings
                    val showHighlight = currentSettings.showExplainHighlight
                    val autoScroll = currentSettings.explainAutoScroll

                    val el = elements.getOrNull(elIdx)
                    if (el != null) {
                        elIdx++
                        JarvisSystemBridge.setCurrentHighlightedElement(
                            HighlightedElementInfo(
                                text = el.text,
                                contentDescription = el.contentDescription,
                                label = el.label,
                                left = el.bounds.left,
                                top = el.bounds.top,
                                right = el.bounds.right,
                                bottom = el.bounds.bottom
                            )
                        )
                        if (showHighlight) {
                            val badge = if (el.elementType == "text") {
                                "Explain ${i + 1}/${segments.size}"
                            } else {
                                "Explain ${i + 1}/${segments.size}: ${el.elementType.replaceFirstChar { it.uppercase() }}"
                            }
                            JarvisSystemBridge.emitVisualGuide(
                                VisualGuideCommand.Spotlight(
                                    left = el.bounds.left.toFloat(),
                                    top = el.bounds.top.toFloat(),
                                    right = el.bounds.right.toFloat(),
                                    bottom = el.bounds.bottom.toFloat(),
                                    label = badge,
                                    dimOutside = true,
                                    pulse = true
                                )
                            )
                            delay(150L)
                        }
                    } else if (showHighlight) {
                        JarvisSystemBridge.setCurrentHighlightedElement(null)
                    }

                    updateLiveCaption("Explaining (${i + 1}/${segments.size})...")
                    suspendCancellableCoroutine<Unit> { cont ->
                        cont.invokeOnCancellation {
                            speechManager.cancelStreamingSpeech()
                            clearExplainSpotlightImmediate()
                        }
                        speechManager.speakAndThen(segment, lockManualMicAfter = true) {
                            if (cont.isActive) cont.resume(Unit)
                        }
                    }

                    if (autoScroll && i < segments.lastIndex) {
                        val nearBottom = el != null && el.bounds.bottom > screenH * 0.72f
                        val exhausted = elements.isNotEmpty() && elIdx >= elements.size
                        if (nearBottom || exhausted) {
                            JarvisSystemBridge.emitVisualGuide(VisualGuideCommand.HideAll)
                            accService.scrollAndSettle(forward = true, settleMs = 150L)
                            val refreshed = accService.collectAllVisibleExplainElements(20)
                            if (refreshed.isNotEmpty()) {
                                elements = refreshed
                                elIdx = (refreshed.size / 3).coerceIn(0, refreshed.lastIndex)
                            }
                        }
                    }
                    // Ensure no stale highlight lingers if width collapsed
                    if (screenW <= 0f) break
                }

                clearExplainSpotlightImmediate()
                _uiState.update {
                    it.copy(
                        aiRoutingState = AiRoutingState.Idle,
                        isPlanRunning = false
                    )
                }
                openFiveSecondFollowUp(playConfirmationAfter = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Explain Mode failed", e)
                val msg = e.localizedMessage ?: e.message ?: "Could not explain this page right now."
                _uiState.update {
                    it.copy(
                        aiRoutingState = AiRoutingState.Error(msg),
                        isPlanRunning = false,
                        lastSpokenResponse = msg
                    )
                }
                showBanner(msg)
                speakWithFollowUp(msg)
                clearLiveCaptionSoon(msg)
            } finally {
                clearExplainSpotlightImmediate()
                if (_uiState.value.isPlanRunning) {
                    _uiState.update {
                        it.copy(
                            isPlanRunning = false,
                            aiRoutingState = AiRoutingState.Idle
                        )
                    }
                }
            }
        }
    }

    private fun runGeneralAssistantOrAction(
        command: String,
        displayUserText: String = command,
        source: String = "TEXT",
        switchToTasksTab: Boolean = false,
        hasPronounReference: Boolean = false
    ) {
        val clean = command.trim()
        if (clean.isBlank()) return

        workingAnnouncementJob?.cancel()
        workingAnnouncementJob = null
        planExecutionJob?.cancel()
        planExecutionJob = scope.launch(Dispatchers.Default) {
            val isScreenQuestion = isScreenContextQuestion(clean)
            val isLiveSharing = _uiState.value.isLiveScreenSharing

            // 1. Check 0.5s-bounded response cache BEFORE any heavy Accessibility/Contacts/Screenshot IPC
            val cached = aiManager.tryGetCachedResponse(
                userMessage = clean,
                isScreenQuestion = isScreenQuestion,
                hasPronounReference = hasPronounReference,
                hasScreenBitmap = isScreenQuestion || isLiveSharing
            )
            if (cached != null) {
                _uiState.update {
                    it.copy(
                        aiRoutingState = AiRoutingState.Idle,
                        pendingConfirmationStep = null,
                        recoveryStep = null,
                        recoveryPromptMessage = null,
                        screenSuggestions = emptyList(),
                        suggestionPrompt = null,
                        lastSpokenResponse = cached.spokenReply,
                        activeSection = if (switchToTasksTab) AppSection.TASKS else it.activeSection
                    )
                }
                persistCommandResult(
                    rawInput = displayUserText,
                    source = "$source (${cached.providerUsed})",
                    intentName = "GENERAL_ASSISTANT",
                    spokenResponse = cached.spokenReply,
                    updatedMemory = _uiState.value.memory,
                    navigateTo = null,
                    noteSearchQuery = null,
                    useFollowUp = true,
                    playConfirmationAfter = true
                )
                scope.launch(Dispatchers.IO) {
                    conversationMemoryStore.recordTurn(displayUserText, cached.spokenReply)
                }
                return@launch
            }

            // 2. Cache miss -> pulse yellow orb immediately and announce "Working on it." in 0.2s
            updateLiveCaption(
                if (isScreenQuestion) "Reading your screen context..." else "Working on it..."
            )
            _uiState.update {
                it.copy(
                    aiRoutingState = AiRoutingState.Processing,
                    pendingConfirmationStep = null,
                    recoveryStep = null,
                    recoveryPromptMessage = null,
                    screenSuggestions = emptyList(),
                    suggestionPrompt = null,
                    activeSection = if (switchToTasksTab) AppSection.TASKS else it.activeSection
                )
            }

            val streamLock = Any()
            val streamBuffer = StreamSpeechBuffer()
            val streamedDisplay = StringBuilder()
            var streamingSpeechStarted = false
            var firstRealTokenReceived = false
            var exitedThinkingVisual = false
            var lastPreviewEmitMs = 0L

            syncSpeechPreferences()
            val announceJob = scope.launch(Dispatchers.Default) {
                delay(200L)
                val shouldSpeakWorking = synchronized(streamLock) {
                    if (!firstRealTokenReceived && !streamingSpeechStarted && isActive) {
                        streamingSpeechStarted = true
                        true
                    } else {
                        false
                    }
                }
                if (shouldSpeakWorking) {
                    speechManager.beginStreamingSpeech(lockManualMicAfter = true)
                    speechManager.appendStreamingSpeechChunk("Working on it.")
                }
            }
            workingAnnouncementJob = announceJob

            try {
                val state = _uiState.value
                val needsDeviceContext = isScreenQuestion ||
                    hasPronounReference ||
                    isLiveSharing ||
                    AiResponseCacheHelper.needsDeviceActionContext(clean)

                val currentScreenLines: List<String>
                val contactsSummary: String
                val screenBmp: Bitmap?
                val activePkg: String
                if (needsDeviceContext) {
                    activePkg = JarvisSystemBridge.activeScreenPackage.value
                        .ifBlank { state.activeScreenPackage }
                    val gathered = coroutineScope {
                        val linesDeferred = async(Dispatchers.IO) {
                            runCatching {
                                JarvisSystemBridge.getAccessibilityService()?.collectVisibleTextTree(45).orEmpty()
                            }.getOrElse { emptyList() }.ifEmpty { state.lastScreenLines }
                        }
                        val contactsDeferred = async(Dispatchers.IO) {
                            runCatching {
                                deviceExecutor.getContactsSummary(30).joinToString(", ")
                            }.getOrElse { "" }
                        }
                        val bmpDeferred = async(Dispatchers.IO) {
                            if (isScreenQuestion || isLiveSharing) {
                                runCatching { visionLocator.captureCurrentScreen() }.getOrNull()
                            } else {
                                null
                            }
                        }
                        Triple(linesDeferred.await(), contactsDeferred.await(), bmpDeferred.await())
                    }
                    currentScreenLines = gathered.first
                    contactsSummary = gathered.second
                    screenBmp = gathered.third
                } else {
                    activePkg = ""
                    currentScreenLines = emptyList()
                    contactsSummary = ""
                    screenBmp = null
                }

                val notesPreview = if (needsDeviceContext) {
                    state.memory.notes.take(5).joinToString(", ") { it.title }
                } else {
                    ""
                }
                val tasksPreview = if (needsDeviceContext) {
                    state.memory.tasks.filterNot { it.completed }.take(5).joinToString(", ") { it.title }
                } else {
                    ""
                }

                val response = aiManager.askGeneralAssistantStreaming(
                    userMessage = clean,
                    installedApps = if (needsDeviceContext) state.installedApps.map { it.label } else emptyList(),
                    recentContext = if (needsDeviceContext) state.memory.contextSteps else emptyList(),
                    recentConversations = state.memory.conversations.take(30),
                    conversationMemorySnapshot = latestMemorySnapshot,
                    activePackage = activePkg,
                    screenTextLines = currentScreenLines,
                    screenBitmap = screenBmp,
                    operatorName = state.memory.settings.operatorName.ifBlank { "Tony" },
                    notesSummary = notesPreview,
                    tasksSummary = tasksPreview,
                    contactsSummary = contactsSummary,
                    ownerMode = state.memory.settings.ownerMode,
                    isScreenQuestion = isScreenQuestion,
                    hasPronounReference = hasPronounReference,
                    onStreamDelta = { delta ->
                        val readyChunks: List<String>
                        val shouldBegin: Boolean
                        val shouldExitThinking: Boolean
                        val livePreview: String?
                        val cancelAnnounce: Boolean
                        synchronized(streamLock) {
                            if (!firstRealTokenReceived && delta.isNotBlank()) {
                                firstRealTokenReceived = true
                                cancelAnnounce = true
                            } else {
                                cancelAnnounce = false
                            }
                            readyChunks = streamBuffer.append(delta)
                            if (streamBuffer.mode == StreamSpeechBuffer.Mode.PLAIN_STREAM) {
                                streamedDisplay.append(delta)
                                val now = SystemClock.elapsedRealtime()
                                livePreview = if (now - lastPreviewEmitMs >= 80L || readyChunks.isNotEmpty()) {
                                    lastPreviewEmitMs = now
                                    streamedDisplay.toString()
                                } else {
                                    null
                                }
                            } else {
                                livePreview = null
                            }
                            if (readyChunks.isNotEmpty() && !streamingSpeechStarted) {
                                streamingSpeechStarted = true
                                shouldBegin = true
                            } else {
                                shouldBegin = false
                            }
                            if (readyChunks.isNotEmpty() &&
                                streamBuffer.mode == StreamSpeechBuffer.Mode.PLAIN_STREAM &&
                                !exitedThinkingVisual
                            ) {
                                exitedThinkingVisual = true
                                shouldExitThinking = true
                            } else {
                                shouldExitThinking = false
                            }
                        }
                        if (cancelAnnounce) {
                            announceJob.cancel()
                        }
                        if (shouldExitThinking) {
                            _uiState.update { it.copy(aiRoutingState = AiRoutingState.Idle) }
                            updateLiveCaption("Speaking...")
                        }
                        if (shouldBegin) {
                            speechManager.beginStreamingSpeech(lockManualMicAfter = true)
                        }
                        readyChunks.forEach { chunk ->
                            speechManager.appendStreamingSpeechChunk(chunk)
                        }
                        if (!livePreview.isNullOrBlank()) {
                            _uiState.update { it.copy(lastSpokenResponse = livePreview) }
                        }
                    },
                    onResetStream = {
                        val wasStarted: Boolean
                        synchronized(streamLock) {
                            streamBuffer.reset()
                            streamedDisplay.setLength(0)
                            wasStarted = streamingSpeechStarted
                            streamingSpeechStarted = false
                            exitedThinkingVisual = false
                        }
                        if (wasStarted) {
                            speechManager.cancelStreamingSpeech()
                        }
                    },
                    onRetrying = {
                        updateLiveCaption("Working on it...")
                        _uiState.update { it.copy(aiRoutingState = AiRoutingState.Processing) }
                    }
                )

                announceJob.cancel()
                val didStartStreaming: Boolean
                val didStreamPlainText: Boolean
                val hadEmittedBeforeFlush: Boolean
                val trailingChunks: List<String>
                synchronized(streamLock) {
                    firstRealTokenReceived = true
                    didStartStreaming = streamingSpeechStarted
                    didStreamPlainText = streamBuffer.mode == StreamSpeechBuffer.Mode.PLAIN_STREAM
                    hadEmittedBeforeFlush = streamBuffer.hasEmittedAny
                    trailingChunks = if (streamingSpeechStarted && didStreamPlainText) {
                        streamBuffer.flushRemaining()
                    } else {
                        emptyList()
                    }
                }

                if (response.steps.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            aiRoutingState = AiRoutingState.Idle,
                            lastSpokenResponse = response.spokenReply
                        )
                    }
                    if (didStartStreaming && !response.fromCache) {
                        if (didStreamPlainText) {
                            trailingChunks.forEach { chunk ->
                                speechManager.appendStreamingSpeechChunk(chunk)
                            }
                            if (!hadEmittedBeforeFlush && trailingChunks.isEmpty() && response.spokenReply.isNotBlank()) {
                                speechManager.appendStreamingSpeechChunk(response.spokenReply)
                            }
                        } else if (response.spokenReply.isNotBlank()) {
                            // "Working on it." already queued while JSON_HOLD extracted spokenReply
                            speechManager.appendStreamingSpeechChunk(response.spokenReply)
                        }
                        updateLiveCaption("Speaking...")
                        speechManager.finishStreamingSpeech {
                            openFiveSecondFollowUp(playConfirmationAfter = true)
                        }
                        persistCommandResult(
                            rawInput = displayUserText,
                            source = "$source (${response.providerUsed})",
                            intentName = if (isScreenQuestion) "SCREEN_CONTEXT_QA" else "GENERAL_ASSISTANT",
                            spokenResponse = response.spokenReply,
                            updatedMemory = _uiState.value.memory,
                            navigateTo = null,
                            noteSearchQuery = null,
                            useFollowUp = false,
                            suppressSpeech = true
                        )
                    } else {
                        if (didStartStreaming) {
                            speechManager.cancelStreamingSpeech()
                        }
                        persistCommandResult(
                            rawInput = displayUserText,
                            source = "$source (${response.providerUsed})",
                            intentName = if (isScreenQuestion) "SCREEN_CONTEXT_QA" else "GENERAL_ASSISTANT",
                            spokenResponse = response.spokenReply,
                            updatedMemory = _uiState.value.memory,
                            navigateTo = null,
                            noteSearchQuery = null,
                            useFollowUp = true,
                            playConfirmationAfter = true
                        )
                    }
                    scope.launch(Dispatchers.IO) {
                        conversationMemoryStore.recordTurn(displayUserText, response.spokenReply)
                    }
                    return@launch
                }

                if (didStartStreaming) {
                    speechManager.cancelStreamingSpeech()
                }

                val plan = UniversalExecutionPlan(
                    rawCommand = displayUserText,
                    summary = response.spokenReply,
                    steps = response.steps
                )
                _uiState.update {
                    it.copy(
                        aiRoutingState = AiRoutingState.Idle,
                        activePlan = plan,
                        currentPlanStepIndex = 0,
                        isPlanRunning = true,
                        lastSpokenResponse = plan.summary
                    )
                }

                val needsUnlock = isPhoneLocked() && ExplainModeHelper.planRequiresUnlock(plan.steps)
                persistCommandResult(
                    rawInput = displayUserText,
                    source = "$source (${response.providerUsed})",
                    intentName = "UNIVERSAL_PLAN_${plan.steps.size}_STEPS",
                    spokenResponse = plan.summary,
                    updatedMemory = _uiState.value.memory,
                    navigateTo = null,
                    noteSearchQuery = null,
                    useFollowUp = false,
                    suppressSpeech = needsUnlock
                )
                scope.launch(Dispatchers.IO) {
                    conversationMemoryStore.recordTurn(displayUserText, plan.summary)
                }

                withContext(Dispatchers.Main.immediate) {
                    executePlanFromIndex(startIndex = 0)
                }
            } catch (e: TimeoutCancellationException) {
                announceJob.cancel()
                if (synchronized(streamLock) { streamingSpeechStarted }) {
                    speechManager.cancelStreamingSpeech()
                }
                Log.e(TAG, "AI Assistant timed out after retry", e)
                val msg = "The AI request timed out. Please try again."
                _uiState.update {
                    it.copy(
                        aiRoutingState = AiRoutingState.Error(msg),
                        isPlanRunning = false,
                        lastSpokenResponse = msg
                    )
                }
                showBanner(msg)
                speakWithFollowUp(msg)
                clearLiveCaptionSoon(msg)
            } catch (e: CancellationException) {
                announceJob.cancel()
                if (synchronized(streamLock) { streamingSpeechStarted }) {
                    speechManager.cancelStreamingSpeech()
                }
                throw e
            } catch (e: Exception) {
                announceJob.cancel()
                if (synchronized(streamLock) { streamingSpeechStarted }) {
                    speechManager.cancelStreamingSpeech()
                }
                Log.e(TAG, "AI Assistant failed after retry", e)
                val msg = e.localizedMessage ?: e.message ?: "AI request failed."
                _uiState.update {
                    it.copy(
                        aiRoutingState = AiRoutingState.Error(msg),
                        isPlanRunning = false,
                        lastSpokenResponse = msg
                    )
                }
                showBanner(msg)
                speakWithFollowUp(msg)
                clearLiveCaptionSoon(msg)
            } finally {
                announceJob.cancel()
                if (workingAnnouncementJob === announceJob) {
                    workingAnnouncementJob = null
                }
            }
        }
    }

    // --- Universal Multi-Command Engine v2 ---

    fun runUniversalMultiCommand(
        command: String,
        source: String = "TEXT",
        switchToTasksTab: Boolean = true
    ) {
        val clean = command.trim()
        if (clean.isBlank()) return

        planExecutionJob?.cancel()
        planExecutionJob = scope.launch {
            updateLiveCaption("Planning steps for \"$clean\"...")
            _uiState.update {
                it.copy(
                    aiRoutingState = AiRoutingState.Processing,
                    pendingConfirmationStep = null,
                    recoveryStep = null,
                    recoveryPromptMessage = null,
                    screenSuggestions = emptyList(),
                    suggestionPrompt = null,
                    activeSection = if (switchToTasksTab) AppSection.TASKS else it.activeSection
                )
            }

            try {
                val state = _uiState.value
                val accService = JarvisSystemBridge.getAccessibilityService()
                val freshLines = accService?.collectVisibleTextTree(45).orEmpty().ifEmpty { state.lastScreenLines }
                val contactsSummary = deviceExecutor.getContactsSummary(30).joinToString(", ")
                val plan = universalPlanner.createPlan(
                    command = clean,
                    installedApps = state.installedApps.map { it.label },
                    recentContext = state.memory.contextSteps,
                    activePackage = state.activeScreenPackage,
                    screenLines = freshLines,
                    contactsSummary = contactsSummary
                )

                if (plan.steps.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            aiRoutingState = AiRoutingState.Idle,
                            lastSpokenResponse = plan.summary
                        )
                    }
                    speakWithFollowUp(plan.summary)
                    finishLiveCaption()
                    return@launch
                }

                _uiState.update {
                    it.copy(
                        aiRoutingState = AiRoutingState.Idle,
                        activePlan = plan,
                        currentPlanStepIndex = 0,
                        isPlanRunning = true,
                        lastSpokenResponse = plan.summary
                    )
                }

                val needsUnlock = isPhoneLocked() && ExplainModeHelper.planRequiresUnlock(plan.steps)
                persistCommandResult(
                    rawInput = clean,
                    source = "$source+V2",
                    intentName = "UNIVERSAL_PLAN_${plan.steps.size}_STEPS",
                    spokenResponse = plan.summary,
                    updatedMemory = _uiState.value.memory,
                    navigateTo = null,
                    noteSearchQuery = null,
                    useFollowUp = false,
                    suppressSpeech = needsUnlock
                )

                executePlanFromIndex(startIndex = 0)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Universal planner timed out", e)
                val msg = "The command planner timed out. Please try again."
                _uiState.update {
                    it.copy(
                        aiRoutingState = AiRoutingState.Error(msg),
                        isPlanRunning = false,
                        lastSpokenResponse = msg
                    )
                }
                showBanner(msg)
                speakWithFollowUp(msg)
                clearLiveCaptionSoon(msg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Universal planner failed", e)
                val msg = e.localizedMessage ?: "The command planner encountered an error."
                _uiState.update {
                    it.copy(
                        aiRoutingState = AiRoutingState.Error(msg),
                        isPlanRunning = false,
                        lastSpokenResponse = msg
                    )
                }
                showBanner(msg)
                speakWithFollowUp(msg)
                clearLiveCaptionSoon(msg)
            }
        }
    }

    private suspend fun executePlanFromIndex(startIndex: Int, bypassConfirmationForFirst: Boolean = false) {
        val currentPlan = _uiState.value.activePlan ?: return
        val remainingSteps = currentPlan.steps.drop(startIndex.coerceAtLeast(0))
        if (isPhoneLocked() && ExplainModeHelper.planRequiresUnlock(remainingSteps)) {
            val firstApp = remainingSteps
                .firstOrNull { it.verb == UniversalVerb.OPEN && it.target.isNotBlank() }
                ?.target
                .orEmpty()
            requestSystemUnlockThenResume(
                checkpointCommand = currentPlan.rawCommand,
                checkpointTotalSteps = currentPlan.steps.size,
                checkpointAppName = firstApp
            ) {
                _uiState.update { it.copy(isPlanRunning = true, currentPlanStepIndex = startIndex) }
                executePlanFromIndex(startIndex = startIndex, bypassConfirmationForFirst = bypassConfirmationForFirst)
            }
            return
        }
        val planId = UUID.randomUUID().toString()
        var idx = startIndex
        var bypassConfirm = bypassConfirmationForFirst
        val announcedWaitingSteps = mutableSetOf<Int>()
        var currentTargetApp = currentPlan.steps
            .take(startIndex.coerceAtLeast(0))
            .lastOrNull { it.verb == UniversalVerb.OPEN && it.target.isNotBlank() }
            ?.target
            ?.trim()
            .orEmpty()
        val workingTrace = if (startIndex == 0) {
            mutableListOf<String>()
        } else {
            _uiState.value.workingMemoryTrace.toMutableList()
        }
        _uiState.update { it.copy(workingMemoryTrace = workingTrace.toList()) }

        while (idx < currentPlan.steps.size) {
            currentCoroutineContext().ensureActive()
            val planSnapshot = _uiState.value.activePlan ?: return
            val step = planSnapshot.steps[idx]
            if (step.verb == UniversalVerb.OPEN && step.target.isNotBlank()) {
                currentTargetApp = step.target.trim()
            }
            val settings = _uiState.value.memory.settings
            val ownerMode = settings.ownerMode
            val strictlyDangerous = AiManager.isStrictlyDangerousAction(step)
            val requiresConfirmation = !ownerMode && settings.autoConfirmSafeActions && strictlyDangerous

            if (!bypassConfirm && requiresConfirmation) {
                updatePlanStep(idx, PlanStepStatus.AWAITING_CONFIRMATION, "Waiting for voice Yes/No (10s)")
                val prompt = "This will ${step.description}. Say YES to confirm."
                updateLiveCaption("Waiting for Yes/No...")
                _uiState.update {
                    it.copy(
                        currentPlanStepIndex = idx,
                        isPlanRunning = false,
                        pendingConfirmationStep = step,
                        lastSpokenResponse = prompt
                    )
                }
                speechManager.speakAndThen(prompt, lockManualMicAfter = true) {
                    if (_uiState.value.pendingConfirmationStep?.id == step.id) {
                        updateLiveCaption("Waiting for Yes/No...")
                        speechManager.startVoiceConfirmationListening(
                            hasPermission = _uiState.value.hasAudioPermission,
                            timeoutMs = 10_000L,
                            onTimeout = {
                                if (_uiState.value.pendingConfirmationStep?.id == step.id) {
                                    cancelPendingConfirmation(spokenMsg = "Cancelled, I didn't hear Yes.")
                                }
                            }
                        )
                    }
                }
                return
            }
            bypassConfirm = false

            updatePlanStep(idx, PlanStepStatus.RUNNING, "Executing (${step.verb.name})...")
            updateLiveCaption("Step ${step.stepNumber} of ${planSnapshot.steps.size} - ${step.description}...")
            _uiState.update {
                it.copy(
                    currentPlanStepIndex = idx,
                    isPlanRunning = true,
                    pendingConfirmationStep = null,
                    recoveryStep = null,
                    recoveryPromptMessage = null,
                    screenSuggestions = emptyList(),
                    suggestionPrompt = null
                )
            }

            // Capture current screen & Accessibility state before executing the step
            val preAcc = JarvisSystemBridge.getAccessibilityService()
            preAcc?.collectVisibleTextTree(35)?.let { lines ->
                if (lines.isNotEmpty()) {
                    JarvisSystemBridge.updateScreenSnapshot(_uiState.value.activeScreenPackage, lines)
                }
            }

            val outcome = stepExecutor.executeStep(step, workingTrace.toList())

            // Capture fresh screenshot & screen snapshot after each step to retain visual memory
            if (JarvisSystemBridge.screenCaptureReady.value || Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching { visionLocator.captureCurrentScreen() }
            }

            val stepTraceLine = buildString {
                append("Step ${step.stepNumber}/${planSnapshot.steps.size} [${step.verb.name}]")
                if (step.target.isNotBlank()) append(" target='${step.target}'")
                if (step.value.isNotBlank()) append(" value='${step.value}'")
                append(" -> ${outcome.message}")
                if (outcome.capturedScreenSummary.isNotBlank()) {
                    append(" | screen: ${outcome.capturedScreenSummary.take(120)}")
                }
            }
            workingTrace.add(stepTraceLine)
            _uiState.update { it.copy(workingMemoryTrace = workingTrace.toList()) }

            val contextEntry = ContextStepMemory(
                stepDescription = step.description,
                verb = step.verb.name,
                target = step.target,
                value = step.value,
                activePackage = _uiState.value.activeScreenPackage,
                outcome = buildString {
                    append(outcome.message)
                    if (outcome.capturedScreenSummary.isNotBlank()) {
                        append(" [screen: ").append(outcome.capturedScreenSummary.take(100)).append("]")
                    }
                }
            )
            val updatedMem = repository.editMemory { mem ->
                var nextMem = mem.copy(
                    contextSteps = (mem.contextSteps + contextEntry).takeLast(8)
                )
                if (!outcome.createdNoteText.isNullOrBlank()) {
                    val note = JarvisNote(
                        title = outcome.createdNoteText.split(Regex("\\s+")).take(5).joinToString(" "),
                        content = outcome.createdNoteText
                    )
                    nextMem = nextMem.copy(notes = listOf(note) + nextMem.notes)
                }
                if (!outcome.createdTaskTitle.isNullOrBlank()) {
                    val task = JarvisTask(title = outcome.createdTaskTitle)
                    nextMem = nextMem.copy(tasks = listOf(task) + nextMem.tasks)
                }
                nextMem
            }
            refreshAfterMemoryChange(updatedMem)

            if (outcome.success) {
                announcedWaitingSteps.remove(idx)
                updatePlanStep(idx, PlanStepStatus.DONE, "${outcome.methodUsed}: ${outcome.message}")
                // Save progress checkpoint strictly silently (never spoken aloud)
                taskCheckpointManager.saveSilent(
                    TaskCheckpointHelper.advanceCheckpoint(
                        planId = planId,
                        rawCommand = planSnapshot.rawCommand,
                        completedStepIndex = idx,
                        totalSteps = planSnapshot.steps.size,
                        targetAppName = currentTargetApp
                    )
                )
                idx++
            } else if (outcome.needsLoadingRetry) {
                // Retry the CURRENT step only — never fail, never restart from Step 1, never list debug buttons
                val appLabel = outcome.targetAppHint.ifBlank { currentTargetApp }.ifBlank { "The app" }
                updatePlanStep(idx, PlanStepStatus.RUNNING, "Waiting for $appLabel to finish loading...")
                _uiState.update {
                    it.copy(
                        currentPlanStepIndex = idx,
                        isPlanRunning = true,
                        recoveryStep = null,
                        recoveryPromptMessage = null,
                        screenSuggestions = emptyList(),
                        suggestionPrompt = null
                    )
                }
                if (TaskCheckpointHelper.shouldSpeakCalmWaitingMessage(idx in announcedWaitingSteps)) {
                    announcedWaitingSteps.add(idx)
                    val calmMsg = TaskCheckpointHelper.calmWaitingMessage(appLabel)
                    updateLiveCaption(calmMsg)
                    _uiState.update { it.copy(lastSpokenResponse = calmMsg) }
                    speechManager.speak(calmMsg)
                }
                delay(TaskCheckpointHelper.BACKGROUND_WAIT_INTERVAL_MS)
            } else {
                val prompt = outcome.recoveryPrompt
                    ?: "I could not locate ${step.target.ifBlank { step.verb.name }}. Would you like me to try again or skip?"
                updatePlanStep(idx, PlanStepStatus.RECOVERY_NEEDED, outcome.message)
                updateLiveCaption("Action paused. Waiting for your reply...")
                _uiState.update {
                    it.copy(
                        currentPlanStepIndex = idx,
                        isPlanRunning = false,
                        recoveryStep = step,
                        recoveryPromptMessage = prompt,
                        screenSuggestions = emptyList(),
                        suggestionPrompt = null,
                        lastSpokenResponse = prompt
                    )
                }
                speakWithFollowUp(prompt)
                return
            }
        }

        taskCheckpointManager.clearSilent()
        val finishedPlan = _uiState.value.activePlan ?: return
        val completedCount = finishedPlan.steps.count { it.status == PlanStepStatus.DONE }
        val runRecord = UniversalCommandRun(
            command = finishedPlan.rawCommand,
            stepDescriptions = finishedPlan.steps.map { it.description },
            completedSteps = completedCount,
            totalSteps = finishedPlan.steps.size,
            status = if (completedCount == finishedPlan.steps.size) "COMPLETED" else "PARTIAL"
        )
        val savedMem = repository.editMemory { mem ->
            mem.copy(
                universalHistory = (listOf(runRecord) + mem.universalHistory).take(30)
            )
        }
        refreshAfterMemoryChange(savedMem)

        val doneMsg = if (completedCount == finishedPlan.steps.size) {
            val hasUninstall = finishedPlan.steps.any {
                it.verb == UniversalVerb.DELETE &&
                    "${it.target} ${it.value} ${it.description}".contains("uninstall", ignoreCase = true)
            }
            val hasDelete = finishedPlan.steps.any { it.verb == UniversalVerb.DELETE }
            when {
                hasUninstall -> "Done, uninstalled."
                hasDelete -> "Done, deleted."
                else -> "Done."
            }
        } else {
            "Done. Completed $completedCount of ${finishedPlan.steps.size} steps."
        }
        _uiState.update {
            it.copy(
                isPlanRunning = false,
                currentPlanStepIndex = -1,
                pendingConfirmationStep = null,
                recoveryStep = null,
                recoveryPromptMessage = null,
                screenSuggestions = emptyList(),
                suggestionPrompt = null,
                lastSpokenResponse = doneMsg
            )
        }
        refreshDeviceSystemStatus()
        speakWithFollowUp(doneMsg, playConfirmationAfter = true)
    }

    fun confirmPendingStep() {
        speechManager.finishVoiceConfirmationListening()
        val idx = _uiState.value.currentPlanStepIndex
        if (idx < 0) return
        planExecutionJob?.cancel()
        planExecutionJob = scope.launch {
            _uiState.update { it.copy(pendingConfirmationStep = null, isPlanRunning = true) }
            executePlanFromIndex(startIndex = idx, bypassConfirmationForFirst = true)
        }
    }

    fun skipPendingStep() {
        speechManager.finishVoiceConfirmationListening()
        val idx = _uiState.value.currentPlanStepIndex
        if (idx < 0) return
        updatePlanStep(idx, PlanStepStatus.SKIPPED, "Skipped by user")
        planExecutionJob?.cancel()
        planExecutionJob = scope.launch {
            _uiState.update { it.copy(pendingConfirmationStep = null, isPlanRunning = true) }
            executePlanFromIndex(startIndex = idx + 1)
        }
    }

    fun cancelPendingConfirmation(spokenMsg: String = "Cancelled.") {
        speechManager.finishVoiceConfirmationListening()
        planExecutionJob?.cancel()
        val idx = _uiState.value.currentPlanStepIndex
        if (idx >= 0) {
            updatePlanStep(idx, PlanStepStatus.SKIPPED, spokenMsg)
        }
        val plan = _uiState.value.activePlan
        if (plan != null) {
            scope.launch {
                val completed = plan.steps.count { it.status == PlanStepStatus.DONE }
                val runRecord = UniversalCommandRun(
                    command = plan.rawCommand,
                    stepDescriptions = plan.steps.map { it.description },
                    completedSteps = completed,
                    totalSteps = plan.steps.size,
                    status = "CANCELLED"
                )
                val updated = repository.editMemory { mem ->
                    mem.copy(universalHistory = (listOf(runRecord) + mem.universalHistory).take(30))
                }
                refreshAfterMemoryChange(updated)
            }
        }
        _uiState.update {
            it.copy(
                isPlanRunning = false,
                currentPlanStepIndex = -1,
                pendingConfirmationStep = null,
                recoveryStep = null,
                recoveryPromptMessage = null,
                screenSuggestions = emptyList(),
                suggestionPrompt = null,
                lastSpokenResponse = spokenMsg
            )
        }
        speechManager.speak(spokenMsg)
        clearLiveCaptionSoon(spokenMsg)
    }

    fun retryRecoveryStep() {
        val idx = _uiState.value.currentPlanStepIndex
        if (idx < 0) return
        planExecutionJob?.cancel()
        planExecutionJob = scope.launch {
            _uiState.update {
                it.copy(
                    recoveryStep = null,
                    recoveryPromptMessage = null,
                    screenSuggestions = emptyList(),
                    suggestionPrompt = null,
                    isPlanRunning = true
                )
            }
            executePlanFromIndex(startIndex = idx, bypassConfirmationForFirst = true)
        }
    }

    fun skipRecoveryStep() {
        val idx = _uiState.value.currentPlanStepIndex
        if (idx < 0) return
        updatePlanStep(idx, PlanStepStatus.SKIPPED, "Skipped after recovery prompt")
        planExecutionJob?.cancel()
        planExecutionJob = scope.launch {
            _uiState.update {
                it.copy(
                    recoveryStep = null,
                    recoveryPromptMessage = null,
                    screenSuggestions = emptyList(),
                    suggestionPrompt = null,
                    isPlanRunning = true
                )
            }
            executePlanFromIndex(startIndex = idx + 1)
        }
    }

    fun abortActivePlan() {
        pendingUnlockAction = null
        isAwaitingSystemUnlock = false
        JarvisSystemBridge.emitVisualGuide(VisualGuideCommand.HideAll)
        speechManager.finishVoiceConfirmationListening()
        planExecutionJob?.cancel()
        scope.launch { taskCheckpointManager.clearSilent() }
        val plan = _uiState.value.activePlan
        if (plan != null) {
            scope.launch {
                val completed = plan.steps.count { it.status == PlanStepStatus.DONE }
                val runRecord = UniversalCommandRun(
                    command = plan.rawCommand,
                    stepDescriptions = plan.steps.map { it.description },
                    completedSteps = completed,
                    totalSteps = plan.steps.size,
                    status = "ABORTED"
                )
                val updated = repository.editMemory { mem ->
                    mem.copy(universalHistory = (listOf(runRecord) + mem.universalHistory).take(30))
                }
                refreshAfterMemoryChange(updated)
            }
        }
        _uiState.update {
            it.copy(
                isPlanRunning = false,
                currentPlanStepIndex = -1,
                pendingConfirmationStep = null,
                recoveryStep = null,
                recoveryPromptMessage = null,
                screenSuggestions = emptyList(),
                suggestionPrompt = null,
                lastSpokenResponse = "Execution plan stopped."
            )
        }
        clearLiveCaptionSoon("Cancelled.")
    }

    fun captureScreenPreviewNow() {
        scope.launch {
            updateLiveCaption("Capturing live screen preview...")
            val bmp = visionLocator.captureCurrentScreen()
            if (bmp != null) {
                showBanner("Captured live screen (${bmp.width}x${bmp.height}).")
            } else {
                showBanner("Enable Screen Vision or Accessibility Bridge to capture screenshots.")
            }
            finishLiveCaption()
        }
    }

    // --- Neural Lens - Object Scan ---

    fun runNeuralLensScan(bitmap: Bitmap?, promptHint: String = "Identify all objects, labels, and actionable details in clear English.") {
        scope.launch {
            updateLiveCaption("Analyzing image with Neural Lens...")
            _uiState.update {
                it.copy(
                    isNeuralLensScanning = true,
                    neuralLensPreview = bitmap,
                    neuralLensResult = null
                )
            }
            val targetBitmap = bitmap ?: visionLocator.captureCurrentScreen()
            if (targetBitmap == null) {
                val msg = "No camera photo or screen capture is available. Please take a photo or enable Screen Vision."
                _uiState.update {
                    it.copy(
                        isNeuralLensScanning = false,
                        neuralLensResult = msg
                    )
                }
                clearLiveCaptionSoon(msg)
                return@launch
            }
            val analysis = visionLocator.analyzeNeuralLens(targetBitmap, promptHint)
            _uiState.update {
                it.copy(
                    isNeuralLensScanning = false,
                    neuralLensPreview = targetBitmap,
                    neuralLensResult = analysis,
                    lastSpokenResponse = analysis
                )
            }
            speakWithFollowUp(analysis)
            finishLiveCaption()
        }
    }

    fun clearNeuralLens() {
        _uiState.update {
            it.copy(
                isNeuralLensScanning = false,
                neuralLensResult = null,
                neuralLensPreview = null
            )
        }
    }

    // --- Screen Recording Learned Skills ---

    fun learnCommandFromVideo(
        videoUri: Uri,
        triggerCommand: String,
        extraNotes: String = ""
    ) {
        val cleanTrigger = triggerCommand.trim()
        if (cleanTrigger.isBlank()) {
            _uiState.update { it.copy(videoLearningError = "Please enter a trigger command name.") }
            return
        }
        scope.launch {
            _uiState.update {
                it.copy(
                    isLearningVideoSkill = true,
                    videoLearningStatus = "Inspecting screen recording...",
                    videoLearningError = null
                )
            }
            try {
                val installedLabels = _uiState.value.installedApps.map { it.label }
                val skill = videoCommandLearner.learnSkillFromVideo(
                    videoUri = videoUri,
                    triggerCommand = cleanTrigger,
                    extraNotes = extraNotes,
                    installedApps = installedLabels,
                    onProgress = { status ->
                        _uiState.update { it.copy(videoLearningStatus = status) }
                    }
                )
                val updated = repository.editMemory { mem ->
                    val remaining = mem.learnedCommands.filterNot {
                        it.triggerCommand.trim().equals(cleanTrigger, ignoreCase = true)
                    }
                    mem.copy(learnedCommands = listOf(skill) + remaining)
                }
                refreshAfterMemoryChange(updated)
                val msg = "I learned \"$cleanTrigger\" with ${skill.steps.size} steps from your screen recording. Say \"$cleanTrigger\" anytime to run it."
                _uiState.update {
                    it.copy(
                        isLearningVideoSkill = false,
                        videoLearningStatus = "",
                        videoLearningError = null,
                        lastSpokenResponse = msg
                    )
                }
                showBanner("Saved learned skill: $cleanTrigger (${skill.steps.size} steps)")
                speakWithFollowUp(msg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Video skill learning failed", e)
                val errMsg = e.localizedMessage ?: e.message ?: "Failed to learn workflow from screen recording."
                _uiState.update {
                    it.copy(
                        isLearningVideoSkill = false,
                        videoLearningStatus = "",
                        videoLearningError = errMsg
                    )
                }
                showBanner(errMsg)
            }
        }
    }

    fun executeLearnedSkill(skillId: String, source: String = "LEARNED_SKILL") {
        val skill = _uiState.value.memory.learnedCommands.firstOrNull { it.id == skillId } ?: return
        if (skill.steps.isEmpty()) {
            val msg = "The learned skill \"${skill.triggerCommand}\" has no recorded steps."
            showBanner(msg)
            speakWithFollowUp(msg)
            return
        }
        planExecutionJob?.cancel()
        planExecutionJob = scope.launch {
            val updated = repository.editMemory { mem ->
                mem.copy(
                    learnedCommands = mem.learnedCommands.map { item ->
                        if (item.id == skill.id) item.copy(timesExecuted = item.timesExecuted + 1) else item
                    }
                )
            }
            refreshAfterMemoryChange(updated)

            val planSteps = skill.steps.mapIndexed { idx, s ->
                val parsedVerb = runCatching { UniversalVerb.valueOf(s.verb.uppercase()) }
                    .getOrDefault(UniversalVerb.TAP)
                UniversalPlanStep(
                    stepNumber = idx + 1,
                    verb = parsedVerb,
                    target = s.target,
                    value = s.value,
                    description = s.description
                )
            }
            val plan = UniversalExecutionPlan(
                rawCommand = skill.triggerCommand,
                summary = "Running learned workflow for ${skill.triggerCommand}.",
                steps = planSteps
            )
            _uiState.update {
                it.copy(
                    aiRoutingState = AiRoutingState.Idle,
                    activePlan = plan,
                    currentPlanStepIndex = 0,
                    isPlanRunning = true,
                    lastSpokenResponse = plan.summary
                )
            }
            val needsUnlock = isPhoneLocked() && ExplainModeHelper.planRequiresUnlock(planSteps)
            persistCommandResult(
                rawInput = skill.triggerCommand,
                source = source,
                intentName = "LEARNED_SKILL_${planSteps.size}_STEPS",
                spokenResponse = plan.summary,
                updatedMemory = _uiState.value.memory,
                navigateTo = null,
                noteSearchQuery = null,
                useFollowUp = false,
                suppressSpeech = needsUnlock
            )
            executePlanFromIndex(startIndex = 0)
        }
    }

    fun deleteLearnedSkill(skillId: String) {
        scope.launch {
            val updated = repository.editMemory { mem ->
                mem.copy(learnedCommands = mem.learnedCommands.filterNot { it.id == skillId })
            }
            refreshAfterMemoryChange(updated)
            showBanner("Learned skill deleted.")
        }
    }

    fun clearVideoLearningError() {
        _uiState.update { it.copy(videoLearningError = null) }
    }

    private fun updatePlanStep(index: Int, status: PlanStepStatus, note: String) {
        _uiState.update { state ->
            val plan = state.activePlan ?: return@update state
            val updatedSteps = plan.steps.mapIndexed { i, step ->
                if (i == index) step.copy(status = status, statusNote = note) else step
            }
            state.copy(activePlan = plan.copy(steps = updatedSteps))
        }
    }

    private suspend fun persistCommandResult(
        rawInput: String,
        source: String,
        intentName: String,
        spokenResponse: String,
        updatedMemory: JarvisMemoryData,
        navigateTo: AppSection?,
        noteSearchQuery: String?,
        useFollowUp: Boolean = true,
        playConfirmationAfter: Boolean = false,
        suppressSpeech: Boolean = false
    ) {
        val entry = ConversationEntry(
            command = rawInput.trim(),
            response = spokenResponse,
            intent = intentName,
            source = source
        )
        val withHistory = updatedMemory.copy(
            conversations = (listOf(entry) + updatedMemory.conversations).take(100)
        )

        // Update UI and trigger speech immediately BEFORE disk persistence so cached/streamed replies never stall
        _uiState.update { state ->
            state.copy(
                memory = withHistory,
                lastSpokenResponse = spokenResponse,
                activeSection = navigateTo ?: state.activeSection,
                noteSearchQuery = noteSearchQuery ?: state.noteSearchQuery,
                activeMemoryTab = if (navigateTo == AppSection.MEMORY) MemoryTab.NOTES else state.activeMemoryTab
            )
        }
        syncSpeechPreferences()
        if (!suppressSpeech) {
            if (useFollowUp) {
                speakWithFollowUp(spokenResponse, playConfirmationAfter = playConfirmationAfter)
            } else {
                speechManager.speak(spokenResponse)
            }
        }

        scope.launch(Dispatchers.IO) {
            val saved = repository.saveMemory(withHistory)
            refreshAfterMemoryChange(saved)
        }
    }

    private fun executeLocalDeviceAction(action: LocalDeviceAction): DeviceActionOutcome {
        return when (action.type) {
            "FLASHLIGHT" -> deviceExecutor.setFlashlight(action.arg2)
            "SET_VOLUME" -> deviceExecutor.adjustVolume(
                streamName = action.arg2.ifBlank { "media" },
                levelPercent = null,
                direction = action.arg1
            )
            "OPEN_CAMERA" -> deviceExecutor.openCamera(action.boolArg)
            "OPEN_SETTINGS" -> deviceExecutor.openSystemSettings(action.arg1)
            "ACCESSIBILITY_ACTION" -> deviceExecutor.runAccessibilityAction(action.arg1, action.arg2)
            "NOTIFICATION_ACTION" -> deviceExecutor.runNotificationAction(action.arg1)
            "CALL_OR_DIAL" -> deviceExecutor.callOrDialTarget(action.arg1, preferDirectCall = true)
            else -> DeviceActionOutcome(false, "Unsupported local device action.")
        }
    }

    // --- Direct Device Control Actions ---

    fun toggleFlashlight() {
        val out = deviceExecutor.setFlashlight("toggle")
        showBanner(out.message)
        refreshDeviceSystemStatus()
    }

    fun setMediaVolumePercent(percent: Int) {
        val out = deviceExecutor.adjustVolume("media", levelPercent = percent, direction = null)
        _uiState.update { it.copy(mediaVolumeSummary = deviceExecutor.getVolumeSummary()) }
        showBanner(out.message)
    }

    fun sendMediaCommand(command: String) {
        val out = deviceExecutor.controlMedia(command)
        showBanner(out.message)
    }

    fun launchInstalledApp(appNameOrPackage: String) {
        updateLiveCaption("Opening $appNameOrPackage...")
        val out = deviceExecutor.openAppByName(appNameOrPackage)
        showBanner(out.message)
        finishLiveCaption()
    }

    fun openSettingsPanel(panel: String) {
        val out = deviceExecutor.openSystemSettings(panel)
        if (!out.success) showBanner(out.message)
    }

    fun readNotificationsNow() {
        updateLiveCaption("Reading your notifications...")
        val out = deviceExecutor.runNotificationAction("read")
        _uiState.update { it.copy(lastSpokenResponse = out.message) }
        showBanner(out.message)
        speakWithFollowUp(out.message)
        finishLiveCaption()
    }

    fun dismissNotificationsNow() {
        val out = deviceExecutor.runNotificationAction("dismiss_all")
        showBanner(out.message)
    }

    fun runAccessibilityQuickAction(action: String, argument: String? = null) {
        val out = deviceExecutor.runAccessibilityAction(action, argument)
        _uiState.update { it.copy(lastSpokenResponse = out.message) }
        showBanner(out.message)
    }

    // --- Notes CRUD ---

    fun createNote(title: String, content: String, tagsRaw: String) {
        if (content.isBlank() && title.isBlank()) return
        val finalContent = content.ifBlank { title }.trim()
        val finalTitle = title.ifBlank {
            finalContent.split(Regex("\\s+")).take(5).joinToString(" ")
        }.trim()
        val tags = tagsRaw.split(",")
            .map { it.trim().removePrefix("#").lowercase() }
            .filter { it.isNotBlank() }
            .distinct()

        scope.launch {
            val note = JarvisNote(title = finalTitle, content = finalContent, tags = tags)
            val updated = repository.editMemory { mem ->
                mem.copy(notes = listOf(note) + mem.notes)
            }
            refreshAfterMemoryChange(updated)
            val feedback = "I have saved your note: $finalTitle."
            _uiState.update { it.copy(lastSpokenResponse = feedback) }
            speechManager.speak(feedback)
        }
    }

    fun editNote(noteId: String, title: String, content: String, tagsRaw: String) {
        val finalContent = content.trim()
        val finalTitle = title.trim().ifBlank {
            finalContent.split(Regex("\\s+")).take(5).joinToString(" ")
        }
        val tags = tagsRaw.split(",")
            .map { it.trim().removePrefix("#").lowercase() }
            .filter { it.isNotBlank() }
            .distinct()

        scope.launch {
            val updated = repository.editMemory { mem ->
                mem.copy(
                    notes = mem.notes.map { note ->
                        if (note.id == noteId) {
                            note.copy(
                                title = finalTitle,
                                content = finalContent,
                                tags = tags,
                                updatedAt = System.currentTimeMillis()
                            )
                        } else note
                    }
                )
            }
            refreshAfterMemoryChange(updated)
            showBanner("Note updated in jarvis_data.json.")
        }
    }

    fun deleteNote(noteId: String) {
        scope.launch {
            val updated = repository.editMemory { mem ->
                mem.copy(notes = mem.notes.filterNot { it.id == noteId })
            }
            refreshAfterMemoryChange(updated)
            showBanner("Note removed from jarvis_data.json.")
        }
    }

    // --- Research CRUD ---

    fun addResearch(topic: String, summary: String) {
        if (topic.isBlank() && summary.isBlank()) return
        scope.launch {
            val item = ResearchItem(
                topic = topic.ifBlank { "Orbital Note" }.trim(),
                summary = summary.ifBlank { topic }.trim()
            )
            val updated = repository.editMemory { mem ->
                mem.copy(research = listOf(item) + mem.research)
            }
            refreshAfterMemoryChange(updated)
            showBanner("Research entry saved to jarvis_data.json.")
        }
    }

    fun deleteResearch(id: String) {
        scope.launch {
            val updated = repository.editMemory { mem ->
                mem.copy(research = mem.research.filterNot { it.id == id })
            }
            refreshAfterMemoryChange(updated)
        }
    }

    // --- Tasks CRUD ---

    fun addTask(title: String, priority: TaskPriority, notes: String = "") {
        if (title.isBlank()) return
        scope.launch {
            val task = JarvisTask(
                title = title.trim(),
                priority = priority,
                notes = notes.trim()
            )
            val updated = repository.editMemory { mem ->
                mem.copy(tasks = listOf(task) + mem.tasks)
            }
            refreshAfterMemoryChange(updated)
            val feedback = "Task added: ${task.title} with ${priority.label.lowercase()} priority."
            _uiState.update { it.copy(lastSpokenResponse = feedback) }
            speechManager.speak(feedback)
        }
    }

    fun toggleTaskComplete(taskId: String) {
        scope.launch {
            val updated = repository.editMemory { mem ->
                mem.copy(
                    tasks = mem.tasks.map { task ->
                        if (task.id == taskId) {
                            val nextDone = !task.completed
                            task.copy(
                                completed = nextDone,
                                completedAt = if (nextDone) System.currentTimeMillis() else null
                            )
                        } else task
                    }
                )
            }
            refreshAfterMemoryChange(updated)
        }
    }

    fun updateTaskPriority(taskId: String, priority: TaskPriority) {
        scope.launch {
            val updated = repository.editMemory { mem ->
                mem.copy(
                    tasks = mem.tasks.map { task ->
                        if (task.id == taskId) task.copy(priority = priority) else task
                    }
                )
            }
            refreshAfterMemoryChange(updated)
        }
    }

    fun deleteTask(taskId: String) {
        scope.launch {
            val updated = repository.editMemory { mem ->
                mem.copy(tasks = mem.tasks.filterNot { it.id == taskId })
            }
            refreshAfterMemoryChange(updated)
            showBanner("Task deleted.")
        }
    }

    // --- Settings & Memory Management ---

    fun updateSettings(transform: (JarvisSettings) -> JarvisSettings) {
        scope.launch {
            val updated = repository.editMemory { mem ->
                mem.copy(settings = transform(mem.settings))
            }
            refreshAfterMemoryChange(updated)
            syncSpeechPreferences()
        }
    }

    fun markOverlayPermissionPrompted() {
        updateSettings { it.copy(hasPromptedOverlayPermission = true) }
    }

    fun clearConversations() {
        scope.launch {
            conversationMemoryStore.clearAll()
            val updated = repository.editMemory { mem ->
                mem.copy(conversations = emptyList())
            }
            refreshAfterMemoryChange(updated)
            showBanner("Conversation memory & chat history cleared.")
        }
    }

    fun forgetEverything() {
        scope.launch {
            conversationMemoryStore.clearAll()
            val updated = repository.editMemory { mem ->
                mem.copy(conversations = emptyList())
            }
            refreshAfterMemoryChange(updated)
            val reply = "Conversation memory cleared. I have started a fresh context."
            _uiState.update { it.copy(lastSpokenResponse = reply) }
            showBanner(reply)
            speechManager.speak(reply)
            finishLiveCaption(reply)
        }
    }

    fun startAutoChatForSelectedScope() {
        speechManager.finishFollowUpConversationListening()
        val chosen = AutoChatAppScope.fromStored(_uiState.value.memory.settings.autoChatAppScope)
        autoChatManager.startForAppScope(chosen)
    }

    fun updateAutoChatAppScope(appScope: AutoChatAppScope) {
        autoChatManager.updateAppScope(appScope)
        updateSettings { it.copy(autoChatAppScope = appScope.name) }
    }

    fun setAutoChatReplyToAllInGroup(enabled: Boolean, announce: Boolean = false) {
        autoChatManager.setReplyToAllInGroup(enabled, announce = announce)
        updateSettings { it.copy(autoChatReplyToAllInGroup = enabled) }
    }

    fun clearAutoChatDebugLog() {
        autoChatManager.clearDebugLog()
    }

    fun dismissImageGenState() {
        autoChatManager.clearImageGenState()
    }

    fun stopAutoChat() {
        speechManager.finishFollowUpConversationListening()
        val summary = autoChatManager.stopAutoChat()
        _uiState.update { it.copy(lastSpokenResponse = summary) }
        showBanner(summary)
        speechManager.speak(summary)
        finishLiveCaption(summary)
    }

    fun updateOrbSize(sizeDp: Float) {
        scope.launch { orbPreferencesRepository.setOrbSizeDp(sizeDp.toInt()) }
    }

    fun updateOrbShowBorder(show: Boolean) {
        scope.launch { orbPreferencesRepository.setShowBorder(show) }
    }

    fun updateOrbBorderColor(option: OrbBorderColorOption) {
        scope.launch { orbPreferencesRepository.setBorderColor(option) }
    }

    fun updateOrbBorderThickness(thicknessDp: Float) {
        scope.launch { orbPreferencesRepository.setBorderThicknessDp(thicknessDp) }
    }

    fun updateFloatingOrbBackground(bg: FloatingOrbBackground) {
        scope.launch { orbPreferencesRepository.setFloatingBackground(bg) }
    }

    fun updateShowOrbOnLockScreen(enabled: Boolean) {
        scope.launch { orbPreferencesRepository.setShowOrbOnLockScreen(enabled) }
    }

    fun resetOrbDefaults() {
        scope.launch { orbPreferencesRepository.resetDefaults() }
    }

    fun clearUniversalHistory() {
        scope.launch {
            val updated = repository.editMemory { mem ->
                mem.copy(universalHistory = emptyList())
            }
            refreshAfterMemoryChange(updated)
            showBanner("Universal multi-command history cleared.")
        }
    }

    fun resetAllMemory() {
        scope.launch {
            val fresh = repository.deleteMemory()
            refreshAfterMemoryChange(fresh)
            syncSpeechPreferences()
            syncWakeServiceState(
                enabled = fresh.settings.continuousListening && _uiState.value.hasAudioPermission,
                wakeWord = fresh.settings.wakeWord
            )
            showBanner("jarvis_data.json memory reset to clean state.")
        }
    }

    fun importJson(rawJson: String) {
        scope.launch {
            repository.importMemoryJson(rawJson)
                .onSuccess { imported ->
                    refreshAfterMemoryChange(imported)
                    syncSpeechPreferences()
                    showBanner("Imported jarvis_data.json successfully.")
                }
                .onFailure {
                    showBanner("Invalid jarvis_data.json file format.")
                }
        }
    }

    suspend fun getExportJson(): String {
        return repository.getRawJson()
    }

    private suspend fun refreshAfterMemoryChange(memory: JarvisMemoryData) {
        val raw = repository.getRawJson()
        val meta = repository.getStorageMeta()
        _uiState.update {
            it.copy(
                memory = memory,
                rawJson = raw,
                storageMeta = meta
            )
        }
        autoChatManager.syncPreferences(
            appScope = AutoChatAppScope.fromStored(memory.settings.autoChatAppScope),
            replyToAllInGroup = memory.settings.autoChatReplyToAllInGroup
        )
    }

    /**
     * Silently captures the active foreground screen node tree every 0.5 seconds so Mars Jarvis
     * always knows what is on screen without speaking or updating status captions.
     * Pauses automatically while Auto Chat is active or after "Close now".
     */
    private fun startSilentScreenWatcher() {
        silentScreenWatcherJob?.cancel()
        isForceClosedByUser = false
        silentScreenWatcherJob = scope.launch(Dispatchers.IO) {
            while (!isForceClosedByUser) {
                runCatching {
                    if (!JarvisSystemBridge.autoChatActive.value) {
                        val acc = JarvisSystemBridge.getAccessibilityService()
                        if (acc != null) {
                            val (pkg, nodes) = acc.captureSilentScreenContext(maxNodes = 48)
                            if (pkg.isNotBlank() && pkg != appContext.packageName) {
                                JarvisSystemBridge.updateSilentScreenNodes(
                                    packageName = pkg,
                                    nodes = nodes,
                                    timestampMs = SystemClock.elapsedRealtime()
                                )
                            } else if (nodes.isNotEmpty()) {
                                JarvisSystemBridge.updateSilentScreenNodes(
                                    packageName = pkg.ifBlank { JarvisSystemBridge.activeScreenPackage.value },
                                    nodes = nodes,
                                    timestampMs = SystemClock.elapsedRealtime()
                                )
                            }
                        }
                    }
                }
                delay(500L)
            }
        }
    }

    private suspend fun executeCurrentScreenAction(
        request: ScreenActionRequest,
        rawInput: String,
        source: String
    ) {
        var succeeded = false
        var reply = ""
        val showPointer = _uiState.value.memory.settings.showMousePointer

        try {
            val acc = JarvisSystemBridge.getAccessibilityService()
            if (acc == null) {
                notifyAccessibilityRequiredForExplain()
                reply = "Turn ON Mars Accessibility to use Explain & Do and screen taps."
                return
            }

            when (request.verb) {
                ScreenActionVerb.SCROLL_DOWN -> {
                    succeeded = runCatching { acc.scrollAndSettle(forward = true, settleMs = 150L) }.getOrDefault(false)
                    reply = if (succeeded) "Scrolled down." else "Could not scroll down on this screen."
                }
                ScreenActionVerb.SCROLL_UP -> {
                    succeeded = runCatching { acc.scrollAndSettle(forward = false, settleMs = 150L) }.getOrDefault(false)
                    reply = if (succeeded) "Scrolled up." else "Could not scroll up on this screen."
                }
                ScreenActionVerb.BACK -> {
                    succeeded = runCatching { acc.pressBackGlobal() }.getOrDefault(false)
                    reply = if (succeeded) "Went back." else "Could not go back right now."
                }
                ScreenActionVerb.TYPE -> {
                    succeeded = runCatching { acc.typeIntoField(request.typeValue) }.getOrDefault(false)
                    reply = if (succeeded) "Typed it on screen." else "I could not find an input field on the screen."
                }
                else -> {
                    // Step 1: Resolve ONE real AccessibilityNodeInfo with non-empty on-screen bounds
                    val targetCandidates = when (request.verb) {
                        ScreenActionVerb.DISMISS_AD -> listOf("Skip ad", "Skip", "Close ad", "Close", "Dismiss", "Cancel", "X")
                        ScreenActionVerb.PLAY -> listOf("Play", request.targetText)
                        ScreenActionVerb.PAUSE -> listOf("Pause", request.targetText)
                        ScreenActionVerb.CLOSE_DIALOG -> listOf("Close", "Dismiss", "Cancel", "No thanks", "Not now", "X")
                        else -> listOf(request.targetText)
                    }.filter { it.isNotBlank() }.distinct()

                    var resolvedNode: JarvisAccessibilityService.ResolvedScreenNode? = null
                    for (cand in targetCandidates) {
                        resolvedNode = acc.findBestVisibleNodeByTarget(cand)
                        if (resolvedNode != null) break
                    }

                    // If not found yet, check live silent node cache & re-resolve real node
                    if (resolvedNode == null) {
                        val now = SystemClock.elapsedRealtime()
                        val ageMs = now - JarvisSystemBridge.lastSilentScanAtMs.value
                        val cachedNodes = if (ageMs <= 1_500L && JarvisSystemBridge.silentScreenNodes.value.isNotEmpty()) {
                            JarvisSystemBridge.silentScreenNodes.value
                        } else {
                            val freshPair = withContext(Dispatchers.IO) {
                                runCatching { acc.captureSilentScreenContext(maxNodes = 48) }
                                    .getOrDefault("" to emptyList())
                            }
                            if (freshPair.second.isNotEmpty()) {
                                JarvisSystemBridge.updateSilentScreenNodes(freshPair.first, freshPair.second, SystemClock.elapsedRealtime())
                            }
                            freshPair.second
                        }
                        val matchIdx = runCatching { ScreenCommandHelper.findBestMatchingNodeIndex(request, cachedNodes) }.getOrNull()
                        if (matchIdx != null) {
                            val cached = cachedNodes[matchIdx]
                            val labelHint = cached.text.ifBlank { cached.contentDescription.ifBlank { cached.label } }
                            resolvedNode = acc.findBestVisibleNodeByTarget(labelHint)
                        }
                    }

                    // Scroll once + 150ms settle if still missing
                    if (resolvedNode == null && request.verb !in setOf(ScreenActionVerb.DISMISS_AD, ScreenActionVerb.CLOSE_DIALOG)) {
                        for (cand in targetCandidates) {
                            resolvedNode = acc.scrollUntilTargetVisible(cand, maxScrolls = 2, settleMs = 150L)
                            if (resolvedNode != null) break
                        }
                    }

                    if (resolvedNode != null) {
                        // Hide fake cursor arrow during real taps; show ripple strictly at exact real bounds center
                        if (showPointer) {
                            JarvisSystemBridge.emitVisualGuide(
                                VisualGuideCommand.MoveAndTap(
                                    resolvedNode.bounds.exactCenterX(),
                                    resolvedNode.bounds.exactCenterY(),
                                    showPointer = false
                                )
                            )
                        }
                        succeeded = runCatching {
                            acc.tapNodeByRealBounds(resolvedNode)
                        }.getOrElse { e ->
                            if (e is CancellationException) throw e
                            Log.w(TAG, "tapNodeByRealBounds failed: ${e.message}")
                            false
                        }
                        if (succeeded) {
                            reply = when (request.verb) {
                                ScreenActionVerb.DISMISS_AD -> "Ad closed."
                                ScreenActionVerb.PLAY -> "Playing."
                                ScreenActionVerb.PAUSE -> "Paused."
                                ScreenActionVerb.CLOSE_DIALOG -> "Closed."
                                else -> "Done."
                            }
                        }
                    }

                    // Never guess random coordinates! Only report clearly if real node wasn't found.
                    if (!succeeded) {
                        val closest = acc.findClosestMatchingNode(request.targetText)
                        if (closest != null) {
                            pendingCandidateNode = closest
                            waitingForCandidateConfirm = true
                            isExplainSpotlightActive = true
                            JarvisSystemBridge.emitVisualGuide(
                                VisualGuideCommand.Spotlight(
                                    left = closest.bounds.left.toFloat(),
                                    top = closest.bounds.top.toFloat(),
                                    right = closest.bounds.right.toFloat(),
                                    bottom = closest.bounds.bottom.toFloat(),
                                    label = "Is it this one? (${closest.label})",
                                    dimOutside = true,
                                    pulse = true
                                )
                            )
                            reply = "I can't find ${request.targetText} on this screen. Is it this one?"
                        } else {
                            reply = "I can't find ${request.targetText} on this screen."
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "executeCurrentScreenAction error: ${e.message}", e)
            reply = "I could not complete that screen action right now."
        }

        if (showPointer && succeeded && !waitingForCandidateConfirm) {
            scope.launch {
                delay(420L)
                JarvisSystemBridge.emitVisualGuide(VisualGuideCommand.HideAll)
            }
        }

        runCatching {
            conversationMemoryStore.recordTurn(rawInput, reply)
            persistCommandResult(
                rawInput = rawInput,
                source = source,
                intentName = "CURRENT_SCREEN_ACTION",
                spokenResponse = reply,
                updatedMemory = _uiState.value.memory,
                navigateTo = null,
                noteSearchQuery = null
            )
        }.onFailure { Log.w(TAG, "persistCommandResult failed for screen action: ${it.message}") }
        _uiState.update { it.copy(lastSpokenResponse = reply) }
        finishLiveCaption(reply)
        speechManager.speak(reply)
    }

    /**
     * Immediately stops silent screen watching, Auto Chat, voice listening, floating orb,
     * wake service, and closes Mars Jarvis completely.
     */
    fun closeMarsNow() {
        isForceClosedByUser = true
        silentScreenWatcherJob?.cancel()
        silentScreenWatcherJob = null
        planExecutionJob?.cancel()
        liveShareJob?.cancel()
        storageScanJob?.cancel()
        uiTransformJob?.cancel()

        runCatching { autoChatManager.stopAutoChat() }
        runCatching { speechManager.stopPushToTalk() }
        runCatching { speechManager.finishFollowUpConversationListening() }
        runCatching {
            MarsFloatingService.cancelRestartAndMarkStopped(appContext)
            appContext.startService(
                Intent(appContext, MarsFloatingService::class.java).apply {
                    action = MarsFloatingService.ACTION_STOP
                }
            )
        }
        runCatching {
            appContext.startService(
                Intent(appContext, JarvisWakeService::class.java).apply {
                    action = JarvisWakeService.ACTION_STOP
                }
            )
        }
        setFloatingOrbState(active = false, minimized = false)
        _uiState.update {
            it.copy(
                isPlanRunning = false,
                isLiveScreenSharing = false,
                isStorageScanning = false,
                lastSpokenResponse = "Closing now."
            )
        }
        JarvisSystemBridge.emitCloseAppNow()
    }

    fun unlockUiRebuildStudio(candidateKey: String) {
        if (UiRebuildKeyVerifier.verify(candidateKey)) {
            _uiState.update {
                it.copy(
                    uiRebuildState = it.uiRebuildState.copy(
                        isUnlocked = true,
                        unlockError = null,
                        rebuildError = null
                    )
                )
            }
            showBanner("UI Rebuild Studio unlocked.")
        } else {
            _uiState.update {
                it.copy(
                    uiRebuildState = it.uiRebuildState.copy(
                        isUnlocked = false,
                        unlockError = "Invalid access key. You can get the key from the owner of the app."
                    )
                )
            }
        }
    }

    fun lockUiRebuildStudio() {
        _uiState.update {
            it.copy(
                uiRebuildState = it.uiRebuildState.copy(
                    isUnlocked = false,
                    unlockError = null,
                    rebuildError = null,
                    pendingPreview = null,
                    referenceBackgroundBitmap = null
                )
            )
        }
    }

    fun transformUiStyle(
        prompt: String,
        referenceUri: Uri?,
        isVideoReference: Boolean,
        referenceLabel: String
    ) {
        val currentRebuild = _uiState.value.uiRebuildState
        if (!currentRebuild.isUnlocked) return
        if (prompt.trim().isBlank() && referenceUri == null) {
            _uiState.update {
                it.copy(
                    uiRebuildState = it.uiRebuildState.copy(
                        rebuildError = "Enter an app name (e.g. ChatGPT, Gemini, TikTok, WhatsApp, Spotify, Facebook) or upload a screenshot."
                    )
                )
            }
            return
        }

        uiTransformJob?.cancel()
        uiTransformJob = scope.launch {
            _uiState.update {
                it.copy(
                    uiRebuildState = it.uiRebuildState.copy(
                        isTransforming = true,
                        transformProgress = 0.25f,
                        transformStatus = "Reading layout...",
                        rebuildError = null,
                        pendingPreview = null
                    )
                )
            }
            try {
                val outcome = uiStyleRebuilder.rebuildOrPreview(
                    prompt = prompt,
                    referenceUri = referenceUri,
                    isVideoReference = isVideoReference,
                    referenceLabel = referenceLabel
                ) { pct, status ->
                    _uiState.update {
                        it.copy(
                            uiRebuildState = it.uiRebuildState.copy(
                                transformProgress = pct,
                                transformStatus = status
                            )
                        )
                    }
                }
                when (outcome) {
                    is com.example.ai.UiRebuildOutcome.NeedsConfirmation -> {
                        _uiState.update {
                            it.copy(
                                uiRebuildState = it.uiRebuildState.copy(
                                    isTransforming = false,
                                    transformProgress = 0f,
                                    transformStatus = "",
                                    pendingPreview = outcome.preview,
                                    lastPromptUsed = prompt.trim(),
                                    lastReferenceLabel = referenceLabel
                                )
                            )
                        }
                        showBanner(outcome.preview.summaryText)
                    }
                    is com.example.ai.UiRebuildOutcome.AppliedTemplate -> {
                        applyStyleWithSteps(
                            newStyle = outcome.style,
                            backgroundBitmap = outcome.referenceBackgroundBitmap,
                            promptUsed = prompt.trim(),
                            referenceLabel = referenceLabel
                        )
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update {
                    it.copy(
                        uiRebuildState = it.uiRebuildState.copy(
                            isTransforming = false,
                            transformProgress = 0f,
                            transformStatus = "",
                            rebuildError = e.localizedMessage ?: "Could not rebuild UI. Previous theme kept."
                        )
                    )
                }
            }
        }
    }

    fun confirmPendingUiPreview() {
        val preview = _uiState.value.uiRebuildState.pendingPreview ?: return
        uiTransformJob?.cancel()
        uiTransformJob = scope.launch {
            applyStyleWithSteps(
                newStyle = preview.style,
                backgroundBitmap = if (preview.style.useReferenceBackground) preview.previewBitmap else null,
                promptUsed = _uiState.value.uiRebuildState.lastPromptUsed,
                referenceLabel = _uiState.value.uiRebuildState.lastReferenceLabel
            )
        }
    }

    fun cancelPendingUiPreview() {
        _uiState.update {
            it.copy(
                uiRebuildState = it.uiRebuildState.copy(
                    pendingPreview = null,
                    rebuildError = null
                )
            )
        }
    }

    private suspend fun applyStyleWithSteps(
        newStyle: com.example.ui.theme.CustomUiStyle,
        backgroundBitmap: Bitmap?,
        promptUsed: String,
        referenceLabel: String
    ) {
        _uiState.update {
            it.copy(
                uiRebuildState = it.uiRebuildState.copy(
                    isTransforming = true,
                    transformProgress = 0.80f,
                    transformStatus = "Applying to Home / Chat / Settings...",
                    pendingPreview = null,
                    activeCustomStyle = newStyle,
                    referenceBackgroundBitmap = backgroundBitmap,
                    lastPromptUsed = promptUsed,
                    lastReferenceLabel = referenceLabel
                )
            )
        }
        delay(220L)
        _uiState.update {
            it.copy(
                activeSection = AppSection.HOME,
                uiRebuildState = it.uiRebuildState.copy(
                    isTransforming = false,
                    transformProgress = 1f,
                    transformStatus = "Done - Tap to see"
                )
            )
        }
        showBanner("Done — Applied ${newStyle.styleName}")
    }

    fun resetUiToDefault() {
        uiTransformJob?.cancel()
        _uiState.update {
            it.copy(
                uiRebuildState = it.uiRebuildState.copy(
                    isTransforming = false,
                    transformProgress = 0f,
                    transformStatus = "",
                    rebuildError = null,
                    pendingPreview = null,
                    activeCustomStyle = null,
                    referenceBackgroundBitmap = null
                )
            )
        }
        showBanner("Default Mars Gold UI restored.")
    }

    // =========================================================================
    // Explain & Do Mode + Accessibility Popup + Copy/Paste to Keyboard
    // =========================================================================

    fun dismissAccessibilityPopup() {
        _uiState.update { it.copy(showAccessibilityRequiredPopup = false) }
    }

    private fun notifyAccessibilityRequiredForExplain() {
        val msg = "Turn ON Mars Accessibility to use Explain & Do"
        _uiState.update {
            it.copy(
                showAccessibilityRequiredPopup = true,
                aiRoutingState = AiRoutingState.Idle,
                isPlanRunning = false,
                lastSpokenResponse = msg
            )
        }
        JarvisSystemBridge.emitRequestAccessibilityPopup()
        showBanner(msg)
        speechManager.speak(msg)
        clearLiveCaptionSoon(msg)
    }

    private fun clearExplainSpotlightImmediate() {
        isExplainSpotlightActive = false
        waitingForFinalUserTap = false
        pendingFinalStepNode = null
        waitingForCandidateConfirm = false
        pendingCandidateNode = null
        JarvisSystemBridge.setCurrentHighlightedElement(null)
        JarvisSystemBridge.emitVisualGuide(VisualGuideCommand.HideAll)
    }

    private fun handleExplainControlCommand(cmd: ExplainControlCommand) {
        when (cmd) {
            ExplainControlCommand.STOP -> {
                explainDoJob?.cancel()
                planExecutionJob?.cancel()
                speechManager.cancelStreamingSpeech()
                activeExplainDoSteps = emptyList()
                activeExplainDoIndex = 0
                activeExplainDoTask = ""
                clearExplainSpotlightImmediate()
                val msg = "Exited Explain Mode."
                _uiState.update {
                    it.copy(
                        isPlanRunning = false,
                        aiRoutingState = AiRoutingState.Idle,
                        lastSpokenResponse = msg
                    )
                }
                speechManager.speak(msg)
                clearLiveCaptionSoon(msg)
            }
            ExplainControlCommand.TAP_IT_FOR_ME -> {
                val acc = JarvisSystemBridge.getAccessibilityService()
                val targetNode = pendingFinalStepNode ?: pendingCandidateNode
                if (acc == null) {
                    notifyAccessibilityRequiredForExplain()
                    return
                }
                if (targetNode != null) {
                    clearExplainSpotlightImmediate()
                    scope.launch {
                        val tapped = acc.tapNodeByRealBounds(targetNode)
                        val msg = if (tapped) "Tapped ${targetNode.label}." else "Could not tap ${targetNode.label}."
                        showBanner(msg)
                        speechManager.speak(msg)
                        clearLiveCaptionSoon(msg)
                    }
                }
            }
            ExplainControlCommand.YES_THAT_ONE -> {
                val candidate = pendingCandidateNode
                val acc = JarvisSystemBridge.getAccessibilityService()
                if (candidate != null && acc != null) {
                    waitingForCandidateConfirm = false
                    pendingCandidateNode = null
                    clearExplainSpotlightImmediate()
                    scope.launch {
                        val tapped = acc.tapNodeByRealBounds(candidate)
                        if (tapped && activeExplainDoSteps.isNotEmpty() && activeExplainDoIndex < activeExplainDoSteps.lastIndex) {
                            delay(800L)
                            activeExplainDoIndex++
                            runExplainDoFromIndex(activeExplainDoIndex)
                        } else {
                            val msg = if (tapped) "Tapped ${candidate.label}." else "Could not tap ${candidate.label}."
                            showBanner(msg)
                            speechManager.speak(msg)
                            clearLiveCaptionSoon(msg)
                        }
                    }
                }
            }
            ExplainControlCommand.NO_NOT_THAT -> {
                waitingForCandidateConfirm = false
                pendingCandidateNode = null
                clearExplainSpotlightImmediate()
                val msg = "Okay, I did not tap it. Tell me which button to highlight or say Stop."
                showBanner(msg)
                speechManager.speak(msg)
                clearLiveCaptionSoon(msg)
            }
            ExplainControlCommand.NEXT -> {
                if (activeExplainDoSteps.isNotEmpty() && activeExplainDoIndex < activeExplainDoSteps.lastIndex) {
                    activeExplainDoIndex++
                    runExplainDoFromIndex(activeExplainDoIndex)
                }
            }
            ExplainControlCommand.BACK -> {
                if (activeExplainDoSteps.isNotEmpty() && activeExplainDoIndex > 0) {
                    activeExplainDoIndex--
                    runExplainDoFromIndex(activeExplainDoIndex)
                } else {
                    JarvisSystemBridge.getAccessibilityService()?.pressBackGlobal()
                }
            }
        }
    }

    private fun startExplainAndDoMode(
        request: ExplainAndDoRequest,
        rawInput: String,
        source: String
    ) {
        if (JarvisSystemBridge.getAccessibilityService() == null) {
            notifyAccessibilityRequiredForExplain()
            return
        }
        explainDoJob?.cancel()
        planExecutionJob?.cancel()
        explainDoJob = scope.launch {
            isExplainSpotlightActive = true
            waitingForFinalUserTap = false
            waitingForCandidateConfirm = false
            pendingFinalStepNode = null
            pendingCandidateNode = null
            activeExplainDoTask = request.taskDescription
            updateLiveCaption("Planning steps...")

            val activePkg = JarvisSystemBridge.activeScreenPackage.value
            val offlineSteps = ExplainAndDoPlanner.buildOfflineTaskGuideSteps(
                taskDescription = request.taskDescription,
                appHint = request.appHint,
                activePackage = activePkg
            )
            val plannedSteps = offlineSteps ?: generateAiExplainDoSteps(request)
            if (plannedSteps.isEmpty()) {
                clearExplainSpotlightImmediate()
                val msg = "I could not build steps for ${request.taskDescription}."
                showBanner(msg)
                speechManager.speak(msg)
                clearLiveCaptionSoon(msg)
                return@launch
            }

            activeExplainDoSteps = plannedSteps
            activeExplainDoIndex = 0

            val summary = "Showing you how to ${request.taskDescription}."
            conversationMemoryStore.recordTurn(rawInput, summary)
            persistCommandResult(
                rawInput = rawInput,
                source = "$source (Explain & Do)",
                intentName = "EXPLAIN_AND_DO",
                spokenResponse = summary,
                updatedMemory = _uiState.value.memory,
                navigateTo = null,
                noteSearchQuery = null,
                useFollowUp = false,
                suppressSpeech = true
            )

            // If user explicitly named another app not currently open, open it first
            val hintApp = request.appHint?.trim().orEmpty()
            if (hintApp.isNotBlank() && !activePkg.contains(hintApp.replace(" ", ""), ignoreCase = true)) {
                val opened = deviceExecutor.openAppByName(hintApp).success
                if (opened) delay(1_100L)
            }

            runExplainDoFromIndex(0)
        }
    }

    private fun runExplainDoFromIndex(startIndex: Int) {
        explainDoJob?.cancel()
        explainDoJob = scope.launch {
            val acc = JarvisSystemBridge.getAccessibilityService()
                ?: run {
                    notifyAccessibilityRequiredForExplain()
                    return@launch
                }
            val steps = activeExplainDoSteps
            if (steps.isEmpty()) {
                clearExplainSpotlightImmediate()
                return@launch
            }
            isExplainSpotlightActive = true

            for (idx in startIndex until steps.size) {
                currentCoroutineContext().ensureActive()
                activeExplainDoIndex = idx
                val step = steps[idx]
                val isLast = idx == steps.lastIndex || step.isLastStep ||
                    (idx == steps.lastIndex && ExplainAndDoPlanner.isFinalConfirmOrDestructiveStep(step.stepTitle, activeExplainDoTask))

                val candidates = buildList {
                    if (step.useChatHeaderTitle) {
                        val headerTitle = runCatching {
                            acc.getActiveChatHeaderInfo(JarvisSystemBridge.activeScreenPackage.value)?.chatTitle
                        }.getOrNull().orEmpty()
                        if (headerTitle.isNotBlank()) add(headerTitle)
                    }
                    addAll(step.targetCandidates)
                }.distinct()

                var resolved: JarvisAccessibilityService.ResolvedScreenNode? = null
                for (cand in candidates) {
                    resolved = acc.findBestVisibleNodeByTarget(cand)
                    if (resolved != null) break
                }
                if (resolved == null && step.scrollIfMissing) {
                    for (cand in candidates) {
                        resolved = acc.scrollUntilTargetVisible(cand, maxScrolls = 3, settleMs = 150L)
                        if (resolved != null) break
                    }
                }

                if (resolved == null) {
                    // NEVER guess a tap! Highlight closest match and ask the user.
                    val fallbackQuery = candidates.firstOrNull { it.isNotBlank() } ?: step.stepTitle
                    val closest = acc.findClosestMatchingNode(fallbackQuery)
                    if (closest != null) {
                        pendingCandidateNode = closest
                        waitingForCandidateConfirm = true
                        JarvisSystemBridge.setCurrentHighlightedElement(
                            HighlightedElementInfo(
                                text = closest.text,
                                contentDescription = closest.contentDescription,
                                label = closest.label,
                                left = closest.bounds.left,
                                top = closest.bounds.top,
                                right = closest.bounds.right,
                                bottom = closest.bounds.bottom
                            )
                        )
                        JarvisSystemBridge.emitVisualGuide(
                            VisualGuideCommand.Spotlight(
                                left = closest.bounds.left.toFloat(),
                                top = closest.bounds.top.toFloat(),
                                right = closest.bounds.right.toFloat(),
                                bottom = closest.bounds.bottom.toFloat(),
                                label = "Is it this one? (${closest.label})",
                                dimOutside = true,
                                pulse = true
                            )
                        )
                        val ask = "I can't find ${step.stepTitle} on this screen. Is it this one?"
                        updateLiveCaption(ask)
                        speechManager.speak(ask)
                    } else {
                        clearExplainSpotlightImmediate()
                        val ask = "I can't find ${step.stepTitle} on this screen. Open the right page and try again."
                        showBanner(ask)
                        speechManager.speak(ask)
                        clearLiveCaptionSoon(ask)
                    }
                    return@launch
                }

                val label = ExplainAndDoPlanner.formatStepLabel(
                    stepNumber = idx + 1,
                    totalSteps = steps.size,
                    stepTitle = step.stepTitle,
                    isLastStep = isLast
                )
                JarvisSystemBridge.setCurrentHighlightedElement(
                    HighlightedElementInfo(
                        text = resolved.text,
                        contentDescription = resolved.contentDescription,
                        label = resolved.label,
                        left = resolved.bounds.left,
                        top = resolved.bounds.top,
                        right = resolved.bounds.right,
                        bottom = resolved.bounds.bottom
                    )
                )
                JarvisSystemBridge.emitVisualGuide(
                    VisualGuideCommand.Spotlight(
                        left = resolved.bounds.left.toFloat(),
                        top = resolved.bounds.top.toFloat(),
                        right = resolved.bounds.right.toFloat(),
                        bottom = resolved.bounds.bottom.toFloat(),
                        label = label,
                        dimOutside = true,
                        pulse = true
                    )
                )
                updateLiveCaption(label)

                if (isLast) {
                    // Safety rule: Keep spotlight & dim ON, do NOT auto-tap final destructive/confirm step!
                    waitingForFinalUserTap = true
                    pendingFinalStepNode = resolved
                    val prompt = step.spokenInstruction.ifBlank {
                        "Last step: tap ${resolved.label} here. I will not tap it for you."
                    }
                    speechManager.speak(prompt)
                    return@launch
                } else {
                    // Show spotlight for 1.2s, tap exact real bounds center, remove dim immediately, wait 800ms
                    speechManager.speak(step.spokenInstruction)
                    delay(1_200L)
                    val tapped = acc.tapNodeByRealBounds(resolved)
                    JarvisSystemBridge.emitVisualGuide(VisualGuideCommand.HideAll)
                    if (!tapped) {
                        val msg = "Could not tap ${resolved.label}. Tap it yourself and say Next."
                        updateLiveCaption(msg)
                        speechManager.speak(msg)
                        return@launch
                    }
                    delay(800L)
                }
            }
            clearExplainSpotlightImmediate()
        }
    }

    private suspend fun generateAiExplainDoSteps(request: ExplainAndDoRequest): List<ExplainDoStep> {
        return runCatching {
            val acc = JarvisSystemBridge.getAccessibilityService()
            val visibleSummary = acc?.collectAllVisibleExplainElements(20)
                ?.joinToString("\n") { "- [${it.elementType}] ${it.label}" }
                .orEmpty()
            val sys = """
                You are Mars Jarvis planning a visual step-by-step UI walkthrough.
                Return ONLY a valid JSON array of 2 to 5 steps (no markdown, no explanation):
                [{"title":"Tap Settings","targets":["Settings","More options"],"instruction":"Tap Settings to open options.","isLastStep":false}]
                The final step MUST have "isLastStep": true.
                Speak in simple default English.
            """.trimIndent()
            val user = """
                Task: ${request.taskDescription}
                App hint: ${request.appHint ?: JarvisSystemBridge.activeScreenPackage.value}
                Currently visible elements:
                $visibleSummary
            """.trimIndent()
            val raw = aiManager.generateWithProviderRouting(
                systemPrompt = sys,
                userMessage = user,
                responseMimeType = "application/json",
                maxTokens = 700
            )
            val clean = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val arr = JSONArray(clean)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val title = obj.optString("title").trim()
                    val targetsArr = obj.optJSONArray("targets")
                    val targets = buildList {
                        if (targetsArr != null) {
                            for (j in 0 until targetsArr.length()) {
                                val t = targetsArr.optString(j).trim()
                                if (t.isNotBlank()) add(t)
                            }
                        }
                        if (isEmpty() && title.isNotBlank()) add(title.removePrefix("Tap ").trim())
                    }
                    if (title.isNotBlank() && targets.isNotEmpty()) {
                        add(
                            ExplainDoStep(
                                stepTitle = title,
                                targetCandidates = targets,
                                spokenInstruction = obj.optString("instruction", title),
                                isLastStep = obj.optBoolean("isLastStep", i == arr.length() - 1)
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun copyTextToClipboard(
        text: String,
        highlightBounds: android.graphics.Rect? = null,
        showToast: Boolean = true,
        announceInChat: Boolean = false,
        rawInputForChat: String = "Copy"
    ): Boolean {
        val clean = text.trim()
        if (clean.isBlank()) {
            val emptyMsg = "I didn't find anything to copy. Tell me what to copy or highlight it."
            showBanner(emptyMsg)
            if (announceInChat) {
                speechManager.speak(emptyMsg)
                clearLiveCaptionSoon(emptyMsg)
            }
            return false
        }

        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        cm.setPrimaryClip(ClipData.newPlainText("Mars", clean))

        scope.launch {
            copyHistoryRepository.addEntry(clean)
        }

        if (showToast) {
            Toast.makeText(appContext, "Copied \u2705", Toast.LENGTH_SHORT).show()
        }
        JarvisSystemBridge.emitVisualGuide(
            VisualGuideCommand.ShowCopiedPill(text = "Copied \u2705", durationMs = 1_500L)
        )
        if (highlightBounds != null && !highlightBounds.isEmpty) {
            JarvisSystemBridge.emitVisualGuide(
                VisualGuideCommand.Spotlight(
                    left = highlightBounds.left.toFloat(),
                    top = highlightBounds.top.toFloat(),
                    right = highlightBounds.right.toFloat(),
                    bottom = highlightBounds.bottom.toFloat(),
                    label = "Copied",
                    dimOutside = false,
                    pulse = false,
                    autoHideMs = 1_200L
                )
            )
        }

        val confirmMsg = ClipboardCommandHelper.formatCopiedConfirmation(clean)
        showBanner(confirmMsg)
        if (announceInChat) {
            scope.launch {
                persistCommandResult(
                    rawInput = rawInputForChat,
                    source = "CLIPBOARD",
                    intentName = "COPY_TO_CLIPBOARD",
                    spokenResponse = confirmMsg,
                    updatedMemory = _uiState.value.memory,
                    navigateTo = null,
                    noteSearchQuery = null,
                    useFollowUp = false,
                    suppressSpeech = true
                )
            }
            speechManager.speak("Copied. Now paste anywhere.")
            finishLiveCaption("Copied \u2705")
        }
        return true
    }

    fun clearCopyHistory() {
        scope.launch {
            copyHistoryRepository.clearHistory()
            showBanner("Copy history cleared.")
        }
    }

    private fun handleCopyCommand(
        req: CopyCommandRequest,
        rawInput: String,
        source: String
    ) {
        val acc = JarvisSystemBridge.getAccessibilityService()
        val highlighted = JarvisSystemBridge.currentHighlightedElement.value
        val lastMarsReply = _uiState.value.memory.conversations
            .firstOrNull { it.response.isNotBlank() }
            ?.response
            ?.trim()
            .orEmpty()
            .ifBlank { _uiState.value.lastSpokenResponse.trim() }
            .removePrefix("Mars:")
            .trim()

        var textToCopy = ""
        var highlightRect: android.graphics.Rect? = null

        when (req.kind) {
            CopyCommandKind.SPECIFIC_TEXT -> {
                textToCopy = req.specificText
            }
            CopyCommandKind.HIGHLIGHTED_OR_LAST_REPLY -> {
                if (highlighted != null && highlighted.copyableText.isNotBlank()) {
                    textToCopy = highlighted.copyableText
                    highlightRect = android.graphics.Rect(
                        highlighted.left,
                        highlighted.top,
                        highlighted.right,
                        highlighted.bottom
                    )
                } else {
                    textToCopy = lastMarsReply
                }
            }
            CopyCommandKind.LAST_REPLY -> {
                textToCopy = lastMarsReply
            }
            CopyCommandKind.SCREEN_ALL_TEXT -> {
                if (acc == null) {
                    notifyAccessibilityRequiredForExplain()
                    return
                }
                textToCopy = acc.collectAllVisibleTextTopToBottom()
            }
            CopyCommandKind.CODE -> {
                val src = highlighted?.copyableText.orEmpty().ifBlank { lastMarsReply }
                textToCopy = ClipboardCommandHelper.extractCodeBlock(src)
                    ?: ClipboardCommandHelper.extractCodeBlock(lastMarsReply)
                    .orEmpty()
            }
            CopyCommandKind.LINK -> {
                val src = highlighted?.copyableText.orEmpty().ifBlank { lastMarsReply }
                textToCopy = ClipboardCommandHelper.extractUrl(src)
                    ?: ClipboardCommandHelper.extractUrl(lastMarsReply)
                    ?: acc?.collectAllVisibleTextTopToBottom()?.let { ClipboardCommandHelper.extractUrl(it) }
                    .orEmpty()
            }
            CopyCommandKind.NUMBER -> {
                val src = highlighted?.copyableText.orEmpty().ifBlank { lastMarsReply }
                textToCopy = ClipboardCommandHelper.extractPhoneOrNumber(src)
                    ?: ClipboardCommandHelper.extractPhoneOrNumber(lastMarsReply)
                    ?: acc?.collectAllVisibleTextTopToBottom()?.let { ClipboardCommandHelper.extractPhoneOrNumber(it) }
                    .orEmpty()
            }
            CopyCommandKind.PASSWORD -> {
                val src = highlighted?.copyableText.orEmpty().ifBlank { lastMarsReply }
                textToCopy = ClipboardCommandHelper.extractPassword(src)
                    ?: ClipboardCommandHelper.extractPassword(lastMarsReply)
                    .orEmpty()
            }
        }

        if (textToCopy.isBlank()) {
            val emptyMsg = "I didn't find anything to copy. Tell me what to copy or highlight it."
            scope.launch {
                persistCommandResult(
                    rawInput = rawInput,
                    source = source,
                    intentName = "COPY_EMPTY",
                    spokenResponse = emptyMsg,
                    updatedMemory = _uiState.value.memory,
                    navigateTo = null,
                    noteSearchQuery = null,
                    useFollowUp = false,
                    suppressSpeech = true
                )
            }
            showBanner(emptyMsg)
            speechManager.speak(emptyMsg)
            clearLiveCaptionSoon(emptyMsg)
            return
        }

        copyTextToClipboard(
            text = textToCopy,
            highlightBounds = highlightRect,
            showToast = true,
            announceInChat = true,
            rawInputForChat = rawInput
        )
    }

    private suspend fun handlePasteCommand(rawInput: String, source: String) {
        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clipText = cm?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(appContext)
            ?.toString()
            .orEmpty()

        if (clipText.isBlank()) {
            val empty = "Your clipboard is empty. Copy something first."
            showBanner(empty)
            speechManager.speak(empty)
            clearLiveCaptionSoon(empty)
            return
        }

        val acc = JarvisSystemBridge.getAccessibilityService()
        if (acc == null) {
            notifyAccessibilityRequiredForExplain()
            return
        }

        val result = acc.pasteIntoFocusedOrBestInput(clipText)
        val reply = if (result.success) {
            "Pasted \u2705"
        } else {
            "I copied it, long-press the box and tap Paste."
        }
        persistCommandResult(
            rawInput = rawInput,
            source = source,
            intentName = "PASTE_FROM_CLIPBOARD",
            spokenResponse = reply,
            updatedMemory = _uiState.value.memory,
            navigateTo = null,
            noteSearchQuery = null,
            useFollowUp = false,
            suppressSpeech = true
        )
        showBanner(reply)
        speechManager.speak(if (result.success) "Pasted." else "I copied it, long-press the box and tap Paste.")
        finishLiveCaption(reply)
    }

    companion object {
        @Volatile
        private var instance: JarvisEngineController? = null

        fun getInstance(context: Context): JarvisEngineController {
            return instance ?: synchronized(this) {
                instance ?: JarvisEngineController(context.applicationContext).also { instance = it }
            }
        }
    }
}
