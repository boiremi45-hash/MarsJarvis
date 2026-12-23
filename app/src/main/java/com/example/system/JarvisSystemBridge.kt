package com.example.system

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import com.example.voice.SilentScreenNode
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

data class ActiveNotificationInfo(
    val key: String,
    val appPackage: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val postTime: Long,
    val isMessageLike: Boolean = false,
    val canDirectReply: Boolean = false,
    val notificationId: Int = 0,
    val senderName: String = "",
    val conversationTitle: String = "",
    val selfDisplayName: String = "",
    val isGroupConversation: Boolean = false,
    val isFromSelf: Boolean = false,
    val isReplyToSelf: Boolean = false,
    val messageTimestamp: Long = postTime
)

data class NotificationReplyHandle(
    val contentIntent: PendingIntent?,
    val replyAction: Notification.Action?,
    val remoteInputs: Array<RemoteInput>?
)

sealed interface VisualGuideCommand {
    data class MoveAndTap(
        val x: Float,
        val y: Float,
        val showPointer: Boolean = true
    ) : VisualGuideCommand

    data class DragHighlight(
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
        val showPointer: Boolean = true,
        val showHighlight: Boolean = true
    ) : VisualGuideCommand

    /**
     * Game-style spotlight: dims everything outside [left..right, top..bottom] to 80% black
     * (leaving target at 100% brightness), draws a glowing pulsing 3dp cyan rounded border,
     * and places [label] strictly above or below the target.
     * Set [dimOutside] = false for a crisp border-only highlight (e.g. brief copy confirmation).
     */
    data class Spotlight(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val label: String = "",
        val dimOutside: Boolean = true,
        val pulse: Boolean = true,
        val autoHideMs: Long = 0L
    ) : VisualGuideCommand

    data class ShowCopiedPill(
        val text: String = "Copied",
        val durationMs: Long = 1_500L
    ) : VisualGuideCommand

    data object HideAll : VisualGuideCommand
}

data class HighlightedElementInfo(
    val text: String,
    val contentDescription: String,
    val label: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val copyableText: String
        get() = text.trim().ifBlank { contentDescription.trim() }.ifBlank { label.trim() }
}

object JarvisSystemBridge {

    private var accessibilityServiceRef: WeakReference<JarvisAccessibilityService>? = null
    private var notificationServiceRef: WeakReference<JarvisNotificationListenerService>? = null
    private var screenCaptureServiceRef: WeakReference<JarvisScreenCaptureService>? = null

    private val notificationHandles = ConcurrentHashMap<String, NotificationReplyHandle>()

    private val _accessibilityConnected = MutableStateFlow(false)
    val accessibilityConnected: StateFlow<Boolean> = _accessibilityConnected.asStateFlow()

    private val _notificationConnected = MutableStateFlow(false)
    val notificationConnected: StateFlow<Boolean> = _notificationConnected.asStateFlow()

    private val _screenCaptureReady = MutableStateFlow(false)
    val screenCaptureReady: StateFlow<Boolean> = _screenCaptureReady.asStateFlow()

    private val _activeScreenPackage = MutableStateFlow("")
    val activeScreenPackage: StateFlow<String> = _activeScreenPackage.asStateFlow()

    private val _lastScreenLines = MutableStateFlow<List<String>>(emptyList())
    val lastScreenLines: StateFlow<List<String>> = _lastScreenLines.asStateFlow()

    private val _activeNotifications = MutableStateFlow<List<ActiveNotificationInfo>>(emptyList())
    val activeNotifications: StateFlow<List<ActiveNotificationInfo>> = _activeNotifications.asStateFlow()

    private val _incomingMessageEvents = MutableSharedFlow<ActiveNotificationInfo>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val incomingMessageEvents: SharedFlow<ActiveNotificationInfo> = _incomingMessageEvents.asSharedFlow()

    private val _autoChatActive = MutableStateFlow(false)
    val autoChatActive: StateFlow<Boolean> = _autoChatActive.asStateFlow()

    private val _flashlightOn = MutableStateFlow(false)
    val flashlightOn: StateFlow<Boolean> = _flashlightOn.asStateFlow()

    private val _latestScreenshot = MutableStateFlow<Bitmap?>(null)
    val latestScreenshot: StateFlow<Bitmap?> = _latestScreenshot.asStateFlow()

    private val _lastVisionTarget = MutableStateFlow<Pair<Int, Int>?>(null)
    val lastVisionTarget: StateFlow<Pair<Int, Int>?> = _lastVisionTarget.asStateFlow()

    private val _requestMediaProjectionFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val requestMediaProjectionFlow: SharedFlow<Unit> = _requestMediaProjectionFlow.asSharedFlow()

    private val _requestStoragePermissionFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val requestStoragePermissionFlow: SharedFlow<Unit> = _requestStoragePermissionFlow.asSharedFlow()

    private val _requestPhoneContactsPermissionFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val requestPhoneContactsPermissionFlow: SharedFlow<Unit> = _requestPhoneContactsPermissionFlow.asSharedFlow()

    private val _wakeServiceRunning = MutableStateFlow(false)
    val wakeServiceRunning: StateFlow<Boolean> = _wakeServiceRunning.asStateFlow()

    private val _passiveListeningActive = MutableStateFlow(false)
    val passiveListeningActive: StateFlow<Boolean> = _passiveListeningActive.asStateFlow()

    private val _conversationModeActive = MutableStateFlow(false)
    val conversationModeActive: StateFlow<Boolean> = _conversationModeActive.asStateFlow()

    private val _ttsSpeaking = MutableStateFlow(false)
    val ttsSpeaking: StateFlow<Boolean> = _ttsSpeaking.asStateFlow()

    private val _manualListeningActive = MutableStateFlow(false)
    val manualListeningActive: StateFlow<Boolean> = _manualListeningActive.asStateFlow()

    private val _visualGuideEvents = MutableSharedFlow<VisualGuideCommand>(extraBufferCapacity = 32)
    val visualGuideEvents: SharedFlow<VisualGuideCommand> = _visualGuideEvents.asSharedFlow()

    private val _unlockResultEvents = MutableSharedFlow<Boolean>(extraBufferCapacity = 8)
    val unlockResultEvents: SharedFlow<Boolean> = _unlockResultEvents.asSharedFlow()

    private val _silentScreenNodes = MutableStateFlow<List<SilentScreenNode>>(emptyList())
    val silentScreenNodes: StateFlow<List<SilentScreenNode>> = _silentScreenNodes.asStateFlow()

    private val _lastSilentScanAtMs = MutableStateFlow(0L)
    val lastSilentScanAtMs: StateFlow<Long> = _lastSilentScanAtMs.asStateFlow()

    private val _closeAppSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val closeAppSignal: SharedFlow<Unit> = _closeAppSignal.asSharedFlow()

    private val _currentHighlightedElement = MutableStateFlow<HighlightedElementInfo?>(null)
    val currentHighlightedElement: StateFlow<HighlightedElementInfo?> = _currentHighlightedElement.asStateFlow()

    private val _lastTapCalibrationLog = MutableStateFlow("")
    val lastTapCalibrationLog: StateFlow<String> = _lastTapCalibrationLog.asStateFlow()

    private val _requestAccessibilityPopupFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val requestAccessibilityPopupFlow: SharedFlow<Unit> = _requestAccessibilityPopupFlow.asSharedFlow()

    fun setCurrentHighlightedElement(info: HighlightedElementInfo?) {
        _currentHighlightedElement.value = info
    }

    fun recordTapCalibration(logLine: String) {
        _lastTapCalibrationLog.value = logLine
        android.util.Log.d("MarsTapCalibration", logLine)
    }

    fun emitRequestAccessibilityPopup() {
        _requestAccessibilityPopupFlow.tryEmit(Unit)
    }

    fun updateSilentScreenNodes(
        packageName: String,
        nodes: List<SilentScreenNode>,
        timestampMs: Long
    ) {
        if (packageName.isNotBlank()) {
            _activeScreenPackage.value = packageName
        }
        _silentScreenNodes.value = nodes
        _lastSilentScanAtMs.value = timestampMs
    }

    fun emitCloseAppNow() {
        _closeAppSignal.tryEmit(Unit)
    }

    fun setWakeServiceState(
        running: Boolean,
        conversationActive: Boolean,
        passiveActive: Boolean = false
    ) {
        _wakeServiceRunning.value = running
        _conversationModeActive.value = conversationActive
        _passiveListeningActive.value = passiveActive
    }

    fun setConversationModeActive(active: Boolean) {
        _conversationModeActive.value = active
    }

    fun setTtsSpeaking(speaking: Boolean) {
        _ttsSpeaking.value = speaking
    }

    fun setManualListeningActive(active: Boolean) {
        _manualListeningActive.value = active
    }

    fun emitVisualGuide(command: VisualGuideCommand) {
        _visualGuideEvents.tryEmit(command)
    }

    fun notifyUnlockResult(unlocked: Boolean) {
        _unlockResultEvents.tryEmit(unlocked)
    }

    fun requestMediaProjectionFromOverlay() {
        _requestMediaProjectionFlow.tryEmit(Unit)
    }

    fun requestStoragePermissionFromOverlay() {
        _requestStoragePermissionFlow.tryEmit(Unit)
    }

    fun requestPhoneContactsPermissionFromOverlay() {
        _requestPhoneContactsPermissionFlow.tryEmit(Unit)
    }

    fun attachAccessibilityService(service: JarvisAccessibilityService?) {
        accessibilityServiceRef = service?.let { WeakReference(it) }
        _accessibilityConnected.value = service != null
    }

    fun attachNotificationService(service: JarvisNotificationListenerService?) {
        notificationServiceRef = service?.let { WeakReference(it) }
        _notificationConnected.value = service != null
    }

    fun attachScreenCaptureService(service: JarvisScreenCaptureService?, ready: Boolean) {
        screenCaptureServiceRef = service?.let { WeakReference(it) }
        _screenCaptureReady.value = service != null && ready
    }

    fun getAccessibilityService(): JarvisAccessibilityService? = accessibilityServiceRef?.get()

    fun getNotificationService(): JarvisNotificationListenerService? = notificationServiceRef?.get()

    fun getScreenCaptureService(): JarvisScreenCaptureService? = screenCaptureServiceRef?.get()

    fun setAutoChatActive(active: Boolean) {
        _autoChatActive.value = active
    }

    fun updateActiveScreenPackage(packageName: String) {
        if (packageName.isNotBlank() && _activeScreenPackage.value != packageName) {
            _activeScreenPackage.value = packageName
        }
    }

    fun updateScreenSnapshot(packageName: String, lines: List<String>) {
        if (packageName.isNotBlank()) {
            _activeScreenPackage.value = packageName
        }
        _lastScreenLines.value = lines
    }

    fun updateNotifications(items: List<ActiveNotificationInfo>) {
        _activeNotifications.value = items
    }

    fun registerNotificationHandle(key: String, handle: NotificationReplyHandle) {
        notificationHandles[key] = handle
    }

    fun emitIncomingMessage(info: ActiveNotificationInfo) {
        _incomingMessageEvents.tryEmit(info)
    }

    fun sendDirectReply(context: Context, key: String, replyText: String): Boolean {
        val handle = notificationHandles[key] ?: return false
        val action = handle.replyAction ?: return false
        val remoteInputs = handle.remoteInputs ?: return false
        if (remoteInputs.isEmpty()) return false
        return runCatching {
            val intent = Intent()
            val bundle = Bundle()
            remoteInputs.forEach { input ->
                bundle.putCharSequence(input.resultKey, replyText)
            }
            RemoteInput.addResultsToIntent(remoteInputs, intent, bundle)
            action.actionIntent.send(context, 0, intent)
            true
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    fun openNotificationContent(key: String, context: Context? = null): Boolean {
        val handle = notificationHandles[key] ?: return false
        val pi = handle.contentIntent ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val options = ActivityOptions.makeBasic()
                options.setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                )
                pi.send(context, 0, null, null, null, null, options.toBundle())
            } else {
                pi.send()
            }
            true
        }.getOrElse {
            runCatching {
                pi.send()
                true
            }.getOrDefault(false)
        }
    }

    fun setFlashlightState(on: Boolean) {
        _flashlightOn.value = on
    }

    fun updateLatestScreenshot(bitmap: Bitmap?, targetPoint: Pair<Int, Int>? = null) {
        _latestScreenshot.value = bitmap
        if (targetPoint != null || bitmap == null) {
            _lastVisionTarget.value = targetPoint
        }
    }

    fun updateVisionTargetPoint(x: Int, y: Int) {
        _lastVisionTarget.value = x to y
    }

    fun isAccessibilityEnabledInSettings(context: Context): Boolean {
        if (accessibilityServiceRef?.get() != null) return true
        val expectedComponent = ComponentName(context, JarvisAccessibilityService::class.java)
        val enabledServices = runCatching {
            Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            )
        }.getOrNull().orEmpty()
        return enabledServices.split(':')
            .mapNotNull { ComponentName.unflattenFromString(it) }
            .any { it == expectedComponent }
    }

    fun isNotificationAccessEnabledInSettings(context: Context): Boolean {
        if (notificationServiceRef?.get() != null) return true
        val expectedComponent = ComponentName(context, JarvisNotificationListenerService::class.java)
        val enabledListeners = runCatching {
            Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            )
        }.getOrNull().orEmpty()
        return enabledListeners.split(':')
            .mapNotNull { ComponentName.unflattenFromString(it) }
            .any { it == expectedComponent }
    }
}
