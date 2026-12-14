package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.StopScreenShare
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MarkChatUnread
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ai.ScreenSuggestionOption
import com.example.ai.SuggestedReplyOption
import com.example.system.StorageScanResult
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.HudBorderCyan
import com.example.ui.theme.HudBorderMuted
import com.example.ui.theme.HudGlassPanel
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.OrbEmerald
import com.example.ui.theme.SignalEmeraldContainer
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.IncomingMessageAlert
import kotlinx.coroutines.delay

/**
 * Exact Typewriter Caption below the Orb:
 * - Text color: WHITE ONLY (#FFFFFF)
 * - Background: TRANSPARENT / NO background box or card
 * - Font size: 12.5sp (12sp-13sp)
 * - Blinking cursor "|" at the end
 */
@Composable
fun TypewriterOrbCaption(
    caption: String,
    modifier: Modifier = Modifier
) {
    var previousCaption by remember { mutableStateOf("") }
    var visibleChars by remember { mutableIntStateOf(0) }

    LaunchedEffect(caption) {
        val start = if (previousCaption.isNotEmpty() && caption.startsWith(previousCaption)) {
            visibleChars.coerceIn(0, caption.length)
        } else {
            0
        }
        previousCaption = caption
        visibleChars = start
        if (caption.isNotEmpty()) {
            for (i in (start + 1)..caption.length) {
                visibleChars = i
                delay(24L)
            }
        }
    }

    val blinkTransition = rememberInfiniteTransition(label = "cursor_blink")
    val cursorAlpha by blinkTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 480, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "cursor_alpha"
    )

    AnimatedVisibility(
        visible = caption.isNotBlank(),
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(450)),
        modifier = modifier
    ) {
        val shown = caption.take(visibleChars)
        val cursor = if (cursorAlpha > 0.45f) "|" else " "
        Text(
            text = "$shown$cursor",
            color = Color.White,
            style = TextStyle(
                color = Color.White,
                fontSize = 12.5.sp,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.78f),
                    offset = Offset(0f, 1.5f),
                    blurRadius = 4f
                )
            ),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .testTag("orb_typewriter_caption")
        )
    }
}

@Composable
fun LiveScreenSharePill(
    observation: String,
    onStopSharing: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("live_screen_share_pill"),
        shape = RoundedCornerShape(16.dp),
        color = SignalEmeraldContainer,
        border = BorderStroke(1.dp, OrbEmerald.copy(alpha = 0.8f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(OrbEmerald)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Mars can see your screen",
                    style = MaterialTheme.typography.labelLarge,
                    color = OrbEmerald
                )
                if (observation.isNotBlank()) {
                    Text(
                        text = observation,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            OutlinedButton(
                onClick = onStopSharing,
                border = BorderStroke(1.dp, GoldPrimary),
                modifier = Modifier.testTag("stop_sharing_pill_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.StopScreenShare,
                    contentDescription = "Stop Sharing",
                    tint = GoldPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Stop Sharing", color = GoldPrimary)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartSuggestionsCard(
    options: List<ScreenSuggestionOption>,
    prompt: String?,
    onSelect: (ScreenSuggestionOption) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    HudGlassCard(
        borderColor = GoldPrimary,
        modifier = modifier.testTag("smart_suggestions_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.TouchApp, contentDescription = null, tint = GoldPrimary)
                Text(
                    text = prompt ?: "Did you mean one of these?",
                    style = MaterialTheme.typography.titleSmall,
                    color = GoldPrimary
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = "Dismiss suggestions", tint = TextSecondary)
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Tap an option or say its number:",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { option ->
                OutlinedButton(
                    onClick = { onSelect(option) },
                    border = BorderStroke(1.dp, GoldPrimary),
                    modifier = Modifier.testTag("suggestion_option_${option.number}")
                ) {
                    Text("${option.number}. ${option.label}", color = TextPrimary)
                }
            }
        }
    }
}

@Composable
fun IncomingMessageAlertCard(
    alert: IncomingMessageAlert,
    suggestedReplies: List<SuggestedReplyOption>,
    isGeneratingReplies: Boolean,
    onSuggestReply: () -> Unit,
    onPickReply: (SuggestedReplyOption) -> Unit,
    onUserWillType: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    HudGlassCard(
        borderColor = OrbEmerald,
        modifier = modifier.testTag("incoming_message_alert_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.MarkChatUnread, contentDescription = null, tint = OrbEmerald)
                Text(
                    text = "${alert.appLabel} - ${alert.senderName} sent a message",
                    style = MaterialTheme.typography.titleSmall,
                    color = OrbEmerald
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = "Dismiss message alert", tint = TextSecondary)
            }
        }
        if (alert.messageText.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = alert.messageText,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(10.dp))

        if (isGeneratingReplies) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = GoldPrimary,
                    strokeWidth = 2.dp
                )
                Text("Generating Short, Funny, and Formal replies...", color = GoldPrimary)
            }
        } else if (suggestedReplies.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                suggestedReplies.forEach { reply ->
                    OutlinedButton(
                        onClick = { onPickReply(reply) },
                        border = BorderStroke(1.dp, GoldPrimary),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "${reply.tone}: ${reply.text}",
                            color = TextPrimary,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onSuggestReply,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GoldPrimary,
                        contentColor = ObsidianVoid
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("alert_suggest_reply_button")
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Suggest Reply")
                }
                OutlinedButton(
                    onClick = onUserWillType,
                    border = BorderStroke(1.dp, OrbEmerald),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("alert_user_type_button")
                ) {
                    Text("I Will Type It", color = OrbEmerald)
                }
            }
        }
    }
}

@Composable
fun StorageScanResultCard(
    result: StorageScanResult,
    onClearSpace: () -> Unit,
    onLeaveIt: () -> Unit,
    modifier: Modifier = Modifier
) {
    HudGlassCard(
        borderColor = OrbEmerald,
        modifier = modifier.testTag("storage_scan_result_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Filled.CleaningServices, contentDescription = null, tint = OrbEmerald)
            Text(
                text = "STORAGE SCAN COMPLETE (${result.usedPercent}% USED)",
                style = MaterialTheme.typography.titleSmall,
                color = OrbEmerald
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = result.summarySpeech,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onClearSpace,
                colors = ButtonDefaults.buttonColors(
                    containerColor = OrbEmerald,
                    contentColor = ObsidianVoid
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("storage_clear_space_button")
            ) {
                Text("Clear Space")
            }
            OutlinedButton(
                onClick = onLeaveIt,
                border = BorderStroke(1.dp, GoldAmber),
                modifier = Modifier
                    .weight(1f)
                    .testTag("storage_leave_it_button")
            ) {
                Text("Leave It", color = GoldAmber)
            }
        }
    }
}

@Composable
fun GreenLaserScanOverlay(
    isScanning: Boolean,
    progress: Int,
    captionText: String,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = isScanning,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(240)),
        modifier = modifier.fillMaxSize()
    ) {
        val transition = rememberInfiniteTransition(label = "laser_scan")
        val sweep by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1250, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "laser_sweep"
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x66001A0C))
                .testTag("green_laser_scan_overlay")
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height

                // Holographic neon green matrix grid
                val gridStep = 44.dp.toPx()
                var x = 0f
                while (x <= w) {
                    drawLine(
                        color = OrbEmerald.copy(alpha = 0.22f),
                        start = Offset(x, 0f),
                        end = Offset(x, h),
                        strokeWidth = 1f
                    )
                    x += gridStep
                }
                var y = 0f
                while (y <= h) {
                    drawLine(
                        color = OrbEmerald.copy(alpha = 0.22f),
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1f
                    )
                    y += gridStep
                }

                // Sweeping laser beam top-to-bottom
                val beamY = sweep * h
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            OrbEmerald.copy(alpha = 0.42f),
                            OrbEmerald.copy(alpha = 0.92f),
                            OrbEmerald.copy(alpha = 0.42f),
                            Color.Transparent
                        ),
                        startY = (beamY - 56f).coerceAtLeast(0f),
                        endY = (beamY + 56f).coerceAtMost(h)
                    ),
                    topLeft = Offset(0f, (beamY - 56f).coerceAtLeast(0f)),
                    size = androidx.compose.ui.geometry.Size(w, 112f)
                )
                drawLine(
                    color = Color.White,
                    start = Offset(0f, beamY),
                    end = Offset(w, beamY),
                    strokeWidth = 3.5f
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = HudGlassPanel.copy(alpha = 0.9f),
                    border = BorderStroke(1.5.dp, OrbEmerald)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "STORAGE SCAN",
                            style = MaterialTheme.typography.labelMedium,
                            color = OrbEmerald
                        )
                        Text(
                            text = "$progress%",
                            style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold),
                            color = Color.White
                        )
                    }
                }
                TypewriterOrbCaption(caption = captionText)
            }
        }
    }
}
