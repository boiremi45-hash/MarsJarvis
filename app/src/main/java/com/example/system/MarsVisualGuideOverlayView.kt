package com.example.system

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import kotlin.math.max
import kotlin.math.min

/**
 * Full-screen non-touchable overlay drawing:
 * 1) A smooth desktop-style mouse cursor arrow for UI automation taps/actions.
 * 2) A light-blue drag-selection highlight box strictly for Explain Mode.
 */
class MarsVisualGuideOverlayView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private val mainHandler = Handler(Looper.getMainLooper())
    private val interpolator = AccelerateDecelerateInterpolator()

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
        color = Color.rgb(250, 204, 21) // Subtle Mars gold rim
    }

    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        color = Color.rgb(250, 204, 21)
    }

    private val highlightFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(64, 56, 189, 248) // #38BDF8 @ ~0.25 alpha
    }

    private val highlightBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = Color.argb(215, 56, 189, 248)
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = GONE
    }

    fun moveAndTap(targetX: Float, targetY: Float, showPointer: Boolean) {
        mainHandler.post {
            cancelPendingFade()
            cancelAnimations()
            if (!showPointer) {
                cursorVisible = false
                cursorAlpha = 0f
                if (!highlightVisible) visibility = GONE
                invalidate()
                return@post
            }

            visibility = VISIBLE
            val startX = if (cursorVisible && cursorAlpha > 0.05f) cursorX else resources.displayMetrics.widthPixels * 0.5f
            val startY = if (cursorVisible && cursorAlpha > 0.05f) cursorY else resources.displayMetrics.heightPixels * 0.72f
            cursorVisible = true
            cursorAlpha = 1f

            val moveAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 320L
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
                        schedulePointerFadeOut(delayMs = 500L)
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

            val fromX = if (cursorVisible && cursorAlpha > 0.05f) cursorX else max(24f, startX - 40f * density)
            val fromY = if (cursorVisible && cursorAlpha > 0.05f) cursorY else max(24f, startY - 28f * density)
            cursorVisible = showPointer
            cursorAlpha = if (showPointer) 1f else 0f

            val moveToStart = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 280L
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
                            startDelay = 80L
                            duration = 520L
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

    fun hideAll() {
        mainHandler.post { hideAllInternal() }
    }

    private fun hideAllInternal() {
        cancelPendingFade()
        cancelAnimations()
        cursorVisible = false
        cursorAlpha = 0f
        highlightVisible = false
        highlightAlpha = 0f
        rippleAlpha = 0f
        highlightRect.setEmpty()
        visibility = GONE
        invalidate()
    }

    private fun playTapRipple(x: Float, y: Float) {
        rippleX = x
        rippleY = y
        val maxRadius = 22f * density
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 240L
            interpolator = this@MarsVisualGuideOverlayView.interpolator
            addUpdateListener {
                val t = it.animatedValue as Float
                rippleRadius = 4f * density + maxRadius * t
                rippleAlpha = (1f - t) * 0.9f
                invalidate()
            }
        }
        trackAndStart(anim)
    }

    private fun schedulePointerFadeOut(delayMs: Long) {
        cancelPendingFade()
        val runnable = Runnable {
            val fadeAnim = ValueAnimator.ofFloat(cursorAlpha, 0f).apply {
                duration = 220L
                addUpdateListener {
                    cursorAlpha = it.animatedValue as Float
                    invalidate()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        cursorVisible = false
                        cursorAlpha = 0f
                        if (!highlightVisible) {
                            visibility = GONE
                        }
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

    private fun cancelPendingFade() {
        pendingFadeRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingFadeRunnable = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        if (highlightVisible && highlightAlpha > 0.01f && !highlightRect.isEmpty) {
            highlightFillPaint.alpha = (64 * highlightAlpha).toInt().coerceIn(0, 255)
            highlightBorderPaint.alpha = (215 * highlightAlpha).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(highlightRect, highlightCornerRadius, highlightCornerRadius, highlightFillPaint)
            canvas.drawRoundRect(highlightRect, highlightCornerRadius, highlightCornerRadius, highlightBorderPaint)
        }

        if (rippleAlpha > 0.01f) {
            ripplePaint.alpha = (rippleAlpha * 255).toInt().coerceIn(0, 255)
            canvas.drawCircle(rippleX, rippleY, rippleRadius, ripplePaint)
        }

        if (cursorVisible && cursorAlpha > 0.01f) {
            val a = cursorAlpha.coerceIn(0f, 1f)
            canvas.save()
            canvas.translate(cursorX + 1.5f * density, cursorY + 2f * density)
            cursorShadowPaint.alpha = (95 * a).toInt()
            canvas.drawPath(cursorPath, cursorShadowPaint)
            canvas.restore()

            canvas.save()
            canvas.translate(cursorX, cursorY)
            cursorFillPaint.alpha = (255 * a).toInt()
            cursorStrokePaint.alpha = (245 * a).toInt()
            cursorAccentPaint.alpha = (200 * a).toInt()
            canvas.drawPath(cursorPath, cursorFillPaint)
            canvas.drawPath(cursorPath, cursorStrokePaint)
            canvas.drawPath(cursorPath, cursorAccentPaint)
            canvas.restore()
        }
    }

    override fun onDetachedFromWindow() {
        cancelPendingFade()
        cancelAnimations()
        super.onDetachedFromWindow()
    }
}
