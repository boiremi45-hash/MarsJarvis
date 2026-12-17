package com.example.voice

import com.example.data.model.JarvisMemoryData
import com.example.data.model.JarvisNote
import com.example.data.model.JarvisTask
import com.example.data.model.LearnedCommandSkill
import com.example.data.model.ResearchItem
import com.example.data.model.TaskPriority

enum class AppSection(val label: String) {
    HOME("Home"),
    DEVICE("Device"),
    MEMORY("Memory"),
    TASKS("Tasks"),
    VOICE("Voice Console"),
    SETTINGS("Settings")
}

data class LocalDeviceAction(
    val type: String,
    val arg1: String = "",
    val arg2: String = "",
    val intArg1: Int = 0,
    val intArg2: Int = 0,
    val boolArg: Boolean = false
)

data class CommandExecutionResult(
    val updatedMemory: JarvisMemoryData,
    val spokenResponse: String,
    val intentName: String,
    val navigateTo: AppSection? = null,
    val noteSearchQuery: String? = null,
    val toggleMute: Boolean? = null,
    val deviceAction: LocalDeviceAction? = null
)

enum class VoiceConfirmationDecision {
    YES,
    NO,
    SKIP,
    UNKNOWN
}

object JarvisCommandProcessor {

    fun wakeTriggersFor(wakeWord: String): List<String> {
        val custom = wakeWord.trim().lowercase().ifBlank { "tony" }
        return listOf("hey mars", "mars", "tony", custom).distinct()
    }

    fun containsWakeWord(transcript: String, wakeWord: String): Boolean {
        val clean = transcript.trim().lowercase()
        val wake = wakeWord.trim().lowercase().ifBlank { "tony" }
        return Regex("\\b${Regex.escape(wake)}\\b").containsMatchIn(clean)
    }

    fun containsAnyWakeTrigger(transcript: String, wakeWord: String): Boolean {
        val clean = transcript.trim().lowercase()
        if (clean.isBlank()) return false
        return wakeTriggersFor(wakeWord).any { trigger ->
            Regex("\\b${Regex.escape(trigger)}\\b").containsMatchIn(clean)
        }
    }

    fun stripWakeWord(transcript: String, wakeWord: String): String {
        val wake = wakeWord.trim().ifBlank { "tony" }
        val pattern = Regex("(?i).*?\\b${Regex.escape(wake)}\\b[,:\\s]*")
        return pattern.replaceFirst(transcript.trim(), "").trim()
    }

    fun stripAnyWakeTrigger(transcript: String, wakeWord: String): String {
        val trimmed = transcript.trim()
        val triggers = wakeTriggersFor(wakeWord).sortedByDescending { it.length }
        for (trigger in triggers) {
            val regex = Regex("(?i)\\b${Regex.escape(trigger)}\\b")
            if (regex.containsMatchIn(trimmed.lowercase())) {
                val pattern = Regex("(?i).*?\\b${Regex.escape(trigger)}\\b[,:\\s]*")
                return pattern.replaceFirst(trimmed, "").trim()
            }
        }
        return trimmed
    }

    fun parseVoiceConfirmationDecision(
        rawInput: String,
        wakeWord: String = "tony"
    ): VoiceConfirmationDecision {
        var clean = rawInput.trim().lowercase()
        if (containsAnyWakeTrigger(clean, wakeWord)) {
            clean = stripAnyWakeTrigger(clean, wakeWord).lowercase()
        }
        clean = clean
            .replace(Regex("[^a-z0-9\\s']"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.isBlank()) return VoiceConfirmationDecision.UNKNOWN

        val noPatterns = listOf(
            "no", "nope", "nah", "cancel", "stop", "abort",
            "don't", "do not", "never mind", "nevermind", "leave it", "negative"
        )
        if (noPatterns.any { phrase -> Regex("\\b${Regex.escape(phrase)}\\b").containsMatchIn(clean) }) {
            return VoiceConfirmationDecision.NO
        }

        val skipPatterns = listOf("skip", "skip it", "skip step", "next step")
        if (skipPatterns.any { phrase -> Regex("\\b${Regex.escape(phrase)}\\b").containsMatchIn(clean) }) {
            return VoiceConfirmationDecision.SKIP
        }

        val yesPatterns = listOf(
            "yes", "yeah", "yep", "yup", "do it", "confirm",
            "proceed", "go ahead", "ok", "okay", "sure", "affirmative",
            "delete it", "uninstall it", "send it", "pay it"
        )
        if (yesPatterns.any { phrase -> Regex("\\b${Regex.escape(phrase)}\\b").containsMatchIn(clean) }) {
            return VoiceConfirmationDecision.YES
        }

        return VoiceConfirmationDecision.UNKNOWN
    }

    fun isStopConversationPhrase(rawInput: String, wakeWord: String = "tony"): Boolean {
        var clean = rawInput.trim().lowercase()
        if (containsAnyWakeTrigger(clean, wakeWord)) {
            clean = stripAnyWakeTrigger(clean, wakeWord).lowercase()
        }
        clean = clean
            .replace(Regex("[^a-z0-9\\s']"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.isBlank()) return false

        val exactStopPhrases = setOf(
            "alright",
            "all right",
            "alright thanks",
            "alright thank you",
            "all right thanks",
            "all right thank you",
            "okay alright",
            "ok alright",
            "stop listening",
            "okay stop listening",
            "ok stop listening",
            "alright stop listening",
            "stop waiting",
            "cancel listening",
            "that's all",
            "that is all",
            "thats all",
            "i'm done",
            "im done",
            "we are done",
            "nothing else",
            "no thanks",
            "no thank you",
            "never mind stop",
            "goodbye",
            "bye",
            "bye jarvis",
            "bye tony"
        )
        return clean in exactStopPhrases || clean.endsWith(" stop listening")
    }

    fun isHideOrbPhrase(rawInput: String, wakeWord: String = "tony"): Boolean {
        val rawNorm = rawInput.trim().lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (rawNorm.isBlank()) return false

        val hasWake = containsAnyWakeTrigger(rawNorm, wakeWord)
        val stripped = if (hasWake) {
            stripAnyWakeTrigger(rawNorm, wakeWord)
                .lowercase()
                .replace(Regex("[^a-z0-9\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        } else {
            rawNorm
        }

        val explicitRaw = setOf(
            "mars hide",
            "hey mars hide",
            "hide orb",
            "hide the orb",
            "mars hide orb",
            "mars hide the orb",
            "hey mars hide orb",
            "hide floating orb",
            "turn off orb",
            "turn off the orb",
            "turn off floating orb",
            "disable floating orb",
            "close orb",
            "close floating orb",
            "close the orb"
        )
        val explicitStripped = setOf(
            "hide orb",
            "hide the orb",
            "hide floating orb",
            "turn off orb",
            "turn off the orb",
            "turn off floating orb",
            "disable floating orb",
            "close orb",
            "close floating orb",
            "close the orb"
        )
        if (rawNorm in explicitRaw || stripped in explicitStripped) return true
        // When user explicitly addresses Mars/wake trigger (e.g. "Mars hide"), stripped becomes "hide"
        if (hasWake && (stripped == "hide" || stripped == "hide yourself")) return true
        return false
    }

    fun isShowOrbPhrase(rawInput: String, wakeWord: String = "tony"): Boolean {
        val rawNorm = rawInput.trim().lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (rawNorm.isBlank()) return false

        val stripped = if (containsAnyWakeTrigger(rawNorm, wakeWord)) {
            stripAnyWakeTrigger(rawNorm, wakeWord)
                .lowercase()
                .replace(Regex("[^a-z0-9\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        } else {
            rawNorm
        }
        val phrases = setOf(
            "show orb",
            "show the orb",
            "mars show orb",
            "show floating orb",
            "turn on orb",
            "turn on floating orb",
            "enable floating orb"
        )
        return rawNorm in phrases || stripped in phrases
    }

    fun findMatchingLearnedSkill(
        rawPrompt: String,
        skills: List<LearnedCommandSkill>
    ): LearnedCommandSkill? {
        if (rawPrompt.isBlank() || skills.isEmpty()) return null
        fun normalize(s: String): String = s.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        val normInput = normalize(rawPrompt)
        if (normInput.isBlank()) return null

        val strippedInput = normInput
            .replace(Regex("^(please|can you|could you|jarvis|run|do|execute|perform|start)\\s+"), "")
            .trim()

        // 1. Exact normalized match
        skills.firstOrNull { skill ->
            val t = normalize(skill.triggerCommand)
            t.isNotBlank() && (normInput == t || strippedInput == t)
        }?.let { return it }

        // 2. Clean boundary containment match for longer triggers
        return skills
            .sortedByDescending { it.triggerCommand.length }
            .firstOrNull { skill ->
                val t = normalize(skill.triggerCommand)
                t.split(" ").size >= 2 &&
                    (normInput.contains(t) || strippedInput.contains(t))
            }
    }

    fun processCommand(
        rawCommand: String,
        currentMemory: JarvisMemoryData,
        requireWakeWord: Boolean = false
    ): CommandExecutionResult {
        val wakeWord = currentMemory.settings.wakeWord.ifBlank { "tony" }
        val trimmed = rawCommand.trim()
        val commandBody = if (containsWakeWord(trimmed, wakeWord)) {
            stripWakeWord(trimmed, wakeWord)
        } else if (requireWakeWord) {
            return CommandExecutionResult(
                updatedMemory = currentMemory,
                spokenResponse = "",
                intentName = "WAKE_WORD_IGNORED"
            )
        } else {
            trimmed
        }

        if (commandBody.isBlank()) {
            return CommandExecutionResult(
                updatedMemory = currentMemory,
                spokenResponse = "Online and ready, ${currentMemory.settings.operatorName}. How can I assist?",
                intentName = "WAKE_ACK"
            )
        }

        val lower = commandBody.lowercase()
        val isMultiStep = lower.contains(",") ||
            lower.contains(" then ") ||
            lower.contains(" after that ")

        if (isMultiStep) {
            return CommandExecutionResult(
                updatedMemory = currentMemory,
                spokenResponse = "",
                intentName = "NEEDS_AI_PLANNING"
            )
        }

        // 1. Mute / Unmute commands
        if (lower == "mute" || lower == "mute voice" || lower == "be quiet" || lower == "silence") {
            val updated = currentMemory.copy(
                settings = currentMemory.settings.copy(voiceMuted = true)
            )
            return CommandExecutionResult(
                updatedMemory = updated,
                spokenResponse = "Voice output muted.",
                intentName = "MUTE_VOICE",
                toggleMute = true
            )
        }
        if (lower == "unmute" || lower == "unmute voice" || lower == "speak") {
            val updated = currentMemory.copy(
                settings = currentMemory.settings.copy(voiceMuted = false)
            )
            return CommandExecutionResult(
                updatedMemory = updated,
                spokenResponse = "Voice output online.",
                intentName = "UNMUTE_VOICE",
                toggleMute = false
            )
        }

        // 2. Note creation
        val addNotePrefixes = listOf(
            "add note ", "save note ", "create note ", "new note ", "take note ", "at note ",
            "add a note ", "save a note ", "create a note ", "take a note ", "note "
        )
        for (prefix in addNotePrefixes) {
            if (lower.startsWith(prefix)) {
                val content = commandBody.substring(prefix.length).trim()
                if (content.isNotBlank()) {
                    val title = buildNoteTitle(content)
                    val newNote = JarvisNote(
                        title = title,
                        content = content,
                        tags = extractTags(content)
                    )
                    val updated = currentMemory.copy(
                        notes = listOf(newNote) + currentMemory.notes
                    )
                    return CommandExecutionResult(
                        updatedMemory = updated,
                        spokenResponse = "I have saved your note: $content.",
                        intentName = "CREATE_NOTE",
                        navigateTo = AppSection.MEMORY
                    )
                }
            }
        }

        // 3. Search notes
        val searchNotePrefixes = listOf("search notes ", "search note ", "find notes ", "find note ")
        for (prefix in searchNotePrefixes) {
            if (lower.startsWith(prefix)) {
                val query = commandBody.substring(prefix.length).trim()
                val matches = currentMemory.notes.filter {
                    it.title.contains(query, ignoreCase = true) ||
                        it.content.contains(query, ignoreCase = true)
                }
                val reply = if (matches.isEmpty()) {
                    "I found no notes matching $query."
                } else {
                    val preview = matches.take(3).joinToString("; ") { it.title }
                    "I found ${matches.size} note${if (matches.size == 1) "" else "s"} matching $query: $preview."
                }
                return CommandExecutionResult(
                    updatedMemory = currentMemory,
                    spokenResponse = reply,
                    intentName = "SEARCH_NOTES",
                    navigateTo = AppSection.MEMORY,
                    noteSearchQuery = query
                )
            }
        }

        // 4. Show / list notes
        if (lower in listOf("show note", "show notes", "list notes", "read notes", "open notes", "my notes")) {
            val notes = currentMemory.notes
            val reply = if (notes.isEmpty()) {
                "Your note memory is currently empty."
            } else {
                val summary = notes.take(3).joinToString(". ") { it.content }
                "You have ${notes.size} saved note${if (notes.size == 1) "" else "s"}. Latest: $summary."
            }
            return CommandExecutionResult(
                updatedMemory = currentMemory,
                spokenResponse = reply,
                intentName = "SHOW_NOTES",
                navigateTo = AppSection.MEMORY
            )
        }

        // 5. Delete note
        val deleteNotePrefixes = listOf("delete note ", "remove note ")
        for (prefix in deleteNotePrefixes) {
            if (lower.startsWith(prefix)) {
                val target = commandBody.substring(prefix.length).trim()
                val noteToDelete = if (target.equals("last", true) || target.equals("latest", true)) {
                    currentMemory.notes.firstOrNull()
                } else {
                    currentMemory.notes.firstOrNull {
                        it.title.contains(target, ignoreCase = true) ||
                            it.content.contains(target, ignoreCase = true)
                    }
                }
                return if (noteToDelete != null) {
                    val updated = currentMemory.copy(
                        notes = currentMemory.notes.filterNot { it.id == noteToDelete.id }
                    )
                    CommandExecutionResult(
                        updatedMemory = updated,
                        spokenResponse = "Deleted note: ${noteToDelete.title}.",
                        intentName = "DELETE_NOTE",
                        navigateTo = AppSection.MEMORY
                    )
                } else {
                    CommandExecutionResult(
                        updatedMemory = currentMemory,
                        spokenResponse = "I could not locate a note matching $target.",
                        intentName = "DELETE_NOTE_MISS"
                    )
                }
            }
        }

        // 6. Edit note
        if (lower.startsWith("edit note ") || lower.startsWith("update note ")) {
            val remainder = commandBody.substringAfter("note ").trim()
            val parts = remainder.split(Regex("(?i)\\s+to\\s+"), limit = 2)
            if (parts.size == 2) {
                val query = parts[0].trim()
                val newText = parts[1].trim()
                val match = currentMemory.notes.firstOrNull {
                    it.title.contains(query, ignoreCase = true) ||
                        it.content.contains(query, ignoreCase = true)
                }
                if (match != null && newText.isNotBlank()) {
                    val updatedNotes = currentMemory.notes.map {
                        if (it.id == match.id) {
                            it.copy(
                                title = buildNoteTitle(newText),
                                content = newText,
                                updatedAt = System.currentTimeMillis()
                            )
                        } else it
                    }
                    return CommandExecutionResult(
                        updatedMemory = currentMemory.copy(notes = updatedNotes),
                        spokenResponse = "Note updated to: $newText.",
                        intentName = "EDIT_NOTE",
                        navigateTo = AppSection.MEMORY
                    )
                }
            }
        }

        // 7. Add task
        val addTaskPrefixes = listOf(
            "add task ", "create task ", "new task ", "add a task ", "create a task ", "task "
        )
        for (prefix in addTaskPrefixes) {
            if (lower.startsWith(prefix)) {
                val rawBody = commandBody.substring(prefix.length).trim()
                if (rawBody.isNotBlank()) {
                    val (cleanTitle, priority) = extractTaskTitleAndPriority(rawBody)
                    val newTask = JarvisTask(
                        title = cleanTitle,
                        priority = priority
                    )
                    val updated = currentMemory.copy(
                        tasks = listOf(newTask) + currentMemory.tasks
                    )
                    return CommandExecutionResult(
                        updatedMemory = updated,
                        spokenResponse = "Task added: $cleanTitle with ${priority.label.lowercase()} priority.",
                        intentName = "ADD_TASK",
                        navigateTo = AppSection.TASKS
                    )
                }
            }
        }

        // 8. Complete task
        val completeTaskPrefixes = listOf("complete task ", "finish task ", "done task ", "mark task ")
        for (prefix in completeTaskPrefixes) {
            if (lower.startsWith(prefix)) {
                val target = commandBody.substring(prefix.length)
                    .replace(Regex("(?i)\\s+as\\s+(complete|completed|done)$"), "")
                    .trim()
                val match = currentMemory.tasks.firstOrNull {
                    !it.completed && it.title.contains(target, ignoreCase = true)
                } ?: currentMemory.tasks.firstOrNull {
                    it.title.contains(target, ignoreCase = true)
                }
                return if (match != null) {
                    val updatedTasks = currentMemory.tasks.map {
                        if (it.id == match.id) {
                            it.copy(completed = true, completedAt = System.currentTimeMillis())
                        } else it
                    }
                    CommandExecutionResult(
                        updatedMemory = currentMemory.copy(tasks = updatedTasks),
                        spokenResponse = "Task marked complete: ${match.title}.",
                        intentName = "COMPLETE_TASK",
                        navigateTo = AppSection.TASKS
                    )
                } else {
                    CommandExecutionResult(
                        updatedMemory = currentMemory,
                        spokenResponse = "No matching task found for $target.",
                        intentName = "COMPLETE_TASK_MISS"
                    )
                }
            }
        }

        // 9. Delete task
        val deleteTaskPrefixes = listOf("delete task ", "remove task ")
        for (prefix in deleteTaskPrefixes) {
            if (lower.startsWith(prefix)) {
                val target = commandBody.substring(prefix.length).trim()
                val match = currentMemory.tasks.firstOrNull {
                    it.title.contains(target, ignoreCase = true)
                }
                return if (match != null) {
                    val updated = currentMemory.copy(
                        tasks = currentMemory.tasks.filterNot { it.id == match.id }
                    )
                    CommandExecutionResult(
                        updatedMemory = updated,
                        spokenResponse = "Deleted task: ${match.title}.",
                        intentName = "DELETE_TASK",
                        navigateTo = AppSection.TASKS
                    )
                } else {
                    CommandExecutionResult(
                        updatedMemory = currentMemory,
                        spokenResponse = "Could not find task $target.",
                        intentName = "DELETE_TASK_MISS"
                    )
                }
            }
        }

        // 10. Set task priority
        if (lower.startsWith("set priority ") || lower.startsWith("priority ")) {
            val body = if (lower.startsWith("set priority ")) {
                commandBody.substring("set priority ".length).trim()
            } else {
                commandBody.substring("priority ".length).trim()
            }
            val parts = body.split(Regex("(?i)\\s+to\\s+"), limit = 2)
            if (parts.size == 2) {
                val target = parts[0].trim()
                val priority = parsePriority(parts[1].trim())
                val match = currentMemory.tasks.firstOrNull {
                    it.title.contains(target, ignoreCase = true)
                }
                if (match != null && priority != null) {
                    val updatedTasks = currentMemory.tasks.map {
                        if (it.id == match.id) it.copy(priority = priority) else it
                    }
                    return CommandExecutionResult(
                        updatedMemory = currentMemory.copy(tasks = updatedTasks),
                        spokenResponse = "Updated ${match.title} to ${priority.label.lowercase()} priority.",
                        intentName = "SET_TASK_PRIORITY",
                        navigateTo = AppSection.TASKS
                    )
                }
            }
        }

        // 11. Show tasks
        if (lower in listOf("show task", "show tasks", "list tasks", "read tasks", "open tasks", "my tasks")) {
            val active = currentMemory.tasks.filterNot { it.completed }
            val reply = if (active.isEmpty()) {
                "All tasks are clear. No pending operations."
            } else {
                val top = active.take(3).joinToString("; ") { "${it.title} (${it.priority.label})" }
                "You have ${active.size} active task${if (active.size == 1) "" else "s"}: $top."
            }
            return CommandExecutionResult(
                updatedMemory = currentMemory,
                spokenResponse = reply,
                intentName = "SHOW_TASKS",
                navigateTo = AppSection.TASKS
            )
        }

        // 12. Add research entry
        if (lower.startsWith("add research ") || lower.startsWith("log research ")) {
            val topic = commandBody.substringAfter("research ").trim()
            if (topic.isNotBlank()) {
                val item = ResearchItem(
                    topic = buildNoteTitle(topic),
                    summary = topic
                )
                return CommandExecutionResult(
                    updatedMemory = currentMemory.copy(
                        research = listOf(item) + currentMemory.research
                    ),
                    spokenResponse = "Research entry archived: $topic.",
                    intentName = "ADD_RESEARCH",
                    navigateTo = AppSection.MEMORY
                )
            }
        }

        // 13. Fast-path Hardware & System Device Actions
        when {
            lower == "turn on flashlight" || lower == "flashlight on" || lower == "torch on" -> {
                return CommandExecutionResult(
                    updatedMemory = currentMemory,
                    spokenResponse = "Activating flashlight.",
                    intentName = "DEVICE_FLASHLIGHT",
                    deviceAction = LocalDeviceAction(type = "FLASHLIGHT", arg2 = "on")
                )
            }
            lower == "turn off flashlight" || lower == "flashlight off" || lower == "torch off" -> {
                return CommandExecutionResult(
                    updatedMemory = currentMemory,
                    spokenResponse = "Turning off flashlight.",
                    intentName = "DEVICE_FLASHLIGHT",
                    deviceAction = LocalDeviceAction(type = "FLASHLIGHT", arg2 = "off")
                )
            }
            lower == "toggle flashlight" || lower == "flashlight" -> {
                return CommandExecutionResult(
                    updatedMemory = currentMemory,
                    spokenResponse = "Toggling flashlight.",
                    intentName = "DEVICE_FLASHLIGHT",
                    deviceAction = LocalDeviceAction(type = "FLASHLIGHT", arg2 = "toggle")
                )
            }
            lower == "read notifications" || lower == "check notifications" || lower == "show notifications" -> {
                return CommandExecutionResult(
                    updatedMemory = currentMemory,
                    spokenResponse = "Checking notifications.",
                    intentName = "DEVICE_NOTIFICATIONS",
                    deviceAction = LocalDeviceAction(type = "NOTIFICATION_ACTION", arg1 = "read")
                )
            }
            lower == "clear notifications" || lower == "dismiss notifications" -> {
                return CommandExecutionResult(
                    updatedMemory = currentMemory,
                    spokenResponse = "Clearing notifications.",
                    intentName = "DEVICE_NOTIFICATIONS",
                    deviceAction = LocalDeviceAction(type = "NOTIFICATION_ACTION", arg1 = "dismiss_all")
                )
            }
            lower == "read screen" || lower == "what is on my screen" || lower == "what's on my screen" -> {
                return CommandExecutionResult(
                    updatedMemory = currentMemory,
                    spokenResponse = "Scanning active screen.",
                    intentName = "DEVICE_ACCESSIBILITY",
                    deviceAction = LocalDeviceAction(type = "ACCESSIBILITY_ACTION", arg1 = "read_screen")
                )
            }
            lower == "scroll down" -> {
                return CommandExecutionResult(
                    updatedMemory = currentMemory,
                    spokenResponse = "Scrolling down.",
                    intentName = "DEVICE_ACCESSIBILITY",
                    deviceAction = LocalDeviceAction(type = "ACCESSIBILITY_ACTION", arg1 = "scroll_down")
                )
            }
            lower == "scroll up" -> {
                return CommandExecutionResult(
                    updatedMemory = currentMemory,
                    spokenResponse = "Scrolling up.",
                    intentName = "DEVICE_ACCESSIBILITY",
                    deviceAction = LocalDeviceAction(type = "ACCESSIBILITY_ACTION", arg1 = "scroll_up")
                )
            }
            lower == "go back" -> {
                return CommandExecutionResult(
                    updatedMemory = currentMemory,
                    spokenResponse = "Navigating back.",
                    intentName = "DEVICE_ACCESSIBILITY",
                    deviceAction = LocalDeviceAction(type = "ACCESSIBILITY_ACTION", arg1 = "back")
                )
            }
            lower == "open camera" || lower == "launch camera" -> {
                return CommandExecutionResult(
                    updatedMemory = currentMemory,
                    spokenResponse = "Opening camera.",
                    intentName = "DEVICE_CAMERA",
                    deviceAction = LocalDeviceAction(type = "OPEN_CAMERA", boolArg = false)
                )
            }
            lower == "volume up" || lower == "increase volume" -> {
                return CommandExecutionResult(
                    updatedMemory = currentMemory,
                    spokenResponse = "Increasing media volume.",
                    intentName = "DEVICE_VOLUME",
                    deviceAction = LocalDeviceAction(type = "SET_VOLUME", arg1 = "up", arg2 = "media")
                )
            }
            lower == "volume down" || lower == "decrease volume" -> {
                return CommandExecutionResult(
                    updatedMemory = currentMemory,
                    spokenResponse = "Lowering media volume.",
                    intentName = "DEVICE_VOLUME",
                    deviceAction = LocalDeviceAction(type = "SET_VOLUME", arg1 = "down", arg2 = "media")
                )
            }
            lower in listOf(
                "i cannot see it", "i can't see it", "cannot see it", "can't see it",
                "where is it", "i cannot find it", "i can't find it", "cannot find it",
                "can't find it", "show options", "scan options", "scan screen options"
            ) -> {
                return CommandExecutionResult(
                    updatedMemory = currentMemory,
                    spokenResponse = "Scanning your screen for options.",
                    intentName = "SCAN_SCREEN_SUGGESTIONS"
                )
            }
            lower in listOf(
                "scan phone storage", "scan storage", "check storage",
                "scan my storage", "clean storage", "scan files"
            ) -> {
                return CommandExecutionResult(
                    updatedMemory = currentMemory,
                    spokenResponse = "Starting phone storage scan.",
                    intentName = "SCAN_STORAGE"
                )
            }
            lower in listOf("share screen", "start sharing screen", "start screen share", "live screen assist") -> {
                return CommandExecutionResult(
                    updatedMemory = currentMemory,
                    spokenResponse = "Activating live screen sharing.",
                    intentName = "START_SCREEN_SHARE"
                )
            }
            lower in listOf("stop sharing", "stop sharing screen", "stop screen share") -> {
                return CommandExecutionResult(
                    updatedMemory = currentMemory,
                    spokenResponse = "Stopping screen sharing.",
                    intentName = "STOP_SCREEN_SHARE"
                )
            }
        }

        // Fast-path: "call <contact/number>", "dial <number or *123# / star 123 hash>", "phone <name>", "ring <name>"
        val isThirdPartyVoiceCall = lower.contains("whatsapp") ||
            lower.contains("telegram") ||
            lower.contains("messenger") ||
            lower.contains("instagram")
        if (!isThirdPartyVoiceCall) {
            val callPrefixes = listOf("call ", "dial ", "phone ", "ring ")
            for (prefix in callPrefixes) {
                if (lower.startsWith(prefix)) {
                    val target = commandBody.substring(prefix.length).trim()
                    if (target.isNotBlank()) {
                        return CommandExecutionResult(
                            updatedMemory = currentMemory,
                            spokenResponse = "Placing call to $target.",
                            intentName = "DEVICE_CALL_OR_DIAL",
                            deviceAction = LocalDeviceAction(type = "CALL_OR_DIAL", arg1 = target)
                        )
                    }
                }
            }
        }

        // Fast-path: "open wifi settings", "open bluetooth settings", etc.
        if (lower.startsWith("open ") && lower.endsWith(" settings")) {
            val panel = lower.removePrefix("open ").removeSuffix(" settings").trim()
            return CommandExecutionResult(
                updatedMemory = currentMemory,
                spokenResponse = "Opening $panel settings.",
                intentName = "DEVICE_SETTINGS",
                deviceAction = LocalDeviceAction(type = "OPEN_SETTINGS", arg1 = panel)
            )
        }

        // 14. In-app Navigation commands
        when {
            lower == "open home" || lower == "home" || lower == "dashboard" -> return CommandExecutionResult(
                updatedMemory = currentMemory,
                spokenResponse = "Opening Home telemetry.",
                intentName = "NAV_HOME",
                navigateTo = AppSection.HOME
            )
            lower == "open device" || lower == "device" || lower == "device control" -> return CommandExecutionResult(
                updatedMemory = currentMemory,
                spokenResponse = "Opening Device Control Hub.",
                intentName = "NAV_DEVICE",
                navigateTo = AppSection.DEVICE
            )
            lower == "open memory" || lower == "memory" -> return CommandExecutionResult(
                updatedMemory = currentMemory,
                spokenResponse = "Opening Memory Core.",
                intentName = "NAV_MEMORY",
                navigateTo = AppSection.MEMORY
            )
            lower == "open voice console" || lower == "voice console" || lower == "console" -> return CommandExecutionResult(
                updatedMemory = currentMemory,
                spokenResponse = "Opening Voice Console.",
                intentName = "NAV_VOICE",
                navigateTo = AppSection.VOICE
            )
            lower == "open settings" || lower == "settings" -> return CommandExecutionResult(
                updatedMemory = currentMemory,
                spokenResponse = "Opening system settings.",
                intentName = "NAV_SETTINGS",
                navigateTo = AppSection.SETTINGS
            )
        }

        // 15. System status
        if (lower == "status" || lower == "system status" || lower == "jarvis status" || lower == "report" || lower == "briefing") {
            val noteCount = currentMemory.notes.size
            val pendingTasks = currentMemory.tasks.count { !it.completed }
            val researchCount = currentMemory.research.size
            return CommandExecutionResult(
                updatedMemory = currentMemory,
                spokenResponse = "Mars Jarvis Phase 2 nominal. $noteCount notes stored, $pendingTasks pending tasks, and $researchCount research logs in jarvis_data.json.",
                intentName = "SYSTEM_STATUS"
            )
        }

        // 16. Route everything else (natural language, open <app>, timers, alarms, web search, calls, multi-step) to Gemini AI Planner!
        return CommandExecutionResult(
            updatedMemory = currentMemory,
            spokenResponse = "",
            intentName = "NEEDS_AI_PLANNING"
        )
    }

    private fun buildNoteTitle(content: String): String {
        val words = content.trim().split(Regex("\\s+")).take(5)
        val joined = words.joinToString(" ")
        return if (content.trim().split(Regex("\\s+")).size > 5) "$joined..." else joined
    }

    private fun extractTags(content: String): List<String> {
        return Regex("#([A-Za-z0-9_-]+)").findAll(content)
            .map { it.groupValues[1].lowercase() }
            .distinct()
            .toList()
    }

    private fun extractTaskTitleAndPriority(raw: String): Pair<String, TaskPriority> {
        val priorityRegex = Regex("(?i)\\b(?:with\\s+)?(critical|high|medium|low)\\s+priority\\b|\\bpriority\\s+(critical|high|medium|low)\\b")
        val match = priorityRegex.find(raw)
        val priorityText = match?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
        val priority = parsePriority(priorityText ?: "") ?: TaskPriority.MEDIUM
        val cleaned = if (match != null) {
            raw.removeRange(match.range).replace(Regex("\\s{2,}"), " ").trim().trimEnd(',', '.')
        } else {
            raw
        }
        return (cleaned.ifBlank { raw }) to priority
    }

    private fun parsePriority(input: String): TaskPriority? {
        return when (input.trim().lowercase()) {
            "critical", "urgent", "p0" -> TaskPriority.CRITICAL
            "high", "important", "p1" -> TaskPriority.HIGH
            "medium", "normal", "p2" -> TaskPriority.MEDIUM
            "low", "minor", "p3" -> TaskPriority.LOW
            else -> null
        }
    }
}
