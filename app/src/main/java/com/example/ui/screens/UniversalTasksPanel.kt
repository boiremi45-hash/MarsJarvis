package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ai.PlanStepStatus
import com.example.ai.UniversalPlanStep
import com.example.data.model.UniversalCommandRun
import com.example.ui.components.CommandInputBar
import com.example.ui.components.HudGlassCard
import com.example.ui.theme.AlertAmber
import com.example.ui.theme.AlertAmberContainer
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.ArcCyanContainer
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.DangerCrimsonContainer
import com.example.ui.theme.HudBorderCyan
import com.example.ui.theme.HudBorderMuted
import com.example.ui.theme.HudGlassPanel
import com.example.ui.theme.MarsEmber
import com.example.ui.theme.MarsEmberContainer
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SignalEmeraldContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.AiRoutingState
import com.example.ui.viewmodel.JarvisUiState
import com.example.voice.VoiceActivationState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UniversalTasksPanel(
    uiState: JarvisUiState,
    onRunMultiCommand: (String) -> Unit,
    onPushToTalk: () -> Unit,
    onConfirmPendingStep: () -> Unit,
    onSkipPendingStep: () -> Unit,
    onRetryRecoveryStep: () -> Unit,
    onSkipRecoveryStep: () -> Unit,
    onAbortPlan: () -> Unit,
    onCaptureScreenPreview: () -> Unit,
    onRequestScreenCapture: () -> Unit,
    onStopScreenCapture: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onClearUniversalHistory: () -> Unit,
    onExecuteCommand: (String) -> Unit = onRunMultiCommand,
    modifier: Modifier = Modifier
) {
    var commandInput by rememberSaveable { mutableStateOf("") }
    val dateFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("universal_tasks_panel"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Voice + Text Multi-Command Input & Presets
        item {
            HudGlassCard(borderColor = HudBorderCyan) {
                Text(
                    text = "UNIVERSAL MULTI-COMMAND ENGINE V2",
                    style = MaterialTheme.typography.titleSmall,
                    color = ArcCyan
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Speak or type any sequence across TikTok, WhatsApp, YouTube, Settings, Camera, Spotify, or any installed app.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))

                CommandInputBar(
                    value = commandInput,
                    onValueChange = { commandInput = it },
                    onSend = {
                        if (commandInput.isNotBlank()) {
                            onRunMultiCommand(commandInput.trim())
                            commandInput = ""
                        }
                    },
                    onPushToTalk = onPushToTalk,
                    isListening = uiState.voiceActivationState == VoiceActivationState.LISTENING_COMMAND
                )

                if (uiState.partialTranscript.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Hearing: \"${uiState.partialTranscript}\"",
                        style = MaterialTheme.typography.labelMedium,
                        color = SignalEmerald
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val sampleMultiCommands = listOf(
                        "open tiktok, go to profile, scroll, like first video, go home, lock phone",
                        "open whatsapp, search John, send 'hello', go home",
                        "turn on wifi, open youtube, search Davido, play first video, increase volume",
                        "open settings, turn on bluetooth, go back, open camera"
                    )
                    sampleMultiCommands.forEach { sample ->
                        AssistChip(
                            onClick = { onRunMultiCommand(sample) },
                            label = {
                                Text(
                                    text = sample,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.GraphicEq,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = HudGlassPanel,
                                labelColor = TextPrimary,
                                leadingIconContentColor = ArcCyan
                            ),
                            border = BorderStroke(1.dp, HudBorderMuted)
                        )
                    }
                }
            }
        }

        // 2. Hybrid Vision + Accessibility Bridge Controls
        item {
            HudGlassCard(borderColor = HudBorderMuted) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "VISION + ACCESSIBILITY HYBRID",
                        style = MaterialTheme.typography.titleSmall,
                        color = SignalEmerald
                    )
                    Text(
                        text = if (uiState.memory.settings.autoConfirmSafeActions) "AUTO SAFE: ON" else "CONFIRM ALL",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (uiState.memory.settings.autoConfirmSafeActions) SignalEmerald else AlertAmber
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = if (uiState.screenCaptureReady) onStopScreenCapture else onRequestScreenCapture,
                        border = BorderStroke(1.dp, if (uiState.screenCaptureReady) SignalEmerald else ArcCyan),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("toggle_screen_vision_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Visibility,
                            contentDescription = null,
                            tint = if (uiState.screenCaptureReady) SignalEmerald else ArcCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (uiState.screenCaptureReady) "Vision Active" else "Enable Vision",
                            color = if (uiState.screenCaptureReady) SignalEmerald else ArcCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenAccessibilitySettings,
                        border = BorderStroke(1.dp, if (uiState.accessibilityEnabled) SignalEmerald else MarsEmber),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tasks_accessibility_button")
                    ) {
                        Text(
                            text = if (uiState.accessibilityEnabled) "Bridge Active" else "Enable Bridge",
                            color = if (uiState.accessibilityEnabled) SignalEmerald else MarsEmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 3. Planner Loading or Error Banner
        if (uiState.aiRoutingState == AiRoutingState.Processing) {
            item {
                HudGlassCard(borderColor = ArcCyan) {
                    Text(
                        text = "GENERATING UNIVERSAL STEP PLAN...",
                        style = MaterialTheme.typography.labelMedium,
                        color = ArcCyan
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        color = ArcCyan,
                        trackColor = HudGlassPanel,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        } else if (uiState.aiRoutingState is AiRoutingState.Error) {
            item {
                HudGlassCard(borderColor = DangerCrimson) {
                    Text(
                        text = "PLANNER NOTICE: ${uiState.aiRoutingState.message}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DangerCrimson
                    )
                }
            }
        }

        // 4. Safety Gate Confirmation Prompt
        val confirmStep = uiState.pendingConfirmationStep
        if (confirmStep != null) {
            item {
                HudGlassCard(
                    borderColor = if (confirmStep.isDangerous) DangerCrimson else AlertAmber,
                    modifier = Modifier.testTag("safety_confirmation_card")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Security,
                            contentDescription = null,
                            tint = if (confirmStep.isDangerous) DangerCrimson else AlertAmber
                        )
                        Text(
                            text = if (confirmStep.isDangerous) "SAFETY CONFIRMATION REQUIRED" else "CONFIRM ACTION STEP",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (confirmStep.isDangerous) DangerCrimson else AlertAmber
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Step ${confirmStep.stepNumber}: ${confirmStep.description}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextPrimary
                    )
                    if (confirmStep.value.isNotBlank()) {
                        Text(
                            text = "Payload: \"${confirmStep.value}\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onConfirmPendingStep,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SignalEmerald,
                                contentColor = ObsidianVoid
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("confirm_step_button")
                        ) {
                            Text("Confirm")
                        }
                        OutlinedButton(
                            onClick = onSkipPendingStep,
                            border = BorderStroke(1.dp, AlertAmber),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("skip_confirm_step_button")
                        ) {
                            Text("Skip", color = AlertAmber)
                        }
                        OutlinedButton(
                            onClick = onAbortPlan,
                            border = BorderStroke(1.dp, DangerCrimson),
                            modifier = Modifier.testTag("abort_confirm_plan_button")
                        ) {
                            Text("Stop", color = DangerCrimson)
                        }
                    }
                }
            }
        }

        // 5. Smart Recovery Prompt
        val recoveryStep = uiState.recoveryStep
        if (recoveryStep != null) {
            item {
                HudGlassCard(
                    borderColor = AlertAmber,
                    modifier = Modifier.testTag("smart_recovery_card")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = AlertAmber
                        )
                        Text(
                            text = "SMART RECOVERY // STEP ${recoveryStep.stepNumber}",
                            style = MaterialTheme.typography.titleSmall,
                            color = AlertAmber
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = uiState.recoveryPromptMessage
                            ?: "I could not locate ${recoveryStep.target.ifBlank { recoveryStep.verb.name }}. Would you like me to try again or skip?",
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onRetryRecoveryStep,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ArcCyan,
                                contentColor = ObsidianVoid
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("retry_recovery_button")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Try Again")
                        }
                        OutlinedButton(
                            onClick = onSkipRecoveryStep,
                            border = BorderStroke(1.dp, MarsEmber),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("skip_recovery_button")
                        ) {
                            Icon(Icons.Filled.SkipNext, contentDescription = null, tint = MarsEmber, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Skip", color = MarsEmber)
                        }
                        OutlinedButton(
                            onClick = onAbortPlan,
                            border = BorderStroke(1.dp, DangerCrimson)
                        ) {
                            Text("Stop", color = DangerCrimson)
                        }
                    }
                }
            }
        }

        if (uiState.screenSuggestions.isNotEmpty()) {
            item {
                com.example.ui.components.SmartSuggestionsCard(
                    options = uiState.screenSuggestions,
                    prompt = uiState.suggestionPrompt,
                    onSelect = { onExecuteCommand("${it.number}") },
                    onDismiss = { }
                )
            }
        }

        // 6. Live Plan Checklist
        val plan = uiState.activePlan
        if (plan != null) {
            item {
                HudGlassCard(
                    borderColor = if (uiState.isPlanRunning) ArcCyan else HudBorderMuted,
                    modifier = Modifier.testTag("live_plan_checklist_card")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "LIVE EXECUTION PLAN (${plan.steps.count { it.status == PlanStepStatus.DONE }}/${plan.steps.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = ArcCyan
                            )
                            Text(
                                text = plan.rawCommand,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (uiState.isPlanRunning) {
                            OutlinedButton(
                                onClick = onAbortPlan,
                                border = BorderStroke(1.dp, DangerCrimson),
                                modifier = Modifier.testTag("abort_running_plan_button")
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = null, tint = DangerCrimson, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Stop", color = DangerCrimson)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    plan.steps.forEachIndexed { idx, step ->
                        if (idx > 0) Spacer(modifier = Modifier.height(8.dp))
                        PlanChecklistStepRow(step = step)
                    }
                }
            }
        }

        // 7. Live Screenshot Preview ("What Jarvis Sees")
        item {
            HudGlassCard(
                borderColor = HudBorderMuted,
                modifier = Modifier.testTag("live_screenshot_preview_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "WHAT JARVIS SEES // LIVE SCREENSHOT",
                        style = MaterialTheme.typography.titleSmall,
                        color = MarsEmber
                    )
                    OutlinedButton(
                        onClick = onCaptureScreenPreview,
                        border = BorderStroke(1.dp, ArcCyan),
                        modifier = Modifier.testTag("capture_preview_now_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CameraAlt,
                            contentDescription = null,
                            tint = ArcCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Capture", color = ArcCyan)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))

                val screenshot = uiState.latestScreenshot
                if (screenshot != null) {
                    val ratio = (screenshot.width.toFloat() / screenshot.height.coerceAtLeast(1).toFloat())
                        .coerceIn(0.45f, 1.8f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(ratio)
                            .clip(RoundedCornerShape(14.dp))
                            .background(ObsidianVoid)
                            .border(1.dp, HudBorderCyan, RoundedCornerShape(14.dp))
                    ) {
                        Image(
                            bitmap = screenshot.asImageBitmap(),
                            contentDescription = stringResource(id = R.string.cd_live_screenshot),
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )
                        val targetPoint = uiState.lastVisionTarget
                        if (targetPoint != null) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val cx = (targetPoint.first / 1000f) * size.width
                                val cy = (targetPoint.second / 1000f) * size.height
                                drawCircle(
                                    color = MarsEmber,
                                    radius = 24f,
                                    center = Offset(cx, cy),
                                    style = Stroke(width = 4f)
                                )
                                drawCircle(
                                    color = ArcCyan,
                                    radius = 8f,
                                    center = Offset(cx, cy)
                                )
                                drawLine(
                                    color = ArcCyan,
                                    start = Offset(cx - 34f, cy),
                                    end = Offset(cx + 34f, cy),
                                    strokeWidth = 2.5f
                                )
                                drawLine(
                                    color = ArcCyan,
                                    start = Offset(cx, cy - 34f),
                                    end = Offset(cx, cy + 34f),
                                    strokeWidth = 2.5f
                                )
                            }
                        }
                    }
                    if (uiState.lastVisionTarget != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Last Vision Target: (${uiState.lastVisionTarget.first}/1000, ${uiState.lastVisionTarget.second}/1000)",
                            style = MaterialTheme.typography.labelSmall,
                            color = ArcCyan
                        )
                    }
                } else {
                    Text(
                        text = "No screenshot captured yet. Enable Vision above or tap Capture to inspect the current screen with Gemini Vision.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        }

        // 8. Context Memory (Last 5 Steps)
        item {
            HudGlassCard(borderColor = HudBorderMuted) {
                Text(
                    text = "CONTEXT MEMORY (LAST ${uiState.memory.contextSteps.size}/5 STEPS)",
                    style = MaterialTheme.typography.titleSmall,
                    color = ArcCyan
                )
                Spacer(modifier = Modifier.height(6.dp))
                if (uiState.memory.contextSteps.isEmpty()) {
                    Text(
                        text = "Jarvis remembers the last 5 executed steps so follow-up commands like \"open it\" know what you searched.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                } else {
                    uiState.memory.contextSteps.reversed().forEachIndexed { idx, ctx ->
                        if (idx > 0) Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "• [${ctx.verb}] ${ctx.target.ifBlank { ctx.stepDescription }} — ${ctx.outcome}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 9. Multi-Command History with "Run Again"
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.History, contentDescription = null, tint = MarsEmber)
                    Text(
                        text = "MULTI-COMMAND HISTORY (${uiState.memory.universalHistory.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MarsEmber
                    )
                }
                if (uiState.memory.universalHistory.isNotEmpty()) {
                    TextButton(onClick = onClearUniversalHistory) {
                        Text("Clear", color = DangerCrimson)
                    }
                }
            }
        }

        if (uiState.memory.universalHistory.isEmpty()) {
            item {
                HudGlassCard(borderColor = HudBorderMuted) {
                    Text(
                        text = "No multi-step commands executed yet. Run a preset or type your own multi-command above.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        } else {
            items(uiState.memory.universalHistory, key = { it.id }) { run ->
                UniversalHistoryCard(
                    run = run,
                    timeLabel = dateFormat.format(Date(run.timestamp)),
                    onRunAgain = { onRunMultiCommand(run.command) }
                )
            }
        }
    }
}

@Composable
private fun PlanChecklistStepRow(step: UniversalPlanStep) {
    val borderColor = when (step.status) {
        PlanStepStatus.RUNNING -> ArcCyan
        PlanStepStatus.DONE -> SignalEmerald.copy(alpha = 0.6f)
        PlanStepStatus.AWAITING_CONFIRMATION, PlanStepStatus.RECOVERY_NEEDED -> AlertAmber
        PlanStepStatus.FAILED -> DangerCrimson
        PlanStepStatus.SKIPPED, PlanStepStatus.PENDING -> HudBorderMuted
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(HudGlassPanel.copy(alpha = 0.72f))
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(ObsidianVoid),
            contentAlignment = Alignment.Center
        ) {
            when (step.status) {
                PlanStepStatus.RUNNING -> CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = ArcCyan
                )
                PlanStepStatus.DONE -> Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = "Step completed",
                    tint = SignalEmerald,
                    modifier = Modifier.size(20.dp)
                )
                PlanStepStatus.AWAITING_CONFIRMATION, PlanStepStatus.RECOVERY_NEEDED -> Icon(
                    imageVector = Icons.Filled.PauseCircle,
                    contentDescription = "Step paused",
                    tint = AlertAmber,
                    modifier = Modifier.size(20.dp)
                )
                PlanStepStatus.SKIPPED -> Icon(
                    imageVector = Icons.Filled.SkipNext,
                    contentDescription = "Step skipped",
                    tint = TextMuted,
                    modifier = Modifier.size(18.dp)
                )
                PlanStepStatus.FAILED -> Icon(
                    imageVector = Icons.Filled.ErrorOutline,
                    contentDescription = "Step failed",
                    tint = DangerCrimson,
                    modifier = Modifier.size(20.dp)
                )
                PlanStepStatus.PENDING -> Text(
                    text = "${step.stepNumber}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = step.description,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (step.status == PlanStepStatus.SKIPPED) TextMuted else TextPrimary,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (step.isDangerous) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = DangerCrimsonContainer,
                        border = BorderStroke(1.dp, DangerCrimson.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = "GUARDED",
                            style = MaterialTheme.typography.labelSmall,
                            color = DangerCrimson,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Text(
                text = step.statusNote.ifBlank { "${step.verb.name} -> ${step.target.ifBlank { "system" }}" },
                style = MaterialTheme.typography.labelSmall,
                color = if (step.status == PlanStepStatus.DONE) SignalEmerald else TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun UniversalHistoryCard(
    run: UniversalCommandRun,
    timeLabel: String,
    onRunAgain: () -> Unit
) {
    val badgeColor = when (run.status) {
        "COMPLETED" -> SignalEmerald
        "ABORTED" -> DangerCrimson
        else -> AlertAmber
    }
    val badgeBg = when (run.status) {
        "COMPLETED" -> SignalEmeraldContainer
        "ABORTED" -> DangerCrimsonContainer
        else -> AlertAmberContainer
    }

    HudGlassCard(borderColor = HudBorderMuted) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = badgeBg,
                border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.5f))
            ) {
                Text(
                    text = "${run.status} • ${run.completedSteps}/${run.totalSteps}",
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeColor,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = run.command,
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary
        )
        if (run.stepDescriptions.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = run.stepDescriptions.take(4).joinToString(" -> "),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Button(
                onClick = onRunAgain,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ArcCyanContainer,
                    contentColor = ArcCyan
                ),
                border = BorderStroke(1.dp, ArcCyan),
                modifier = Modifier.testTag("run_again_${run.id}")
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Run Again")
            }
        }
    }
}
