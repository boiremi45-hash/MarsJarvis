package com.example.ui.screens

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.data.model.JarvisTask
import com.example.data.model.TaskPriority
import com.example.ui.components.HudGlassCard
import com.example.ui.components.PriorityBadge
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.ArcCyanContainer
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.DeepSpaceSurface
import com.example.ui.theme.HudBorderMuted
import com.example.ui.theme.HudGlassPanel
import com.example.ui.theme.MarsEmber
import com.example.ui.theme.MarsEmberContainer
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.JarvisUiState
import com.example.ui.viewmodel.TaskStatusFilter

private enum class TasksScreenMode(val label: String) {
    UNIVERSAL("Universal Engine"),
    QUEUE("Task Queue")
}

@Composable
fun TasksScreen(
    uiState: JarvisUiState,
    onPriorityFilterChange: (TaskPriority?) -> Unit,
    onStatusFilterChange: (TaskStatusFilter) -> Unit,
    onAddTask: (title: String, priority: TaskPriority, notes: String) -> Unit,
    onToggleComplete: (taskId: String) -> Unit,
    onChangePriority: (taskId: String, priority: TaskPriority) -> Unit,
    onDeleteTask: (taskId: String) -> Unit,
    onRunMultiCommand: (String) -> Unit,
    onPushToTalk: () -> Unit,
    onConfirmPendingStep: () -> Unit,
    onSkipPendingStep: () -> Unit,
    onRetryRecoveryStep: () -> Unit,
    onSkipRecoveryStep: () -> Unit,
    onAbortPlan: () -> Unit,
    onCaptureScreenPreview: () -> Unit,
    onRequestScreenCapture: () -> Unit,
    onStopScreenCapture: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onClearUniversalHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    var mode by rememberSaveable { mutableStateOf(TasksScreenMode.UNIVERSAL) }
    var showAddDialog by remember { mutableStateOf(false) }

    val visibleTasks = remember(
        uiState.memory.tasks,
        uiState.taskPriorityFilter,
        uiState.taskStatusFilter
    ) {
        uiState.memory.tasks
            .filter { task ->
                val matchesPriority = uiState.taskPriorityFilter == null || task.priority == uiState.taskPriorityFilter
                val matchesStatus = when (uiState.taskStatusFilter) {
                    TaskStatusFilter.ALL -> true
                    TaskStatusFilter.ACTIVE -> !task.completed
                    TaskStatusFilter.COMPLETED -> task.completed
                }
                matchesPriority && matchesStatus
            }
            .sortedWith(compareBy<JarvisTask> { it.completed }.thenBy { it.priority.sortRank })
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("tasks_screen"),
        containerColor = Color.Transparent,
        floatingActionButton = {
            if (mode == TasksScreenMode.QUEUE) {
                FloatingActionButton(
                    onClick = { showAddDialog = true },
                    containerColor = MarsEmber,
                    contentColor = ObsidianVoid,
                    modifier = Modifier.testTag("tasks_fab_add")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Add task"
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (mode == TasksScreenMode.UNIVERSAL) "UNIVERSAL TASKS" else "MISSION TASKS",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MarsEmber
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TasksScreenMode.entries.forEach { tabMode ->
                        val selected = tabMode == mode
                        FilterChip(
                            selected = selected,
                            onClick = { mode = tabMode },
                            label = {
                                Text(
                                    if (tabMode == TasksScreenMode.QUEUE) {
                                        "${tabMode.label} (${uiState.memory.tasks.count { !it.completed }})"
                                    } else {
                                        tabMode.label
                                    }
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ArcCyanContainer,
                                selectedLabelColor = ArcCyan,
                                containerColor = HudGlassPanel,
                                labelColor = TextSecondary
                            ),
                            border = BorderStroke(1.dp, if (selected) ArcCyan else HudBorderMuted),
                            modifier = Modifier.testTag("tasks_mode_${tabMode.name.lowercase()}")
                        )
                    }
                }
            }

            if (mode == TasksScreenMode.UNIVERSAL) {
                UniversalTasksPanel(
                    uiState = uiState,
                    onRunMultiCommand = onRunMultiCommand,
                    onPushToTalk = onPushToTalk,
                    onConfirmPendingStep = onConfirmPendingStep,
                    onSkipPendingStep = onSkipPendingStep,
                    onRetryRecoveryStep = onRetryRecoveryStep,
                    onSkipRecoveryStep = onSkipRecoveryStep,
                    onAbortPlan = onAbortPlan,
                    onCaptureScreenPreview = onCaptureScreenPreview,
                    onRequestScreenCapture = onRequestScreenCapture,
                    onStopScreenCapture = onStopScreenCapture,
                    onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                    onClearUniversalHistory = onClearUniversalHistory
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${uiState.memory.tasks.count { !it.completed }} pending // ${uiState.memory.tasks.count { it.completed }} completed",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TaskStatusFilter.entries.forEach { filter ->
                            val selected = filter == uiState.taskStatusFilter
                            FilterChip(
                                selected = selected,
                                onClick = { onStatusFilterChange(filter) },
                                label = { Text(filter.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ArcCyanContainer,
                                    selectedLabelColor = ArcCyan,
                                    containerColor = HudGlassPanel,
                                    labelColor = TextSecondary
                                ),
                                border = BorderStroke(1.dp, if (selected) ArcCyan else HudBorderMuted)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = uiState.taskPriorityFilter == null,
                            onClick = { onPriorityFilterChange(null) },
                            label = { Text("All Priorities") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MarsEmberContainer,
                                selectedLabelColor = MarsEmber,
                                containerColor = HudGlassPanel,
                                labelColor = TextSecondary
                            ),
                            border = BorderStroke(
                                1.dp,
                                if (uiState.taskPriorityFilter == null) MarsEmber else HudBorderMuted
                            )
                        )
                        TaskPriority.entries.forEach { priority ->
                            val selected = uiState.taskPriorityFilter == priority
                            FilterChip(
                                selected = selected,
                                onClick = { onPriorityFilterChange(priority) },
                                label = { Text(priority.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MarsEmberContainer,
                                    selectedLabelColor = MarsEmber,
                                    containerColor = HudGlassPanel,
                                    labelColor = TextSecondary
                                ),
                                border = BorderStroke(1.dp, if (selected) MarsEmber else HudBorderMuted)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (visibleTasks.isEmpty()) {
                        item {
                            HudGlassCard(borderColor = HudBorderMuted) {
                                Text(
                                    text = "No tasks match the current filter. Tap + or say \"jarvis add task ... with high priority\"",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = TextSecondary
                                )
                            }
                        }
                    } else {
                        items(visibleTasks, key = { it.id }) { task ->
                            TaskItemCard(
                                task = task,
                                onToggleComplete = { onToggleComplete(task.id) },
                                onChangePriority = { p -> onChangePriority(task.id, p) },
                                onDelete = { onDeleteTask(task.id) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddTaskDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { title, priority, notes ->
                onAddTask(title, priority, notes)
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun TaskItemCard(
    task: JarvisTask,
    onToggleComplete: () -> Unit,
    onChangePriority: (TaskPriority) -> Unit,
    onDelete: () -> Unit
) {
    var priorityMenuOpen by remember { mutableStateOf(false) }

    HudGlassCard(
        borderColor = if (task.completed) SignalEmerald.copy(alpha = 0.45f) else HudBorderMuted,
        modifier = Modifier.testTag("task_card_${task.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onToggleComplete,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("complete_task_${task.id}")
            ) {
                Icon(
                    imageVector = if (task.completed) {
                        Icons.Filled.CheckCircle
                    } else {
                        Icons.Outlined.RadioButtonUnchecked
                    },
                    contentDescription = if (task.completed) "Mark incomplete" else "Complete task",
                    tint = if (task.completed) SignalEmerald else ArcCyan
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        textDecoration = if (task.completed) TextDecoration.LineThrough else TextDecoration.None
                    ),
                    color = if (task.completed) TextMuted else TextPrimary
                )
                if (task.notes.isNotBlank()) {
                    Text(
                        text = task.notes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column(horizontalAlignment = Alignment.End) {
                PriorityBadge(priority = task.priority)
                DropdownMenu(
                    expanded = priorityMenuOpen,
                    onDismissRequest = { priorityMenuOpen = false }
                ) {
                    TaskPriority.entries.forEach { priority ->
                        DropdownMenuItem(
                            text = { Text(priority.label) },
                            onClick = {
                                onChangePriority(priority)
                                priorityMenuOpen = false
                            }
                        )
                    }
                }
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("delete_task_${task.id}")
            ) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = "Delete task",
                    tint = DangerCrimson
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            OutlinedButton(
                onClick = { priorityMenuOpen = true },
                border = BorderStroke(1.dp, HudBorderMuted)
            ) {
                Text(
                    text = "Set Priority (${task.priority.label})",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun AddTaskDialog(
    onDismiss: () -> Unit,
    onAdd: (title: String, priority: TaskPriority, notes: String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var selectedPriority by remember { mutableStateOf(TaskPriority.MEDIUM) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DeepSpaceSurface,
        titleContentColor = MarsEmber,
        title = {
            Text(text = "New Mission Task", style = MaterialTheme.typography.headlineSmall)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Task Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Details (optional)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Priority Level",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TaskPriority.entries.forEach { priority ->
                        val selected = priority == selectedPriority
                        FilterChip(
                            selected = selected,
                            onClick = { selectedPriority = priority },
                            label = { Text(priority.label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(title, selectedPriority, notes) },
                enabled = title.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MarsEmber,
                    contentColor = ObsidianVoid
                )
            ) {
                Text("Add Task")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}
