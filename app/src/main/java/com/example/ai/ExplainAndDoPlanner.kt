package com.example.ai

import java.util.Locale

enum class ExplainControlCommand {
    NEXT,
    BACK,
    STOP,
    TAP_IT_FOR_ME,
    YES_THAT_ONE,
    NO_NOT_THAT
}

data class ExplainDoStep(
    val stepTitle: String,
    val targetCandidates: List<String>,
    val spokenInstruction: String,
    val isLastStep: Boolean = false,
    val scrollIfMissing: Boolean = true,
    val useChatHeaderTitle: Boolean = false
)

data class ExplainAndDoRequest(
    val taskDescription: String,
    val appHint: String? = null
)

/**
 * Pure JVM-testable planner & matcher for:
 * - "Show me how to [TASK] (in/on [APP])"
 * - "Explain how to [TASK] (in/on [APP])"
 * - Safety gating so final destructive/confirm steps (Block, Delete, Send, Pay, Post) are NOT auto-tapped.
 * - Live voice control commands ("Next", "Back", "Stop", "Cancel", "Exit Explain", "Tap it for me").
 */
object ExplainAndDoPlanner {

    private val leadingWakeRegex = Regex(
        "^(?:hey\\s+|hi\\s+|ok\\s+|okay\\s+)?(?:mars\\s+|jarvis\\s+|luna\\s+|tony\\s+)?(?:please\\s+)?(?:can\\s+you\\s+|could\\s+you\\s+)?",
        RegexOption.IGNORE_CASE
    )

    private val showHowToRegex = Regex(
        "^(?:show\\s+me\\s+how\\s+to|explain\\s+how\\s+to|guide\\s+me\\s+(?:on\\s+)?how\\s+to|teach\\s+me\\s+how\\s+to|walk\\s+me\\s+through\\s+(?:how\\s+to\\s+)?|help\\s+me\\s+)(.+?)\\s*[.?!]*$",
        RegexOption.IGNORE_CASE
    )

    private val trailingAppRegex = Regex(
        "^(.+?)\\s+(?:in|on|using)\\s+([a-z][a-z0-9 ]{1,23})$",
        RegexOption.IGNORE_CASE
    )

    private val nonAppSuffixWords = setOf(
        "2fa", "two step", "two-step", "two factor", "dark mode", "light mode",
        "notifications", "wifi", "wi-fi", "bluetooth", "location", "gps", "sound"
    )

    private val destructiveKeywords = listOf(
        "block", "delete", "remove", "unsend", "send", "pay", "buy",
        "purchase", "transfer", "confirm", "post", "publish", "report",
        "uninstall", "wipe", "factory reset", "log out", "logout", "deactivate"
    )

    fun parseExplainAndDoRequest(rawPrompt: String): ExplainAndDoRequest? {
        val trimmed = rawPrompt.trim()
        if (trimmed.isBlank()) return null
        val stripped = leadingWakeRegex.replace(trimmed, "").trim()
        val lower = stripped.lowercase(Locale.US)

        if (!lower.startsWith("show me how to") &&
            !lower.startsWith("explain how to") &&
            !lower.startsWith("guide me") &&
            !lower.startsWith("teach me how to") &&
            !lower.startsWith("walk me through")
        ) {
            return null
        }

        val match = showHowToRegex.matchEntire(stripped) ?: return null
        val body = match.groupValues.getOrNull(1)?.trim().orEmpty()
        if (body.length < 3) return null

        val trailing = trailingAppRegex.matchEntire(body)
        if (trailing != null) {
            val left = trailing.groupValues[1].trim()
            val right = trailing.groupValues[2].trim()
            val leftEndsWithVerb = left.lowercase(Locale.US).let {
                it.endsWith("turn") || it.endsWith("switch") || it.endsWith("log") || it.endsWith("sign") || it.endsWith("keep")
            }
            val rightIsSetting = right.lowercase(Locale.US) in nonAppSuffixWords
            if (!leftEndsWithVerb && !rightIsSetting && left.length >= 3) {
                return ExplainAndDoRequest(taskDescription = left, appHint = right)
            }
        }
        return ExplainAndDoRequest(taskDescription = body, appHint = null)
    }

    fun parseControlCommand(rawPrompt: String): ExplainControlCommand? {
        val stripped = leadingWakeRegex.replace(rawPrompt.trim(), "")
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return when (stripped) {
            "stop", "cancel", "exit explain", "exit", "quit", "stop explain",
            "stop explaining", "close explain", "abort", "never mind", "nevermind" ->
                ExplainControlCommand.STOP
            "next", "next step", "continue", "go next", "skip" ->
                ExplainControlCommand.NEXT
            "back", "go back", "previous", "previous step" ->
                ExplainControlCommand.BACK
            "tap it for me", "tap it", "do it", "click it for me", "click it",
            "press it", "press it for me", "go ahead and tap it" ->
                ExplainControlCommand.TAP_IT_FOR_ME
            "yes", "yes that one", "yeah", "yep", "that one", "correct" ->
                ExplainControlCommand.YES_THAT_ONE
            "no", "not that", "not that one", "nope", "wrong one" ->
                ExplainControlCommand.NO_NOT_THAT
            else -> null
        }
    }

    fun isFinalConfirmOrDestructiveStep(stepLabel: String, taskName: String = ""): Boolean {
        val combined = "$stepLabel $taskName".lowercase(Locale.US)
        return destructiveKeywords.any { kw -> combined.contains(kw) }
    }

    /**
     * Built-in fast, accurate step templates for the most common tasks across WhatsApp & social apps.
     * Falls back to AI planning for any other app/task.
     */
    fun buildOfflineTaskGuideSteps(
        taskDescription: String,
        appHint: String?,
        activePackage: String = ""
    ): List<ExplainDoStep>? {
        val task = taskDescription.lowercase(Locale.US)
        val app = (appHint ?: activePackage).lowercase(Locale.US)
        val isWhatsApp = app.contains("whatsapp") || app.isBlank()

        return when {
            isWhatsApp && task.contains("block") -> listOf(
                ExplainDoStep(
                    stepTitle = "Tap Chat Info",
                    targetCandidates = listOf("conversation_contact_name", "Chat info", "Contact info", "More options"),
                    spokenInstruction = "Tap the contact name at the top to open Chat Info.",
                    useChatHeaderTitle = true
                ),
                ExplainDoStep(
                    stepTitle = "Tap Block",
                    targetCandidates = listOf("Block", "block_button"),
                    spokenInstruction = "Scroll down if needed and tap Block.",
                    scrollIfMissing = true
                ),
                ExplainDoStep(
                    stepTitle = "Tap BLOCK here to block",
                    targetCandidates = listOf("Block", "BLOCK", "Yes, block", "Report and block"),
                    spokenInstruction = "Last step: tap Block here to confirm. I will not tap it for you.",
                    isLastStep = true,
                    scrollIfMissing = false
                )
            )
            isWhatsApp && (task.contains("mute")) -> listOf(
                ExplainDoStep(
                    stepTitle = "Tap Group / Chat Info",
                    targetCandidates = listOf("conversation_contact_name", "Group info", "Contact info"),
                    spokenInstruction = "Tap the chat name at the top to open info.",
                    useChatHeaderTitle = true
                ),
                ExplainDoStep(
                    stepTitle = "Tap Notifications / Mute",
                    targetCandidates = listOf("Notifications", "Mute notifications", "Mute"),
                    spokenInstruction = "Tap Notifications or Mute to open mute settings.",
                    scrollIfMissing = true
                ),
                ExplainDoStep(
                    stepTitle = "Confirm Mute",
                    targetCandidates = listOf("Always", "OK", "Mute", "Mute notifications"),
                    spokenInstruction = "Last step: pick your mute option and confirm. I will not tap it for you.",
                    isLastStep = true,
                    scrollIfMissing = false
                )
            )
            isWhatsApp && task.contains("wallpaper") -> listOf(
                ExplainDoStep(
                    stepTitle = "Tap More options",
                    targetCandidates = listOf("More options", "menuitem_overflow"),
                    spokenInstruction = "Tap the three dots menu at the top right."
                ),
                ExplainDoStep(
                    stepTitle = "Tap Wallpaper",
                    targetCandidates = listOf("Wallpaper", "Chat theme", "Theme"),
                    spokenInstruction = "Tap Wallpaper in the menu."
                ),
                ExplainDoStep(
                    stepTitle = "Tap Change Wallpaper",
                    targetCandidates = listOf("Change", "Set wallpaper", "Wallpaper"),
                    spokenInstruction = "Last step: choose your wallpaper here. I will not change it for you.",
                    isLastStep = true
                )
            )
            task.contains("2fa") || task.contains("two step") || task.contains("two-step") || task.contains("two factor") -> listOf(
                ExplainDoStep(
                    stepTitle = "Tap More options",
                    targetCandidates = listOf("More options", "Settings", "Menu"),
                    spokenInstruction = "Open the menu or Settings."
                ),
                ExplainDoStep(
                    stepTitle = "Tap Settings",
                    targetCandidates = listOf("Settings", "Privacy"),
                    spokenInstruction = "Tap Settings."
                ),
                ExplainDoStep(
                    stepTitle = "Tap Account / Security",
                    targetCandidates = listOf("Account", "Security", "Password and security"),
                    spokenInstruction = "Tap Account or Security."
                ),
                ExplainDoStep(
                    stepTitle = "Tap Two-step verification",
                    targetCandidates = listOf("Two-step verification", "Two-factor authentication", "2FA"),
                    spokenInstruction = "Tap Two-step verification."
                ),
                ExplainDoStep(
                    stepTitle = "Tap Turn on",
                    targetCandidates = listOf("Turn on", "Enable", "Get started"),
                    spokenInstruction = "Last step: tap Turn on to set up 2FA. I will not tap it for you.",
                    isLastStep = true
                )
            )
            task.contains("post") && (task.contains("story") || task.contains("status")) -> listOf(
                ExplainDoStep(
                    stepTitle = "Tap Updates / Story",
                    targetCandidates = listOf("Updates", "Status", "Your story", "Add story", "Create"),
                    spokenInstruction = "Tap Updates or Your Story."
                ),
                ExplainDoStep(
                    stepTitle = "Tap Add / Camera",
                    targetCandidates = listOf("Add status", "My status", "Camera", "Add", "Create"),
                    spokenInstruction = "Tap the camera or Add button to create your story."
                ),
                ExplainDoStep(
                    stepTitle = "Tap Post / Send",
                    targetCandidates = listOf("Send", "Post", "Share", "Your story"),
                    spokenInstruction = "Last step: tap Post or Send when ready. I will not post it for you.",
                    isLastStep = true,
                    scrollIfMissing = false
                )
            )
            else -> null
        }
    }

    fun formatStepLabel(stepNumber: Int, totalSteps: Int, stepTitle: String, isLastStep: Boolean): String {
        return if (isLastStep) {
            "Last Step: $stepTitle. I will NOT tap it for you."
        } else {
            "Step $stepNumber/$totalSteps: $stepTitle"
        }
    }
}
