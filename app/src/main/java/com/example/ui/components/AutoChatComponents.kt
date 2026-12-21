package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.ImageGenUiState
import com.example.data.model.AutoChatAppScope
import com.example.system.AutoChatUiState
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.GoldContainer
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.HudBorderMuted
import com.example.ui.theme.HudGlassPanel
import com.example.ui.theme.LocalMarsUiStyle
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.StatusErrorRed
import com.example.ui.theme.StatusSuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun AutoChatDebugLogBox(
    entries: List<String>,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    showEmptyState: Boolean = false
) {
    if (entries.isEmpty() && !showEmptyState) return
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = ObsidianVoid.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, HudBorderMuted),
        modifier = modifier
            .fillMaxWidth()
            .testTag("autochat_debug_log_box")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "DEBUG LOG (LAST 3)",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = GoldPrimary
                )
                if (entries.isNotEmpty()) {
                    TextButton(
                        onClick = onClear,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("autochat_clear_log_button")
                    ) {
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
            }
            if (entries.isEmpty()) {
                Text(
                    text = "No Auto Chat events yet. Incoming messages and send results will appear here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            } else {
                entries.forEach { line ->
                    val lineColor = when {
                        line.contains("Sent: Yes") -> StatusSuccessGreen
                        line.contains("Sent: No") || line.contains("failed", ignoreCase = true) || line.contains("Blocked") -> StatusErrorRed
                        else -> TextSecondary
                    }
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = lineColor,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun AutoChatStatusBanner(
    autoChatState: AutoChatUiState,
    onStopAutoChat: () -> Unit,
    onClearDebugLog: () -> Unit,
    accentColor: Color = GoldPrimary,
    stopContainerColor: Color = GoldPrimary,
    bannerTestTag: String = "autochat_banner",
    stopTestTag: String = "stop_autochat_button",
    modifier: Modifier = Modifier
) {
    val style = LocalMarsUiStyle.current
    val resolvedAccent = if (style.isCustomActive) style.primaryColor else accentColor
    val resolvedStopBg = if (style.isCustomActive) style.primaryColor else stopContainerColor
    val resolvedStopFg = if (style.isCustomActive) style.onPrimaryColor else ObsidianVoid
    val textPri = if (style.isCustomActive) style.textPrimaryColor else TextPrimary
    val textSec = if (style.isCustomActive) style.textSecondaryColor else TextSecondary

    if (autoChatState.isActive) {
        HudGlassCard(
            borderColor = resolvedAccent,
            modifier = modifier.testTag(bannerTestTag)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = if (autoChatState.isOwnerModeActive) "MARS AUTO CHAT • OWNER MODE" else "MARS AUTO CHAT ON",
                            style = MaterialTheme.typography.titleSmall,
                            color = resolvedAccent
                        )
                        Text(
                            text = autoChatState.bannerHeadline,
                            style = MaterialTheme.typography.bodyMedium,
                            color = textPri,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = autoChatState.bannerSubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = textSec,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!autoChatState.lastImageStatus.isNullOrBlank()) {
                            Text(
                                text = autoChatState.lastImageStatus,
                                style = MaterialTheme.typography.labelSmall,
                                color = resolvedAccent,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onStopAutoChat,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = resolvedStopBg,
                            contentColor = resolvedStopFg
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag(stopTestTag)
                    ) {
                        Text("Stop", maxLines = 1)
                    }
                }
                AutoChatDebugLogBox(
                    entries = autoChatState.debugLog,
                    onClear = onClearDebugLog,
                    showEmptyState = false
                )
            }
        }
    } else if (autoChatState.debugLog.isNotEmpty()) {
        AutoChatDebugLogBox(
            entries = autoChatState.debugLog,
            onClear = onClearDebugLog,
            showEmptyState = false,
            modifier = modifier
        )
    }
}

@Composable
fun MarsImageGenStatusCard(
    imageGenState: com.example.ai.ImageGenUiState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (imageGenState is com.example.ai.ImageGenUiState.Idle) return
    val style = LocalMarsUiStyle.current
    val textPri = if (style.isCustomActive) style.textPrimaryColor else TextPrimary
    val textSec = if (style.isCustomActive) style.textSecondaryColor else TextSecondary
    val accent = if (style.isCustomActive) style.primaryColor else GoldPrimary

    HudGlassCard(
        borderColor = if (imageGenState is com.example.ai.ImageGenUiState.Error) DangerCrimson else accent,
        modifier = modifier.testTag("mars_image_gen_status_card")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (imageGenState) {
                is ImageGenUiState.Generating -> {
                    Text(
                        text = "${imageGenState.progressPercent}% • ${imageGenState.statusText}",
                        style = MaterialTheme.typography.titleSmall,
                        color = accent
                    )
                    LinearProgressIndicator(
                        progress = { (imageGenState.progressPercent / 100f).coerceIn(0f, 1f) },
                        color = accent,
                        trackColor = style.cardElevatedColor,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = imageGenState.prompt,
                        style = MaterialTheme.typography.bodySmall,
                        color = textSec,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                is ImageGenUiState.Success -> {
                    val imgBitmap = remember(imageGenState.bitmap) {
                        imageGenState.bitmap.takeIf { !it.isRecycled }?.asImageBitmap()
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (imageGenState.isPlaceholder) "Placeholder Image Saved" else "Generated Image Saved",
                            style = MaterialTheme.typography.titleSmall,
                            color = accent
                        )
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("Dismiss", color = textSec)
                        }
                    }
                    if (!imageGenState.statusNote.isNullOrBlank()) {
                        Text(
                            text = imageGenState.statusNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (imageGenState.isPlaceholder) DangerCrimson else accent
                        )
                    }
                    if (imgBitmap != null) {
                        Image(
                            bitmap = imgBitmap,
                            contentDescription = imageGenState.prompt,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                    }
                    Text(
                        text = "Saved to ${imageGenState.filePath}",
                        style = MaterialTheme.typography.labelSmall,
                        color = textPri
                    )
                }
                is com.example.ai.ImageGenUiState.Error -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Image Generation Failed",
                            style = MaterialTheme.typography.titleSmall,
                            color = DangerCrimson
                        )
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("Dismiss", color = textSec)
                        }
                    }
                    Text(
                        text = imageGenState.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = textPri
                    )
                }
                com.example.ai.ImageGenUiState.Idle -> Unit
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutoChatSettingsCard(
    autoChatState: AutoChatUiState,
    selectedScope: AutoChatAppScope,
    replyToAllInGroup: Boolean,
    accessibilityEnabled: Boolean,
    notificationAccessEnabled: Boolean,
    onSelectScope: (AutoChatAppScope) -> Unit,
    onToggleReplyToAll: (Boolean) -> Unit,
    onStartAutoChat: () -> Unit,
    onStopAutoChat: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onClearDebugLog: () -> Unit,
    modifier: Modifier = Modifier
) {
    HudGlassCard(
        borderColor = GoldPrimary.copy(alpha = if (autoChatState.isActive) 0.9f else 0.5f),
        modifier = modifier.testTag("settings_autochat_card")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AUTO CHAT (NOTIFICATIONS ONLY)",
                        style = MaterialTheme.typography.titleSmall,
                        color = GoldPrimary
                    )
                    Text(
                        text = if (autoChatState.isActive) {
                            autoChatState.bannerHeadline
                        } else {
                            "Reads new notifications without scanning your screen. Banking and secure apps are always blocked."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = if (autoChatState.isActive) onStopAutoChat else onStartAutoChat,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (autoChatState.isActive) DangerCrimson else GoldPrimary,
                        contentColor = ObsidianVoid
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("settings_autochat_toggle_button")
                ) {
                    Text(if (autoChatState.isActive) "Stop" else "Start", maxLines = 1)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Chat for me in:",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AutoChatAppScope.entries.forEach { scope ->
                        val isSelected = scope == selectedScope
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelectScope(scope) },
                            label = { Text(scope.label, maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GoldContainer,
                                selectedLabelColor = GoldPrimary,
                                containerColor = HudGlassPanel,
                                labelColor = TextSecondary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSelected,
                                borderColor = HudBorderMuted,
                                selectedBorderColor = GoldPrimary
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("autochat_scope_${scope.name.lowercase()}")
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenAccessibilitySettings,
                    border = BorderStroke(
                        1.dp,
                        if (accessibilityEnabled) StatusSuccessGreen else StatusErrorRed
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("autochat_accessibility_status_btn")
                ) {
                    Text(
                        text = if (accessibilityEnabled) "Accessibility: ON" else "Accessibility: OFF",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (accessibilityEnabled) StatusSuccessGreen else StatusErrorRed,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onOpenNotificationSettings,
                    border = BorderStroke(
                        1.dp,
                        if (notificationAccessEnabled) StatusSuccessGreen else StatusErrorRed
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("autochat_notification_status_btn")
                ) {
                    Text(
                        text = if (notificationAccessEnabled) "Notifications: ON" else "Notifications: OFF",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (notificationAccessEnabled) StatusSuccessGreen else StatusErrorRed,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Reply to all in this group",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = "When OFF, Mars only replies in groups when someone mentions or replies to you, or says your name.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = replyToAllInGroup,
                    onCheckedChange = onToggleReplyToAll,
                    modifier = Modifier.testTag("autochat_reply_all_group_switch")
                )
            }

            Spacer(modifier = Modifier.height(2.dp))
            AutoChatDebugLogBox(
                entries = autoChatState.debugLog,
                onClear = onClearDebugLog,
                showEmptyState = true
            )
        }
    }
}
