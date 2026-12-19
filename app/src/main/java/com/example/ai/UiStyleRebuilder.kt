package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.ui.theme.CustomUiStyle
import com.example.ui.theme.UiRebuildParser
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class UiStyleRebuilder(private val context: Context) {

    private val aiManager = AiManager.getInstance(context.applicationContext)

    private val styleSchema = Schema.obj(
        properties = mapOf(
            "styleName" to Schema.string(description = "Short 2-4 word name for the rebuilt Mars Jarvis visual style."),
            "description" to Schema.string(description = "Concise 1-sentence description of the palette, shape, and mood."),
            "primaryHex" to Schema.string(description = "Main interactive accent hex color, e.g. #00E5FF."),
            "onPrimaryHex" to Schema.string(description = "High-contrast text/icon hex placed on top of primaryHex."),
            "secondaryHex" to Schema.string(description = "Secondary accent hex color."),
            "accentHex" to Schema.string(description = "Highlight/status/glow accent hex color."),
            "backgroundHex" to Schema.string(description = "Main app background hex color."),
            "backdropEndHex" to Schema.string(description = "Gradient end background hex color."),
            "surfaceHex" to Schema.string(description = "Top bar / sheet / bottom bar surface hex color."),
            "cardSurfaceHex" to Schema.string(description = "Card gradient base hex color."),
            "cardElevatedHex" to Schema.string(description = "Card gradient top elevated hex color."),
            "borderHex" to Schema.string(description = "Card and input hairline border hex color."),
            "textPrimaryHex" to Schema.string(description = "High-contrast primary text hex color."),
            "textSecondaryHex" to Schema.string(description = "Readable secondary text hex color."),
            "cornerRadiusDp" to Schema.integer(description = "Card and control corner radius in dp from 4 (sharp) to 30 (soft pill)."),
            "borderWidthDp" to Schema.double(description = "Card border thickness in dp from 0.5 to 2.5."),
            "cardAlpha" to Schema.double(description = "Card surface opacity from 0.65 (frosted glass) to 0.98 (solid)."),
            "fontStyle" to Schema.string(description = "One of: hud, clean, mono, editorial.")
        )
    )

    private val restStyleSchema: JSONObject by lazy {
        JSONObject().apply {
            put("type", "OBJECT")
            put("properties", JSONObject().apply {
                listOf(
                    "styleName", "description", "primaryHex", "onPrimaryHex", "secondaryHex",
                    "accentHex", "backgroundHex", "backdropEndHex", "surfaceHex", "cardSurfaceHex",
                    "cardElevatedHex", "borderHex", "textPrimaryHex", "textSecondaryHex", "fontStyle"
                ).forEach { key ->
                    put(key, JSONObject().put("type", "STRING"))
                }
                put("cornerRadiusDp", JSONObject().put("type", "INTEGER"))
                put("borderWidthDp", JSONObject().put("type", "NUMBER"))
                put("cardAlpha", JSONObject().put("type", "NUMBER"))
            })
        }
    }

    suspend fun generateCustomStyle(
        prompt: String,
        referenceUri: Uri? = null,
        isVideoReference: Boolean = false,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): CustomUiStyle = withContext(Dispatchers.IO) {
        val cleanPrompt = prompt.trim()
        require(cleanPrompt.isNotBlank() || referenceUri != null) {
            "Enter a style prompt or attach a photo/video reference."
        }

        val referenceBitmaps = mutableListOf<Bitmap>()
        try {
            if (referenceUri != null) {
                onProgress(0.22f, if (isVideoReference) "Reading video style frames..." else "Reading photo reference...")
                if (isVideoReference) {
                    referenceBitmaps.addAll(extractVideoFrames(referenceUri))
                } else {
                    decodeScaledPhoto(referenceUri)?.let { referenceBitmaps.add(it) }
                }
            }

            onProgress(0.52f, "Synthesizing color palette, shapes & layout...")

            val systemPrompt = """
                You are Mars Jarvis UI Style Architect.
                Design a cohesive, high-contrast Android Jetpack Compose theme inspired by the user's prompt${if (referenceBitmaps.isNotEmpty()) " and the attached visual reference" else ""}.
                Make sure:
                - All hex colors are valid 6-digit #RRGGBB values.
                - Contrast is ALWAYS crisp and readable: textPrimaryHex must contrast strongly with cardSurfaceHex and backgroundHex; onPrimaryHex must contrast strongly with primaryHex.
                - Respect light OR dark themes if the user requests them (e.g., white/cream/minimal light or obsidian/neon/cyberpunk dark).
                - Match geometry to the mood: sharp brutalist/cyber = 4..10dp, balanced modern = 14..18dp, soft glass/luxury = 22..28dp.
                - Output ONLY valid JSON matching the schema.
            """.trimIndent()

            val userMessage = buildString {
                if (cleanPrompt.isNotBlank()) {
                    appendLine("Style Prompt: $cleanPrompt")
                } else {
                    appendLine("Style Prompt: Match the exact color palette, mood, contrast, surface depth, and visual geometry of the attached reference.")
                }
                if (referenceBitmaps.isNotEmpty()) {
                    appendLine("Reference Frames Attached: ${referenceBitmaps.size} (${if (isVideoReference) "video" else "photo"})")
                }
            }

            val rawJson = aiManager.generateWithProviderRouting(
                systemPrompt = systemPrompt,
                userMessage = userMessage,
                imageBitmaps = referenceBitmaps,
                responseMimeType = "application/json",
                responseSchemaJson = restStyleSchema,
                maxTokens = 1536,
                firebaseBuiltInFallback = {
                    callFirebaseAiStyle(systemPrompt, userMessage, referenceBitmaps)
                }
            )

            onProgress(0.84f, "Applying transformation tokens...")
            UiRebuildParser.parseStyleJson(rawJson, fallbackPrompt = cleanPrompt)
        } finally {
            referenceBitmaps.forEach { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }

    private suspend fun callFirebaseAiStyle(
        systemPrompt: String,
        userMessage: String,
        bitmaps: List<Bitmap>
    ): String {
        val promptContent = content {
            bitmaps.forEach { bmp -> image(bmp) }
            text("$systemPrompt\n\n$userMessage")
        }
        val primary = Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = styleSchema
                maxOutputTokens = 2048
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            }
        )
        return try {
            val sb = StringBuilder()
            primary.generateContentStream(promptContent).collect { chunk ->
                chunk.text?.let { sb.append(it) }
            }
            sb.toString()
        } catch (_: Exception) {
            val fallback = Firebase.ai.generativeModel(
                modelName = "gemini-3.5-flash-lite",
                generationConfig = generationConfig {
                    responseMimeType = "application/json"
                    responseSchema = styleSchema
                    maxOutputTokens = 2048
                    thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
                }
            )
            val sb = StringBuilder()
            fallback.generateContentStream(promptContent).collect { chunk ->
                chunk.text?.let { sb.append(it) }
            }
            sb.toString()
        }
    }

    private fun decodeScaledPhoto(uri: Uri): Bitmap? {
        return runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            } ?: return null
            scaleDownBitmap(raw, maxDim = 768)
        }.getOrNull()
    }

    private fun extractVideoFrames(uri: Uri): List<Bitmap> {
        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<Bitmap>()
        var tempFile: File? = null
        try {
            val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
            if (pfd != null) {
                pfd.use { retriever.setDataSource(it.fileDescriptor) }
            } else {
                val out = File(context.cacheDir, "ui_ref_${System.currentTimeMillis()}.mp4")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(out).use { output -> input.copyTo(output) }
                }
                tempFile = out
                retriever.setDataSource(out.absolutePath)
            }

            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(500L) ?: 3_000L
            val count = 4
            val stepMs = (durationMs - 200L).coerceAtLeast(200L) / (count - 1)
            for (i in 0 until count) {
                val tMs = (i * stepMs).coerceIn(0L, durationMs)
                val frame = runCatching {
                    retriever.getFrameAtTime(tMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull() ?: continue
                frames.add(scaleDownBitmap(frame, maxDim = 640))
            }
        } catch (_: Exception) {
            // Return whatever frames were extracted
        } finally {
            runCatching { retriever.release() }
            tempFile?.delete()
        }
        return frames
    }

    private fun scaleDownBitmap(src: Bitmap, maxDim: Int): Bitmap {
        val w = src.width
        val h = src.height
        val largest = maxOf(w, h)
        if (largest <= maxDim || largest <= 0) return src
        val ratio = maxDim.toFloat() / largest.toFloat()
        val newW = (w * ratio).toInt().coerceAtLeast(1)
        val newH = (h * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, newW, newH, true)
        if (scaled != src) src.recycle()
        return scaled
    }
}
