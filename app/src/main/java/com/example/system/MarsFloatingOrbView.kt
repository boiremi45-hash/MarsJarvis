package com.example.system

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class MarsFloatingOrbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private data class OrbParticle(
        val thetaOffset: Float,
        val phi: Float,
        val radiusFactor: Float,
        val sizeScale: Float,
        val speedFactor: Float
    )

    private val particles: List<OrbParticle> = List(150) { idx ->
        val t = (idx + 0.5f) / 150f
        val phi = kotlin.math.acos(1f - 2f * t)
        val theta = (PI * (1 + kotlin.math.sqrt(5.0)) * idx).toFloat()
        OrbParticle(
            thetaOffset = theta,
            phi = phi,
            radiusFactor = 0.52f + ((idx % 7) / 7f) * 0.44f,
            sizeScale = 0.65f + ((idx % 5) / 5f) * 0.75f,
            speedFactor = 0.7f + ((idx % 4) / 4f) * 0.6f
        )
    }

    private var phase = 0f
    private var isGoldActive = false
    private var isMinimizedDot = false
    private var isAlertPulsing = false
    private var rmsBoost = 0f

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val backdropPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(205, 6, 12, 8)
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private var animator: ValueAnimator? = null

    fun updateOrbState(
        goldActive: Boolean,
        minimized: Boolean,
        rms: Float,
        alertPulse: Boolean = false
    ) {
        val changed = (isGoldActive != goldActive) ||
            (isMinimizedDot != minimized) ||
            (isAlertPulsing != alertPulse)
        isGoldActive = goldActive
        isMinimizedDot = minimized
        isAlertPulsing = alertPulse
        rmsBoost = rms.coerceIn(0f, 1f)
        if (changed) {
            backdropPaint.color = if (goldActive) {
                Color.argb(220, 22, 16, 2)
            } else {
                Color.argb(205, 4, 18, 10)
            }
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, (2.0 * PI).toFloat()).apply {
            duration = 5200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                phase = anim.animatedValue as Float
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

        val cx = w / 2f
        val cy = h / 2f
        val maxR = min(w, h) * 0.48f

        // Idle: Neon Green #00FF88, Active (Listening/Working): Glowing Gold #FFD700 / #FFC300
        val primaryColor = if (isGoldActive) Color.rgb(255, 215, 0) else Color.rgb(0, 255, 136)
        val secondaryColor = if (isGoldActive) Color.rgb(255, 195, 0) else Color.rgb(0, 210, 110)

        if (isMinimizedDot) {
            // Very small ~40dp edge dot: muted paused halo + compact glowing core
            val dotR = maxR * 0.72f
            glowPaint.shader = RadialGradient(
                cx, cy, maxR,
                intArrayOf(
                    Color.argb(120, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.35f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, maxR, glowPaint)

            backdropPaint.color = Color.argb(230, 18, 18, 18)
            canvas.drawCircle(cx, cy, dotR, backdropPaint)

            ringPaint.color = primaryColor
            ringPaint.alpha = 210
            ringPaint.strokeWidth = (maxR * 0.14f).coerceAtLeast(3f)
            canvas.drawCircle(cx, cy, dotR, ringPaint)

            particlePaint.color = primaryColor
            particlePaint.alpha = 230
            canvas.drawCircle(cx, cy, dotR * 0.36f, particlePaint)
            return
        }

        // Outer volumetric glow halo
        val glowAlpha = when {
            isAlertPulsing -> 235
            isGoldActive -> 185
            else -> 145
        }
        glowPaint.shader = RadialGradient(
            cx, cy, maxR,
            intArrayOf(
                Color.argb(glowAlpha, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                Color.argb(75, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.25f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, maxR, glowPaint)

        // Core translucent dark sphere backing so orb remains vivid over white apps
        val sphereR = maxR * (0.74f + if (isGoldActive) rmsBoost * 0.08f else 0f)
        canvas.drawCircle(cx, cy, sphereR, backdropPaint)

        // Outer glowing orbital border
        ringPaint.color = primaryColor
        ringPaint.alpha = if (isGoldActive || isAlertPulsing) 250 else 190
        ringPaint.strokeWidth = if (isGoldActive || isAlertPulsing) 4.2f else 2.5f
        canvas.drawCircle(cx, cy, sphereR, ringPaint)

        // Ripple wave when listening / working in Gold mode or glowing on message alert
        if (isGoldActive || isAlertPulsing) {
            val waveProgress = (phase / (2.0 * PI).toFloat()) % 1f
            val waveR = sphereR + (maxR - sphereR) * waveProgress
            ringPaint.color = if (isAlertPulsing && !isGoldActive) Color.rgb(0, 255, 136) else secondaryColor
            ringPaint.alpha = ((1f - waveProgress) * 210).toInt()
            ringPaint.strokeWidth = 3.5f
            canvas.drawCircle(cx, cy, waveR, ringPaint)
        }

        // Swirling 3D particle cloud (green when idle, gold when listening/working)
        val density = resources.displayMetrics.density
        val speedMult = if (isGoldActive) 1.7f else 1f
        for (p in particles) {
            val angle = p.thetaOffset + phase * p.speedFactor * speedMult
            val sinPhi = sin(p.phi)
            val cosPhi = cos(p.phi)
            val x3d = sinPhi * cos(angle)
            val y3d = cosPhi
            val z3d = sinPhi * sin(angle)

            val radial = sphereR * 0.88f * p.radiusFactor
            val px = cx + x3d * radial
            val py = cy + y3d * radial
            val depth = (z3d + 1f) * 0.5f

            particlePaint.color = if (depth > 0.55f) primaryColor else secondaryColor
            particlePaint.alpha = (95 + depth * 160).toInt().coerceIn(70, 255)
            val dotRadius = density * (1.25f + depth * 1.45f) * p.sizeScale
            canvas.drawCircle(px, py, dotRadius, particlePaint)
        }
    }
}
