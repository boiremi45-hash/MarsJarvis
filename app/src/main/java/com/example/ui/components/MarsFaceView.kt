package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import com.example.ui.theme.OrbEmerald
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Animated Mars Jarvis facial expressions inside the Green/Talking Orb:
 * - Eyes: random blink every 3-5 seconds; look slightly up / focused when speaking;
 *   subtle left-right glance and gentle 1.0 -> 1.02 breathing when idle; slower blink while listening.
 * - Mouth: opens/closes synced to TTS speech cadence + rmsLevel when speaking;
 *   warm small smile line when idle; small closed line when listening.
 */
@Composable
fun MarsFaceView(
    isSpeaking: Boolean,
    isListening: Boolean,
    rmsLevel: Float,
    accentColor: Color = OrbEmerald,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "mars_face_anim")

    val breathingScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.02f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "face_breathing"
    )

    val idleEyeDriftX by infiniteTransition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "face_eye_drift"
    )

    val speechWave by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 420, easing = LinearEasing)
        ),
        label = "face_speech_wave"
    )

    var isBlinking by remember { mutableStateOf(false) }

    LaunchedEffect(isListening, isSpeaking) {
        while (true) {
            val waitMs = if (isListening) {
                Random.nextLong(4800L, 6500L)
            } else {
                Random.nextLong(3000L, 5000L)
            }
            delay(waitMs)
            isBlinking = true
            delay(130L)
            isBlinking = false
        }
    }

    val eyeOpenFraction by animateFloatAsState(
        targetValue = if (isBlinking) 0.08f else 1.0f,
        animationSpec = tween(durationMillis = 90),
        label = "eye_blink_fraction"
    )

    val animatedRms by animateFloatAsState(
        targetValue = rmsLevel.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 70),
        label = "face_rms"
    )

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val scale = if (!isSpeaking && !isListening) breathingScale else 1.0f
                scaleX = scale
                scaleY = scale
            }
    ) {
        val w = size.width
        val h = size.height
        val faceR = minOf(w, h) * 0.5f
        val cx = w / 2f
        val cy = h / 2f

        // Gaze offsets: slightly up/focused when speaking; subtle left-right drift when idle
        val gazeX = if (isSpeaking || isListening) 0f else idleEyeDriftX * faceR * 0.055f
        val gazeY = if (isSpeaking) -faceR * 0.065f else 0f

        val eyeSpacing = faceR * 0.36f
        val eyeBaseY = cy - faceR * 0.12f + gazeY
        val eyeW = (faceR * 0.16f).coerceAtLeast(4f)
        val fullEyeH = (faceR * 0.24f).coerceAtLeast(5f)
        val curEyeH = (fullEyeH * eyeOpenFraction).coerceAtLeast(2.2f)

        val leftEyeCenter = Offset(cx - eyeSpacing + gazeX, eyeBaseY)
        val rightEyeCenter = Offset(cx + eyeSpacing + gazeX, eyeBaseY)

        listOf(leftEyeCenter, rightEyeCenter).forEach { eyeCenter ->
            // Subtle outer glow around eye
            drawRoundRect(
                color = accentColor.copy(alpha = 0.28f),
                topLeft = Offset(eyeCenter.x - eyeW * 0.72f, eyeCenter.y - curEyeH * 0.72f),
                size = Size(eyeW * 1.44f, curEyeH * 1.44f),
                cornerRadius = CornerRadius(eyeW * 0.72f, eyeW * 0.72f)
            )
            // Main glowing eye
            drawRoundRect(
                color = accentColor,
                topLeft = Offset(eyeCenter.x - eyeW * 0.5f, eyeCenter.y - curEyeH * 0.5f),
                size = Size(eyeW, curEyeH),
                cornerRadius = CornerRadius(eyeW * 0.5f, eyeW * 0.5f)
            )
            // Bright inner highlight when eye is open
            if (eyeOpenFraction > 0.45f) {
                val hlR = (eyeW * 0.18f).coerceAtLeast(1.4f)
                drawCircle(
                    color = Color.White.copy(alpha = 0.85f),
                    radius = hlR,
                    center = Offset(eyeCenter.x - eyeW * 0.14f, eyeCenter.y - curEyeH * 0.20f)
                )
            }
        }

        // Mouth geometry
        val mouthY = cy + faceR * 0.27f
        val mouthHalfW = faceR * 0.26f

        when {
            isSpeaking -> {
                // Combine rmsLevel with natural voice modulation so mouth moves vividly during TTS
                val cadence = 0.38f + 0.42f * ((sin(speechWave) + 1f) * 0.5f)
                val openness = (maxOf(animatedRms, cadence * 0.78f)).coerceIn(0.18f, 1.0f)
                val mouthW = mouthHalfW * (1.55f + openness * 0.35f)
                val mouthH = (faceR * 0.22f * openness).coerceAtLeast(3.5f)

                drawRoundRect(
                    color = accentColor.copy(alpha = 0.25f),
                    topLeft = Offset(cx - mouthW * 0.54f, mouthY - mouthH * 0.58f),
                    size = Size(mouthW * 1.08f, mouthH * 1.16f),
                    cornerRadius = CornerRadius(mouthH * 0.58f, mouthH * 0.58f)
                )
                drawRoundRect(
                    color = accentColor,
                    topLeft = Offset(cx - mouthW * 0.5f, mouthY - mouthH * 0.5f),
                    size = Size(mouthW, mouthH),
                    cornerRadius = CornerRadius(mouthH * 0.5f, mouthH * 0.5f)
                )
            }

            isListening -> {
                // Small closed mouth line
                val smallW = mouthHalfW * 0.58f
                drawLine(
                    color = accentColor,
                    start = Offset(cx - smallW, mouthY),
                    end = Offset(cx + smallW, mouthY),
                    strokeWidth = (faceR * 0.055f).coerceAtLeast(2.5f),
                    cap = StrokeCap.Round
                )
            }

            else -> {
                // Warm small smile line when idle
                val smilePath = Path().apply {
                    moveTo(cx - mouthHalfW * 0.85f, mouthY - faceR * 0.02f)
                    quadraticTo(
                        cx,
                        mouthY + faceR * 0.13f,
                        cx + mouthHalfW * 0.85f,
                        mouthY - faceR * 0.02f
                    )
                }
                drawPath(
                    path = smilePath,
                    color = accentColor,
                    style = Stroke(
                        width = (faceR * 0.055f).coerceAtLeast(2.6f),
                        cap = StrokeCap.Round
                    )
                )
            }
        }
    }
}
