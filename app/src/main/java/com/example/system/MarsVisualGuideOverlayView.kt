package com.example.system

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import kotlin.math.max
import kotlin.math.min

/**
 * Full-screen non-touchable overlay drawing:
 * 1) A smooth desktop-style mouse cursor arrow for UI automation taps/actions (aligned strictly
 *    using raw screen coordinates minus the overlay window's on-screen origin).
 * 2) A light-blue drag-selection highlight box for quick text selection.
 * 3) A Game-Style Spotlight cutout: dims everything outside the target rect to 80% black while
 *    leaving the target area 100% bright, with a glowing pulsing 3dp cyan border and a floating
 *    label strictly above or below the target (never covering it).
 * 4) A crisp floating "Copied" pill confirmation near the orb/top-center area.
 */
class MarsVisualGuideOverlayView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity
    private val mainHandler = Handler(Looper.getMainLooper())
    private val interpolator = AccelerateDecelerateInterpolator()

    // Offset subtracted from all raw AccessibilityNodeInfo.getBoundsInScreen coordinates
    // so overlay graphics align pixel-for-pixel even with cutouts/status bars/multi-window.
    private val winLoc = IntArray(2)

    private var cursorX: Float = resources.displayMetrics.widthPixels * 0.5f
    private var cursorY: Float = resources.displayMetrics.heightPixels * 0.72f
    private var cursorVisible: Boolean = false
    private var cursorAlpha: Float = 0f

    private var rippleRadius: Float = 0f
    private var rippleAlpha: Float = 0f
    private var rippleX: Float = 0f
    private var rippleY: Float = 0f

    private var highlightVisible: Boolean = false
    private var highlightAlpha: Float = 1f
    private val highlightRect = RectF()
    private val highlightCornerRadius = 4f * density

    // Game-style Spotlight state
    private var spotlightVisible: Boolean = false
    private var spotlightDimOutside: Boolean = true
    private var spotlightLabel: String = ""
    private var spotlightPulsePhase: Float = 0f
    private val spotlightRect = RectF()
    private val spotlightDrawRect = RectF()
    private val spotlightCornerRadius = 10f * density
    private val spotlightPad = 4f * density
    private var spotlightPulseAnimator: ValueAnimator? = null
    private var pendingSpotlightHideRunnable: Runnable? = null

    // Floating "Copied" pill state
    private var copiedPillVisible: Boolean = false
    private var copiedPillText: String = ""
    private var copiedPillAlpha: Float = 0f
    private var pendingCopiedHideRunnable: Runnable? = null

    private val activeAnimators = mutableListOf<Animator>()
    private var pendingFadeRunnable: Runnable? = null

    private val cursorPath = Path().apply {
        val s = density * 1.15f
        moveTo(0f, 0f)
        lineTo(0f, 22f * s)
        lineTo(5.6f * s, 16.8f * s)
        lineTo(10.2f * s, 25.5f * s)
        lineTo(13.6f * s, 23.7f * s)
        lineTo(9.0f * s, 15.0f * s)
        lineTo(16.6f * s, 15.0f * s)
        close()
    }

    private val cursorShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(95, 0, 0, 0)
    }

    private val cursorFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private val cursorStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
        strokeJoin = Paint.Join.ROUND
        color = Color.rgb(18, 18, 18)
    }

    private val cursorAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.9f * density
        strokeJoin = Paint.Join.ROUND
        color = Color.rgb(250, 204, 21)
    }

    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * density
        color = Color.rgb(56, 189, 248)
    }

    private val highlightFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(64, 56, 189, 248)
    }

    private val highlightBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        color = Color.argb(225, 56, 189, 248)
    }

    // Spotlight paints
    private val dimLayerPaint = Paint().apply {
        color = Color.argb(204, 0, 0, 0) // 80% black dim so rest of screen ~20% brightness
        style = Paint.Style.FILL
    }

    private val clearCutoutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        style = Paint.Style.FILL
    }

    private val spotlightGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 8f * density
        color = Color.argb(95, 34, 211, 238) // Soft outer cyan glow
    }

    private val spotlightBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        color = Color.rgb(34, 211, 238) // Bright cyan 3dp border
    }

    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(238, 10, 18, 30)
    }

    private val labelBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * density
        color = Color.argb(230, 56, 189, 248)
    }

    private val labelTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13.5f * scaledDensity
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val copiedBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(242, 16, 185, 129) // Crisp emerald pill
    }

    private val copiedBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = Color.argb(255, 209, 250, 229)
    }

    private val copiedTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13.5f * scaledDensity
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = GONE
    }

    private fun updateVisibility() {
        val anyVisible = cursorVisible || highlightVisible || spotlightVisible || copiedPillVisible || rippleAlpha > 0.01f
        visibility = if (anyVisible) VISIBLE else GONE
    }

    fun moveAndTap(targetX: Float, targetY: Float, showPointer: Boolean) {
        mainHandler.post {
            cancelPendingFade()
            cancelAnimations()
            if (!showPointer) {
                cursorVisible = false
                cursorAlpha = 0f
                playTapRipple(targetX, targetY)
                updateVisibility()
                invalidate()
                return@post
            }

            visibility = VISIBLE
            val startX = if (cursorVisible && cursorAlpha > 0.05f) cursorX else targetX
            val startY = if (cursorVisible && cursorAlpha > 0.05f) cursorY else targetY
            cursorVisible = true
            cursorAlpha = 1f

            if (startX == targetX && startY == targetY) {
                cursorX = targetX
                cursorY = targetY
                playTapRipple(targetX, targetY)
                schedulePointerFadeOut(delayMs = 420L)
                invalidate()
                return@post
            }

            val moveAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 280L
                interpolator = this@MarsVisualGuideOverlayView.interpolator
                addUpdateListener { anim ->
                    val t = anim.animatedValue as Float
                    cursorX = startX + (targetX - startX) * t
                    cursorY = startY + (targetY - startY) * t
                    invalidate()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        playTapRipple(targetX, targetY)
                        schedulePointerFadeOut(delayMs = 420L)
                    }
                })
            }
            trackAndStart(moveAnim)
        }
    }

    fun dragHighlight(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        showPointer: Boolean,
        showHighlight: Boolean
    ) {
        mainHandler.post {
            cancelPendingFade()
            cancelAnimations()
            if (!showPointer && !showHighlight) {
                hideAllInternal()
                return@post
            }

            visibility = VISIBLE
            highlightVisible = showHighlight
            highlightAlpha = 1f
            highlightRect.set(startX, startY, startX, startY)

            val fromX = if (cursorVisible && cursorAlpha > 0.05f) cursorX else max(24f, startX - 36f * density)
            val fromY = if (cursorVisible && cursorAlpha > 0.05f) cursorY else max(24f, startY - 24f * density)
            cursorVisible = showPointer
            cursorAlpha = if (showPointer) 1f else 0f

            val moveToStart = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 240L
                interpolator = this@MarsVisualGuideOverlayView.interpolator
                addUpdateListener { anim ->
                    val t = anim.animatedValue as Float
                    cursorX = fromX + (startX - fromX) * t
                    cursorY = fromY + (startY - fromY) * t
                    invalidate()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        val dragAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                            startDelay = 60L
                            duration = 460L
                            interpolator = this@MarsVisualGuideOverlayView.interpolator
                            addUpdateListener { anim ->
                                val t = anim.animatedValue as Float
                                val curX = startX + (endX - startX) * t
                                val curY = startY + (endY - startY) * t
                                cursorX = curX
                                cursorY = curY
                                if (showHighlight) {
                                    highlightRect.set(
                                        min(startX, curX),
                                        min(startY, curY),
                                        max(startX, curX),
                                        max(startY, curY)
                                    )
                                }
                                invalidate()
                            }
                        }
                        trackAndStart(dragAnim)
                    }
                })
            }
            trackAndStart(moveToStart)
        }
    }

    /**
     * Game-style Spotlight: dims everything outside the target rect to 80% black (leaving the
     * target 100% bright via PorterDuff.Mode.CLEAR), draws a bright pulsing 3dp cyan border with
     * soft outer glow, and renders [label] strictly above or below the target.
     */
    fun showSpotlight(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        label: String,
        dimOutside: Boolean,
        pulse: Boolean,
        autoHideMs: Long
    ) {
        mainHandler.post {
            cancelPendingSpotlightHide()
            stopSpotlightPulse()
            // Clear stale drag highlight / cursor so nothing competes with the spotlight
            highlightVisible = false
            highlightAlpha = 0f
            highlightRect.setEmpty()
            cursorVisible = false
            cursorAlpha = 0f

            val safeLeft = min(left, right)
            val safeRight = max(left, right)
            val safeTop = min(top, bottom)
            val safeBottom = max(top, bottom)
            if (safeRight - safeLeft < 4f || safeBottom - safeTop < 4f) {
                hideSpotlightInternal()
                return@post
            }

            spotlightRect.set(safeLeft, safeTop, safeRight, safeBottom)
            spotlightLabel = label.trim()
            spotlightDimOutside = dimOutside
            spotlightVisible = true
            spotlightPulsePhase = 0f
            visibility = VISIBLE

            if (pulse) {
                spotlightPulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 880L
                    repeatMode = ValueAnimator.REVERSE
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = this@MarsVisualGuideOverlayView.interpolator
                    addUpdateListener { anim ->
                        spotlightPulsePhase = anim.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }

            if (autoHideMs > 0L) {
                val r = Runnable { hideSpotlightInternal() }
                pendingSpotlightHideRunnable = r
                mainHandler.postDelayed(r, autoHideMs)
            }
            invalidate()
        }
    }

    fun showCopiedPill(text: String, durationMs: Long = 1_500L) {
        mainHandler.post {
            cancelPendingCopiedHide()
            copiedPillText = text.ifBlank { "Copied" }
            copiedPillVisible = true
            copiedPillAlpha = 1f
            visibility = VISIBLE
            invalidate()

            val hideRunnable = Runnable {
                val fade = ValueAnimator.ofFloat(copiedPillAlpha, 0f).apply {
                    duration = 220L
                    addUpdateListener {
                        copiedPillAlpha = it.animatedValue as Float
                        invalidate()
                    }
                    addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            copiedPillVisible = false
                            copiedPillAlpha = 0f
                            updateVisibility()
                            invalidate()
                        }
                    })
                }
                trackAndStart(fade)
            }
            pendingCopiedHideRunnable = hideRunnable
            mainHandler.postDelayed(hideRunnable, durationMs.coerceAtLeast(400L))
        }
    }

    fun hideAll() {
        mainHandler.post { hideAllInternal() }
    }

    private fun hideSpotlightInternal() {
        cancelPendingSpotlightHide()
        stopSpotlightPulse()
        spotlightVisible = false
        spotlightLabel = ""
        spotlightRect.setEmpty()
        updateVisibility()
        invalidate()
    }

    private fun hideAllInternal() {
        cancelPendingFade()
        cancelPendingSpotlightHide()
        stopSpotlightPulse()
        cancelAnimations()
        cursorVisible = false
        cursorAlpha = 0f
        highlightVisible = false
        highlightAlpha = 0f
        spotlightVisible = false
        spotlightLabel = ""
        spotlightRect.setEmpty()
        rippleAlpha = 0f
        highlightRect.setEmpty()
        // Note: keep an active transient copied pill visible until its 1.5s fade finishes,
        // unless nothing else is showing.
        updateVisibility()
        invalidate()
    }

    private fun playTapRipple(x: Float, y: Float) {
        rippleX = x
        rippleY = y
        rippleAlpha = 0.9f
        visibility = VISIBLE
        val maxRadius = 24f * density
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260L
            interpolator = this@MarsVisualGuideOverlayView.interpolator
            addUpdateListener {
                val t = it.animatedValue as Float
                rippleRadius = 4f * density + maxRadius * t
                rippleAlpha = (1f - t) * 0.9f
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    rippleAlpha = 0f
                    updateVisibility()
                    invalidate()
                }
            })
        }
        trackAndStart(anim)
    }

    private fun schedulePointerFadeOut(delayMs: Long) {
        cancelPendingFade()
        val runnable = Runnable {
            val fadeAnim = ValueAnimator.ofFloat(cursorAlpha, 0f).apply {
                duration = 200L
                addUpdateListener {
                    cursorAlpha = it.animatedValue as Float
                    invalidate()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        cursorVisible = false
                        cursorAlpha = 0f
                        updateVisibility()
                        invalidate()
                    }
                })
            }
            trackAndStart(fadeAnim)
        }
        pendingFadeRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun trackAndStart(animator: Animator) {
        activeAnimators.add(animator)
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                activeAnimators.remove(animation)
            }

            override fun onAnimationCancel(animation: Animator) {
                activeAnimators.remove(animation)
            }
        })
        animator.start()
    }

    private fun cancelAnimations() {
        val snapshot = activeAnimators.toList()
        activeAnimators.clear()
        snapshot.forEach { it.cancel() }
    }

    private fun stopSpotlightPulse() {
        spotlightPulseAnimator?.cancel()
        spotlightPulseAnimator = null
    }

    private fun cancelPendingFade() {
        pendingFadeRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingFadeRunnable = null
    }

    private fun cancelPendingSpotlightHide() {
        pendingSpotlightHideRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingSpotlightHideRunnable = null
    }

    private fun cancelPendingCopiedHide() {
        pendingCopiedHideRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingCopiedHideRunnable = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val viewW = width.toFloat().coerceAtLeast(1f)
        val viewH = height.toFloat().coerceAtLeast(1f)

        // Exact pixel alignment with AccessibilityNodeInfo.getBoundsInScreen(rect)
        getLocationOnScreen(winLoc)
        val offsetX = winLoc[0].toFloat()
        val offsetY = winLoc[1].toFloat()

        // 1. Game-Style Spotlight (80% dim outside + 100% bright cutout + pulsing cyan border + label)
        if (spotlightVisible && !spotlightRect.isEmpty) {
            spotlightDrawRect.set(
                (spotlightRect.left - spotlightPad - offsetX).coerceIn(2f * density, viewW - 2f * density),
                (spotlightRect.top - spotlightPad - offsetY).coerceIn(2f * density, viewH - 2f * density),
                (spotlightRect.right + spotlightPad - offsetX).coerceIn(2f * density, viewW - 2f * density),
                (spotlightRect.bottom + spotlightPad - offsetY).coerceIn(2f * density, viewH - 2f * density)
            )
            if (spotlightDrawRect.width() > 4f && spotlightDrawRect.height() > 4f) {
                if (spotlightDimOutside) {
                    val saveId = canvas.saveLayer(0f, 0f, viewW, viewH, null)
                    canvas.drawRect(0f, 0f, viewW, viewH, dimLayerPaint)
                    canvas.drawRoundRect(
                        spotlightDrawRect,
                        spotlightCornerRadius,
                        spotlightCornerRadius,
                        clearCutoutPaint
                    )
                    canvas.restoreToCount(saveId)
                }

                // Soft pulsing outer glow + crisp 3dp cyan border
                val glowStroke = (6f + 6f * spotlightPulsePhase) * density
                val glowAlpha = (70 + (75 * spotlightPulsePhase).toInt()).coerceIn(40, 180)
                spotlightGlowPaint.strokeWidth = glowStroke
                spotlightGlowPaint.alpha = glowAlpha
                canvas.drawRoundRect(
                    spotlightDrawRect,
                    spotlightCornerRadius,
                    spotlightCornerRadius,
                    spotlightGlowPaint
                )

                spotlightBorderPaint.strokeWidth = (3f + 0.8f * spotlightPulsePhase) * density
                spotlightBorderPaint.color = if (spotlightDimOutside) {
                    Color.rgb(34, 211, 238)
                } else {
                    Color.rgb(16, 185, 129) // Emerald border-only flash for Copy confirmation
                }
                canvas.drawRoundRect(
                    spotlightDrawRect,
                    spotlightCornerRadius,
                    spotlightCornerRadius,
                    spotlightBorderPaint
                )

                if (spotlightLabel.isNotBlank()) {
                    drawSpotlightLabel(canvas, spotlightDrawRect, spotlightLabel, viewW, viewH)
                }
            }
        }

        // 2. Legacy drag-selection highlight box
        if (highlightVisible && highlightAlpha > 0.01f && !highlightRect.isEmpty) {
            val localHighlight = RectF(
                highlightRect.left - offsetX,
                highlightRect.top - offsetY,
                highlightRect.right - offsetX,
                highlightRect.bottom - offsetY
            )
            highlightFillPaint.alpha = (64 * highlightAlpha).toInt().coerceIn(0, 255)
            highlightBorderPaint.alpha = (225 * highlightAlpha).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(localHighlight, highlightCornerRadius, highlightCornerRadius, highlightFillPaint)
            canvas.drawRoundRect(localHighlight, highlightCornerRadius, highlightCornerRadius, highlightBorderPaint)
        }

        // 3. Tap ripple strictly centered on tapped raw bounds
        if (rippleAlpha > 0.01f) {
            ripplePaint.alpha = (rippleAlpha * 255).toInt().coerceIn(0, 255)
            canvas.drawCircle(rippleX - offsetX, rippleY - offsetY, rippleRadius, ripplePaint)
        }

        // 4. Desktop-style mouse cursor arrow (when explicitly shown)
        if (cursorVisible && cursorAlpha > 0.01f) {
            val cx = cursorX - offsetX
            val cy = cursorY - offsetY
            val a = cursorAlpha.coerceIn(0f, 1f)
            canvas.save()
            canvas.translate(cx + 1.5f * density, cy + 2f * density)
            cursorShadowPaint.alpha = (95 * a).toInt()
            canvas.drawPath(cursorPath, cursorShadowPaint)
            canvas.restore()

            canvas.save()
            canvas.translate(cx, cy)
            cursorFillPaint.alpha = (255 * a).toInt()
            cursorStrokePaint.alpha = (245 * a).toInt()
            cursorAccentPaint.alpha = (200 * a).toInt()
            canvas.drawPath(cursorPath, cursorFillPaint)
            canvas.drawPath(cursorPath, cursorStrokePaint)
            canvas.drawPath(cursorPath, cursorAccentPaint)
            canvas.restore()
        }

        // 5. Floating "Copied" pill confirmation near top-center / orb area
        if (copiedPillVisible && copiedPillAlpha > 0.01f && copiedPillText.isNotBlank()) {
            drawCopiedPill(canvas, copiedPillText, copiedPillAlpha, viewW)
        }
    }

    private fun drawSpotlightLabel(
        canvas: Canvas,
        target: RectF,
        label: String,
        viewW: Float,
        viewH: Float
    ) {
        val marginH = 16f * density
        val padH = 14f * density
        val padV = 10f * density
        val gap = 12f * density
        val maxTextW = (viewW - marginH * 2f - padH * 2f).toInt().coerceAtLeast(120)

        val layout = StaticLayout.Builder
            .obtain(label, 0, label.length, labelTextPaint, maxTextW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(2f * density, 1f)
            .setIncludePad(false)
            .build()

        var contentW = 0f
        for (i in 0 until layout.lineCount) {
            contentW = max(contentW, layout.getLineWidth(i))
        }
        val boxW = (contentW + padH * 2f).coerceAtMost(viewW - marginH * 2f)
        val boxH = layout.height + padV * 2f

        val spaceAbove = target.top - gap - (28f * density)
        val spaceBelow = viewH - target.bottom - gap - (28f * density)
        val placeBelow = when {
            spaceBelow >= boxH && spaceBelow >= spaceAbove -> true
            spaceAbove >= boxH -> false
            else -> spaceBelow >= spaceAbove
        }

        val desiredLeft = target.centerX() - boxW / 2f
        val boxLeft = desiredLeft.coerceIn(marginH, max(marginH, viewW - marginH - boxW))
        val boxTop = if (placeBelow) {
            (target.bottom + gap).coerceAtMost(max(8f * density, viewH - boxH - 12f * density))
        } else {
            (target.top - gap - boxH).coerceAtLeast(12f * density)
        }

        val pillRect = RectF(boxLeft, boxTop, boxLeft + boxW, boxTop + boxH)
        val r = 14f * density
        canvas.drawRoundRect(pillRect, r, r, labelBgPaint)
        canvas.drawRoundRect(pillRect, r, r, labelBorderPaint)

        canvas.save()
        canvas.translate(boxLeft + padH, boxTop + padV)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawCopiedPill(
        canvas: Canvas,
        text: String,
        alpha: Float,
        viewW: Float
    ) {
        val padH = 18f * density
        val padV = 10f * density
        val textW = copiedTextPaint.measureText(text)
        val pillW = (textW + padH * 2f).coerceAtMost(viewW - 32f * density)
        val pillH = copiedTextPaint.fontSpacing + padV * 1.4f
        val left = (viewW - pillW) / 2f
        val top = 92f * density
        val rect = RectF(left, top, left + pillW, top + pillH)
        val corner = pillH / 2f

        val a = alpha.coerceIn(0f, 1f)
        copiedBgPaint.alpha = (242 * a).toInt()
        copiedBorderPaint.alpha = (255 * a).toInt()
        copiedTextPaint.alpha = (255 * a).toInt()

        canvas.drawRoundRect(rect, corner, corner, copiedBgPaint)
        canvas.drawRoundRect(rect, corner, corner, copiedBorderPaint)

        val baseline = rect.centerY() - (copiedTextPaint.descent() + copiedTextPaint.ascent()) / 2f
        canvas.drawText(text, rect.centerX() - textW / 2f, baseline, copiedTextPaint)
    }

    override fun onDetachedFromWindow() {
        cancelPendingFade()
        cancelPendingSpotlightHide()
        stopSpotlightPulse()
        cancelPendingCopiedHide()
        cancelAnimations()
        super.onDetachedFromWindow()
    }
}
