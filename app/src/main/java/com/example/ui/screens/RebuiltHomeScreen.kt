package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ai.ImageGenUiState
import com.example.ai.ScreenSuggestionOption
import com.example.ai.SuggestedReplyOption
import com.example.ui.components.AutoChatStatusBanner
import com.example.ui.components.IncomingMessageAlertCard
import com.example.ui.components.LiveScreenSharePill
import com.example.ui.components.MarsImageGenStatusCard
import com.example.ui.components.RebuiltBlockContent
import com.example.ui.components.RebuiltComposerBar
import com.example.ui.components.RebuiltHeroSection
import com.example.ui.components.RebuiltTopBar
import com.example.ui.components.SmartSuggestionsCard
import com.example.ui.components.StorageScanResultCard
import com.example.ui.theme.CustomUiStyle
import com.example.ui.viewmodel.AiRoutingState
import com.example.ui.viewmodel.JarvisUiState
import com.example.voice.AppSection
import com.example.voice.VoiceActivationState

@Composable
fun RebuiltHomeScreen(
    style: CustomUiStyle,
    uiState: JarvisUiState,
    onExecuteCommand: (String) -> Unit,
    onPushToTalk: () -> Unit,
    onToggleMute: () -> Unit,
    onNavigate: (AppSection) -> Unit,
    onToggleFloatingOrb: () -> Unit,
    onOpenNeuralLensSheet: () -> Unit,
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
    onOpenLearnedSkills: () -> Unit,
    onStopAutoChat: () -> Unit,
    onClearAutoChatDebugLog: () -> Unit,
    onDismissImageGen: () -> Unit = {},
    onOpenDrawer: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    var commandInput by rememberSaveable { mutableStateOf("") }
    var activeTopTab by rememberSaveable { mutableIntStateOf(0) }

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

    val submitCommand: () -> Unit = {
        if (commandInput.isNotBlank()) {
            onExecuteCommand(commandInput)
            commandInput = ""
        }
    }

    val hPad = style.contentPaddingDp.dp
    val vSpacing = style.spacingDp.dp
    val composerPos = style.composer.position
    val hasHeroInBlocks = style.blocks.any { it.type == "hero" }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("rebuilt_home_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            RebuiltTopBar(
                style = style,
                voiceMuted = uiState.memory.settings.voiceMuted,
                isSilentListening = uiState.isPassiveListeningActive || uiState.isConversationModeActive,
                activeTopTabIndex = activeTopTab,
                onSelectTopTab = { activeTopTab = it },
                onOpenDrawer = onOpenDrawer,
                onToggleMute = onToggleMute,
                onOpenDevice = { onNavigate(AppSection.DEVICE) },
                onOpenSettings = { onNavigate(AppSection.SETTINGS) },
                onStartChat = { onNavigate(AppSection.VOICE) },
                onOpenNotifications = { onExecuteCommand("read notifications") }
            )

            if (composerPos == "top_search") {
                Box(modifier = Modifier.padding(horizontal = hPad, vertical = 6.dp)) {
                    RebuiltComposerBar(
                        style = style,
                        value = commandInput,
                        isListening = isListening,
                        onValueChange = { commandInput = it },
                        onSend = submitCommand,
                        onPushToTalk = onPushToTalk,
                        onOpenLens = onOpenNeuralLensSheet
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    horizontal = hPad,
                    vertical = 10.dp
                ),
                verticalArrangement = Arrangement.spacedBy(vSpacing)
            ) {
                // Always keep live functional banners visible regardless of rebuilt layout
                if (uiState.isLiveScreenSharing) {
                    item(key = "live_share_pill") {
                        LiveScreenSharePill(
                            observation = uiState.liveScreenObservation,
                            onStopSharing = onStopLiveScreenSharing
                        )
                    }
                }
                if (uiState.autoChatState.isActive || uiState.autoChatState.debugLog.isNotEmpty()) {
                    item(key = "autochat_banner") {
                        AutoChatStatusBanner(
                            autoChatState = uiState.autoChatState,
                            onStopAutoChat = onStopAutoChat,
                            onClearDebugLog = onClearAutoChatDebugLog,
                            accentColor = style.primaryColor,
                            stopContainerColor = style.primaryColor,
                            bannerTestTag = "home_autochat_banner",
                            stopTestTag = "home_stop_autochat_button"
                        )
                    }
                }
                if (uiState.imageGenState !is ImageGenUiState.Idle) {
                    item(key = "image_gen_status") {
                        MarsImageGenStatusCard(
                            imageGenState = uiState.imageGenState,
                            onDismiss = onDismissImageGen
                        )
                    }
                }
                if (uiState.incomingMessageAlert != null) {
                    item(key = "incoming_msg_alert") {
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
                    item(key = "screen_suggestions") {
                        SmartSuggestionsCard(
                            options = uiState.screenSuggestions,
                            prompt = uiState.suggestionPrompt,
                            onSelect = onSelectScreenSuggestion,
                            onDismiss = onDismissSuggestions
                        )
                    }
                }
                if (uiState.storageScanResult != null) {
                    item(key = "storage_scan_result") {
                        StorageScanResultCard(
                            result = uiState.storageScanResult,
                            onClearSpace = onClearScannedStorageCache,
                            onLeaveIt = onLeaveStorageAsIs
                        )
                    }
                }

                // Processing indicator / AI error status
                when (val aiState = uiState.aiRoutingState) {
                    AiRoutingState.Processing -> {
                        item(key = "ai_loading") {
                            LinearProgressIndicator(
                                color = style.primaryColor,
                                trackColor = style.cardSurfaceColor,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    is AiRoutingState.Error -> {
                        item(key = "ai_error") {
                            Text(
                                text = aiState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    AiRoutingState.Idle -> Unit
                }

                if (!hasHeroInBlocks && style.hero.style != "hidden") {
                    item(key = "fallback_hero") {
                        RebuiltHeroSection(
                            style = style,
                            uiState = uiState,
                            effectiveOrbState = effectiveOrbState,
                            isWorking = isWorking,
                            onPushToTalk = onPushToTalk,
                            onToggleFloatingOrb = onToggleFloatingOrb,
                            onOpenNeuralLens = onOpenNeuralLensSheet,
                            onScanStorage = onScanPhoneStorage,
                            onToggleShareScreen = onToggleLiveScreenSharing
                        )
                    }
                }

                itemsIndexed(
                    items = style.blocks,
                    key = { idx, blk -> "blk_${idx}_${blk.type}" }
                ) { _, block ->
                    when (block.type) {
                        "hero" -> {
                            RebuiltHeroSection(
                                style = style,
                                uiState = uiState,
                                effectiveOrbState = effectiveOrbState,
                                isWorking = isWorking,
                                onPushToTalk = onPushToTalk,
                                onToggleFloatingOrb = onToggleFloatingOrb,
                                onOpenNeuralLens = onOpenNeuralLensSheet,
                                onScanStorage = onScanPhoneStorage,
                                onToggleShareScreen = onToggleLiveScreenSharing
                            )
                        }
                        "composer" -> {
                            if (composerPos == "inline_middle") {
                                RebuiltComposerBar(
                                    style = style,
                                    value = commandInput,
                                    isListening = isListening,
                                    onValueChange = { commandInput = it },
                                    onSend = submitCommand,
                                    onPushToTalk = onPushToTalk,
                                    onOpenLens = onOpenNeuralLensSheet
                                )
                            }
                        }
                        else -> {
                            RebuiltBlockContent(
                                block = block,
                                style = style,
                                uiState = uiState,
                                onExecuteCommand = onExecuteCommand,
                                onToggleFloatingOrb = onToggleFloatingOrb,
                                onOpenNeuralLens = onOpenNeuralLensSheet,
                                onScanStorage = onScanPhoneStorage,
                                onToggleShareScreen = onToggleLiveScreenSharing,
                                onNavigate = onNavigate,
                                onOpenLearnedSkills = onOpenLearnedSkills
                            )
                        }
                    }
                }

                // If composer is inline_middle and not listed inside blocks, keep it reachable here
                if (composerPos == "inline_middle" && style.blocks.none { it.type == "composer" }) {
                    item(key = "inline_composer_fallback") {
                        RebuiltComposerBar(
                            style = style,
                            value = commandInput,
                            isListening = isListening,
                            onValueChange = { commandInput = it },
                            onSend = submitCommand,
                            onPushToTalk = onPushToTalk,
                            onOpenLens = onOpenNeuralLensSheet
                        )
                    }
                }
            }

            if (composerPos == "bottom_pinned") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    RebuiltComposerBar(
                        style = style,
                        value = commandInput,
                        isListening = isListening,
                        onValueChange = { commandInput = it },
                        onSend = submitCommand,
                        onPushToTalk = onPushToTalk,
                        onOpenLens = onOpenNeuralLensSheet
                    )
                }
            }
        }

        // Floating "Mars" badge so user always knows Mars Jarvis is running under the copied UI
        if (style.isCustomActive) {
            androidx.compose.material3.Surface(
                onClick = { onNavigate(AppSection.SETTINGS) },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                color = style.primaryColor,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = if (composerPos == "bottom_pinned") 74.dp else 14.dp)
                    .testTag("floating_mars_skin_badge")
            ) {
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Mars",
                        style = MaterialTheme.typography.labelSmall,
                        color = style.onPrimaryColor,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                    )
                }
            }
        }

        if (style.topBar.style == "hidden" && style.bottomNav.style == "hidden") {
            IconButton(
                onClick = { onNavigate(AppSection.SETTINGS) },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = "Settings",
                    tint = style.primaryColor
                )
            }
        }
    }
}
