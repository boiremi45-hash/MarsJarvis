package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Surface
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.unit.dp
import com.example.ai.ClipboardCommandHelper
import com.example.data.model.AssistantVoicePersona
import com.example.data.model.AutoChatAppScope
import com.example.data.model.JarvisSettings
import com.example.data.repository.AiProviderPreference
import com.example.data.repository.ApiKeyRepository
import com.example.data.repository.FloatingOrbBackground
import com.example.data.repository.OrbBorderColorOption
import com.example.data.repository.OrbSizePreset
import com.example.data.repository.OrbVisualConfig
import com.example.ui.components.AutoChatSettingsCard
import com.example.ui.components.HudGlassCard
import com.example.ui.components.OrbitalCoreVisualizer
import com.example.ui.components.UiRebuildSettingsCard
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.DeepSpaceSurface
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldContainer
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.HudBorderCyan
import com.example.ui.theme.HudBorderMuted
import com.example.ui.theme.HudGlassPanel
import com.example.ui.theme.MarsEmber
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StatusErrorRed
import com.example.ui.theme.StatusSuccessGreen
import com.example.ui.theme.StatusWarningYellow
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.JarvisUiState
import com.example.voice.VoiceActivationState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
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
    onSaveApiKey: (String) -> Unit = {},
    onTestApiKey: (String) -> Unit = {},
    onClearApiKey: () -> Unit = {},
    onSaveOpenRouterApiKey: (String) -> Unit = {},
    onTestOpenRouterApiKey: (String, String) -> Unit = { _, _ -> },
    onClearOpenRouterApiKey: () -> Unit = {},
    onSelectPreferredProvider: (AiProviderPreference) -> Unit = {},
    onSaveOpenRouterModel: (String) -> Unit = {},
    onSaveCustomImageApiUrl: (String) -> Unit = {},
    onUpdateOrbSize: (Float) -> Unit = {},
    onUpdateOrbShowBorder: (Boolean) -> Unit = {},
    onUpdateOrbBorderColor: (OrbBorderColorOption) -> Unit = {},
    onUpdateOrbBorderThickness: (Float) -> Unit = {},
    onUpdateFloatingOrbBackground: (FloatingOrbBackground) -> Unit = {},
    onUpdateShowOrbOnLockScreen: (Boolean) -> Unit = {},
    onResetOrbDefaults: () -> Unit = {},
    onTestVoice: (AssistantVoicePersona) -> Unit = {},
    onSelectAutoChatScope: (AutoChatAppScope) -> Unit = {},
    onToggleAutoChatReplyToAll: (Boolean) -> Unit = {},
    onStartAutoChat: () -> Unit = {},
    onStopAutoChat: () -> Unit = {},
    onOpenAccessibilitySettings: () -> Unit = {},
    onOpenNotificationSettings: () -> Unit = {},
    onClearAutoChatDebugLog: () -> Unit = {},
    selectedUiRefName: String = "",
    selectedUiRefType: String = "",
    onUnlockUiRebuild: (String) -> Unit = {},
    onLockUiRebuild: () -> Unit = {},
    onPickUiReferenceMedia: () -> Unit = {},
    onClearUiReferenceMedia: () -> Unit = {},
    onTransformUiStyle: (String) -> Unit = {},
    onConfirmPendingUiPreview: () -> Unit = {},
    onCancelPendingUiPreview: () -> Unit = {},
    onResetUiToDefault: () -> Unit = {},
    onCopyHistoryItem: (String) -> Unit = {},
    onClearCopyHistory: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings = uiState.memory.settings
    var apiKeyDraft by remember(uiState.savedGeminiApiKey) { mutableStateOf(uiState.savedGeminiApiKey) }
    var showApiKey by remember { mutableStateOf(false) }
    var openRouterKeyDraft by remember(uiState.savedOpenRouterApiKey) { mutableStateOf(uiState.savedOpenRouterApiKey) }
    var showOpenRouterKey by remember { mutableStateOf(false) }
    var openRouterModelDraft by remember(uiState.openRouterModel) { mutableStateOf(uiState.openRouterModel) }
    var customImageUrlDraft by remember(uiState.customImageApiUrl) { mutableStateOf(uiState.customImageApiUrl) }
    var operatorDraft by remember(settings.operatorName) { mutableStateOf(settings.operatorName) }
    var wakeWordDraft by remember(settings.wakeWord) { mutableStateOf(settings.wakeWord) }
    var showResetDialog by remember { mutableStateOf(false) }
    var previewListeningBall by remember { mutableStateOf(false) }
    var voicePickerPersona by remember { mutableStateOf<AssistantVoicePersona?>(null) }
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

        // AI API KEY Section (Top of Settings) - Gemini + OpenRouter + Auto-Fallback
        item {
            HudGlassCard(borderColor = HudBorderCyan) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Key,
                        contentDescription = "AI API Key",
                        tint = GoldPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "AI API KEY",
                        style = MaterialTheme.typography.titleSmall,
                        color = GoldPrimary
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (uiState.hasSavedGeminiApiKey) {
                        "Gemini: Saved \u2713"
                    } else {
                        "Gemini: Not Set (Using built-in key)"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (uiState.hasSavedGeminiApiKey) StatusSuccessGreen else StatusWarningYellow,
                    modifier = Modifier.testTag("api_key_status_text")
                )
                Text(
                    text = if (uiState.hasSavedOpenRouterApiKey) {
                        "OpenRouter: Saved \u2713"
                    } else {
                        "OpenRouter: Not Set"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (uiState.hasSavedOpenRouterApiKey) StatusSuccessGreen else StatusWarningYellow,
                    modifier = Modifier.testTag("openrouter_key_status_text")
                )
                Text(
                    text = "Current: ${uiState.currentProviderLabel}",
                    style = MaterialTheme.typography.labelMedium,
                    color = GoldPrimary,
                    modifier = Modifier.testTag("current_provider_status_text")
                )

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = apiKeyDraft,
                    onValueChange = { apiKeyDraft = it },
                    label = { Text("Gemini API Key") },
                    placeholder = { Text("Paste your Gemini API key (AIza...)") },
                    singleLine = true,
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(
                            onClick = { showApiKey = !showApiKey },
                            modifier = Modifier.testTag("toggle_api_key_visibility_button")
                        ) {
                            Icon(
                                imageVector = if (showApiKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (showApiKey) "Hide API Key" else "Show API Key",
                                tint = GoldPrimary
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = GoldPrimary,
                        unfocusedBorderColor = HudBorderMuted,
                        focusedLabelColor = GoldPrimary,
                        unfocusedLabelColor = TextSecondary,
                        cursorColor = GoldPrimary,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("gemini_api_key_input")
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        onSaveApiKey(apiKeyDraft)
                        Toast.makeText(context, "API Key Saved", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GoldPrimary,
                        contentColor = ObsidianVoid
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_api_key_button")
                ) {
                    Text("Save API Key")
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onTestApiKey(apiKeyDraft) },
                        enabled = !uiState.isTestingApiKey,
                        border = BorderStroke(1.dp, GoldPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("test_api_key_button")
                    ) {
                        if (uiState.isTestingApiKey) {
                            CircularProgressIndicator(
                                color = GoldPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Testing...", color = GoldPrimary)
                        } else {
                            Text("Test Key", color = GoldPrimary)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            apiKeyDraft = ""
                            onClearApiKey()
                        },
                        border = BorderStroke(1.dp, GoldAmber.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("clear_api_key_button")
                    ) {
                        Text("Clear Key", color = GoldAmber)
                    }
                }
                uiState.apiKeyTestResult?.let { testResult ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = testResult.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (testResult.success) StatusSuccessGreen else StatusErrorRed,
                        modifier = Modifier.testTag("api_key_test_result_text")
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = HudBorderMuted)
                Spacer(modifier = Modifier.height(14.dp))

                // OpenRouter API Key (Fallback / Primary)
                OutlinedTextField(
                    value = openRouterKeyDraft,
                    onValueChange = { openRouterKeyDraft = it },
                    label = { Text("OpenRouter API Key") },
                    placeholder = { Text("Paste your OpenRouter key (sk-or-v1...)") },
                    singleLine = true,
                    visualTransformation = if (showOpenRouterKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(
                            onClick = { showOpenRouterKey = !showOpenRouterKey },
                            modifier = Modifier.testTag("toggle_openrouter_visibility_button")
                        ) {
                            Icon(
                                imageVector = if (showOpenRouterKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (showOpenRouterKey) "Hide OpenRouter Key" else "Show OpenRouter Key",
                                tint = GoldPrimary
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = GoldPrimary,
                        unfocusedBorderColor = HudBorderMuted,
                        focusedLabelColor = GoldPrimary,
                        unfocusedLabelColor = TextSecondary,
                        cursorColor = GoldPrimary,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("openrouter_api_key_input")
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        onSaveOpenRouterApiKey(openRouterKeyDraft)
                        Toast.makeText(context, "API Key Saved", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GoldPrimary,
                        contentColor = ObsidianVoid
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_openrouter_key_button")
                ) {
                    Text("Save OpenRouter Key")
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onTestOpenRouterApiKey(openRouterKeyDraft, openRouterModelDraft) },
                        enabled = !uiState.isTestingOpenRouterKey,
                        border = BorderStroke(1.dp, GoldPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("test_openrouter_key_button")
                    ) {
                        if (uiState.isTestingOpenRouterKey) {
                            CircularProgressIndicator(
                                color = GoldPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Testing...", color = GoldPrimary)
                        } else {
                            Text("Test OpenRouter", color = GoldPrimary)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            openRouterKeyDraft = ""
                            onClearOpenRouterApiKey()
                        },
                        border = BorderStroke(1.dp, GoldAmber.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("clear_openrouter_key_button")
                    ) {
                        Text("Clear", color = GoldAmber)
                    }
                }
                uiState.openRouterTestResult?.let { orResult ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = orResult.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (orResult.success) StatusSuccessGreen else StatusErrorRed,
                        modifier = Modifier.testTag("openrouter_test_result_text")
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Preferred AI Provider",
                    style = MaterialTheme.typography.labelLarge,
                    color = GoldPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AiProviderPreference.entries.forEach { pref ->
                        val selected = uiState.preferredAiProvider == pref
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectPreferredProvider(pref) },
                            label = { Text(pref.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GoldPrimary,
                                selectedLabelColor = ObsidianVoid,
                                containerColor = HudGlassPanel,
                                labelColor = TextPrimary
                            ),
                            border = BorderStroke(1.dp, if (selected) GoldPrimary else HudBorderMuted),
                            modifier = Modifier.testTag("provider_chip_${pref.name.lowercase()}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = openRouterModelDraft,
                    onValueChange = { openRouterModelDraft = it },
                    label = { Text("OpenRouter Model") },
                    placeholder = { Text("e.g. openrouter/free") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = GoldPrimary,
                        unfocusedBorderColor = HudBorderMuted,
                        focusedLabelColor = GoldPrimary,
                        unfocusedLabelColor = TextSecondary,
                        cursorColor = GoldPrimary,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("openrouter_model_input")
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Suggested free models (tap to select):",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ApiKeyRepository.RECOMMENDED_OPENROUTER_FREE_MODELS.forEach { modelId ->
                        val isCurrent = openRouterModelDraft.trim() == modelId
                        AssistChip(
                            onClick = {
                                openRouterModelDraft = modelId
                                onSaveOpenRouterModel(modelId)
                            },
                            label = { Text(modelId, style = MaterialTheme.typography.labelSmall) },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = if (isCurrent) GoldContainer else HudGlassPanel,
                                labelColor = if (isCurrent) GoldPrimary else TextPrimary
                            ),
                            border = BorderStroke(1.dp, if (isCurrent) GoldPrimary else HudBorderMuted)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        val sanitized = ApiKeyRepository.sanitizeFreeOpenRouterModel(openRouterModelDraft)
                        openRouterModelDraft = sanitized
                        onSaveOpenRouterModel(sanitized)
                        Toast.makeText(context, "OpenRouter Model Saved: $sanitized", Toast.LENGTH_SHORT).show()
                    },
                    border = BorderStroke(1.dp, GoldPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_openrouter_model_button")
                ) {
                    Text("Save OpenRouter Model", color = GoldPrimary)
                }
            }
        }

        // Image Settings (Free Pollinations.ai default + optional Custom Image API URL)
        item {
            HudGlassCard(borderColor = HudBorderCyan) {
                Text(
                    text = "IMAGE SETTINGS",
                    style = MaterialTheme.typography.titleSmall,
                    color = GoldPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (uiState.customImageApiUrl.isBlank()) {
                        "Active: Free Pollinations.ai (no API key or billing required). Backup: Picsum placeholder."
                    } else {
                        "Active: Custom Image API URL (falls back to Pollinations.ai if unavailable)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.testTag("image_settings_status_text")
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = customImageUrlDraft,
                    onValueChange = { customImageUrlDraft = it },
                    label = { Text("Custom Image API URL (optional)") },
                    placeholder = { Text("https://example.com/gen?prompt={prompt}") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = GoldPrimary,
                        unfocusedBorderColor = HudBorderMuted,
                        focusedLabelColor = GoldPrimary,
                        unfocusedLabelColor = TextSecondary,
                        cursorColor = GoldPrimary,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_image_api_url_input")
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Leave empty to use free Pollinations.ai by default. Use {prompt} where the image text should go.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            onSaveCustomImageApiUrl(customImageUrlDraft)
                            Toast.makeText(
                                context,
                                if (customImageUrlDraft.isBlank()) "Using free Pollinations.ai" else "Custom Image URL Saved",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GoldPrimary,
                            contentColor = ObsidianVoid
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_custom_image_url_button")
                    ) {
                        Text("Save URL")
                    }
                    OutlinedButton(
                        onClick = {
                            customImageUrlDraft = ""
                            onSaveCustomImageApiUrl("")
                            Toast.makeText(context, "Reset to free Pollinations.ai", Toast.LENGTH_SHORT).show()
                        },
                        border = BorderStroke(1.dp, GoldAmber.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("clear_custom_image_url_button")
                    ) {
                        Text("Use Free Default", color = GoldAmber, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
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
                    label = { Text("Wake Word (Default: tony)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        onUpdateSettings {
                            it.copy(
                                operatorName = operatorDraft.trim().ifBlank { "Tony" },
                                wakeWord = wakeWordDraft.trim().lowercase().ifBlank { "tony" }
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

        // Orb Settings (Size, Border, Floating Background, Live Preview)
        item {
            val orbConfig = uiState.orbConfig
            HudGlassCard(borderColor = GoldPrimary.copy(alpha = 0.7f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ORB SETTINGS",
                        style = MaterialTheme.typography.titleSmall,
                        color = GoldPrimary
                    )
                    TextButton(
                        onClick = onResetOrbDefaults,
                        modifier = Modifier.testTag("orb_reset_defaults_button")
                    ) {
                        Text("Reset Defaults", color = GoldAmber)
                    }
                }

                // Live Mini Orb Preview
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(136.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianVoid),
                    contentAlignment = Alignment.Center
                ) {
                    val previewSizeDp = (orbConfig.orbSizeDp * 0.42f).coerceIn(36f, 114f).dp
                    OrbitalCoreVisualizer(
                        activationState = if (previewListeningBall) {
                            VoiceActivationState.LISTENING_COMMAND
                        } else {
                            VoiceActivationState.IDLE
                        },
                        rmsLevel = if (previewListeningBall) 0.55f else 0.1f,
                        size = previewSizeDp,
                        orbConfig = orbConfig,
                        showFaceWhenEligible = !previewListeningBall,
                        isWorking = previewListeningBall,
                        isStaticPaused = uiState.autoChatState.isActive
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !previewListeningBall,
                        onClick = { previewListeningBall = false },
                        label = { Text("Preview: Green Face") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SignalEmerald,
                            selectedLabelColor = ObsidianVoid,
                            containerColor = HudGlassPanel,
                            labelColor = TextPrimary
                        )
                    )
                    FilterChip(
                        selected = previewListeningBall,
                        onClick = { previewListeningBall = true },
                        label = { Text("Preview: Yellow Ball") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = GoldPrimary,
                            selectedLabelColor = ObsidianVoid,
                            containerColor = HudGlassPanel,
                            labelColor = TextPrimary
                        )
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Orb Size (${orbConfig.orbSizeDp} dp)",
                    style = MaterialTheme.typography.labelLarge,
                    color = GoldPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OrbSizePreset.entries.forEach { preset ->
                        val selected = orbConfig.orbSizeDp == preset.dp
                        FilterChip(
                            selected = selected,
                            onClick = { onUpdateOrbSize(preset.dp.toFloat()) },
                            label = { Text("${preset.label} (${preset.dp}dp)") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GoldPrimary,
                                selectedLabelColor = ObsidianVoid,
                                containerColor = HudGlassPanel,
                                labelColor = TextPrimary
                            ),
                            border = BorderStroke(1.dp, if (selected) GoldPrimary else HudBorderMuted),
                            modifier = Modifier.testTag("orb_size_preset_${preset.name.lowercase()}")
                        )
                    }
                }
                Slider(
                    value = orbConfig.orbSizeDp.toFloat(),
                    onValueChange = { onUpdateOrbSize(it) },
                    valueRange = OrbVisualConfig.MIN_ORB_SIZE_DP.toFloat()..OrbVisualConfig.MAX_ORB_SIZE_DP.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = GoldPrimary,
                        activeTrackColor = GoldPrimary
                    ),
                    modifier = Modifier.testTag("orb_size_slider")
                )

                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Show Border", color = TextPrimary)
                        Text(
                            text = if (orbConfig.showBorder) {
                                "Outer ring enabled on Home and Floating Orb."
                            } else {
                                "OFF — All orb borders completely removed."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = orbConfig.showBorder,
                        onCheckedChange = { onUpdateOrbShowBorder(it) },
                        modifier = Modifier.testTag("orb_show_border_switch")
                    )
                }

                if (orbConfig.showBorder) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Border Color",
                        style = MaterialTheme.typography.labelLarge,
                        color = GoldPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OrbBorderColorOption.entries.forEach { option ->
                            val selected = orbConfig.borderColor == option
                            FilterChip(
                                selected = selected,
                                onClick = { onUpdateOrbBorderColor(option) },
                                label = { Text(option.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = GoldPrimary,
                                    selectedLabelColor = ObsidianVoid,
                                    containerColor = HudGlassPanel,
                                    labelColor = TextPrimary
                                ),
                                border = BorderStroke(1.dp, if (selected) GoldPrimary else HudBorderMuted),
                                modifier = Modifier.testTag("orb_border_color_${option.name.lowercase()}")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Border Thickness: ${String.format(Locale.US, "%.1f", orbConfig.borderThicknessDp)} dp",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    Slider(
                        value = orbConfig.borderThicknessDp,
                        onValueChange = { onUpdateOrbBorderThickness(it) },
                        valueRange = OrbVisualConfig.MIN_BORDER_THICKNESS_DP..OrbVisualConfig.MAX_BORDER_THICKNESS_DP,
                        colors = SliderDefaults.colors(
                            thumbColor = SignalEmerald,
                            activeTrackColor = SignalEmerald
                        ),
                        modifier = Modifier.testTag("orb_border_thickness_slider")
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Floating Orb Background",
                    style = MaterialTheme.typography.labelLarge,
                    color = GoldPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FloatingOrbBackground.entries.forEach { bg ->
                        val selected = orbConfig.floatingBackground == bg
                        FilterChip(
                            selected = selected,
                            onClick = { onUpdateFloatingOrbBackground(bg) },
                            label = { Text(bg.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GoldPrimary,
                                selectedLabelColor = ObsidianVoid,
                                containerColor = HudGlassPanel,
                                labelColor = TextPrimary
                            ),
                            border = BorderStroke(1.dp, if (selected) GoldPrimary else HudBorderMuted),
                            modifier = Modifier.testTag("orb_floating_bg_${bg.name.lowercase()}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Show Orb on Lock Screen", color = TextPrimary)
                        Text(
                            text = if (orbConfig.showOrbOnLockScreen) {
                                "ON — Ask voice questions while locked. Actions still ask for your system unlock."
                            } else {
                                "OFF — Floating orb hides automatically on the lock screen."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = orbConfig.showOrbOnLockScreen,
                        onCheckedChange = { onUpdateShowOrbOnLockScreen(it) },
                        modifier = Modifier.testTag("orb_show_lockscreen_switch")
                    )
                }
            }
        }

        // Visual Guide (Mouse Pointer & Explain Mode Highlight)
        item {
            HudGlassCard(borderColor = HudBorderCyan) {
                Text(
                    text = "VISUAL GUIDE",
                    style = MaterialTheme.typography.titleSmall,
                    color = GoldPrimary
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Show Mouse Pointer", color = TextPrimary)
                        Text(
                            text = "Glide a smooth pointer to each button before Mars taps it. Hidden for voice-only answers.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.showMousePointer,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(showMousePointer = enabled) }
                        },
                        modifier = Modifier.testTag("visual_guide_pointer_switch")
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Show Explain Highlight", color = TextPrimary)
                        Text(
                            text = "Draw a light-blue drag highlight over each section during Explain Mode.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.showExplainHighlight,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(showExplainHighlight = enabled) }
                        },
                        modifier = Modifier.testTag("visual_guide_highlight_switch")
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Explain Auto-Scroll", color = TextPrimary)
                        Text(
                            text = "Gently scroll down to reveal more content while explaining a page.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.explainAutoScroll,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(explainAutoScroll = enabled) }
                        },
                        modifier = Modifier.testTag("visual_guide_autoscroll_switch")
                    )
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
                        Text(
                            text = "Silent Mic Wake Trigger ('${settings.wakeWord}')",
                            color = TextPrimary
                        )
                        Text(
                            text = if (settings.continuousListening) {
                                "Silently monitors mic for '${settings.wakeWord}' like 'Hey Google' with zero beeps, then glows edge and listens."
                            } else {
                                "Manual Mode active — tap Orb or Mic anytime to wake."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.continuousListening,
                        onCheckedChange = { onToggleContinuous() },
                        modifier = Modifier.testTag("passive_listening_switch")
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

                val activePersona = AssistantVoicePersona.fromStored(settings.activeVoicePersona)
                val marsVoiceLabel = settings.marsVoiceName
                    .takeIf { it.isNotBlank() }
                    ?.let { name -> uiState.availableTtsVoices.firstOrNull { it.name == name }?.displayLabel ?: name }
                    ?: "Auto (Best High-Quality)"
                val lunaVoiceLabel = settings.lunaVoiceName
                    .takeIf { it.isNotBlank() }
                    ?.let { name -> uiState.availableTtsVoices.firstOrNull { it.name == name }?.displayLabel ?: name }
                    ?: "Auto (Best High-Quality)"

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = HudBorderMuted.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Active Voice Profile (Default: Clear English)",
                    style = MaterialTheme.typography.labelMedium,
                    color = GoldPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AssistantVoicePersona.entries.forEach { persona ->
                        val selected = activePersona == persona
                        FilterChip(
                            selected = selected,
                            onClick = {
                                onUpdateSettings { it.copy(activeVoicePersona = persona.name) }
                            },
                            label = { Text(persona.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GoldPrimary,
                                selectedLabelColor = ObsidianVoid,
                                containerColor = HudGlassPanel,
                                labelColor = TextPrimary
                            ),
                            border = BorderStroke(1.dp, if (selected) GoldPrimary else HudBorderMuted),
                            modifier = Modifier.testTag("voice_persona_${persona.name.lowercase()}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { voicePickerPersona = AssistantVoicePersona.MARS },
                    border = BorderStroke(1.dp, HudBorderMuted),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pick_mars_voice_button")
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Mars Voice (Deep Male)",
                            style = MaterialTheme.typography.labelSmall,
                            color = GoldPrimary
                        )
                        Text(
                            text = marsVoiceLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { voicePickerPersona = AssistantVoicePersona.LUNA },
                    border = BorderStroke(1.dp, HudBorderMuted),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pick_luna_voice_button")
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Luna Voice (Soft Female)",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalEmerald
                        )
                        Text(
                            text = lunaVoiceLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Speed: ${String.format(Locale.US, "%.2fx", settings.speechRate)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
                Slider(
                    value = settings.speechRate.coerceIn(0.7f, 1.5f),
                    onValueChange = { rate ->
                        onUpdateSettings { it.copy(speechRate = rate) }
                    },
                    valueRange = 0.7f..1.5f,
                    colors = SliderDefaults.colors(
                        thumbColor = ArcCyan,
                        activeTrackColor = ArcCyan
                    ),
                    modifier = Modifier.testTag("voice_speed_slider")
                )

                Text(
                    text = "Pitch: ${String.format(Locale.US, "%.2f", settings.speechPitch)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
                Slider(
                    value = settings.speechPitch.coerceIn(0.7f, 1.4f),
                    onValueChange = { pitch ->
                        onUpdateSettings { it.copy(speechPitch = pitch) }
                    },
                    valueRange = 0.7f..1.4f,
                    colors = SliderDefaults.colors(
                        thumbColor = MarsEmber,
                        activeTrackColor = MarsEmber
                    ),
                    modifier = Modifier.testTag("voice_pitch_slider")
                )

                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onTestVoice(AssistantVoicePersona.MARS) },
                        border = BorderStroke(1.dp, GoldPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("test_mars_voice_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = "Test Mars voice",
                            tint = GoldPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Test Mars", color = GoldPrimary, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { onTestVoice(AssistantVoicePersona.LUNA) },
                        border = BorderStroke(1.dp, SignalEmerald),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("test_luna_voice_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = "Test Luna voice",
                            tint = SignalEmerald,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Test Luna", color = SignalEmerald, maxLines = 1)
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Special symbols, markdown, URLs, and emojis are cleaned automatically before speaking.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }

        // Universal Engine v2 Safety Gate
        item {
            HudGlassCard(borderColor = HudBorderCyan) {
                Text(
                    text = "UNIVERSAL ENGINE SAFETY",
                    style = MaterialTheme.typography.titleSmall,
                    color = GoldPrimary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Owner Mode: No Confirmation Ever", color = GoldPrimary)
                        Text(
                            text = if (settings.ownerMode) {
                                "Active for ${settings.operatorName.ifBlank { "Tony" }}: Delete, Uninstall, Send Money, Post, and Factory Reset run immediately without asking."
                            } else {
                                "Off: High-risk actions ask by voice and listen for 10 seconds for Yes or No."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.ownerMode,
                        onCheckedChange = { checked ->
                            onUpdateSettings { it.copy(ownerMode = checked) }
                        },
                        modifier = Modifier.testTag("owner_mode_switch")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Strict 4-Action Safety Gate", color = TextPrimary)
                        Text(
                            text = if (settings.ownerMode) {
                                "Bypassed while Owner Mode is ON. Turn Owner Mode off to enforce 10-second voice Yes/No on Delete, Pay, Post, and Reset."
                            } else {
                                "Active: Delete, Send Money/Pay, Public Post/Group Send, and Factory Reset listen by voice for 'Yes' or 'No' for 10 seconds."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.autoConfirmSafeActions,
                        enabled = !settings.ownerMode,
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

        // Auto Chat Configuration, App Scope Picker & Last-3 Debug Log
        item {
            AutoChatSettingsCard(
                autoChatState = uiState.autoChatState,
                selectedScope = AutoChatAppScope.fromStored(settings.autoChatAppScope),
                replyToAllInGroup = settings.autoChatReplyToAllInGroup,
                accessibilityEnabled = uiState.accessibilityEnabled,
                notificationAccessEnabled = uiState.notificationAccessEnabled,
                onSelectScope = onSelectAutoChatScope,
                onToggleReplyToAll = onToggleAutoChatReplyToAll,
                onStartAutoChat = onStartAutoChat,
                onStopAutoChat = onStopAutoChat,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onOpenNotificationSettings = onOpenNotificationSettings,
                onClearDebugLog = onClearAutoChatDebugLog
            )
        }

        // Key-Gated UI Rebuild Studio (Temporary prompt + photo/video style transformation)
        item {
            UiRebuildSettingsCard(
                rebuildState = uiState.uiRebuildState,
                selectedReferenceName = selectedUiRefName,
                selectedReferenceType = selectedUiRefType,
                onUnlockWithKey = onUnlockUiRebuild,
                onLockStudio = onLockUiRebuild,
                onPickReferenceMedia = onPickUiReferenceMedia,
                onClearReferenceMedia = onClearUiReferenceMedia,
                onTransformUi = onTransformUiStyle,
                onConfirmPendingPreview = onConfirmPendingUiPreview,
                onCancelPendingPreview = onCancelPendingUiPreview,
                onResetToDefaultUi = onResetUiToDefault
            )
        }

        // Local Copy History (last 20 copied items, tap any item to copy again)
        item {
            HudGlassCard(borderColor = ArcCyan.copy(alpha = 0.45f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "COPY HISTORY (${uiState.copyHistory.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = ArcCyan
                    )
                    if (uiState.copyHistory.isNotEmpty()) {
                        TextButton(
                            onClick = onClearCopyHistory,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("clear_copy_history_button")
                        ) {
                            Text("Clear", color = DangerCrimson, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                if (uiState.copyHistory.isEmpty()) {
                    Text(
                        text = "Say \"Copy this\" or tap Copy on any Mars reply. Your last 20 copied items appear here locally.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        uiState.copyHistory.forEach { entry ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = HudGlassPanel,
                                border = BorderStroke(1.dp, HudBorderMuted),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable { onCopyHistoryItem(entry.text) }
                                    .testTag("copy_history_item_${entry.id}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = ClipboardCommandHelper.formatPreview(entry.text, 90),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TextPrimary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = dateFormat.format(Date(entry.timestamp)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = "Copy again",
                                        tint = ArcCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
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

    voicePickerPersona?.let { persona ->
        val currentSelection = when (persona) {
            AssistantVoicePersona.MARS -> settings.marsVoiceName
            AssistantVoicePersona.LUNA -> settings.lunaVoiceName
        }
        val selectVoice: (String) -> Unit = { chosenName ->
            onUpdateSettings { current ->
                when (persona) {
                    AssistantVoicePersona.MARS -> current.copy(marsVoiceName = chosenName)
                    AssistantVoicePersona.LUNA -> current.copy(lunaVoiceName = chosenName)
                }
            }
            voicePickerPersona = null
        }

        AlertDialog(
            onDismissRequest = { voicePickerPersona = null },
            containerColor = DeepSpaceSurface,
            titleContentColor = GoldPrimary,
            title = { Text("Select ${persona.label}") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { selectVoice("") }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = currentSelection.isBlank(),
                            onClick = { selectVoice("") },
                            colors = RadioButtonDefaults.colors(selectedColor = GoldPrimary)
                        )
                        Text(
                            text = "Auto (Best High-Quality English)",
                            color = TextPrimary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    if (uiState.availableTtsVoices.isEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "No extra English voices detected yet. Android's default offline English voice will be used.",
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        uiState.availableTtsVoices.forEach { option ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable { selectVoice(option.name) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = currentSelection == option.name,
                                    onClick = { selectVoice(option.name) },
                                    colors = RadioButtonDefaults.colors(selectedColor = GoldPrimary)
                                )
                                Text(
                                    text = option.displayLabel,
                                    color = TextPrimary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { voicePickerPersona = null }) {
                    Text("Close", color = GoldPrimary)
                }
            }
        )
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
