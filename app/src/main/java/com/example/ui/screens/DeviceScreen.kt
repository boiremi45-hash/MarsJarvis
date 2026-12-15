package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Assistant
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.components.HudGlassCard
import com.example.ui.theme.ArcCyan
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
import com.example.ui.viewmodel.JarvisUiState
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceScreen(
    uiState: JarvisUiState,
    onRefreshStatus: () -> Unit,
    onToggleFlashlight: () -> Unit,
    onSetMediaVolumePercent: (Int) -> Unit,
    onSendMediaCommand: (String) -> Unit,
    onLaunchApp: (String) -> Unit,
    onOpenSettingsPanel: (String) -> Unit,
    onReadNotifications: () -> Unit,
    onDismissNotifications: () -> Unit,
    onRunAccessibilityAction: (String) -> Unit,
    onExecuteCommand: (String) -> Unit,
    onRequestScreenCapture: () -> Unit,
    onStopScreenCapture: () -> Unit,
    onToggleFloatingOrb: () -> Unit,
    onRequestStoragePermission: () -> Unit,
    onRequestPhoneContactsPermission: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var volumeSlider by remember(uiState.mediaVolumeSummary) {
        val parsed = uiState.mediaVolumeSummary.removeSuffix("%").toFloatOrNull() ?: 50f
        mutableFloatStateOf(parsed)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("device_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "DEVICE CONTROL HUB",
                        style = MaterialTheme.typography.headlineSmall,
                        color = ArcCyan
                    )
                    Text(
                        text = "SYSTEM ACCESS, HARDWARE & AUTOMATION",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                IconButton(
                    onClick = onRefreshStatus,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("refresh_device_status")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Refresh device status",
                        tint = ArcCyan
                    )
                }
            }
        }

        // System Permissions & Deep Bridges
        item {
            HudGlassCard(borderColor = HudBorderCyan) {
                Text(
                    text = "OS ACCESS & AUTOMATION PERMISSIONS",
                    style = MaterialTheme.typography.titleSmall,
                    color = ArcCyan
                )
                Spacer(modifier = Modifier.height(10.dp))

                PermissionRow(
                    title = "Accessibility Automation Bridge",
                    subtitle = "Read active screens, tap buttons, scroll, type, and run Back/Home/Quick Settings.",
                    enabled = uiState.accessibilityEnabled,
                    icon = Icons.Filled.AccessibilityNew,
                    buttonLabel = if (uiState.accessibilityEnabled) "Manage" else "Grant Access",
                    onClick = { onOpenSettingsPanel("accessibility") },
                    testTag = "grant_accessibility_button"
                )

                Spacer(modifier = Modifier.height(10.dp))

                PermissionRow(
                    title = "Notification Relay Service",
                    subtitle = "Read incoming alerts aloud and clear notifications by command.",
                    enabled = uiState.notificationAccessEnabled,
                    icon = Icons.Filled.NotificationsActive,
                    buttonLabel = if (uiState.notificationAccessEnabled) "Manage" else "Grant Access",
                    onClick = { onOpenSettingsPanel("notifications") },
                    testTag = "grant_notifications_button"
                )

                Spacer(modifier = Modifier.height(10.dp))

                PermissionRow(
                    title = "Screen Vision Capture (MediaProjection)",
                    subtitle = "Capture live screen images for Gemini Vision icon/coordinate detection.",
                    enabled = uiState.screenCaptureReady,
                    icon = Icons.Filled.Visibility,
                    buttonLabel = if (uiState.screenCaptureReady) "Stop Vision" else "Enable Vision",
                    onClick = if (uiState.screenCaptureReady) onStopScreenCapture else onRequestScreenCapture,
                    testTag = "grant_screen_vision_button"
                )

                Spacer(modifier = Modifier.height(10.dp))

                PermissionRow(
                    title = "Smart Floating Green Orb (Draw Over Apps)",
                    subtitle = "Float draggable Green-to-Gold orb over WhatsApp, YouTube, Settings, and all apps.",
                    enabled = uiState.overlayPermissionGranted && uiState.floatingOrbActive,
                    icon = Icons.Filled.Assistant,
                    buttonLabel = when {
                        !uiState.overlayPermissionGranted -> "Grant Overlay"
                        uiState.floatingOrbActive -> "Stop Orb"
                        else -> "Launch Orb"
                    },
                    onClick = onToggleFloatingOrb,
                    testTag = "toggle_floating_orb_button"
                )

                Spacer(modifier = Modifier.height(10.dp))

                PermissionRow(
                    title = "Contacts & Direct Phone Calls",
                    subtitle = "Call saved contacts by name and dial numbers or *number# USSD codes.",
                    enabled = uiState.hasContactsPermission && uiState.hasCallPhonePermission,
                    icon = Icons.Filled.Phone,
                    buttonLabel = if (uiState.hasContactsPermission && uiState.hasCallPhonePermission) "Granted" else "Grant Access",
                    onClick = onRequestPhoneContactsPermission,
                    testTag = "grant_contacts_phone_button"
                )

                Spacer(modifier = Modifier.height(10.dp))

                PermissionRow(
                    title = "Storage Scan Access",
                    subtitle = "Inspect large videos, downloads, and safe cache data during storage scans.",
                    enabled = uiState.hasStoragePermission,
                    icon = Icons.Filled.Refresh,
                    buttonLabel = if (uiState.hasStoragePermission) "Granted" else "Grant Storage",
                    onClick = onRequestStoragePermission,
                    testTag = "grant_storage_permission_button"
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Assistant,
                            contentDescription = null,
                            tint = MarsEmber
                        )
                        Column {
                            Text(
                                text = "Default Digital Assistant",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = "Set Mars Jarvis as your system assist app.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { onOpenSettingsPanel("assistant") },
                        border = BorderStroke(1.dp, MarsEmber),
                        modifier = Modifier.testTag("set_default_assistant_button")
                    ) {
                        Text("Configure", color = MarsEmber)
                    }
                }
            }
        }

        // Hardware & Media Controls
        item {
            HudGlassCard(borderColor = HudBorderMuted) {
                Text(
                    text = "HARDWARE & MEDIA TELEMETRY",
                    style = MaterialTheme.typography.titleSmall,
                    color = MarsEmber
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onToggleFlashlight,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (uiState.flashlightOn) MarsEmber else HudGlassPanel,
                            contentColor = if (uiState.flashlightOn) ObsidianVoid else ArcCyan
                        ),
                        border = BorderStroke(1.dp, if (uiState.flashlightOn) MarsEmber else ArcCyan),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("flashlight_toggle_button")
                    ) {
                        Icon(
                            imageVector = if (uiState.flashlightOn) Icons.Filled.FlashlightOn else Icons.Filled.FlashlightOff,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(if (uiState.flashlightOn) "Torch On" else "Torch Off")
                    }

                    OutlinedButton(
                        onClick = { onExecuteCommand("open camera") },
                        border = BorderStroke(1.dp, ArcCyan),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CameraAlt,
                            contentDescription = null,
                            tint = ArcCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Camera", color = ArcCyan)
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Media Volume: ${volumeSlider.roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary
                )
                Slider(
                    value = volumeSlider,
                    onValueChange = { volumeSlider = it },
                    onValueChangeFinished = { onSetMediaVolumePercent(volumeSlider.roundToInt()) },
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = ArcCyan,
                        activeTrackColor = ArcCyan
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    IconButton(
                        onClick = { onSendMediaCommand("previous") },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous track", tint = TextPrimary)
                    }
                    IconButton(
                        onClick = { onSendMediaCommand("play") },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "Play media", tint = SignalEmerald)
                    }
                    IconButton(
                        onClick = { onSendMediaCommand("pause") },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Filled.Pause, contentDescription = "Pause media", tint = MarsEmber)
                    }
                    IconButton(
                        onClick = { onSendMediaCommand("next") },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "Next track", tint = TextPrimary)
                    }
                }
            }
        }

        // System Settings Panels
        item {
            HudGlassCard(borderColor = HudBorderMuted) {
                Text(
                    text = "QUICK SYSTEM PANELS",
                    style = MaterialTheme.typography.titleSmall,
                    color = ArcCyan
                )
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val panels = listOf(
                        Triple("Wi-Fi", "wifi", Icons.Filled.Wifi),
                        Triple("Bluetooth", "bluetooth", Icons.Filled.Bluetooth),
                        Triple("Display", "display", Icons.Filled.Brightness6),
                        Triple("Sound", "sound", Icons.Filled.NotificationsActive),
                        Triple("Battery", "battery", Icons.Filled.Brightness6),
                        Triple("Location", "location", Icons.Filled.Wifi)
                    )
                    panels.forEach { (label, key, icon) ->
                        AssistChip(
                            onClick = { onOpenSettingsPanel(key) },
                            label = { Text(label) },
                            leadingIcon = {
                                Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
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

        // Live Notifications & Screen Automation Preview
        item {
            HudGlassCard(borderColor = HudBorderMuted) {
                Text(
                    text = "NOTIFICATIONS & SCREEN AUTOMATION",
                    style = MaterialTheme.typography.titleSmall,
                    color = SignalEmerald
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Active notifications: ${uiState.activeNotifications.size}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onReadNotifications,
                        border = BorderStroke(1.dp, SignalEmerald),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Read Alerts", color = SignalEmerald)
                    }
                    OutlinedButton(
                        onClick = onDismissNotifications,
                        border = BorderStroke(1.dp, DangerCrimson),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Clear Alerts", color = DangerCrimson)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onRunAccessibilityAction("read_screen") },
                        border = BorderStroke(1.dp, ArcCyan),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Read Screen", color = ArcCyan)
                    }
                    OutlinedButton(
                        onClick = { onRunAccessibilityAction("quick_settings") },
                        border = BorderStroke(1.dp, ArcCyan),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Quick Panel", color = ArcCyan)
                    }
                }
                if (uiState.lastScreenLines.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Last captured (${uiState.activeScreenPackage}): ${uiState.lastScreenLines.take(3).joinToString(" | ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Installed Apps Launcher Grid
        item {
            HudGlassCard(borderColor = HudBorderMuted) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.Apps, contentDescription = null, tint = ArcCyan)
                    Text(
                        text = "INSTALLED APPS (${uiState.installedApps.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = ArcCyan
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                if (uiState.installedApps.isEmpty()) {
                    Text(
                        text = "No launcher apps discovered.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        uiState.installedApps.take(18).forEach { app ->
                            AssistChip(
                                onClick = { onLaunchApp(app.label) },
                                label = {
                                    Text(
                                        text = app.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = HudGlassPanel,
                                    labelColor = TextPrimary
                                ),
                                border = BorderStroke(1.dp, HudBorderMuted)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    enabled: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    buttonLabel: String,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) SignalEmerald else MarsEmber
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Text(
                    text = if (enabled) "ACTIVE // $subtitle" else "DISABLED // $subtitle",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (enabled) SignalEmerald else TextSecondary
                )
            }
        }
        Spacer(modifier = Modifier.size(8.dp))
        OutlinedButton(
            onClick = onClick,
            border = BorderStroke(1.dp, if (enabled) SignalEmerald else ArcCyan),
            modifier = Modifier.testTag(testTag)
        ) {
            Text(
                text = buttonLabel,
                color = if (enabled) SignalEmerald else ArcCyan
            )
        }
    }
}
