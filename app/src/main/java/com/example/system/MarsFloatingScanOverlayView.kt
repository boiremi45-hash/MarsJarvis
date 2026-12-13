package com.example.system

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import android.view.animation.LinearInterpolator

class MarsFloatingScanOverlayView(context: Context) : View(context) {

    private var sweepFraction = 0f
    private var scanPercent = 0

    private val backdropPaint = Paint().apply {
        color = Color.argb(95, 0, 24, 10)
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(62, 0, 255, 136)
        strokeWidth = 1.5f
    }
    private val beamGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val beamCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = 4.5f
    }
    private val percentTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0, 255, 136)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        setShadowLayer(10f, 0f, 0f, Color.BLACK)
    }
    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        setShadowLayer(8f, 0f, 0f, Color.BLACK)
    }

    private var animator: ValueAnimator? = null

    fun setScanPercent(percent: Int) {
        scanPercent = percent.coerceIn(0, 100)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1200L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = LinearInterpolator()
            addUpdateListener {
                sweepFraction = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val density = resources.displayMetrics.density

        canvas.drawRect(0f, 0f, w, h, backdropPaint)

        val step = 42f * density
        var x = 0f
        while (x <= w) {
            canvas.drawLine(x, 0f, x, h, gridPaint)
            x += step
        }
        var y = 0f
        while (y <= h) {
            canvas.drawLine(0f, y, w, y, gridPaint)
            y += step
        }

        val beamY = sweepFraction * h
        val bandHalf = 46f * density
        beamGlowPaint.shader = LinearGradient(
            0f, beamY - bandHalf, 0f, beamY + bandHalf,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb(130, 0, 255, 136),
                Color.argb(235, 0, 255, 136),
                Color.argb(130, 0, 255, 136),
                Color.TRANSPARENT
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, beamY - bandHalf, w, beamY + bandHalf, beamGlowPaint)
        canvas.drawLine(0f, beamY, w, beamY, beamCorePaint)

        labelTextPaint.textSize = 13f * density
        percentTextPaint.textSize = 36f * density
        canvas.drawText("SCANNING PHONE STORAGE", w / 2f, h * 0.44f, labelTextPaint)
        canvas.drawText("$scanPercent%", w / 2f, h * 0.50f, percentTextPaint)
    }
}
