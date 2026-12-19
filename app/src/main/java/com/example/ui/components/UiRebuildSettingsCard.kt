package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
                    text = "Transform Mars Jarvis's interface by prompt and optional photo or video reference.",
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
                    text = "Describe any UI style or app name (e.g., ChatGPT, Gemini, TikTok, WhatsApp, retro terminal, or any custom vision) — or upload a photo/video reference to clone every visible section, layout, header, composer & nav. Mars Jarvis searches online screenshots automatically when you name an app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = textSecondary
                )

                OutlinedTextField(
                    value = promptDraft,
                    onValueChange = { promptDraft = it },
                    label = { Text("UI Rebuild Prompt") },
                    placeholder = { Text("e.g., ChatGPT style, TikTok style, WhatsApp dark, or Gemini") },
                    minLines = 2,
                    maxLines = 4,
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

                // Photo or Video Reference Picker (zero-permission Android Photo Picker)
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
                            "Add Photo or Video Reference (Optional)"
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
                                    text = "$selectedReferenceType Reference",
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

                if (!rebuildState.rebuildError.isNullOrBlank()) {
                    Text(
                        text = rebuildState.rebuildError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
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
                    Text(if (rebuildState.isTransforming) "Transforming..." else "Transform Mars Jarvis UI")
                }

                // Active temporary style summary + Reset to default button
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
                                text = "ACTIVE STYLE (TEMPORARY): ${activeStyle.styleName}",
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
                                    )
                                }
                                Text(
                                    text = "${activeStyle.blocks.size} blocks • ${activeStyle.cardStyle} • ${activeStyle.fontStyle.uppercase()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = textSecondary,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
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
