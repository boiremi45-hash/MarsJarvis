package com.example.system

import android.content.Context
import com.example.ai.ScreenSuggestionOption
import com.example.ai.UniversalPlanStep
import com.example.ai.UniversalVerb
import com.example.ai.VisionLocator
import com.example.voice.PhoneDialHelper
import kotlinx.coroutines.delay

data class HybridStepExecutionResult(
    val success: Boolean,
    val message: String,
    val methodUsed: String,
    val createdNoteText: String? = null,
    val createdTaskTitle: String? = null,
    val recoveryPrompt: String? = null,
    val suggestions: List<ScreenSuggestionOption> = emptyList(),
    val capturedScreenSummary: String = ""
)

class UniversalStepExecutor(
    private val context: Context,
    private val deviceExecutor: DeviceControlExecutor,
    private val visionLocator: VisionLocator
) {

    suspend fun executeStep(
        step: UniversalPlanStep,
        workingTrace: List<String> = emptyList()
    ): HybridStepExecutionResult {
        val accService = JarvisSystemBridge.getAccessibilityService()
        val target = step.target.trim()
        val value = step.value.trim()
        val traceSummary = workingTrace.joinToString("\n")

        val outcome = when (step.verb) {
            UniversalVerb.OPEN -> {
                val lowerTarget = target.lowercase()
                val ordinal = PhoneDialHelper.parseOrdinalPosition(target)
                when {
                    lowerTarget == "camera" -> {
                        val out = deviceExecutor.openCamera(false)
                        HybridStepExecutionResult(out.success, out.message, "SYSTEM_INTENT")
                    }
                    lowerTarget in listOf("wifi", "wi-fi", "bluetooth", "display", "sound", "battery", "location", "accessibility", "notifications") -> {
                        val out = deviceExecutor.openSystemSettings(lowerTarget)
                        HybridStepExecutionResult(out.success, out.message, "SETTINGS_PANEL")
                    }
                    ordinal != null -> {
                        executePositionalTap(
                            ordinal = ordinal,
                            targetDescription = target,
                            actionVerb = "OPEN",
                            accService = accService,
                            traceSummary = traceSummary
                        )
                    }
                    else -> {
                        val appOutcome = deviceExecutor.openAppByName(target)
                        if (appOutcome.success) {
                            val settled = waitForAppLaunchReady(target, accService)
                            HybridStepExecutionResult(
                                success = true,
                                message = if (settled) {
                                    "${appOutcome.message} App loaded and ready."
                                } else {
                                    appOutcome.message
                                },
                                methodUsed = "APP_LAUNCHER"
                            )
                        } else {
                            // Might be an in-app item/video/result ("open it", "open Davido channel")
                            executeHybridTap(target, "OPEN", accService, traceSummary)
                        }
                    }
                }
            }

            UniversalVerb.CLOSE -> {
                if (accService != null) {
                    accService.runGlobalNavigation("home")
                    HybridStepExecutionResult(true, "Closed the active view and returned Home.", "ACCESSIBILITY_GLOBAL")
                } else {
                    HybridStepExecutionResult(
                        success = false,
                        message = "Accessibility service is needed to close an external app.",
                        methodUsed = "NONE",
                        recoveryPrompt = "Accessibility is not enabled to close ${target.ifBlank { "this app" }}. Would you like me to try again or skip?"
                    )
                }
            }

            UniversalVerb.HOME -> {
                if (accService != null && accService.runGlobalNavigation("home")) {
                    delay(450L)
                    HybridStepExecutionResult(true, "Returned to the Home screen.", "ACCESSIBILITY_GLOBAL")
                } else {
                    HybridStepExecutionResult(
                        false,
                        "Enable Accessibility Bridge to navigate Home.",
                        "NONE",
                        recoveryPrompt = "I cannot press Home without Accessibility enabled. Would you like me to try again or skip?"
                    )
                }
            }

            UniversalVerb.BACK -> {
                if (accService != null && accService.runGlobalNavigation("back")) {
                    delay(400L)
                    HybridStepExecutionResult(true, "Navigated back.", "ACCESSIBILITY_GLOBAL")
                } else {
                    HybridStepExecutionResult(
                        false,
                        "Enable Accessibility Bridge to navigate back.",
                        "NONE",
                        recoveryPrompt = "I cannot navigate back without Accessibility enabled. Would you like me to try again or skip?"
                    )
                }
            }

            UniversalVerb.LOCK -> {
                if (accService != null && accService.runGlobalNavigation("lock_screen")) {
                    HybridStepExecutionResult(true, "Locked the device screen.", "ACCESSIBILITY_GLOBAL")
                } else {
                    HybridStepExecutionResult(
                        false,
                        "Lock screen requires Accessibility Bridge (Android 9+).",
                        "NONE",
                        recoveryPrompt = "I could not lock the device right now. Would you like me to try again or skip?"
                    )
                }
            }

            UniversalVerb.SCREENSHOT -> {
                val bmp = visionLocator.captureCurrentScreen()
                if (bmp != null) {
                    HybridStepExecutionResult(true, "Captured live screenshot (${bmp.width}x${bmp.height}).", "VISION_CAPTURE")
                } else if (accService != null && accService.runGlobalNavigation("screenshot")) {
                    HybridStepExecutionResult(true, "Triggered system screenshot.", "ACCESSIBILITY_GLOBAL")
                } else {
                    HybridStepExecutionResult(
                        false,
                        "Screenshot capture failed. Please grant Screen Vision or Accessibility.",
                        "NONE",
                        recoveryPrompt = "I could not capture the screen. Would you like me to try again or skip?"
                    )
                }
            }

            UniversalVerb.SCROLL_DOWN, UniversalVerb.SCROLL_UP,
            UniversalVerb.SCROLL_LEFT, UniversalVerb.SCROLL_RIGHT, UniversalVerb.SWIPE -> {
                val dir = when (step.verb) {
                    UniversalVerb.SCROLL_UP -> "up"
                    UniversalVerb.SCROLL_LEFT -> "left"
                    UniversalVerb.SCROLL_RIGHT -> "right"
                    UniversalVerb.SWIPE -> when {
                        target.contains("left", true) -> "left"
                        target.contains("right", true) -> "right"
                        target.contains("up", true) -> "up"
                        else -> "down"
                    }
                    else -> "down"
                }
                if (accService != null && accService.swipeDirection(dir)) {
                    delay(550L)
                    HybridStepExecutionResult(true, "Scrolled $dir.", "ACCESSIBILITY_GESTURE")
                } else if (accService != null && accService.scrollScreen(dir == "down" || dir == "right")) {
                    delay(550L)
                    HybridStepExecutionResult(true, "Scrolled $dir.", "ACCESSIBILITY_NODE")
                } else {
                    HybridStepExecutionResult(
                        false,
                        "Scrolling $dir requires Accessibility Bridge.",
                        "NONE",
                        recoveryPrompt = "I could not scroll $dir. Would you like me to try again or skip?"
                    )
                }
            }

            UniversalVerb.TURN_ON, UniversalVerb.TURN_OFF -> {
                val isOn = step.verb == UniversalVerb.TURN_ON
                val mode = if (isOn) "on" else "off"
                val lowerTarget = target.lowercase()
                when {
                    lowerTarget.contains("flash") || lowerTarget.contains("torch") -> {
                        val out = deviceExecutor.setFlashlight(mode)
                        HybridStepExecutionResult(out.success, out.message, "HARDWARE_TORCH")
                    }
                    lowerTarget in listOf("wifi", "wi-fi", "bluetooth", "location", "gps", "battery", "sound", "display") -> {
                        val toggledOnScreen = accService?.clickNodeByTarget(target) == true
                        if (toggledOnScreen) {
                            HybridStepExecutionResult(true, "Toggled $target $mode on screen.", "ACCESSIBILITY_NODE")
                        } else {
                            val out = deviceExecutor.openSystemSettings(lowerTarget)
                            HybridStepExecutionResult(out.success, "${out.message} You can tap the switch to turn it $mode.", "SETTINGS_PANEL")
                        }
                    }
                    else -> executeHybridTap(target.ifBlank { mode }, step.verb.name, accService, traceSummary)
                }
            }

            UniversalVerb.INCREASE, UniversalVerb.DECREASE -> {
                val dir = if (step.verb == UniversalVerb.INCREASE) "up" else "down"
                val lowerTarget = target.lowercase()
                if (lowerTarget.contains("volume") || lowerTarget.contains("sound") || lowerTarget.isBlank()) {
                    val stream = when {
                        lowerTarget.contains("ring") -> "ring"
                        lowerTarget.contains("alarm") -> "alarm"
                        else -> "media"
                    }
                    val pct = value.filter { it.isDigit() }.toIntOrNull()
                    val out = deviceExecutor.adjustVolume(stream, pct, if (pct == null) dir else null)
                    HybridStepExecutionResult(out.success, out.message, "AUDIO_MANAGER")
                } else if (lowerTarget.contains("bright")) {
                    val out = deviceExecutor.openSystemSettings("display")
                    HybridStepExecutionResult(out.success, out.message, "SETTINGS_PANEL")
                } else {
                    executeHybridTap(target, step.verb.name, accService, traceSummary)
                }
            }

            UniversalVerb.PAUSE, UniversalVerb.NEXT, UniversalVerb.PREVIOUS -> {
                if (target.isBlank() || target.equals("music", true) || target.equals("video", true) || target.equals("media", true)) {
                    val cmd = when (step.verb) {
                        UniversalVerb.PAUSE -> "pause"
                        UniversalVerb.NEXT -> "next"
                        else -> "previous"
                    }
                    val out = deviceExecutor.controlMedia(cmd)
                    HybridStepExecutionResult(out.success, out.message, "MEDIA_KEY")
                } else {
                    executeHybridTap(target, step.verb.name, accService, traceSummary)
                }
            }

            UniversalVerb.PLAY -> {
                val ordinal = PhoneDialHelper.parseOrdinalPosition(target)
                when {
                    target.isBlank() || target.equals("music", true) || target.equals("media", true) -> {
                        val out = deviceExecutor.controlMedia("play")
                        HybridStepExecutionResult(out.success, out.message, "MEDIA_KEY")
                    }
                    ordinal != null -> {
                        executePositionalTap(
                            ordinal = ordinal,
                            targetDescription = target,
                            actionVerb = "PLAY",
                            accService = accService,
                            traceSummary = traceSummary
                        )
                    }
                    else -> {
                        executeHybridTap(target, "PLAY", accService, traceSummary)
                    }
                }
            }

            UniversalVerb.SEARCH -> {
                val query = value.ifBlank { target }
                if (accService == null) {
                    val out = deviceExecutor.webSearch(query)
                    HybridStepExecutionResult(out.success, out.message, "WEB_SEARCH_INTENT")
                } else {
                    executeInAppSearchAndAwaitLoad(query, accService, traceSummary)
                }
            }

            UniversalVerb.TYPE -> {
                val textToType = value.ifBlank { target }
                if (accService != null) {
                    if (target.isNotBlank() && value.isNotBlank()) {
                        if (!accService.clickNodeByTarget(target)) {
                            val visionHit = visionLocator.findElementOnScreen(target, "TYPE", traceSummary)
                            if (visionHit.found) {
                                accService.tapAtCoordinates(visionHit.xPx.toFloat(), visionHit.yPx.toFloat())
                                delay(350L)
                            }
                        }
                    }
                    val ok = accService.typeIntoField(textToType, target.takeIf { value.isNotBlank() })
                    if (ok) {
                        HybridStepExecutionResult(true, "Typed \"$textToType\".", "ACCESSIBILITY_TYPE")
                    } else {
                        val options = visionLocator.extractScreenOptions(5)
                        HybridStepExecutionResult(
                            success = false,
                            message = "No active text input field was found.",
                            methodUsed = "NONE",
                            recoveryPrompt = "I could not find where to type \"$textToType\". Would you like me to try again or skip?",
                            suggestions = options
                        )
                    }
                } else {
                    HybridStepExecutionResult(
                        false,
                        "Accessibility Bridge is required to type into external apps.",
                        "NONE",
                        recoveryPrompt = "Accessibility is not enabled to type \"$textToType\". Would you like me to try again or skip?"
                    )
                }
            }

            UniversalVerb.SEND -> {
                if (value.isNotBlank() && accService != null) {
                    accService.typeIntoField(value, "message")
                    delay(350L)
                }
                val tapped = executeHybridTap(target.ifBlank { "Send" }, "SEND", accService, traceSummary)
                if (tapped.success) {
                    tapped
                } else if (target.isNotBlank() && value.isNotBlank()) {
                    val out = deviceExecutor.composeSms(target, value)
                    HybridStepExecutionResult(out.success, out.message, "SMS_INTENT")
                } else {
                    tapped
                }
            }

            UniversalVerb.CALL -> {
                val out = deviceExecutor.callOrDialTarget(target, preferDirectCall = true)
                HybridStepExecutionResult(
                    success = out.success,
                    message = out.message,
                    methodUsed = "CALL_CONTACT_OR_DIAL",
                    recoveryPrompt = if (!out.success) out.message else null
                )
            }

            UniversalVerb.MESSAGE -> {
                val out = deviceExecutor.composeSms(target, value)
                HybridStepExecutionResult(out.success, out.message, "SMS_INTENT")
            }

            UniversalVerb.SET_ALARM -> {
                val parts = value.split(":")
                val hour = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 7
                val min = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
                val out = deviceExecutor.setAlarm(hour, min, target)
                HybridStepExecutionResult(out.success, out.message, "ALARM_INTENT")
            }

            UniversalVerb.SET_TIMER -> {
                val secs = value.filter { it.isDigit() }.toIntOrNull() ?: 60
                val out = deviceExecutor.setTimer(secs, target)
                HybridStepExecutionResult(out.success, out.message, "TIMER_INTENT")
            }

            UniversalVerb.WEB_SEARCH -> {
                val out = deviceExecutor.webSearch(target.ifBlank { value })
                HybridStepExecutionResult(out.success, out.message, "WEB_SEARCH_INTENT")
            }

            UniversalVerb.NAVIGATE_MAPS -> {
                val out = deviceExecutor.openMaps(target, navigate = true)
                HybridStepExecutionResult(out.success, out.message, "MAPS_INTENT")
            }

            UniversalVerb.CREATE_NOTE -> {
                val text = value.ifBlank { target }
                HybridStepExecutionResult(
                    success = true,
                    message = "Saved note: $text",
                    methodUsed = "MEMORY_NOTE",
                    createdNoteText = text
                )
            }

            UniversalVerb.ADD_TASK -> {
                val title = target.ifBlank { value }
                HybridStepExecutionResult(
                    success = true,
                    message = "Added task: $title",
                    methodUsed = "MEMORY_TASK",
                    createdTaskTitle = title
                )
            }

            UniversalVerb.DELETE -> {
                if (isUninstallStep(step)) {
                    val appTarget = target.ifBlank { step.description }
                    val out = deviceExecutor.uninstallApp(appTarget)
                    if (!out.success) {
                        HybridStepExecutionResult(
                            success = false,
                            message = out.message,
                            methodUsed = "NONE",
                            recoveryPrompt = "${out.message} Would you like me to try again or skip?"
                        )
                    } else {
                        if (accService != null) {
                            delay(900L)
                            accService.clickNodeByTarget("Uninstall") ||
                                accService.clickNodeByTarget("OK")
                        }
                        HybridStepExecutionResult(true, out.message, "UNINSTALL_INTENT")
                    }
                } else {
                    val semanticTarget = target.ifBlank { "Delete" }
                    val tapResult = executeHybridTap(semanticTarget, "DELETE", accService, traceSummary)
                    if (tapResult.success && accService != null) {
                        delay(550L)
                        val postTapLines = accService.collectVisibleTextTree(16)
                            .joinToString(" ")
                            .lowercase()
                        if (postTapLines.contains("delete for me") ||
                            postTapLines.contains("delete message") ||
                            postTapLines.contains("move to trash") ||
                            postTapLines.contains("permanently delete") ||
                            postTapLines.contains("delete this")
                        ) {
                            accService.clickNodeByTarget("Delete for me") ||
                                accService.clickNodeByTarget("Move to trash") ||
                                accService.clickNodeByTarget("Delete") ||
                                accService.clickNodeByTarget("Remove")
                        }
                    }
                    tapResult
                }
            }

            UniversalVerb.GO_TO, UniversalVerb.TAP, UniversalVerb.CLICK, UniversalVerb.PRESS,
            UniversalVerb.LIKE, UniversalVerb.FOLLOW, UniversalVerb.POST, UniversalVerb.COMMENT,
            UniversalVerb.SHARE, UniversalVerb.SAVE, UniversalVerb.PAY -> {
                val ordinal = PhoneDialHelper.parseOrdinalPosition(target)
                val semanticTarget = when {
                    target.isNotBlank() -> target
                    else -> step.verb.name.lowercase().replace('_', ' ')
                }
                if ((step.verb == UniversalVerb.COMMENT || step.verb == UniversalVerb.POST) &&
                    value.isNotBlank() && accService != null
                ) {
                    accService.typeIntoField(value, null)
                    delay(250L)
                }
                if (ordinal != null && step.verb in setOf(UniversalVerb.TAP, UniversalVerb.CLICK, UniversalVerb.PRESS, UniversalVerb.GO_TO)) {
                    executePositionalTap(ordinal, semanticTarget, step.verb.name, accService, traceSummary)
                } else {
                    executeHybridTap(semanticTarget, step.verb.name, accService, traceSummary)
                }
            }
        }

        val snapshotLines = accService?.collectVisibleTextTree(20).orEmpty()
        val capturedSummary = snapshotLines.take(5).joinToString(" | ")
        return outcome.copy(capturedScreenSummary = capturedSummary)
    }

    /**
     * Waits up to 4.2s for a newly launched app to come into foreground and finish initial UI loading.
     */
    private suspend fun waitForAppLaunchReady(
        appName: String,
        accService: JarvisAccessibilityService?
    ): Boolean {
        if (accService == null) {
            delay(1_100L)
            return false
        }
        val expectedLower = appName.lowercase().trim()
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < 4_200L) {
            val activePkg = JarvisSystemBridge.activeScreenPackage.value.lowercase()
            val lines = accService.collectVisibleTextTree(12)
            val leftJarvis = activePkg.isNotBlank() && activePkg != context.packageName
            val isLoading = accService.hasLoadingIndicator()
            val pkgMatches = activePkg.contains(expectedLower.replace(" ", ""))
            if ((leftJarvis || pkgMatches) && lines.size >= 3 && !isLoading) {
                delay(350L)
                return true
            }
            delay(350L)
        }
        return false
    }

    /**
     * Searches inside the active app, actually submits via IME Enter / Search / Autocomplete,
     * and waits until loading indicators clear and search results appear.
     */
    private suspend fun executeInAppSearchAndAwaitLoad(
        query: String,
        accService: JarvisAccessibilityService,
        traceSummary: String
    ): HybridStepExecutionResult {
        waitForContentReady(accService, timeoutMs = 2_000L)

        // Focus search bar or tap search icon if no editable field is currently open
        var typed = accService.typeIntoField(query, "search")
        if (!typed) {
            val focusedByNode = accService.clickNodeByTarget("Search") ||
                accService.clickNodeByTarget("Find")
            if (!focusedByNode) {
                val visionHit = visionLocator.findElementOnScreen(
                    "Search icon, magnifying glass, or search bar",
                    "SEARCH",
                    traceSummary
                )
                if (visionHit.found) {
                    accService.tapAtCoordinates(visionHit.xPx.toFloat(), visionHit.yPx.toFloat())
                }
            }

            // Wait up to 2.2s for editable search field to appear
            val waitStart = System.currentTimeMillis()
            while (System.currentTimeMillis() - waitStart < 2_200L) {
                delay(280L)
                typed = accService.typeIntoField(query, "search") ||
                    accService.typeIntoFocusedField(query)
                if (typed) break
            }
        }

        if (!typed) {
            val options = visionLocator.extractScreenOptions(5)
            return HybridStepExecutionResult(
                success = false,
                message = "Could not locate an editable search field for \"$query\".",
                methodUsed = "NONE",
                recoveryPrompt = if (options.isNotEmpty()) {
                    "I could not find the search bar for \"$query\". I can see ${options.size} options on screen. Which one did you mean?"
                } else {
                    "I could not find the search bar for \"$query\". Would you like me to try again or skip?"
                },
                suggestions = options
            )
        }

        delay(300L)
        val submitted = accService.submitImeOrSearchAction()
        if (!submitted) {
            accService.clickFirstSearchSuggestion(query)
        }

        // Wait until results finish loading (handles slow network/video buffering)
        val loadedCount = waitForSearchResultsLoaded(query, accService)
        visionLocator.captureCurrentScreen()
        return HybridStepExecutionResult(
            success = true,
            message = if (loadedCount > 0) {
                "Searched for \"$query\" and loaded $loadedCount results."
            } else {
                "Searched for \"$query\"."
            },
            methodUsed = "HYBRID_SEARCH_LOADED"
        )
    }

    private suspend fun waitForSearchResultsLoaded(
        query: String,
        accService: JarvisAccessibilityService
    ): Int {
        val start = System.currentTimeMillis()
        var tappedSuggestionFallback = false
        while (System.currentTimeMillis() - start < 4_600L) {
            delay(400L)
            val loading = accService.hasLoadingIndicator()
            val items = accService.collectOrderedContentItems(8)
            if (!loading && items.size >= 2) {
                delay(250L)
                return items.size
            }
            // If after 1.6s no results appeared (likely still sitting on search suggestion dropdown), tap first suggestion
            if (!tappedSuggestionFallback && System.currentTimeMillis() - start > 1_600L && items.isEmpty()) {
                tappedSuggestionFallback = true
                accService.clickFirstSearchSuggestion(query)
            }
        }
        return accService.collectOrderedContentItems(8).size
    }

    private suspend fun waitForContentReady(
        accService: JarvisAccessibilityService,
        timeoutMs: Long = 4_200L
    ) {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            val loading = accService.hasLoadingIndicator()
            val items = accService.collectOrderedContentItems(6)
            if (!loading && items.isNotEmpty()) {
                return
            }
            delay(380L)
        }
    }

    /**
     * Resolves positional selection such as "first video", "play the second video", "3rd result":
     * waits while results/video list are loading, inspects ordered Accessibility cards,
     * and falls back cleanly to Gemini/OpenRouter Vision with full working memory trace.
     */
    private suspend fun executePositionalTap(
        ordinal: Int,
        targetDescription: String,
        actionVerb: String,
        accService: JarvisAccessibilityService?,
        traceSummary: String
    ): HybridStepExecutionResult {
        if (accService == null) {
            return HybridStepExecutionResult(
                success = false,
                message = "Accessibility Bridge is not enabled to select \"$targetDescription\".",
                methodUsed = "NONE",
                recoveryPrompt = "Accessibility is not enabled to tap \"$targetDescription\". Enable it in Settings or skip?"
            )
        }

        // Wait up to 4.5s if the screen is still loading results or thumbnails
        waitForContentReady(accService, timeoutMs = 4_500L)

        // If user asked for a position > visible items, scroll down once to reveal more items
        var orderedItems = accService.collectOrderedContentItems(maxItems = 10)
        if (orderedItems.size < ordinal) {
            accService.swipeDirection("down")
            delay(750L)
            waitForContentReady(accService, timeoutMs = 2_000L)
            orderedItems = accService.collectOrderedContentItems(maxItems = 10)
        }

        val pickedNode = orderedItems.getOrNull(ordinal - 1)
        if (pickedNode != null) {
            val tapped = accService.tapAtCoordinates(
                pickedNode.centerX.toFloat(),
                pickedNode.centerY.toFloat()
            ) || accService.clickNodeByTarget(pickedNode.label)
            if (tapped) {
                delay(750L)
                visionLocator.captureCurrentScreen()
                return HybridStepExecutionResult(
                    success = true,
                    message = "Selected item #$ordinal: \"${pickedNode.label}\".",
                    methodUsed = "POSITIONAL_ACCESSIBILITY_CARD"
                )
            }
        }

        // Vision fallback with full working memory context & explicit ordinal instructions
        val activePkg = JarvisSystemBridge.activeScreenPackage.value
        val visionHit = visionLocator.findPositionalElementOnScreen(
            ordinal = ordinal,
            itemDescription = targetDescription,
            activePackage = activePkg,
            executionTrace = traceSummary
        )
        if (visionHit.found) {
            val tapped = accService.tapAtCoordinates(visionHit.xPx.toFloat(), visionHit.yPx.toFloat())
            if (tapped) {
                delay(750L)
                return HybridStepExecutionResult(
                    success = true,
                    message = "Vision selected #$ordinal (${visionHit.labelSeen}) at (${visionHit.xPx}, ${visionHit.yPx}).",
                    methodUsed = "POSITIONAL_VISION_TAP"
                )
            }
        }

        val options = visionLocator.extractScreenOptions(5)
        return HybridStepExecutionResult(
            success = false,
            message = "Could not locate $targetDescription on screen yet.",
            methodUsed = "POSITIONAL_FAILED",
            recoveryPrompt = if (options.isNotEmpty()) {
                "The list may still be loading or I could not locate \"$targetDescription\". I can see ${options.size} items on screen. Which one did you mean?"
            } else {
                "I could not locate \"$targetDescription\". Would you like me to try again or skip?"
            },
            suggestions = options
        )
    }

    private fun isUninstallStep(step: UniversalPlanStep): Boolean {
        val combined = "${step.target} ${step.value} ${step.description}".lowercase()
        return combined.contains("uninstall") || step.value.equals("uninstall", ignoreCase = true)
    }

    private suspend fun executeHybridTap(
        targetDescription: String,
        actionVerb: String,
        accService: JarvisAccessibilityService?,
        traceSummary: String
    ): HybridStepExecutionResult {
        if (accService == null) {
            return HybridStepExecutionResult(
                success = false,
                message = "Accessibility Bridge is not enabled for \"$targetDescription\".",
                methodUsed = "NONE",
                recoveryPrompt = "Accessibility is not enabled to tap \"$targetDescription\". Enable it in Settings or skip?"
            )
        }

        waitForContentReady(accService, timeoutMs = 2_000L)

        val startMs = System.currentTimeMillis()
        val firstTry = tryNodeThenVisionTap(targetDescription, actionVerb, accService, traceSummary)
        if (firstTry != null) return firstTry

        // Scroll down once and retry if within 5s window
        if (System.currentTimeMillis() - startMs < 5_000L) {
            accService.swipeDirection("down")
            delay(700L)
            val secondTry = tryNodeThenVisionTap(targetDescription, actionVerb, accService, traceSummary)
            if (secondTry != null) {
                return secondTry.copy(message = "${secondTry.message} (after scrolling)")
            }
        }

        // Smart Suggestions: scan visible interactive buttons/options
        val options = visionLocator.extractScreenOptions(5)
        val prompt = if (options.isNotEmpty()) {
            "I could not locate \"$targetDescription\". I can see ${options.size} options on screen. Which one did you mean?"
        } else {
            "I could not locate the \"$targetDescription\" button. Would you like me to try again or skip?"
        }

        return HybridStepExecutionResult(
            success = false,
            message = "Could not locate \"$targetDescription\" via Accessibility or Vision.",
            methodUsed = "HYBRID_FAILED",
            recoveryPrompt = prompt,
            suggestions = options
        )
    }

    private suspend fun tryNodeThenVisionTap(
        targetDescription: String,
        actionVerb: String,
        accService: JarvisAccessibilityService,
        traceSummary: String
    ): HybridStepExecutionResult? {
        if (accService.clickNodeByTarget(targetDescription)) {
            delay(500L)
            return HybridStepExecutionResult(
                success = true,
                message = "Tapped \"$targetDescription\" via Accessibility Node.",
                methodUsed = "ACCESSIBILITY_NODE"
            )
        }

        val visionHit = visionLocator.findElementOnScreen(targetDescription, actionVerb, traceSummary)
        if (visionHit.found) {
            val tapped = accService.tapAtCoordinates(
                visionHit.xPx.toFloat(),
                visionHit.yPx.toFloat()
            )
            if (tapped) {
                delay(550L)
                return HybridStepExecutionResult(
                    success = true,
                    message = "Vision tapped ${visionHit.labelSeen} at (${visionHit.xPx}, ${visionHit.yPx}).",
                    methodUsed = "GEMINI_VISION_TAP"
                )
            }
        }
        return null
    }
}
