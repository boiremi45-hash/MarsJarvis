package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.model.LearnedActionStep
import com.example.data.model.LearnedCommandSkill
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@JsonClass(generateAdapter = true)
internal data class LearnedSkillStepPayload(
    val stepNumber: Int? = null,
    val verb: String? = null,
    val target: String? = null,
    val value: String? = null,
    val description: String? = null
)

@JsonClass(generateAdapter = true)
internal data class LearnedSkillAiPayload(
    val summary: String? = null,
    val steps: List<LearnedSkillStepPayload>? = null
)

class VideoCommandLearner(private val context: Context) {

    private val aiManager = AiManager.getInstance(context.applicationContext)

    suspend fun learnSkillFromVideo(
        videoUri: Uri,
        triggerCommand: String,
        extraNotes: String = "",
        installedApps: List<String> = emptyList(),
        onProgress: (String) -> Unit = {}
    ): LearnedCommandSkill = withContext(Dispatchers.IO) {
        val cleanTrigger = triggerCommand.trim()
        require(cleanTrigger.isNotBlank()) { "Please enter a trigger command name for this recording." }

        onProgress("Inspecting screen recording...")
        val videoName = resolveDisplayName(videoUri)
        val (durationMs, framesWithTime) = extractChronologicalFrames(videoUri)
        if (framesWithTime.isEmpty()) {
            throw IllegalStateException("Could not read video frames from the selected screen recording.")
        }

        onProgress("Analyzing ${framesWithTime.size} frames from \"$videoName\"...")

        val installedKnowledge = InstalledAppKnowledgeBase.buildInstalledAppsKnowledgePrompt(
            context = context,
            installedLabels = installedApps
        )

        val systemPrompt = """
            You are Mars Jarvis Visual Skill Learner.
            The user recorded a screen recording demonstrating how to perform the command: "$cleanTrigger".
            Carefully watch every chronological screenshot frame and reconstruct the EXACT ordered sequence of Android UI steps Mars Jarvis must perform whenever the user later speaks or types "$cleanTrigger".

            Output ONLY valid JSON:
            {
              "summary": "Clear 1-sentence summary of the learned workflow",
              "steps": [
                {
                  "stepNumber": 1,
                  "verb": "ONE OF: ${UniversalVerb.entries.joinToString(", ") { it.name }}",
                  "target": "Exact app name, visible button/menu text, contact, USSD code (e.g. *312#), or input field label",
                  "value": "Optional text to type, USSD/option choice, search query, or amount",
                  "description": "Concise step description in plain English"
                }
              ]
            }

            Important learning rules:
            - Look closely at what app opens first (Phone/Dialer, Settings, MyMTN, Airtel, Chrome, WhatsApp, YouTube, etc.) and emit OPEN first if an external app is launched.
            - If the user dials a USSD code (like *312# or *123#), use CALL target="*312#" (and then TAP/TYPE/SEND for subsequent USSD dialog prompts or menu numbers).
            - Capture every visible button tap (TAP), text input (TYPE), search (SEARCH), scroll (SCROLL_DOWN / SCROLL_UP), or send/confirm (SEND / TAP) in exact chronological order.
            - Prefer exact visible button labels seen in the video frames so Accessibility/Vision can click them accurately on replay.
        """.trimIndent()

        val timelineDesc = framesWithTime.mapIndexed { idx, pair ->
            val sec = String.format("%.1fs", pair.first / 1000.0)
            "Frame ${idx + 1} at $sec"
        }.joinToString(", ")

        val userPrompt = buildString {
            appendLine("Trigger Command Name: \"$cleanTrigger\"")
            appendLine("Video File: $videoName (${(durationMs / 1000.0).let { String.format("%.1fs", it) }})")
            appendLine("Chronological Frames Provided (${framesWithTime.size}): $timelineDesc")
            if (extraNotes.isNotBlank()) {
                appendLine("User Notes / Details: ${extraNotes.trim()}")
            }
            appendLine(installedKnowledge)
            appendLine("Analyze the frames in exact order and extract the complete replayable checklist.")
        }

        val bitmaps = framesWithTime.map { it.second }
        val rawJson = try {
            aiManager.generateWithProviderRouting(
                systemPrompt = systemPrompt,
                userMessage = userPrompt,
                imageBitmaps = bitmaps,
                responseMimeType = "application/json",
                maxTokens = 3072
            )
        } finally {
            bitmaps.forEach { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
        }

        val (summary, parsedSteps) = parseLearnedSkillJson(rawJson, cleanTrigger)
        if (parsedSteps.isEmpty()) {
            throw IllegalStateException("AI could not extract actionable steps from that screen recording. Please try a clearer recording or add notes.")
        }

        LearnedCommandSkill(
            triggerCommand = cleanTrigger,
            summary = summary,
            steps = parsedSteps,
            sourceVideoName = videoName,
            videoDurationMs = durationMs,
            framesAnalyzed = framesWithTime.size
        )
    }

    private fun extractChronologicalFrames(videoUri: Uri): Pair<Long, List<Pair<Long, Bitmap>>> {
        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<Pair<Long, Bitmap>>()
        var durationMs = 0L
        var tempCacheFile: File? = null
        try {
            tempCacheFile = openRetrieverDataSource(retriever, videoUri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(500L)
                ?: 4_000L

            val targetCount = when {
                durationMs <= 4_000L -> 4
                durationMs <= 10_000L -> 7
                durationMs <= 25_000L -> 10
                else -> 12
            }

            val stepMs = (durationMs - 300L).coerceAtLeast(200L) / (targetCount - 1).coerceAtLeast(1)
            for (i in 0 until targetCount) {
                val timeMs = (i * stepMs).coerceIn(0L, durationMs)
                val rawBmp = runCatching {
                    retriever.getFrameAtTime(timeMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull()
                    ?: runCatching {
                        retriever.getFrameAtTime(timeMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST)
                    }.getOrNull()
                    ?: runCatching { retriever.getFrameAtTime(timeMs * 1_000L) }.getOrNull()
                if (rawBmp != null) {
                    val scaled = scaleBitmapForVision(rawBmp, maxDim = 768)
                    if (scaled !== rawBmp) rawBmp.recycle()
                    frames.add(timeMs to scaled)
                }
            }
            if (frames.isEmpty()) {
                val fallbackBmp = runCatching { retriever.getFrameAtTime() }.getOrNull()
                if (fallbackBmp != null) {
                    val scaled = scaleBitmapForVision(fallbackBmp, maxDim = 768)
                    if (scaled !== fallbackBmp) fallbackBmp.recycle()
                    frames.add(0L to scaled)
                }
            }
        } finally {
            runCatching { retriever.release() }
            runCatching { tempCacheFile?.delete() }
        }
        return durationMs to frames
    }

    private fun openRetrieverDataSource(retriever: MediaMetadataRetriever, videoUri: Uri): File? {
        if (videoUri.scheme == "file" && !videoUri.path.isNullOrBlank()) {
            retriever.setDataSource(videoUri.path)
            return null
        }

        var lastError: Throwable? = null

        val pfdOk = runCatching {
            context.contentResolver.openFileDescriptor(videoUri, "r")?.use { pfd ->
                retriever.setDataSource(pfd.fileDescriptor)
                true
            } ?: false
        }.onFailure { lastError = it }.getOrDefault(false)
        if (pfdOk) return null

        val stagedFile = File(context.cacheDir, "skill_tmp_${System.currentTimeMillis()}.mp4")
        val copyOk = runCatching {
            context.contentResolver.openInputStream(videoUri)?.use { input ->
                FileOutputStream(stagedFile).use { output ->
                    input.copyTo(output)
                }
                stagedFile.length() > 0L
            } ?: false
        }.onFailure {
            lastError = it
            runCatching { stagedFile.delete() }
        }.getOrDefault(false)

        if (copyOk) {
            val fileOk = runCatching {
                retriever.setDataSource(stagedFile.absolutePath)
                true
            }.onFailure { lastError = it }.getOrDefault(false)
            if (fileOk) return stagedFile
        }
        runCatching { stagedFile.delete() }

        val ctxOk = runCatching {
            retriever.setDataSource(context, videoUri)
            true
        }.onFailure { lastError = it }.getOrDefault(false)
        if (ctxOk) return null

        throw IllegalStateException(
            "Unable to read the selected video file (${lastError?.localizedMessage ?: "access denied"}). Try using Browse Files or pick another recording."
        )
    }

    private fun scaleBitmapForVision(bmp: Bitmap, maxDim: Int): Bitmap {
        if (bmp.width <= maxDim && bmp.height <= maxDim) return bmp
        val scale = minOf(maxDim.toFloat() / bmp.width, maxDim.toFloat() / bmp.height)
        return Bitmap.createScaledBitmap(
            bmp,
            (bmp.width * scale).toInt().coerceAtLeast(1),
            (bmp.height * scale).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun resolveDisplayName(uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)?.trim()
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "screen_recording.mp4" } ?: "screen_recording.mp4"
    }

    companion object {
        private val moshi: Moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()

        private val payloadAdapter = moshi.adapter(LearnedSkillAiPayload::class.java).lenient()

        fun parseLearnedSkillJson(
            rawText: String,
            fallbackTrigger: String
        ): Pair<String, List<LearnedActionStep>> {
            val cleaned = rawText
                .replace(Regex("```json\\s*", RegexOption.IGNORE_CASE), "")
                .replace("```", "")
                .trim()
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            val jsonStr = if (start >= 0 && end > start) cleaned.substring(start, end + 1) else cleaned

            val parsed = runCatching { payloadAdapter.fromJson(jsonStr) }.getOrNull()
                ?: return ("Learned workflow for $fallbackTrigger" to emptyList())
            val summary = parsed.summary.orEmpty().trim()
                .ifBlank { "Learned workflow for \"$fallbackTrigger\"." }
            val out = mutableListOf<LearnedActionStep>()
            for (step in parsed.steps.orEmpty()) {
                val verbRaw = step.verb.orEmpty().ifBlank { "TAP" }.trim().uppercase()
                val validVerb = runCatching { UniversalVerb.valueOf(verbRaw).name }.getOrDefault(UniversalVerb.TAP.name)
                val target = step.target.orEmpty().trim()
                val value = step.value.orEmpty().trim()
                val desc = step.description.orEmpty().trim().ifBlank { "$validVerb $target".trim() }
                out.add(
                    LearnedActionStep(
                        stepNumber = step.stepNumber ?: (out.size + 1),
                        verb = validVerb,
                        target = target,
                        value = value,
                        description = desc
                    )
                )
            }
            return summary to out
        }
    }
}
