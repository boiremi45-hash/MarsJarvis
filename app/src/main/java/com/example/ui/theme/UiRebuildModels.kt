package com.example.ui.theme

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.security.MessageDigest
import java.util.Locale

internal data class UiRebuildStylePayload(
    val styleName: String? = null,
    val description: String? = null,
    val primaryHex: String? = null,
    val onPrimaryHex: String? = null,
    val secondaryHex: String? = null,
    val accentHex: String? = null,
    val backgroundHex: String? = null,
    val backdropEndHex: String? = null,
    val surfaceHex: String? = null,
    val cardSurfaceHex: String? = null,
    val cardElevatedHex: String? = null,
    val borderHex: String? = null,
    val textPrimaryHex: String? = null,
    val textSecondaryHex: String? = null,
    val cornerRadiusDp: Int? = null,
    val borderWidthDp: Double? = null,
    val cardAlpha: Double? = null,
    val fontStyle: String? = null
)

data class CustomUiStyle(
    val id: String = "default",
    val styleName: String = "Mars Gold Default",
    val description: String = "Pure obsidian black with glowing gold HUD accents.",
    val primaryHex: String = "#FFD700",
    val onPrimaryHex: String = "#000000",
    val secondaryHex: String = "#FFC300",
    val accentHex: String = "#00FF88",
    val backgroundHex: String = "#000000",
    val backdropEndHex: String = "#0B0B0B",
    val surfaceHex: String = "#0B0B0B",
    val cardSurfaceHex: String = "#1A1A1A",
    val cardElevatedHex: String = "#242424",
    val borderHex: String = "#FFD700",
    val textPrimaryHex: String = "#FFFFFF",
    val textSecondaryHex: String = "#D6C79C",
    val cornerRadiusDp: Int = 18,
    val borderWidthDp: Float = 1f,
    val cardAlpha: Float = 0.92f,
    val fontStyle: String = "hud",
    val isCustomActive: Boolean = false
) {
    val primaryColor: Color get() = parseHexColor(primaryHex, GoldPrimary)
    val onPrimaryColor: Color get() = parseHexColor(onPrimaryHex, ObsidianVoid)
    val secondaryColor: Color get() = parseHexColor(secondaryHex, GoldAmber)
    val accentColor: Color get() = parseHexColor(accentHex, OrbEmerald)
    val backgroundColor: Color get() = parseHexColor(backgroundHex, ObsidianVoid)
    val backdropEndColor: Color get() = parseHexColor(backdropEndHex, DeepSpaceSurface)
    val surfaceColor: Color get() = parseHexColor(surfaceHex, DeepSpaceSurface)
    val cardSurfaceColor: Color get() = parseHexColor(cardSurfaceHex, HudGlassPanel).copy(alpha = cardAlpha.coerceIn(0.6f, 1f))
    val cardElevatedColor: Color get() = parseHexColor(cardElevatedHex, HudGlassPanelElevated).copy(alpha = (cardAlpha + 0.04f).coerceIn(0.65f, 1f))
    val borderColor: Color get() = parseHexColor(borderHex, GoldPrimary).copy(alpha = if (isCustomActive) 0.65f else 0.45f)
    val textPrimaryColor: Color get() = parseHexColor(textPrimaryHex, TextPrimary)
    val textSecondaryColor: Color get() = parseHexColor(textSecondaryHex, TextSecondary)

    companion object {
        val DEFAULT = CustomUiStyle()

        fun parseHexColor(hex: String, fallback: Color): Color {
            val clean = hex.trim().removePrefix("#")
            val parsedLong = when (clean.length) {
                6 -> clean.toLongOrNull(16)?.let { 0xFF000000L or it }
                8 -> clean.toLongOrNull(16)
                else -> null
            } ?: return fallback
            return Color(parsedLong)
        }
    }
}

data class UiRebuildState(
    val isUnlocked: Boolean = false,
    val unlockError: String? = null,
    val isTransforming: Boolean = false,
    val transformProgress: Float = 0f,
    val transformStatus: String = "",
    val rebuildError: String? = null,
    val activeCustomStyle: CustomUiStyle? = null,
    val lastPromptUsed: String = "",
    val lastReferenceLabel: String = ""
)

object UiRebuildKeyVerifier {
    // SHA-256 hash of the owner-issued access key so plaintext is never stored in UI code or strings.
    private const val EXPECTED_KEY_SHA256 = "7a495eb540c518c6038e8a7173448f90641be615b272dd9bf9b82965df938c99"

    fun verify(candidateKey: String): Boolean {
        val trimmed = candidateKey.trim()
        if (trimmed.isEmpty()) return false
        val digest = MessageDigest.getInstance("SHA-256").digest(trimmed.toByteArray(Charsets.UTF_8))
        val hex = buildString(digest.size * 2) {
            for (b in digest) {
                append(String.format(Locale.US, "%02x", b))
            }
        }
        return constantTimeEquals(hex, EXPECTED_KEY_SHA256)
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }
}

object UiRebuildParser {
    private val hexRegex = Regex("^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$")
    private val moshi: Moshi by lazy {
        Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    }
    private val adapter by lazy { moshi.adapter(UiRebuildStylePayload::class.java) }

    fun parseStyleJson(rawText: String, fallbackPrompt: String = ""): CustomUiStyle {
        val cleaned = rawText
            .replace(Regex("```json\\s*", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()
        val first = cleaned.indexOf('{')
        val last = cleaned.lastIndexOf('}')
        if (first < 0 || last <= first) {
            throw IllegalStateException("Could not read a valid UI style definition from AI output.")
        }
        val obj = adapter.fromJson(cleaned.substring(first, last + 1))
            ?: throw IllegalStateException("Could not parse UI style definition from AI output.")

        val rawName = obj.styleName?.trim().orEmpty()
        val styleName = rawName.ifBlank {
            fallbackPrompt.trim().take(28).ifBlank { "Custom Mars Style" }
        }.take(40)

        val description = (obj.description ?: "Custom styled Mars Jarvis interface.")
            .trim()
            .take(120)

        val primary = validHex(obj.primaryHex, "#00E5FF")
        val onPrimary = validHex(obj.onPrimaryHex, "#050A14")
        val secondary = validHex(obj.secondaryHex, primary)
        val accent = validHex(obj.accentHex, "#4ADE80")
        val bg = validHex(obj.backgroundHex, "#070B14")
        val bgEnd = validHex(obj.backdropEndHex, bg)
        val surface = validHex(obj.surfaceHex, bg)
        val cardSurface = validHex(obj.cardSurfaceHex, "#111A2C")
        val cardElevated = validHex(obj.cardElevatedHex, "#19253D")
        val border = validHex(obj.borderHex, primary)
        val textPrimary = validHex(obj.textPrimaryHex, "#F8FAFC")
        val textSecondary = validHex(obj.textSecondaryHex, "#CBD5E1")

        val cornerRadius = (obj.cornerRadiusDp ?: 18).coerceIn(4, 30)
        val borderWidth = (obj.borderWidthDp ?: 1.0).toFloat().coerceIn(0.5f, 2.5f)
        val cardAlpha = (obj.cardAlpha ?: 0.90).toFloat().coerceIn(0.65f, 0.98f)
        val fontStyle = (obj.fontStyle ?: "hud").trim().lowercase(Locale.US)
            .takeIf { it in setOf("hud", "clean", "mono", "editorial") } ?: "hud"

        return CustomUiStyle(
            id = "custom_${System.currentTimeMillis()}",
            styleName = styleName,
            description = description,
            primaryHex = primary,
            onPrimaryHex = onPrimary,
            secondaryHex = secondary,
            accentHex = accent,
            backgroundHex = bg,
            backdropEndHex = bgEnd,
            surfaceHex = surface,
            cardSurfaceHex = cardSurface,
            cardElevatedHex = cardElevated,
            borderHex = border,
            textPrimaryHex = textPrimary,
            textSecondaryHex = textSecondary,
            cornerRadiusDp = cornerRadius,
            borderWidthDp = borderWidth,
            cardAlpha = cardAlpha,
            fontStyle = fontStyle,
            isCustomActive = true
        )
    }

    private fun validHex(raw: String?, fallback: String): String {
        val candidate = raw?.trim().orEmpty()
        val withHash = if (candidate.isNotEmpty() && !candidate.startsWith("#")) "#$candidate" else candidate
        return if (hexRegex.matches(withHash)) {
            withHash.uppercase(Locale.US)
        } else {
            fallback
        }
    }
}

val LocalMarsUiStyle = compositionLocalOf { CustomUiStyle.DEFAULT }
