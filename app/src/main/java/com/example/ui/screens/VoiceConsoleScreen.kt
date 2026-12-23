package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.text.style.TextOverflow
import com.example.ai.ClipboardCommandHelper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.components.AutoChatStatusBanner
import com.example.ui.components.CommandInputBar
import com.example.ui.components.HudGlassCard
import com.example.ui.components.OrbitalCoreVisualizer
import com.example.ui.components.VoiceStatusPill
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.ArcCyanContainer
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.HudBorderCyan
import com.example.ui.theme.HudBorderMuted
import com.example.ui.theme.HudGlassPanel
import com.example.ui.theme.MarsEmber
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.AiRoutingState
import com.example.ui.viewmodel.JarvisUiState
import com.example.voice.VoiceActivationState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun VoiceConsoleScreen(
    uiState: JarvisUiState,
    onPushToTalk: () -> Unit,
    onStopPushToTalk: () -> Unit,
    onToggleContinuous: () -> Unit,
    onToggleMute: () -> Unit,
    onExecuteCommand: (String) -> Unit,
    onClearHistory: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    onStopAutoChat: () -> Unit = {},
    onClearAutoChatDebugLog: () -> Unit = {},
    onCopyText: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var commandText by rememberSaveable { mutableStateOf("") }
    val timeFormatter = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    val settings = uiState.memory.settings
    val isListening = uiState.voiceActivationState == VoiceActivationState.LISTENING_COMMAND ||
        uiState.isConversationModeActive
    val effectiveOrbState = if (uiState.isConversationModeActive && uiState.voiceActivationState == VoiceActivationState.IDLE) {
        VoiceActivationState.LISTENING_COMMAND
    } else if (uiState.isPassiveListeningActive && uiState.voiceActivationState == VoiceActivationState.IDLE) {
        VoiceActivationState.STANDBY_WAKE_WORD
    } else {
        uiState.voiceActivationState
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("voice_console_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            HudGlassCard(borderColor = HudBorderCyan) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "VOICE CONSOLE",
                        style = MaterialTheme.typography.headlineSmall,
                        color = ArcCyan
                    )

                    val isThinking = uiState.aiRoutingState == AiRoutingState.Processing
                    OrbitalCoreVisualizer(
                        activationState = effectiveOrbState,
                        rmsLevel = uiState.rmsLevel,
                        size = uiState.orbConfig.orbSizeDp.coerceIn(80, 220).dp,
                        orbConfig = uiState.orbConfig,
                        isWorking = isListening || uiState.isPlanRunning || isThinking,
                        isThinkingYellow = isThinking,
                        isStaticPaused = uiState.autoChatState.isActive,
                        onClick = {
                            if (uiState.voiceActivationState == VoiceActivationState.LISTENING_COMMAND) {
                                onStopPushToTalk()
                            } else {
                                onPushToTalk()
                            }
                        }
                    )

                    VoiceStatusPill(
                        state = effectiveOrbState,
                        wakeWord = settings.wakeWord,
                        isThinking = isThinking,
                        isHoldToTalk = uiState.isHoldToTalkActive
                    )

                    val remembered = uiState.rememberedEntityLabel
                    if (!remembered.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = HudGlassPanel,
                            border = BorderStroke(1.dp, ArcCyan.copy(alpha = 0.55f)),
                            modifier = Modifier.testTag("chat_memory_indicator_chip")
                        ) {
                            Text(
                                text = "Remembering: $remembered",
                                style = MaterialTheme.typography.labelSmall,
                                color = ArcCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                    }

                    if (uiState.autoChatState.isActive || uiState.autoChatState.debugLog.isNotEmpty()) {
                        AutoChatStatusBanner(
                            autoChatState = uiState.autoChatState,
                            onStopAutoChat = onStopAutoChat,
                            onClearDebugLog = onClearAutoChatDebugLog,
                            accentColor = ArcCyan,
                            stopContainerColor = DangerCrimson,
                            bannerTestTag = "chat_autochat_banner",
                            stopTestTag = "chat_stop_autochat_button"
                        )
                    }

                    when (val aiState = uiState.aiRoutingState) {
                        AiRoutingState.Processing -> {
                            LinearProgressIndicator(
                                color = ArcCyan,
                                trackColor = HudGlassPanel,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "${uiState.currentProviderLabel} thinking...",
                                style = MaterialTheme.typography.labelMedium,
                                color = ArcCyan
                            )
                        }
                        is AiRoutingState.Error -> {
                            Text(
                                text = "AI Error: ${aiState.message}",
                                style = MaterialTheme.typography.bodyLarge,
                                color = DangerCrimson
                            )
                        }
                        AiRoutingState.Idle -> {
                            Text(
                                text = uiState.partialTranscript.ifBlank { uiState.lastSpokenResponse },
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextPrimary
                            )
                        }
                    }

                    if (!uiState.hasAudioPermission) {
                        OutlinedButton(
                            onClick = onRequestAudioPermission,
                            border = BorderStroke(1.dp, MarsEmber),
                            modifier = Modifier.testTag("grant_mic_button")
                        ) {
                            Text(
                                text = "Grant Microphone Permission",
                                color = MarsEmber
                            )
                        }
                    }

                    // Primary Voice Controls: Push-to-Talk, Continuous Wake Word, Mute
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                if (isListening) onStopPushToTalk() else onPushToTalk()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isListening) DangerCrimson else ArcCyan,
                                contentColor = ObsidianVoid
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("push_to_talk_button")
                        ) {
                            Icon(
                                imageVector = if (isListening) Icons.Filled.Stop else Icons.Filled.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(if (isListening) "Stop" else "Push to Talk")
                        }

                        OutlinedButton(
                            onClick = onToggleContinuous,
                            border = BorderStroke(
                                1.dp,
                                if (settings.continuousListening) SignalEmerald else HudBorderMuted
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (settings.continuousListening) {
                                    SignalEmerald.copy(alpha = 0.14f)
                                } else {
                                    ArcCyanContainer.copy(alpha = 0.15f)
                                }
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("continuous_listening_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Hearing,
                                contentDescription = null,
                                tint = if (settings.continuousListening) SignalEmerald else TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = if (settings.continuousListening) "Passive On" else "Manual",
                                color = if (settings.continuousListening) SignalEmerald else TextSecondary
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onToggleMute,
                        border = BorderStroke(
                            1.dp,
                            if (settings.voiceMuted) DangerCrimson else HudBorderMuted
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("voice_mute_button")
                    ) {
                        Icon(
                            imageVector = if (settings.voiceMuted) {
                                Icons.AutoMirrored.Filled.VolumeOff
                            } else {
                                Icons.AutoMirrored.Filled.VolumeUp
                            },
                            contentDescription = null,
                            tint = if (settings.voiceMuted) DangerCrimson else ArcCyan
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = if (settings.voiceMuted) "Voice Output Muted (Tap to Unmute)" else "Spoken Responses Enabled (Tap to Mute)",
                            color = if (settings.voiceMuted) DangerCrimson else TextPrimary
                        )
                    }
                }
            }
        }

        // Typed Command Console
        item {
            CommandInputBar(
                value = commandText,
                onValueChange = { commandText = it },
                onSend = {
                    if (commandText.isNotBlank()) {
                        onExecuteCommand(commandText)
                        commandText = ""
                    }
                },
                onPushToTalk = onPushToTalk,
                isListening = isListening
            )
        }

        // Command History Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "COMMAND HISTORY (${uiState.memory.conversations.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MarsEmber
                )
                if (uiState.memory.conversations.isNotEmpty()) {
                    IconButton(
                        onClick = onClearHistory,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("clear_history_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ClearAll,
                            contentDescription = "Clear command history",
                            tint = TextSecondary
                        )
                    }
                }
            }
        }

        if (uiState.memory.conversations.isEmpty()) {
            item {
                HudGlassCard(borderColor = HudBorderMuted) {
                    Text(
                        text = "No voice or text commands executed yet. Try \"jarvis add note blockchain idea\" or \"jarvis show notes\".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        } else {
            items(uiState.memory.conversations, key = { it.id }) { entry ->
                HudGlassCard(borderColor = HudBorderMuted) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${entry.source} // ${entry.intent}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ArcCyan
                        )
                        Text(
                            text = timeFormatter.format(Date(entry.timestamp)),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "CMD: ${entry.command}",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "JARVIS: ${entry.response}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SignalEmerald
                    )
                    if (entry.response.isNotBlank()) {
                        val codeBlock = ClipboardCommandHelper.extractCodeBlock(entry.response)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = { onCopyText(entry.response) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("voice_copy_button_${entry.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentCopy,
                                    contentDescription = "Copy Mars reply",
                                    tint = ArcCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.size(4.dp))
                                Text("Copy", color = ArcCyan, style = MaterialTheme.typography.labelMedium)
                            }
                            if (!codeBlock.isNullOrBlank()) {
                                TextButton(
                                    onClick = { onCopyText(codeBlock) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("voice_copy_code_button_${entry.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Code,
                                        contentDescription = "Copy code block",
                                        tint = SignalEmerald,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.size(4.dp))
                                    Text("Copy Code", color = SignalEmerald, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
