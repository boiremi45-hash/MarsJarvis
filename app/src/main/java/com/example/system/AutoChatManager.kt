package com.example.system

import android.content.Context
import android.util.Log
import com.example.ai.AiManager
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val AUTO_CHAT_TAG = "AutoChatManager"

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
    val lastMarsReply: String = ""
)

sealed interface AutoChatCommand {
    data object StartCurrentScreen : AutoChatCommand
    data class StartNamedContact(val contactName: String, val appHint: String) : AutoChatCommand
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

        val lower = cleaned.lowercase()
            .replace(Regex("[^a-z0-9\\s']"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        // 1. Stop Auto Chat
        if (lower in setOf(
                "stop auto chat", "stop auto-chat", "stop chatting", "stop chat mode",
                "turn off auto chat", "disable auto chat", "end auto chat", "mars stop"
            ) || (isAutoChatCurrentlyActive && lower in setOf("stop", "stop it", "cancel", "pause", "stop replying"))
        ) {
            return AutoChatCommand.Stop
        }
        if (rawInput.trim().lowercase() in setOf("mars stop", "hey mars stop", "mars, stop")) {
            return AutoChatCommand.Stop
        }

        // 2. Inject user-specified message inside active Auto Chat ("tell am say I dey come", "tell him say...")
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

        // 3. Start Auto Chat on currently open screen
        val currentScreenPhrases = setOf(
            "chat this person for me",
            "chat with this person for me",
            "chat this person",
            "chat with this person",
            "reply this person for me",
            "reply to this person for me",
            "auto chat this person",
            "auto chat this chat",
            "take over this chat",
            "handle this chat for me",
            "chat this one for me"
        )
        if (lower in currentScreenPhrases ||
            Regex("^(?:please\\s+)?(?:auto\\s+)?chat\\s+(?:with\\s+)?this\\s+(?:person|contact|chat|one)(?:\\s+for\\s+me)?$").matches(lower)
        ) {
            return AutoChatCommand.StartCurrentScreen
        }

        // 4. Start Auto Chat with a specific contact on a specific app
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
            if (contact.isNotBlank() && !contact.equals("this person", ignoreCase = true)) {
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
                    line.lowercase() !in uiChrome &&
                    !timeRegex.matches(line) &&
                    lastSentReplies.none { sent -> sent.equals(line, ignoreCase = true) }
            }
            .takeLast(15)
    }

    fun friendlyAppLabel(pkg: String, fallback: String = "Chat"): String {
        val p = pkg.lowercase()
        return when {
            p.contains("whatsapp") -> "WhatsApp"
            p.contains("instagram") -> "Instagram"
            p.contains("telegram") -> "Telegram"
            p.contains("orca") || p.contains("facebook") -> "Messenger"
            p.contains("snapchat") -> "Snapchat"
            p.contains("messaging") || p.contains("mms") || p.contains("sms") -> "Messages"
            p.contains("twitter") || p.contains("x.android") -> "X"
            else -> fallback.ifBlank { pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() } }
        }
    }
}

class AutoChatManager(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val aiManager: AiManager,
    private val deviceExecutor: DeviceControlExecutor,
    private val onStatusUpdate: (caption: String, spokenAnnouncement: String?, playTone: Boolean) -> Unit
) {
    private val _stateFlow = MutableStateFlow(AutoChatUiState())
    val stateFlow: StateFlow<AutoChatUiState> = _stateFlow.asStateFlow()

    private var watchJob: Job? = null
    private val sentRepliesHistory = ArrayDeque<String>(10)
    private val handledPartnerMessages = ArrayDeque<String>(30)

    fun shouldSuppressAlertFor(info: ActiveNotificationInfo): Boolean {
        val current = _stateFlow.value
        if (!current.isActive) return false
        val samePkg = current.appPackage.isBlank() || info.appPackage.equals(current.appPackage, ignoreCase = true)
        val samePerson = current.contactName.isBlank() ||
            info.title.contains(current.contactName, ignoreCase = true) ||
            current.contactName.contains(info.title, ignoreCase = true)
        return samePkg && samePerson
    }

    fun startCurrentScreenChat() {
        val activePkg = JarvisSystemBridge.activeScreenPackage.value
        val rawLines = JarvisSystemBridge.getAccessibilityService()?.collectVisibleTextTree(50)
            ?: JarvisSystemBridge.lastScreenLines.value
        val appLabel = AutoChatParser.friendlyAppLabel(activePkg, "Current App")
        val inferredName = rawLines.firstOrNull { line ->
            line.length in 2..32 &&
                !line.equals(appLabel, ignoreCase = true) &&
                !line.contains("online", ignoreCase = true) &&
                !line.contains("last seen", ignoreCase = true) &&
                !line.contains("type a message", ignoreCase = true)
        }.orEmpty().ifBlank { "this contact" }

        launchAutoChatSession(
            contactName = inferredName,
            appLabel = appLabel,
            appPackage = activePkg,
            needToOpenChat = false
        )
    }

    fun startNamedContactChat(contactName: String, appHint: String) {
        val appLabel = appHint.trim().ifBlank { "WhatsApp" }
        launchAutoChatSession(
            contactName = contactName.trim(),
            appLabel = appLabel,
            appPackage = resolveAppPackageHint(appLabel),
            needToOpenChat = true
        )
    }

    private fun resolveAppPackageHint(appHint: String): String {
        val l = appHint.lowercase()
        return when {
            l.contains("whatsapp") -> "com.whatsapp"
            l.contains("telegram") -> "org.telegram.messenger"
            l.contains("instagram") -> "com.instagram.android"
            l.contains("messenger") -> "com.facebook.orca"
            l.contains("snapchat") -> "com.snapchat.android"
            else -> ""
        }
    }

    private fun launchAutoChatSession(
        contactName: String,
        appLabel: String,
        appPackage: String,
        needToOpenChat: Boolean
    ) {
        watchJob?.cancel()
        sentRepliesHistory.clear()
        handledPartnerMessages.clear()

        watchJob = scope.launch {
            onStatusUpdate("Opening $contactName on $appLabel...", null, false)

            if (needToOpenChat) {
                val opened = deviceExecutor.openAppByName(appLabel)
                if (opened.success) {
                    delay(1200L)
                    val acc = JarvisSystemBridge.getAccessibilityService()
                    if (acc != null) {
                        // Try clicking contact directly if visible, otherwise search inside app
                        if (!acc.clickNodeByTarget(contactName)) {
                            acc.clickNodeByTarget("Search")
                            delay(550L)
                            acc.typeIntoField(contactName, "search")
                            delay(850L)
                            acc.clickNodeByTarget(contactName)
                        }
                        delay(800L)
                    }
                }
            }

            val resolvedPkg = JarvisSystemBridge.activeScreenPackage.value
                .takeIf { it.isNotBlank() && it != appContext.packageName }
                ?: appPackage
            val resolvedAppLabel = AutoChatParser.friendlyAppLabel(resolvedPkg, appLabel)

            _stateFlow.value = AutoChatUiState(
                isActive = true,
                contactName = contactName,
                appLabel = resolvedAppLabel,
                appPackage = resolvedPkg,
                messagesSent = 0
            )

            val initialRawLines = JarvisSystemBridge.getAccessibilityService()?.collectVisibleTextTree(50)
                ?: JarvisSystemBridge.lastScreenLines.value
            val chatLines = AutoChatParser.filterConversationLines(
                initialRawLines,
                sentRepliesHistory.toSet()
            )

            // Generate & send initial contextual reply matching partner's language & vibe
            if (chatLines.isNotEmpty()) {
                val latestIncoming = chatLines.lastOrNull().orEmpty()
                if (latestIncoming.isNotBlank()) {
                    rememberPartnerMessage(latestIncoming)
                }
                analyzeAndReply(chatLines, latestPartnerMessage = latestIncoming, isInitial = true)
            } else {
                onStatusUpdate(
                    "Auto Chat ON: $contactName on $resolvedAppLabel",
                    "Auto Chat started with $contactName on $resolvedAppLabel.",
                    true
                )
            }

            // Endless dual-watcher: Incoming notifications + periodic Accessibility chat diff (NO timeout)
            val notifCollector = scope.launch {
                JarvisSystemBridge.incomingMessageEvents.collect { info ->
                    val current = _stateFlow.value
                    if (!current.isActive) return@collect
                    if (!shouldSuppressAlertFor(info)) return@collect
                    val msg = info.text.trim()
                    if (msg.isBlank() || wasAlreadyHandled(msg)) return@collect

                    rememberPartnerMessage(msg)
                    val sentViaNotif = generateReplyAndSend(
                        recentLines = listOf("${info.title}: $msg"),
                        latestIncoming = msg,
                        notifKeyForFallback = info.key
                    )
                    if (!sentViaNotif) {
                        Log.w(AUTO_CHAT_TAG, "Skipped auto-reply for $msg")
                    }
                }
            }

            try {
                while (isActive && _stateFlow.value.isActive) {
                    delay(2_800L)
                    val current = _stateFlow.value
                    if (!current.isActive) break

                    val fgPkg = JarvisSystemBridge.activeScreenPackage.value
                    if (current.appPackage.isNotBlank() && !fgPkg.equals(current.appPackage, ignoreCase = true)) {
                        continue
                    }
                    val freshRaw = JarvisSystemBridge.getAccessibilityService()?.collectVisibleTextTree(50).orEmpty()
                    if (freshRaw.isEmpty()) continue
                    val filtered = AutoChatParser.filterConversationLines(freshRaw, sentRepliesHistory.toSet())
                    val bottomMsg = filtered.lastOrNull()?.trim().orEmpty()
                    if (bottomMsg.isNotBlank() && !wasAlreadyHandled(bottomMsg)) {
                        rememberPartnerMessage(bottomMsg)
                        generateReplyAndSend(
                            recentLines = filtered,
                            latestIncoming = bottomMsg,
                            notifKeyForFallback = null
                        )
                    }
                }
            } finally {
                notifCollector.cancel()
            }
        }
    }

    fun injectUserMessage(message: String) {
        val current = _stateFlow.value
        if (!current.isActive || message.isBlank()) return

        scope.launch {
            onStatusUpdate("Sending your message in Auto Chat...", null, false)
            val crafted = runCatching {
                val prompt = """
                    You are currently replying inside a live chat with ${current.contactName} on ${current.appLabel}.
                    Detected chat language: ${current.detectedLanguage}
                    Detected chat tone: ${current.detectedTone}
                    The user asked you to tell the chat partner: "$message"
                    Rewrite or format it naturally to fit the chat language (${current.detectedLanguage}) and tone (${current.detectedTone}), keeping the exact meaning. Output ONLY the message text to send, nothing else.
                """.trimIndent()
                aiManager.generateWithProviderRouting(
                    systemPrompt = "Return only the exact chat message text to send.",
                    userMessage = prompt,
                    maxTokens = 256
                ).trim().trim('"')
            }.getOrDefault(message.trim())

            val textToSend = crafted.ifBlank { message.trim() }
            val sent = typeAndSendOnScreen(textToSend, null)
            if (sent) {
                recordSentMessage(textToSend)
                onStatusUpdate(
                    "Sent to ${current.contactName}",
                    "Sent.",
                    true
                )
            } else {
                onStatusUpdate("Open ${current.appLabel} chat to send", "Could not find the message box.", false)
            }
        }
    }

    fun stopAutoChat(): String {
        val snapshot = _stateFlow.value
        watchJob?.cancel()
        watchJob = null
        _stateFlow.value = AutoChatUiState(isActive = false)
        if (!snapshot.isActive) {
            return "Auto Chat is not active."
        }
        return "Auto Chat Stopped - Chatted with ${snapshot.contactName}, ${snapshot.messagesSent} ${if (snapshot.messagesSent == 1) "message" else "messages"} sent."
    }

    private suspend fun analyzeAndReply(
        chatLines: List<String>,
        latestPartnerMessage: String,
        isInitial: Boolean
    ) {
        val current = _stateFlow.value
        if (!current.isActive) return

        val prompt = """
            Analyze these last visible messages from an open chat on ${current.appLabel} (contact hint: ${current.contactName}):
            ${chatLines.joinToString("\n") { "- $it" }}

            Tasks:
            1. Detect the chat partner's primary language (e.g., Nigerian Pidgin, English, Yoruba, Igbo, Hausa, French, etc.).
            2. Detect their tone/energy (casual, playful, serious, romantic, formal, etc.), emoji usage, slang, and typical length.
            3. Craft a natural next reply in THAT EXACT same language, tone, slang, and emoji style so it feels completely natural.
            Return ONLY JSON:
            {
              "contactName": "Detected partner name or ${current.contactName}",
              "language": "Detected language",
              "tone": "Detected tone",
              "styleSummary": "Short 3-5 word summary e.g. Pidgin Casual Playful",
              "reply": "The exact reply message to send"
            }
        """.trimIndent()

        val raw = runCatching {
            aiManager.generateWithProviderRouting(
                systemPrompt = "You are Mars Jarvis in Auto Chat Mode. Strictly match the chat partner's language and style.",
                userMessage = prompt,
                maxTokens = 400
            )
        }.onFailure { err ->
            if (err is CancellationException) throw err
            Log.w(AUTO_CHAT_TAG, "Auto chat analysis failed: ${err.message}")
        }.getOrNull() ?: return

        val parsed = AutoChatParser.parseAnalysisJson(raw)
        val replyText = parsed?.reply?.trim().orEmpty().ifBlank { raw.trim() }
        if (replyText.isBlank()) return

        val refinedName = parsed?.contactName?.trim().orEmpty().ifBlank { current.contactName }
        val lang = parsed?.language?.trim().orEmpty().ifBlank { current.detectedLanguage }
        val tone = parsed?.tone?.trim().orEmpty().ifBlank { current.detectedTone }
        val style = parsed?.styleSummary?.trim().orEmpty().ifBlank { "$lang • $tone" }

        _stateFlow.value = _stateFlow.value.copy(
            contactName = refinedName,
            detectedLanguage = lang,
            detectedTone = tone,
            styleSummary = style,
            lastPartnerMessage = latestPartnerMessage
        )

        val sent = typeAndSendOnScreen(replyText, null)
        if (sent) {
            recordSentMessage(replyText)
            val statusText = if (isInitial) {
                "Auto Chat ON: $refinedName ($style)"
            } else {
                "Replied to $refinedName"
            }
            val spoken = if (isInitial) {
                "Auto Chat active with $refinedName on ${current.appLabel} in $lang."
            } else null
            onStatusUpdate(statusText, spoken, isInitial)
        }
    }

    private suspend fun generateReplyAndSend(
        recentLines: List<String>,
        latestIncoming: String,
        notifKeyForFallback: String?
    ): Boolean {
        val current = _stateFlow.value
        if (!current.isActive) return false

        val prompt = """
            You are continuing a live chat with ${current.contactName} on ${current.appLabel}.
            Locked Style Profile: Language = ${current.detectedLanguage}, Tone = ${current.detectedTone} (${current.styleSummary}).
            IMPORTANT: Stay in ${current.detectedLanguage} and keep the same vibe/length unless ${current.contactName} clearly switched to a different language in this latest message.
            Your last reply was: "${current.lastMarsReply}"
            Latest messages / incoming text:
            ${recentLines.joinToString("\n") { "- $it" }}

            Write ONE natural next reply only. Return ONLY JSON:
            {
              "language": "${current.detectedLanguage} or new language ONLY if partner switched",
              "tone": "${current.detectedTone}",
              "reply": "Exact message to send"
            }
        """.trimIndent()

        val raw = runCatching {
            aiManager.generateWithProviderRouting(
                systemPrompt = "You are Mars Jarvis in Auto Chat Mode. Reply naturally matching the locked chat language and tone.",
                userMessage = prompt,
                maxTokens = 300
            )
        }.onFailure { err ->
            if (err is CancellationException) throw err
        }.getOrNull() ?: return false

        val parsed = AutoChatParser.parseAnalysisJson(raw)
        val reply = parsed?.reply?.trim().orEmpty().ifBlank { raw.trim() }
        if (reply.isBlank()) return false

        val newLang = parsed?.language?.trim().orEmpty().ifBlank { current.detectedLanguage }
        val newTone = parsed?.tone?.trim().orEmpty().ifBlank { current.detectedTone }
        _stateFlow.value = _stateFlow.value.copy(
            detectedLanguage = newLang,
            detectedTone = newTone,
            lastPartnerMessage = latestIncoming
        )

        val sent = typeAndSendOnScreen(reply, notifKeyForFallback)
        if (sent) {
            recordSentMessage(reply)
            onStatusUpdate("Auto Chat: Replied to ${current.contactName}", null, false)
        }
        return sent
    }

    private suspend fun typeAndSendOnScreen(text: String, notifKey: String?): Boolean {
        val acc = JarvisSystemBridge.getAccessibilityService()
        if (acc != null) {
            val typed = acc.typeIntoField(text, "message") || acc.typeIntoFocusedField(text)
            if (typed) {
                delay(280L)
                val clickedSend = acc.clickNodeByTarget("Send") || acc.submitImeOrSearchAction()
                if (clickedSend) return true
            }
        }
        if (!notifKey.isNullOrBlank()) {
            return JarvisSystemBridge.sendDirectReply(appContext, notifKey, text)
        }
        return false
    }

    private fun recordSentMessage(reply: String) {
        val clean = reply.trim()
        if (clean.isNotBlank()) {
            sentRepliesHistory.addLast(clean)
            while (sentRepliesHistory.size > 10) sentRepliesHistory.removeFirst()
        }
        _stateFlow.value = _stateFlow.value.copy(
            messagesSent = _stateFlow.value.messagesSent + 1,
            lastMarsReply = clean
        )
    }

    private fun rememberPartnerMessage(msg: String) {
        val clean = msg.trim()
        if (clean.isBlank()) return
        handledPartnerMessages.addLast(clean)
        while (handledPartnerMessages.size > 30) handledPartnerMessages.removeFirst()
    }

    private fun wasAlreadyHandled(msg: String): Boolean {
        val clean = msg.trim()
        return handledPartnerMessages.any { it.equals(clean, ignoreCase = true) } ||
            sentRepliesHistory.any { it.equals(clean, ignoreCase = true) }
    }
}
