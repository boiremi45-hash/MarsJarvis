package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.filled.AddTask
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CustomUiStyle
import com.example.ui.theme.UiBlockItem
import com.example.ui.theme.UiSectionBlock
import com.example.ui.viewmodel.AiRoutingState
import com.example.ui.viewmodel.JarvisUiState
import com.example.voice.AppSection
import com.example.voice.VoiceActivationState

@Composable
fun RebuiltOrbVisual(
    style: CustomUiStyle,
    uiState: JarvisUiState,
    effectiveOrbState: VoiceActivationState,
    isWorking: Boolean,
    onPushToTalk: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hero = style.hero
    if (!hero.showOrb || hero.orbPosition == "hidden" || hero.orbStyleOverride == "hidden") return
    val baseDp = (150f * hero.orbScale.coerceIn(0.25f, 1.3f)).dp

    when (hero.orbStyleOverride) {
        "sparkle_emblem" -> {
            Box(
                modifier = modifier
                    .minimumInteractiveComponentSize()
                    .size(baseDp.coerceIn(48.dp, 96.dp))
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(style.primaryColor, style.accentColor)))
                    .clickable(onClick = onPushToTalk),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoAwesome,
                    contentDescription = "Mars Voice",
                    tint = style.onPrimaryColor,
                    modifier = Modifier.size((baseDp.value * 0.52f).coerceIn(22f, 44f).dp)
                )
            }
        }
        "minimal_dot" -> {
            Box(
                modifier = modifier
                    .minimumInteractiveComponentSize()
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onPushToTalk),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .size((baseDp.value * 0.65f).coerceIn(18f, 42f).dp)
                        .clip(CircleShape)
                        .background(if (effectiveOrbState == VoiceActivationState.LISTENING_COMMAND) style.accentColor else style.primaryColor)
                )
            }
        }
        "waveform_bars" -> {
            Row(
                modifier = modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(50))
                    .background(style.cardSurfaceColor)
                    .clickable(onClick = onPushToTalk)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                val heights = listOf(14, 26, 36, 20, 32, 16)
                heights.forEachIndexed { idx, h ->
                    val boosted = if (isWorking) (h + ((idx % 2) * 6)).coerceAtMost(42) else h
                    Box(
                        Modifier
                            .width(4.dp)
                            .height(boosted.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (idx % 2 == 0) style.primaryColor else style.accentColor)
                    )
                }
            }
        }
        "ring_pulse" -> {
            Box(
                modifier = modifier
                    .minimumInteractiveComponentSize()
                    .size(baseDp.coerceIn(54.dp, 180.dp))
                    .clip(CircleShape)
                    .border(BorderStroke(3.dp, Brush.sweepGradient(listOf(style.primaryColor, style.accentColor, style.primaryColor))), CircleShape)
                    .background(style.primaryColor.copy(alpha = 0.08f))
                    .clickable(onClick = onPushToTalk),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .size((baseDp.value * 0.52f).coerceIn(22f, 92f).dp)
                        .clip(CircleShape)
                        .border(BorderStroke(1.5.dp, style.accentColor.copy(alpha = 0.8f)), CircleShape)
                )
            }
        }
        "square_avatar" -> {
            Box(
                modifier = modifier
                    .minimumInteractiveComponentSize()
                    .size(baseDp.coerceIn(50.dp, 110.dp))
                    .clip(RoundedCornerShape(if (style.sharpCorners) 0.dp else 18.dp))
                    .background(Brush.linearGradient(listOf(style.primaryColor, style.secondaryColor)))
                    .clickable(onClick = onPushToTalk),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.GraphicEq, contentDescription = "Mars Voice", tint = style.onPrimaryColor, modifier = Modifier.size(28.dp))
            }
        }
        "diamond_emblem" -> {
            val outerSize = baseDp.coerceIn(96.dp, 176.dp)
            val midSize = (outerSize.value * 0.72f).dp
            val diamondSize = (outerSize.value * 0.42f).dp
            Column(
                modifier = modifier
                    .minimumInteractiveComponentSize()
                    .clickable(onClick = onPushToTalk),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(outerSize)
                        .clip(CircleShape)
                        .border(BorderStroke(1.5.dp, style.primaryColor.copy(alpha = 0.55f)), CircleShape)
                        .background(style.primaryColor.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(midSize)
                            .clip(CircleShape)
                            .border(BorderStroke(2.dp, style.accentColor.copy(alpha = 0.75f)), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(diamondSize)
                                .rotate(45f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(style.primaryColor, style.accentColor)
                                    )
                                )
                                .border(BorderStroke(2.dp, style.textPrimaryColor.copy(alpha = 0.9f)), RoundedCornerShape(6.dp))
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val heights = listOf(4, 8, 13, 7, 15, 10, 5, 12, 6)
                    heights.forEachIndexed { idx, h ->
                        val boosted = if (isWorking) (h + (idx % 3) * 3).coerceAtMost(20) else h
                        Box(
                            Modifier
                                .width(3.dp)
                                .height(boosted.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (idx % 2 == 0) style.primaryColor else style.textPrimaryColor.copy(alpha = 0.85f))
                        )
                    }
                }
            }
        }
        else -> {
            val isThinking = uiState.aiRoutingState == AiRoutingState.Processing
            OrbitalCoreVisualizer(
                activationState = effectiveOrbState,
                rmsLevel = uiState.rmsLevel,
                size = baseDp.coerceIn(56.dp, 220.dp),
                orbConfig = uiState.orbConfig,
                isWorking = isWorking,
                isThinkingYellow = isThinking,
                isStaticPaused = uiState.autoChatState.isActive,
                onClick = onPushToTalk,
                modifier = modifier
            )
        }
    }
}

@Composable
fun RebuiltHeroSection(
    style: CustomUiStyle,
    uiState: JarvisUiState,
    effectiveOrbState: VoiceActivationState,
    isWorking: Boolean,
    onPushToTalk: () -> Unit,
    onToggleFloatingOrb: () -> Unit,
    onOpenNeuralLens: () -> Unit,
    onScanStorage: () -> Unit,
    onToggleShareScreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hero = style.hero
    if (hero.style == "hidden") return

    val hAlign = when (hero.greetingAlign) {
        "start" -> Alignment.Start
        "end" -> Alignment.End
        else -> Alignment.CenterHorizontally
    }
    val txtAlign = when (hero.greetingAlign) {
        "start" -> TextAlign.Start
        "end" -> TextAlign.End
        else -> TextAlign.Center
    }
    val titleSize = (28f * style.titleScale.coerceIn(0.85f, 1.45f)).sp

    when (hero.style) {
        "tiktok_immersive_stage" -> {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .height(370.dp)
                    .clip(RoundedCornerShape(if (style.sharpCorners) 0.dp else 18.dp))
                    .background(Brush.verticalGradient(listOf(style.backgroundColor, style.primaryColor.copy(alpha = 0.14f), Color.Black)))
                    .padding(14.dp)
            ) {
                Box(Modifier.align(Alignment.Center)) {
                    RebuiltOrbVisual(style, uiState, effectiveOrbState, isWorking, onPushToTalk)
                }
                if (hero.showSideActionRail) {
                    Column(
                        modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        RailActionBubble(Icons.Filled.GraphicEq, "Orb", style.primaryColor, onToggleFloatingOrb)
                        RailActionBubble(Icons.Filled.CenterFocusStrong, "Lens", style.textPrimaryColor, onOpenNeuralLens)
                        RailActionBubble(Icons.Filled.CleaningServices, "Scan", style.accentColor, onScanStorage)
                        RailActionBubble(Icons.AutoMirrored.Filled.ScreenShare, "Share", style.secondaryColor, onToggleShareScreen)
                    }
                }
                Column(
                    modifier = Modifier.align(Alignment.BottomStart).padding(end = 68.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("@mars.jarvis", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
                    Text(hero.greetingTitle, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 2)
                    if (hero.greetingSubtitle.isNotBlank()) {
                        Text(hero.greetingSubtitle, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f), maxLines = 2)
                    }
                }
            }
        }
        "whatsapp_chat_thread" -> {
            Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val bubbles = hero.sampleBubbles.ifEmpty {
                    listOf(
                        com.example.ui.theme.BlueprintChatBubble("assistant", hero.greetingSubtitle.ifBlank { "Hey! I'm Mars. Tap mic or type any command." }, "Now"),
                        com.example.ui.theme.BlueprintChatBubble("user", "What's on my schedule?", "Now")
                    )
                }
                bubbles.forEach { b ->
                    ChatBubbleRow(style, isUser = b.role == "user", text = b.text, time = b.timestamp)
                }
                val live = uiState.partialTranscript.ifBlank { uiState.lastSpokenResponse }
                if (live.isNotBlank()) {
                    ChatBubbleRow(style, isUser = false, text = live, time = "Live")
                }
            }
        }
        "left_gradient_greeting" -> {
            Column(
                modifier = modifier.fillMaxWidth().padding(vertical = 10.dp),
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (hero.showOrb) {
                    RebuiltOrbVisual(style, uiState, effectiveOrbState, isWorking, onPushToTalk)
                }
                Text(
                    text = hero.greetingTitle,
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontSize = titleSize,
                        fontWeight = FontWeight.Bold,
                        brush = Brush.linearGradient(listOf(style.primaryColor, style.accentColor))
                    )
                )
                if (hero.greetingSubtitle.isNotBlank()) {
                    Text(
                        text = hero.greetingSubtitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = style.textSecondaryColor
                    )
                }
                if (hero.showLiveCaption && uiState.liveActionCaption.isNotBlank()) {
                    Text(uiState.liveActionCaption, style = MaterialTheme.typography.bodySmall, color = style.accentColor)
                }
            }
        }
        "ascii_terminal" -> {
            RebuiltCard(style = style, accentOverride = style.primaryColor, modifier = modifier.fillMaxWidth()) {
                Text(
                    text = "┌── ${style.styleName.uppercase()} ──┐",
                    style = MaterialTheme.typography.labelMedium,
                    color = style.primaryColor
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "$ ${hero.greetingTitle}",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = style.textPrimaryColor
                )
                if (hero.greetingSubtitle.isNotBlank()) {
                    Text("> ${hero.greetingSubtitle}", style = MaterialTheme.typography.bodyMedium, color = style.textSecondaryColor)
                }
                val live = uiState.partialTranscript.ifBlank { uiState.lastSpokenResponse }
                if (live.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text("[MARS] $live", style = MaterialTheme.typography.bodySmall, color = style.accentColor, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        "dashboard_banner" -> {
            RebuiltCard(style = style, accentOverride = style.primaryColor, modifier = modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(hero.greetingTitle, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = style.textPrimaryColor)
                        if (hero.greetingSubtitle.isNotBlank()) {
                            Text(hero.greetingSubtitle, style = MaterialTheme.typography.bodyMedium, color = style.textSecondaryColor)
                        }
                    }
                    if (hero.showOrb) {
                        Spacer(Modifier.width(12.dp))
                        RebuiltOrbVisual(style, uiState, effectiveOrbState, isWorking, onPushToTalk)
                    }
                }
            }
        }
        else -> {
            // minimal_logo_greeting, chat_starter_screen, mars_orb_center, compact_strip
            val isCompact = hero.style == "compact_strip"
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(vertical = if (isCompact) 4.dp else 14.dp),
                horizontalAlignment = hAlign,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (hero.showOrb && hero.orbPosition != "hidden") {
                    RebuiltOrbVisual(style, uiState, effectiveOrbState, isWorking, onPushToTalk)
                }
                if (hero.showStatusPill) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = style.primaryColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, style.primaryColor.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = hero.statusPillText.ifBlank { style.styleName },
                            style = MaterialTheme.typography.labelSmall,
                            color = style.primaryColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                Text(
                    text = hero.greetingTitle,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = if (isCompact) 20.sp else titleSize,
                        fontWeight = FontWeight.Bold
                    ),
                    color = style.textPrimaryColor,
                    textAlign = txtAlign
                )
                if (hero.greetingSubtitle.isNotBlank()) {
                    Text(
                        text = hero.greetingSubtitle,
                        style = MaterialTheme.typography.bodyLarge,
                        color = style.textSecondaryColor,
                        textAlign = txtAlign
                    )
                }
                if (hero.showLiveCaption && uiState.liveActionCaption.isNotBlank()) {
                    Text(
                        text = uiState.liveActionCaption,
                        style = MaterialTheme.typography.bodySmall,
                        color = style.accentColor,
                        textAlign = txtAlign
                    )
                }
            }
        }
    }
}

@Composable
private fun RailActionBubble(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.minimumInteractiveComponentSize().clickable(onClick = onClick)
    ) {
        Box(
            Modifier.size(42.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
}

@Composable
private fun ChatBubbleRow(
    style: CustomUiStyle,
    isUser: Boolean,
    text: String,
    time: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isUser) 16.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 16.dp
            ),
            color = if (isUser) style.userBubbleColor else style.assistantBubbleColor,
            modifier = Modifier.padding(horizontal = 4.dp).fillMaxWidth(0.82f)
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(text, style = MaterialTheme.typography.bodyMedium, color = style.textPrimaryColor)
                if (time.isNotBlank()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        Text(time, style = MaterialTheme.typography.labelSmall, color = style.textSecondaryColor)
                        if (isUser) {
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.Filled.DoneAll, contentDescription = null, tint = style.accentColor, modifier = Modifier.size(13.dp))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RebuiltBlockContent(
    block: UiSectionBlock,
    style: CustomUiStyle,
    uiState: JarvisUiState,
    onExecuteCommand: (String) -> Unit,
    onToggleFloatingOrb: () -> Unit,
    onOpenNeuralLens: () -> Unit,
    onScanStorage: () -> Unit,
    onToggleShareScreen: () -> Unit,
    onNavigate: (AppSection) -> Unit,
    onOpenLearnedSkills: () -> Unit,
    modifier: Modifier = Modifier
) {
    fun runItemAction(item: UiBlockItem) {
        when (item.actionCommand.uppercase()) {
            "VOICE_MODE" -> onToggleFloatingOrb()
            "NEURAL_LENS" -> onOpenNeuralLens()
            "SCAN_STORAGE" -> onScanStorage()
            "SHARE_SCREEN" -> onToggleShareScreen()
            "OPEN_CHAT" -> onNavigate(AppSection.VOICE)
            "OPEN_TRIGGERS" -> onNavigate(AppSection.TASKS)
            "OPEN_NOTES" -> onNavigate(AppSection.MEMORY)
            "OPEN_APPS" -> onNavigate(AppSection.DEVICE)
            "OPEN_SETTINGS" -> onNavigate(AppSection.SETTINGS)
            "TEACH_SKILL" -> onOpenLearnedSkills()
            else -> onExecuteCommand(item.actionCommand.ifBlank { item.title })
        }
    }

    val pendingTasks = uiState.memory.tasks.filterNot { it.completed }
    val headingText = if (style.uppercaseHeaders) block.title.uppercase() else block.title

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (block.title.isNotBlank() && block.type != "spacer") {
            Text(
                text = headingText,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = style.letterSpacingSp.sp
                ),
                color = style.primaryColor
            )
        }
        when (block.type) {
            "spacer" -> Spacer(Modifier.height(10.dp))

            "prompt_suggestions", "custom_cards" -> {
                if (block.items.isNotEmpty()) {
                    RenderDynamicItems(block.items, block.layout, style, ::runItemAction)
                }
            }

            "feature_grid", "action_buttons" -> {
                val items = if (block.items.isNotEmpty()) {
                    block.items
                } else if (style.sourceMode == "prompt" && block.title.equals("Tools", ignoreCase = true)) {
                    listOf(
                        UiBlockItem(
                            "Voice Mode",
                            if (uiState.floatingOrbActive) "Floating orb active" else "Tap to float orb",
                            badge = if (uiState.floatingOrbActive) "ON" else "",
                            iconName = "waveform",
                            actionCommand = "VOICE_MODE"
                        ),
                        UiBlockItem("Neural Lens", "Scan object or screen", iconName = "lens", actionCommand = "NEURAL_LENS"),
                        UiBlockItem("Scan Storage", "Check cache space", iconName = "storage", actionCommand = "SCAN_STORAGE"),
                        UiBlockItem(
                            if (uiState.isLiveScreenSharing) "Stop Sharing" else "Share Screen",
                            "Live screen assist",
                            iconName = "share",
                            actionCommand = "SHARE_SCREEN"
                        )
                    )
                } else {
                    emptyList()
                }
                if (items.isNotEmpty()) {
                    RenderDynamicItems(items, block.layout, style, ::runItemAction)
                }
            }

            "telemetry_stats" -> {
                val items = listOf(
                    UiBlockItem("${uiState.memory.notes.size}", "Notes", iconName = "notes", actionCommand = "OPEN_NOTES"),
                    UiBlockItem("${pendingTasks.size}", "Triggers", iconName = "bolt", actionCommand = "OPEN_TRIGGERS"),
                    UiBlockItem("${uiState.installedApps.size}", "Apps", iconName = "apps", actionCommand = "OPEN_APPS")
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items.forEach { stat ->
                        RebuiltCard(style = style, onClick = { runItemAction(stat) }, contentPaddingDp = 12, modifier = Modifier.weight(1f)) {
                            Icon(resolveBlueprintIcon(stat.iconName), contentDescription = stat.subtitle, tint = style.primaryColor, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.height(4.dp))
                            Text(stat.title, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = style.textPrimaryColor)
                            Text(stat.subtitle, style = MaterialTheme.typography.labelSmall, color = style.textSecondaryColor, maxLines = 1)
                        }
                    }
                }
            }

            "quick_protocols" -> {
                val chips = block.items
                if (chips.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    chips.forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(percent = if (style.sharpCorners) 0 else 50),
                            color = style.cardSurfaceColor,
                            border = if (style.showCardBorder) BorderStroke(1.dp, style.borderColor.copy(alpha = 0.45f)) else null,
                            onClick = { runItemAction(item) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(resolveBlueprintIcon(item.iconName), contentDescription = null, tint = style.primaryColor, modifier = Modifier.size(15.dp))
                                Text(item.title, style = MaterialTheme.typography.labelMedium, color = style.textPrimaryColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            "active_triggers" -> {
                if (pendingTasks.isNotEmpty()) {
                    RebuiltCard(style = style, onClick = { onNavigate(AppSection.TASKS) }) {
                        pendingTasks.take(3).forEachIndexed { idx, task ->
                            if (idx > 0) Spacer(Modifier.height(6.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(task.title, style = MaterialTheme.typography.bodyMedium, color = style.textPrimaryColor, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Spacer(Modifier.width(8.dp))
                                PriorityBadge(priority = task.priority)
                            }
                        }
                    }
                }
            }

            "chat_feed" -> {
                val recent = uiState.memory.conversations.take(3).reversed()
                if (recent.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        recent.forEach { entry ->
                            ChatBubbleRow(style, isUser = true, text = entry.command, time = "")
                            ChatBubbleRow(style, isUser = false, text = entry.response, time = "")
                        }
                    }
                } else {
                    val live = uiState.lastSpokenResponse
                    if (live.isNotBlank()) {
                        ChatBubbleRow(style, isUser = false, text = live, time = "Mars")
                    }
                }
            }
        }
    }
}

@Composable
private fun RenderDynamicItems(
    items: List<UiBlockItem>,
    layout: String,
    style: CustomUiStyle,
    onItemClick: (UiBlockItem) -> Unit
) {
    when (layout) {
        "horizontal_scroll" -> {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items.forEach { item ->
                    val accent = item.accentHex.takeIf { it.isNotBlank() }?.let { CustomUiStyle.parseHexColor(it, style.primaryColor) }
                    RebuiltCard(
                        style = style,
                        accentOverride = accent,
                        onClick = { onItemClick(item) },
                        modifier = Modifier.width(172.dp)
                    ) {
                        Icon(resolveBlueprintIcon(item.iconName), contentDescription = null, tint = accent ?: style.primaryColor, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(item.title, style = MaterialTheme.typography.titleSmall, color = style.textPrimaryColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (item.subtitle.isNotBlank()) {
                            Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = style.textSecondaryColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        "grid_2x2", "bento" -> {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items.chunked(2).forEach { rowItems ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        rowItems.forEach { item ->
                            val accent = item.accentHex.takeIf { it.isNotBlank() }?.let { CustomUiStyle.parseHexColor(it, style.primaryColor) }
                            RebuiltCard(
                                style = style,
                                accentOverride = accent,
                                onClick = { onItemClick(item) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Icon(resolveBlueprintIcon(item.iconName), contentDescription = null, tint = accent ?: style.primaryColor, modifier = Modifier.size(20.dp))
                                    if (item.badge.isNotBlank()) {
                                        Text(item.badge, style = MaterialTheme.typography.labelSmall, color = accent ?: style.accentColor)
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(item.title, style = MaterialTheme.typography.titleSmall, color = style.textPrimaryColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (item.subtitle.isNotBlank()) {
                                    Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = style.textSecondaryColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        else -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items.forEach { item ->
                    val accent = item.accentHex.takeIf { it.isNotBlank() }?.let { CustomUiStyle.parseHexColor(it, style.primaryColor) }
                    RebuiltCard(style = style, accentOverride = accent, onClick = { onItemClick(item) }, contentPaddingDp = 12) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(
                                Modifier.size(38.dp).clip(CircleShape).background((accent ?: style.primaryColor).copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(resolveBlueprintIcon(item.iconName), contentDescription = null, tint = accent ?: style.primaryColor, modifier = Modifier.size(18.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.titleSmall, color = style.textPrimaryColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (item.subtitle.isNotBlank()) {
                                    Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = style.textSecondaryColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (item.badge.isNotBlank()) {
                                Text(item.badge, style = MaterialTheme.typography.labelSmall, color = accent ?: style.accentColor)
                            }
                        }
                    }
                }
            }
        }
    }
}
