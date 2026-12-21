package com.example.system

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.example.ai.AiManager
import com.example.ai.ImageGenUiState
import com.example.ai.MarsImageGenerator
import com.example.ai.PLACEHOLDER_FALLBACK_NOTE
import com.example.data.model.AutoChatAppScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private const val AUTO_CHAT_TAG = "AutoChatManager"

/**
 * Notification-driven Auto Chat engine.
 * - Reads incoming messages ONLY via [JarvisNotificationListenerService] (zero screen scanning / screenshots).
 * - Runs completely off the main thread on a dedicated [Dispatchers.IO] scope.
 * - Sends replies via [JarvisAccessibilityService] (1. Tap box -> 2. Type -> 3. Tap Send).
 * - Enforces banking/secure app protection, own-message filtering, answered message ID deduplication,
 *   group mention-only default ("Reply to all in this group" override), 3-second cooldown overlapping
 *   fast AI generation (< 5s total), silent replies (no Listening/Speaking loop), and a 3-entry debug log.
 */
class AutoChatManager(
    private val appContext: Context,
    @Suppress("UNUSED_PARAMETER") scope: CoroutineScope,
    private val aiManager: AiManager,
    private val deviceExecutor: DeviceControlExecutor,
    private val operatorNameProvider: () -> String = { "Tony" },
    private val wakeWordProvider: () -> String = { "tony" },
    private val appScopeProvider: () -> AutoChatAppScope = { AutoChatAppScope.ALL_APPS },
    private val replyToAllProvider: () -> Boolean = { false },
    private val onStatusUpdate: (caption: String, spokenAnnouncement: String?, playTone: Boolean) -> Unit
) {
    private val scopeExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable is CancellationException) return@CoroutineExceptionHandler
        val reason = (throwable.localizedMessage ?: throwable.message ?: "Unexpected Auto Chat error").take(72)
        Log.e(AUTO_CHAT_TAG, "Uncaught Auto Chat coroutine error: $reason", throwable)
        _stateFlow.update { cur -> cur.copy(lastError = reason) }
        appendDebugLog("[${nowTime()}] Error -> $reason")
    }
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + scopeExceptionHandler)
    private val sendMutex = Mutex()
    private val dedupLock = Any()

    private val _stateFlow = MutableStateFlow(AutoChatUiState())
    val stateFlow: StateFlow<AutoChatUiState> = _stateFlow.asStateFlow()

    private val _imageGenState = MutableStateFlow<ImageGenUiState>(ImageGenUiState.Idle)
    val imageGenState: StateFlow<ImageGenUiState> = _imageGenState.asStateFlow()

    fun clearImageGenState() {
        _imageGenState.value = ImageGenUiState.Idle
    }

    private var watchJob: Job? = null
    private val answeredMessageIds = LinkedHashSet<String>(AutoChatPolicy.MAX_ANSWERED_IDS + 16)
    private val answeredContentKeys = LinkedHashMap<String, Long>(AutoChatPolicy.MAX_ANSWERED_IDS + 16)
    private val sentRepliesHistory = LinkedHashMap<String, Long>(24)
    private val lastReplySentAtByConvo = ConcurrentHashMap<String, Long>()
    private val recentHistoryByConvo = ConcurrentHashMap<String, ArrayDeque<String>>()

    fun syncPreferences(appScope: AutoChatAppScope, replyToAllInGroup: Boolean) {
        _stateFlow.update { current ->
            val nextSubtitle = if (current.isActive && current.isGroupChat) {
                if (replyToAllInGroup) "Replying to all in group" else "Waiting for mention in group..."
            } else {
                current.statusSubtitle
            }
            current.copy(
                appScope = appScope,
                replyToAllInGroup = replyToAllInGroup,
                statusSubtitle = nextSubtitle
            )
        }
    }

    fun updateAppScope(appScope: AutoChatAppScope) {
        _stateFlow.update { current ->
            if (!current.isActive) {
                current.copy(appScope = appScope)
            } else {
                current.copy(
                    appScope = appScope,
                    pinnedContactName = "",
                    pinnedAppPackage = "",
                    appLabel = appScope.label,
                    statusSubtitle = "Waiting for new notifications..."
                )
            }
        }
    }

    fun shouldSuppressAlertFor(info: ActiveNotificationInfo): Boolean {
        val current = _stateFlow.value
        if (!current.isActive) return false
        if (current.pinnedAppPackage.isNotBlank()) {
            return info.appPackage.equals(current.pinnedAppPackage, ignoreCase = true)
        }
        return AutoChatPolicy.matchesScope(info.appPackage, current.appScope)
    }

    fun startCurrentScreenChat() {
        bgScope.launch {
            try {
                if (!ensurePermissionsReady()) return@launch

                val acc = JarvisSystemBridge.getAccessibilityService()
                val header = runCatching { acc?.getActiveChatHeaderInfo() }.getOrNull()
            val activePkg = header?.packageName
                ?.takeIf { it.isNotBlank() && it != appContext.packageName }
                ?: JarvisSystemBridge.activeScreenPackage.value
                    .takeIf { it.isNotBlank() && it != appContext.packageName }
                ?: ""

            if (activePkg.isNotBlank() && AutoChatPolicy.isBankingOrSecureApp(activePkg)) {
                val blockedLabel = AutoChatParser.friendlyAppLabel(activePkg, "this app")
                appendDebugLog("[${nowTime()}] Start blocked -> Banking/secure app ($blockedLabel) is protected.")
                _stateFlow.update { it.copy(lastError = "Blocked on banking/secure app") }
                notifyStatus(
                    caption = "Auto Chat disabled on $blockedLabel",
                    spoken = "Auto Chat is disabled for banking and secure apps."
                )
                return@launch
            }

            val selectedScope = appScopeProvider()
            val chatTitle = header?.chatTitle?.trim().orEmpty()
            val isGroup = header?.isLikelyGroup == true
            val appLabel = if (activePkg.isNotBlank()) {
                AutoChatParser.friendlyAppLabel(activePkg, selectedScope.label)
            } else {
                selectedScope.label
            }

            if (activePkg.isNotBlank() && chatTitle.isNotBlank()) {
                activateSession(
                    appScope = selectedScope,
                    pinnedContactName = chatTitle,
                    pinnedAppPackage = activePkg,
                    displayContact = chatTitle,
                    displayAppLabel = appLabel,
                    displayAppPackage = activePkg,
                    isGroupChat = isGroup
                )
            } else if (activePkg.isNotBlank()) {
                // Inside a chat app list (no specific chat header found): watch all incoming chats in this app
                activateSession(
                    appScope = selectedScope,
                    pinnedContactName = "",
                    pinnedAppPackage = activePkg,
                    displayContact = "",
                    displayAppLabel = appLabel,
                    displayAppPackage = activePkg,
                    isGroupChat = false
                )
            } else {
                // Started from inside Mars app: watch incoming notifications matching chosen app scope
                activateSession(
                    appScope = selectedScope,
                    pinnedContactName = "",
                    pinnedAppPackage = "",
                    displayContact = "",
                    displayAppLabel = selectedScope.label,
                    displayAppPackage = "",
                    isGroupChat = false
                )
            }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = (e.localizedMessage ?: e.message ?: "Could not start Auto Chat").take(72)
                Log.e(AUTO_CHAT_TAG, "startCurrentScreenChat failed: $reason", e)
                appendDebugLog("[${nowTime()}] Start failed -> $reason")
                _stateFlow.update { it.copy(isActive = false, lastError = reason) }
                JarvisSystemBridge.setAutoChatActive(false)
                notifyStatus(caption = "Auto Chat error: $reason", spoken = "Could not start Auto Chat.")
            }
        }
    }

    fun startForAppScope(scopeOverride: AutoChatAppScope? = null) {
        bgScope.launch {
            try {
                if (!ensurePermissionsReady()) return@launch
                val chosenScope = scopeOverride ?: appScopeProvider()
                activateSession(
                    appScope = chosenScope,
                    pinnedContactName = "",
                    pinnedAppPackage = "",
                    displayContact = "",
                    displayAppLabel = chosenScope.label,
                    displayAppPackage = "",
                    isGroupChat = false
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = (e.localizedMessage ?: e.message ?: "Could not start Auto Chat").take(72)
                Log.e(AUTO_CHAT_TAG, "startForAppScope failed: $reason", e)
                appendDebugLog("[${nowTime()}] Start failed -> $reason")
                _stateFlow.update { it.copy(isActive = false, lastError = reason) }
                JarvisSystemBridge.setAutoChatActive(false)
            }
        }
    }

    fun startNamedContactChat(contactName: String, appHint: String) {
        bgScope.launch {
            try {
                if (!ensurePermissionsReady()) return@launch
                val cleanContact = contactName.trim()
                val cleanAppHint = appHint.trim().ifBlank { "WhatsApp" }
                val resolvedPkg = resolveAppPackageHint(cleanAppHint)
                if (AutoChatPolicy.isBankingOrSecureApp(resolvedPkg, cleanAppHint)) {
                    appendDebugLog("[${nowTime()}] Start blocked -> Banking/secure app ($cleanAppHint) is protected.")
                    _stateFlow.update { it.copy(lastError = "Blocked on banking/secure app") }
                    notifyStatus(
                        caption = "Auto Chat disabled on $cleanAppHint",
                        spoken = "Auto Chat is disabled for banking and secure apps."
                    )
                    return@launch
                }
                val friendlyLabel = if (resolvedPkg.isNotBlank()) {
                    AutoChatParser.friendlyAppLabel(resolvedPkg, cleanAppHint)
                } else {
                    cleanAppHint
                }
                activateSession(
                    appScope = appScopeProvider(),
                    pinnedContactName = cleanContact,
                    pinnedAppPackage = resolvedPkg,
                    displayContact = cleanContact,
                    displayAppLabel = friendlyLabel,
                    displayAppPackage = resolvedPkg,
                    isGroupChat = false
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = (e.localizedMessage ?: e.message ?: "Could not start Auto Chat").take(72)
                Log.e(AUTO_CHAT_TAG, "startNamedContactChat failed: $reason", e)
                appendDebugLog("[${nowTime()}] Start failed -> $reason")
                _stateFlow.update { it.copy(isActive = false, lastError = reason) }
                JarvisSystemBridge.setAutoChatActive(false)
            }
        }
    }

    fun setReplyToAllInGroup(enabled: Boolean, announce: Boolean = false) {
        _stateFlow.update { current ->
            current.copy(
                replyToAllInGroup = enabled,
                statusSubtitle = if (current.isActive) {
                    if (enabled) "Replying to all in this group" else "Waiting for mention in group..."
                } else {
                    current.statusSubtitle
                }
            )
        }
        appendDebugLog(
            "[${nowTime()}] Group mode -> ${if (enabled) "Replying to all messages" else "Waiting for mention only"}"
        )
        if (announce) {
            val spoken = if (enabled) {
                "Okay, replying to all messages in this group."
            } else {
                "Okay, only replying when you are mentioned in this group."
            }
            notifyStatus(caption = "", spoken = spoken)
        }
    }

    fun clearDebugLog() {
        _stateFlow.update { it.copy(debugLog = emptyList(), lastError = null) }
    }

    fun injectUserMessage(message: String) {
        val current = _stateFlow.value
        val cleanMsg = message.trim()
        if (!current.isActive || cleanMsg.isBlank()) return

        bgScope.launch {
            val acc = JarvisSystemBridge.getAccessibilityService()
            if (acc == null) {
                appendDebugLog("[${nowTime()}] Inject message -> Sent: No (Accessibility off)")
                notifyStatus("Turn on Accessibility for Mars first", "Turn on Accessibility for Mars first")
                deviceExecutor.openSystemSettings("accessibility")
                return@launch
            }
            val targetPkg = current.appPackage.ifBlank { current.pinnedAppPackage }
            if (AutoChatPolicy.isBankingOrSecureApp(targetPkg, current.appLabel)) {
                appendDebugLog("[${nowTime()}] Inject blocked -> Banking/secure app")
                notifyStatus("Blocked on banking app", "Auto Chat is disabled for banking and secure apps.")
                return@launch
            }
            val replyText = AutoChatPolicy.enforceMaxTwoSentences(cleanMsg).ifBlank { cleanMsg }
            rememberSentReply(replyText)
            val result = sendMutex.withLock {
                acc.sendChatMessageViaAccessibility(
                    targetPackage = targetPkg,
                    replyText = replyText,
                    isRestrictedSocialApp = AutoChatPolicy.classifyApp(targetPkg, current.appLabel) == AutoChatAppReplyTier.TRY_SOCIAL_REPLY
                )
            }
            if (result.sent) {
                _stateFlow.update {
                    it.copy(
                        messagesSent = it.messagesSent + 1,
                        lastMarsReply = replyText,
                        lastError = null
                    )
                }
                appendDebugLog("[${nowTime()}] Custom message -> '$replyText' -> Sent: Yes")
                notifyStatus(caption = "", spoken = "Sent.")
            } else {
                forgetSentReply(replyText)
                val err = result.error ?: "Send failed"
                _stateFlow.update { it.copy(lastError = err) }
                appendDebugLog("[${nowTime()}] Custom message -> Sent: No ($err)")
                notifyStatus(caption = "", spoken = "Could not send message. $err.")
            }
        }
    }

    fun stopAutoChat(): String {
        val snapshot = _stateFlow.value
        watchJob?.cancel()
        watchJob = null
        JarvisSystemBridge.setAutoChatActive(false)
        _stateFlow.update { current ->
            AutoChatUiState(
                isActive = false,
                appScope = current.appScope,
                replyToAllInGroup = current.replyToAllInGroup,
                lastError = current.lastError,
                debugLog = current.debugLog
            )
        }
        if (!snapshot.isActive) {
            return "Auto Chat is not active."
        }
        val target = snapshot.contactName.ifBlank { snapshot.appLabel.ifBlank { snapshot.appScope.label } }
        val noun = if (snapshot.messagesSent == 1) "message" else "messages"
        appendDebugLog("[${nowTime()}] Stopped Auto Chat ($target, ${snapshot.messagesSent} sent)")
        return "Auto Chat stopped. $target, ${snapshot.messagesSent} $noun sent."
    }

    private suspend fun ensurePermissionsReady(): Boolean {
        val accService = JarvisSystemBridge.getAccessibilityService()
        val accEnabled = JarvisSystemBridge.isAccessibilityEnabledInSettings(appContext)
        if (!accEnabled || accService == null) {
            val reason = if (!accEnabled) "Accessibility permission is OFF" else "Accessibility service needs re-enabling"
            appendDebugLog("[${nowTime()}] Start failed -> $reason. Opened Settings.")
            _stateFlow.update { it.copy(isActive = false, lastError = reason) }
            JarvisSystemBridge.setAutoChatActive(false)
            notifyStatus(
                caption = "Turn on Accessibility for Mars first",
                spoken = "Turn on Accessibility for Mars first"
            )
            deviceExecutor.openSystemSettings("accessibility")
            return false
        }

        val notifEnabled = JarvisSystemBridge.isNotificationAccessEnabledInSettings(appContext)
        val notifService = JarvisSystemBridge.getNotificationService()
        if (!notifEnabled || notifService == null) {
            val reason = "Notification Access is OFF"
            appendDebugLog("[${nowTime()}] Start failed -> $reason. Opened Settings.")
            _stateFlow.update { it.copy(isActive = false, lastError = reason) }
            JarvisSystemBridge.setAutoChatActive(false)
            notifyStatus(
                caption = "Turn on Notification Access for Mars first",
                spoken = "Turn on Notification Access for Mars first so I can read incoming messages."
            )
            deviceExecutor.openSystemSettings("notification_access")
            return false
        }
        return true
    }

    private fun activateSession(
        appScope: AutoChatAppScope,
        pinnedContactName: String,
        pinnedAppPackage: String,
        displayContact: String,
        displayAppLabel: String,
        displayAppPackage: String,
        isGroupChat: Boolean
    ) {
        watchJob?.cancel()
        synchronized(dedupLock) {
            answeredMessageIds.clear()
            answeredContentKeys.clear()
            sentRepliesHistory.clear()
        }
        lastReplySentAtByConvo.clear()
        recentHistoryByConvo.clear()

        val replyToAll = replyToAllProvider()
        val initialSubtitle = when {
            isGroupChat && !replyToAll -> "Waiting for mention in group..."
            else -> "Waiting for new notifications..."
        }

        _stateFlow.update { prev ->
            AutoChatUiState(
                isActive = true,
                contactName = displayContact,
                appLabel = displayAppLabel,
                appPackage = displayAppPackage,
                messagesSent = 0,
                appScope = appScope,
                pinnedContactName = pinnedContactName,
                pinnedAppPackage = pinnedAppPackage,
                isGroupChat = isGroupChat,
                replyToAllInGroup = replyToAll,
                statusSubtitle = initialSubtitle,
                lastError = null,
                debugLog = prev.debugLog
            )
        }
        JarvisSystemBridge.setAutoChatActive(true)

        val targetDesc = if (displayContact.isNotBlank()) {
            "$displayContact on $displayAppLabel"
        } else {
            displayAppLabel
        }
        appendDebugLog("[${nowTime()}] Started -> Watching $targetDesc via notifications")

        // Speak ONCE on startup, then stay completely quiet (no Listening -> Speaking loop)
        val spoken = if (displayContact.isNotBlank()) {
            if (isGroupChat && !replyToAll) {
                "Auto Chat started for $displayContact on $displayAppLabel. Waiting for a mention."
            } else {
                "Auto Chat started with $displayContact on $displayAppLabel."
            }
        } else {
            "Auto Chat started for $displayAppLabel."
        }
        notifyStatus(caption = "", spoken = spoken)

        // Notification Listener ONLY — zero screen scanning, zero screenshots, zero polling loop
        watchJob = bgScope.launch {
            JarvisSystemBridge.incomingMessageEvents.collect { info ->
                if (!_stateFlow.value.isActive) return@collect
                launch {
                    try {
                        handleIncomingNotification(info)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val reason = (e.localizedMessage ?: e.message ?: "Notification error").take(64)
                        Log.e(AUTO_CHAT_TAG, "handleIncomingNotification failed: $reason", e)
                        appendDebugLog("[${nowTime()}] Incoming error -> $reason")
                    }
                }
            }
        }
    }

    private suspend fun handleIncomingNotification(info: ActiveNotificationInfo) {
        val state = _stateFlow.value
        if (!state.isActive) return
        if (info.appPackage == appContext.packageName || !info.isMessageLike) return
        if (info.isFromSelf) return

        val rawText = info.text.trim()
        if (rawText.isBlank()) return

        // Match pinned app/contact if started inside a specific chat, otherwise match chosen app scope
        if (state.pinnedAppPackage.isNotBlank()) {
            if (!isSameAppFamily(info.appPackage, state.pinnedAppPackage)) return
        } else if (!AutoChatPolicy.matchesScope(info.appPackage, state.appScope)) {
            return
        }

        val sender = info.senderName.ifBlank { info.title }.trim()
        val displayTarget = if (info.isGroupConversation && info.conversationTitle.isNotBlank()) {
            info.conversationTitle.trim()
        } else {
            sender.ifBlank { info.appLabel }
        }

        if (state.pinnedContactName.isNotBlank()) {
            val pin = state.pinnedContactName.trim()
            val matchesTarget = displayTarget.contains(pin, ignoreCase = true) ||
                pin.contains(displayTarget, ignoreCase = true) ||
                info.title.contains(pin, ignoreCase = true) ||
                info.conversationTitle.contains(pin, ignoreCase = true)
            if (!matchesTarget) return
        }

        val msgId = AutoChatPolicy.buildMessageId(info)
        val contentKey = AutoChatPolicy.buildContentDedupKey(info)
        if (isAlreadyAnsweredOrOwnEcho(msgId, contentKey, rawText)) return

        val friendlyApp = AutoChatParser.friendlyAppLabel(info.appPackage, info.appLabel)
        val tier = AutoChatPolicy.classifyApp(info.appPackage, info.appLabel, info.canDirectReply)

        when (tier) {
            AutoChatAppReplyTier.BLOCKED_SECURE -> {
                markAnswered(msgId, contentKey)
                appendDebugLog(
                    AutoChatPolicy.formatDebugEntry(nowTime(), sender, rawText, "Blocked (banking/secure app)")
                )
                return
            }
            AutoChatAppReplyTier.READ_ONLY_OTHER -> {
                markAnswered(msgId, contentKey)
                appendDebugLog(
                    AutoChatPolicy.formatDebugEntry(nowTime(), sender, rawText, "Read only ($friendlyApp)")
                )
                return
            }
            AutoChatAppReplyTier.FULL_AUTO_REPLY,
            AutoChatAppReplyTier.TRY_SOCIAL_REPLY -> Unit
        }

        if (AutoChatPolicy.isSensitiveOtpOrBankAlert(rawText)) {
            markAnswered(msgId, contentKey)
            appendDebugLog(
                AutoChatPolicy.formatDebugEntry(nowTime(), sender, rawText, "Skipped (sensitive OTP/bank alert)")
            )
            return
        }

        val isGroup = info.isGroupConversation || (state.pinnedContactName.isNotBlank() && state.isGroupChat)
        val convoKey = "${info.appPackage.lowercase(Locale.US)}|${displayTarget.lowercase(Locale.US)}"
        appendConversationHistory(convoKey, "$sender: $rawText")

        // Update banner to show real contact/group and app name
        _stateFlow.update { cur ->
            if (!cur.isActive) cur
            else cur.copy(
                contactName = displayTarget,
                appLabel = friendlyApp,
                appPackage = info.appPackage,
                isGroupChat = isGroup,
                lastPartnerMessage = rawText
            )
        }

        // Group vs 1-on-1 rule
        val replyToAll = _stateFlow.value.replyToAllInGroup
        val shouldReply = AutoChatPolicy.shouldReplyToGroupMessage(
            isGroupConversation = isGroup,
            replyToAllInGroup = replyToAll,
            messageText = rawText,
            isReplyToSelf = info.isReplyToSelf,
            operatorName = operatorNameProvider(),
            selfDisplayName = info.selfDisplayName,
            wakeWord = wakeWordProvider()
        )
        if (!shouldReply) {
            markAnswered(msgId, contentKey)
            _stateFlow.update { cur ->
                if (!cur.isActive) cur else cur.copy(statusSubtitle = "Waiting for mention in group...")
            }
            appendDebugLog(
                AutoChatPolicy.formatDebugEntry(nowTime(), sender, rawText, "Waiting for mention in group (skipped)")
            )
            return
        }

        // Reserve immediately so duplicate notification reposts during generation/cooldown cannot double-reply
        markAnswered(msgId, contentKey)
        val arrivedAtMs = SystemClock.elapsedRealtime()

        // Owner Mode detection (100% honest mode, zero pretending)
        val triggeredOwnerMode = AutoChatPolicy.isOwnerModeTrigger(rawText, operatorNameProvider())
        val isOwnerMode = _stateFlow.value.isOwnerModeActive || triggeredOwnerMode
        if (triggeredOwnerMode && !_stateFlow.value.isOwnerModeActive) {
            _stateFlow.update { cur ->
                if (!cur.isActive) cur else cur.copy(
                    isOwnerModeActive = true,
                    statusSubtitle = "Owner Mode enabled"
                )
            }
            appendDebugLog(
                AutoChatPolicy.formatDebugEntry(nowTime(), sender, rawText, "Owner Mode ON (honest mode)")
            )
        }

        // Check for real Owner Image Test OR normal Image Generation Request
        val isOwnerImageTest = isOwnerMode && AutoChatPolicy.isOwnerImageTestRequest(rawText)
        val requestedImagePrompt = if (isOwnerImageTest) {
            "A glowing golden Mars planet over a sleek black futuristic horizon, minimal studio render"
        } else {
            AutoChatPolicy.detectImageRequestPrompt(rawText)
        }

        if (requestedImagePrompt != null) {
            handleImageRequestAndSend(
                info = info,
                friendlyApp = friendlyApp,
                displayTarget = displayTarget,
                sender = sender,
                rawText = rawText,
                convoKey = convoKey,
                prompt = requestedImagePrompt,
                isOwnerTest = isOwnerImageTest,
                isRestrictedSocial = tier == AutoChatAppReplyTier.TRY_SOCIAL_REPLY,
                isGroup = isGroup
            )
            return
        }

        // If sender just announced Owner Mode with no image request, confirm honestly
        val shortReply: String = if (triggeredOwnerMode && rawText.length < 48) {
            "Owner mode active, ${operatorNameProvider().ifBlank { "Tony" }}. I'll be 100% honest about what I can and cannot send."
        } else {
            _stateFlow.update { cur ->
                if (!cur.isActive) cur else cur.copy(statusSubtitle = "Replying in 3s...")
            }

            // Generate ONE short reply (max 2 sentences) immediately in parallel with the 3-second cooldown
            val generated = generateShortReply(
                appLabel = friendlyApp,
                chatName = displayTarget,
                senderName = sender,
                isGroup = isGroup,
                latestMessage = rawText,
                recentLines = snapshotConversationHistory(convoKey),
                isOwnerMode = isOwnerMode
            )
            val replyText = generated.getOrElse { err ->
                val reason = (err.localizedMessage ?: err.message ?: "AI error").take(64)
                Log.w(AUTO_CHAT_TAG, "Reply generation failed: $reason")
                _stateFlow.update { cur ->
                    if (!cur.isActive) cur else cur.copy(lastError = reason, statusSubtitle = "Reply failed")
                }
                appendDebugLog(
                    AutoChatPolicy.formatDebugEntry(nowTime(), sender, rawText, "AI failed -> Sent: No ($reason)")
                )
                return
            }
            AutoChatPolicy.sanitizeReplyNoLyingAboutImages(
                AutoChatPolicy.enforceMaxTwoSentences(replyText)
            )
        }
        if (shortReply.isBlank()) {
            appendDebugLog(
                AutoChatPolicy.formatDebugEntry(nowTime(), sender, rawText, "Empty reply -> Sent: No")
            )
            return
        }

        // Enforce 3-second cooldown after new message (and since last outgoing reply)
        val elapsedSinceArrival = SystemClock.elapsedRealtime() - arrivedAtMs
        val waitAfterArrival = (AutoChatPolicy.REPLY_COOLDOWN_MS - elapsedSinceArrival).coerceAtLeast(0L)
        val elapsedSinceLastSend = SystemClock.elapsedRealtime() - (lastReplySentAtByConvo[convoKey] ?: 0L)
        val waitAfterLastSend = (AutoChatPolicy.REPLY_COOLDOWN_MS - elapsedSinceLastSend).coerceAtLeast(0L)
        val totalWaitMs = maxOf(waitAfterArrival, waitAfterLastSend)
        if (totalWaitMs > 0L) {
            delay(totalWaitMs)
        }
        if (!_stateFlow.value.isActive) return

        // Send via Accessibility Service (1. Tap box -> 2. Type -> 3. Tap Send)
        val isRestrictedSocial = tier == AutoChatAppReplyTier.TRY_SOCIAL_REPLY
        rememberSentReply(shortReply)
        val sendResult = sendMutex.withLock {
            if (!_stateFlow.value.isActive) {
                ChatSendResult(false, "Stopped before send")
            } else {
                sendReplyToChat(
                    info = info,
                    displayTarget = displayTarget,
                    replyText = shortReply,
                    isRestrictedSocial = isRestrictedSocial
                )
            }
        }

        if (sendResult.sent) {
            lastReplySentAtByConvo[convoKey] = SystemClock.elapsedRealtime()
            appendConversationHistory(convoKey, "You: $shortReply")
            _stateFlow.update { cur ->
                if (!cur.isActive) cur
                else cur.copy(
                    contactName = displayTarget,
                    appLabel = friendlyApp,
                    appPackage = info.appPackage,
                    messagesSent = cur.messagesSent + 1,
                    lastMarsReply = shortReply,
                    lastError = null,
                    statusSubtitle = if (isGroup && !cur.replyToAllInGroup) {
                        "Waiting for mention in group..."
                    } else {
                        "Replied to $sender"
                    }
                )
            }
            appendDebugLog(
                AutoChatPolicy.formatDebugEntry(nowTime(), sender, rawText, "Generated reply -> Sent: Yes")
            )
        } else {
            forgetSentReply(shortReply)
            val err = sendResult.error ?: if (isRestrictedSocial) "App blocked auto-reply" else "Send failed"
            _stateFlow.update { cur ->
                if (!cur.isActive) cur
                else cur.copy(
                    lastError = err,
                    statusSubtitle = "Failed: $err"
                )
            }
            appendDebugLog(
                AutoChatPolicy.formatDebugEntry(nowTime(), sender, rawText, "Generated reply -> Sent: No ($err)")
            )
        }
    }

    private suspend fun sendReplyToChat(
        info: ActiveNotificationInfo,
        displayTarget: String,
        replyText: String,
        isRestrictedSocial: Boolean
    ): ChatSendResult {
        val acc = JarvisSystemBridge.getAccessibilityService()
            ?: return ChatSendResult(false, "Accessibility is OFF")

        // Ensure the exact matching chat window is open before typing (so we never reply in the wrong thread)
        val header = runCatching { acc.getActiveChatHeaderInfo(info.appPackage) }.getOrNull()
        val sameAppOpen = header != null && isSameAppFamily(header.packageName, info.appPackage)
        val sameThreadOpen = sameAppOpen && header.chatTitle.isNotBlank() && (
            header.chatTitle.contains(displayTarget, ignoreCase = true) ||
                displayTarget.contains(header.chatTitle, ignoreCase = true)
            )
        if (!sameThreadOpen) {
            val opened = JarvisSystemBridge.openNotificationContent(info.key, appContext)
            if (opened) {
                delay(620L)
            }
        }

        // Primary: Accessibility Service 3-step send (Tap box -> Type -> Tap Send)
        var result = runCatching {
            acc.sendChatMessageViaAccessibility(
                targetPackage = info.appPackage,
                replyText = replyText,
                isRestrictedSocialApp = isRestrictedSocial
            )
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            val msg = (e.localizedMessage ?: e.message ?: "Accessibility send error").take(60)
            Log.w(AUTO_CHAT_TAG, "sendChatMessageViaAccessibility failed: $msg", e)
            ChatSendResult(false, msg, "send")
        }

        // Fallback for WhatsApp / Telegram / SMS if chat couldn't open (e.g. screen locked)
        if (!result.sent && !isRestrictedSocial && info.canDirectReply) {
            val directSent = runCatching {
                JarvisSystemBridge.sendDirectReply(appContext, info.key, replyText)
            }.getOrDefault(false)
            if (directSent) {
                result = ChatSendResult(true)
            }
        }
        return result
    }

    private suspend fun handleImageRequestAndSend(
        info: ActiveNotificationInfo,
        friendlyApp: String,
        displayTarget: String,
        sender: String,
        rawText: String,
        convoKey: String,
        prompt: String,
        isOwnerTest: Boolean,
        isRestrictedSocial: Boolean,
        isGroup: Boolean
    ) {
        _stateFlow.update { cur ->
            if (!cur.isActive) cur else cur.copy(
                statusSubtitle = "Generating image...",
                lastImageStatus = "Generating..."
            )
        }
        _imageGenState.value = ImageGenUiState.Generating(prompt, 15, "Starting image generation...")

        val customImageUrl = runCatching {
            aiManager.apiKeyRepository.getCustomImageApiUrl()
        }.getOrDefault("")

        val genResult = MarsImageGenerator.generateAndSave(
            context = appContext,
            prompt = prompt,
            customApiUrl = customImageUrl
        ) { pct, statusText ->
            _imageGenState.value = ImageGenUiState.Generating(prompt, pct, statusText)
            _stateFlow.update { cur ->
                if (!cur.isActive) cur else cur.copy(statusSubtitle = statusText, lastImageStatus = statusText)
            }
        }

        if (!genResult.success || !genResult.fileExists) {
            val reason = genResult.error ?: "Image generation failed"
            _imageGenState.value = ImageGenUiState.Error(prompt, reason)
            val honestReply = if (isOwnerTest) {
                "Test Failed: $reason"
            } else {
                "I couldn't send an image because $reason. Here is a detailed prompt you can use: $prompt"
            }
            appendDebugLog(
                AutoChatPolicy.formatDebugEntry(nowTime(), sender, rawText, "Image gen failed -> $reason")
            )
            sendMutex.withLock {
                if (_stateFlow.value.isActive) {
                    sendReplyToChat(info, displayTarget, AutoChatPolicy.enforceMaxTwoSentences(honestReply), isRestrictedSocial)
                }
            }
            _stateFlow.update { cur ->
                if (!cur.isActive) cur else cur.copy(
                    statusSubtitle = "Image failed: $reason",
                    lastImageStatus = "Failed: $reason",
                    lastError = reason
                )
            }
            return
        }

        // Image genuinely exists in Pictures/Mars/
        val bmp = genResult.bitmap
        if (bmp != null) {
            _imageGenState.value = ImageGenUiState.Success(
                prompt = prompt,
                bitmap = bmp,
                filePath = genResult.filePath,
                uri = genResult.uri,
                fileName = genResult.fileName,
                isPlaceholder = genResult.usedPlaceholder,
                statusNote = genResult.statusNote
            )
        }

        // Attempt real Accessibility Attach -> Gallery -> Select -> Send -> Verify flow
        val caption = if (isOwnerTest) "Test image generated by Mars" else ""
        val imageSendResult = sendMutex.withLock {
            if (!_stateFlow.value.isActive) {
                ChatSendResult(false, "Stopped before image send")
            } else {
                val acc = JarvisSystemBridge.getAccessibilityService()
                if (acc == null) {
                    ChatSendResult(false, "Accessibility is OFF")
                } else {
                    val header = runCatching { acc.getActiveChatHeaderInfo(info.appPackage) }.getOrNull()
                    val sameAppOpen = header != null && isSameAppFamily(header.packageName, info.appPackage)
                    val sameThreadOpen = sameAppOpen && header.chatTitle.isNotBlank() && (
                        header.chatTitle.contains(displayTarget, ignoreCase = true) ||
                            displayTarget.contains(header.chatTitle, ignoreCase = true)
                        )
                    if (!sameThreadOpen) {
                        val opened = JarvisSystemBridge.openNotificationContent(info.key, appContext)
                        if (opened) delay(650L)
                    }
                    runCatching {
                        acc.sendImageViaAccessibility(
                            targetPackage = info.appPackage,
                            imageCaption = caption,
                            isRestrictedSocialApp = isRestrictedSocial
                        )
                    }.getOrElse { e ->
                        if (e is CancellationException) throw e
                        ChatSendResult(false, (e.localizedMessage ?: e.message ?: "Image send error").take(64), "send")
                    }
                }
            }
        }

        if (imageSendResult.sent) {
            lastReplySentAtByConvo[convoKey] = SystemClock.elapsedRealtime()
            val confirmText = when {
                genResult.usedPlaceholder && isOwnerTest ->
                    "$PLACEHOLDER_FALLBACK_NOTE. Saved to ${genResult.filePath} and sent in $friendlyApp."
                genResult.usedPlaceholder ->
                    "$PLACEHOLDER_FALLBACK_NOTE — image sent ✅"
                isOwnerTest ->
                    "Test Passed ✅ Image saved to ${genResult.filePath} and sent in $friendlyApp."
                else ->
                    "Image sent ✅"
            }
            rememberSentReply(confirmText)
            appendConversationHistory(convoKey, "You: [image] ${genResult.fileName}")
            _stateFlow.update { cur ->
                if (!cur.isActive) cur else cur.copy(
                    contactName = displayTarget,
                    appLabel = friendlyApp,
                    appPackage = info.appPackage,
                    messagesSent = cur.messagesSent + 1,
                    lastMarsReply = confirmText,
                    lastImageStatus = if (genResult.usedPlaceholder) {
                        "$PLACEHOLDER_FALLBACK_NOTE (${genResult.fileName})"
                    } else {
                        "Image sent ✅ (${genResult.fileName})"
                    },
                    lastError = null,
                    statusSubtitle = if (isGroup && !cur.replyToAllInGroup) "Waiting for mention in group..." else "Image sent to $sender"
                )
            }
            appendDebugLog(
                AutoChatPolicy.formatDebugEntry(
                    nowTime(),
                    sender,
                    rawText,
                    if (genResult.usedPlaceholder) "Placeholder saved & verified -> Sent: Yes" else "Image saved & verified -> Sent: Yes"
                )
            )
            // Send an honest confirmation reply when Owner Mode test ran OR Pollinations fell back to Picsum
            if (isOwnerTest || genResult.usedPlaceholder) {
                sendMutex.withLock {
                    if (_stateFlow.value.isActive) {
                        sendReplyToChat(info, displayTarget, confirmText, isRestrictedSocial)
                    }
                }
            }
        } else {
            val reason = imageSendResult.error ?: "$friendlyApp blocked auto-send"
            val honestFallback = if (isOwnerTest) {
                "Test Failed: $reason. Image was saved to ${genResult.filePath}."
            } else {
                "I generated the image but $friendlyApp blocked auto-send ($reason). Saved in ${genResult.filePath}. Prompt: $prompt"
            }
            rememberSentReply(honestFallback)
            sendMutex.withLock {
                if (_stateFlow.value.isActive) {
                    sendReplyToChat(info, displayTarget, AutoChatPolicy.enforceMaxTwoSentences(honestFallback), isRestrictedSocial)
                }
            }
            _stateFlow.update { cur ->
                if (!cur.isActive) cur else cur.copy(
                    lastError = reason,
                    lastImageStatus = "Saved only (${genResult.fileName}) — $reason",
                    statusSubtitle = "Image blocked: $reason"
                )
            }
            appendDebugLog(
                AutoChatPolicy.formatDebugEntry(nowTime(), sender, rawText, "Image saved -> Sent: No ($reason)")
            )
        }
    }

    private suspend fun generateShortReply(
        appLabel: String,
        chatName: String,
        senderName: String,
        isGroup: Boolean,
        latestMessage: String,
        recentLines: List<String>,
        isOwnerMode: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        val honestyRule = if (isOwnerMode) {
            "You are speaking directly to your owner. Be 100% honest about capabilities and never pretend an action succeeded. "
        } else {
            ""
        }
        val systemPrompt = "You reply on behalf of the user in a chat app. " +
            honestyRule +
            "Write ONE natural, casual reply of at most 2 short sentences. " +
            "Match the sender's language (use clear natural English by default). " +
            "NEVER claim you sent, generated, or attached an image/file, and NEVER say 'I'll send it over soon', 'Just sent it', or 'Almost done'. " +
            "Output ONLY the reply text with no quotes, no speaker label, and no JSON."

        val userPrompt = buildString {
            append("App: ").append(appLabel)
            append(if (isGroup) " (group: $chatName)" else " (direct chat: $chatName)").append('\n')
            if (recentLines.size > 1) {
                append("Recent:\n")
                recentLines.dropLast(1).forEach { append("- ").append(it).append('\n') }
            }
            append("New message from ").append(senderName).append(": \"").append(latestMessage).append("\"\n")
            append("Reply:")
        }

        runCatching {
            withTimeout(AutoChatPolicy.AI_REPLY_TIMEOUT_MS) {
                aiManager.generateWithProviderRouting(
                    systemPrompt = systemPrompt,
                    userMessage = userPrompt,
                    maxTokens = 110
                )
            }
        }.onFailure { err ->
            if (err is CancellationException && err !is kotlinx.coroutines.TimeoutCancellationException) {
                throw err
            }
        }
    }

    private fun isAlreadyAnsweredOrOwnEcho(msgId: String, contentKey: String, rawText: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        val normText = rawText.trim().lowercase(Locale.US)
        synchronized(dedupLock) {
            if (answeredMessageIds.contains(msgId)) return true
            val prevAt = answeredContentKeys[contentKey]
            if (prevAt != null && now - prevAt < AutoChatPolicy.CONTENT_DEDUP_WINDOW_MS) return true
            val sentAt = sentRepliesHistory[normText]
            if (sentAt != null && now - sentAt < 120_000L) return true
            return false
        }
    }

    private fun markAnswered(msgId: String, contentKey: String) {
        val now = SystemClock.elapsedRealtime()
        synchronized(dedupLock) {
            answeredMessageIds.add(msgId)
            while (answeredMessageIds.size > AutoChatPolicy.MAX_ANSWERED_IDS) {
                val it = answeredMessageIds.iterator()
                if (it.hasNext()) {
                    it.next()
                    it.remove()
                } else break
            }
            answeredContentKeys[contentKey] = now
            while (answeredContentKeys.size > AutoChatPolicy.MAX_ANSWERED_IDS) {
                val it = answeredContentKeys.iterator()
                if (it.hasNext()) {
                    it.next()
                    it.remove()
                } else break
            }
        }
    }

    private fun rememberSentReply(reply: String) {
        val norm = reply.trim().lowercase(Locale.US)
        if (norm.isEmpty()) return
        synchronized(dedupLock) {
            sentRepliesHistory[norm] = SystemClock.elapsedRealtime()
            while (sentRepliesHistory.size > 24) {
                val it = sentRepliesHistory.iterator()
                if (it.hasNext()) {
                    it.next()
                    it.remove()
                } else break
            }
        }
    }

    private fun forgetSentReply(reply: String) {
        val norm = reply.trim().lowercase(Locale.US)
        synchronized(dedupLock) {
            sentRepliesHistory.remove(norm)
        }
    }

    private fun appendConversationHistory(convoKey: String, line: String) {
        val deque = recentHistoryByConvo.getOrPut(convoKey) { ArrayDeque(6) }
        synchronized(deque) {
            deque.addLast(line.take(180))
            while (deque.size > 4) deque.removeFirst()
        }
        if (recentHistoryByConvo.size > 25) {
            recentHistoryByConvo.keys.firstOrNull { it != convoKey }?.let { recentHistoryByConvo.remove(it) }
        }
    }

    private fun snapshotConversationHistory(convoKey: String): List<String> {
        val deque = recentHistoryByConvo[convoKey] ?: return emptyList()
        return synchronized(deque) { deque.toList() }
    }

    private fun appendDebugLog(entry: String) {
        _stateFlow.update { cur ->
            val updated = (cur.debugLog + entry).takeLast(AutoChatPolicy.MAX_DEBUG_LOG_ENTRIES)
            cur.copy(debugLog = updated)
        }
    }

    private fun notifyStatus(caption: String, spoken: String?) {
        bgScope.launch(Dispatchers.Main.immediate) {
            onStatusUpdate(caption, spoken, false)
        }
    }

    private fun isSameAppFamily(pkgA: String, pkgB: String): Boolean {
        val a = pkgA.trim().lowercase(Locale.US)
        val b = pkgB.trim().lowercase(Locale.US)
        if (a == b) return true
        if (a.contains("whatsapp") && b.contains("whatsapp")) return true
        if (a.contains("telegram") && b.contains("telegram")) return true
        if (a.contains("instagram") && b.contains("instagram")) return true
        return false
    }

    private fun resolveAppPackageHint(appHint: String): String {
        val l = appHint.lowercase(Locale.US)
        return when {
            l.contains("whatsapp") -> "com.whatsapp"
            l.contains("telegram") -> "org.telegram.messenger"
            l.contains("instagram") -> "com.instagram.android"
            l.contains("tiktok") -> "com.zhiliaoapp.musically"
            l.contains("messenger") -> "com.facebook.orca"
            l.contains("snapchat") -> "com.snapchat.android"
            l.contains("sms") || l.contains("messages") -> "com.google.android.apps.messaging"
            else -> ""
        }
    }

    private fun nowTime(): String {
        return SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
    }
}
