package com.example.system

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.ConcurrentHashMap

class JarvisNotificationListenerService : NotificationListenerService() {

    private val seenEventSignatures = ConcurrentHashMap.newKeySet<String>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        JarvisSystemBridge.attachNotificationService(this)
        refreshActiveNotifications()
    }

    override fun onListenerDisconnected() {
        JarvisSystemBridge.attachNotificationService(null)
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        refreshActiveNotifications()
        if (sbn != null && sbn.packageName != packageName && !sbn.isOngoing) {
            val info = buildNotificationInfo(sbn) ?: return
            if (info.isMessageLike) {
                val signature = "${sbn.key}_${sbn.postTime}_${info.text}"
                if (seenEventSignatures.add(signature)) {
                    if (seenEventSignatures.size > 150) {
                        seenEventSignatures.clear()
                    }
                    JarvisSystemBridge.emitIncomingMessage(info)
                }
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refreshActiveNotifications()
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
        refreshActiveNotifications()
        return count
    }

    private fun buildNotificationInfo(sbn: StatusBarNotification): ActiveNotificationInfo? {
        val notification = sbn.notification ?: return null
        val extras = notification.extras ?: return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString()?.trim().orEmpty()

        if (title.isBlank() && text.isBlank()) return null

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

        val pkgLower = sbn.packageName.lowercase()
        val isMessagingCategory = notification.category == Notification.CATEGORY_MESSAGE ||
            notification.category == Notification.CATEGORY_SOCIAL ||
            notification.category == Notification.CATEGORY_EMAIL
        val isMessagingPackage = MESSAGING_PACKAGE_HINTS.any { it in pkgLower }
        val isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val isMessageLike = !isGroupSummary && (isMessagingCategory || isMessagingPackage || replyAction != null)

        return ActiveNotificationInfo(
            key = sbn.key,
            appPackage = sbn.packageName,
            appLabel = resolveAppLabel(sbn.packageName),
            title = title.ifBlank { resolveAppLabel(sbn.packageName) },
            text = text,
            postTime = sbn.postTime,
            isMessageLike = isMessageLike,
            canDirectReply = replyAction != null && !remoteInputs.isNullOrEmpty()
        )
    }

    private fun resolveAppLabel(pkg: String): String {
        return runCatching {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrElse { pkg.substringAfterLast('.') }
    }

    companion object {
        private val MESSAGING_PACKAGE_HINTS = listOf(
            "whatsapp",
            "messaging",
            "mms",
            "sms",
            "instagram",
            "telegram",
            "messenger",
            "orca",
            "discord",
            "slack",
            "snapchat",
            "viber",
            "signal",
            "gmail",
            "mail",
            "twitter",
            "x.android"
        )
    }
}
