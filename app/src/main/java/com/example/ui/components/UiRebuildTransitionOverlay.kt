package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalMarsUiStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

@Composable
fun UiRebuildTransitionOverlay(
    isVisible: Boolean,
    progress: Float,
    statusText: String,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn(tween(240)),
        exit = fadeOut(tween(420)),
        modifier = modifier.fillMaxSize()
    ) {
        val style = LocalMarsUiStyle.current
        val animatedProgress by animateFloatAsState(
            targetValue = progress.coerceIn(0f, 1f),
            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
            label = "rebuild_progress"
        )
        val infinite = rememberInfiniteTransition(label = "rebuild_anim")
        val spin by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing)),
            label = "rebuild_spin"
        )
        val pulse by infinite.animateFloat(
            initialValue = 0.2f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "rebuild_pulse"
        )

        val primary = style.primaryColor
        val accent = style.accentColor

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            primary.copy(alpha = 0.16f),
                            Color.Black.copy(alpha = 0.90f),
                            Color.Black.copy(alpha = 0.96f)
                        )
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val maxR = min(size.width, size.height) * 0.44f

                // Expanding shockwave rings
                for (i in 0..2) {
                    val phase = ((animatedProgress + i * 0.33f) % 1f)
                    drawCircle(
                        color = (if (i % 2 == 0) primary else accent).copy(alpha = (1f - phase) * 0.55f),
                        radius = maxR * (0.28f + phase * 0.95f),
                        center = center,
                        style = Stroke(width = (3f - i * 0.6f).dp.toPx())
                    )
                }

                // Rotating morphing geometry rings
                rotate(degrees = spin, pivot = center) {
                    drawCircle(
                        color = primary.copy(alpha = 0.35f + 0.3f * pulse),
                        radius = maxR * 0.56f,
                        center = center,
                        style = Stroke(width = 2.dp.toPx())
                    )
                    for (k in 0 until 12) {
                        val angle = (k * 30.0) * (PI / 180.0)
                        val px = center.x + (cos(angle) * maxR * 0.56f).toFloat()
                        val py = center.y + (sin(angle) * maxR * 0.56f).toFloat()
                        drawCircle(
                            color = if (k % 2 == 0) primary else accent,
                            radius = if (k % 2 == 0) 4.dp.toPx() else 2.5.dp.toPx(),
                            center = Offset(px, py)
                        )
                    }
                }

                rotate(degrees = -spin * 0.7f, pivot = center) {
                    for (k in 0 until 8) {
                        val angle = (k * 45.0) * (PI / 180.0)
                        val inner = maxR * 0.25f
                        val outer = maxR * (0.36f + 0.16f * pulse)
                        drawLine(
                            color = accent.copy(alpha = 0.45f),
                            start = Offset(
                                center.x + (cos(angle) * inner).toFloat(),
                                center.y + (sin(angle) * inner).toFloat()
                            ),
                            end = Offset(
                                center.x + (cos(angle) * outer).toFloat(),
                                center.y + (sin(angle) * outer).toFloat()
                            ),
                            strokeWidth = 2.dp.toPx()
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "TRANSFORMING UI",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = primary,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = statusText.ifBlank { "Rebuilding interface layout..." },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.9f),
                    textAlign = TextAlign.Center
                )
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    color = accent,
                    trackColor = Color.White.copy(alpha = 0.16f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(50))
                )
                Text(
                    text = "${(animatedProgress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent
                )
            }
        }
    }
}
