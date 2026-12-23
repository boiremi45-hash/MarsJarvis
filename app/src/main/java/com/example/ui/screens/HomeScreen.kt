package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.automirrored.filled.StopScreenShare
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddTask
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ai.ClipboardCommandHelper
import com.example.ai.ScreenSuggestionOption
import com.example.ai.SuggestedReplyOption
import com.example.ai.ImageGenUiState
import com.example.ui.components.AutoChatStatusBanner
import com.example.ui.components.MarsImageGenStatusCard
import com.example.ui.components.CommandInputBar
import com.example.ui.components.HudGlassCard
import com.example.ui.components.IncomingMessageAlertCard
import com.example.ui.components.LiveScreenSharePill
import com.example.ui.components.OrbitalCoreVisualizer
import com.example.ui.components.PriorityBadge
import com.example.ui.components.SmartSuggestionsCard
import com.example.ui.components.StorageScanResultCard
import com.example.ui.components.TypewriterOrbCaption
import com.example.ui.components.VoiceStatusPill
import com.example.ui.theme.DeepSpaceSurface
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldContainer
import com.example.ui.theme.GoldGlow
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.HudBorderCyan
import com.example.ui.theme.HudBorderMuted
import com.example.ui.theme.HudGlassPanel
import com.example.ui.theme.HudGlassPanelElevated
import com.example.ui.theme.LocalMarsUiStyle
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.OrbEmerald
import com.example.ui.theme.SignalEmeraldContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.AiRoutingState
import com.example.ui.viewmodel.JarvisUiState
import com.example.voice.AppSection
import com.example.voice.VoiceActivationState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    uiState: JarvisUiState,
    onExecuteCommand: (String) -> Unit,
    onPushToTalk: () -> Unit,
    onToggleMute: () -> Unit,
    onNavigate: (AppSection) -> Unit,
    onToggleFloatingOrb: () -> Unit,
    onOpenNeuralLensCamera: () -> Unit,
    onScanLiveScreenWithNeuralLens: () -> Unit,
    onClearNeuralLens: () -> Unit,
    onScanPhoneStorage: () -> Unit,
    onClearScannedStorageCache: () -> Unit,
    onLeaveStorageAsIs: () -> Unit,
    onToggleLiveScreenSharing: () -> Unit,
    onStopLiveScreenSharing: () -> Unit,
    onSelectScreenSuggestion: (ScreenSuggestionOption) -> Unit,
    onDismissSuggestions: () -> Unit,
    onSuggestMessageReply: () -> Unit,
    onPickSuggestedReply: (SuggestedReplyOption) -> Unit,
    onUserWillTypeReply: () -> Unit,
    onDismissMessageAlert: () -> Unit,
    onOpenLearnedSkills: () -> Unit = {},
    onStopAutoChat: () -> Unit = {},
    onClearAutoChatDebugLog: () -> Unit = {},
    onDismissImageGen: () -> Unit = {},
    onCopyText: (String) -> Unit = {},
    onOpenDrawer: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var commandInput by rememberSaveable { mutableStateOf("") }
    var showNeuralLensSheet by rememberSaveable { mutableStateOf(false) }

    val memory = uiState.memory
    val pendingTasks = memory.tasks.filterNot { it.completed }
    val isListening = uiState.voiceActivationState == VoiceActivationState.LISTENING_COMMAND ||
        uiState.isConversationModeActive
    val effectiveOrbState = if (uiState.isConversationModeActive && uiState.voiceActivationState == VoiceActivationState.IDLE) {
        VoiceActivationState.LISTENING_COMMAND
    } else if (uiState.isPassiveListeningActive && uiState.voiceActivationState == VoiceActivationState.IDLE) {
        VoiceActivationState.STANDBY_WAKE_WORD
    } else {
        uiState.voiceActivationState
    }
    val isWorking = isListening ||
        uiState.isPlanRunning ||
        uiState.isStorageScanning ||
        uiState.isLiveScreenSharing ||
        uiState.aiRoutingState == AiRoutingState.Processing ||
        uiState.voiceActivationState == VoiceActivationState.SPEAKING

    val activeUiStyle = LocalMarsUiStyle.current
    if (activeUiStyle.isCustomActive) {
        RebuiltHomeScreen(
            style = activeUiStyle,
            uiState = uiState,
            onExecuteCommand = onExecuteCommand,
            onPushToTalk = onPushToTalk,
            onToggleMute = onToggleMute,
            onNavigate = onNavigate,
            onToggleFloatingOrb = onToggleFloatingOrb,
            onOpenNeuralLensSheet = { showNeuralLensSheet = true },
            onScanPhoneStorage = onScanPhoneStorage,
            onClearScannedStorageCache = onClearScannedStorageCache,
            onLeaveStorageAsIs = onLeaveStorageAsIs,
            onToggleLiveScreenSharing = onToggleLiveScreenSharing,
            onStopLiveScreenSharing = onStopLiveScreenSharing,
            onSelectScreenSuggestion = onSelectScreenSuggestion,
            onDismissSuggestions = onDismissSuggestions,
            onSuggestMessageReply = onSuggestMessageReply,
            onPickSuggestedReply = onPickSuggestedReply,
            onUserWillTypeReply = onUserWillTypeReply,
            onDismissMessageAlert = onDismissMessageAlert,
            onOpenLearnedSkills = onOpenLearnedSkills,
            onStopAutoChat = onStopAutoChat,
            onClearAutoChatDebugLog = onClearAutoChatDebugLog,
            onDismissImageGen = onDismissImageGen,
            onOpenDrawer = onOpenDrawer,
            modifier = modifier
        )
        if (showNeuralLensSheet) {
            NeuralLensDialog(
                uiState = uiState,
                onCapturePhoto = onOpenNeuralLensCamera,
                onScanScreen = onScanLiveScreenWithNeuralLens,
                onDismiss = {
                    showNeuralLensSheet = false
                    onClearNeuralLens()
                }
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianVoid)
            .testTag("home_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Top Gold Logo Bar
        item {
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
                    if (onOpenDrawer != null) {
                        IconButton(
                            onClick = onOpenDrawer,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(40.dp)
                                .testTag("open_drawer_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Menu,
                                contentDescription = stringResource(id = R.string.cd_open_drawer),
                                tint = GoldPrimary
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "MARS JARVIS",
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 2.5.sp
                            ),
                            color = GoldPrimary
                        )
                        Text(
                            text = "AI ASSISTANT // LOCAL CORE",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconButton(
                            onClick = onToggleMute,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(HudGlassPanel)
                                .border(1.dp, HudBorderMuted, CircleShape)
                                .testTag("home_mute_button")
                        ) {
                            Icon(
                                imageVector = if (memory.settings.voiceMuted) {
                                    Icons.AutoMirrored.Filled.VolumeOff
                                } else {
                                    Icons.AutoMirrored.Filled.VolumeUp
                                },
                                contentDescription = stringResource(id = R.string.cd_toggle_mute),
                                tint = if (memory.settings.voiceMuted) TextMuted else GoldPrimary
                            )
                        }

                        IconButton(
                            onClick = { onNavigate(AppSection.DEVICE) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(HudGlassPanel)
                                .border(1.dp, HudBorderMuted, CircleShape)
                                .testTag("home_device_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Devices,
                                contentDescription = "Open Device Hub",
                                tint = GoldPrimary
                            )
                        }

                        IconButton(
                            onClick = { onNavigate(AppSection.SETTINGS) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(HudGlassPanel)
                                .border(1.dp, GoldPrimary.copy(alpha = 0.7f), CircleShape)
                                .testTag("home_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Settings,
                                contentDescription = "Open Settings",
                                tint = GoldPrimary
                            )
                        }
                    }

                    val isSilentListening = uiState.isPassiveListeningActive || uiState.isConversationModeActive
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (isSilentListening) SignalEmeraldContainer else HudGlassPanel,
                        border = BorderStroke(
                            1.dp,
                            if (isSilentListening) OrbEmerald.copy(alpha = 0.7f) else HudBorderMuted
                        ),
                        modifier = Modifier.testTag("home_listening_indicator")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (isSilentListening) OrbEmerald else GoldAmber)
                            )
                            Text(
                                text = when {
                                    uiState.isConversationModeActive -> "Follow-up 5s"
                                    uiState.isPassiveListeningActive -> "Listening"
                                    else -> "Manual"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSilentListening) OrbEmerald else TextSecondary
                            )
                        }
                    }
                }
            }
        }

        // Live Screen Share Indicator Pill
        if (uiState.isLiveScreenSharing) {
            item {
                LiveScreenSharePill(
                    observation = uiState.liveScreenObservation,
                    onStopSharing = onStopLiveScreenSharing
                )
            }
        }

        // Persistent Auto Chat Mode Banner + Last-3 Debug Log
        if (uiState.autoChatState.isActive || uiState.autoChatState.debugLog.isNotEmpty()) {
            item {
                AutoChatStatusBanner(
                    autoChatState = uiState.autoChatState,
                    onStopAutoChat = onStopAutoChat,
                    onClearDebugLog = onClearAutoChatDebugLog,
                    accentColor = GoldPrimary,
                    stopContainerColor = GoldPrimary,
                    bannerTestTag = "home_autochat_banner",
                    stopTestTag = "home_stop_autochat_button"
                )
            }
        }

        // Real Direct HTTP Image Generation Progress / Thumbnail Card
        if (uiState.imageGenState !is ImageGenUiState.Idle) {
            item {
                MarsImageGenStatusCard(
                    imageGenState = uiState.imageGenState,
                    onDismiss = onDismissImageGen
                )
            }
        }

        // 2. Center BIG GLOWING GOLD ORB + Typewriter Caption directly BELOW Orb + Greeting Text
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val isThinking = uiState.aiRoutingState == AiRoutingState.Processing
                OrbitalCoreVisualizer(
                    activationState = effectiveOrbState,
                    rmsLevel = uiState.rmsLevel,
                    size = null,
                    orbConfig = uiState.orbConfig,
                    isWorking = isWorking,
                    isThinkingYellow = isThinking,
                    isStaticPaused = uiState.autoChatState.isActive,
                    onClick = onPushToTalk
                )

                // Transparent Pure-White Small Typewriter Caption Directly Below Orb
                TypewriterOrbCaption(caption = uiState.liveActionCaption)

                VoiceStatusPill(
                    state = effectiveOrbState,
                    wakeWord = memory.settings.wakeWord,
                    isThinking = isThinking,
                    isHoldToTalk = uiState.isHoldToTalkActive
                )

                val remembered = uiState.rememberedEntityLabel
                if (!remembered.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = HudGlassPanelElevated,
                        border = BorderStroke(1.dp, GoldPrimary.copy(alpha = 0.55f)),
                        modifier = Modifier.testTag("home_memory_indicator_chip")
                    ) {
                        Text(
                            text = "Remembering: $remembered",
                            style = MaterialTheme.typography.labelSmall,
                            color = GoldPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Hello!",
                        style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "I am Mars. How may I assist you today?",
                        style = MaterialTheme.typography.titleMedium,
                        color = GoldPrimary,
                        textAlign = TextAlign.Center
                    )
                }

                when (val aiState = uiState.aiRoutingState) {
                    AiRoutingState.Processing -> {
                        LinearProgressIndicator(
                            color = GoldPrimary,
                            trackColor = HudGlassPanel,
                            modifier = Modifier
                                .fillMaxWidth(0.85f)
                                .clip(RoundedCornerShape(4.dp))
                        )
                    }

                    is AiRoutingState.Error -> {
                        Text(
                            text = aiState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = GoldAmber,
                            textAlign = TextAlign.Center
                        )
                    }

                    AiRoutingState.Idle -> {
                        val liveStatus = uiState.partialTranscript.ifBlank { uiState.lastSpokenResponse }
                        if (liveStatus.isNotBlank() && liveStatus != "Hello! I am Mars. How may I assist you today?") {
                            val lastMarsFull = uiState.lastSpokenResponse.trim()
                            val codeBlock = ClipboardCommandHelper.extractCodeBlock(lastMarsFull)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = HudGlassPanel,
                                border = BorderStroke(1.dp, HudBorderMuted),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Text(
                                        text = liveStatus,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (uiState.partialTranscript.isBlank() && lastMarsFull.isNotBlank()) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            TextButton(
                                                onClick = { onCopyText(lastMarsFull) },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("home_copy_reply_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.ContentCopy,
                                                    contentDescription = "Copy Mars reply",
                                                    tint = GoldPrimary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.size(4.dp))
                                                Text("Copy", color = GoldPrimary, style = MaterialTheme.typography.labelMedium)
                                            }
                                            if (!codeBlock.isNullOrBlank()) {
                                                TextButton(
                                                    onClick = { onCopyText(codeBlock) },
                                                    modifier = Modifier
                                                        .minimumInteractiveComponentSize()
                                                        .testTag("home_copy_code_button")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Code,
                                                        contentDescription = "Copy code block",
                                                        tint = OrbEmerald,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(modifier = Modifier.size(4.dp))
                                                    Text("Copy Code", color = OrbEmerald, style = MaterialTheme.typography.labelMedium)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Active Interactive Alert / Suggestion / Storage Scan Cards
        if (uiState.incomingMessageAlert != null) {
            item {
                IncomingMessageAlertCard(
                    alert = uiState.incomingMessageAlert,
                    suggestedReplies = uiState.suggestedReplies,
                    isGeneratingReplies = uiState.isGeneratingReplies,
                    onSuggestReply = onSuggestMessageReply,
                    onPickReply = onPickSuggestedReply,
                    onUserWillType = onUserWillTypeReply,
                    onDismiss = onDismissMessageAlert
                )
            }
        }

        if (uiState.screenSuggestions.isNotEmpty()) {
            item {
                SmartSuggestionsCard(
                    options = uiState.screenSuggestions,
                    prompt = uiState.suggestionPrompt,
                    onSelect = onSelectScreenSuggestion,
                    onDismiss = onDismissSuggestions
                )
            }
        }

        if (uiState.storageScanResult != null) {
            item {
                StorageScanResultCard(
                    result = uiState.storageScanResult,
                    onClearSpace = onClearScannedStorageCache,
                    onLeaveIt = onLeaveStorageAsIs
                )
            }
        }

        // 3. "Type a message..." Input Bar with Mic + Send in Gold
        item {
            CommandInputBar(
                value = commandInput,
                onValueChange = { commandInput = it },
                onSend = {
                    if (commandInput.isNotBlank()) {
                        onExecuteCommand(commandInput)
                        commandInput = ""
                    }
                },
                onPushToTalk = onPushToTalk,
                isListening = isListening,
                placeholderText = "Type a message..."
            )
        }

        // 4. "More" Section — Voice Mode, Neural Lens, Scan Phone Storage & Share Screen
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "More",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HomeFeatureCard(
                        title = "Voice Mode",
                        subtitle = "Holographic Orb",
                        badgeText = when {
                            uiState.floatingOrbActive && uiState.floatingOrbMinimized -> "DOT PAUSED"
                            uiState.floatingOrbActive -> "GREEN ORB ON"
                            uiState.overlayPermissionGranted -> "TAP TO FLOAT"
                            else -> "ENABLE OVERLAY"
                        },
                        badgeAccent = if (uiState.floatingOrbActive && !uiState.floatingOrbMinimized) {
                            OrbEmerald
                        } else {
                            GoldPrimary
                        },
                        icon = Icons.Filled.GraphicEq,
                        onClick = onToggleFloatingOrb,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("card_voice_mode_orb")
                    )

                    HomeFeatureCard(
                        title = "Neural Lens",
                        subtitle = "Object Scan",
                        badgeText = if (uiState.isNeuralLensScanning) "SCANNING" else "AI VISION",
                        badgeAccent = GoldAmber,
                        icon = Icons.Filled.CenterFocusStrong,
                        onClick = { showNeuralLensSheet = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("card_neural_lens")
                    )
                }

                // Scan Phone Storage + Share Screen Live Assist
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onScanPhoneStorage,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = HudGlassPanelElevated,
                            contentColor = OrbEmerald
                        ),
                        border = BorderStroke(1.dp, OrbEmerald.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_scan_storage_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CleaningServices,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Scan Phone Storage", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    Button(
                        onClick = onToggleLiveScreenSharing,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (uiState.isLiveScreenSharing) OrbEmerald else HudGlassPanelElevated,
                            contentColor = if (uiState.isLiveScreenSharing) ObsidianVoid else GoldPrimary
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (uiState.isLiveScreenSharing) OrbEmerald else GoldPrimary.copy(alpha = 0.7f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_share_screen_button")
                    ) {
                        Icon(
                            imageVector = if (uiState.isLiveScreenSharing) Icons.AutoMirrored.Filled.StopScreenShare else Icons.AutoMirrored.Filled.ScreenShare,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (uiState.isLiveScreenSharing) "Stop Sharing" else "Share Screen",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 5. Local Telemetry Strip (Notes, Pending Triggers, Apps)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TelemetryMetricCard(
                    label = "NOTES",
                    value = "${memory.notes.size}",
                    accent = GoldPrimary,
                    icon = Icons.Filled.Description,
                    onClick = { onNavigate(AppSection.MEMORY) },
                    modifier = Modifier.weight(1f)
                )
                TelemetryMetricCard(
                    label = "TRIGGERS",
                    value = "${pendingTasks.size}",
                    accent = GoldAmber,
                    icon = Icons.Filled.AddTask,
                    onClick = { onNavigate(AppSection.TASKS) },
                    modifier = Modifier.weight(1f)
                )
                TelemetryMetricCard(
                    label = "APPS",
                    value = "${uiState.installedApps.size}",
                    accent = OrbEmerald,
                    icon = Icons.Filled.Storage,
                    onClick = { onNavigate(AppSection.DEVICE) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 6. Quick Multi-Step & Device Command Presets
        item {
            HudGlassCard(borderColor = HudBorderMuted) {
                Text(
                    text = "QUICK COMMAND PROTOCOLS",
                    style = MaterialTheme.typography.titleSmall,
                    color = GoldPrimary
                )
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val sampleCommands = listOf(
                        "scan phone storage",
                        "open whatsapp, search John, send 'hello', go home",
                        "open youtube, search Davido, play first video, increase volume",
                        "I cannot find it",
                        "read notifications"
                    )
                    sampleCommands.forEach { cmd ->
                        AssistChip(
                            onClick = { onExecuteCommand(cmd) },
                            label = {
                                Text(
                                    text = cmd,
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
                                containerColor = HudGlassPanelElevated,
                                labelColor = TextPrimary,
                                leadingIconContentColor = GoldPrimary
                            ),
                            border = BorderStroke(1.dp, HudBorderMuted)
                        )
                    }
                    AssistChip(
                        onClick = onOpenLearnedSkills,
                        label = {
                            Text(
                                text = "Teach command by screen recording (${memory.learnedCommands.size})",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.AddTask,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = GoldContainer,
                            labelColor = GoldPrimary,
                            leadingIconContentColor = GoldPrimary
                        ),
                        border = BorderStroke(1.dp, GoldPrimary.copy(alpha = 0.65f)),
                        modifier = Modifier.testTag("home_teach_video_skill_chip")
                    )
                }
            }
        }

        // 7. Priority Queue Preview
        if (pendingTasks.isNotEmpty()) {
            item {
                HudGlassCard(onClick = { onNavigate(AppSection.TASKS) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "ACTIVE TRIGGERS & QUEUE",
                            style = MaterialTheme.typography.titleSmall,
                            color = GoldPrimary
                        )
                        Text(
                            text = "OPEN →",
                            style = MaterialTheme.typography.labelSmall,
                            color = GoldAmber
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    pendingTasks.sortedBy { it.priority.sortRank }.take(3).forEachIndexed { idx, task ->
                        if (idx > 0) Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = task.title,
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextPrimary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            PriorityBadge(priority = task.priority)
                        }
                    }
                }
            }
        }
    }

    if (showNeuralLensSheet) {
        NeuralLensDialog(
            uiState = uiState,
            onCapturePhoto = onOpenNeuralLensCamera,
            onScanScreen = onScanLiveScreenWithNeuralLens,
            onDismiss = {
                showNeuralLensSheet = false
                onClearNeuralLens()
            }
        )
    }
}

@Composable
private fun HomeFeatureCard(
    title: String,
    subtitle: String,
    badgeText: String,
    badgeAccent: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    HudGlassCard(
        modifier = modifier.height(142.dp),
        borderColor = GoldPrimary.copy(alpha = 0.55f),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .shadow(6.dp, CircleShape, ambientColor = GoldGlow, spotColor = GoldGlow)
                    .clip(CircleShape)
                    .background(GoldContainer)
                    .border(1.dp, GoldPrimary.copy(alpha = 0.65f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = GoldPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = if (badgeAccent == OrbEmerald) SignalEmeraldContainer else GoldContainer,
                border = BorderStroke(1.dp, badgeAccent.copy(alpha = 0.65f))
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeAccent,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = GoldAmber,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TelemetryMetricCard(
    label: String,
    value: String,
    accent: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    HudGlassCard(
        modifier = modifier,
        borderColor = accent.copy(alpha = 0.45f),
        onClick = onClick
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = accent,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun NeuralLensDialog(
    uiState: JarvisUiState,
    onCapturePhoto: () -> Unit,
    onScanScreen: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DeepSpaceSurface,
        titleContentColor = GoldPrimary,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.CenterFocusStrong, contentDescription = null, tint = GoldPrimary)
                Text("Neural Lens — Object Scan", style = MaterialTheme.typography.titleLarge)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Scan any physical object with your camera or analyze what is currently visible on your phone screen.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )

                val preview = uiState.neuralLensPreview
                if (preview != null) {
                    Image(
                        bitmap = preview.asImageBitmap(),
                        contentDescription = "Neural Lens preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, HudBorderCyan, RoundedCornerShape(12.dp))
                    )
                }

                if (uiState.isNeuralLensScanning) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = GoldPrimary,
                            strokeWidth = 2.dp
                        )
                        Text("Scanning with Gemini Vision...", color = GoldPrimary)
                    }
                }

                val result = uiState.neuralLensResult
                if (!result.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = HudGlassPanel,
                        border = BorderStroke(1.dp, HudBorderCyan)
                    ) {
                        Text(
                            text = result,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onCapturePhoto,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GoldPrimary,
                            contentColor = ObsidianVoid
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Camera")
                    }
                    OutlinedButton(
                        onClick = onScanScreen,
                        border = BorderStroke(1.dp, GoldPrimary),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.Visibility, contentDescription = null, tint = GoldPrimary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Screen", color = GoldPrimary)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = GoldPrimary)
            }
        }
    )
}
