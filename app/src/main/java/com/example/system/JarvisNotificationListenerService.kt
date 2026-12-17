package com.example.system

import android.app.Notification
import android.app.Person
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class ParsedNotificationMessage(
    val senderName: String,
    val conversationTitle: String,
    val text: String,
    val isGroupConversation: Boolean,
    val isFromSelf: Boolean,
    val isReplyToSelf: Boolean,
    val isSystemNoise: Boolean,
    val messageTimestamp: Long
)

/**
 * Pure JVM-testable parser that extracts sender, conversation/group title, message text,
 * self-authored status, reply/mention indicators, and noise filtering from notification fields
 * across WhatsApp, Telegram, Instagram, TikTok, SMS, and other messaging apps.
 */
object NotificationMessageParser {
    private val trailingCountRegex = Regex("\\s*\\(\\d+\\s+(?:new\\s+)?messages?\\)\\s*$", RegexOption.IGNORE_CASE)
    private val summaryTextRegex = Regex(
        "^\\d+\\s+(?:new\\s+)?messages?(?:\\s+from\\s+\\d+\\s+chats?)?$",
        RegexOption.IGNORE_CASE
    )
    private val noiseExactOrPrefix = listOf(
        "checking for new messages",
        "sending message",
        "sending media",
        "sending video",
        "sending photo",
        "sending voice message",
        "backing up messages",
        "backup in progress",
        "finished backup",
        "whatsapp web is currently active",
        "linked device",
        "connecting...",
        "waiting for this message",
        "this message was deleted",
        "you deleted this message",
        "typing...",
        "is typing",
        "recording audio",
        "ongoing voice call",
        "ongoing video call",
        "incoming voice call",
        "incoming video call",
        "missed voice call",
        "missed video call",
        "end-to-end encrypted",
        "tap for more info",
        "tap to view",
        "deleting messages",
        "new message from",
        "reacted "
    )
    private val replyToSelfHints = listOf(
        "replied to you",
        "replied to your message",
        "replied to your story",
        "replied to your",
        "mentioned you",
        "tagged you",
        "quoted you",
        "quoted your message"
    )

    fun parse(
        rawTitle: String,
        rawText: String,
        rawSubText: String = "",
        rawConversationTitle: String = "",
        isGroupFlag: Boolean = false,
        selfDisplayName: String = "",
        latestStyleSender: String? = null,
        latestStyleText: String? = null,
        latestStyleTimestamp: Long? = null,
        latestStyleIsSelf: Boolean = false,
        postTime: Long = 0L,
        appLabel: String = ""
    ): ParsedNotificationMessage {
        val cleanSelf = selfDisplayName.trim()
        val cleanSub = rawSubText.trim()
        val cleanConvExtra = stripCountSuffix(rawConversationTitle.trim())
        val rawTitleClean = rawTitle.trim()
        val chosenTextRaw = latestStyleText?.trim().takeUnless { it.isNullOrBlank() } ?: rawText.trim()
        val chosenTimestamp = latestStyleTimestamp?.takeIf { it > 0L } ?: postTime

        var isGroup = isGroupFlag || cleanConvExtra.isNotBlank()
        var conversationTitle = cleanConvExtra
        var sender = latestStyleSender?.trim().orEmpty()
        var messageText = chosenTextRaw
        var fromSelf = latestStyleIsSelf

        // Handle "Editors hub (3 messages): Paul" or "Editors hub: Paul"
        if (rawTitleClean.contains(": ")) {
            val idx = rawTitleClean.indexOf(": ")
            val left = stripCountSuffix(rawTitleClean.substring(0, idx).trim())
            val right = rawTitleClean.substring(idx + 2).trim()
            if (left.isNotBlank() && right.isNotBlank()) {
                isGroup = true
                if (conversationTitle.isBlank()) conversationTitle = left
                if (sender.isBlank()) sender = right
            }
        } else if (rawTitleClean.endsWith(")") && rawTitleClean.contains(" (")) {
            val stripped = stripCountSuffix(rawTitleClean)
            if (stripped != rawTitleClean) {
                if (conversationTitle.isBlank()) conversationTitle = stripped
            } else {
                // Telegram sometimes formats group title as "Paul (Editors hub)"
                val openIdx = rawTitleClean.lastIndexOf(" (")
                val left = rawTitleClean.substring(0, openIdx).trim()
                val inside = rawTitleClean.substring(openIdx + 2, rawTitleClean.length - 1).trim()
                if (left.isNotBlank() && inside.isNotBlank() && !inside.all { it.isDigit() }) {
                    if (isGroupFlag || sender.isBlank()) {
                        isGroup = true
                        if (sender.isBlank()) sender = left
                        if (conversationTitle.isBlank()) conversationTitle = stripCountSuffix(inside)
                    }
                }
            }
        }

        val fallbackTitle = stripCountSuffix(rawTitleClean).ifBlank { appLabel.trim() }
        // Check if message body starts with "Sender: message" (common in group/IG notifications)
        if (messageText.contains(": ")) {
            val idx = messageText.indexOf(": ")
            val prefix = messageText.substring(0, idx).trim()
            val body = messageText.substring(idx + 2).trim()
            val looksLikeSenderPrefix = isGroup ||
                isSelfLabel(prefix, cleanSelf) ||
                prefix.equals(fallbackTitle, ignoreCase = true) ||
                (appLabel.isNotBlank() && fallbackTitle.equals(appLabel.trim(), ignoreCase = true))
            if (looksLikeSenderPrefix && prefix.length in 1..40 && body.isNotBlank() && !prefix.contains("http", ignoreCase = true)) {
                if (isSelfLabel(prefix, cleanSelf)) {
                    fromSelf = true
                    messageText = body
                } else if (sender.isBlank() || sender.equals(conversationTitle, ignoreCase = true)) {
                    sender = prefix
                    messageText = body
                } else if (prefix.equals(sender, ignoreCase = true)) {
                    messageText = body
                }
            }
        }
        if (conversationTitle.isBlank()) {
            conversationTitle = if (isGroup) fallbackTitle else sender.ifBlank { fallbackTitle }
        }
        if (sender.isBlank()) {
            sender = if (isGroup) "" else fallbackTitle
        }

        if (!fromSelf) {
            if (isSelfLabel(sender, cleanSelf) ||
                chosenTextRaw.startsWith("You: ", ignoreCase = true) ||
                chosenTextRaw.startsWith("Me: ", ignoreCase = true)
            ) {
                fromSelf = true
            }
        }

        val combinedForReplyCheck = "$rawTitleClean $cleanSub $chosenTextRaw".lowercase(Locale.US)
        val isReplyToSelf = replyToSelfHints.any { combinedForReplyCheck.contains(it) }

        val normalizedText = messageText.trim().lowercase(Locale.US)
        val isNoise = normalizedText.isBlank() ||
            summaryTextRegex.matches(normalizedText) ||
            noiseExactOrPrefix.any { hint -> normalizedText == hint || normalizedText.startsWith(hint) }

        return ParsedNotificationMessage(
            senderName = sender.ifBlank { conversationTitle.ifBlank { appLabel.ifBlank { "Contact" } } },
            conversationTitle = conversationTitle.ifBlank { sender.ifBlank { appLabel } },
            text = messageText.trim(),
            isGroupConversation = isGroup,
            isFromSelf = fromSelf,
            isReplyToSelf = isReplyToSelf,
            isSystemNoise = isNoise,
            messageTimestamp = chosenTimestamp
        )
    }

    fun stripCountSuffix(value: String): String {
        return trailingCountRegex.replace(value, "").trim()
    }

    fun isSelfLabel(candidate: String, selfDisplayName: String): Boolean {
        val clean = candidate.trim().lowercase(Locale.US)
        if (clean.isEmpty()) return false
        if (clean == "you" || clean == "me") return true
        val selfClean = selfDisplayName.trim().lowercase(Locale.US)
        return selfClean.isNotEmpty() && selfClean != "you" && selfClean != "me" && clean == selfClean
    }
}

class JarvisNotificationListenerService : NotificationListenerService() {

    private val seenLock = Any()
    private val seenEventSignatures = LinkedHashSet<String>(MAX_SEEN_SIGNATURES + 16)
    private val appLabelCache = ConcurrentHashMap<String, String>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var refreshScheduled = false

    private val debouncedRefreshRunnable = Runnable {
        refreshScheduled = false
        refreshActiveNotifications()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        JarvisSystemBridge.attachNotificationService(this)
        scheduleActiveNotificationsRefresh(immediate = true)
    }

    override fun onListenerDisconnected() {
        mainHandler.removeCallbacks(debouncedRefreshRunnable)
        refreshScheduled = false
        JarvisSystemBridge.attachNotificationService(null)
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null && sbn.packageName != packageName && !sbn.isOngoing) {
            val info = buildNotificationInfo(sbn)
            if (info != null && info.isMessageLike && !info.isFromSelf) {
                val signature = buildString {
                    append(info.appPackage).append('|')
                    append(info.key).append('|')
                    append(info.messageTimestamp).append('|')
                    append(info.conversationTitle.lowercase(Locale.US)).append('|')
                    append(info.senderName.lowercase(Locale.US)).append('|')
                    append(info.text.lowercase(Locale.US))
                }
                val isNew = synchronized(seenLock) {
                    if (!seenEventSignatures.add(signature)) {
                        false
                    } else {
                        while (seenEventSignatures.size > MAX_SEEN_SIGNATURES) {
                            val oldest = seenEventSignatures.iterator()
                            if (oldest.hasNext()) {
                                oldest.next()
                                oldest.remove()
                            } else {
                                break
                            }
                        }
                        true
                    }
                }
                if (isNew) {
                    JarvisSystemBridge.emitIncomingMessage(info)
                }
            }
        }
        // Skip full active-notification list rebuild spam while Auto Chat is running
        if (!JarvisSystemBridge.autoChatActive.value) {
            scheduleActiveNotificationsRefresh(immediate = false)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (!JarvisSystemBridge.autoChatActive.value) {
            scheduleActiveNotificationsRefresh(immediate = false)
        }
    }

    private fun scheduleActiveNotificationsRefresh(immediate: Boolean) {
        if (immediate) {
            mainHandler.removeCallbacks(debouncedRefreshRunnable)
            refreshScheduled = false
            refreshActiveNotifications()
            return
        }
        if (refreshScheduled) return
        refreshScheduled = true
        mainHandler.postDelayed(debouncedRefreshRunnable, REFRESH_DEBOUNCE_MS)
    }

    fun refreshActiveNotifications(): List<ActiveNotificationInfo> {
        val list = runCatching {
            activeNotifications
                ?.filter { it.packageName != packageName && !it.isOngoing }
                ?.mapNotNull { sbn -> buildNotificationInfo(sbn) }
                ?.sortedByDescending { it.postTime }
                .orEmpty()
        }.getOrElse { emptyList() }
        JarvisSystemBridge.updateNotifications(list)
        return list
    }

    fun dismissAllNonOngoing(): Int {
        val current = runCatching {
            activeNotifications?.filter { !it.isOngoing && it.packageName != packageName }.orEmpty()
        }.getOrElse { emptyList() }
        var count = 0
        current.forEach { sbn ->
            runCatching {
                cancelNotification(sbn.key)
                count++
            }
        }
        scheduleActiveNotificationsRefresh(immediate = true)
        return count
    }

    @Suppress("DEPRECATION")
    private fun buildNotificationInfo(sbn: StatusBarNotification): ActiveNotificationInfo? {
        val notification = sbn.notification ?: return null
        val extras = notification.extras ?: return null
        val isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0

        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val rawText = (extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString()?.trim().orEmpty()
        val rawSubText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val rawConversationTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
        val isGroupFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
        } else {
            rawConversationTitle.isNotBlank()
        }
        val selfDisplayName = extractSelfDisplayName(extras)

        val latestStyle = extractLatestMessagingStyleEntry(extras)
        val hasMessagingStyle = latestStyle != null

        if (rawTitle.isBlank() && rawText.isBlank() && latestStyle == null) return null

        val replyAction = notification.actions?.firstOrNull { action ->
            val inputs = action.remoteInputs
            inputs != null && inputs.isNotEmpty()
        }
        val remoteInputs = replyAction?.remoteInputs

        JarvisSystemBridge.registerNotificationHandle(
            key = sbn.key,
            handle = NotificationReplyHandle(
                contentIntent = notification.contentIntent,
                replyAction = replyAction,
                remoteInputs = remoteInputs
            )
        )

        val appLabel = resolveAppLabel(sbn.packageName)
        val parsed = NotificationMessageParser.parse(
            rawTitle = rawTitle,
            rawText = rawText,
            rawSubText = rawSubText,
            rawConversationTitle = rawConversationTitle,
            isGroupFlag = isGroupFlag,
            selfDisplayName = selfDisplayName,
            latestStyleSender = latestStyle?.sender,
            latestStyleText = latestStyle?.text,
            latestStyleTimestamp = latestStyle?.timestamp,
            latestStyleIsSelf = latestStyle?.isSelf == true,
            postTime = sbn.postTime,
            appLabel = appLabel
        )

        val pkgLower = sbn.packageName.lowercase(Locale.US)
        val isMessagingCategory = notification.category == Notification.CATEGORY_MESSAGE ||
            notification.category == Notification.CATEGORY_SOCIAL ||
            notification.category == Notification.CATEGORY_EMAIL
        val isMessagingPackage = MESSAGING_PACKAGE_HINTS.any { it in pkgLower }
        val isMessageLike = !isGroupSummary &&
            !parsed.isSystemNoise &&
            (isMessagingCategory || isMessagingPackage || replyAction != null || hasMessagingStyle || rawConversationTitle.isNotBlank())

        return ActiveNotificationInfo(
            key = sbn.key,
            appPackage = sbn.packageName,
            appLabel = appLabel,
            title = rawTitle.ifBlank { parsed.conversationTitle.ifBlank { appLabel } },
            text = parsed.text.ifBlank { rawText },
            postTime = sbn.postTime,
            isMessageLike = isMessageLike,
            canDirectReply = replyAction != null && !remoteInputs.isNullOrEmpty(),
            notificationId = sbn.id,
            senderName = parsed.senderName,
            conversationTitle = parsed.conversationTitle,
            selfDisplayName = selfDisplayName,
            isGroupConversation = parsed.isGroupConversation,
            isFromSelf = parsed.isFromSelf,
            isReplyToSelf = parsed.isReplyToSelf,
            messageTimestamp = parsed.messageTimestamp
        )
    }

    @Suppress("DEPRECATION")
    private fun extractSelfDisplayName(extras: Bundle): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val person = extras.getParcelable<Person>(Notification.EXTRA_MESSAGING_PERSON)
            val name = person?.name?.toString()?.trim().orEmpty()
            if (name.isNotBlank()) return name
        }
        return extras.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME)?.toString()?.trim().orEmpty()
    }

    private data class MessagingStyleEntry(
        val sender: String,
        val text: String,
        val timestamp: Long,
        val isSelf: Boolean
    )

    @Suppress("DEPRECATION")
    private fun extractLatestMessagingStyleEntry(extras: Bundle): MessagingStyleEntry? {
        val rawMessages = extras.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return null
        if (rawMessages.isEmpty()) return null

        val selfPersonKeyOrName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val p = extras.getParcelable<Person>(Notification.EXTRA_MESSAGING_PERSON)
            (p?.key?.takeIf { it.isNotBlank() } ?: p?.name?.toString()?.trim()).orEmpty()
        } else {
            extras.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME)?.toString()?.trim().orEmpty()
        }

        // Inspect from last to first for the latest non-empty message bundle
        for (i in rawMessages.lastIndex downTo 0) {
            val bundle = rawMessages[i] as? Bundle ?: continue
            val text = bundle.getCharSequence("text")?.toString()?.trim().orEmpty()
            if (text.isBlank()) continue
            val time = bundle.getLong("time", 0L)
            var sender = ""
            var isSelf = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val senderPerson = bundle.getParcelable<Person>("sender_person")
                if (senderPerson != null) {
                    sender = senderPerson.name?.toString()?.trim().orEmpty()
                    val senderId = senderPerson.key?.takeIf { it.isNotBlank() } ?: sender
                    if (selfPersonKeyOrName.isNotBlank() && senderId.equals(selfPersonKeyOrName, ignoreCase = true)) {
                        isSelf = true
                    }
                }
            }
            if (sender.isBlank()) {
                sender = bundle.getCharSequence("sender")?.toString()?.trim().orEmpty()
            }
            // In Android MessagingStyle, null sender on a message bundle explicitly means sent by the local user
            if (sender.isBlank()) {
                isSelf = true
            }
            return MessagingStyleEntry(
                sender = sender,
                text = text,
                timestamp = time,
                isSelf = isSelf
            )
        }
        return null
    }

    private fun resolveAppLabel(pkg: String): String {
        appLabelCache[pkg]?.let { return it }
        val resolved = runCatching {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrElse { pkg.substringAfterLast('.') }
        appLabelCache[pkg] = resolved
        return resolved
    }

    companion object {
        private const val MAX_SEEN_SIGNATURES = 400
        private const val REFRESH_DEBOUNCE_MS = 1_500L

        private val MESSAGING_PACKAGE_HINTS = listOf(
            "whatsapp",
            "messaging",
            "mms",
            "sms",
            "instagram",
            "telegram",
            "nekogram",
            "tiktok",
            "musically",
            "ugc.trill",
            "messenger",
            "orca",
            "discord",
            "slack",
            "snapchat",
            "viber",
            "signal",
            "threema",
            "textra",
            "qksms",
            "naver.line",
            "tencent.mm",
            "gmail",
            "mail",
            "twitter",
            "x.android"
        )
    }
}
