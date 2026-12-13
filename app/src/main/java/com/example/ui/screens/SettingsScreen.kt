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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.JarvisSettings
import com.example.ui.components.HudGlassCard
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.DeepSpaceSurface
import com.example.ui.theme.HudBorderCyan
import com.example.ui.theme.HudBorderMuted
import com.example.ui.theme.MarsEmber
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.JarvisUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    uiState: JarvisUiState,
    onUpdateSettings: ((JarvisSettings) -> JarvisSettings) -> Unit,
    onToggleContinuous: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleFloatingOrb: () -> Unit,
    onReloadMemory: () -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
    onResetMemory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val settings = uiState.memory.settings
    var operatorDraft by remember(settings.operatorName) { mutableStateOf(settings.operatorName) }
    var wakeWordDraft by remember(settings.wakeWord) { mutableStateOf(settings.wakeWord) }
    var showResetDialog by remember { mutableStateOf(false) }
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("settings_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "SYSTEM SETTINGS",
                style = MaterialTheme.typography.headlineSmall,
                color = ArcCyan
            )
            Text(
                text = "UNIVERSAL ENGINE V2 & MEMORY PORTABILITY",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }

        // Operator & Wake Word Card
        item {
            HudGlassCard(borderColor = HudBorderCyan) {
                Text(
                    text = "IDENTITY & WAKE PROTOCOL",
                    style = MaterialTheme.typography.titleSmall,
                    color = ArcCyan
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = operatorDraft,
                    onValueChange = { operatorDraft = it },
                    label = { Text("Operator Callsign") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = wakeWordDraft,
                    onValueChange = { wakeWordDraft = it },
                    label = { Text("Wake Word (Default: jarvis)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        onUpdateSettings {
                            it.copy(
                                operatorName = operatorDraft.trim().ifBlank { "Commander" },
                                wakeWord = wakeWordDraft.trim().lowercase().ifBlank { "jarvis" }
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ArcCyan,
                        contentColor = ObsidianVoid
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save Identity & Wake Word")
                }
            }
        }

        // Speech & Listening Controls
        item {
            HudGlassCard(borderColor = HudBorderMuted) {
                Text(
                    text = "VOICE ENGINE",
                    style = MaterialTheme.typography.titleSmall,
                    color = MarsEmber
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Continuous Wake Listening", color = TextPrimary)
                        Text(
                            text = "Listen continuously for \"${settings.wakeWord}\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.continuousListening,
                        onCheckedChange = { onToggleContinuous() }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Mute Spoken Responses", color = TextPrimary)
                        Text(
                            text = "Silence text-to-speech replies",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.voiceMuted,
                        onCheckedChange = { onToggleMute() }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Speech Rate: ${String.format(Locale.US, "%.2fx", settings.speechRate)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
                Slider(
                    value = settings.speechRate,
                    onValueChange = { rate ->
                        onUpdateSettings { it.copy(speechRate = rate) }
                    },
                    valueRange = 0.7f..1.5f,
                    colors = SliderDefaults.colors(
                        thumbColor = ArcCyan,
                        activeTrackColor = ArcCyan
                    )
                )

                Text(
                    text = "Voice Pitch: ${String.format(Locale.US, "%.2f", settings.speechPitch)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
                Slider(
                    value = settings.speechPitch,
                    onValueChange = { pitch ->
                        onUpdateSettings { it.copy(speechPitch = pitch) }
                    },
                    valueRange = 0.7f..1.4f,
                    colors = SliderDefaults.colors(
                        thumbColor = MarsEmber,
                        activeTrackColor = MarsEmber
                    )
                )
            }
        }

        // Universal Engine v2 Safety Gate
        item {
            HudGlassCard(borderColor = HudBorderCyan) {
                Text(
                    text = "UNIVERSAL ENGINE SAFETY",
                    style = MaterialTheme.typography.titleSmall,
                    color = ArcCyan
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-confirm safe actions", color = TextPrimary)
                        Text(
                            text = "Run Open, Scroll, Like, Play, and Home automatically. Send, Post, Delete, Follow, and Pay always ask first.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.autoConfirmSafeActions,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(autoConfirmSafeActions = checked) }
                        },
                        modifier = Modifier.testTag("auto_confirm_safe_switch")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Floating Green Orb Overlay", color = TextPrimary)
                        Text(
                            text = if (uiState.overlayPermissionGranted) {
                                "Show draggable Green-to-Gold orb over all apps. Drag to edge or tap '-' to minimize."
                            } else {
                                "Requires Display Over Other Apps permission."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = uiState.floatingOrbActive && uiState.overlayPermissionGranted,
                        onCheckedChange = { onToggleFloatingOrb() },
                        modifier = Modifier.testTag("floating_orb_settings_switch")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto Message Alert", color = TextPrimary)
                        Text(
                            text = "Announce incoming WhatsApp, SMS, and social messages with reply suggestions.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.autoMessageAlert,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(autoMessageAlert = checked) }
                        },
                        modifier = Modifier.testTag("auto_message_alert_switch")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto Storage Scan", color = TextPrimary)
                        Text(
                            text = "Automatically check storage periodically when enabled. Default is OFF.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.autoStorageScan,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(autoStorageScan = checked) }
                        },
                        modifier = Modifier.testTag("auto_storage_scan_switch")
                    )
                }
            }
        }

        // Local jarvis_data.json Storage & Portability
        item {
            HudGlassCard(borderColor = SignalEmerald.copy(alpha = 0.45f)) {
                Text(
                    text = "LOCAL MEMORY ENGINE // jarvis_data.json",
                    style = MaterialTheme.typography.titleSmall,
                    color = SignalEmerald
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Status: ${if (uiState.storageMeta.exists) "ACTIVE" else "INITIALIZING"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = SignalEmerald
                )
                Text(
                    text = "Size: ${uiState.storageMeta.sizeBytes} bytes",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                if (uiState.storageMeta.lastUpdated > 0L) {
                    Text(
                        text = "Last Synced: ${dateFormat.format(Date(uiState.storageMeta.lastUpdated))}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
                Text(
                    text = "Nodes: ${uiState.memory.notes.size} notes • ${uiState.memory.tasks.size} tasks • ${uiState.memory.research.size} research • ${uiState.memory.conversations.size} logs",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextPrimary
                )

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onExportJson,
                        border = BorderStroke(1.dp, ArcCyan),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_json_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = null,
                            tint = ArcCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Export JSON", color = ArcCyan)
                    }
                    OutlinedButton(
                        onClick = onImportJson,
                        border = BorderStroke(1.dp, SignalEmerald),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("import_json_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Upload,
                            contentDescription = null,
                            tint = SignalEmerald,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Import JSON", color = SignalEmerald)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onReloadMemory,
                        border = BorderStroke(1.dp, HudBorderMuted),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Reload", color = TextSecondary)
                    }
                    OutlinedButton(
                        onClick = { showResetDialog = true },
                        border = BorderStroke(1.dp, DangerCrimson),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reset_memory_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteForever,
                            contentDescription = null,
                            tint = DangerCrimson,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Reset", color = DangerCrimson)
                    }
                }
            }
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = DeepSpaceSurface,
            titleContentColor = DangerCrimson,
            title = { Text("Reset jarvis_data.json?") },
            text = {
                Text(
                    "This deletes all saved notes, tasks, research logs, and command history from jarvis_data.json.",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onResetMemory()
                        showResetDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DangerCrimson,
                        contentColor = ObsidianVoid
                    )
                ) {
                    Text("Reset Memory")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}
