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
    val capturedScreenSummary: String = "",
    val needsLoadingRetry: Boolean = false,
    val targetAppHint: String = ""
)

class UniversalStepExecutor(
    private val context: Context,
    private val deviceExecutor: DeviceControlExecutor,
    private val visionLocator: VisionLocator
) {
    @Volatile
    var showMousePointerProvider: () -> Boolean = { true }

    private suspend fun emitExactTapRipple(x: Float, y: Float) {
        if (!showMousePointerProvider()) return
        // Hide fake cursor arrow during real taps; show ripple strictly at the exact tapped center
        JarvisSystemBridge.emitVisualGuide(
            VisualGuideCommand.MoveAndTap(x = x, y = y, showPointer = false)
        )
    }

    private suspend fun tapResolvedNodeWithCalibration(
        accService: JarvisAccessibilityService,
        resolved: JarvisAccessibilityService.ResolvedScreenNode
    ): Boolean {
        emitExactTapRipple(resolved.bounds.exactCenterX(), resolved.bounds.exactCenterY())
        return accService.tapNodeByRealBounds(resolved)
    }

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
                    val hint = target.takeIf { value.isNotBlank() }.orEmpty()
                    waitForTargetOrContentReady(hint, accService)
                    var typedOk = false
                    for (attempt in 0..TaskCheckpointHelper.MAX_STEP_RETRIES) {
                        if (hint.isNotBlank()) {
                            val hintNode = accService.findBestVisibleNodeByTarget(hint)
                            val focused = if (hintNode != null) {
                                tapResolvedNodeWithCalibration(accService, hintNode)
                            } else {
                                false
                            }
                            if (!focused && (attempt == 0 || attempt == 3)) {
                                val visionHit = visionLocator.findElementOnScreen(hint, "TYPE", traceSummary)
                                if (visionHit.found) {
                                    emitExactTapRipple(visionHit.xPx.toFloat(), visionHit.yPx.toFloat())
                                    accService.tapAtCoordinates(visionHit.xPx.toFloat(), visionHit.yPx.toFloat())
                                    delay(350L)
                                }
                            }
                        }
                        if (accService.typeIntoField(textToType, hint.takeIf { it.isNotBlank() })) {
                            typedOk = true
                            break
                        }
                        if (attempt < TaskCheckpointHelper.MAX_STEP_RETRIES) {
                            delay(TaskCheckpointHelper.RETRY_DELAY_MS)
                        }
                    }
                    if (!typedOk) {
                        runLoadingFallbackGestures(accService)
                        if (hint.isNotBlank()) accService.clickNodeByTarget(hint)
                        typedOk = accService.typeIntoField(textToType, hint.takeIf { it.isNotBlank() })
                    }
                    if (typedOk) {
                        HybridStepExecutionResult(true, "Typed \"$textToType\".", "ACCESSIBILITY_TYPE")
                    } else {
                        loadingRetryResult(hint.ifBlank { "text field" })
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
                } else if (!tapped.needsLoadingRetry && target.isNotBlank() && value.isNotBlank()) {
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

    private fun friendlyActiveAppName(fallback: String = ""): String {
        if (fallback.isNotBlank()) return fallback.trim()
        val pkg = JarvisSystemBridge.activeScreenPackage.value.trim()
        if (pkg.isBlank() || pkg == context.packageName) return "The app"
        return runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString().trim()
        }.getOrNull().orEmpty().ifBlank { "The app" }
    }

    private fun loadingRetryResult(targetDescription: String, appHint: String = ""): HybridStepExecutionResult {
        return HybridStepExecutionResult(
            success = false,
            message = "Waiting for $targetDescription to load.",
            methodUsed = "LOADING_RETRY",
            recoveryPrompt = null,
            suggestions = emptyList(),
            needsLoadingRetry = true,
            targetAppHint = friendlyActiveAppName(appHint)
        )
    }

    private suspend fun runLoadingFallbackGestures(accService: JarvisAccessibilityService) {
        accService.scrollDownSmall()
        delay(600L)
        accService.tapScreenCenter()
        delay(TaskCheckpointHelper.FALLBACK_EXTRA_WAIT_MS)
    }

    /**
     * Waits up to 10s (polling every 500ms) for a newly launched app to enter the foreground
     * and finish its initial loading screen.
     */
    private suspend fun waitForAppLaunchReady(
        appName: String,
        accService: JarvisAccessibilityService?
    ): Boolean {
        if (accService == null) {
            delay(1_200L)
            return false
        }
        val expectedLower = appName.lowercase().trim()
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < TaskCheckpointHelper.LOAD_POLL_TIMEOUT_MS) {
            val activePkg = JarvisSystemBridge.activeScreenPackage.value.lowercase()
            val lines = accService.collectVisibleTextTree(12)
            val leftJarvis = activePkg.isNotBlank() && activePkg != context.packageName
            val isLoading = accService.hasLoadingIndicator()
            val pkgMatches = expectedLower.isNotBlank() && activePkg.contains(expectedLower.replace(" ", ""))
            if ((leftJarvis || pkgMatches) && lines.size >= 3 && !isLoading) {
                delay(400L)
                return true
            }
            delay(TaskCheckpointHelper.LOAD_POLL_INTERVAL_MS)
        }
        return false
    }

    /**
     * Polls the screen every 500ms for up to 10 seconds until [target] appears in the node tree
     * (or until loading clears when [target] is blank).
     */
    private suspend fun waitForTargetOrContentReady(
        target: String,
        accService: JarvisAccessibilityService,
        timeoutMs: Long = TaskCheckpointHelper.LOAD_POLL_TIMEOUT_MS
    ): Boolean {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            if (target.isNotBlank() && accService.hasNodeMatchingTarget(target)) {
                return true
            }
            val loading = accService.hasLoadingIndicator()
            if (target.isBlank() && !loading) {
                val lines = accService.collectVisibleTextTree(8)
                if (lines.size >= 2) return true
            }
            delay(TaskCheckpointHelper.LOAD_POLL_INTERVAL_MS)
        }
        return target.isNotBlank() && accService.hasNodeMatchingTarget(target)
    }

    /**
     * Searches inside the active app with 10s load poll + 5x 1s retries + fallback gestures,
     * submits via IME Enter / Search / Autocomplete, and waits until search results finish loading.
     */
    private suspend fun executeInAppSearchAndAwaitLoad(
        query: String,
        accService: JarvisAccessibilityService,
        traceSummary: String
    ): HybridStepExecutionResult {
        waitForTargetOrContentReady("Search", accService)

        var typed = false
        for (attempt in 0..TaskCheckpointHelper.MAX_STEP_RETRIES) {
            typed = attemptTypeIntoSearchBar(
                query = query,
                accService = accService,
                traceSummary = traceSummary,
                allowVision = attempt == 0 || attempt == 3
            )
            if (typed) break
            if (attempt < TaskCheckpointHelper.MAX_STEP_RETRIES) {
                delay(TaskCheckpointHelper.RETRY_DELAY_MS)
            }
        }

        if (!typed) {
            runLoadingFallbackGestures(accService)
            typed = attemptTypeIntoSearchBar(query, accService, traceSummary, allowVision = true)
        }

        if (!typed) {
            return loadingRetryResult("search bar")
        }

        delay(300L)
        val submitted = accService.submitImeOrSearchAction()
        if (!submitted) {
            accService.clickFirstSearchSuggestion(query)
        }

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

    private suspend fun attemptTypeIntoSearchBar(
        query: String,
        accService: JarvisAccessibilityService,
        traceSummary: String,
        allowVision: Boolean
    ): Boolean {
        if (accService.typeIntoField(query, "search")) return true

        val searchNode = accService.findBestVisibleNodeByTarget("Search")
            ?: accService.findBestVisibleNodeByTarget("Find")
        val focusedByNode = if (searchNode != null) {
            tapResolvedNodeWithCalibration(accService, searchNode)
        } else {
            false
        }
        if (!focusedByNode && allowVision) {
            val visionHit = visionLocator.findElementOnScreen(
                "Search icon, magnifying glass, or search bar",
                "SEARCH",
                traceSummary
            )
            if (visionHit.found) {
                emitExactTapRipple(visionHit.xPx.toFloat(), visionHit.yPx.toFloat())
                accService.tapAtCoordinates(visionHit.xPx.toFloat(), visionHit.yPx.toFloat())
            }
        }

        val waitStart = System.currentTimeMillis()
        while (System.currentTimeMillis() - waitStart < 2_000L) {
            delay(350L)
            if (accService.typeIntoField(query, "search") || accService.typeIntoFocusedField(query)) {
                return true
            }
        }
        return false
    }

    private suspend fun waitForSearchResultsLoaded(
        query: String,
        accService: JarvisAccessibilityService
    ): Int {
        val start = System.currentTimeMillis()
        var tappedSuggestionFallback = false
        while (System.currentTimeMillis() - start < TaskCheckpointHelper.LOAD_POLL_TIMEOUT_MS) {
            delay(TaskCheckpointHelper.LOAD_POLL_INTERVAL_MS)
            val loading = accService.hasLoadingIndicator()
            val items = accService.collectOrderedContentItems(8)
            if (!loading && items.size >= 2) {
                delay(300L)
                return items.size
            }
            if (!tappedSuggestionFallback && System.currentTimeMillis() - start > 2_000L && items.isEmpty()) {
                tappedSuggestionFallback = true
                accService.clickFirstSearchSuggestion(query)
            }
        }
        return accService.collectOrderedContentItems(8).size
    }

    private suspend fun waitForContentReady(
        accService: JarvisAccessibilityService,
        timeoutMs: Long = TaskCheckpointHelper.LOAD_POLL_TIMEOUT_MS
    ) {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            val loading = accService.hasLoadingIndicator()
            val items = accService.collectOrderedContentItems(6)
            if (!loading && items.isNotEmpty()) {
                return
            }
            delay(TaskCheckpointHelper.LOAD_POLL_INTERVAL_MS)
        }
    }

    /**
     * Resolves positional selection such as "first video", "play the second video", "3rd result":
     * waits up to 10s (500ms poll), retries up to 5 times (1s interval), runs fallback gestures,
     * and signals [loadingRetryResult] silently instead of failing or listing debug buttons.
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

        waitForContentReady(accService, timeoutMs = TaskCheckpointHelper.LOAD_POLL_TIMEOUT_MS)

        suspend fun attemptPick(allowVision: Boolean): HybridStepExecutionResult? {
            var orderedItems = accService.collectOrderedContentItems(maxItems = 10)
            if (orderedItems.size < ordinal && !accService.hasLoadingIndicator()) {
                accService.scrollDownSmall()
                delay(700L)
                orderedItems = accService.collectOrderedContentItems(maxItems = 10)
            }

            val pickedNode = orderedItems.getOrNull(ordinal - 1)
            if (pickedNode != null) {
                emitExactTapRipple(pickedNode.centerX.toFloat(), pickedNode.centerY.toFloat())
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

            if (allowVision) {
                val activePkg = JarvisSystemBridge.activeScreenPackage.value
                val visionHit = visionLocator.findPositionalElementOnScreen(
                    ordinal = ordinal,
                    itemDescription = targetDescription,
                    activePackage = activePkg,
                    executionTrace = traceSummary
                )
                if (visionHit.found) {
                    emitExactTapRipple(visionHit.xPx.toFloat(), visionHit.yPx.toFloat())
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
            }
            return null
        }

        for (attempt in 0..TaskCheckpointHelper.MAX_STEP_RETRIES) {
            val hit = attemptPick(allowVision = attempt == 0 || attempt == 3)
            if (hit != null) return hit
            if (attempt < TaskCheckpointHelper.MAX_STEP_RETRIES) {
                delay(TaskCheckpointHelper.RETRY_DELAY_MS)
            }
        }

        runLoadingFallbackGestures(accService)
        attemptPick(allowVision = true)?.let { return it }

        return loadingRetryResult(targetDescription)
    }

    private fun isUninstallStep(step: UniversalPlanStep): Boolean {
        val combined = "${step.target} ${step.value} ${step.description}".lowercase()
        return combined.contains("uninstall") || step.value.equals("uninstall", ignoreCase = true)
    }

    /**
     * Polls every 500ms up to 10s for [targetDescription], retries up to 5 times (1s wait),
     * performs gentle fallback gestures (small scroll down + center tap + 2s wait), and
     * returns [loadingRetryResult] (no failure, no debug button list) if the app is still loading.
     */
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

        waitForTargetOrContentReady(targetDescription, accService)

        for (attempt in 0..TaskCheckpointHelper.MAX_STEP_RETRIES) {
            val hit = if (attempt == 0 || attempt == 3) {
                tryNodeThenVisionTap(targetDescription, actionVerb, accService, traceSummary)
            } else {
                val resolved = accService.findBestVisibleNodeByTarget(targetDescription)
                if (resolved != null && tapResolvedNodeWithCalibration(accService, resolved)) {
                    delay(500L)
                    HybridStepExecutionResult(
                        success = true,
                        message = "Tapped \"${resolved.label}\" via real Accessibility bounds.",
                        methodUsed = "ACCESSIBILITY_REAL_BOUNDS"
                    )
                } else {
                    null
                }
            }
            if (hit != null) return hit
            if (attempt < TaskCheckpointHelper.MAX_STEP_RETRIES) {
                delay(TaskCheckpointHelper.RETRY_DELAY_MS)
            }
        }

        // Scroll + 150ms settle before falling back
        val scrolledMatch = accService.scrollUntilTargetVisible(targetDescription, maxScrolls = 2, settleMs = 150L)
        if (scrolledMatch != null && tapResolvedNodeWithCalibration(accService, scrolledMatch)) {
            delay(500L)
            return HybridStepExecutionResult(
                success = true,
                message = "Scrolled and tapped \"${scrolledMatch.label}\" via real Accessibility bounds.",
                methodUsed = "ACCESSIBILITY_REAL_BOUNDS"
            )
        }

        // Fallback: small scroll down, tap center to dismiss popup, wait 2s more, check again
        runLoadingFallbackGestures(accService)
        tryNodeThenVisionTap(targetDescription, actionVerb, accService, traceSummary)?.let { return it }

        return loadingRetryResult(targetDescription)
    }

    private suspend fun tryNodeThenVisionTap(
        targetDescription: String,
        actionVerb: String,
        accService: JarvisAccessibilityService,
        traceSummary: String
    ): HybridStepExecutionResult? {
        val resolved = accService.findBestVisibleNodeByTarget(targetDescription)
        if (resolved != null && tapResolvedNodeWithCalibration(accService, resolved)) {
            delay(500L)
            return HybridStepExecutionResult(
                success = true,
                message = "Tapped \"${resolved.label}\" via real Accessibility bounds.",
                methodUsed = "ACCESSIBILITY_REAL_BOUNDS"
            )
        }

        val visionHit = visionLocator.findElementOnScreen(targetDescription, actionVerb, traceSummary)
        if (visionHit.found) {
            emitExactTapRipple(visionHit.xPx.toFloat(), visionHit.yPx.toFloat())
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
