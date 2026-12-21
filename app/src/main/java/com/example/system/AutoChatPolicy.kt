package com.example.system

import com.example.data.model.AutoChatAppScope
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.util.Locale

data class AutoChatUiState(
    val isActive: Boolean = false,
    val contactName: String = "",
    val appLabel: String = "",
    val appPackage: String = "",
    val messagesSent: Int = 0,
    val detectedLanguage: String = "English",
    val detectedTone: String = "Casual",
    val styleSummary: String = "",
    val lastPartnerMessage: String = "",
    val lastMarsReply: String = "",
    val appScope: AutoChatAppScope = AutoChatAppScope.ALL_APPS,
    val pinnedContactName: String = "",
    val pinnedAppPackage: String = "",
    val isGroupChat: Boolean = false,
    val replyToAllInGroup: Boolean = false,
    val statusSubtitle: String = "",
    val lastError: String? = null,
    val isOwnerModeActive: Boolean = false,
    val lastImageStatus: String? = null,
    val debugLog: List<String> = emptyList()
) {
    val bannerHeadline: String
        get() {
            val cleanContact = contactName.trim()
            val cleanApp = appLabel.trim().ifBlank { appScope.label }
            return if (cleanContact.isNotBlank()) {
                "Chatting $cleanContact on $cleanApp - $messagesSent sent"
            } else {
                "Waiting for messages in ${appScope.label} - $messagesSent sent"
            }
        }

    val bannerSubtitle: String
        get() = when {
            isOwnerModeActive && statusSubtitle.isNotBlank() -> "OWNER MODE • $statusSubtitle"
            isOwnerModeActive -> "OWNER MODE — 100% honest status"
            statusSubtitle.isNotBlank() -> statusSubtitle
            isGroupChat && !replyToAllInGroup -> "Waiting for mention in group..."
            else -> "Say 'Mars stop' or tap Stop"
        }
}

sealed interface AutoChatCommand {
    data object StartCurrentScreen : AutoChatCommand
    data class StartNamedContact(val contactName: String, val appHint: String) : AutoChatCommand
    data class StartAppScope(val appScope: AutoChatAppScope? = null) : AutoChatCommand
    data class SetReplyToAllInGroup(val enabled: Boolean) : AutoChatCommand
    data class InjectMessage(val message: String) : AutoChatCommand
    data object Stop : AutoChatCommand
}

data class AutoChatAiAnalysis(
    val contactName: String = "",
    val language: String = "English",
    val tone: String = "Casual",
    val styleSummary: String = "",
    val reply: String = ""
)

enum class AutoChatAppReplyTier {
    FULL_AUTO_REPLY,
    TRY_SOCIAL_REPLY,
    READ_ONLY_OTHER,
    BLOCKED_SECURE
}

object AutoChatParser {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()
    private val analysisAdapter = moshi.adapter(AutoChatAiAnalysis::class.java)

    fun parseCommand(
        rawInput: String,
        wakeWord: String = "tony",
        isAutoChatCurrentlyActive: Boolean = false
    ): AutoChatCommand? {
        val cleaned = rawInput.trim()
            .replace(Regex("^(?i)(?:hey\\s+)?(?:mars|jarvis|${Regex.escape(wakeWord.ifBlank { "tony" })})[,:\\s]+"), "")
            .trim()
        if (cleaned.isBlank()) return null

        val lower = cleaned.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9\\s']"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        // 1. Stop Auto Chat
        if (lower in setOf(
                "stop auto chat", "stop auto-chat", "stop autochat", "stop chatting", "stop chat mode",
                "turn off auto chat", "turn off autochat", "disable auto chat", "end auto chat", "mars stop",
                "auto chat off", "autochat off"
            ) || (isAutoChatCurrentlyActive && lower in setOf("stop", "stop it", "cancel", "pause", "stop replying"))
        ) {
            return AutoChatCommand.Stop
        }
        if (rawInput.trim().lowercase(Locale.US) in setOf("mars stop", "hey mars stop", "mars, stop")) {
            return AutoChatCommand.Stop
        }

        // 2. Group reply mode override ("Reply to all in this group" / "Reply only to mentions")
        if (lower in setOf(
                "reply to all in this group",
                "reply all in this group",
                "reply to everyone in this group",
                "reply everyone in this group",
                "answer everyone in this group",
                "reply to every message in this group",
                "reply to all group messages",
                "reply to all in group"
            ) || (isAutoChatCurrentlyActive && lower in setOf("reply to all", "reply all", "reply everyone"))
        ) {
            return AutoChatCommand.SetReplyToAllInGroup(true)
        }
        if (lower in setOf(
                "reply only to mentions",
                "only reply to mentions",
                "reply only on mention",
                "wait for mention in group",
                "only reply when mentioned",
                "stop replying to all"
            )
        ) {
            return AutoChatCommand.SetReplyToAllInGroup(false)
        }

        // 3. Inject user-specified message inside active Auto Chat
        val injectRegexes = listOf(
            Regex("(?i)^tell\\s+(?:am|him|her|them)\\s+say\\s+(.+)$"),
            Regex("(?i)^tell\\s+(?:am|him|her|them)\\s+that\\s+(.+)$"),
            Regex("(?i)^tell\\s+(?:am|him|her|them)\\s+(.+)$"),
            Regex("(?i)^say\\s+to\\s+(?:am|him|her|them)\\s+(.+)$"),
            Regex("(?i)^reply\\s+(?:am|him|her|them)\\s+say\\s+(.+)$")
        )
        for (regex in injectRegexes) {
            val match = regex.find(cleaned)?.groupValues?.getOrNull(1)?.trim()
            if (!match.isNullOrBlank()) {
                return AutoChatCommand.InjectMessage(match)
            }
        }

        // 4. Start Auto Chat by app scope ("chat for me in WhatsApp", "start auto chat")
        if (lower in setOf("start auto chat", "start autochat", "turn on auto chat", "turn on autochat", "enable auto chat", "auto chat on", "autochat on", "chat for me")) {
            return AutoChatCommand.StartAppScope(null)
        }
        val scopeRegex = Regex(
            "^(?:please\\s+)?(?:start\\s+|turn\\s+on\\s+|enable\\s+)?(?:auto\\s*chat|chat\\s+for\\s+me|reply\\s+for\\s+me)(?:\\s+(?:in|on|for))?\\s+(whatsapp|telegram|instagram|all\\s+apps)$"
        )
        scopeRegex.find(lower)?.let { m ->
            val target = m.groupValues[1].replace(Regex("\\s+"), " ").trim()
            val scope = when (target) {
                "whatsapp" -> AutoChatAppScope.WHATSAPP
                "telegram" -> AutoChatAppScope.TELEGRAM
                "instagram" -> AutoChatAppScope.INSTAGRAM
                else -> AutoChatAppScope.ALL_APPS
            }
            return AutoChatCommand.StartAppScope(scope)
        }

        // 5. Start Auto Chat on currently open screen / group
        val currentScreenPhrases = setOf(
            "chat this person for me",
            "chat with this person for me",
            "chat this person",
            "chat with this person",
            "chat this group for me",
            "chat in this group for me",
            "chat this group",
            "reply this group for me",
            "reply in this group for me",
            "reply this person for me",
            "reply to this person for me",
            "auto chat this person",
            "auto chat this group",
            "auto chat this chat",
            "auto chat here",
            "take over this chat",
            "take over this group",
            "handle this chat for me",
            "handle this group for me",
            "chat this one for me",
            "chat here for me"
        )
        if (lower in currentScreenPhrases ||
            Regex("^(?:please\\s+)?(?:auto\\s+)?chat\\s+(?:with\\s+|in\\s+)?this\\s+(?:person|contact|chat|group|one)(?:\\s+for\\s+me)?$").matches(lower)
        ) {
            return AutoChatCommand.StartCurrentScreen
        }

        // 6. Start Auto Chat with a specific contact on a specific app
        val namedOnAppRegex = Regex(
            "(?i)^(?:please\\s+)?(?:auto\\s+)?chat(?:\\s+with)?\\s+(.+?)\\s+(?:on|in|via|using)\\s+([a-zA-Z0-9\\s]+?)(?:\\s+for\\s+me)?$"
        )
        namedOnAppRegex.find(cleaned)?.let { m ->
            val contact = m.groupValues[1].trim()
            val app = m.groupValues[2].trim()
            if (contact.isNotBlank() && app.isNotBlank()) {
                return AutoChatCommand.StartNamedContact(contactName = contact, appHint = app)
            }
        }

        val namedOnlyRegex = Regex(
            "(?i)^(?:please\\s+)?(?:auto\\s+)?chat(?:\\s+with)?\\s+([A-Za-z][A-Za-z0-9\\s]{1,28})\\s+for\\s+me$"
        )
        namedOnlyRegex.find(cleaned)?.let { m ->
            val contact = m.groupValues[1].trim()
            if (contact.isNotBlank() && !contact.equals("this person", ignoreCase = true) && !contact.equals("this group", ignoreCase = true)) {
                return AutoChatCommand.StartNamedContact(contactName = contact, appHint = "WhatsApp")
            }
        }

        return null
    }

    fun parseAnalysisJson(rawText: String): AutoChatAiAnalysis? {
        val cleaned = rawText
            .replace(Regex("```json\\s*", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()
        val first = cleaned.indexOf('{')
        val last = cleaned.lastIndexOf('}')
        if (first < 0 || last <= first) return null
        val jsonSlice = cleaned.substring(first, last + 1)
        return runCatching { analysisAdapter.fromJson(jsonSlice) }.getOrNull()
    }

    fun filterConversationLines(rawLines: List<String>, lastSentReplies: Set<String>): List<String> {
        val uiChrome = setOf(
            "type a message", "message", "send", "voice message", "attach", "camera",
            "emoji", "stickers", "gif", "call", "video call", "more options", "back",
            "navigate up", "search", "online", "typing...", "last seen", "today",
            "yesterday", "unread", "delivered", "read"
        )
        val timeRegex = Regex("^\\d{1,2}:\\d{2}(\\s?(AM|PM|am|pm))?$")
        return rawLines
            .map { it.trim() }
            .filter { line ->
                line.length >= 2 &&
                    line.lowercase(Locale.US) !in uiChrome &&
                    !timeRegex.matches(line) &&
                    lastSentReplies.none { sent -> sent.equals(line, ignoreCase = true) }
            }
            .takeLast(15)
    }

    fun friendlyAppLabel(pkg: String, fallback: String = "Chat"): String {
        val p = pkg.lowercase(Locale.US)
        return when {
            p.contains("whatsapp") -> "WhatsApp"
            p.contains("instagram") -> "Instagram"
            p.contains("telegram") || p.contains("nekogram") -> "Telegram"
            p.contains("tiktok") || p.contains("musically") || p.contains("ugc.trill") -> "TikTok"
            p.contains("orca") || p.contains("facebook.mlite") -> "Messenger"
            p.contains("snapchat") -> "Snapchat"
            p.contains("discord") -> "Discord"
            p.contains("signal") || p.contains("thoughtcrime") -> "Signal"
            p.contains("viber") -> "Viber"
            p.contains("messaging") || p.contains("mms") || p.contains("sms") || p.contains("textra") -> "SMS"
            p.contains("twitter") || p.contains("x.android") -> "X"
            else -> fallback.ifBlank { pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() } }
        }
    }
}

/**
 * Pure JVM-testable Auto Chat rules: app scoping, banking/secure blocklist, OTP guard,
 * group vs 1-on-1 mention/reply filtering, message deduplication IDs, max-2-sentence trimming,
 * and last-3 debug log formatting.
 */
object AutoChatPolicy {
    const val REPLY_COOLDOWN_MS: Long = 3_000L
    const val AI_REPLY_TIMEOUT_MS: Long = 6_500L
    const val CONTENT_DEDUP_WINDOW_MS: Long = 60_000L
    const val MAX_DEBUG_LOG_ENTRIES: Int = 3
    const val MAX_ANSWERED_IDS: Int = 300
    const val MAX_REPLY_CHARS: Int = 220

    private val whitespaceRegex = Regex("\\s+")
    private val leadingLabelRegex = Regex("^(?i)(?:reply|response|mars|luna|me|you)\\s*:\\s*")

    private val BANKING_AND_SECURE_TOKENS = listOf(
        "bank", "banking", "fintech", "wallet", "opay", "palmpay", "kuda", "moniepoint",
        "fairmoney", "carbon", "gtbank", "gtworld", "zenith", "accessmore", "accessbank",
        "ubagroup", "uba.mobile", "firstbank", "firstmobile", "alat", "wema", "fidelity",
        "stanbic", "fcmb", "ecobank", "unionbank", "sterling", "polaris", "vulte", "keystone",
        "providus", "jaiz", "tajbank", "rubies", "vbank", "chipper", "piggyvest", "cowrywise",
        "paystack", "flutterwave", "remita", "interswitch", "quickteller", "paga", "paypal",
        "cashapp", "squareup.cash", "venmo", "zelle", "revolut", "wise.com", "transferwise",
        "monzo", "starling", "chase", "bankofamerica", "wellsfargo", "citibank", "capitalone",
        "barclays", "hsbc", "lloyds", "natwest", "santander", "stripe", "binance", "coinbase",
        "metamask", "trustapp", "wallet.crypto", "bybit", "okx", "kucoin", "luno", "quidax",
        "roqqu", "phantom", "authenticator", "authy", "duo.mobile", "1password", "bitwarden",
        "lastpass", "dashlane", "keepass", "nordpass", "protonpass", "walletnfcrel", "spay",
        "mpesa", "safaricom", "momo", "airtelmoney", "nimc", "remitly", "worldremit",
        "sendwave", "westernunion", "moneygram", "payoneer", "geegpay", "raenest", "cleva",
        "okash", "renmoney", "creditdirect", "branch.international", "google.android.apps.nbu.paisa"
    )

    private val BANKING_WORD_REGEX = Regex(
        "\\b(?:bank|banking|wallet|pay|finance|credit|debit|crypto|vault|authenticator|password)\\b",
        RegexOption.IGNORE_CASE
    )

    private val OTP_OR_BANK_ALERT_HINTS = listOf(
        "one-time password", "one time password", "verification code", "security code",
        "do not share this code", "don't share this code", "never share this code",
        "debit alert", "credit alert", "acct:", "acct no", "avail bal", "available balance",
        "your otp", "otp is", "otp:", "pin is", "transaction pin", "auth code"
    )

    private val READ_ONLY_NON_CHAT_TOKENS = listOf(
        "gmail", "android.gm", "outlook", "yahoo.mobile.client.android.mail", "email",
        "protonmail", "youtube", "reddit", "chrome", "firefox", "vending", "calendar",
        "clock", "deskclock", "photos", "gallery", "maps", "spotify", "netflix",
        "android.systemui", "android.providers", "android.settings", "weather", "news"
    )

    private val EXTRA_CHAT_TRY_TOKENS = listOf(
        "facebook.orca", "facebook.mlite", "discord", "snapchat", "viber",
        "thoughtcrime.securesms", "signal", "slack", "naver.line", "tencent.mm",
        "threema", "twitter", "x.android"
    )

    fun isBankingOrSecureApp(packageName: String, appLabel: String = ""): Boolean {
        val pkgLower = packageName.trim().lowercase(Locale.US)
        val labelLower = appLabel.trim().lowercase(Locale.US)
        if (pkgLower.isEmpty() && labelLower.isEmpty()) return false
        if (BANKING_AND_SECURE_TOKENS.any { token -> pkgLower.contains(token) || labelLower.contains(token) }) {
            return true
        }
        return labelLower.isNotEmpty() && BANKING_WORD_REGEX.containsMatchIn(labelLower)
    }

    fun isSensitiveOtpOrBankAlert(text: String): Boolean {
        val lower = text.trim().lowercase(Locale.US)
        if (lower.isEmpty()) return false
        return OTP_OR_BANK_ALERT_HINTS.any { lower.contains(it) }
    }

    fun classifyApp(
        packageName: String,
        appLabel: String = "",
        canDirectReply: Boolean = false
    ): AutoChatAppReplyTier {
        if (isBankingOrSecureApp(packageName, appLabel)) {
            return AutoChatAppReplyTier.BLOCKED_SECURE
        }
        val pkg = packageName.trim().lowercase(Locale.US)
        if (pkg.isEmpty()) return AutoChatAppReplyTier.READ_ONLY_OTHER

        val isFullReply = pkg == "com.whatsapp" ||
            pkg == "com.whatsapp.w4b" ||
            pkg.contains("whatsapp") ||
            pkg.contains("telegram") ||
            pkg.contains("nekogram") ||
            pkg.contains("messaging") ||
            pkg.contains(".mms") ||
            pkg.contains("sms") ||
            pkg.contains("textra") ||
            pkg.contains("qksms")
        if (isFullReply) return AutoChatAppReplyTier.FULL_AUTO_REPLY

        val isTrySocial = pkg.contains("instagram") ||
            pkg.contains("tiktok") ||
            pkg.contains("musically") ||
            pkg.contains("ugc.trill")
        if (isTrySocial) return AutoChatAppReplyTier.TRY_SOCIAL_REPLY

        if (READ_ONLY_NON_CHAT_TOKENS.any { pkg.contains(it) }) {
            return AutoChatAppReplyTier.READ_ONLY_OTHER
        }

        if (canDirectReply && EXTRA_CHAT_TRY_TOKENS.any { pkg.contains(it) }) {
            return AutoChatAppReplyTier.TRY_SOCIAL_REPLY
        }

        return AutoChatAppReplyTier.READ_ONLY_OTHER
    }

    fun matchesScope(packageName: String, scope: AutoChatAppScope): Boolean {
        val pkg = packageName.trim().lowercase(Locale.US)
        if (pkg.isEmpty()) return false
        return when (scope) {
            AutoChatAppScope.WHATSAPP -> pkg.contains("whatsapp")
            AutoChatAppScope.TELEGRAM -> pkg.contains("telegram") || pkg.contains("nekogram")
            AutoChatAppScope.INSTAGRAM -> pkg.contains("instagram")
            AutoChatAppScope.ALL_APPS -> true
        }
    }

    fun shouldReplyToGroupMessage(
        isGroupConversation: Boolean,
        replyToAllInGroup: Boolean,
        messageText: String,
        isReplyToSelf: Boolean,
        operatorName: String,
        selfDisplayName: String = "",
        wakeWord: String = ""
    ): Boolean {
        if (!isGroupConversation) return true
        if (replyToAllInGroup) return true
        if (isReplyToSelf) return true

        val lower = messageText.trim().lowercase(Locale.US)
        if (lower.isEmpty()) return false

        val names = buildSet {
            val op = operatorName.trim().lowercase(Locale.US)
            if (op.length >= 2) {
                add(op)
                op.split(' ').firstOrNull()?.takeIf { it.length >= 2 }?.let { add(it) }
            }
            val self = selfDisplayName.trim().lowercase(Locale.US)
            if (self.length >= 2 && self != "you" && self != "me") {
                add(self)
                self.split(' ').firstOrNull()?.takeIf { it.length >= 2 }?.let { add(it) }
            }
            val wake = wakeWord.trim().lowercase(Locale.US)
            if (wake.length >= 3 && wake != "mars" && wake != "jarvis") {
                add(wake)
            }
        }
        return names.any { name ->
            lower.contains("@$name") || Regex("\\b${Regex.escape(name)}\\b").containsMatchIn(lower)
        }
    }

    fun buildMessageId(info: ActiveNotificationInfo): String {
        val sender = info.senderName.ifBlank { info.title }.trim().lowercase(Locale.US)
        val text = whitespaceRegex.replace(info.text.trim(), " ").lowercase(Locale.US)
        val ts = if (info.messageTimestamp > 0L) info.messageTimestamp else info.postTime
        return "${info.appPackage}|${info.key}|$ts|$sender|$text"
    }

    fun buildContentDedupKey(info: ActiveNotificationInfo): String {
        val convo = info.conversationTitle.ifBlank { info.title }.trim().lowercase(Locale.US)
        val sender = info.senderName.ifBlank { info.title }.trim().lowercase(Locale.US)
        val text = whitespaceRegex.replace(info.text.trim(), " ").lowercase(Locale.US)
        return "${info.appPackage}|$convo|$sender|$text"
    }

    fun enforceMaxTwoSentences(rawText: String): String {
        var text = rawText.trim()
            .replace("```json", "", ignoreCase = true)
            .replace("```", "")
            .trim()
        if (text.startsWith("{") && text.endsWith("}")) {
            val extracted = AutoChatParser.parseAnalysisJson(text)?.reply?.trim()
            if (!extracted.isNullOrBlank()) {
                text = extracted
            }
        }
        text = leadingLabelRegex.replace(text, "").trim()
        if (text.length >= 2 && ((text.startsWith("\"") && text.endsWith("\"")) || (text.startsWith("'") && text.endsWith("'")))) {
            text = text.substring(1, text.length - 1).trim()
        }
        text = text.replace("**", "").replace("__", "")
        text = whitespaceRegex.replace(text, " ").trim()
        if (text.isEmpty()) return ""

        // Keep at most 2 complete sentences
        var sentences = 0
        var cutIndex = text.length
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '.' || c == '!' || c == '?') {
                val prev = if (i > 0) text[i - 1] else ' '
                val next = if (i + 1 < text.length) text[i + 1] else ' '
                val isDecimal = c == '.' && prev.isDigit() && next.isDigit()
                if (!isDecimal) {
                    while (i + 1 < text.length && (text[i + 1] == '.' || text[i + 1] == '!' || text[i + 1] == '?')) {
                        i++
                    }
                    val after = if (i + 1 < text.length) text[i + 1] else ' '
                    if (after.isWhitespace() || after == '"' || after == '\'') {
                        sentences++
                        if (sentences >= 2) {
                            cutIndex = i + 1
                            break
                        }
                    }
                }
            }
            i++
        }
        var result = text.substring(0, cutIndex).trim()
        if (result.length > MAX_REPLY_CHARS) {
            val spaceIdx = result.lastIndexOf(' ', MAX_REPLY_CHARS)
            result = if (spaceIdx > 40) result.substring(0, spaceIdx).trim() else result.take(MAX_REPLY_CHARS).trim()
        }
        return result
    }

    fun formatDebugEntry(
        timeLabel: String,
        sender: String,
        messagePreview: String,
        detail: String
    ): String {
        val cleanPreview = whitespaceRegex.replace(messagePreview.trim(), " ").take(44)
        val cleanSender = sender.trim().ifBlank { "Contact" }.take(24)
        return "[$timeLabel] Saw message from $cleanSender: '$cleanPreview' -> $detail"
    }

    private val imageRequestPatterns = listOf(
        Regex("\\b(?:generate|create|make|draw|paint|design|render)\\s+(?:me\\s+)?(?:an?\\s+)?(?:image|picture|photo|art|artwork|pic|drawing|illustration)\\s+(?:of\\s+)?(.+)", RegexOption.IGNORE_CASE),
        Regex("\\b(?:send|show)\\s+(?:me\\s+)?(?:an?\\s+)?(?:image|picture|photo|pic|drawing|artwork)\\s+(?:of\\s+)?(.+)", RegexOption.IGNORE_CASE),
        Regex("\\b(?:send\\s+me|draw|generate)\\s+(?:a\\s+|an\\s+)(.+?)(?:\\s+image|\\s+picture|\\s+photo|\\s+pic|\\s+drawing|\\s+art|\\s+artwork)\\b", RegexOption.IGNORE_CASE)
    )

    private val falseImageClaimRegex = Regex(
        "\\b(?:just sent(?:\\s+it)?|i\\s+sent\\s+(?:it|the\\s+(?:image|pic|photo|picture))|sent\\s+(?:it\\s+)?over|i['’]ll\\s+send\\s+(?:it|the\\s+(?:image|pic|photo|picture))\\s*(?:over\\s+)?soon|almost\\s+done|sending\\s+(?:it\\s+)?now|check\\s+it(?:\\s+out)?\\s*(?:i\\s+sent)?)\\b",
        RegexOption.IGNORE_CASE
    )

    fun detectImageRequestPrompt(messageText: String): String? {
        val clean = whitespaceRegex.replace(messageText.trim(), " ")
        if (clean.length < 6) return null
        if (isOwnerImageTestRequest(clean)) return null
        for (pattern in imageRequestPatterns) {
            val match = pattern.find(clean) ?: continue
            val extracted = match.groupValues.getOrNull(1)
                ?.trim()
                ?.trimEnd('.', '!', '?', ',')
                .orEmpty()
            if (extracted.length >= 2) {
                return extracted.take(240)
            }
        }
        return null
    }

    fun isOwnerModeTrigger(messageText: String, operatorName: String = "Tony"): Boolean {
        val lower = whitespaceRegex.replace(messageText.trim(), " ").lowercase(Locale.US)
        val opLower = operatorName.trim().lowercase(Locale.US).ifBlank { "tony" }
        val explicitOwnerPhrases = listOf(
            "it's me your owner",
            "its me your owner",
            "i am your owner",
            "i'm your owner",
            "im your owner",
            "this is your owner",
            "owner mode"
        )
        if (explicitOwnerPhrases.any { lower.contains(it) }) return true
        if (lower.contains("your owner") && (lower.contains(opLower) || lower.contains("tony"))) return true
        return false
    }

    fun isOwnerImageTestRequest(messageText: String): Boolean {
        val lower = whitespaceRegex.replace(messageText.trim(), " ").lowercase(Locale.US)
        return (lower.contains("test") && lower.contains("image")) ||
            (lower.contains("test") && lower.contains("picture")) ||
            (lower.contains("test") && lower.contains("photo")) ||
            lower.contains("can you really send images") ||
            lower.contains("can you send images")
    }

    /**
     * Prevents plain-text Auto Chat LLM replies from falsely claiming that an image was
     * generated or sent when the real image-generation + Accessibility send flow did not run.
     */
    fun sanitizeReplyNoLyingAboutImages(reply: String): String {
        val clean = reply.trim()
        if (clean.isEmpty()) return ""
        return if (falseImageClaimRegex.containsMatchIn(clean)) {
            "I can't send images yet in this reply, and I won't claim it was sent."
        } else {
            clean
        }
    }
}
