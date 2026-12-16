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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.OrbEmerald
import com.example.ui.theme.SignalEmeraldContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.voice.AppSection
import com.example.voice.VoiceActivationState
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
    val shape = RoundedCornerShape(18.dp)
    val baseModifier = modifier
        .shadow(
            elevation = 8.dp,
            shape = shape,
            ambientColor = GoldGlow,
            spotColor = GoldGlow
        )
        .clip(shape)
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(
                    HudGlassPanelElevated,
                    HudGlassPanel
                )
            )
        )
        .border(BorderStroke(1.dp, borderColor), shape)
        .let { mod ->
            if (onClick != null) mod.clickable(onClick = onClick) else mod
        }
        .padding(16.dp)

    Column(modifier = baseModifier, content = content)
}

private data class HomeParticleSpec(
    val thetaOffset: Float,
    val phi: Float,
    val radiusFactor: Float,
    val sizeScale: Float,
    val speedFactor: Float
)

private val HOME_ORB_PARTICLES: List<HomeParticleSpec> by lazy {
    List(110) { idx ->
        val t = (idx + 0.5f) / 110f
        val phi = acos(1f - 2f * t)
        val theta = (PI * (1 + sqrt(5.0)) * idx).toFloat()
        HomeParticleSpec(
            thetaOffset = theta,
            phi = phi,
            radiusFactor = 0.48f + ((idx % 7) / 7f) * 0.48f,
            sizeScale = 0.65f + ((idx % 5) / 5f) * 0.70f,
            speedFactor = 0.75f + ((idx % 4) / 4f) * 0.55f
        )
    }
}

/**
 * Dual-mode Mars Orb Visualizer:
 * - State = GREEN IDLE / STANDBY or SPEAKING (when [showFaceWhenEligible] = true):
 *   Displays [MarsFaceView] inside a glowing orb (NO particle ball at same time).
 * - State = LISTENING_COMMAND (Yellow active listening) OR [showFaceWhenEligible] = false:
 *   Instantly switches to glowing swirling Particle Ball (NO face).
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
    onClick: (() -> Unit)? = null
) {
    val resolvedSize = size ?: orbConfig.orbSizeDp.dp
    val infiniteTransition = rememberInfiniteTransition(label = "mars_orb_core")
    val particlePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing)
        ),
        label = "particle_phase"
    )
    val ripplePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing)
        ),
        label = "ripple_phase"
    )

    val isYellowListening = activationState == VoiceActivationState.LISTENING_COMMAND
    val isSpeaking = activationState == VoiceActivationState.SPEAKING
    val shouldShowFace = showFaceWhenEligible && !isYellowListening
    val isActive = isWorking || isYellowListening || isSpeaking

    val reactiveBoost by animateFloatAsState(
        targetValue = when {
            isYellowListening -> 0.16f + rmsLevel * 0.22f
            isSpeaking || isWorking -> 0.18f
            activationState == VoiceActivationState.STANDBY_WAKE_WORD -> 0.06f
            else -> 0f
        },
        animationSpec = spring(),
        label = "reactive_boost"
    )

    val yellowOrbColor = Color(0xFFFFE600)
    val primaryGlowColor by animateColorAsState(
        targetValue = when {
            isYellowListening -> yellowOrbColor
            isWorking && !isSpeaking -> GoldPrimary
            isSpeaking -> OrbEmerald
            else -> OrbEmerald
        },
        animationSpec = tween(durationMillis = 120),
        label = "orb_primary_color"
    )

    val secondaryGlowColor = if (isYellowListening) GoldAmber else Color(0xFF00CC6E)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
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
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = this.size.width
            val h = this.size.height
            val center = Offset(w / 2f, h / 2f)
            val maxR = minOf(w, h) / 2f
            val sphereR = maxR * (0.76f + reactiveBoost * 0.08f).coerceAtMost(0.92f)

            // Volumetric radial glow aura
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryGlowColor.copy(alpha = (0.34f + reactiveBoost).coerceAtMost(0.68f)),
                        secondaryGlowColor.copy(alpha = (0.14f + reactiveBoost * 0.35f).coerceAtMost(0.40f)),
                        Color.Transparent
                    ),
                    center = center,
                    radius = maxR
                ),
                radius = maxR,
                center = center
            )

            // Expanding ripples when actively listening (yellow) or speaking/working
            if (isActive) {
                val rWave1 = sphereR + (maxR - sphereR) * ripplePhase
                val phase2 = (ripplePhase + 0.5f) % 1f
                val rWave2 = sphereR + (maxR - sphereR) * phase2
                drawCircle(
                    color = primaryGlowColor.copy(alpha = (1f - ripplePhase) * 0.55f),
                    radius = rWave1,
                    center = center,
                    style = Stroke(width = 3f)
                )
                drawCircle(
                    color = secondaryGlowColor.copy(alpha = (1f - phase2) * 0.42f),
                    radius = rWave2,
                    center = center,
                    style = Stroke(width = 2.2f)
                )
            }

            // Inner sphere backing (respects transparent/black/blurred when in ball preview, or deep obsidian behind face)
            if (shouldShowFace) {
                drawCircle(
                    color = Color(0xFF04140B).copy(alpha = 0.94f),
                    radius = sphereR,
                    center = center
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            primaryGlowColor.copy(alpha = if (isSpeaking) 0.28f else 0.16f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = sphereR
                    ),
                    radius = sphereR,
                    center = center
                )
            } else {
                when (orbConfig.floatingBackground) {
                    FloatingOrbBackground.TRANSPARENT -> Unit
                    FloatingOrbBackground.BLACK -> {
                        drawCircle(
                            color = Color(0xEC070707),
                            radius = sphereR,
                            center = center
                        )
                    }
                    FloatingOrbBackground.BLURRED -> {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color(0x9E141816),
                                    Color(0x660B0E0D),
                                    Color.Transparent
                                ),
                                center = center,
                                radius = sphereR
                            ),
                            radius = sphereR,
                            center = center
                        )
                    }
                }

                // Swirling 3D particle cloud (NO face shown in particle ball mode)
                val speedMult = if (isYellowListening) 1.75f else 1.0f
                for (p in HOME_ORB_PARTICLES) {
                    val angle = p.thetaOffset + particlePhase * p.speedFactor * speedMult
                    val sinPhi = sin(p.phi)
                    val cosPhi = cos(p.phi)
                    val x3d = sinPhi * cos(angle)
                    val y3d = cosPhi
                    val z3d = sinPhi * sin(angle)

                    val radial = sphereR * 0.88f * p.radiusFactor
                    val px = center.x + x3d * radial
                    val py = center.y + y3d * radial
                    val depth = (z3d + 1f) * 0.5f

                    val dotColor = if (depth > 0.55f) primaryGlowColor else secondaryGlowColor
                    val dotAlpha = ((90 + depth * 165) / 255f).coerceIn(0.28f, 1f)
                    val dotRadius = density * (1.25f + depth * 1.45f) * p.sizeScale *
                        (resolvedSize.value / 140f).coerceIn(0.65f, 1.35f)
                    drawCircle(
                        color = dotColor.copy(alpha = dotAlpha),
                        radius = dotRadius,
                        center = Offset(px, py)
                    )
                }
            }

            // Border Ring (completely omitted when showBorder == false OR borderColor == NONE)
            if (orbConfig.hasVisibleBorder) {
                val chosenBorder = Color(orbConfig.borderColor.colorArgb)
                val strokePx = (orbConfig.borderThicknessDp * density).coerceAtLeast(1f)
                drawCircle(
                    color = chosenBorder.copy(alpha = if (isActive) 0.96f else 0.82f),
                    radius = sphereR,
                    center = center,
                    style = Stroke(width = strokePx)
                )
            }
        }

        if (shouldShowFace) {
            MarsFaceView(
                isSpeaking = isSpeaking,
                isListening = false,
                rmsLevel = rmsLevel,
                accentColor = if (isSpeaking) Color(0xFF5CFFB3) else OrbEmerald,
                modifier = Modifier.size(resolvedSize * 0.64f)
            )
        }
    }
}

@Composable
fun VoiceStatusPill(
    state: VoiceActivationState,
    wakeWord: String,
    modifier: Modifier = Modifier
) {
    val yellowColor = Color(0xFFFFE600)
    val yellowBg = Color(0x2EFFD700)
    val (label, accent, bg) = when (state) {
        VoiceActivationState.IDLE -> Triple("MARS GREEN CORE READY", OrbEmerald, SignalEmeraldContainer)
        VoiceActivationState.STANDBY_WAKE_WORD -> Triple(
            "SILENT WAKE READY: \"MARS\" / \"${wakeWord.uppercase()}\"",
            OrbEmerald,
            SignalEmeraldContainer
        )
        VoiceActivationState.LISTENING_COMMAND -> Triple("YELLOW ORB LISTENING (5s)", yellowColor, yellowBg)
        VoiceActivationState.SPEAKING -> Triple("MARS SPEAKING", GoldPrimary, GoldContainer)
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
                .shadow(6.dp, RoundedCornerShape(26.dp), ambientColor = GoldGlow, spotColor = GoldGlow)
                .testTag("command_input_field"),
            placeholder = {
                Text(
                    text = placeholderText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(26.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = GoldPrimary,
                unfocusedBorderColor = HudBorderCyan,
                focusedContainerColor = HudGlassPanel,
                unfocusedContainerColor = HudGlassPanel,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                cursorColor = GoldPrimary
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSend() })
        )

        IconButton(
            onClick = onPushToTalk,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(48.dp)
                .shadow(8.dp, CircleShape, ambientColor = GoldGlow, spotColor = GoldGlow)
                .clip(CircleShape)
                .background(if (isListening) OrbEmerald else HudGlassPanelElevated)
                .border(
                    1.5.dp,
                    if (isListening) OrbEmerald else GoldPrimary,
                    CircleShape
                )
                .testTag("quick_ptt_button")
        ) {
            Icon(
                imageVector = Icons.Filled.Mic,
                contentDescription = "Push to talk",
                tint = if (isListening) ObsidianVoid else GoldPrimary
            )
        }

        IconButton(
            onClick = onSend,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(48.dp)
                .shadow(10.dp, CircleShape, ambientColor = GoldGlow, spotColor = GoldGlow)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(listOf(GoldPrimary, GoldAmber))
                )
                .testTag("send_command_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = "Execute command",
                tint = ObsidianVoid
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
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = DeepSpaceSurface.copy(alpha = 0.98f),
        border = BorderStroke(1.dp, HudBorderMuted)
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

            // Center Big Gold Mic Button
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
                            ambientColor = if (isListening) OrbEmerald else GoldPrimary,
                            spotColor = if (isListening) OrbEmerald else GoldPrimary
                        )
                        .clip(CircleShape)
                        .background(
                            brush = if (isListening) {
                                Brush.radialGradient(listOf(OrbEmerald, Color(0xFF00CC6A)))
                            } else {
                                Brush.radialGradient(listOf(GoldPrimary, GoldAmber))
                            }
                        )
                        .border(2.dp, TextPrimary.copy(alpha = 0.35f), CircleShape)
                        .clickable(onClick = onCenterMicClick)
                        .semantics { contentDescription = "Center Mars Voice Mic" }
                        .testTag("bottom_center_gold_mic"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Mic,
                        contentDescription = "Voice Mic",
                        tint = ObsidianVoid,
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
    val tint = if (selected) GoldPrimary else TextSecondary
    Column(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) GoldContainer else Color.Transparent)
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
    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(248.dp)
            .background(ObsidianVoid)
            .border(BorderStroke(1.dp, HudBorderMuted))
            .padding(horizontal = 14.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "MARS JARVIS",
            style = MaterialTheme.typography.headlineSmall,
            color = GoldPrimary
        )
        Text(
            text = "GOLD AI OS // UNIVERSAL V2",
            style = MaterialTheme.typography.labelSmall,
            color = GoldAmber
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
                    .background(if (selected) GoldContainer else Color.Transparent)
                    .border(
                        1.dp,
                        if (selected) GoldPrimary.copy(alpha = 0.65f) else Color.Transparent,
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
                        tint = if (selected) GoldPrimary else TextSecondary
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) TextPrimary else TextSecondary
                    )
                }
                if (badgeText != null) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) GoldPrimary else TextMuted
                    )
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        HudGlassCard(borderColor = HudBorderMuted) {
            Text(
                text = "LOCAL STORAGE ONLY",
                style = MaterialTheme.typography.labelSmall,
                color = GoldAmber
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "jarvis_data.json",
                style = MaterialTheme.typography.labelMedium,
                color = GoldPrimary
            )
            Text(
                text = "Offline-First Private Sandbox",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }
    }
}
