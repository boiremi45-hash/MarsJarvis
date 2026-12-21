package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.example.ui.theme.CustomUiStyle
import com.example.ui.theme.UiRebuildPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface UiRebuildOutcome {
    data class AppliedTemplate(
        val style: CustomUiStyle,
        val referenceBackgroundBitmap: Bitmap? = null
    ) : UiRebuildOutcome

    data class NeedsConfirmation(
        val preview: UiRebuildPreview
    ) : UiRebuildOutcome
}

/**
 * Real UI Rebuild engine:
 * - Uploaded photo/video -> 100% LOCAL on-device analyzer -> returns NeedsConfirmation preview
 *   (NEVER calls Gemini/OpenRouter, eliminating "content safety screening is temporarily unavailable").
 * - App name prompt -> instant offline structural template from AppStyleLibrary
 *   (NEVER fakes "Searching online").
 * - Unknown app name without reference media -> clear error telling user to upload a screenshot.
 */
class UiStyleRebuilder(private val context: Context) {

    suspend fun rebuildOrPreview(
        prompt: String,
        referenceUri: Uri? = null,
        isVideoReference: Boolean = false,
        referenceLabel: String = "",
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): UiRebuildOutcome = withContext(Dispatchers.IO) {
        val cleanPrompt = prompt.trim()
        require(cleanPrompt.isNotBlank() || referenceUri != null) {
            "Enter an app name (e.g. ChatGPT, Gemini, TikTok, WhatsApp, Spotify, Facebook) or upload a screenshot."
        }

        // Method B / C: Uploaded Photo or Video Reference -> 100% LOCAL analysis + confirmation preview
        if (referenceUri != null) {
            onProgress(0.25f, "Reading layout...")
            val preview = LocalReferenceStyleAnalyzer.analyzeReference(
                context = context,
                uri = referenceUri,
                isVideo = isVideoReference,
                promptHint = cleanPrompt,
                referenceLabel = referenceLabel
            )
            onProgress(0.75f, "Building theme preview...")
            return@withContext UiRebuildOutcome.NeedsConfirmation(preview)
        }

        // Method A: Offline Built-In App Style Library (zero network, instant full layout rebuild)
        onProgress(0.25f, "Reading layout...")
        val match = AppStyleLibrary.findTemplate(cleanPrompt)
            ?: throw IllegalStateException(
                "I don't have that template yet, upload a screenshot. Supported: ${
                    AppStyleLibrary.supportedAppNames().joinToString(", ")
                }."
            )

        onProgress(0.60f, "Building theme...")
        val stampedStyle = match.style.copy(
            id = "${match.style.id}_${System.currentTimeMillis()}"
        )
        return@withContext UiRebuildOutcome.AppliedTemplate(
            style = stampedStyle,
            referenceBackgroundBitmap = null
        )
    }
}
