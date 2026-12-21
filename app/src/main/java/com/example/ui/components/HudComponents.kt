package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.model.TaskPriority
import com.example.data.repository.FloatingOrbBackground
import com.example.data.repository.OrbBorderColorOption
import com.example.data.repository.OrbVisualConfig
import com.example.ui.theme.AlertAmber
import com.example.ui.theme.AlertAmberContainer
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
import com.example.voice.AppSection
import com.example.voice.VoiceActivationState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

fun sectionIcon(section: AppSection, selected: Boolean): ImageVector {
    return when (section) {
        AppSection.HOME -> if (selected) Icons.Filled.Dashboard else Icons.Outlined.Dashboard
        AppSection.DEVICE -> if (selected) Icons.Filled.Devices else Icons.Outlined.Devices
        AppSection.MEMORY -> if (selected) Icons.Filled.Memory else Icons.Outlined.Memory
        AppSection.TASKS -> if (selected) Icons.Filled.Bolt else Icons.Outlined.Bolt
        AppSection.VOICE -> if (selected) Icons.AutoMirrored.Filled.Chat else Icons.AutoMirrored.Outlined.Chat
        AppSection.SETTINGS -> if (selected) Icons.Filled.Settings else Icons.Outlined.Settings
    }
}

fun sectionDisplayLabel(section: AppSection): String {
    return when (section) {
        AppSection.HOME -> "Home"
        AppSection.VOICE -> "Chat"
        AppSection.TASKS -> "Triggers"
        AppSection.DEVICE -> "Device"
        AppSection.MEMORY -> "Memory"
        AppSection.SETTINGS -> "Settings"
    }
}

@Composable
fun HudGlassCard(
    modifier: Modifier = Modifier,
    borderColor: Color = HudBorderCyan,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val style = LocalMarsUiStyle.current
    val resolvedRadius = if (style.isCustomActive) style.effectiveCardCornerDp.dp else 18.dp
    val resolvedBorderColor = if (style.isCustomActive && borderColor == HudBorderCyan) style.borderColor else borderColor
    val resolvedBorderWidth = if (style.isCustomActive) style.borderWidthDp.dp else 1.dp
    val resolvedTopBg = if (style.isCustomActive) style.cardElevatedColor else HudGlassPanelElevated
    val resolvedBottomBg = if (style.isCustomActive) style.cardSurfaceColor else HudGlassPanel
    val resolvedGlow = if (style.isCustomActive) style.primaryColor.copy(alpha = 0.18f) else GoldGlow
    val showBorder = !style.isCustomActive || style.showCardBorder

    val shape = RoundedCornerShape(resolvedRadius)
    val baseModifier = modifier
        .let { mod ->
            if (!style.isCustomActive || style.cardStyle == "elevated_shadow" || style.cardStyle == "glass_blur") {
                mod.shadow(
                    elevation = 8.dp,
                    shape = shape,
                    ambientColor = resolvedGlow,
                    spotColor = resolvedGlow
                )
            } else mod
        }
        .clip(shape)
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(
                    resolvedTopBg,
                    resolvedBottomBg
                )
            )
        )
        .let { mod ->
            if (showBorder) mod.border(BorderStroke(resolvedBorderWidth, resolvedBorderColor), shape) else mod
        }
        .let { mod ->
            if (onClick != null) mod.clickable(onClick = onClick) else mod
        }
        .padding(16.dp)

    Column(modifier = baseModifier, content = content)
}

/**
 * Shared Mars Orb Visualizer powered by [ParticleFaceView] (identical to the floating overlay):
 * - GREEN (Idle / Standby / Speaking, when [showFaceWhenEligible] = true):
 *   Glowing particles form an expressive blinking face; mouth animates while speaking.
 * - YELLOW (Active Listening / Conversation mode) OR [showFaceWhenEligible] = false:
 *   Particles smoothly morph/scatter (360ms) into a swirling 3D particle ball.
 * Respects [orbConfig] size, border ON/OFF, border color, border thickness, and background.
 */
@Composable
fun OrbitalCoreVisualizer(
    activationState: VoiceActivationState,
    rmsLevel: Float,
    modifier: Modifier = Modifier,
    size: Dp? = null,
    orbConfig: OrbVisualConfig = OrbVisualConfig(),
    showFaceWhenEligible: Boolean = true,
    isWorking: Boolean = false,
    isThinkingYellow: Boolean = false,
    isStaticPaused: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val resolvedSize = size ?: orbConfig.orbSizeDp.dp
    val isYellowListening = activationState == VoiceActivationState.LISTENING_COMMAND
    val isSpeaking = activationState == VoiceActivationState.SPEAKING

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .let { mod ->
                if (onClick != null) mod.minimumInteractiveComponentSize() else mod
            }
            .size(resolvedSize)
            .clip(CircleShape)
            .let { mod ->
                if (onClick != null) {
                    mod
                        .clickable(onClick = onClick)
                        .semantics { contentDescription = "Mars Jarvis Core Orb" }
                } else mod
            }
    ) {
        AndroidView(
            factory = { ctx ->
                ParticleFaceView(ctx).apply {
                    isClickable = false
                    isFocusable = false
                }
            },
            update = { view ->
                view.updateState(
                    isListeningYellow = isYellowListening,
                    isSpeaking = isSpeaking,
                    isWorking = isWorking,
                    minimized = false,
                    rms = rmsLevel,
                    alertPulse = false,
                    config = orbConfig,
                    showFaceWhenIdleOrSpeaking = showFaceWhenEligible,
                    isThinkingYellow = isThinkingYellow,
                    isStaticPaused = isStaticPaused
                )
            },
            modifier = Modifier.matchParentSize()
        )
    }
}

@Composable
fun VoiceStatusPill(
    state: VoiceActivationState,
    wakeWord: String,
    modifier: Modifier = Modifier,
    isThinking: Boolean = false,
    isHoldToTalk: Boolean = false
) {
    val yellowColor = Color(0xFFFFE600)
    val yellowBg = Color(0x2EFFD700)
    val (label, accent, bg) = when {
        isHoldToTalk -> Triple("HOLDING MIC — RELEASE TO SEND", OrbEmerald, SignalEmeraldContainer)
        isThinking -> Triple("WORKING ON IT...", yellowColor, yellowBg)
        state == VoiceActivationState.IDLE -> Triple("MARS GREEN CORE READY", OrbEmerald, SignalEmeraldContainer)
        state == VoiceActivationState.STANDBY_WAKE_WORD -> Triple(
            "SILENT WAKE READY: \"MARS\" / \"${wakeWord.uppercase()}\"",
            OrbEmerald,
            SignalEmeraldContainer
        )
        state == VoiceActivationState.LISTENING_COMMAND -> Triple("LISTENING...", yellowColor, yellowBg)
        else -> Triple("Speaking...", OrbEmerald, SignalEmeraldContainer)
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = bg,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.72f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun PriorityBadge(
    priority: TaskPriority,
    modifier: Modifier = Modifier
) {
    val (color, bg) = when (priority) {
        TaskPriority.CRITICAL -> GoldPrimary to GoldContainer
        TaskPriority.HIGH -> GoldAmber to GoldContainer
        TaskPriority.MEDIUM -> AlertAmber to AlertAmberContainer
        TaskPriority.LOW -> TextSecondary to HudGlassPanel
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = bg,
        border = BorderStroke(1.dp, color.copy(alpha = 0.65f))
    ) {
        Text(
            text = priority.label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun CommandInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onPushToTalk: () -> Unit,
    isListening: Boolean,
    modifier: Modifier = Modifier,
    placeholderText: String = "Type a message..."
) {
    val style = LocalMarsUiStyle.current
    val inputRadius = if (style.isCustomActive) style.composer.cornerRadiusDp.dp else 26.dp
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .weight(1f)
                .shadow(
                    if (style.isCustomActive && !style.composer.elevated) 0.dp else 6.dp,
                    RoundedCornerShape(inputRadius),
                    ambientColor = style.primaryColor.copy(alpha = 0.25f),
                    spotColor = style.primaryColor.copy(alpha = 0.25f)
                )
                .testTag("command_input_field"),
            placeholder = {
                Text(
                    text = placeholderText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = style.textSecondaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(inputRadius),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = style.primaryColor,
                unfocusedBorderColor = style.inputBorderColor,
                focusedContainerColor = style.inputBgColor,
                unfocusedContainerColor = style.inputBgColor,
                focusedTextColor = style.textPrimaryColor,
                unfocusedTextColor = style.textPrimaryColor,
                cursorColor = style.primaryColor
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSend() })
        )

        IconButton(
            onClick = onPushToTalk,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(48.dp)
                .shadow(6.dp, CircleShape, ambientColor = style.primaryColor.copy(alpha = 0.25f), spotColor = style.primaryColor.copy(alpha = 0.25f))
                .clip(CircleShape)
                .background(if (isListening) style.accentColor else style.cardElevatedColor)
                .border(
                    1.5.dp,
                    if (isListening) style.accentColor else style.primaryColor,
                    CircleShape
                )
                .testTag("quick_ptt_button")
        ) {
            Icon(
                imageVector = Icons.Filled.Mic,
                contentDescription = "Push to talk",
                tint = if (isListening) style.onPrimaryColor else style.primaryColor
            )
        }

        IconButton(
            onClick = onSend,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(48.dp)
                .shadow(8.dp, CircleShape, ambientColor = style.primaryColor.copy(alpha = 0.28f), spotColor = style.primaryColor.copy(alpha = 0.28f))
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(listOf(style.primaryColor, style.secondaryColor))
                )
                .testTag("send_command_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = "Execute command",
                tint = style.onPrimaryColor
            )
        }
    }
}

@Composable
fun HudBottomNavBar(
    activeSection: AppSection,
    onSelectSection: (AppSection) -> Unit,
    onCenterMicClick: () -> Unit,
    isListening: Boolean,
    modifier: Modifier = Modifier,
    onCenterMicHoldStart: (() -> Unit)? = null,
    onCenterMicHoldEnd: (() -> Unit)? = null
) {
    val micScope = rememberCoroutineScope()
    val latestMicClick by rememberUpdatedState(onCenterMicClick)
    val latestHoldStart by rememberUpdatedState(onCenterMicHoldStart)
    val latestHoldEnd by rememberUpdatedState(onCenterMicHoldEnd)

    val style = LocalMarsUiStyle.current
    if (style.isCustomActive) {
        RebuiltBottomNavBar(
            style = style,
            activeSection = activeSection,
            onSelectSection = onSelectSection,
            onCenterActionClick = onCenterMicClick,
            isListening = isListening,
            modifier = modifier
        )
        return
    }
    val navBg = DeepSpaceSurface.copy(alpha = 0.98f)
    val navBorder = HudBorderMuted

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = navBg,
        border = BorderStroke(1.dp, navBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BottomNavTabItem(
                section = AppSection.HOME,
                label = "Home",
                selected = activeSection == AppSection.HOME,
                onClick = { onSelectSection(AppSection.HOME) },
                modifier = Modifier.weight(1f)
            )
            BottomNavTabItem(
                section = AppSection.VOICE,
                label = "Chat",
                selected = activeSection == AppSection.VOICE,
                onClick = { onSelectSection(AppSection.VOICE) },
                modifier = Modifier.weight(1f)
            )

            // Center Big Gold Mic Button (tap to toggle, hold >= 180ms for hold-to-talk)
            Box(
                modifier = Modifier
                    .weight(1.1f)
                    .offset(y = (-6).dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(58.dp)
                        .shadow(
                            elevation = 16.dp,
                            shape = CircleShape,
                            ambientColor = if (isListening) style.accentColor else style.primaryColor,
                            spotColor = if (isListening) style.accentColor else style.primaryColor
                        )
                        .clip(CircleShape)
                        .background(
                            brush = if (isListening) {
                                Brush.radialGradient(listOf(style.accentColor, style.accentColor.copy(alpha = 0.78f)))
                            } else {
                                Brush.radialGradient(listOf(style.primaryColor, style.secondaryColor))
                            }
                        )
                        .border(2.dp, style.textPrimaryColor.copy(alpha = 0.35f), CircleShape)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    val startHold = latestHoldStart
                                    val endHold = latestHoldEnd
                                    if (startHold == null || endHold == null) {
                                        if (tryAwaitRelease()) latestMicClick()
                                        return@detectTapGestures
                                    }
                                    var startedHold = false
                                    val holdJob = micScope.launch {
                                        delay(180L)
                                        startedHold = true
                                        startHold()
                                    }
                                    val released = tryAwaitRelease()
                                    holdJob.cancel()
                                    if (startedHold) {
                                        endHold()
                                    } else if (released) {
                                        latestMicClick()
                                    }
                                }
                            )
                        }
                        .semantics {
                            contentDescription = "Tap or hold mic to talk"
                            role = Role.Button
                            onClick {
                                latestMicClick()
                                true
                            }
                        }
                        .testTag("bottom_center_gold_mic"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Mic,
                        contentDescription = null,
                        tint = style.onPrimaryColor,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            BottomNavTabItem(
                section = AppSection.TASKS,
                label = "Triggers",
                selected = activeSection == AppSection.TASKS,
                onClick = { onSelectSection(AppSection.TASKS) },
                modifier = Modifier.weight(1f)
            )
            BottomNavTabItem(
                section = AppSection.SETTINGS,
                label = "Settings",
                selected = activeSection == AppSection.SETTINGS,
                onClick = { onSelectSection(AppSection.SETTINGS) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun BottomNavTabItem(
    section: AppSection,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = LocalMarsUiStyle.current
    val tint = if (selected) style.primaryColor else style.textSecondaryColor
    val pillColor = if (selected) style.primaryColor.copy(alpha = 0.18f) else Color.Transparent
    val radius = if (style.isCustomActive) (style.cornerRadiusDp * 0.7f).dp else 12.dp
    Column(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(radius))
            .background(pillColor)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp)
            .testTag("nav_${section.name.lowercase()}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(
            imageVector = sectionIcon(section, selected),
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun HudSidebarContent(
    activeSection: AppSection,
    onSelectSection: (AppSection) -> Unit,
    noteCount: Int,
    pendingTaskCount: Int,
    modifier: Modifier = Modifier
) {
    val style = LocalMarsUiStyle.current
    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(248.dp)
            .background(style.backgroundColor)
            .border(BorderStroke(1.dp, style.borderColor.copy(alpha = 0.35f)))
            .padding(horizontal = 14.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "MARS JARVIS",
            style = MaterialTheme.typography.headlineSmall,
            color = style.primaryColor
        )
        Text(
            text = if (style.isCustomActive) style.styleName.uppercase() else "GOLD AI OS // UNIVERSAL V2",
            style = MaterialTheme.typography.labelSmall,
            color = style.secondaryColor
        )
        Spacer(modifier = Modifier.height(12.dp))

        AppSection.entries.forEach { section ->
            val selected = section == activeSection
            val label = sectionDisplayLabel(section)
            val badgeText = when (section) {
                AppSection.MEMORY -> "$noteCount"
                AppSection.TASKS -> "$pendingTaskCount"
                else -> null
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selected) style.primaryColor.copy(alpha = 0.16f) else Color.Transparent)
                    .border(
                        1.dp,
                        if (selected) style.primaryColor.copy(alpha = 0.65f) else Color.Transparent,
                        RoundedCornerShape(14.dp)
                    )
                    .clickable { onSelectSection(section) }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("sidebar_${section.name.lowercase()}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = sectionIcon(section, selected),
                        contentDescription = label,
                        tint = if (selected) style.primaryColor else style.textSecondaryColor
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) style.textPrimaryColor else style.textSecondaryColor
                    )
                }
                if (badgeText != null) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) style.primaryColor else style.textSecondaryColor
                    )
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        HudGlassCard(borderColor = style.borderColor.copy(alpha = 0.4f)) {
            Text(
                text = "LOCAL STORAGE ONLY",
                style = MaterialTheme.typography.labelSmall,
                color = style.secondaryColor
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "jarvis_data.json",
                style = MaterialTheme.typography.labelMedium,
                color = style.primaryColor
            )
            Text(
                text = "Offline-First Private Sandbox",
                style = MaterialTheme.typography.bodyMedium,
                color = style.textSecondaryColor
            )
        }
    }
}
