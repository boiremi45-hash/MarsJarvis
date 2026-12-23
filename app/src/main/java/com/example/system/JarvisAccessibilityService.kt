package com.example.system

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import com.example.voice.SilentScreenNode
import kotlin.coroutines.resume

data class ActiveChatHeaderInfo(
    val packageName: String,
    val chatTitle: String,
    val isLikelyGroup: Boolean
)

data class ChatSendResult(
    val sent: Boolean,
    val error: String? = null,
    val failedStep: String? = null
)

class JarvisAccessibilityService : AccessibilityService() {

    @Volatile
    private var lastAutoSnapshotMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        JarvisSystemBridge.attachAccessibilityService(this)
        val pkg = rootInActiveWindow?.packageName?.toString().orEmpty()
        if (pkg.isNotBlank() && !isIgnoredOverlayOrImePackage(pkg)) {
            JarvisSystemBridge.updateActiveScreenPackage(pkg)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ev = event ?: return
        val pkg = ev.packageName?.toString().orEmpty()
        if (pkg.isBlank() || isIgnoredOverlayOrImePackage(pkg)) return

        val isWindowChange = ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (isWindowChange || JarvisSystemBridge.activeScreenPackage.value.isBlank()) {
            JarvisSystemBridge.updateActiveScreenPackage(pkg)
        }

        // NEVER scan screen trees in onAccessibilityEvent while Auto Chat is active (Notification Listener only!)
        if (JarvisSystemBridge.autoChatActive.value) return

        // Even outside Auto Chat, avoid traversing the entire view hierarchy on every scroll/blink event
        if (isWindowChange) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastAutoSnapshotMs >= AUTO_SNAPSHOT_THROTTLE_MS) {
                lastAutoSnapshotMs = now
                captureScreenSnapshot(pkg)
            }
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
     * Ultra-lightweight silent capture used by the 0.5s background screen watcher.
     * Targets the real foreground application window (ignoring Mars floating orb overlay).
     */
    fun captureSilentScreenContext(maxNodes: Int = 48): Pair<String, List<SilentScreenNode>> {
        return runCatching {
            val preferredPkg = JarvisSystemBridge.activeScreenPackage.value
            val root = findApplicationRoot(preferredPkg) ?: rootInActiveWindow ?: return@runCatching "" to emptyList<SilentScreenNode>()
            val pkg = runCatching { root.packageName?.toString().orEmpty() }.getOrDefault("")
            val nodes = mutableListOf<SilentScreenNode>()
            val seenKeys = HashSet<String>(maxNodes * 2)
            val rect = Rect()

            fun visit(node: AccessibilityNodeInfo, depth: Int) {
                if (nodes.size >= maxNodes || depth > 14) return
                runCatching {
                    if (node.isVisibleToUser) {
                        val rawText = node.text?.toString()?.trim().orEmpty()
                        val rawDesc = node.contentDescription?.toString()?.trim().orEmpty()
                        val rawRes = node.viewIdResourceName.orEmpty().substringAfterLast('/')
                        val isInteresting = node.isClickable || node.isEditable || rawText.isNotEmpty() || rawDesc.isNotEmpty()
                        if (isInteresting && (rawText.isNotEmpty() || rawDesc.isNotEmpty() || rawRes.isNotEmpty())) {
                            node.getBoundsInScreen(rect)
                            if (!rect.isEmpty && rect.width() > 4 && rect.height() > 4) {
                                val label = rawText.ifBlank { rawDesc }.ifBlank { rawRes }.replace(Regex("\\s+"), " ").take(80)
                                val dedupKey = "${label.lowercase(Locale.US)}|${rect.centerX() / 16}|${rect.centerY() / 16}"
                                if (seenKeys.add(dedupKey)) {
                                    val parentClickable = runCatching { node.parent?.isClickable == true }.getOrDefault(false)
                                    nodes.add(
                                        SilentScreenNode(
                                            label = label,
                                            text = rawText.take(80),
                                            contentDescription = rawDesc.take(80),
                                            resourceId = rawRes.take(48),
                                            centerX = rect.centerX(),
                                            centerY = rect.centerY(),
                                            width = rect.width(),
                                            height = rect.height(),
                                            isClickable = node.isClickable || parentClickable,
                                            isEditable = node.isEditable
                                        )
                                    )
                                }
                            }
                        }
                    }
                    val count = node.childCount
                    for (i in 0 until count) {
                        val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
                        visit(child, depth + 1)
                        if (nodes.size >= maxNodes) break
                    }
                }
            }

            visit(root, 0)
            pkg to nodes
        }.getOrDefault("" to emptyList())
    }

    fun pressBackGlobal(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    /**
     * Hybrid Step A: Find node by text, contentDescription, resource-id, or semantic synonyms.
     */
    fun clickNodeByTarget(targetText: String): Boolean {
        return runCatching {
            val root = rootInActiveWindow ?: return@runCatching false
            val candidates = buildSearchCandidates(targetText)

            for (candidate in candidates) {
                val byText = runCatching { root.findAccessibilityNodeInfosByText(candidate) }.getOrNull().orEmpty()
                for (node in byText) {
                    if (runCatching { tryClickUpTree(node) }.getOrDefault(false)) return@runCatching true
                }
            }

            // Match by contentDescription, text, or resource-id substring
            for (candidate in candidates) {
                val hit = runCatching {
                    findNodeMatching(root) { node ->
                        val text = node.text?.toString().orEmpty()
                        val desc = node.contentDescription?.toString().orEmpty()
                        val resId = node.viewIdResourceName.orEmpty().substringAfterLast('/')
                        text.contains(candidate, ignoreCase = true) ||
                            desc.contains(candidate, ignoreCase = true) ||
                            resId.contains(candidate, ignoreCase = true)
                    }
                }.getOrNull()
                if (hit != null && runCatching { tryClickUpTree(hit) }.getOrDefault(false)) return@runCatching true
            }
            false
        }.getOrDefault(false)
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

    data class ResolvedScreenNode(
        val node: AccessibilityNodeInfo,
        val label: String,
        val text: String,
        val contentDescription: String,
        val resourceId: String,
        val className: String,
        val elementType: String,
        val bounds: Rect,
        val isClickable: Boolean,
        val isEditable: Boolean,
        val isCheckable: Boolean,
        val score: Int
    ) {
        val copyableText: String
            get() = text.trim().ifBlank { contentDescription.trim() }.ifBlank { label.trim() }
    }

    data class PasteResult(
        val success: Boolean,
        val reason: String
    )

    private fun isOnScreenNonEmpty(rect: Rect): Boolean {
        if (rect.isEmpty) return false
        if (rect.left == 0 && rect.top == 0 && rect.right == 0 && rect.bottom == 0) return false
        if (rect.width() < 2 || rect.height() < 2) return false
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels.coerceAtLeast(480)
        val screenH = dm.heightPixels.coerceAtLeast(800)
        return rect.right > 0 && rect.bottom > 0 && rect.left < screenW && rect.top < screenH
    }

    private fun classifyElementType(node: AccessibilityNodeInfo, resId: String, desc: String): String {
        val cls = node.className?.toString().orEmpty().lowercase(Locale.US)
        val resLower = resId.lowercase(Locale.US)
        val descLower = desc.lowercase(Locale.US)
        return when {
            node.isEditable || cls.contains("edittext") -> "input box"
            cls.contains("switch") || cls.contains("toggle") -> "toggle switch"
            cls.contains("checkbox") || node.isCheckable -> "toggle option"
            descLower.contains("avatar") || descLower.contains("profile photo") ||
                descLower.contains("profile pic") || resLower.contains("avatar") ||
                resLower.contains("profile_pic") -> "profile picture"
            cls.contains("imagebutton") -> "icon button"
            cls.contains("button") -> "button"
            cls.contains("imageview") -> if (node.isClickable) "icon button" else "image"
            resLower.contains("menu") || descLower.contains("more options") || descLower.contains("menu") -> "menu item"
            node.isClickable -> "button or item"
            else -> "text"
        }
    }

    fun formatTapCalibrationLog(label: String, bounds: Rect): String {
        return "Target: $label Bounds: [${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}] Center: [${bounds.centerX()},${bounds.centerY()}]"
    }

    /**
     * Finds the single best visible, on-screen AccessibilityNodeInfo matching [targetText]
     * by text, contentDescription, resourceId, or semantic synonyms.
     * NEVER returns empty (0,0,0,0) or off-screen bounds.
     */
    fun findBestVisibleNodeByTarget(
        targetText: String,
        preferClickable: Boolean = true
    ): ResolvedScreenNode? {
        val cleanTarget = targetText.trim()
        if (cleanTarget.isBlank()) return null
        val root = findApplicationRoot("") ?: rootInActiveWindow ?: return null
        val candidates = buildSearchCandidates(cleanTarget).map { it.lowercase(Locale.US) }.distinct()
        val targetTokens = cleanTarget.lowercase(Locale.US)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 }

        var best: ResolvedScreenNode? = null
        val rect = Rect()

        fun consider(node: AccessibilityNodeInfo) {
            if (!node.isVisibleToUser || !node.isEnabled) return
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val resId = node.viewIdResourceName.orEmpty().substringAfterLast('/')
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                node.hintText?.toString()?.trim().orEmpty()
            } else {
                ""
            }
            if (text.isEmpty() && desc.isEmpty() && resId.isEmpty() && hint.isEmpty()) return

            node.getBoundsInScreen(rect)
            if (!isOnScreenNonEmpty(rect)) return

            val textLower = text.lowercase(Locale.US)
            val descLower = desc.lowercase(Locale.US)
            val resLower = resId.lowercase(Locale.US).replace('_', ' ')
            val hintLower = hint.lowercase(Locale.US)

            var score = 0
            for (cand in candidates) {
                val isPrimary = cand == candidates.first()
                val boost = if (isPrimary) 0 else -15
                when {
                    textLower == cand || descLower == cand -> score = maxOf(score, 120 + boost)
                    hintLower == cand || resLower == cand -> score = maxOf(score, 108 + boost)
                    textLower.startsWith(cand) || descLower.startsWith(cand) -> score = maxOf(score, 96 + boost)
                    textLower.contains(cand) || descLower.contains(cand) -> score = maxOf(score, 82 + boost)
                    resLower.contains(cand) || hintLower.contains(cand) -> score = maxOf(score, 74 + boost)
                }
            }
            if (score == 0 && targetTokens.size >= 2) {
                val combined = "$textLower $descLower $resLower $hintLower"
                val matchedCount = targetTokens.count { combined.contains(it) }
                if (matchedCount >= 2 || matchedCount == targetTokens.size) {
                    score = 50 + (matchedCount * 12)
                }
            }
            if (score <= 0) return

            val parentClickable = runCatching { node.parent?.isClickable == true }.getOrDefault(false)
            val effectivelyClickable = node.isClickable || parentClickable
            if (preferClickable && effectivelyClickable) score += 22
            if (node.isEditable) score += 8
            if (node.isFocused) score += 4
            // Slight preference for compact leaf/button nodes over giant full-screen containers
            val dm = resources.displayMetrics
            val screenArea = (dm.widthPixels * dm.heightPixels).coerceAtLeast(1).toLong()
            val nodeArea = rect.width().toLong() * rect.height().toLong()
            if (nodeArea < screenArea / 3L) score += 10
            if (nodeArea > screenArea * 3L / 4L) score -= 25

            if (best == null || score > best!!.score) {
                val label = text.ifBlank { desc }.ifBlank { hint }.ifBlank { resId.replace('_', ' ') }
                    .replace(Regex("\\s+"), " ")
                    .take(80)
                best = ResolvedScreenNode(
                    node = node,
                    label = label,
                    text = text,
                    contentDescription = desc,
                    resourceId = resId,
                    className = node.className?.toString().orEmpty(),
                    elementType = classifyElementType(node, resId, desc),
                    bounds = Rect(rect),
                    isClickable = effectivelyClickable,
                    isEditable = node.isEditable,
                    isCheckable = node.isCheckable,
                    score = score
                )
            }
        }

        fun scan(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 18) return
            runCatching { consider(node) }
            val count = node.childCount
            for (i in 0 until count) {
                val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
                scan(child, depth + 1)
            }
        }

        scan(root, 0)
        return best
    }

    /**
     * Fuzzy closest-match lookup used when a step button cannot be found cleanly so Mars can
     * ask "I can't find [name] on this screen. Is it this one?" instead of guessing a tap.
     */
    fun findClosestMatchingNode(targetText: String): ResolvedScreenNode? {
        val clean = targetText.trim().lowercase(Locale.US)
        if (clean.isBlank()) return null
        val tokens = clean.split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }.toSet()
        val root = findApplicationRoot("") ?: rootInActiveWindow ?: return null
        val rect = Rect()
        var best: ResolvedScreenNode? = null

        fun scan(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 16) return
            runCatching {
                if (!node.isVisibleToUser || !node.isEnabled) return@runCatching
                val text = node.text?.toString()?.trim().orEmpty()
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                val resId = node.viewIdResourceName.orEmpty().substringAfterLast('/')
                val label = text.ifBlank { desc }.ifBlank { resId.replace('_', ' ') }.trim()
                if (label.length < 2) return@runCatching
                val parentClickable = runCatching { node.parent?.isClickable == true }.getOrDefault(false)
                if (!(node.isClickable || parentClickable || node.isEditable)) return@runCatching
                node.getBoundsInScreen(rect)
                if (!isOnScreenNonEmpty(rect)) return@runCatching

                val labelLower = label.lowercase(Locale.US)
                val labelTokens = labelLower.split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }.toSet()
                val sharedTokens = tokens.intersect(labelTokens).size
                var score = sharedTokens * 25
                if (tokens.any { labelLower.contains(it) }) score += 18
                if (labelTokens.any { clean.contains(it) }) score += 14
                if (score >= 18 && (best == null || score > best!!.score)) {
                    best = ResolvedScreenNode(
                        node = node,
                        label = label.take(80),
                        text = text,
                        contentDescription = desc,
                        resourceId = resId,
                        className = node.className?.toString().orEmpty(),
                        elementType = classifyElementType(node, resId, desc),
                        bounds = Rect(rect),
                        isClickable = node.isClickable || parentClickable,
                        isEditable = node.isEditable,
                        isCheckable = node.isCheckable,
                        score = score
                    )
                }
            }
            for (i in 0 until node.childCount) {
                val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
                scan(child, depth + 1)
            }
        }
        scan(root, 0)
        return best
    }

    /**
     * Logs Tap Calibration ("Target: ... Bounds: [...] Center: [...]"), verifies bounds are
     * non-empty and on-screen, and taps the exact real center via Accessibility gesture.
     */
    suspend fun tapNodeByRealBounds(resolved: ResolvedScreenNode): Boolean {
        val freshBounds = Rect()
        val refreshed = runCatching {
            resolved.node.refresh()
            resolved.node.getBoundsInScreen(freshBounds)
            true
        }.getOrDefault(false)
        val useBounds = if (refreshed && isOnScreenNonEmpty(freshBounds)) freshBounds else resolved.bounds
        val logLabel = resolved.label.ifBlank { resolved.resourceId }.ifBlank { resolved.elementType }
        val logLine = formatTapCalibrationLog(logLabel, useBounds)
        JarvisSystemBridge.recordTapCalibration(logLine)

        if (!isOnScreenNonEmpty(useBounds)) {
            return false
        }
        val tappedGesture = tapAtCoordinates(useBounds.exactCenterX(), useBounds.exactCenterY())
        if (tappedGesture) return true
        return runCatching { tryClickUpTree(resolved.node) }.getOrDefault(false)
    }

    /**
     * Scrolls the active app window and waits [settleMs] (default 150ms) so node bounds settle.
     */
    suspend fun scrollAndSettle(forward: Boolean = true, settleMs: Long = 150L): Boolean {
        val scrolled = scrollScreen(forward) || swipeDirection(if (forward) "down" else "up")
        delay(settleMs.coerceAtLeast(150L))
        return scrolled
    }

    /**
     * Searches for [targetText]; if off-screen or missing, scrolls down, waits 150ms,
     * and re-queries real bounds up to [maxScrolls] times.
     */
    suspend fun scrollUntilTargetVisible(
        targetText: String,
        maxScrolls: Int = 4,
        settleMs: Long = 150L
    ): ResolvedScreenNode? {
        findBestVisibleNodeByTarget(targetText)?.let { return it }
        for (i in 0 until maxScrolls) {
            val moved = scrollAndSettle(forward = true, settleMs = settleMs)
            if (!moved) break
            findBestVisibleNodeByTarget(targetText)?.let { return it }
        }
        return null
    }

    /**
     * Universal Explain element collector: gathers ANY visible UI element on screen
     * (text, buttons, icons, images, input boxes, toggles, checkboxes, menu items, profile pics),
     * ordered top-to-bottom.
     */
    fun collectAllVisibleExplainElements(maxItems: Int = 20): List<ResolvedScreenNode> {
        val root = findApplicationRoot("") ?: rootInActiveWindow ?: return emptyList()
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels.coerceAtLeast(480)
        val screenH = dm.heightPixels.coerceAtLeast(800)
        val minSizePx = (14f * dm.density).toInt()
        val rect = Rect()
        val collected = mutableListOf<ResolvedScreenNode>()
        val seenKeys = mutableSetOf<String>()

        fun scan(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 16 || collected.size >= maxItems * 3) return
            runCatching {
                if (!node.isVisibleToUser) return@runCatching
                val text = node.text?.toString()?.trim().orEmpty()
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                val resId = node.viewIdResourceName.orEmpty().substringAfterLast('/')
                val cls = node.className?.toString().orEmpty()
                val clsLower = cls.lowercase(Locale.US)
                val parentClickable = runCatching { node.parent?.isClickable == true }.getOrDefault(false)
                val isImageLike = clsLower.contains("image")
                val isInteractive = node.isClickable || node.isEditable || node.isCheckable ||
                    clsLower.contains("switch") || clsLower.contains("toggle") || clsLower.contains("button")
                val hasContent = text.isNotEmpty() || desc.isNotEmpty() || (isImageLike && resId.isNotEmpty())
                if (!hasContent && !isInteractive) return@runCatching

                node.getBoundsInScreen(rect)
                if (!isOnScreenNonEmpty(rect)) return@runCatching
                if (rect.width() < minSizePx || rect.height() < minSizePx) return@runCatching
                // Skip full-screen root containers
                if (rect.width() >= (screenW * 0.96f).toInt() && rect.height() >= (screenH * 0.72f).toInt()) {
                    return@runCatching
                }

                val type = classifyElementType(node, resId, desc)
                val label = text.ifBlank { desc }.ifBlank { resId.replace('_', ' ') }.ifBlank { type }
                    .replace(Regex("\\s+"), " ")
                    .take(180)
                if (label.length < 2) return@runCatching

                val key = "${label.lowercase(Locale.US).take(40)}|${rect.centerX() / 24}|${rect.centerY() / 24}"
                if (seenKeys.add(key)) {
                    collected.add(
                        ResolvedScreenNode(
                            node = node,
                            label = label,
                            text = text,
                            contentDescription = desc,
                            resourceId = resId,
                            className = cls,
                            elementType = type,
                            bounds = Rect(rect),
                            isClickable = node.isClickable || parentClickable,
                            isEditable = node.isEditable,
                            isCheckable = node.isCheckable,
                            score = if (isInteractive) 20 else 10
                        )
                    )
                }
            }
            for (i in 0 until node.childCount) {
                val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
                scan(child, depth + 1)
            }
        }
        scan(root, 0)

        val sorted = collected.sortedWith(
            compareBy<ResolvedScreenNode> { it.bounds.top / 24 }.thenBy { it.bounds.left }
        )
        val deduped = mutableListOf<ResolvedScreenNode>()
        val pad = (16f * dm.density).toInt()
        for (item in sorted) {
            val overlaps = deduped.any { existing ->
                kotlin.math.abs(existing.bounds.centerY() - item.bounds.centerY()) < pad &&
                    kotlin.math.abs(existing.bounds.centerX() - item.bounds.centerX()) < pad &&
                    existing.label.equals(item.label, ignoreCase = true)
            }
            if (!overlaps) {
                deduped.add(item)
                if (deduped.size >= maxItems) break
            }
        }
        return deduped
    }

    /**
     * Collects all visible readable text nodes ordered strictly top-to-bottom, joined with newlines.
     */
    fun collectAllVisibleTextTopToBottom(maxItems: Int = 80): String {
        val root = findApplicationRoot("") ?: rootInActiveWindow ?: return ""
        data class TextLine(val text: String, val top: Int, val left: Int)
        val lines = mutableListOf<TextLine>()
        val seen = mutableSetOf<String>()
        val rect = Rect()

        fun scan(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 18 || lines.size >= maxItems) return
            runCatching {
                if (!node.isVisibleToUser) return@runCatching
                val txt = node.text?.toString()?.trim().orEmpty()
                if (txt.isNotEmpty()) {
                    node.getBoundsInScreen(rect)
                    if (isOnScreenNonEmpty(rect)) {
                        val key = "${txt.lowercase(Locale.US)}|${rect.top / 16}"
                        if (seen.add(key)) {
                            lines.add(TextLine(txt, rect.top, rect.left))
                        }
                    }
                }
            }
            for (i in 0 until node.childCount) {
                val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
                scan(child, depth + 1)
            }
        }
        scan(root, 0)
        return lines
            .sortedWith(compareBy<TextLine> { it.top / 16 }.thenBy { it.left })
            .joinToString("\n") { it.text }
            .trim()
    }

    /**
     * Focuses the active or best visible input box using real bounds, executes ACTION_PASTE,
     * and verifies whether text actually appeared in the box.
     */
    suspend fun pasteIntoFocusedOrBestInput(expectedText: String): PasteResult {
        val root = findApplicationRoot("") ?: rootInActiveWindow
            ?: return PasteResult(false, "No active app window found.")
        val inputNode = runCatching {
            root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable && it.isVisibleToUser }
                ?: findBestMessageInputNode(root)
                ?: findNodeMatching(root) { it.isEditable && it.isVisibleToUser && it.isEnabled }
        }.getOrNull() ?: return PasteResult(false, "No text input box found on this screen.")

        val rect = Rect()
        runCatching { inputNode.getBoundsInScreen(rect) }
        val beforeText = runCatching { inputNode.text?.toString().orEmpty() }.getOrDefault("")
        val beforeLen = beforeText.length

        if (isOnScreenNonEmpty(rect)) {
            JarvisSystemBridge.recordTapCalibration(formatTapCalibrationLog("Input Box (Paste)", rect))
            tapAtCoordinates(rect.exactCenterX(), rect.exactCenterY())
        } else {
            runCatching { inputNode.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
        }
        runCatching { inputNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
        delay(150L)

        val refreshedInput = runCatching {
            val freshRoot = findApplicationRoot("") ?: rootInActiveWindow
            freshRoot?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
                ?: inputNode
        }.getOrDefault(inputNode)

        val pastedOk = runCatching {
            refreshedInput.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }.getOrDefault(false)
        delay(180L)

        runCatching { refreshedInput.refresh() }
        val afterText = runCatching { refreshedInput.text?.toString().orEmpty() }.getOrDefault("")
        val snippet = expectedText.trim().take(16)
        val verified = pastedOk && (
            afterText.length > beforeLen ||
                (snippet.isNotBlank() && afterText.contains(snippet, ignoreCase = true))
            )
        return if (verified) {
            PasteResult(true, "Pasted successfully.")
        } else {
            PasteResult(false, "App blocked direct paste or box did not accept text.")
        }
    }

    /**
     * Finds the on-screen bounding box of the best visible node matching [targetText]
     * without clicking it. Never returns empty (0,0,0,0) or off-screen rects.
     */
    fun findNodeBoundsByTarget(targetText: String): android.graphics.Rect? {
        return findBestVisibleNodeByTarget(targetText)?.bounds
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
        if (!x.isFinite() || !y.isFinite()) {
            if (cont.isActive) cont.resume(false)
            return@suspendCancellableCoroutine
        }
        val dm = resources.displayMetrics
        val maxW = dm.widthPixels.toFloat().coerceAtLeast(2f)
        val maxH = dm.heightPixels.toFloat().coerceAtLeast(2f)
        val safeX = x.coerceIn(1f, maxW - 1f)
        val safeY = y.coerceIn(1f, maxH - 1f)
        val dispatched = runCatching {
            val path = Path().apply {
                moveTo(safeX, safeY)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            dispatchGesture(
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
        }.getOrDefault(false)
        if (!dispatched && cont.isActive) {
            cont.resume(false)
        }
    }

    /**
     * Universal directional swipe / scroll via dispatchGesture so it works even on custom/canvas feeds (TikTok, Reels, etc.).
     */
    suspend fun swipeDirection(direction: String): Boolean = suspendCancellableCoroutine { cont ->
        val dispatched = runCatching {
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

            dispatchGesture(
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
        }.getOrDefault(false)
        if (!dispatched && cont.isActive) {
            cont.resume(false)
        }
    }

    /**
     * Gentle small downward scroll used as a loading-retry fallback when an element is just below the fold.
     */
    suspend fun scrollDownSmall(): Boolean = suspendCancellableCoroutine { cont ->
        val dispatched = runCatching {
            val dm = resources.displayMetrics
            val w = dm.widthPixels.toFloat().coerceAtLeast(480f)
            val h = dm.heightPixels.toFloat().coerceAtLeast(800f)
            val path = Path().apply {
                moveTo(w * 0.5f, h * 0.62f)
                lineTo(w * 0.5f, h * 0.42f)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 240L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            dispatchGesture(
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
        }.getOrDefault(false)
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

    fun scrollScreen(forward: Boolean): Boolean = runCatching {
        val root = rootInActiveWindow ?: return@runCatching false
        val scrollable = findNodeMatching(root) { it.isScrollable } ?: return@runCatching false
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        scrollable.performAction(action)
    }.getOrDefault(false)

    fun typeIntoField(text: String, targetHint: String? = null): Boolean = runCatching {
        val root = rootInActiveWindow ?: return@runCatching false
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
            ?: return@runCatching false

        targetNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                text
            )
        }
        targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }.getOrDefault(false)

    fun typeIntoFocusedField(text: String): Boolean = typeIntoField(text, null)

    /**
     * Reads ONLY the top toolbar title of the active external app window (never message bubbles)
     * so the Auto Chat banner shows the real contact or group name instead of "this contact".
     */
    fun getActiveChatHeaderInfo(preferredPackage: String = ""): ActiveChatHeaderInfo? = runCatching {
        val root = findApplicationRoot(preferredPackage) ?: return@runCatching null
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg.isBlank() || isIgnoredOverlayOrImePackage(pkg)) return@runCatching null

        val dm = resources.displayMetrics
        val screenH = dm.heightPixels.coerceAtLeast(800)
        val screenW = dm.widthPixels.coerceAtLeast(480)
        val minBottomPx = (screenH * 0.025f).toInt()
        val maxBottomPx = (screenH * 0.165f).toInt()
        val maxLeftPx = (screenW * 0.72f).toInt()

        // 1. Check well-known chat-header resource IDs first (fast & exact across WhatsApp/Telegram/IG/SMS)
        var matchedTitle = ""
        var matchedSubtitle = ""
        var visited = 0

        fun inspectKnownIds(node: AccessibilityNodeInfo) {
            if (visited >= 120 || (matchedTitle.isNotBlank() && matchedSubtitle.isNotBlank())) return
            visited++
            runCatching {
                val resName = node.viewIdResourceName.orEmpty().substringAfterLast('/').lowercase(Locale.US)
                if (resName.isNotEmpty()) {
                    val txt = node.text?.toString()?.trim().orEmpty()
                    if (txt.isNotBlank()) {
                        if (matchedTitle.isBlank() && HEADER_TITLE_IDS.any { resName == it || resName.endsWith(it) }) {
                            if (isPlausibleChatTitle(txt)) matchedTitle = txt
                        } else if (matchedSubtitle.isBlank() && HEADER_SUBTITLE_IDS.any { resName == it || resName.endsWith(it) }) {
                            matchedSubtitle = txt
                        }
                    }
                }
                for (i in 0 until node.childCount) {
                    val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
                    inspectKnownIds(child)
                }
            }
        }
        inspectKnownIds(root)

        // 2. Fallback: inspect visible top-toolbar text nodes only (never message area)
        if (matchedTitle.isBlank() || matchedSubtitle.isBlank()) {
            data class HeaderCandidate(val text: String, val top: Int, val left: Int, val height: Int)
            val candidates = mutableListOf<HeaderCandidate>()
            val rect = Rect()
            var count = 0
            fun scanToolbar(node: AccessibilityNodeInfo) {
                if (count >= 160 || candidates.size >= 8) return
                count++
                runCatching {
                    if (!node.isVisibleToUser) return@runCatching
                    node.getBoundsInScreen(rect)
                    if (rect.top > maxBottomPx) return@runCatching
                    val txt = node.text?.toString()?.trim().orEmpty()
                    if (txt.length in 2..48 &&
                        !node.isEditable &&
                        rect.bottom >= minBottomPx &&
                        rect.bottom <= maxBottomPx &&
                        rect.left <= maxLeftPx
                    ) {
                        candidates.add(HeaderCandidate(txt, rect.top, rect.left, rect.height()))
                    }
                    for (i in 0 until node.childCount) {
                        val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
                        scanToolbar(child)
                    }
                }
            }
            scanToolbar(root)
            val sorted = candidates.sortedWith(compareBy<HeaderCandidate> { it.top / 12 }.thenBy { it.left })
            for (cand in sorted) {
                if (matchedTitle.isBlank() && isPlausibleChatTitle(cand.text)) {
                    matchedTitle = cand.text
                } else if (matchedSubtitle.isBlank() && !cand.text.equals(matchedTitle, ignoreCase = true)) {
                    matchedSubtitle = cand.text
                }
            }
        }

        val subLower = matchedSubtitle.lowercase(Locale.US)
        val isLikelyGroup = subLower.contains(',') ||
            subLower.contains("member") ||
            subLower.contains("participant") ||
            subLower.contains("subscriber") ||
            subLower.contains("tap here for group") ||
            subLower.startsWith("you") ||
            subLower.endsWith("you")

        ActiveChatHeaderInfo(
            packageName = pkg,
            chatTitle = matchedTitle,
            isLikelyGroup = isLikelyGroup
        )
    }.getOrNull()

    /**
     * Auto Chat 3-step Accessibility send:
     * 1. Tap the message input box (bottom-most visible editable node, skipping search bars)
     * 2. Type ONE short reply (ACTION_SET_TEXT, with clipboard paste fallback)
     * 3. Tap the Send button (re-queried after typing because apps swap mic -> send dynamically)
     */
    suspend fun sendChatMessageViaAccessibility(
        targetPackage: String,
        replyText: String,
        isRestrictedSocialApp: Boolean = false
    ): ChatSendResult {
        val cleanReply = replyText.trim()
        if (cleanReply.isBlank()) {
            return ChatSendResult(false, "Reply text was empty", "type")
        }
        val blockedMsg = "App blocked auto-reply"
        val initialRoot = runCatching { findApplicationRoot(targetPackage) }.getOrNull()
            ?: return ChatSendResult(
                sent = false,
                error = if (isRestrictedSocialApp) blockedMsg else "Chat window not open",
                failedStep = "open"
            )

        // Step 1: Locate & tap the message box
        val messageBox = runCatching { findBestMessageInputNode(initialRoot) }.getOrNull()
            ?: return ChatSendResult(
                sent = false,
                error = if (isRestrictedSocialApp) blockedMsg else "Message box not found",
                failedStep = "tap_box"
            )

        val tappedBox = runCatching { messageBox.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false) ||
            runCatching { tryClickUpTree(messageBox) }.getOrDefault(false) ||
            run {
                val r = Rect()
                runCatching { messageBox.getBoundsInScreen(r) }
                !r.isEmpty && tapAtCoordinates(r.exactCenterX(), r.exactCenterY())
            }
        runCatching { messageBox.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
        val isFocusedNow = runCatching { messageBox.isFocused }.getOrDefault(false)
        if (!tappedBox && !isFocusedNow) {
            return ChatSendResult(
                sent = false,
                error = if (isRestrictedSocialApp) blockedMsg else "Could not tap message box",
                failedStep = "tap_box"
            )
        }

        delay(130L)

        // Step 2: Type reply into the message box
        val activeBox = runCatching {
            findApplicationRoot(targetPackage)?.let { r ->
                r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
                    ?: findBestMessageInputNode(r)
            }
        }.getOrNull() ?: messageBox

        val setArgs = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, cleanReply)
        }
        var typed = runCatching { activeBox.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, setArgs) }.getOrDefault(false)
        if (!typed) {
            typed = runCatching { pasteViaClipboardFallback(activeBox, cleanReply) }.getOrDefault(false)
        }
        if (!typed) {
            return ChatSendResult(
                sent = false,
                error = if (isRestrictedSocialApp) blockedMsg else "Could not type into message box",
                failedStep = "type"
            )
        }

        // Step 3: Wait briefly for mic -> Send button swap, then re-query & tap Send
        var sendNode: AccessibilityNodeInfo? = null
        for (attempt in 0 until 2) {
            delay(if (attempt == 0) 190L else 220L)
            val freshRoot = runCatching { findApplicationRoot(targetPackage) }.getOrNull() ?: continue
            sendNode = runCatching { findBestSendButtonNode(freshRoot) }.getOrNull()
            if (sendNode != null) break
        }
        if (sendNode == null) {
            return ChatSendResult(
                sent = false,
                error = if (isRestrictedSocialApp) blockedMsg else "Send button not found",
                failedStep = "send"
            )
        }

        val clickedSend = runCatching { tryClickUpTree(sendNode) }.getOrDefault(false) ||
            run {
                val r = Rect()
                runCatching { sendNode.getBoundsInScreen(r) }
                !r.isEmpty && tapAtCoordinates(r.exactCenterX(), r.exactCenterY())
            }
        if (!clickedSend) {
            return ChatSendResult(
                sent = false,
                error = if (isRestrictedSocialApp) blockedMsg else "Could not tap Send button",
                failedStep = "send"
            )
        }
        return ChatSendResult(sent = true)
    }

    /**
     * Real Accessibility flow to attach and send the newest image from Pictures/Mars:
     * 1. Tap Attach (+ / paperclip)
     * 2. Tap Gallery / Photos
     * 3. Select the newest recent image thumbnail (preferring Mars album if visible)
     * 4. Set optional caption if provided
     * 5. Tap Send button
     * 6. Verify picker dismissed / media node appeared before returning sent = true.
     */
    suspend fun sendImageViaAccessibility(
        targetPackage: String,
        imageCaption: String,
        isRestrictedSocialApp: Boolean = false
    ): ChatSendResult {
        val blockedMsg = "App blocked auto-send"
        val initialRoot = runCatching { findApplicationRoot(targetPackage) }.getOrNull()
            ?: return ChatSendResult(false, "Target chat window not open", "attach")

        // Step 1: Tap Attach / Paperclip / + button
        val attachNode = runCatching { findBestAttachButtonNode(initialRoot) }.getOrNull()
            ?: return ChatSendResult(
                sent = false,
                error = if (isRestrictedSocialApp) blockedMsg else "Attach button not found",
                failedStep = "attach"
            )
        val tappedAttach = clickNodeOrBounds(attachNode)
        if (!tappedAttach) {
            return ChatSendResult(
                sent = false,
                error = if (isRestrictedSocialApp) blockedMsg else "Could not tap Attach button",
                failedStep = "attach"
            )
        }
        delay(450L)

        // Step 2: Tap Gallery / Photos if a sheet appeared (some apps jump straight to picker)
        val sheetRoot = runCatching { findApplicationRoot(targetPackage) }.getOrNull()
        val galleryOption = sheetRoot?.let { runCatching { findGalleryOptionNode(it) }.getOrNull() }
        if (galleryOption != null) {
            val tappedGallery = clickNodeOrBounds(galleryOption)
            if (!tappedGallery) {
                return ChatSendResult(
                    sent = false,
                    error = if (isRestrictedSocialApp) blockedMsg else "Could not tap Gallery option",
                    failedStep = "gallery"
                )
            }
            delay(650L)
        }

        // Step 3: If album list shows "Mars", open it; then select the first/newest photo thumbnail
        val pickerRoot = runCatching { findApplicationRoot("") }.getOrNull()
            ?: return ChatSendResult(false, "Gallery picker did not open", "select")
        val marsAlbumNode = runCatching {
            findNodeMatching(pickerRoot) { n ->
                val t = n.text?.toString()?.trim().orEmpty()
                val d = n.contentDescription?.toString()?.trim().orEmpty()
                (t.equals("Mars", ignoreCase = true) || d.equals("Mars", ignoreCase = true)) && n.isVisibleToUser
            }
        }.getOrNull()
        if (marsAlbumNode != null) {
            clickNodeOrBounds(marsAlbumNode)
            delay(500L)
        }

        val gridRoot = runCatching { findApplicationRoot("") }.getOrNull() ?: pickerRoot
        val newestPhotoNode = runCatching { findNewestGalleryThumbnailNode(gridRoot) }.getOrNull()
            ?: return ChatSendResult(
                sent = false,
                error = if (isRestrictedSocialApp) blockedMsg else "No gallery photo thumbnail found",
                failedStep = "select"
            )
        val tappedPhoto = clickNodeOrBounds(newestPhotoNode)
        if (!tappedPhoto) {
            return ChatSendResult(
                sent = false,
                error = if (isRestrictedSocialApp) blockedMsg else "Could not select generated image",
                failedStep = "select"
            )
        }
        delay(550L)

        // Step 4: Optional caption
        val editorRoot = runCatching { findApplicationRoot(targetPackage) }.getOrNull()
            ?: runCatching { findApplicationRoot("") }.getOrNull()
            ?: return ChatSendResult(false, "Image editor did not open", "caption")

        if (imageCaption.isNotBlank()) {
            val captionBox = runCatching { findBestMessageInputNode(editorRoot) }.getOrNull()
            if (captionBox != null) {
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, imageCaption.take(240))
                }
                runCatching { captionBox.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }
                delay(180L)
            }
        }

        // Step 5: Tap Send button in image editor
        var sendNode: AccessibilityNodeInfo? = null
        for (attempt in 0 until 3) {
            val freshRoot = runCatching { findApplicationRoot(targetPackage) }.getOrNull()
                ?: runCatching { findApplicationRoot("") }.getOrNull()
            if (freshRoot != null) {
                sendNode = runCatching { findBestSendButtonNode(freshRoot) }.getOrNull()
                if (sendNode != null) break
            }
            delay(250L)
        }
        if (sendNode == null) {
            return ChatSendResult(
                sent = false,
                error = if (isRestrictedSocialApp) blockedMsg else "Send button not found after picking image",
                failedStep = "send"
            )
        }
        val tappedSend = clickNodeOrBounds(sendNode)
        if (!tappedSend) {
            return ChatSendResult(
                sent = false,
                error = if (isRestrictedSocialApp) blockedMsg else "Could not tap Send button",
                failedStep = "send"
            )
        }

        // Step 6: Verify we returned to chat view (attach button visible again or caption/image bubble shown)
        delay(750L)
        val afterRoot = runCatching { findApplicationRoot(targetPackage) }.getOrNull()
        val afterPkg = afterRoot?.packageName?.toString().orEmpty()
        val returnedToChat = afterRoot != null &&
            (targetPackage.isBlank() || afterPkg.equals(targetPackage, ignoreCase = true)) &&
            runCatching { findBestAttachButtonNode(afterRoot) != null }.getOrDefault(false)
        val captionShown = imageCaption.isNotBlank() && afterRoot != null && runCatching {
            val texts = mutableListOf<String>()
            collectVisibleText(afterRoot, texts, 40)
            texts.any { it.contains(imageCaption.take(20), ignoreCase = true) }
        }.getOrDefault(false)

        return if (returnedToChat || captionShown) {
            ChatSendResult(sent = true)
        } else {
            ChatSendResult(
                sent = false,
                error = if (isRestrictedSocialApp) blockedMsg else "Could not confirm image appeared in chat",
                failedStep = "verify"
            )
        }
    }

    private suspend fun clickNodeOrBounds(node: AccessibilityNodeInfo): Boolean {
        return runCatching { tryClickUpTree(node) }.getOrDefault(false) || run {
            val r = Rect()
            runCatching { node.getBoundsInScreen(r) }
            !r.isEmpty && tapAtCoordinates(r.exactCenterX(), r.exactCenterY())
        }
    }

    private fun findBestAttachButtonNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val dm = resources.displayMetrics
        val screenH = dm.heightPixels.coerceAtLeast(800)
        val attachKeywords = listOf("attach", "paperclip", "add media", "add attachment", "insert", "media")
        val rect = Rect()
        data class Scored(val node: AccessibilityNodeInfo, val score: Int)
        val hits = mutableListOf<Scored>()

        fun scan(node: AccessibilityNodeInfo) {
            if (!node.isEditable && node.isEnabled && node.isVisibleToUser && (node.isClickable || node.parent?.isClickable == true)) {
                val resId = node.viewIdResourceName.orEmpty().substringAfterLast('/').lowercase(Locale.US)
                val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
                val text = node.text?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
                val combined = "$resId $desc $text"
                val isAttach = attachKeywords.any { combined.contains(it) } ||
                    text == "+" || desc == "add" || desc == "more" && resId.contains("attach")
                if (isAttach && !combined.contains("send") && !combined.contains("voice") && !combined.contains("mic")) {
                    node.getBoundsInScreen(rect)
                    if (!rect.isEmpty && rect.centerY() > screenH * 0.45f) {
                        var score = 0
                        if (combined.contains("attach")) score += 60
                        if (rect.centerY() > screenH * 0.7f) score += 25
                        if (resId.contains("attach") || resId.contains("input_attach") || resId.contains("entry")) score += 20
                        hits.add(Scored(node, score))
                    }
                }
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                scan(child)
            }
        }
        scan(root)
        return hits.maxByOrNull { it.score }?.node
    }

    private fun findGalleryOptionNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val keywords = listOf("gallery", "photos", "photo", "image", "images", "album", "media picker")
        return findNodeMatching(root) { node ->
            if (!node.isVisibleToUser || !node.isEnabled) return@findNodeMatching false
            val text = node.text?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
            val resId = node.viewIdResourceName.orEmpty().substringAfterLast('/').lowercase(Locale.US)
            val isMatch = text in keywords || desc in keywords || keywords.any { kw ->
                text == kw || desc.startsWith(kw) || (kw.length >= 5 && resId.contains(kw))
            }
            isMatch && (node.isClickable || node.parent?.isClickable == true)
        }
    }

    private fun findNewestGalleryThumbnailNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels.coerceAtLeast(480)
        val screenH = dm.heightPixels.coerceAtLeast(800)
        val minTile = (screenW * 0.14f).toInt().coerceAtLeast(60)
        val rect = Rect()
        data class Tile(val node: AccessibilityNodeInfo, val top: Int, val left: Int, val score: Int)
        val tiles = mutableListOf<Tile>()

        fun scan(node: AccessibilityNodeInfo) {
            if (node.isVisibleToUser && node.isEnabled && (node.isClickable || node.parent?.isClickable == true)) {
                val cls = node.className?.toString().orEmpty()
                val resId = node.viewIdResourceName.orEmpty().substringAfterLast('/').lowercase(Locale.US)
                val desc = node.contentDescription?.toString()?.lowercase(Locale.US).orEmpty()
                node.getBoundsInScreen(rect)
                val isSquareishTile = rect.width() >= minTile && rect.height() >= minTile &&
                    rect.width() <= screenW * 0.6f && rect.height() <= screenH * 0.45f &&
                    rect.top > screenH * 0.12f
                val looksLikeMedia = cls.contains("Image", ignoreCase = true) ||
                    resId.contains("thumb") || resId.contains("photo") || resId.contains("media") ||
                    resId.contains("gallery") || desc.contains("photo") || desc.contains("image") ||
                    desc.contains("mars_image")
                if (isSquareishTile && looksLikeMedia && !desc.contains("camera") && !desc.contains("close") && !desc.contains("back")) {
                    var score = 0
                    if (desc.contains("mars_image")) score += 100
                    if (desc.contains("photo") || desc.contains("image")) score += 30
                    if (resId.contains("thumb") || resId.contains("photo")) score += 25
                    tiles.add(Tile(node, rect.top, rect.left, score))
                }
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                scan(child)
            }
        }
        scan(root)
        return tiles.minWithOrNull(
            compareByDescending<Tile> { it.score }.thenBy { it.top }.thenBy { it.left }
        )?.node
    }

    private suspend fun pasteViaClipboardFallback(node: AccessibilityNodeInfo, text: String): Boolean {
        return withContext(Dispatchers.Main.immediate) {
            runCatching {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return@runCatching false
                val previous = cm.primaryClip
                cm.setPrimaryClip(ClipData.newPlainText("Mars Reply", text))
                node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                val pasted = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                if (previous != null) {
                    cm.setPrimaryClip(previous)
                }
                pasted
            }.getOrDefault(false)
        }
    }

    private fun findApplicationRoot(targetPackage: String): AccessibilityNodeInfo? {
        val active = rootInActiveWindow
        val activePkg = active?.packageName?.toString().orEmpty()
        if (active != null && activePkg.isNotBlank() && !isIgnoredOverlayOrImePackage(activePkg)) {
            if (targetPackage.isBlank() || activePkg.equals(targetPackage, ignoreCase = true)) {
                return active
            }
        }
        val windowList = runCatching { windows }.getOrNull().orEmpty()
        if (targetPackage.isNotBlank()) {
            val exact = windowList
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .sortedByDescending { (if (it.isActive) 2 else 0) + (if (it.isFocused) 1 else 0) }
                .firstNotNullOfOrNull { win ->
                    win.root?.takeIf { it.packageName?.toString().equals(targetPackage, ignoreCase = true) }
                }
            if (exact != null) return exact
        }
        val anyApp = windowList
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedByDescending { (if (it.isActive) 2 else 0) + (if (it.isFocused) 1 else 0) }
            .firstNotNullOfOrNull { win ->
                win.root?.takeIf {
                    val p = it.packageName?.toString().orEmpty()
                    p.isNotBlank() && !isIgnoredOverlayOrImePackage(p)
                }
            }
        return anyApp ?: active?.takeIf { !isIgnoredOverlayOrImePackage(activePkg) }
    }

    private fun findBestMessageInputNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val dm = resources.displayMetrics
        val screenH = dm.heightPixels.coerceAtLeast(800)
        data class ScoredNode(val node: AccessibilityNodeInfo, val score: Int, val centerY: Int)
        val matches = mutableListOf<ScoredNode>()
        val rect = Rect()

        fun scan(node: AccessibilityNodeInfo) {
            val cls = node.className?.toString().orEmpty()
            val editableLike = node.isEditable ||
                cls.contains("EditText", ignoreCase = true) ||
                cls.contains("AutoCompleteTextView", ignoreCase = true)
            if (editableLike && node.isEnabled && node.isVisibleToUser) {
                node.getBoundsInScreen(rect)
                if (!rect.isEmpty && rect.width() > 40 && rect.height() > 16) {
                    val resId = node.viewIdResourceName.orEmpty().substringAfterLast('/').lowercase(Locale.US)
                    val desc = node.contentDescription?.toString()?.lowercase(Locale.US).orEmpty()
                    val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        node.hintText?.toString()?.lowercase(Locale.US).orEmpty()
                    } else {
                        ""
                    }
                    val combined = "$resId $desc $hint"
                    val isSearchField = combined.contains("search") || combined.contains("meta ai")
                    if (!isSearchField || rect.centerY() > screenH * 0.45f) {
                        var score = 0
                        if (rect.centerY() > screenH * 0.35f) score += 40
                        if (rect.centerY() > screenH * 0.50f) score += 20
                        if (MESSAGE_INPUT_HINTS.any { combined.contains(it) }) score += 50
                        if (node.isEditable) score += 20
                        if (isSearchField) score -= 80
                        if (node.isFocused) score += 10
                        matches.add(ScoredNode(node, score, rect.centerY()))
                    }
                }
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                scan(child)
            }
        }
        scan(root)
        return matches.maxWithOrNull(compareBy<ScoredNode> { it.score }.thenBy { it.centerY })?.node
    }

    private fun findBestSendButtonNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels.coerceAtLeast(480)
        val screenH = dm.heightPixels.coerceAtLeast(800)
        data class ScoredNode(val node: AccessibilityNodeInfo, val score: Int, val centerY: Int, val centerX: Int)
        val matches = mutableListOf<ScoredNode>()
        val rect = Rect()

        fun scan(node: AccessibilityNodeInfo) {
            if (!node.isEditable && node.isEnabled && node.isVisibleToUser) {
                val resId = node.viewIdResourceName.orEmpty().substringAfterLast('/').lowercase(Locale.US)
                val text = node.text?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
                val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
                val combined = "$resId $text $desc"

                val hasForbidden = SEND_EXCLUDE_HINTS.any { combined.contains(it) } ||
                    resId.contains("sender")
                if (!hasForbidden && (node.isClickable || node.parent?.isClickable == true)) {
                    val exactLabel = text in SEND_EXACT_LABELS || desc in SEND_EXACT_LABELS
                    val startsSend = desc.startsWith("send") || text == "send"
                    val idMatch = resId == "send" || SEND_RESOURCE_IDS.any { resId == it || (it.length > 4 && resId.contains(it)) }
                    if (exactLabel || startsSend || idMatch) {
                        node.getBoundsInScreen(rect)
                        if (!rect.isEmpty && rect.width() >= 12 && rect.height() >= 12) {
                            var score = 0
                            if (idMatch) score += 60
                            if (exactLabel) score += 45
                            if (startsSend) score += 25
                            if (rect.centerY() > screenH * 0.32f) score += 35
                            if (rect.centerX() > screenW * 0.50f) score += 25
                            if (node.isClickable) score += 15
                            matches.add(ScoredNode(node, score, rect.centerY(), rect.centerX()))
                        }
                    }
                }
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                scan(child)
            }
        }
        scan(root)
        return matches.maxWithOrNull(
            compareBy<ScoredNode> { it.score }.thenBy { it.centerY }.thenBy { it.centerX }
        )?.node
    }

    private fun isIgnoredOverlayOrImePackage(pkg: String): Boolean {
        val lower = pkg.lowercase(Locale.US)
        return pkg == packageName ||
            lower == "com.android.systemui" ||
            lower.contains("inputmethod") ||
            lower.contains("honeyboard") ||
            lower.contains("swiftkey") ||
            lower.contains("gboard")
    }

    private fun isPlausibleChatTitle(text: String): Boolean {
        val clean = text.trim()
        if (clean.length !in 2..48) return false
        val lower = clean.lowercase(Locale.US)
        if (lower in HEADER_CHROME_IGNORE) return false
        if (lower.startsWith("last seen") ||
            lower.startsWith("tap here for") ||
            lower.startsWith("ask meta ai") ||
            lower.endsWith(" online") ||
            lower == "online" ||
            lower == "typing..." ||
            lower.endsWith("typing...") ||
            lower.contains(" unread")
        ) {
            return false
        }
        if (TIME_OR_STATUS_REGEX.matches(clean)) return false
        return true
    }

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

    companion object {
        private const val AUTO_SNAPSHOT_THROTTLE_MS = 2_500L

        private val TIME_OR_STATUS_REGEX = Regex(
            "^(\\d{1,2}:\\d{2}(\\s?[APap][Mm])?|\\d{1,3}%|5G|4G|LTE|3G|Wi-?Fi|\\d+)$"
        )
        private val HEADER_TITLE_IDS = listOf(
            "conversation_contact_name",
            "conversation_title",
            "row_thread_header_title",
            "header_title",
            "toolbar_title",
            "action_bar_title",
            "title_text_view",
            "tv_title",
            "chat_title",
            "contact_name",
            "name_text_view",
            "recipient_name"
        )
        private val HEADER_SUBTITLE_IDS = listOf(
            "conversation_contact_status",
            "toolbar_subtitle",
            "header_subtitle",
            "subtitle_text_view",
            "tv_subtitle"
        )
        private val HEADER_CHROME_IGNORE = setOf(
            "whatsapp", "whatsapp business", "telegram", "instagram", "tiktok", "messages",
            "messenger", "chats", "chat", "updates", "status", "calls", "communities",
            "channels", "archived", "locked chats", "navigate up", "back", "search",
            "call", "voice call", "video call", "more options", "camera", "new chat",
            "settings", "meta ai", "direct", "inbox", "requests", "notes", "all",
            "unread", "favorites", "favourites", "groups", "contacts", "close", "info"
        )
        private val MESSAGE_INPUT_HINTS = listOf(
            "entry", "message", "msg", "composer", "compose", "input", "chat",
            "reply", "sms_compose", "send_message", "text_box", "write", "type"
        )
        private val SEND_RESOURCE_IDS = listOf(
            "send", "send_btn", "send_button", "btn_send", "send_message_button",
            "row_thread_composer_button_send", "direct_thread_send", "chat_send",
            "im_send", "message_send", "send_icon", "compose_send", "send_message_button_icon"
        )
        private val SEND_EXACT_LABELS = setOf(
            "send", "send message", "send sms", "send mms", "send reply", "reply", "post"
        )
        private val SEND_EXCLUDE_HINTS = listOf(
            "voice", "record", "mic", "audio", "money", "pay", "gift", "photo",
            "image", "gallery", "location", "attach", "camera", "emoji", "sticker",
            "gif", "video note", "like", "heart", "wave", "thumbs"
        )
    }
}
