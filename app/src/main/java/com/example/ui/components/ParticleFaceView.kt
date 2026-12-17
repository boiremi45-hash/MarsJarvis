package com.example.ui.components

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import com.example.data.repository.FloatingOrbBackground
import com.example.data.repository.OrbBorderColorOption
import com.example.data.repository.OrbVisualConfig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Lightweight shared orb visualizer used in BOTH:
 * 1. Main app Compose screens (via AndroidView inside OrbitalCoreVisualizer)
 * 2. Floating overlay window (MarsFloatingService)
 *
 * Performance-tuned:
 * - Strictly capped at [MAX_PARTICLES] (80) particles.
 * - Zero per-frame RadialGradient / array allocations and zero blur/shadow filters.
 * - Precomputed spherical trigonometry and single throttled animation loop (~30fps active, ~15fps idle).
 * - Pulses bright yellow when thinking or listening; forms a green blinking/talking face when idle/speaking.
 */
class ParticleFaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private enum class FaceRole {
        LEFT_EYE,
        RIGHT_EYE,
        MOUTH,
        HALO
    }

    private data class Particle(
        val role: FaceRole,
        val localU: Float,
        val localV: Float,
        val roleIndex: Int,
        val thetaOffset: Float,
        val sinPhi: Float,
        val cosPhi: Float,
        val mouthCos: Float,
        val mouthSin: Float,
        val mouthRingScale: Float,
        val radiusFactor: Float,
        val sizeScale: Float,
        val speedFactor: Float,
        val jitterSeed: Float
    )

    private val particles: List<Particle> = buildParticles()
    val particleCount: Int get() = particles.size

    private var phase = 0f
    private var ripplePhase = 0f

    // 0f = formed face, 1f = scattered 3D particle sphere
    private var morphFactor = 0f
    private var targetMorphGoal = 0f
    // 0f = emerald green, 1f = glowing yellow
    private var colorBlend = 0f
    private var targetColorGoal = 0f
    // 1f = eyes fully open, 0.08f = blink closed
    private var eyeOpenFraction = 1f
    // 0f = idle smile, 1f = wide open speaking oval
    private var mouthOpenness = 0f

    private var isListeningYellow = false
    private var isThinkingYellow = false
    private var isSpeaking = false
    private var isWorking = false
    private var isMinimizedDot = false
    private var isAlertPulsing = false
    private var showFaceWhenIdleOrSpeaking = true
    private var isStaticLowPower = false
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

    // Cached shaders to avoid per-frame allocations & GPU recompilation
    private var cachedGlowWidth = 0
    private var cachedGlowHeight = 0
    private var cachedGlowColorBucket = -1
    private var cachedGlowMinimized = false
    private var cachedGlowShader: RadialGradient? = null

    private var cachedBackdropRadiusPx = 0
    private var cachedBackdropMode: FloatingOrbBackground? = null
    private var cachedBackdropShader: RadialGradient? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var loopAnimator: ValueAnimator? = null
    private var blinkAnimator: ValueAnimator? = null
    private var lastFrameMs = 0L
    private var lastInvalidateMs = 0L

    private val blinkRunnable = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            if (visibility == VISIBLE && morphFactor < 0.75f && !isMinimizedDot) {
                triggerSingleBlink()
            }
            scheduleNextBlink()
        }
    }

    init {
        setLayerType(LAYER_TYPE_NONE, null)
    }

    fun setRmsLevel(rms: Float) {
        if (isStaticLowPower) {
            rmsBoost = 0f
            return
        }
        val clamped = rms.coerceIn(0f, 1f)
        if (abs(clamped - rmsBoost) >= 0.04f || (clamped == 0f && rmsBoost != 0f)) {
            rmsBoost = clamped
        }
    }

    fun updateState(
        isListeningYellow: Boolean,
        isSpeaking: Boolean,
        isWorking: Boolean = false,
        minimized: Boolean = false,
        rms: Float = rmsBoost,
        alertPulse: Boolean = false,
        config: OrbVisualConfig = orbConfig,
        showFaceWhenIdleOrSpeaking: Boolean = true,
        isThinkingYellow: Boolean = false,
        isStaticPaused: Boolean = false
    ) {
        val staticChanged = this.isStaticLowPower != isStaticPaused
        val stateChanged = staticChanged ||
            (this.isListeningYellow != isListeningYellow) ||
            (this.isThinkingYellow != isThinkingYellow) ||
            (this.isSpeaking != isSpeaking) ||
            (this.isWorking != isWorking) ||
            (this.isMinimizedDot != minimized) ||
            (this.isAlertPulsing != alertPulse) ||
            (this.orbConfig != config) ||
            (this.showFaceWhenIdleOrSpeaking != showFaceWhenIdleOrSpeaking)

        this.isListeningYellow = isListeningYellow
        this.isThinkingYellow = isThinkingYellow
        this.isSpeaking = isSpeaking
        this.isWorking = isWorking
        this.isMinimizedDot = minimized
        this.isAlertPulsing = alertPulse
        this.orbConfig = config
        this.showFaceWhenIdleOrSpeaking = showFaceWhenIdleOrSpeaking
        this.isStaticLowPower = isStaticPaused
        this.rmsBoost = if (isStaticPaused) 0f else rms.coerceIn(0f, 1f)

        val isYellowMode = isListeningYellow || isThinkingYellow
        targetMorphGoal = if (!isYellowMode && showFaceWhenIdleOrSpeaking) 0f else 1f
        targetColorGoal = if (isYellowMode) 1f else 0f

        if (!isAttachedToWindow || isStaticPaused) {
            morphFactor = targetMorphGoal
            colorBlend = targetColorGoal
        }

        if (staticChanged) {
            if (isStaticPaused) {
                pauseAnimatorsForStaticMode()
            } else if (isAttachedToWindow) {
                startLoopAnimatorIfNeeded()
                scheduleNextBlink()
            }
        }

        if (stateChanged && isAttachedToWindow && visibility == VISIBLE) {
            lastInvalidateMs = SystemClock.uptimeMillis()
            invalidate()
        }
    }

    private fun triggerSingleBlink() {
        blinkAnimator?.cancel()
        blinkAnimator = ValueAnimator.ofFloat(1f, 0.08f, 1f).apply {
            duration = 130L
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                eyeOpenFraction = anim.animatedValue as Float
                if (visibility == VISIBLE) invalidate()
            }
            start()
        }
    }

    private fun scheduleNextBlink() {
        mainHandler.removeCallbacks(blinkRunnable)
        val delayMs = Random.nextLong(3_200L, 5_200L)
        mainHandler.postDelayed(blinkRunnable, delayMs)
    }

    private fun pauseAnimatorsForStaticMode() {
        mainHandler.removeCallbacks(blinkRunnable)
        loopAnimator?.cancel()
        loopAnimator = null
        blinkAnimator?.cancel()
        blinkAnimator = null
        eyeOpenFraction = 1f
        mouthOpenness = 0f
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (isStaticLowPower) {
            pauseAnimatorsForStaticMode()
            invalidate()
            return
        }
        startLoopAnimatorIfNeeded()
        scheduleNextBlink()
    }

    private fun startLoopAnimatorIfNeeded() {
        if (isStaticLowPower || loopAnimator?.isRunning == true) return
        val now = SystemClock.uptimeMillis()
        lastFrameMs = now
        lastInvalidateMs = 0L
        loopAnimator?.cancel()
        loopAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1_000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                if (visibility != VISIBLE) return@addUpdateListener
                val nowMs = SystemClock.uptimeMillis()
                val isTransitioning = abs(morphFactor - targetMorphGoal) > 0.01f ||
                    abs(colorBlend - targetColorGoal) > 0.01f ||
                    mouthOpenness > 0.01f
                val isActive = isListeningYellow || isThinkingYellow || isSpeaking || isWorking || isAlertPulsing
                val minIntervalMs = when {
                    isMinimizedDot && !isActive && !isTransitioning -> 250L
                    isActive || isTransitioning -> ACTIVE_FRAME_INTERVAL_MS
                    else -> IDLE_FRAME_INTERVAL_MS
                }
                if (nowMs - lastInvalidateMs < minIntervalMs) return@addUpdateListener

                val dt = ((nowMs - lastFrameMs).coerceIn(1L, 80L)) / 1000f
                lastFrameMs = nowMs
                lastInvalidateMs = nowMs

                val speed = when {
                    isThinkingYellow -> 2.4f
                    isListeningYellow -> 2.0f
                    isSpeaking -> 1.5f
                    isWorking -> 1.4f
                    else -> 0.95f
                }
                phase = (phase + dt * speed * 1.25f) % (200f * PI.toFloat())
                ripplePhase = (ripplePhase + dt * (if (isThinkingYellow) 1.05f else 0.72f)) % 1f

                // Single-loop smooth morph & color interpolation (no extra competing animators)
                val step = (dt / (MORPH_DURATION_MS / 1000f)).coerceAtMost(1f)
                if (morphFactor != targetMorphGoal) {
                    val diff = targetMorphGoal - morphFactor
                    morphFactor = if (abs(diff) <= step) targetMorphGoal else morphFactor + if (diff > 0f) step else -step
                }
                if (colorBlend != targetColorGoal) {
                    val diff = targetColorGoal - colorBlend
                    colorBlend = if (abs(diff) <= step) targetColorGoal else colorBlend + if (diff > 0f) step else -step
                }

                val targetMouth = if (isSpeaking && morphFactor < 0.85f) {
                    val cadence = (sin(phase * 6.4f) * 0.58f + sin(phase * 11.3f + 0.9f) * 0.42f + 1f) * 0.5f
                    (0.24f + cadence * 0.62f + rmsBoost * 0.24f).coerceIn(0.16f, 1.0f)
                } else {
                    0f
                }
                val smoothing = if (isSpeaking) 0.42f else 0.28f
                mouthOpenness += (targetMouth - mouthOpenness) * smoothing
                if (mouthOpenness < 0.005f && targetMouth == 0f) mouthOpenness = 0f

                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacksAndMessages(null)
        loopAnimator?.cancel()
        loopAnimator = null
        blinkAnimator?.cancel()
        blinkAnimator = null
        cachedGlowShader = null
        cachedBackdropShader = null
        super.onDetachedFromWindow()
    }

    private fun getOrBuildGlowShader(
        cx: Float,
        cy: Float,
        maxR: Float,
        primaryColor: Int,
        secondaryColor: Int,
        minimized: Boolean
    ): RadialGradient {
        val colorBucket = (colorBlend * 20f).toInt() + (if (isSpeaking) 100 else 0)
        val existing = cachedGlowShader
        if (existing != null &&
            cachedGlowWidth == width &&
            cachedGlowHeight == height &&
            cachedGlowColorBucket == colorBucket &&
            cachedGlowMinimized == minimized
        ) {
            return existing
        }
        val shader = if (minimized) {
            RadialGradient(
                cx, cy, maxR.coerceAtLeast(1f),
                intArrayOf(
                    Color.argb(255, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.32f, 1f),
                Shader.TileMode.CLAMP
            )
        } else {
            RadialGradient(
                cx, cy, maxR.coerceAtLeast(1f),
                intArrayOf(
                    Color.argb(255, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                    Color.argb(68, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.28f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        cachedGlowWidth = width
        cachedGlowHeight = height
        cachedGlowColorBucket = colorBucket
        cachedGlowMinimized = minimized
        cachedGlowShader = shader
        return shader
    }

    private fun getOrBuildBackdropShader(
        cx: Float,
        cy: Float,
        radius: Float,
        mode: FloatingOrbBackground
    ): RadialGradient {
        val radiusBucket = (radius / 4f).toInt().coerceAtLeast(1)
        val existing = cachedBackdropShader
        if (existing != null && cachedBackdropRadiusPx == radiusBucket && cachedBackdropMode == mode) {
            return existing
        }
        val safeR = radius.coerceAtLeast(1f)
        val shader = if (mode == FloatingOrbBackground.TRANSPARENT) {
            RadialGradient(
                cx, cy, safeR,
                intArrayOf(
                    Color.argb(255, 4, 16, 10),
                    Color.argb(135, 3, 12, 8),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.0f, 0.65f, 1f),
                Shader.TileMode.CLAMP
            )
        } else {
            RadialGradient(
                cx, cy, safeR,
                intArrayOf(
                    Color.argb(180, 14, 24, 19),
                    Color.argb(104, 8, 14, 11),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.32f, 0.80f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        cachedBackdropRadiusPx = radiusBucket
        cachedBackdropMode = mode
        cachedBackdropShader = shader
        return shader
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w * 0.5f
        val cy = h * 0.5f
        val maxR = min(w, h) * 0.48f
        val density = resources.displayMetrics.density

        val greenPrimary = if (isSpeaking) Color.rgb(92, 255, 179) else Color.rgb(0, 255, 136)
        val greenSecondary = if (isSpeaking) Color.rgb(0, 232, 130) else Color.rgb(0, 208, 110)
        val yellowPrimary = Color.rgb(255, 230, 0)
        val yellowSecondary = Color.rgb(255, 195, 0)

        val primaryColor = lerpColor(greenPrimary, yellowPrimary, colorBlend)
        val secondaryColor = lerpColor(greenSecondary, yellowSecondary, colorBlend)

        if (isStaticLowPower) {
            // Simple static orb: zero particles, zero blur/gradient shaders, zero animation ticks
            val staticR = maxR * (if (isMinimizedDot) 0.72f else 0.78f)
            val accent = when {
                isListeningYellow || isThinkingYellow -> yellowPrimary
                isSpeaking -> greenPrimary
                else -> Color.rgb(255, 215, 0)
            }
            backdropPaint.shader = null
            backdropPaint.color = Color.rgb(12, 16, 14)
            canvas.drawCircle(cx, cy, staticR, backdropPaint)

            ringPaint.color = accent
            ringPaint.alpha = 235
            val strokePx = if (orbConfig.hasVisibleBorder) {
                (orbConfig.borderThicknessDp * density).coerceAtLeast(2f * density)
            } else {
                2.2f * density
            }
            ringPaint.strokeWidth = strokePx
            canvas.drawCircle(cx, cy, staticR - strokePx * 0.5f, ringPaint)

            particlePaint.color = accent
            particlePaint.alpha = 240
            canvas.drawCircle(cx, cy, staticR * 0.30f, particlePaint)
            return
        }

        if (isMinimizedDot) {
            drawMinimizedDot(canvas, cx, cy, maxR, density, primaryColor, secondaryColor)
            return
        }

        val isActive = isListeningYellow || isThinkingYellow || isSpeaking || isWorking || isAlertPulsing
        val thinkPulse = if (isThinkingYellow) (sin(phase * 3.8f) * 0.5f + 0.5f) else 0f
        val glowAlpha = when {
            isAlertPulsing -> 185
            isThinkingYellow -> (110 + thinkPulse * 95f).toInt()
            isListeningYellow -> 150
            isSpeaking -> 140
            else -> 95
        }
        glowPaint.shader = getOrBuildGlowShader(cx, cy, maxR, primaryColor, secondaryColor, minimized = false)
        glowPaint.alpha = glowAlpha
        canvas.drawCircle(cx, cy, maxR, glowPaint)

        val breath = when {
            isThinkingYellow -> 0.96f + thinkPulse * 0.11f
            !isListeningYellow -> 1f + sin(phase * 1.1f) * 0.018f
            else -> 1f
        }
        val reactiveBoost = when {
            isListeningYellow -> 0.05f + rmsBoost * 0.08f
            isThinkingYellow -> 0.04f
            isSpeaking -> 0.035f + mouthOpenness * 0.025f
            else -> 0f
        }
        val sphereR = (maxR * (0.76f + reactiveBoost) * breath).coerceAtMost(maxR * 0.92f)

        drawBackdrop(canvas, cx, cy, sphereR)

        if (orbConfig.hasVisibleBorder) {
            val configuredColor = when (orbConfig.borderColor) {
                OrbBorderColorOption.NONE -> primaryColor
                else -> orbConfig.borderColor.colorArgb
            }
            ringPaint.color = configuredColor
            ringPaint.alpha = if (isActive) 240 else 195
            ringPaint.strokeWidth = (orbConfig.borderThicknessDp * density).coerceAtLeast(1f)
            canvas.drawCircle(cx, cy, sphereR, ringPaint)
        }

        // Single lightweight expanding ripple ring when active (minimal overdraw)
        if (isActive) {
            val waveR = sphereR + (maxR - sphereR) * ripplePhase
            ringPaint.color = primaryColor
            ringPaint.alpha = ((1f - ripplePhase) * 155f).toInt().coerceIn(0, 255)
            ringPaint.strokeWidth = (1.4f * density).coerceIn(1.5f, 3.5f)
            canvas.drawCircle(cx, cy, waveR, ringPaint)
        }

        val gazeX = if (isSpeaking) sin(phase * 0.55f) * 0.015f else sin(phase * 0.65f) * 0.045f
        val gazeY = if (isSpeaking) -0.032f else cos(phase * 0.45f) * 0.014f

        val faceWeight = 1f - morphFactor
        val eyeRx = sphereR * 0.155f
        val eyeRy = sphereR * 0.205f * eyeOpenFraction.coerceIn(0.08f, 1f)
        val eyeCenterOffsetX = sphereR * 0.275f
        val eyeCenterY = cy - sphereR * 0.135f + gazeY * sphereR

        val mouthCenterX = cx + gazeX * sphereR * 0.35f
        val mouthCenterY = cy + sphereR * 0.255f + gazeY * sphereR * 0.25f

        val faceDotBase = (sphereR * 0.062f).coerceIn(1.75f * density, 6.2f * density)
        val sphereSizeRatio = (sphereR / (46f * density)).coerceIn(0.68f, 2.25f)
        val scatterSwirl = if (morphFactor in 0.001f..0.999f) sin(morphFactor * PI.toFloat()) * sphereR * 0.12f else 0f
        val mBlend = mouthOpenness.coerceIn(0f, 1f)
        val needFace = faceWeight > 0.01f
        val needSphere = morphFactor > 0.01f

        val count = particles.size
        for (idx in 0 until count) {
            val p = particles[idx]
            var fx = cx
            var fy = cy
            var faceAlpha = 230
            var faceRadius = faceDotBase

            if (needFace) {
                when (p.role) {
                    FaceRole.LEFT_EYE -> {
                        fx = cx - eyeCenterOffsetX + gazeX * sphereR + p.localU * eyeRx
                        fy = eyeCenterY + p.localV * eyeRy
                        faceAlpha = if (p.localU * p.localU + p.localV * p.localV < 0.42f) 255 else 232
                        faceRadius = faceDotBase * (0.90f + p.sizeScale * 0.24f)
                    }
                    FaceRole.RIGHT_EYE -> {
                        fx = cx + eyeCenterOffsetX + gazeX * sphereR + p.localU * eyeRx
                        fy = eyeCenterY + p.localV * eyeRy
                        faceAlpha = if (p.localU * p.localU + p.localV * p.localV < 0.42f) 255 else 232
                        faceRadius = faceDotBase * (0.90f + p.sizeScale * 0.24f)
                    }
                    FaceRole.MOUTH -> {
                        val t = p.localU
                        val smileX = mouthCenterX + t * sphereR * 0.28f
                        val smileY = mouthCenterY + (1f - t * t) * sphereR * 0.095f + p.localV * sphereR * 0.044f
                        if (mBlend > 0.01f) {
                            val openRx = sphereR * (0.23f + mBlend * 0.07f) * p.mouthRingScale
                            val openRy = sphereR * (0.045f + mBlend * 0.165f) * p.mouthRingScale
                            fx = smileX + (mouthCenterX + p.mouthCos * openRx - smileX) * mBlend
                            fy = smileY + (mouthCenterY + sphereR * 0.02f + p.mouthSin * openRy - smileY) * mBlend
                        } else {
                            fx = smileX
                            fy = smileY
                        }
                        faceAlpha = if (isSpeaking && p.roleIndex % 3 == 0) 195 else 245
                        faceRadius = faceDotBase * (0.84f + p.sizeScale * 0.24f)
                    }
                    FaceRole.HALO -> {
                        val orbitAngle = p.thetaOffset + phase * 0.35f * p.speedFactor
                        val haloR = sphereR * (0.82f + (p.roleIndex % 3) * 0.045f)
                        fx = cx + cos(orbitAngle) * haloR
                        fy = cy + sin(orbitAngle) * haloR
                        faceAlpha = if (isSpeaking) 140 else 95
                        faceRadius = faceDotBase * 0.62f
                    }
                }
            }

            var sx = fx
            var sy = fy
            var sphereAlpha = faceAlpha
            var sphereRadius = faceRadius
            var depth = 0.8f

            if (needSphere) {
                val sAngle = p.thetaOffset + phase * p.speedFactor * 1.15f
                val cosS = cos(sAngle)
                val sinS = sin(sAngle)
                val radial = sphereR * 0.88f * p.radiusFactor
                sx = cx + p.sinPhi * cosS * radial
                sy = cy + p.cosPhi * radial
                depth = (p.sinPhi * sinS + 1f) * 0.5f
                sphereAlpha = (105f + depth * 150f).toInt().coerceIn(80, 255)
                sphereRadius = density * (1.55f + depth * 1.55f) * p.sizeScale * (0.76f + sphereSizeRatio * 0.28f)
            }

            val drawX: Float
            val drawY: Float
            val drawR: Float
            val drawAlpha: Int
            if (!needSphere) {
                drawX = fx
                drawY = fy
                drawR = faceRadius
                drawAlpha = faceAlpha
            } else if (!needFace) {
                drawX = sx
                drawY = sy
                drawR = sphereRadius
                drawAlpha = sphereAlpha
            } else {
                val swirlX = cos(p.jitterSeed + morphFactor * 2.4f) * scatterSwirl
                val swirlY = sin(p.jitterSeed + morphFactor * 2.4f) * scatterSwirl
                drawX = fx + (sx - fx) * morphFactor + swirlX
                drawY = fy + (sy - fy) * morphFactor + swirlY
                drawR = faceRadius * faceWeight + sphereRadius * morphFactor
                drawAlpha = (faceAlpha * faceWeight + sphereAlpha * morphFactor).toInt().coerceIn(55, 255)
            }

            particlePaint.color = if (depth > 0.5f || (faceWeight > 0.6f && p.role != FaceRole.HALO)) {
                primaryColor
            } else {
                secondaryColor
            }
            particlePaint.alpha = drawAlpha
            canvas.drawCircle(drawX, drawY, drawR, particlePaint)
        }
    }

    private fun drawBackdrop(canvas: Canvas, cx: Float, cy: Float, sphereR: Float) {
        when (orbConfig.floatingBackground) {
            FloatingOrbBackground.TRANSPARENT -> {
                if (morphFactor < 0.98f) {
                    val scrimAlpha = (118f * (1f - morphFactor)).toInt().coerceIn(0, 118)
                    val r = sphereR * 0.95f
                    backdropPaint.shader = getOrBuildBackdropShader(cx, cy, r, FloatingOrbBackground.TRANSPARENT)
                    backdropPaint.alpha = scrimAlpha
                    canvas.drawCircle(cx, cy, r, backdropPaint)
                }
            }
            FloatingOrbBackground.BLACK -> {
                backdropPaint.shader = null
                backdropPaint.color = Color.argb(236, 7, 10, 8)
                canvas.drawCircle(cx, cy, sphereR, backdropPaint)
            }
            FloatingOrbBackground.BLURRED -> {
                backdropPaint.shader = getOrBuildBackdropShader(cx, cy, sphereR, FloatingOrbBackground.BLURRED)
                backdropPaint.alpha = 255
                canvas.drawCircle(cx, cy, sphereR, backdropPaint)
            }
        }
    }

    private fun drawMinimizedDot(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        maxR: Float,
        density: Float,
        primaryColor: Int,
        secondaryColor: Int
    ) {
        val dotR = maxR * 0.74f
        glowPaint.shader = getOrBuildGlowShader(cx, cy, maxR, primaryColor, secondaryColor, minimized = true)
        glowPaint.alpha = 115
        canvas.drawCircle(cx, cy, maxR, glowPaint)

        if (orbConfig.floatingBackground == FloatingOrbBackground.BLACK) {
            backdropPaint.shader = null
            backdropPaint.color = Color.argb(232, 10, 12, 11)
            canvas.drawCircle(cx, cy, dotR, backdropPaint)
        }

        if (orbConfig.hasVisibleBorder) {
            ringPaint.color = orbConfig.borderColor.colorArgb
            ringPaint.alpha = 215
            ringPaint.strokeWidth = (orbConfig.borderThicknessDp * density).coerceAtLeast(2f)
            canvas.drawCircle(cx, cy, dotR, ringPaint)
        }

        particlePaint.color = primaryColor
        particlePaint.alpha = 240
        canvas.drawCircle(cx, cy, dotR * 0.40f, particlePaint)
    }

    private fun lerpColor(startColor: Int, endColor: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        if (f <= 0.005f) return startColor
        if (f >= 0.995f) return endColor
        val r = (Color.red(startColor) + (Color.red(endColor) - Color.red(startColor)) * f).toInt()
        val g = (Color.green(startColor) + (Color.green(endColor) - Color.green(startColor)) * f).toInt()
        val b = (Color.blue(startColor) + (Color.blue(endColor) - Color.blue(startColor)) * f).toInt()
        return Color.rgb(r, g, b)
    }

    private fun buildParticles(): List<Particle> {
        val eyeCount = EYE_PARTICLE_COUNT
        val mouthCount = MOUTH_PARTICLE_COUNT
        val haloCount = HALO_PARTICLE_COUNT
        val total = (eyeCount * 2 + mouthCount + haloCount).coerceAtMost(MAX_PARTICLES)
        val goldenAngle = (PI * (1.0 + sqrt(5.0))).toFloat()
        val list = ArrayList<Particle>(total)

        fun addParticle(role: FaceRole, u: Float, v: Float, roleIdx: Int, roleCnt: Int) {
            if (list.size >= MAX_PARTICLES) return
            val idx = list.size
            val t = (idx + 0.5f) / total.toFloat()
            val phi = acos(1f - 2f * t)
            val theta = goldenAngle * idx
            val mouthAngle = (roleIdx.toFloat() / roleCnt.coerceAtLeast(1)) * (2f * PI.toFloat())
            list.add(
                Particle(
                    role = role,
                    localU = u,
                    localV = v,
                    roleIndex = roleIdx,
                    thetaOffset = theta,
                    sinPhi = sin(phi),
                    cosPhi = cos(phi),
                    mouthCos = cos(mouthAngle),
                    mouthSin = sin(mouthAngle),
                    mouthRingScale = if (roleIdx % 3 == 0) 0.62f else 1.0f,
                    radiusFactor = 0.48f + ((idx % 7) / 7f) * 0.48f,
                    sizeScale = 0.72f + ((idx % 5) / 5f) * 0.58f,
                    speedFactor = 0.72f + ((idx % 4) / 4f) * 0.54f,
                    jitterSeed = idx * 1.37f
                )
            )
        }

        for (i in 0 until eyeCount) {
            val r = sqrt((i + 0.5f) / eyeCount.toFloat())
            val a = i * 2.3999631f
            addParticle(FaceRole.LEFT_EYE, r * cos(a), r * sin(a), i, eyeCount)
        }
        for (i in 0 until eyeCount) {
            val r = sqrt((i + 0.5f) / eyeCount.toFloat())
            val a = i * 2.3999631f
            addParticle(FaceRole.RIGHT_EYE, r * cos(a), r * sin(a), i, eyeCount)
        }

        val halfMouth = mouthCount / 2
        for (i in 0 until mouthCount) {
            val row = if (i < halfMouth) -0.45f else 0.45f
            val col = i % halfMouth
            val u = -1f + (2f * col) / (halfMouth - 1).coerceAtLeast(1)
            addParticle(FaceRole.MOUTH, u, row, i, mouthCount)
        }

        for (i in 0 until haloCount) {
            addParticle(FaceRole.HALO, 0f, 0f, i, haloCount)
        }

        return list
    }

    companion object {
        const val MAX_PARTICLES = 80
        const val EYE_PARTICLE_COUNT = 20
        const val MOUTH_PARTICLE_COUNT = 28
        const val HALO_PARTICLE_COUNT = 12
        private const val MORPH_DURATION_MS = 280L
        private const val ACTIVE_FRAME_INTERVAL_MS = 33L
        private const val IDLE_FRAME_INTERVAL_MS = 66L
    }
}
