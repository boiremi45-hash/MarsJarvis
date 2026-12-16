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
import com.example.data.repository.FloatingOrbBackground
import com.example.data.repository.OrbBorderColorOption
import com.example.data.repository.OrbVisualConfig
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Floating Orb view: renders swirling 3D particles ONLY (NO face inside floating orb).
 * Honors [OrbVisualConfig] for border visibility/color/thickness and background style
 * (Transparent, Black, or Blurred), plus Green idle <-> Yellow listening/active state.
 */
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
    private var orbConfig: OrbVisualConfig = OrbVisualConfig()

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val backdropPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        alertPulse: Boolean = false,
        config: OrbVisualConfig = orbConfig
    ) {
        val changed = (isGoldActive != goldActive) ||
            (isMinimizedDot != minimized) ||
            (isAlertPulsing != alertPulse) ||
            (orbConfig != config)
        isGoldActive = goldActive
        isMinimizedDot = minimized
        isAlertPulsing = alertPulse
        orbConfig = config
        rmsBoost = rms.coerceIn(0f, 1f)
        if (changed) {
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
        val density = resources.displayMetrics.density

        // Idle: Neon Green #00FF88, Active/Listening: Glowing Yellow/Gold #FFE600 / #FFD700
        val primaryColor = if (isGoldActive) Color.rgb(255, 230, 0) else Color.rgb(0, 255, 136)
        val secondaryColor = if (isGoldActive) Color.rgb(255, 195, 0) else Color.rgb(0, 210, 110)

        if (isMinimizedDot) {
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

            if (orbConfig.floatingBackground == FloatingOrbBackground.BLACK) {
                backdropPaint.shader = null
                backdropPaint.color = Color.argb(230, 14, 14, 14)
                canvas.drawCircle(cx, cy, dotR, backdropPaint)
            }

            if (orbConfig.hasVisibleBorder) {
                ringPaint.color = orbConfig.borderColor.colorArgb
                ringPaint.alpha = 210
                ringPaint.strokeWidth = (orbConfig.borderThicknessDp * density).coerceAtLeast(2f)
                canvas.drawCircle(cx, cy, dotR, ringPaint)
            }

            particlePaint.color = primaryColor
            particlePaint.alpha = 235
            canvas.drawCircle(cx, cy, dotR * 0.38f, particlePaint)
            return
        }

        // Outer volumetric glow halo
        val glowAlpha = when {
            isAlertPulsing -> 225
            isGoldActive -> 185
            else -> 135
        }
        glowPaint.shader = RadialGradient(
            cx, cy, maxR,
            intArrayOf(
                Color.argb(glowAlpha, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                Color.argb(65, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.25f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, maxR, glowPaint)

        val sphereR = maxR * (0.74f + if (isGoldActive) rmsBoost * 0.08f else 0f)

        // Background mode: Transparent (none), Black circle, or Blurred soft frosted circle
        when (orbConfig.floatingBackground) {
            FloatingOrbBackground.TRANSPARENT -> Unit
            FloatingOrbBackground.BLACK -> {
                backdropPaint.shader = null
                backdropPaint.color = Color.argb(232, 8, 8, 8)
                canvas.drawCircle(cx, cy, sphereR, backdropPaint)
            }
            FloatingOrbBackground.BLURRED -> {
                backdropPaint.shader = RadialGradient(
                    cx, cy, sphereR,
                    intArrayOf(
                        Color.argb(158, 22, 26, 24),
                        Color.argb(95, 12, 16, 14),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0.35f, 0.80f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(cx, cy, sphereR, backdropPaint)
                backdropPaint.shader = null
            }
        }

        // Outer border ring ONLY if Show Border is ON and Border Color != NONE
        if (orbConfig.hasVisibleBorder) {
            val configuredColor = when (orbConfig.borderColor) {
                OrbBorderColorOption.NONE -> primaryColor
                else -> orbConfig.borderColor.colorArgb
            }
            ringPaint.color = configuredColor
            ringPaint.alpha = if (isGoldActive || isAlertPulsing) 250 else 205
            ringPaint.strokeWidth = (orbConfig.borderThicknessDp * density).coerceAtLeast(1f)
            canvas.drawCircle(cx, cy, sphereR, ringPaint)
        }

        // Ripple wave when listening / working in Yellow mode or glowing on message alert
        if (isGoldActive || isAlertPulsing) {
            val waveProgress = (phase / (2.0 * PI).toFloat()) % 1f
            val waveR = sphereR + (maxR - sphereR) * waveProgress
            ringPaint.color = if (isAlertPulsing && !isGoldActive) Color.rgb(0, 255, 136) else secondaryColor
            ringPaint.alpha = ((1f - waveProgress) * 195).toInt()
            ringPaint.strokeWidth = 3.2f
            canvas.drawCircle(cx, cy, waveR, ringPaint)
        }

        // Swirling 3D particle cloud (scaled proportionally to orb radius)
        val sizeRatio = (sphereR / (46f * density)).coerceIn(0.65f, 2.2f)
        val speedMult = if (isGoldActive) 1.75f else 1f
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
            val dotRadius = density * (1.25f + depth * 1.35f) * p.sizeScale * (0.75f + sizeRatio * 0.25f)
            canvas.drawCircle(px, py, dotRadius, particlePaint)
        }
    }
}
