package com.example.system

import android.content.Context
import com.example.ai.ScreenSuggestionOption
import com.example.ai.UniversalPlanStep
import com.example.ai.UniversalVerb
import com.example.ai.VisionLocator
import kotlinx.coroutines.delay

data class HybridStepExecutionResult(
    val success: Boolean,
    val message: String,
    val methodUsed: String,
    val createdNoteText: String? = null,
    val createdTaskTitle: String? = null,
    val recoveryPrompt: String? = null,
    val suggestions: List<ScreenSuggestionOption> = emptyList()
)

class UniversalStepExecutor(
    context: Context,
    private val deviceExecutor: DeviceControlExecutor,
    private val visionLocator: VisionLocator
) {

    suspend fun executeStep(step: UniversalPlanStep): HybridStepExecutionResult {
        val accService = JarvisSystemBridge.getAccessibilityService()
        val target = step.target.trim()
        val value = step.value.trim()

        return when (step.verb) {
            UniversalVerb.OPEN -> {
                val lowerTarget = target.lowercase()
                when {
                    lowerTarget == "camera" -> {
                        val out = deviceExecutor.openCamera(false)
                        HybridStepExecutionResult(out.success, out.message, "SYSTEM_INTENT")
                    }
                    lowerTarget in listOf("wifi", "wi-fi", "bluetooth", "display", "sound", "battery", "location", "accessibility", "notifications") -> {
                        val out = deviceExecutor.openSystemSettings(lowerTarget)
                        HybridStepExecutionResult(out.success, out.message, "SETTINGS_PANEL")
                    }
                    else -> {
                        val appOutcome = deviceExecutor.openAppByName(target)
                        if (appOutcome.success) {
                            delay(900L)
                            HybridStepExecutionResult(true, appOutcome.message, "APP_LAUNCHER")
                        } else {
                            // Might be an in-app item/video/result ("open it", "open first video")
                            executeHybridTap(target, "OPEN", accService)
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
                    delay(500L)
                    HybridStepExecutionResult(true, "Scrolled $dir.", "ACCESSIBILITY_GESTURE")
                } else if (accService != null && accService.scrollScreen(dir == "down" || dir == "right")) {
                    delay(500L)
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
                    else -> executeHybridTap(target.ifBlank { mode }, step.verb.name, accService)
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
                    executeHybridTap(target, step.verb.name, accService)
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
                    executeHybridTap(target, step.verb.name, accService)
                }
            }

            UniversalVerb.PLAY -> {
                if (target.isBlank() || target.equals("music", true) || target.equals("media", true)) {
                    val out = deviceExecutor.controlMedia("play")
                    HybridStepExecutionResult(out.success, out.message, "MEDIA_KEY")
                } else {
                    executeHybridTap(target, "PLAY", accService)
                }
            }

            UniversalVerb.SEARCH -> {
                val query = value.ifBlank { target }
                if (accService == null) {
                    val out = deviceExecutor.webSearch(query)
                    return HybridStepExecutionResult(out.success, out.message, "WEB_SEARCH_INTENT")
                }
                val focused = accService.clickNodeByTarget("Search")
                if (!focused) {
                    val visionHit = visionLocator.findElementOnScreen("Search icon or search bar", "SEARCH")
                    if (visionHit.found) {
                        accService.tapAtCoordinates(visionHit.xPx.toFloat(), visionHit.yPx.toFloat())
                    }
                }
                delay(550L)
                val typed = accService.typeIntoField(query, "search")
                if (typed) {
                    delay(400L)
                    accService.clickNodeByTarget("Search")
                    HybridStepExecutionResult(true, "Searched for \"$query\".", "HYBRID_SEARCH")
                } else {
                    val options = visionLocator.extractScreenOptions(5)
                    HybridStepExecutionResult(
                        success = false,
                        message = "Could not locate an editable search field.",
                        methodUsed = "NONE",
                        recoveryPrompt = if (options.isNotEmpty()) {
                            "I could not find the search bar for \"$query\". I can see ${options.size} options on screen. Which one did you mean?"
                        } else {
                            "I could not find the search bar for \"$query\". Would you like me to try again or skip?"
                        },
                        suggestions = options
                    )
                }
            }

            UniversalVerb.TYPE -> {
                val textToType = value.ifBlank { target }
                if (accService != null) {
                    if (target.isNotBlank() && value.isNotBlank()) {
                        if (!accService.clickNodeByTarget(target)) {
                            val visionHit = visionLocator.findElementOnScreen(target, "TYPE")
                            if (visionHit.found) {
                                accService.tapAtCoordinates(visionHit.xPx.toFloat(), visionHit.yPx.toFloat())
                                delay(300L)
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
                    delay(300L)
                }
                val tapped = executeHybridTap(target.ifBlank { "Send" }, "SEND", accService)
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
                val out = deviceExecutor.dialPhoneNumber(target)
                HybridStepExecutionResult(out.success, out.message, "DIAL_INTENT")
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
                    val tapResult = executeHybridTap(semanticTarget, "DELETE", accService)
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
                executeHybridTap(semanticTarget, step.verb.name, accService)
            }
        }
    }

    private fun isUninstallStep(step: UniversalPlanStep): Boolean {
        val combined = "${step.target} ${step.value} ${step.description}".lowercase()
        return combined.contains("uninstall") || step.value.equals("uninstall", ignoreCase = true)
    }

    /**
     * Exact 4-step Universal Vision + Accessibility Hybrid order + Smart Suggestions if not found:
     * a) Accessibility Node (text / content-description / resource-id)
     * b) Vision screenshot -> Gemini Vision x,y coordinates
     * c) Tap by coordinates
     * d) If still not found, scroll and retry once, otherwise collect visible options for smart suggestions.
     */
    private suspend fun executeHybridTap(
        targetDescription: String,
        actionVerb: String,
        accService: JarvisAccessibilityService?
    ): HybridStepExecutionResult {
        if (accService == null) {
            return HybridStepExecutionResult(
                success = false,
                message = "Accessibility Bridge is not enabled for \"$targetDescription\".",
                methodUsed = "NONE",
                recoveryPrompt = "Accessibility is not enabled to tap \"$targetDescription\". Enable it in Settings or skip?"
            )
        }

        val startMs = System.currentTimeMillis()
        val firstTry = tryNodeThenVisionTap(targetDescription, actionVerb, accService)
        if (firstTry != null) return firstTry

        // Scroll down once and retry if within 5s window
        if (System.currentTimeMillis() - startMs < 5_000L) {
            accService.swipeDirection("down")
            delay(650L)
            val secondTry = tryNodeThenVisionTap(targetDescription, actionVerb, accService)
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
        accService: JarvisAccessibilityService
    ): HybridStepExecutionResult? {
        if (accService.clickNodeByTarget(targetDescription)) {
            delay(450L)
            return HybridStepExecutionResult(
                success = true,
                message = "Tapped \"$targetDescription\" via Accessibility Node.",
                methodUsed = "ACCESSIBILITY_NODE"
            )
        }

        val visionHit = visionLocator.findElementOnScreen(targetDescription, actionVerb)
        if (visionHit.found) {
            val tapped = accService.tapAtCoordinates(
                visionHit.xPx.toFloat(),
                visionHit.yPx.toFloat()
            )
            if (tapped) {
                delay(500L)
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
