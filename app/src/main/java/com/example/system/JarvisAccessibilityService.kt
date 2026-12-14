package com.example.system

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class JarvisAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        JarvisSystemBridge.attachAccessibilityService(this)
        captureScreenSnapshot()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString().orEmpty()
        if (pkg.isNotBlank() && pkg != packageName) {
            captureScreenSnapshot(pkg)
        }
    }

    override fun onInterrupt() {
        // Required override
    }

    override fun onDestroy() {
        JarvisSystemBridge.attachAccessibilityService(null)
        super.onDestroy()
    }

    fun captureScreenSnapshot(overridePkg: String? = null): List<String> {
        val root = rootInActiveWindow ?: return emptyList()
        val lines = mutableListOf<String>()
        collectVisibleText(root, lines, maxItems = 45)
        val pkg = overridePkg ?: root.packageName?.toString().orEmpty()
        JarvisSystemBridge.updateScreenSnapshot(pkg, lines)
        return lines
    }

    fun collectVisibleTextTree(maxItems: Int = 45): List<String> {
        val root = rootInActiveWindow ?: return emptyList()
        val lines = mutableListOf<String>()
        collectVisibleText(root, lines, maxItems = maxItems)
        val pkg = root.packageName?.toString().orEmpty()
        JarvisSystemBridge.updateScreenSnapshot(pkg, lines)
        return lines
    }

    /**
     * Hybrid Step A: Find node by text, contentDescription, resource-id, or semantic synonyms.
     */
    fun clickNodeByTarget(targetText: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val candidates = buildSearchCandidates(targetText)

        for (candidate in candidates) {
            val byText = root.findAccessibilityNodeInfosByText(candidate)
            for (node in byText) {
                if (tryClickUpTree(node)) return true
            }
        }

        // Match by contentDescription, text, or resource-id substring
        for (candidate in candidates) {
            val hit = findNodeMatching(root) { node ->
                val text = node.text?.toString().orEmpty()
                val desc = node.contentDescription?.toString().orEmpty()
                val resId = node.viewIdResourceName.orEmpty().substringAfterLast('/')
                text.contains(candidate, ignoreCase = true) ||
                    desc.contains(candidate, ignoreCase = true) ||
                    resId.contains(candidate, ignoreCase = true)
            }
            if (hit != null && tryClickUpTree(hit)) return true
        }
        return false
    }

    fun clickNodeByText(targetText: String): Boolean = clickNodeByTarget(targetText)

    data class ScreenOptionNode(
        val label: String,
        val centerX: Int,
        val centerY: Int
    )

    fun collectInteractiveOptions(maxItems: Int = 6): List<ScreenOptionNode> {
        val root = rootInActiveWindow ?: return emptyList()
        val results = mutableListOf<ScreenOptionNode>()
        val seenLabels = mutableSetOf<String>()

        fun traverse(node: AccessibilityNodeInfo) {
            if (results.size >= maxItems) return
            val rawLabel = (node.text?.toString()?.trim().orEmpty())
                .ifBlank { node.contentDescription?.toString()?.trim().orEmpty() }
                .ifBlank {
                    node.viewIdResourceName.orEmpty()
                        .substringAfterLast('/')
                        .replace('_', ' ')
                        .trim()
                }

            val isInteractive = node.isClickable || node.isCheckable || node.isEditable
            if (isInteractive && rawLabel.length in 2..36 && !rawLabel.all { it.isDigit() }) {
                val normalized = rawLabel.replace(Regex("\\s+"), " ")
                val key = normalized.lowercase()
                if (seenLabels.add(key)) {
                    val rect = android.graphics.Rect()
                    node.getBoundsInScreen(rect)
                    if (!rect.isEmpty) {
                        results.add(
                            ScreenOptionNode(
                                label = normalized,
                                centerX = rect.centerX(),
                                centerY = rect.centerY()
                            )
                        )
                    }
                }
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                traverse(child)
                if (results.size >= maxItems) break
            }
        }

        traverse(root)
        return results
    }

    /**
     * Hybrid Step C: Tap exact screen coordinates using AccessibilityService dispatchGesture.
     */
    suspend fun tapAtCoordinates(x: Float, y: Float): Boolean = suspendCancellableCoroutine { cont ->
        val safeX = x.coerceAtLeast(1f)
        val safeY = y.coerceAtLeast(1f)
        val path = Path().apply {
            moveTo(safeX, safeY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()

        val dispatched = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resume(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resume(false)
                }
            },
            null
        )
        if (!dispatched && cont.isActive) {
            cont.resume(false)
        }
    }

    /**
     * Universal directional swipe / scroll via dispatchGesture so it works even on custom/canvas feeds (TikTok, Reels, etc.).
     */
    suspend fun swipeDirection(direction: String): Boolean = suspendCancellableCoroutine { cont ->
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat().coerceAtLeast(480f)
        val h = dm.heightPixels.toFloat().coerceAtLeast(800f)

        val (startX, startY, endX, endY) = when (direction.lowercase()) {
            "up" -> listOf(w * 0.5f, h * 0.28f, w * 0.5f, h * 0.78f)      // pull content down (scroll up)
            "down" -> listOf(w * 0.5f, h * 0.78f, w * 0.5f, h * 0.26f)    // push content up (scroll down)
            "left" -> listOf(w * 0.82f, h * 0.5f, w * 0.18f, h * 0.5f)
            "right" -> listOf(w * 0.18f, h * 0.5f, w * 0.82f, h * 0.5f)
            else -> listOf(w * 0.5f, h * 0.75f, w * 0.5f, h * 0.28f)
        }

        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 280L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()

        val dispatched = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resume(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resume(false)
                }
            },
            null
        )
        if (!dispatched && cont.isActive) {
            cont.resume(false)
        }
    }

    /**
     * API 30+ AccessibilityService screenshot fallback when MediaProjection isn't active.
     */
    suspend fun captureAccessibilityScreenshot(): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return suspendCancellableCoroutine { cont ->
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val bitmap = runCatching {
                            val hw = Bitmap.wrapHardwareBuffer(
                                screenshot.hardwareBuffer,
                                screenshot.colorSpace
                            )
                            val soft = hw?.copy(Bitmap.Config.ARGB_8888, false)
                            hw?.recycle()
                            screenshot.hardwareBuffer.close()
                            soft
                        }.getOrNull()
                        if (bitmap != null) {
                            JarvisSystemBridge.updateLatestScreenshot(bitmap)
                        }
                        if (cont.isActive) cont.resume(bitmap)
                    }

                    override fun onFailure(errorCode: Int) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            )
        }
    }

    fun scrollScreen(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val scrollable = findNodeMatching(root) { it.isScrollable } ?: return false
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        return scrollable.performAction(action)
    }

    fun typeIntoField(text: String, targetHint: String? = null): Boolean {
        val root = rootInActiveWindow ?: return false
        val targetNode = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
            ?: if (!targetHint.isNullOrBlank()) {
                findNodeMatching(root) { node ->
                    val hintTextStr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        node.hintText?.toString().orEmpty()
                    } else {
                        ""
                    }
                    node.isEditable && (
                        node.text?.toString().orEmpty().contains(targetHint, true) ||
                            node.contentDescription?.toString().orEmpty().contains(targetHint, true) ||
                            hintTextStr.contains(targetHint, true) ||
                            node.viewIdResourceName.orEmpty().contains(targetHint, true)
                        )
                }
            } else {
                null
            }
            ?: findNodeMatching(root) { it.isEditable }
            ?: return false

        targetNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                text
            )
        }
        return targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun typeIntoFocusedField(text: String): Boolean = typeIntoField(text, null)

    fun runGlobalNavigation(actionName: String): Boolean {
        return when (actionName.lowercase()) {
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            "screenshot" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
                } else {
                    false
                }
            }
            "lock_screen", "lock" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
                } else {
                    false
                }
            }
            else -> false
        }
    }

    private fun buildSearchCandidates(rawTarget: String): List<String> {
        val clean = rawTarget.trim()
        val lower = clean.lowercase()
        val extras = when {
            lower.contains("like") || lower.contains("heart") -> listOf("like", "heart", "favorite", "love", "thumbs up")
            lower.contains("profile") || lower == "me" -> listOf("profile", "me", "account", "you", "my")
            lower.contains("search") -> listOf("search", "find", "explore", "discover")
            lower.contains("send") -> listOf("send", "submit", "reply", "post")
            lower.contains("follow") -> listOf("follow", "subscribe", "add friend")
            lower.contains("comment") -> listOf("comment", "comments", "reply")
            lower.contains("share") -> listOf("share", "repost", "forward")
            lower.contains("save") -> listOf("save", "bookmark", "favorite")
            lower.contains("home") -> listOf("home", "for you", "feed")
            else -> emptyList()
        }
        return (listOf(clean) + extras).distinct()
    }

    private fun tryClickUpTree(start: AccessibilityNodeInfo?): Boolean {
        var current = start
        var depth = 0
        while (current != null && depth < 6) {
            if (current.isClickable && current.isEnabled) {
                return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            current = current.parent
            depth++
        }
        return false
    }

    private fun collectVisibleText(
        node: AccessibilityNodeInfo,
        out: MutableList<String>,
        maxItems: Int
    ) {
        if (out.size >= maxItems) return
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val candidate = text.ifBlank { desc }
        if (candidate.isNotBlank() && candidate !in out) {
            out.add(candidate)
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectVisibleText(child, out, maxItems)
            if (out.size >= maxItems) break
        }
    }

    private fun findNodeMatching(
        node: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (predicate(node)) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val hit = findNodeMatching(child, predicate)
            if (hit != null) return hit
        }
        return null
    }
}
