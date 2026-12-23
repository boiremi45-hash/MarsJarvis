package com.example.ui.screens

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.ClipboardCommandHelper
import com.example.data.model.JarvisNote
import com.example.data.model.LearnedCommandSkill
import com.example.ui.components.HudGlassCard
import com.example.ui.components.PriorityBadge
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.ArcCyanContainer
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.DeepSpaceSurface
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldContainer
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.HudBorderCyan
import com.example.ui.theme.HudBorderMuted
import com.example.ui.theme.HudGlassPanel
import com.example.ui.theme.HudGlassPanelElevated
import com.example.ui.theme.MarsEmber
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.OrbEmerald
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SignalEmeraldContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.JarvisUiState
import com.example.ui.viewmodel.MemoryTab
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MemoryScreen(
    uiState: JarvisUiState,
    onSelectTab: (MemoryTab) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onCreateNote: (title: String, content: String, tags: String) -> Unit,
    onEditNote: (id: String, title: String, content: String, tags: String) -> Unit,
    onDeleteNote: (id: String) -> Unit,
    onAddResearch: (topic: String, summary: String) -> Unit,
    onDeleteResearch: (id: String) -> Unit,
    selectedSkillVideoUri: Uri? = null,
    selectedSkillVideoName: String = "",
    isPreparingSkillVideo: Boolean = false,
    onPickVideoForSkill: () -> Unit = {},
    onBrowseVideoFileForSkill: () -> Unit = {},
    onLearnFromVideo: (videoUri: Uri, triggerCommand: String, extraNotes: String) -> Unit = { _, _, _ -> },
    onRunLearnedSkill: (skillId: String) -> Unit = {},
    onDeleteLearnedSkill: (skillId: String) -> Unit = {},
    onClearVideoLearningError: () -> Unit = {},
    onCopyText: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showCreateNoteDialog by remember { mutableStateOf(false) }
    var editingNote by remember { mutableStateOf<JarvisNote?>(null) }
    var showResearchDialog by remember { mutableStateOf(false) }
    var skillTriggerInput by rememberSaveable { mutableStateOf("") }
    var skillNotesInput by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(uiState.memory.learnedCommands.firstOrNull()?.id) {
        if (!uiState.isLearningVideoSkill && uiState.videoLearningError == null) {
            skillTriggerInput = ""
            skillNotesInput = ""
        }
    }

    val filteredNotes = remember(uiState.memory.notes, uiState.noteSearchQuery) {
        val q = uiState.noteSearchQuery.trim()
        if (q.isBlank()) {
            uiState.memory.notes
        } else {
            uiState.memory.notes.filter {
                it.title.contains(q, ignoreCase = true) ||
                    it.content.contains(q, ignoreCase = true) ||
                    it.tags.any { t -> t.contains(q, ignoreCase = true) }
            }
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("memory_screen"),
        containerColor = Color.Transparent,
        floatingActionButton = {
            if (uiState.activeMemoryTab == MemoryTab.NOTES || uiState.activeMemoryTab == MemoryTab.RESEARCH) {
                FloatingActionButton(
                    onClick = {
                        if (uiState.activeMemoryTab == MemoryTab.RESEARCH) {
                            showResearchDialog = true
                        } else {
                            showCreateNoteDialog = true
                        }
                    },
                    containerColor = ArcCyan,
                    contentColor = ObsidianVoid,
                    modifier = Modifier.testTag("memory_fab_add")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = if (uiState.activeMemoryTab == MemoryTab.RESEARCH) {
                            "Add research entry"
                        } else {
                            "Create note"
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Header + Memory Section Tabs
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "MEMORY CORE",
                            style = MaterialTheme.typography.headlineSmall,
                            color = ArcCyan
                        )
                        Text(
                            text = "jarvis_data.json // ${uiState.storageMeta.sizeBytes} bytes",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MemoryTab.entries.forEach { tab ->
                        val selected = tab == uiState.activeMemoryTab
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectTab(tab) },
                            label = {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ArcCyanContainer,
                                selectedLabelColor = ArcCyan,
                                containerColor = HudGlassPanel,
                                labelColor = TextSecondary
                            ),
                            border = BorderStroke(
                                1.dp,
                                if (selected) ArcCyan else HudBorderMuted
                            ),
                            modifier = Modifier.testTag("memory_tab_${tab.name.lowercase()}")
                        )
                    }
                }

                if (uiState.activeMemoryTab == MemoryTab.NOTES) {
                    OutlinedTextField(
                        value = uiState.noteSearchQuery,
                        onValueChange = onSearchQueryChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("notes_search_input"),
                        placeholder = {
                            Text(
                                text = "Search notes by title, content, or #tag...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextMuted
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = "Search notes",
                                tint = ArcCyan
                            )
                        },
                        trailingIcon = {
                            if (uiState.noteSearchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { onSearchQueryChange("") },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Clear search",
                                        tint = TextSecondary
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ArcCyan,
                            unfocusedBorderColor = HudBorderCyan,
                            focusedContainerColor = HudGlassPanel,
                            unfocusedContainerColor = HudGlassPanel.copy(alpha = 0.7f),
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                }
            }

            // Tab Content
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (uiState.activeMemoryTab) {
                    MemoryTab.NOTES -> {
                        if (filteredNotes.isEmpty()) {
                            item {
                                HudGlassCard(borderColor = HudBorderMuted) {
                                    Text(
                                        text = if (uiState.noteSearchQuery.isBlank()) {
                                            "No notes stored yet. Tap + or say \"jarvis add note ...\""
                                        } else {
                                            "No notes matched \"${uiState.noteSearchQuery}\"."
                                        },
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = TextSecondary
                                    )
                                }
                            }
                        } else {
                            items(filteredNotes, key = { it.id }) { note ->
                                NoteCard(
                                    note = note,
                                    onEdit = { editingNote = note },
                                    onDelete = { onDeleteNote(note.id) }
                                )
                            }
                        }
                    }

                    MemoryTab.TASKS -> {
                        if (uiState.memory.tasks.isEmpty()) {
                            item {
                                HudGlassCard(borderColor = HudBorderMuted) {
                                    Text(
                                        text = "Task node empty in jarvis_data.json.",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = TextSecondary
                                    )
                                }
                            }
                        } else {
                            items(uiState.memory.tasks, key = { it.id }) { task ->
                                HudGlassCard(borderColor = HudBorderMuted) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = task.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = if (task.completed) SignalEmerald else TextPrimary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        PriorityBadge(priority = task.priority)
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = if (task.completed) "STATUS: COMPLETED" else "STATUS: PENDING",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (task.completed) SignalEmerald else MarsEmber
                                    )
                                }
                            }
                        }
                    }

                    MemoryTab.LEARNED -> {
                        item {
                            HudGlassCard(borderColor = GoldPrimary.copy(alpha = 0.7f)) {
                                Text(
                                    text = "TEACH COMMAND BY SCREEN RECORDING",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = GoldPrimary
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Pick a screen recording showing any workflow (such as subscribing for mobile data). Mars Jarvis watches the video and replays those exact steps whenever you say or type your trigger command.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                                Spacer(modifier = Modifier.height(12.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            onClearVideoLearningError()
                                            onPickVideoForSkill()
                                        },
                                        enabled = !isPreparingSkillVideo && !uiState.isLearningVideoSkill,
                                        border = BorderStroke(1.dp, GoldPrimary),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = HudGlassPanelElevated,
                                            contentColor = GoldPrimary
                                        ),
                                        modifier = Modifier
                                            .weight(1.25f)
                                            .testTag("pick_skill_video_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.VideoLibrary,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (selectedSkillVideoUri != null) {
                                                "Change Video"
                                            } else {
                                                "Choose Recording"
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            onClearVideoLearningError()
                                            onBrowseVideoFileForSkill()
                                        },
                                        enabled = !isPreparingSkillVideo && !uiState.isLearningVideoSkill,
                                        border = BorderStroke(1.dp, HudBorderCyan),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = HudGlassPanelElevated,
                                            contentColor = TextPrimary
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("browse_skill_video_button")
                                    ) {
                                        Text(
                                            text = "Browse Files",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                if (isPreparingSkillVideo) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    LinearProgressIndicator(
                                        color = GoldPrimary,
                                        trackColor = HudGlassPanel,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(4.dp))
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Preparing selected video file...",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = GoldAmber
                                    )
                                } else if (selectedSkillVideoUri != null) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = SignalEmeraldContainer,
                                        border = BorderStroke(1.dp, OrbEmerald.copy(alpha = 0.65f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "Selected: ${selectedSkillVideoName.ifBlank { "Screen recording ready" }}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = OrbEmerald,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = skillTriggerInput,
                                    onValueChange = {
                                        skillTriggerInput = it
                                        if (uiState.videoLearningError != null) onClearVideoLearningError()
                                    },
                                    label = { Text("Trigger Command") },
                                    placeholder = { Text("e.g. subscribe for mobile data") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = GoldPrimary,
                                        unfocusedBorderColor = HudBorderMuted,
                                        focusedContainerColor = HudGlassPanel,
                                        unfocusedContainerColor = HudGlassPanel,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("skill_trigger_input")
                                )

                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = skillNotesInput,
                                    onValueChange = { skillNotesInput = it },
                                    label = { Text("Extra Notes (optional)") },
                                    placeholder = { Text("e.g. confirm 1GB daily bundle or pick option 2") },
                                    minLines = 2,
                                    maxLines = 3,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = GoldPrimary,
                                        unfocusedBorderColor = HudBorderMuted,
                                        focusedContainerColor = HudGlassPanel,
                                        unfocusedContainerColor = HudGlassPanel,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("skill_notes_input")
                                )

                                if (uiState.isLearningVideoSkill) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    LinearProgressIndicator(
                                        color = GoldPrimary,
                                        trackColor = HudGlassPanel,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(4.dp))
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = uiState.videoLearningStatus.ifBlank { "Analyzing screen recording..." },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = GoldAmber
                                    )
                                }

                                val learningErr = uiState.videoLearningError
                                if (!learningErr.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = learningErr,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = DangerCrimson
                                    )
                                }

                                Spacer(modifier = Modifier.height(12.dp))
                                Button(
                                    onClick = {
                                        val uri = selectedSkillVideoUri ?: return@Button
                                        onLearnFromVideo(uri, skillTriggerInput, skillNotesInput)
                                    },
                                    enabled = selectedSkillVideoUri != null &&
                                        skillTriggerInput.isNotBlank() &&
                                        !uiState.isLearningVideoSkill,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = GoldPrimary,
                                        contentColor = ObsidianVoid
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("learn_video_skill_button")
                                ) {
                                    Text(
                                        text = if (uiState.isLearningVideoSkill) {
                                            "Watching Recording..."
                                        } else {
                                            "Watch & Learn Command"
                                        }
                                    )
                                }
                            }
                        }

                        item {
                            Text(
                                text = "SAVED LEARNED WORKFLOWS (${uiState.memory.learnedCommands.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = GoldAmber,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }

                        if (uiState.memory.learnedCommands.isEmpty()) {
                            item {
                                HudGlassCard(borderColor = HudBorderMuted) {
                                    Text(
                                        text = "No learned video workflows yet. Record your screen doing any task above, choose the video, and save as many commands as you want.",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = TextSecondary
                                    )
                                }
                            }
                        } else {
                            items(uiState.memory.learnedCommands, key = { it.id }) { skill ->
                                LearnedSkillCard(
                                    skill = skill,
                                    onRun = { onRunLearnedSkill(skill.id) },
                                    onDelete = { onDeleteLearnedSkill(skill.id) }
                                )
                            }
                        }
                    }

                    MemoryTab.RESEARCH -> {
                        if (uiState.memory.research.isEmpty()) {
                            item {
                                HudGlassCard(borderColor = HudBorderMuted) {
                                    Text(
                                        text = "No research logs archived. Tap + or say \"jarvis add research ...\"",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = TextSecondary
                                    )
                                }
                            }
                        } else {
                            items(uiState.memory.research, key = { it.id }) { item ->
                                HudGlassCard {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = item.topic,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = ArcCyan,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = { onDeleteResearch(item.id) },
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Delete,
                                                contentDescription = "Delete research item",
                                                tint = DangerCrimson
                                            )
                                        }
                                    }
                                    Text(
                                        text = item.summary,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary
                                    )
                                }
                            }
                        }
                    }

                    MemoryTab.SETTINGS -> {
                        item {
                            val s = uiState.memory.settings
                            HudGlassCard {
                                Text(
                                    text = "SERIALIZED SETTINGS NODE",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = ArcCyan
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text("Operator: ${s.operatorName}", color = TextPrimary)
                                Text("Wake Word: ${s.wakeWord}", color = TextPrimary)
                                Text("Continuous Listening: ${s.continuousListening}", color = TextSecondary)
                                Text("Voice Muted: ${s.voiceMuted}", color = TextSecondary)
                                Text("Speech Rate: ${s.speechRate} | Pitch: ${s.speechPitch}", color = TextSecondary)
                            }
                        }
                    }

                    MemoryTab.CONVERSATIONS -> {
                        if (uiState.memory.conversations.isEmpty()) {
                            item {
                                HudGlassCard(borderColor = HudBorderMuted) {
                                    Text(
                                        text = "No conversation logs recorded yet.",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = TextSecondary
                                    )
                                }
                            }
                        } else {
                            items(uiState.memory.conversations, key = { it.id }) { log ->
                                HudGlassCard(borderColor = HudBorderMuted) {
                                    Text(
                                        text = "${log.source} // ${log.intent}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MarsEmber
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "> ${log.command}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = log.response,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = ArcCyan
                                    )
                                    if (log.response.isNotBlank()) {
                                        val codeBlock = ClipboardCommandHelper.extractCodeBlock(log.response)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            TextButton(
                                                onClick = { onCopyText(log.response) },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("memory_copy_button_${log.id}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.ContentCopy,
                                                    contentDescription = "Copy Mars reply",
                                                    tint = ArcCyan,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.size(4.dp))
                                                Text("Copy", color = ArcCyan, style = MaterialTheme.typography.labelMedium)
                                            }
                                            if (!codeBlock.isNullOrBlank()) {
                                                TextButton(
                                                    onClick = { onCopyText(codeBlock) },
                                                    modifier = Modifier
                                                        .minimumInteractiveComponentSize()
                                                        .testTag("memory_copy_code_button_${log.id}")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Code,
                                                        contentDescription = "Copy code block",
                                                        tint = SignalEmerald,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(modifier = Modifier.size(4.dp))
                                                    Text("Copy Code", color = SignalEmerald, style = MaterialTheme.typography.labelMedium)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    MemoryTab.RAW_JSON -> {
                        item {
                            HudGlassCard {
                                Text(
                                    text = "LIVE jarvis_data.json PAYLOAD",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = SignalEmerald
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = uiState.rawJson,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateNoteDialog) {
        NoteEditorDialog(
            dialogTitle = "Create Note",
            initialTitle = "",
            initialContent = "",
            initialTags = "",
            onDismiss = { showCreateNoteDialog = false },
            onSave = { title, content, tags ->
                onCreateNote(title, content, tags)
                showCreateNoteDialog = false
            }
        )
    }

    val currentEdit = editingNote
    if (currentEdit != null) {
        NoteEditorDialog(
            dialogTitle = "Edit Note",
            initialTitle = currentEdit.title,
            initialContent = currentEdit.content,
            initialTags = currentEdit.tags.joinToString(", "),
            onDismiss = { editingNote = null },
            onSave = { title, content, tags ->
                onEditNote(currentEdit.id, title, content, tags)
                editingNote = null
            }
        )
    }

    if (showResearchDialog) {
        ResearchEditorDialog(
            onDismiss = { showResearchDialog = false },
            onSave = { topic, summary ->
                onAddResearch(topic, summary)
                showResearchDialog = false
            }
        )
    }
}

@Composable
private fun NoteCard(
    note: JarvisNote,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val formatter = remember { SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()) }
    HudGlassCard(
        modifier = Modifier.testTag("note_card_${note.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = note.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = formatter.format(Date(note.updatedAt)),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
            Row {
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("edit_note_${note.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = "Edit note",
                        tint = ArcCyan
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("delete_note_${note.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Delete note",
                        tint = DangerCrimson
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = note.content,
            style = MaterialTheme.typography.bodyLarge,
            color = TextSecondary
        )
        if (note.tags.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = note.tags.joinToString("  ") { "#$it" },
                style = MaterialTheme.typography.labelSmall,
                color = MarsEmber
            )
        }
    }
}

@Composable
private fun NoteEditorDialog(
    dialogTitle: String,
    initialTitle: String,
    initialContent: String,
    initialTags: String,
    onDismiss: () -> Unit,
    onSave: (title: String, content: String, tags: String) -> Unit
) {
    var title by remember { mutableStateOf(initialTitle) }
    var content by remember { mutableStateOf(initialContent) }
    var tags by remember { mutableStateOf(initialTags) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DeepSpaceSurface,
        titleContentColor = ArcCyan,
        title = {
            Text(text = dialogTitle, style = MaterialTheme.typography.headlineSmall)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Note Content") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    label = { Text("Tags (comma separated)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, content, tags) },
                enabled = content.isNotBlank() || title.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ArcCyan,
                    contentColor = ObsidianVoid
                )
            ) {
                Text("Save Note")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

@Composable
private fun ResearchEditorDialog(
    onDismiss: () -> Unit,
    onSave: (topic: String, summary: String) -> Unit
) {
    var topic by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DeepSpaceSurface,
        titleContentColor = ArcCyan,
        title = {
            Text(text = "Archive Research", style = MaterialTheme.typography.headlineSmall)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = topic,
                    onValueChange = { topic = it },
                    label = { Text("Topic") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = summary,
                    onValueChange = { summary = it },
                    label = { Text("Summary / Findings") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(topic, summary) },
                enabled = topic.isNotBlank() || summary.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ArcCyan,
                    contentColor = ObsidianVoid
                )
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

@Composable
private fun LearnedSkillCard(
    skill: LearnedCommandSkill,
    onRun: () -> Unit,
    onDelete: () -> Unit
) {
    HudGlassCard(
        borderColor = GoldPrimary.copy(alpha = 0.55f),
        modifier = Modifier.testTag("learned_skill_card_${skill.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "\"${skill.triggerCommand}\"",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = GoldPrimary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${skill.steps.size} steps // Ran ${skill.timesExecuted}x" +
                        if (skill.sourceVideoName.isNotBlank()) " // ${skill.sourceVideoName}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = OrbEmerald,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = onRun,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GoldContainer,
                        contentColor = GoldPrimary
                    ),
                    border = BorderStroke(1.dp, GoldPrimary.copy(alpha = 0.7f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("run_learned_skill_${skill.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Run", style = MaterialTheme.typography.labelMedium)
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("delete_learned_skill_${skill.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Delete learned skill",
                        tint = DangerCrimson
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = skill.summary,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary
        )
        if (skill.steps.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            skill.steps.forEachIndexed { idx, step ->
                Text(
                    text = "${idx + 1}. [${step.verb}] ${step.description}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
            }
        }
    }
}
