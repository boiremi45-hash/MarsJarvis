package com.example.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import com.example.ai.ApiKeyTestResult
import com.example.ai.ImageGenUiState
import com.example.ai.ScreenSuggestionOption
import com.example.ai.SuggestedReplyOption
import com.example.ai.UniversalExecutionPlan
import com.example.ai.UniversalPlanStep
import com.example.data.model.AssistantVoicePersona
import com.example.data.model.AutoChatAppScope
import com.example.data.model.JarvisMemoryData
import com.example.data.model.JarvisSettings
import com.example.data.model.TaskPriority
import com.example.data.repository.AiProviderPreference
import com.example.data.repository.ApiKeyRepository
import com.example.data.repository.CopyHistoryEntry
import com.example.data.repository.FloatingOrbBackground
import com.example.data.repository.JarvisMemoryRepository
import com.example.data.repository.MemoryStorageMeta
import com.example.data.repository.OrbBorderColorOption
import com.example.data.repository.OrbVisualConfig
import com.example.system.ActiveNotificationInfo
import com.example.system.AutoChatUiState
import com.example.system.InstalledAppInfo
import com.example.system.JarvisEngineController
import com.example.system.StorageScanResult
import com.example.ui.theme.UiRebuildState
import com.example.voice.AppSection
import com.example.voice.TtsVoiceOption
import com.example.voice.VoiceActivationState
import kotlinx.coroutines.flow.StateFlow

enum class MemoryTab(val label: String) {
    NOTES("Notes"),
    TASKS("Tasks"),
    LEARNED("Skills"),
    RESEARCH("Research"),
    SETTINGS("Settings"),
    CONVERSATIONS("Logs"),
    RAW_JSON("JSON")
}

enum class TaskStatusFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    COMPLETED("Done")
}

sealed interface AiRoutingState {
    data object Idle : AiRoutingState
    data object Processing : AiRoutingState
    data class Error(val message: String) : AiRoutingState
}

data class IncomingMessageAlert(
    val key: String,
    val appPackage: String,
    val appLabel: String,
    val senderName: String,
    val messageText: String,
    val canDirectReply: Boolean,
    val postTime: Long
)

data class JarvisUiState(
    val isLoading: Boolean = true,
    val activeSection: AppSection = AppSection.HOME,
    val memory: JarvisMemoryData = JarvisMemoryData(),
    val rawJson: String = "",
    val storageMeta: MemoryStorageMeta = MemoryStorageMeta(
        fileName = JarvisMemoryRepository.FILE_NAME,
        filePath = "",
        sizeBytes = 0L,
        exists = false,
        lastUpdated = 0L
    ),
    val activeMemoryTab: MemoryTab = MemoryTab.NOTES,
    val noteSearchQuery: String = "",
    val taskPriorityFilter: TaskPriority? = null,
    val taskStatusFilter: TaskStatusFilter = TaskStatusFilter.ALL,
    val voiceActivationState: VoiceActivationState = VoiceActivationState.IDLE,
    val partialTranscript: String = "",
    val rmsLevel: Float = 0f,
    val hasAudioPermission: Boolean = false,
    val hasStoragePermission: Boolean = false,
    val hasContactsPermission: Boolean = false,
    val hasCallPhonePermission: Boolean = false,
    val isSpeechServiceAvailable: Boolean = true,
    val aiRoutingState: AiRoutingState = AiRoutingState.Idle,
    val lastSpokenResponse: String = "Hello! I am Mars. How may I assist you today?",
    val statusBannerMessage: String? = null,
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val accessibilityEnabled: Boolean = false,
    val notificationAccessEnabled: Boolean = false,
    val overlayPermissionGranted: Boolean = false,
    val floatingOrbActive: Boolean = false,
    val floatingOrbMinimized: Boolean = false,
    val floatingOrbAlertPulse: Boolean = false,
    val screenCaptureReady: Boolean = false,
    val activeNotifications: List<ActiveNotificationInfo> = emptyList(),
    val activeScreenPackage: String = "",
    val lastScreenLines: List<String> = emptyList(),
    val flashlightOn: Boolean = false,
    val mediaVolumeSummary: String = "50%",
    val activePlan: UniversalExecutionPlan? = null,
    val currentPlanStepIndex: Int = -1,
    val isPlanRunning: Boolean = false,
    val pendingConfirmationStep: UniversalPlanStep? = null,
    val recoveryStep: UniversalPlanStep? = null,
    val recoveryPromptMessage: String? = null,
    val workingMemoryTrace: List<String> = emptyList(),
    val latestScreenshot: Bitmap? = null,
    val lastVisionTarget: Pair<Int, Int>? = null,
    val isNeuralLensScanning: Boolean = false,
    val neuralLensResult: String? = null,
    val neuralLensPreview: Bitmap? = null,
    // Typewriter Caption below Orb
    val liveActionCaption: String = "",
    val liveCaptionIsDone: Boolean = false,
    // 1. Smart Suggestions when user cannot find button
    val screenSuggestions: List<ScreenSuggestionOption> = emptyList(),
    val suggestionPrompt: String? = null,
    // 2. Auto Task - Incoming Message Alert
    val incomingMessageAlert: IncomingMessageAlert? = null,
    val suggestedReplies: List<SuggestedReplyOption> = emptyList(),
    val isGeneratingReplies: Boolean = false,
    // 3. Real Green Laser Storage Scan
    val isStorageScanning: Boolean = false,
    val storageScanProgress: Int = 0,
    val storageScanResult: StorageScanResult? = null,
    // 4. Share Screen Like Gemini (Live Screen Assist)
    val isLiveScreenSharing: Boolean = false,
    val liveScreenObservation: String = "",
    // 5. User Gemini & OpenRouter API Key Settings + Provider Routing
    val savedGeminiApiKey: String = "",
    val hasSavedGeminiApiKey: Boolean = false,
    val isTestingApiKey: Boolean = false,
    val apiKeyTestResult: ApiKeyTestResult? = null,
    val savedOpenRouterApiKey: String = "",
    val hasSavedOpenRouterApiKey: Boolean = false,
    val preferredAiProvider: AiProviderPreference = AiProviderPreference.AUTO,
    val openRouterModel: String = ApiKeyRepository.DEFAULT_OPENROUTER_MODEL,
    val isTestingOpenRouterKey: Boolean = false,
    val openRouterTestResult: ApiKeyTestResult? = null,
    val currentProviderLabel: String = "Using Gemini",
    // 6. Always-On Wake Word Service & Gemini-Style Trigger Mode
    val isWakeServiceRunning: Boolean = false,
    val isPassiveListeningActive: Boolean = false,
    val isConversationModeActive: Boolean = false,
    val isHoldToTalkActive: Boolean = false,
    // 7. Learned Screen-Recording Skills
    val isLearningVideoSkill: Boolean = false,
    val videoLearningStatus: String = "",
    val videoLearningError: String? = null,
    // 8. Orb Visual Settings (Size, Border, Floating Background)
    val orbConfig: OrbVisualConfig = OrbVisualConfig(),
    // 9. Auto Chat Mode
    val autoChatState: AutoChatUiState = AutoChatUiState(),
    // 10. Persistent Conversation Memory
    val rememberedEntityLabel: String? = null,
    val conversationTurnCount: Int = 0,
    // 11. Available Android TTS Voices (for Mars & Luna voice pickers)
    val availableTtsVoices: List<TtsVoiceOption> = emptyList(),
    // 12. Temporary UI Rebuild Studio (key-gated)
    val uiRebuildState: UiRebuildState = UiRebuildState(),
    // 13. Free direct HTTP image generation state (Pollinations.ai + Picsum backup)
    val imageGenState: ImageGenUiState = ImageGenUiState.Idle,
    val customImageApiUrl: String = "",
    // 14. Copy History (local-only DataStore, last 20 items) + Accessibility Gate Popup
    val copyHistory: List<CopyHistoryEntry> = emptyList(),
    val showAccessibilityRequiredPopup: Boolean = false
)

class JarvisViewModel(application: Application) : AndroidViewModel(application) {

    private val controller = JarvisEngineController.getInstance(application)
    val uiState: StateFlow<JarvisUiState> = controller.uiState

    fun loadMemory() = controller.loadMemory()
    fun refreshDeviceSystemStatus() = controller.refreshDeviceSystemStatus()
    fun setAudioPermissionGranted(granted: Boolean) = controller.setAudioPermissionGranted(granted)
    fun navigateTo(section: AppSection) = controller.navigateTo(section)
    fun selectMemoryTab(tab: MemoryTab) = controller.selectMemoryTab(tab)
    fun updateNoteSearchQuery(query: String) = controller.updateNoteSearchQuery(query)
    fun setTaskPriorityFilter(priority: TaskPriority?) = controller.setTaskPriorityFilter(priority)
    fun setTaskStatusFilter(filter: TaskStatusFilter) = controller.setTaskStatusFilter(filter)
    fun clearBanner() = controller.clearBanner()
    fun clearAiError() = controller.clearAiError()

    fun triggerPushToTalk() = controller.triggerPushToTalk()
    fun stopPushToTalk() = controller.stopPushToTalk()
    fun startHoldToTalk() = controller.startHoldToTalk()
    fun releaseHoldToTalk() = controller.releaseHoldToTalk()
    fun toggleContinuousListening() = controller.toggleContinuousListening()
    fun syncWakeServiceWithCurrentSettings() = controller.syncWakeServiceWithCurrentSettings()
    fun toggleMute() = controller.toggleMute()
    fun testVoice(persona: AssistantVoicePersona) = controller.testVoice(persona)
    fun executeTextCommand(command: String) = controller.executeTextCommand(command)

    fun runUniversalMultiCommand(
        command: String,
        source: String = "TEXT",
        switchToTasksTab: Boolean = true
    ) = controller.runUniversalMultiCommand(command, source, switchToTasksTab)

    fun confirmPendingStep() = controller.confirmPendingStep()
    fun skipPendingStep() = controller.skipPendingStep()
    fun retryRecoveryStep() = controller.retryRecoveryStep()
    fun skipRecoveryStep() = controller.skipRecoveryStep()
    fun abortActivePlan() = controller.abortActivePlan()
    fun captureScreenPreviewNow() = controller.captureScreenPreviewNow()

    fun runNeuralLensScan(bitmap: Bitmap?, promptHint: String = "Identify all objects, labels, and actionable details in clear English.") =
        controller.runNeuralLensScan(bitmap, promptHint)

    fun clearNeuralLens() = controller.clearNeuralLens()

    // 1. Smart Screen Suggestions
    fun scanScreenSuggestionsNow() = controller.scanScreenSuggestionsNow()
    fun selectScreenSuggestion(option: ScreenSuggestionOption) = controller.selectScreenSuggestion(option)
    fun dismissScreenSuggestions() = controller.dismissScreenSuggestions()

    // 2. Message Alert & Suggested Replies
    fun suggestRepliesForAlert() = controller.suggestRepliesForAlert()
    fun sendSuggestedReply(reply: SuggestedReplyOption) = controller.sendSuggestedReply(reply)
    fun openAppForUserReply() = controller.openAppForUserReply()
    fun dismissMessageAlert() = controller.dismissMessageAlert()

    // 3. Storage Scan
    fun startStorageScan() = controller.startStorageScan()
    fun clearScannedStorageCache() = controller.clearScannedStorageCache()
    fun leaveStorageAsIs() = controller.leaveStorageAsIs()

    // 4. Share Screen Like Gemini
    fun toggleLiveScreenSharing() = controller.toggleLiveScreenSharing()
    fun stopLiveScreenSharing() = controller.stopLiveScreenSharing()

    fun toggleFlashlight() = controller.toggleFlashlight()
    fun setMediaVolumePercent(percent: Int) = controller.setMediaVolumePercent(percent)
    fun sendMediaCommand(command: String) = controller.sendMediaCommand(command)
    fun launchInstalledApp(appNameOrPackage: String) = controller.launchInstalledApp(appNameOrPackage)
    fun openSettingsPanel(panel: String) = controller.openSettingsPanel(panel)
    fun readNotificationsNow() = controller.readNotificationsNow()
    fun dismissNotificationsNow() = controller.dismissNotificationsNow()
    fun runAccessibilityQuickAction(action: String, argument: String? = null) =
        controller.runAccessibilityQuickAction(action, argument)

    fun createNote(title: String, content: String, tagsRaw: String) =
        controller.createNote(title, content, tagsRaw)

    fun editNote(noteId: String, title: String, content: String, tagsRaw: String) =
        controller.editNote(noteId, title, content, tagsRaw)

    fun deleteNote(noteId: String) = controller.deleteNote(noteId)
    fun addResearch(topic: String, summary: String) = controller.addResearch(topic, summary)
    fun deleteResearch(id: String) = controller.deleteResearch(id)
    fun addTask(title: String, priority: TaskPriority, notes: String = "") =
        controller.addTask(title, priority, notes)

    fun toggleTaskComplete(taskId: String) = controller.toggleTaskComplete(taskId)
    fun updateTaskPriority(taskId: String, priority: TaskPriority) =
        controller.updateTaskPriority(taskId, priority)

    fun deleteTask(taskId: String) = controller.deleteTask(taskId)
    fun updateSettings(transform: (JarvisSettings) -> JarvisSettings) =
        controller.updateSettings(transform)

    fun markOverlayPermissionPrompted() = controller.markOverlayPermissionPrompted()
    fun clearConversations() = controller.clearConversations()
    fun clearUniversalHistory() = controller.clearUniversalHistory()
    fun resetAllMemory() = controller.resetAllMemory()
    fun importJson(rawJson: String) = controller.importJson(rawJson)
    suspend fun getExportJson(): String = controller.getExportJson()

    fun saveUserGeminiApiKey(apiKey: String) = controller.saveUserGeminiApiKey(apiKey)
    fun testUserGeminiApiKey(apiKey: String) = controller.testUserGeminiApiKey(apiKey)
    fun clearUserGeminiApiKey() = controller.clearUserGeminiApiKey()

    fun saveUserOpenRouterApiKey(apiKey: String) = controller.saveUserOpenRouterApiKey(apiKey)
    fun testUserOpenRouterApiKey(apiKey: String, model: String) =
        controller.testUserOpenRouterApiKey(apiKey, model)

    fun clearUserOpenRouterApiKey() = controller.clearUserOpenRouterApiKey()
    fun savePreferredAiProvider(provider: AiProviderPreference) =
        controller.savePreferredAiProvider(provider)

    fun saveOpenRouterModel(model: String) = controller.saveOpenRouterModel(model)
    fun saveCustomImageApiUrl(rawUrl: String) = controller.saveCustomImageApiUrl(rawUrl)

    fun learnCommandFromVideo(
        videoUri: Uri,
        triggerCommand: String,
        extraNotes: String = ""
    ) = controller.learnCommandFromVideo(videoUri, triggerCommand, extraNotes)

    fun executeLearnedSkill(skillId: String) = controller.executeLearnedSkill(skillId)
    fun deleteLearnedSkill(skillId: String) = controller.deleteLearnedSkill(skillId)
    fun clearVideoLearningError() = controller.clearVideoLearningError()
    fun openLearnedSkillsTab() {
        controller.navigateTo(AppSection.MEMORY)
        controller.selectMemoryTab(MemoryTab.LEARNED)
    }

    // 8. Orb Visual Settings
    fun updateOrbSize(sizeDp: Float) = controller.updateOrbSize(sizeDp)
    fun updateOrbShowBorder(show: Boolean) = controller.updateOrbShowBorder(show)
    fun updateOrbBorderColor(option: OrbBorderColorOption) = controller.updateOrbBorderColor(option)
    fun updateOrbBorderThickness(thicknessDp: Float) = controller.updateOrbBorderThickness(thicknessDp)
    fun updateFloatingOrbBackground(bg: FloatingOrbBackground) = controller.updateFloatingOrbBackground(bg)
    fun updateShowOrbOnLockScreen(enabled: Boolean) = controller.updateShowOrbOnLockScreen(enabled)
    fun resetOrbDefaults() = controller.resetOrbDefaults()

    // 9. Auto Chat & Memory Actions
    fun startAutoChatForSelectedScope() = controller.startAutoChatForSelectedScope()
    fun updateAutoChatAppScope(scope: AutoChatAppScope) = controller.updateAutoChatAppScope(scope)
    fun setAutoChatReplyToAllInGroup(enabled: Boolean) = controller.setAutoChatReplyToAllInGroup(enabled)
    fun clearAutoChatDebugLog() = controller.clearAutoChatDebugLog()
    fun dismissImageGenState() = controller.dismissImageGenState()
    fun stopAutoChat() = controller.stopAutoChat()
    fun forgetEverything() = controller.forgetEverything()

    // 10. UI Rebuild Studio & Force Close
    fun unlockUiRebuildStudio(key: String) = controller.unlockUiRebuildStudio(key)
    fun lockUiRebuildStudio() = controller.lockUiRebuildStudio()
    fun transformUiStyle(prompt: String, referenceUri: Uri?, isVideoReference: Boolean, referenceLabel: String) =
        controller.transformUiStyle(prompt, referenceUri, isVideoReference, referenceLabel)
    fun confirmPendingUiPreview() = controller.confirmPendingUiPreview()
    fun cancelPendingUiPreview() = controller.cancelPendingUiPreview()
    fun resetUiToDefault() = controller.resetUiToDefault()
    fun forceCloseMarsNow() = controller.closeMarsNow()

    // 11. Copy to Keyboard / Clipboard History & Accessibility Popup
    fun copyTextToClipboard(text: String) = controller.copyTextToClipboard(text)
    fun clearCopyHistory() = controller.clearCopyHistory()
    fun dismissAccessibilityPopup() = controller.dismissAccessibilityPopup()
}
