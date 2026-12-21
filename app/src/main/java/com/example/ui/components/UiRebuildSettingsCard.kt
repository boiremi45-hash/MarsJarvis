package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalMarsUiStyle
import com.example.ui.theme.UiRebuildState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UiRebuildSettingsCard(
    rebuildState: UiRebuildState,
    selectedReferenceName: String,
    selectedReferenceType: String,
    onUnlockWithKey: (String) -> Unit,
    onLockStudio: () -> Unit,
    onPickReferenceMedia: () -> Unit,
    onClearReferenceMedia: () -> Unit,
    onTransformUi: (String) -> Unit,
    onConfirmPendingPreview: () -> Unit,
    onCancelPendingPreview: () -> Unit,
    onResetToDefaultUi: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = LocalMarsUiStyle.current
    val primary = style.primaryColor
    val onPrimary = style.onPrimaryColor
    val accent = style.accentColor
    val textPrimary = style.textPrimaryColor
    val textSecondary = style.textSecondaryColor
    val border = style.borderColor

    var keyDraft by rememberSaveable { mutableStateOf("") }
    var promptDraft by rememberSaveable { mutableStateOf(rebuildState.lastPromptUsed) }

    HudGlassCard(
        borderColor = if (rebuildState.isUnlocked) accent.copy(alpha = 0.75f) else border,
        modifier = modifier.testTag("settings_ui_rebuild_card")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (rebuildState.isUnlocked) Icons.Filled.AutoAwesome else Icons.Filled.Lock,
                        contentDescription = null,
                        tint = if (rebuildState.isUnlocked) accent else primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "UI REBUILD STUDIO",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (rebuildState.isUnlocked) accent else primary
                    )
                }
                if (rebuildState.isUnlocked) {
                    TextButton(
                        onClick = onLockStudio,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("ui_rebuild_lock_button")
                    ) {
                        Text("Lock", color = textSecondary)
                    }
                }
            }

            if (!rebuildState.isUnlocked) {
                Text(
                    text = "Transform Mars Jarvis's interface using built-in app templates or a local photo/video reference.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = textSecondary
                )

                OutlinedTextField(
                    value = keyDraft,
                    onValueChange = { keyDraft = it },
                    label = { Text("Enter Access Key") },
                    placeholder = { Text("Access key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = primary,
                        unfocusedBorderColor = border,
                        focusedTextColor = textPrimary,
                        unfocusedTextColor = textPrimary,
                        cursorColor = primary,
                        focusedLabelColor = primary,
                        unfocusedLabelColor = textSecondary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ui_rebuild_key_input")
                )

                if (!rebuildState.unlockError.isNullOrBlank()) {
                    Text(
                        text = rebuildState.unlockError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Button(
                    onClick = {
                        onUnlockWithKey(keyDraft)
                        keyDraft = ""
                    },
                    enabled = keyDraft.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primary,
                        contentColor = onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("ui_rebuild_unlock_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Unlock UI Rebuild Studio")
                }

                Text(
                    text = "You can get the key from the owner of the app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = textSecondary
                )
            } else {
                Text(
                    text = "Built-in offline app templates: ChatGPT, Gemini, TikTok, WhatsApp, WhatsApp Dark, Spotify, Facebook, Instagram — or upload a photo/video screenshot to scan locally on your device and preview before applying.",
                    style = MaterialTheme.typography.bodySmall,
                    color = textSecondary
                )

                // Quick offline template chips
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("ChatGPT", "Gemini", "TikTok", "WhatsApp Dark", "Spotify", "Facebook").forEach { preset ->
                        Surface(
                            onClick = {
                                promptDraft = preset
                                onTransformUi(preset)
                            },
                            shape = RoundedCornerShape(50),
                            color = style.cardElevatedColor,
                            border = BorderStroke(1.dp, border.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("ui_preset_${preset.lowercase().replace(" ", "_")}")
                        ) {
                            Text(
                                text = preset,
                                style = MaterialTheme.typography.labelSmall,
                                color = textPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = promptDraft,
                    onValueChange = { promptDraft = it },
                    label = { Text("App Template Name") },
                    placeholder = { Text("e.g., Copy ChatGPT, WhatsApp dark, TikTok, Spotify") },
                    minLines = 2,
                    maxLines = 3,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = primary,
                        unfocusedBorderColor = border,
                        focusedTextColor = textPrimary,
                        unfocusedTextColor = textPrimary,
                        cursorColor = primary,
                        focusedLabelColor = primary,
                        unfocusedLabelColor = textSecondary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ui_rebuild_prompt_input")
                )

                OutlinedButton(
                    onClick = onPickReferenceMedia,
                    border = BorderStroke(1.dp, border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("ui_rebuild_pick_media_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.PermMedia,
                        contentDescription = null,
                        tint = primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (selectedReferenceName.isBlank()) {
                            "Upload Screenshot or Video (Local Scan)"
                        } else {
                            "Change Reference ($selectedReferenceType)"
                        },
                        color = textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                AnimatedVisibility(visible = selectedReferenceName.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = style.cardElevatedColor,
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "$selectedReferenceType Reference (100% Local)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent
                                )
                                Text(
                                    text = selectedReferenceName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = onClearReferenceMedia,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Remove reference",
                                    tint = textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // Local Photo/Video Confirmation Preview Card
                val preview = rebuildState.pendingPreview
                AnimatedVisibility(visible = preview != null) {
                    if (preview != null) {
                        val previewImg = remember(preview.previewBitmap) {
                            preview.previewBitmap?.takeIf { !it.isRecycled }?.asImageBitmap()
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = style.cardElevatedColor,
                            border = BorderStroke(1.5.dp, accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ui_rebuild_preview_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "LOCAL SCAN PREVIEW",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = accent
                                )
                                if (previewImg != null) {
                                    Image(
                                        bitmap = previewImg,
                                        contentDescription = "Reference preview frame",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(140.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(
                                                width = if (preview.hasOuterBorder) 2.5.dp else 1.dp,
                                                color = if (preview.hasOuterBorder) preview.style.accentColor else border,
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                    )
                                }
                                Text(
                                    text = preview.summaryText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = textPrimary
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    preview.detectedColorHexes.forEach { hex ->
                                        val swatch = remember(hex) {
                                            com.example.ui.theme.CustomUiStyle.parseHexColor(hex, primary)
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(swatch)
                                                .border(1.dp, border, CircleShape)
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = onCancelPendingPreview,
                                        border = BorderStroke(1.dp, border),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("ui_rebuild_preview_cancel_button")
                                    ) {
                                        Text("Cancel", color = textPrimary)
                                    }
                                    Button(
                                        onClick = onConfirmPendingPreview,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = primary,
                                            contentColor = onPrimary
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .testTag("ui_rebuild_preview_apply_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Yes, Apply")
                                    }
                                }
                            }
                        }
                    }
                }

                if (!rebuildState.rebuildError.isNullOrBlank()) {
                    Text(
                        text = rebuildState.rebuildError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("ui_rebuild_error_text")
                    )
                }

                Button(
                    onClick = { onTransformUi(promptDraft) },
                    enabled = !rebuildState.isTransforming && (promptDraft.isNotBlank() || selectedReferenceName.isNotBlank()),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primary,
                        contentColor = onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("ui_rebuild_transform_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        when {
                            rebuildState.isTransforming -> rebuildState.transformStatus.ifBlank { "Applying..." }
                            selectedReferenceName.isNotBlank() -> "Scan Reference Locally"
                            else -> "Transform Mars Jarvis UI"
                        }
                    )
                }

                val activeStyle = rebuildState.activeCustomStyle
                if (activeStyle != null && activeStyle.isCustomActive) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = style.cardElevatedColor,
                        border = BorderStroke(1.dp, primary.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ui_rebuild_active_style_summary")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "ACTIVE STYLE: ${activeStyle.styleName}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = primary
                            )
                            Text(
                                text = activeStyle.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = textSecondary
                            )
                            if (activeStyle.referenceNote.isNotBlank()) {
                                Text(
                                    text = activeStyle.referenceNote,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    activeStyle.primaryColor,
                                    activeStyle.secondaryColor,
                                    activeStyle.accentColor,
                                    activeStyle.backgroundColor,
                                    activeStyle.cardSurfaceColor
                                ).forEach { swatch ->
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(swatch)
                                            .border(1.dp, border.copy(alpha = 0.4f), CircleShape)
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = onResetToDefaultUi,
                                border = BorderStroke(1.dp, border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("ui_rebuild_reset_default_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = null,
                                    tint = primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Reset to Default Mars UI", color = textPrimary)
                            }
                        }
                    }
                }
            }
        }
    }
}
