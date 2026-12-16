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
import android.util.AttributeSet
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import com.example.data.repository.FloatingOrbBackground
import com.example.data.repository.OrbBorderColorOption
import com.example.data.repository.OrbVisualConfig
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Single shared orb visualizer used in BOTH:
 * 1. Main app Compose screens (via AndroidView inside OrbitalCoreVisualizer)
 * 2. Floating overlay window (MarsFloatingService)
 *
 * Behavior:
 * - GREEN (Idle / Standby / Speaking, when [showFaceWhenIdleOrSpeaking] is true):
 *   Particles assemble into a glowing expressive face (2 blinking eyes + animated mouth).
 *   While speaking, the orb stays GREEN and mouth dots open/close smoothly.
 * - YELLOW (Active Listening / Conversation mode):
 *   Particles smoothly scatter (360ms morph) into a swirling 3D yellow particle ball.
 * - Returning to Green:
 *   Particles smoothly re-form back into the face shape.
 * - Scales cleanly down to 60dp-80dp Small orb sizes.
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
        // Local coordinates inside the eye/mouth region or halo unit vector
        val localU: Float,
        val localV: Float,
        val roleIndex: Int,
        val roleCount: Int,
        // 3D Fibonacci sphere coordinates for swirling scattered ball mode
        val thetaOffset: Float,
        val phi: Float,
        val radiusFactor: Float,
        val sizeScale: Float,
        val speedFactor: Float,
        val jitterSeed: Float
    )

    private val particles: List<Particle> = buildParticles()

    private var phase = 0f
    private var ripplePhase = 0f

    // 0f = formed face, 1f = scattered 3D particle sphere
    private var morphFactor = 0f
    // 0f = emerald green, 1f = glowing yellow
    private var colorBlend = 0f
    // 1f = eyes fully open, 0.08f = blink closed
    private var eyeOpenFraction = 1f
    // 0f = idle smile, 1f = wide open speaking oval
    private var mouthOpenness = 0f

    private var isListeningYellow = false
    private var isSpeaking = false
    private var isWorking = false
    private var isMinimizedDot = false
    private var isAlertPulsing = false
    private var showFaceWhenIdleOrSpeaking = true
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

    private val mainHandler = Handler(Looper.getMainLooper())
    private var loopAnimator: ValueAnimator? = null
    private var morphAnimator: ValueAnimator? = null
    private var colorAnimator: ValueAnimator? = null
    private var blinkAnimator: ValueAnimator? = null
    private var lastFrameMs = 0L

    private val blinkRunnable = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            if (morphFactor < 0.75f && !isMinimizedDot) {
                triggerSingleBlink()
            }
            scheduleNextBlink()
        }
    }

    fun updateState(
        isListeningYellow: Boolean,
        isSpeaking: Boolean,
        isWorking: Boolean = false,
        minimized: Boolean = false,
        rms: Float = 0f,
        alertPulse: Boolean = false,
        config: OrbVisualConfig = orbConfig,
        showFaceWhenIdleOrSpeaking: Boolean = true
    ) {
        val stateChanged = (this.isListeningYellow != isListeningYellow) ||
            (this.isSpeaking != isSpeaking) ||
            (this.isWorking != isWorking) ||
            (this.isMinimizedDot != minimized) ||
            (this.isAlertPulsing != alertPulse) ||
            (this.orbConfig != config) ||
            (this.showFaceWhenIdleOrSpeaking != showFaceWhenIdleOrSpeaking)

        this.isListeningYellow = isListeningYellow
        this.isSpeaking = isSpeaking
        this.isWorking = isWorking
        this.isMinimizedDot = minimized
        this.isAlertPulsing = alertPulse
        this.orbConfig = config
        this.showFaceWhenIdleOrSpeaking = showFaceWhenIdleOrSpeaking
        this.rmsBoost = rms.coerceIn(0f, 1f)

        val targetMorph = if (!isListeningYellow && showFaceWhenIdleOrSpeaking) 0f else 1f
        val targetColor = if (isListeningYellow) 1f else 0f

        animateMorphTo(targetMorph)
        animateColorTo(targetColor)

        if (stateChanged) {
            invalidate()
        }
    }

    private var targetMorphGoal = 0f
    private var targetColorGoal = 0f

    private fun animateMorphTo(target: Float) {
        if (!isAttachedToWindow) {
            morphAnimator?.cancel()
            morphFactor = target
            targetMorphGoal = target
            return
        }
        if (kotlin.math.abs(morphFactor - target) < 0.005f && morphAnimator?.isRunning != true) {
            morphFactor = target
            targetMorphGoal = target
            return
        }
        if (morphAnimator?.isRunning == true && kotlin.math.abs(targetMorphGoal - target) < 0.01f) {
            return
        }
        targetMorphGoal = target
        morphAnimator?.cancel()
        morphAnimator = ValueAnimator.ofFloat(morphFactor, target).apply {
            duration = MORPH_DURATION_MS
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                morphFactor = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun animateColorTo(target: Float) {
        if (!isAttachedToWindow) {
            colorAnimator?.cancel()
            colorBlend = target
            targetColorGoal = target
            return
        }
        if (kotlin.math.abs(colorBlend - target) < 0.005f && colorAnimator?.isRunning != true) {
            colorBlend = target
            return
        }
        if (colorAnimator?.isRunning == true && kotlin.math.abs(targetColorGoal - target) < 0.01f) {
            return
        }
        targetColorGoal = target
        colorAnimator?.cancel()
        colorAnimator = ValueAnimator.ofFloat(colorBlend, target).apply {
            duration = MORPH_DURATION_MS
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                colorBlend = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun triggerSingleBlink() {
        blinkAnimator?.cancel()
        blinkAnimator = ValueAnimator.ofFloat(1f, 0.08f, 1f).apply {
            duration = 140L
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                eyeOpenFraction = anim.animatedValue as Float
            }
            start()
        }
    }

    private fun scheduleNextBlink() {
        mainHandler.removeCallbacks(blinkRunnable)
        val delayMs = Random.nextLong(3_000L, 5_001L)
        mainHandler.postDelayed(blinkRunnable, delayMs)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lastFrameMs = System.nanoTime() / 1_000_000L
        loopAnimator?.cancel()
        loopAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1_000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val nowMs = System.nanoTime() / 1_000_000L
                val dt = ((nowMs - lastFrameMs).coerceIn(1L, 50L)) / 1000f
                lastFrameMs = nowMs

                val speed = when {
                    isListeningYellow -> 2.15f
                    isSpeaking -> 1.55f
                    isWorking -> 1.45f
                    else -> 1.05f
                }
                phase = (phase + dt * speed * 1.25f) % (200f * PI.toFloat())
                ripplePhase = (ripplePhase + dt * 0.72f) % 1f

                // Smoothly animate mouth openness during speaking
                val targetMouth = if (isSpeaking && morphFactor < 0.85f) {
                    val cadence = (sin(phase * 6.4f) * 0.52f + sin(phase * 11.3f + 0.9f) * 0.32f + sin(phase * 16.7f) * 0.16f + 1f) * 0.5f
                    (0.24f + cadence * 0.62f + rmsBoost * 0.25f).coerceIn(0.16f, 1.0f)
                } else {
                    0f
                }
                val smoothing = if (isSpeaking) 0.34f else 0.22f
                mouthOpenness += (targetMouth - mouthOpenness) * smoothing
                invalidate()
            }
            start()
        }
        scheduleNextBlink()
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacksAndMessages(null)
        loopAnimator?.cancel()
        loopAnimator = null
        morphAnimator?.cancel()
        morphAnimator = null
        colorAnimator?.cancel()
        colorAnimator = null
        blinkAnimator?.cancel()
        blinkAnimator = null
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

        val greenPrimary = if (isSpeaking) Color.rgb(92, 255, 179) else Color.rgb(0, 255, 136)
        val greenSecondary = if (isSpeaking) Color.rgb(0, 232, 130) else Color.rgb(0, 208, 110)
        val yellowPrimary = Color.rgb(255, 230, 0)
        val yellowSecondary = Color.rgb(255, 195, 0)

        val primaryColor = lerpColor(greenPrimary, yellowPrimary, colorBlend)
        val secondaryColor = lerpColor(greenSecondary, yellowSecondary, colorBlend)

        if (isMinimizedDot) {
            drawMinimizedDot(canvas, cx, cy, maxR, density, primaryColor)
            return
        }

        val isActive = isListeningYellow || isSpeaking || isWorking || isAlertPulsing
        val glowAlpha = when {
            isAlertPulsing -> 220
            isListeningYellow -> 185
            isSpeaking -> 175
            else -> 130
        }
        glowPaint.shader = RadialGradient(
            cx, cy, maxR,
            intArrayOf(
                Color.argb(glowAlpha, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                Color.argb(62, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.24f, 0.70f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, maxR, glowPaint)

        val breath = if (!isListeningYellow) 1f + sin(phase * 1.1f) * 0.02f else 1f
        val reactiveBoost = when {
            isListeningYellow -> 0.05f + rmsBoost * 0.08f
            isSpeaking -> 0.035f + mouthOpenness * 0.025f
            else -> 0f
        }
        val sphereR = (maxR * (0.76f + reactiveBoost) * breath).coerceAtMost(maxR * 0.92f)

        drawBackdrop(canvas, cx, cy, sphereR)

        // Outer border ring ONLY when Show Border is ON and Border Color != NONE
        if (orbConfig.hasVisibleBorder) {
            val configuredColor = when (orbConfig.borderColor) {
                OrbBorderColorOption.NONE -> primaryColor
                else -> orbConfig.borderColor.colorArgb
            }
            ringPaint.color = configuredColor
            ringPaint.alpha = if (isActive) 248 else 205
            ringPaint.strokeWidth = (orbConfig.borderThicknessDp * density).coerceAtLeast(1f)
            canvas.drawCircle(cx, cy, sphereR, ringPaint)
        }

        // Expanding ripple rings when listening, speaking, working, or alerting
        if (isActive) {
            val waveR1 = sphereR + (maxR - sphereR) * ripplePhase
            ringPaint.color = primaryColor
            ringPaint.alpha = ((1f - ripplePhase) * 165f).toInt().coerceIn(0, 255)
            ringPaint.strokeWidth = (1.4f * density).coerceIn(2f, 4f)
            canvas.drawCircle(cx, cy, waveR1, ringPaint)

            val p2 = (ripplePhase + 0.5f) % 1f
            val waveR2 = sphereR + (maxR - sphereR) * p2
            ringPaint.color = secondaryColor
            ringPaint.alpha = ((1f - p2) * 120f).toInt().coerceIn(0, 255)
            ringPaint.strokeWidth = (1.1f * density).coerceIn(1.5f, 3.2f)
            canvas.drawCircle(cx, cy, waveR2, ringPaint)
        }

        // Subtle gaze drift when idle; slightly focused upward when speaking
        val gazeX = if (isSpeaking) sin(phase * 0.55f) * 0.015f else sin(phase * 0.65f) * 0.048f
        val gazeY = if (isSpeaking) -0.032f else cos(phase * 0.45f) * 0.014f

        val faceWeight = 1f - morphFactor
        val eyeRx = sphereR * 0.145f
        val eyeRy = sphereR * 0.195f * eyeOpenFraction.coerceIn(0.08f, 1f)
        val eyeCenterOffsetX = sphereR * 0.275f
        val eyeCenterY = cy - sphereR * 0.135f + gazeY * sphereR

        val mouthCenterX = cx + gazeX * sphereR * 0.35f
        val mouthCenterY = cy + sphereR * 0.255f + gazeY * sphereR * 0.25f

        val faceDotBase = (sphereR * 0.048f).coerceIn(1.45f * density, 5.2f * density)
        val sphereSizeRatio = (sphereR / (46f * density)).coerceIn(0.62f, 2.15f)
        val scatterSwirl = sin(morphFactor * PI.toFloat()) * sphereR * 0.14f

        for (p in particles) {
            // 1. Target position inside the formed green particle face
            var fx: Float
            var fy: Float
            var faceAlpha: Int
            var faceRadius: Float

            when (p.role) {
                FaceRole.LEFT_EYE -> {
                    val jitterX = sin(phase * 1.9f + p.jitterSeed) * sphereR * 0.008f
                    val jitterY = cos(phase * 1.6f + p.jitterSeed) * sphereR * 0.008f
                    fx = cx - eyeCenterOffsetX + gazeX * sphereR + p.localU * eyeRx + jitterX
                    fy = eyeCenterY + p.localV * eyeRy + jitterY
                    faceAlpha = if (p.localU * p.localU + p.localV * p.localV < 0.38f) 255 else 232
                    faceRadius = faceDotBase * (0.86f + p.sizeScale * 0.28f)
                }
                FaceRole.RIGHT_EYE -> {
                    val jitterX = sin(phase * 1.9f + p.jitterSeed) * sphereR * 0.008f
                    val jitterY = cos(phase * 1.6f + p.jitterSeed) * sphereR * 0.008f
                    fx = cx + eyeCenterOffsetX + gazeX * sphereR + p.localU * eyeRx + jitterX
                    fy = eyeCenterY + p.localV * eyeRy + jitterY
                    faceAlpha = if (p.localU * p.localU + p.localV * p.localV < 0.38f) 255 else 232
                    faceRadius = faceDotBase * (0.86f + p.sizeScale * 0.28f)
                }
                FaceRole.MOUTH -> {
                    // Idle warm smile arc (two tightly stacked bands for crisp visibility at 80dp)
                    val t = p.localU // -1..1
                    val band = p.localV // -0.5 or +0.5
                    val smileX = mouthCenterX + t * sphereR * 0.275f
                    val smileY = mouthCenterY + (1f - t * t) * sphereR * 0.095f + band * sphereR * 0.042f

                    // Speaking open rounded oval (contour + soft inner ring)
                    val angle = (p.roleIndex.toFloat() / p.roleCount.coerceAtLeast(1)) * (2f * PI.toFloat())
                    val ringScale = if (p.roleIndex % 3 == 0) 0.62f else 1.0f
                    val openRx = sphereR * (0.23f + mouthOpenness * 0.07f) * ringScale
                    val openRy = sphereR * (0.045f + mouthOpenness * 0.165f) * ringScale
                    val speakX = mouthCenterX + cos(angle) * openRx
                    val speakY = mouthCenterY + sphereR * 0.02f + sin(angle) * openRy

                    val mBlend = mouthOpenness.coerceIn(0f, 1f)
                    fx = smileX + (speakX - smileX) * mBlend
                    fy = smileY + (speakY - smileY) * mBlend
                    faceAlpha = if (isSpeaking && p.roleIndex % 3 == 0) 195 else 245
                    faceRadius = faceDotBase * (0.80f + p.sizeScale * 0.26f)
                }
                FaceRole.HALO -> {
                    val orbitAngle = p.thetaOffset + phase * 0.35f * p.speedFactor
                    val haloR = sphereR * (0.82f + (p.roleIndex % 3) * 0.045f)
                    fx = cx + cos(orbitAngle) * haloR
                    fy = cy + sin(orbitAngle) * haloR
                    faceAlpha = if (isSpeaking) 135 else 92
                    faceRadius = faceDotBase * 0.56f
                }
            }

            // 2. Target position inside the swirling 3D scattered sphere
            val sAngle = p.thetaOffset + phase * p.speedFactor * 1.15f
            val sinPhi = sin(p.phi)
            val cosPhi = cos(p.phi)
            val x3d = sinPhi * cos(sAngle)
            val y3d = cosPhi
            val z3d = sinPhi * sin(sAngle)
            val radial = sphereR * 0.88f * p.radiusFactor
            val sx = cx + x3d * radial
            val sy = cy + y3d * radial
            val depth = (z3d + 1f) * 0.5f
            val sphereAlpha = (95f + depth * 160f).toInt().coerceIn(72, 255)
            val sphereRadius = density * (1.25f + depth * 1.35f) * p.sizeScale * (0.72f + sphereSizeRatio * 0.28f)

            // 3. Smooth morph interpolation with subtle mid-transition radial flourish
            val swirlX = cos(p.jitterSeed + morphFactor * 2.4f) * scatterSwirl
            val swirlY = sin(p.jitterSeed + morphFactor * 2.4f) * scatterSwirl
            val drawX = fx + (sx - fx) * morphFactor + swirlX
            val drawY = fy + (sy - fy) * morphFactor + swirlY
            val drawR = faceRadius * faceWeight + sphereRadius * morphFactor
            val drawAlpha = (faceAlpha * faceWeight + sphereAlpha * morphFactor).toInt().coerceIn(45, 255)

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
                // Soft, edge-free contrast scrim behind face dots so green eyes/mouth stay legible on bright apps
                if (morphFactor < 0.98f) {
                    val scrimAlpha = (128f * (1f - morphFactor)).toInt().coerceIn(0, 128)
                    backdropPaint.shader = RadialGradient(
                        cx, cy, sphereR * 0.95f,
                        intArrayOf(
                            Color.argb(scrimAlpha, 4, 16, 10),
                            Color.argb((scrimAlpha * 0.55f).toInt(), 3, 12, 8),
                            Color.TRANSPARENT
                        ),
                        floatArrayOf(0.0f, 0.65f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawCircle(cx, cy, sphereR * 0.95f, backdropPaint)
                    backdropPaint.shader = null
                }
            }
            FloatingOrbBackground.BLACK -> {
                backdropPaint.shader = null
                backdropPaint.color = Color.argb(236, 7, 10, 8)
                canvas.drawCircle(cx, cy, sphereR, backdropPaint)
            }
            FloatingOrbBackground.BLURRED -> {
                backdropPaint.shader = RadialGradient(
                    cx, cy, sphereR,
                    intArrayOf(
                        Color.argb(176, 14, 24, 19),
                        Color.argb(112, 8, 14, 11),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0.30f, 0.80f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(cx, cy, sphereR, backdropPaint)
                backdropPaint.shader = null
            }
        }
    }

    private fun drawMinimizedDot(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        maxR: Float,
        density: Float,
        primaryColor: Int
    ) {
        val dotR = maxR * 0.74f
        glowPaint.shader = RadialGradient(
            cx, cy, maxR,
            intArrayOf(
                Color.argb(135, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.32f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, maxR, glowPaint)

        if (orbConfig.floatingBackground == FloatingOrbBackground.BLACK) {
            backdropPaint.shader = null
            backdropPaint.color = Color.argb(232, 10, 12, 11)
            canvas.drawCircle(cx, cy, dotR, backdropPaint)
        }

        if (orbConfig.hasVisibleBorder) {
            ringPaint.color = orbConfig.borderColor.colorArgb
            ringPaint.alpha = 220
            ringPaint.strokeWidth = (orbConfig.borderThicknessDp * density).coerceAtLeast(2f)
            canvas.drawCircle(cx, cy, dotR, ringPaint)
        }

        particlePaint.color = primaryColor
        particlePaint.alpha = 240
        canvas.drawCircle(cx, cy, dotR * 0.40f, particlePaint)
    }

    private fun lerpColor(startColor: Int, endColor: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        val r = (Color.red(startColor) + (Color.red(endColor) - Color.red(startColor)) * f).toInt()
        val g = (Color.green(startColor) + (Color.green(endColor) - Color.green(startColor)) * f).toInt()
        val b = (Color.blue(startColor) + (Color.blue(endColor) - Color.blue(startColor)) * f).toInt()
        return Color.rgb(r, g, b)
    }

    private fun buildParticles(): List<Particle> {
        val eyeCount = 44
        val mouthCount = 52
        val haloCount = 20
        val total = eyeCount * 2 + mouthCount + haloCount
        val goldenAngle = (PI * (1.0 + sqrt(5.0))).toFloat()
        val list = ArrayList<Particle>(total)

        fun addParticle(role: FaceRole, u: Float, v: Float, roleIdx: Int, roleCnt: Int) {
            val idx = list.size
            val t = (idx + 0.5f) / total.toFloat()
            val phi = acos(1f - 2f * t)
            val theta = goldenAngle * idx
            list.add(
                Particle(
                    role = role,
                    localU = u,
                    localV = v,
                    roleIndex = roleIdx,
                    roleCount = roleCnt,
                    thetaOffset = theta,
                    phi = phi,
                    radiusFactor = 0.48f + ((idx % 7) / 7f) * 0.48f,
                    sizeScale = 0.68f + ((idx % 5) / 5f) * 0.68f,
                    speedFactor = 0.72f + ((idx % 4) / 4f) * 0.58f,
                    jitterSeed = idx * 1.37f
                )
            )
        }

        // Vogel sunflower spiral inside the unit disk gives ultra-even glowing eye dots at every size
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

        // Mouth: 2 dense parallel rows across [-1, 1] for a crisp smile at 80dp that morphs to speaking oval
        val halfMouth = mouthCount / 2
        for (i in 0 until mouthCount) {
            val row = if (i < halfMouth) -0.45f else 0.45f
            val col = i % halfMouth
            val u = -1f + (2f * col) / (halfMouth - 1).coerceAtLeast(1)
            addParticle(FaceRole.MOUTH, u, row, i, mouthCount)
        }

        // Subtle outer halo dots in face mode that scatter into the full sphere on yellow listen
        for (i in 0 until haloCount) {
            addParticle(FaceRole.HALO, 0f, 0f, i, haloCount)
        }

        return list
    }

    companion object {
        private const val MORPH_DURATION_MS = 360L
    }
}
