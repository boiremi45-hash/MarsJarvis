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

    /**
     * Checks whether any visible accessibility node currently matches [targetText] or its synonyms
     * without clicking it (used while polling a loading screen).
     */
    fun hasNodeMatchingTarget(targetText: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val candidates = buildSearchCandidates(targetText).filter { it.isNotBlank() }
        if (candidates.isEmpty()) return false

        for (candidate in candidates) {
            if (root.findAccessibilityNodeInfosByText(candidate).isNotEmpty()) {
                return true
            }
        }
        for (candidate in candidates) {
            val hit = findNodeMatching(root) { node ->
                val text = node.text?.toString().orEmpty()
                val desc = node.contentDescription?.toString().orEmpty()
                val resId = node.viewIdResourceName.orEmpty().substringAfterLast('/')
                text.contains(candidate, ignoreCase = true) ||
                    desc.contains(candidate, ignoreCase = true) ||
                    resId.contains(candidate, ignoreCase = true)
            }
            if (hit != null) return true
        }
        return false
    }

    data class VisibleTextBlock(
        val text: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    )

    /**
     * Finds the on-screen bounding box of the first visible node matching [targetText]
     * without clicking it (used to glide the visual mouse pointer before tapping).
     */
    fun findNodeBoundsByTarget(targetText: String): android.graphics.Rect? {
        val root = rootInActiveWindow ?: return null
        val candidates = buildSearchCandidates(targetText).filter { it.isNotBlank() }
        if (candidates.isEmpty()) return null

        for (candidate in candidates) {
            val byText = root.findAccessibilityNodeInfosByText(candidate)
            for (node in byText) {
                val rect = android.graphics.Rect()
                node.getBoundsInScreen(rect)
                if (!rect.isEmpty && rect.width() > 2 && rect.height() > 2) return rect
            }
        }
        for (candidate in candidates) {
            val hit = findNodeMatching(root) { node ->
                val text = node.text?.toString().orEmpty()
                val desc = node.contentDescription?.toString().orEmpty()
                val resId = node.viewIdResourceName.orEmpty().substringAfterLast('/')
                text.contains(candidate, ignoreCase = true) ||
                    desc.contains(candidate, ignoreCase = true) ||
                    resId.contains(candidate, ignoreCase = true)
            }
            if (hit != null) {
                val rect = android.graphics.Rect()
                hit.getBoundsInScreen(rect)
                if (!rect.isEmpty && rect.width() > 2 && rect.height() > 2) return rect
            }
        }
        return null
    }

    /**
     * Collects readable main-viewport text blocks ordered top-to-bottom for Explain Mode
     * light-blue drag highlighting, skipping tiny nav chrome and off-screen nodes.
     */
    fun collectVisibleTextBlocks(maxItems: Int = 14): List<VisibleTextBlock> {
        val root = rootInActiveWindow ?: return emptyList()
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels.coerceAtLeast(480)
        val screenH = dm.heightPixels.coerceAtLeast(800)
        val minTopPx = (screenH * 0.14f).toInt()
        val maxBottomPx = (screenH * 0.88f).toInt()
        val minHeightPx = (18f * dm.density).toInt()
        val minWidthPx = (screenW * 0.28f).toInt()

        val raw = mutableListOf<VisibleTextBlock>()
        val seenText = mutableSetOf<String>()

        fun traverse(node: AccessibilityNodeInfo) {
            val label = node.text?.toString()?.trim().orEmpty()
                .ifBlank { node.contentDescription?.toString()?.trim().orEmpty() }
            if (label.length >= 16 && !node.isEditable && node.isVisibleToUser) {
                val normalized = label.replace(Regex("\\s+"), " ")
                val key = normalized.lowercase().take(60)
                val rect = android.graphics.Rect()
                node.getBoundsInScreen(rect)
                val inViewport = !rect.isEmpty &&
                    rect.top >= minTopPx &&
                    rect.bottom <= maxBottomPx &&
                    rect.height() >= minHeightPx &&
                    rect.width() >= minWidthPx
                if (inViewport && seenText.add(key)) {
                    raw.add(
                        VisibleTextBlock(
                            text = normalized.take(260),
                            left = rect.left.coerceIn(0, screenW),
                            top = rect.top.coerceIn(0, screenH),
                            right = rect.right.coerceIn(0, screenW),
                            bottom = rect.bottom.coerceIn(0, screenH)
                        )
                    )
                }
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                traverse(child)
            }
        }

        traverse(root)

        val sorted = raw.sortedWith(compareBy<VisibleTextBlock> { it.top / 16 }.thenBy { it.left })
        val deduped = mutableListOf<VisibleTextBlock>()
        val overlapPad = (18f * dm.density).toInt()
        for (block in sorted) {
            val overlaps = deduped.any { existing ->
                kotlin.math.abs(existing.top - block.top) < overlapPad &&
                    kotlin.math.abs(existing.bottom - block.bottom) < overlapPad
            }
            if (!overlaps) {
                deduped.add(block)
                if (deduped.size >= maxItems) break
            }
        }
        return deduped
    }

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
     * Collects main-viewport clickable content cards/rows (e.g., YouTube videos, search results,
     * songs, posts) ordered strictly top-to-bottom, left-to-right, excluding top headers/filter
     * chips, bottom navigation bars, and Sponsored/Ad items.
     */
    fun collectOrderedContentItems(maxItems: Int = 10): List<ScreenOptionNode> {
        val root = rootInActiveWindow ?: return emptyList()
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels.coerceAtLeast(480)
        val screenH = dm.heightPixels.coerceAtLeast(800)
        val minTopPx = (screenH * 0.14f).toInt()
        val maxBottomPx = (screenH * 0.89f).toInt()
        val minCardHeightPx = (38f * dm.density).toInt()
        val minCardWidthPx = (screenW * 0.34f).toInt()

        val excludedLabels = setOf(
            "search", "voice search", "more options", "subscribe", "subscribed",
            "filter", "filters", "all", "shorts", "videos", "unwatched", "watched",
            "recently uploaded", "live", "home", "subscriptions", "you", "library",
            "back", "navigate up", "clear", "close", "cast", "notifications", "create"
        )

        data class CandidateCard(
            val label: String,
            val rect: android.graphics.Rect
        )

        val candidates = mutableListOf<CandidateCard>()

        fun extractNodeSummary(node: AccessibilityNodeInfo): String {
            val parts = mutableListOf<String>()
            fun gather(n: AccessibilityNodeInfo, depth: Int) {
                if (depth > 3 || parts.size >= 4) return
                val t = n.text?.toString()?.trim().orEmpty()
                val d = n.contentDescription?.toString()?.trim().orEmpty()
                val chosen = t.ifBlank { d }
                if (chosen.isNotBlank() && chosen.length >= 2 && chosen !in parts) {
                    parts.add(chosen)
                }
                for (i in 0 until n.childCount) {
                    val child = n.getChild(i) ?: continue
                    gather(child, depth + 1)
                }
            }
            gather(node, 0)
            return parts.joinToString(" - ").replace(Regex("\\s+"), " ").take(90).trim()
        }

        fun traverse(node: AccessibilityNodeInfo) {
            val rect = android.graphics.Rect()
            node.getBoundsInScreen(rect)
            val width = rect.width()
            val height = rect.height()

            val inMainViewport = !rect.isEmpty &&
                rect.centerY() in minTopPx..maxBottomPx &&
                height >= minCardHeightPx &&
                width >= minCardWidthPx

            if (node.isClickable && node.isEnabled && inMainViewport) {
                val summary = extractNodeSummary(node)
                val lower = summary.lowercase()
                val isAd = lower.contains("sponsored") ||
                    lower.startsWith("ad ") ||
                    lower.contains(" ad ·") ||
                    lower.contains("promoted")
                val isExcluded = summary.isBlank() ||
                    lower in excludedLabels ||
                    summary.length < 3
                if (!isAd && !isExcluded) {
                    candidates.add(CandidateCard(summary, rect))
                }
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                traverse(child)
            }
        }

        traverse(root)

        // Sort top-to-bottom then left-to-right and deduplicate nested/overlapping bounds
        val sorted = candidates.sortedWith(compareBy<CandidateCard> { it.rect.top / 24 }.thenBy { it.rect.left })
        val deduped = mutableListOf<ScreenOptionNode>()
        for (card in sorted) {
            val overlapsExisting = deduped.any { existing ->
                kotlin.math.abs(existing.centerY - card.rect.centerY()) < (28f * dm.density) &&
                    kotlin.math.abs(existing.centerX - card.rect.centerX()) < (screenW * 0.45f)
            }
            if (!overlapsExisting) {
                deduped.add(
                    ScreenOptionNode(
                        label = card.label,
                        centerX = card.rect.centerX(),
                        centerY = card.rect.centerY()
                    )
                )
                if (deduped.size >= maxItems) break
            }
        }
        return deduped
    }

    /**
     * Checks whether the foreground app is still rendering a loading spinner/buffering indicator.
     */
    fun hasLoadingIndicator(): Boolean {
        val root = rootInActiveWindow ?: return false
        val hit = findNodeMatching(root) { node ->
            val cls = node.className?.toString().orEmpty()
            if (cls.contains("ProgressBar", ignoreCase = true) && node.isVisibleToUser) {
                return@findNodeMatching true
            }
            val resId = node.viewIdResourceName.orEmpty().lowercase()
            if ((resId.contains("loading") || resId.contains("spinner") || resId.contains("progress")) &&
                node.isVisibleToUser &&
                !cls.contains("SeekBar", ignoreCase = true)
            ) {
                return@findNodeMatching true
            }
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            desc == "loading" || desc == "loading..." || desc == "buffering" || desc.contains("please wait")
        }
        return hit != null
    }

    /**
     * Submits the active search/input field using IME Enter (API 30+), falling back to
     * visible Search/Go/Submit keyboard or toolbar actions.
     */
    fun submitImeOrSearchAction(): Boolean {
        val root = rootInActiveWindow ?: return false
        val focusedInput = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
            ?: findNodeMatching(root) { it.isEditable }

        if (focusedInput != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (focusedInput.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) {
                return true
            }
        }

        val submitLabels = listOf("Search", "Go", "Submit", "Done", "Send")
        for (label in submitLabels) {
            val btn = findNodeMatching(root) { node ->
                if (!node.isClickable || node.isEditable) return@findNodeMatching false
                val text = node.text?.toString()?.trim().orEmpty()
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                val resId = node.viewIdResourceName.orEmpty().substringAfterLast('/')
                text.equals(label, ignoreCase = true) ||
                    desc.equals(label, ignoreCase = true) ||
                    (label == "Search" && (desc.contains("search", true) || resId.contains("search_btn", true) || resId.contains("submit", true)))
            }
            if (btn != null && tryClickUpTree(btn)) {
                return true
            }
        }
        return false
    }

    /**
     * If search stays on an autocomplete suggestion list (e.g., YouTube or Spotify dropdown),
     * clicks the top suggestion matching [query].
     */
    fun clickFirstSearchSuggestion(query: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val dm = resources.displayMetrics
        val minY = (dm.heightPixels * 0.10f).toInt()
        val maxY = (dm.heightPixels * 0.55f).toInt()
        val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.length >= 2 }

        val hit = findNodeMatching(root) { node ->
            if (!node.isClickable || node.isEditable) return@findNodeMatching false
            val rect = android.graphics.Rect()
            node.getBoundsInScreen(rect)
            if (rect.centerY() !in minY..maxY) return@findNodeMatching false
            val text = node.text?.toString()?.trim().orEmpty().lowercase()
            val desc = node.contentDescription?.toString()?.trim().orEmpty().lowercase()
            val combined = "$text $desc"
            tokens.isNotEmpty() && tokens.any { combined.contains(it) }
        }
        return hit != null && tryClickUpTree(hit)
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
     * Gentle small downward scroll used as a loading-retry fallback when an element is just below the fold.
     */
    suspend fun scrollDownSmall(): Boolean = suspendCancellableCoroutine { cont ->
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat().coerceAtLeast(480f)
        val h = dm.heightPixels.toFloat().coerceAtLeast(800f)
        val path = Path().apply {
            moveTo(w * 0.5f, h * 0.62f)
            lineTo(w * 0.5f, h * 0.42f)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 240L)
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
     * Taps the center of the active display to dismiss transient loading overlays or splash popups.
     */
    suspend fun tapScreenCenter(): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat().coerceAtLeast(480f)
        val h = dm.heightPixels.toFloat().coerceAtLeast(800f)
        return tapAtCoordinates(w * 0.5f, h * 0.5f)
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
