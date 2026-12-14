package com.example.system

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator

/**
 * Full-screen Gemini-style edge glow overlay (Gold + Blue gradient border)
 * that lights up for 1 second on wake word detection and smoothly fades out.
 * Strictly non-touchable so it never blocks screen taps.
 */
class GeminiEdgeGlowView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val midPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val borderRect = RectF()
    private val shaderMatrix = Matrix()
    private var gradient: SweepGradient? = null

    private var sweepAngle = 0f
    private var glowAlpha = 0f
    private var pulseFactor = 1f

    private val gradientColors = intArrayOf(
        Color.rgb(255, 215, 0),   // Glowing Gold
        Color.rgb(66, 133, 244),  // Gemini Blue
        Color.rgb(0, 198, 255),   // Electric Cyan-Blue
        Color.rgb(255, 195, 0),   // Deep Gold
        Color.rgb(66, 133, 244),  // Gemini Blue
        Color.rgb(255, 215, 0)    // Seamless wrap
    )

    private val sweepAnimator = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 3200L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            sweepAngle = it.animatedValue as Float
            invalidate()
        }
    }

    private val pulseAnimator = ValueAnimator.ofFloat(0.82f, 1.15f).apply {
        duration = 1200L
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.REVERSE
        addUpdateListener {
            pulseFactor = it.animatedValue as Float
            invalidate()
        }
    }

    private var alphaAnimator: ValueAnimator? = null

    init {
        isEnabled = false
        isClickable = false
        isFocusable = false
        isFocusableInTouchMode = false
    }

    override fun dispatchTouchEvent(event: MotionEvent?): Boolean = false

    override fun onTouchEvent(event: MotionEvent?): Boolean = false

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            gradient = SweepGradient(w / 2f, h / 2f, gradientColors, null)
            outerPaint.shader = gradient
            midPaint.shader = gradient
            corePaint.shader = gradient
        }
    }

    fun showGlow() {
        alphaAnimator?.cancel()
        if (!sweepAnimator.isRunning) sweepAnimator.start()
        if (!pulseAnimator.isRunning) pulseAnimator.start()
        alphaAnimator = ValueAnimator.ofFloat(glowAlpha, 1f).apply {
            duration = 280L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                glowAlpha = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun fadeOut(onFaded: () -> Unit) {
        alphaAnimator?.cancel()
        alphaAnimator = ValueAnimator.ofFloat(glowAlpha, 0f).apply {
            duration = 480L
            addUpdateListener {
                glowAlpha = it.animatedValue as Float
                invalidate()
                if (glowAlpha <= 0.01f) {
                    sweepAnimator.cancel()
                    pulseAnimator.cancel()
                    onFaded()
                }
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        alphaAnimator?.cancel()
        sweepAnimator.cancel()
        pulseAnimator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val g = gradient ?: return
        if (glowAlpha <= 0.01f) return

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        shaderMatrix.setRotate(sweepAngle, w / 2f, h / 2f)
        g.setLocalMatrix(shaderMatrix)

        val corner = 26f * density
        val outerWidth = 22f * density * pulseFactor
        val midWidth = 10f * density * pulseFactor
        val coreWidth = 3.5f * density

        outerPaint.strokeWidth = outerWidth
        outerPaint.alpha = (65f * glowAlpha).toInt().coerceIn(0, 255)
        borderRect.set(outerWidth / 2f, outerWidth / 2f, w - outerWidth / 2f, h - outerWidth / 2f)
        canvas.drawRoundRect(borderRect, corner, corner, outerPaint)

        midPaint.strokeWidth = midWidth
        midPaint.alpha = (135f * glowAlpha).toInt().coerceIn(0, 255)
        borderRect.set(midWidth / 2f, midWidth / 2f, w - midWidth / 2f, h - midWidth / 2f)
        canvas.drawRoundRect(borderRect, corner, corner, midPaint)

        corePaint.strokeWidth = coreWidth
        corePaint.alpha = (235f * glowAlpha).toInt().coerceIn(0, 255)
        borderRect.set(coreWidth / 2f, coreWidth / 2f, w - coreWidth / 2f, h - coreWidth / 2f)
        canvas.drawRoundRect(borderRect, corner, corner, corePaint)
    }
}
