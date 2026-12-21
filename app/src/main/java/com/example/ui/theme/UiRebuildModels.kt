package com.example.ui.theme

import android.graphics.Bitmap
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.security.MessageDigest
import java.util.Locale

internal data class TopBarPayload(
    val style: String? = null,
    val title: String? = null,
    val subtitle: String? = null,
    val tabs: List<String>? = null,
    val showMenuButton: Boolean? = null,
    val showMuteButton: Boolean? = null,
    val showDeviceButton: Boolean? = null,
    val showSettingsButton: Boolean? = null,
    val showBellButton: Boolean? = null,
    val showStatusBadge: Boolean? = null,
    val compactHeight: Boolean? = null,
    val showDivider: Boolean? = null
)

internal data class BottomNavPayload(
    val style: String? = null,
    val showLabels: Boolean? = null,
    val showCenterActionButton: Boolean? = null,
    val centerButtonShape: String? = null,
    val centerButtonIcon: String? = null,
    val tabLabels: List<String>? = null,
    val floatingMarginDp: Int? = null,
    val cornerRadiusDp: Int? = null
)

internal data class ChatBubblePayload(
    val role: String? = null,
    val text: String? = null,
    val timestamp: String? = null
)

internal data class HeroPayload(
    val style: String? = null,
    val showOrb: Boolean? = null,
    val orbScale: Double? = null,
    val orbPosition: String? = null,
    val orbStyleOverride: String? = null,
    val greetingTitle: String? = null,
    val greetingSubtitle: String? = null,
    val greetingAlign: String? = null,
    val showStatusPill: Boolean? = null,
    val statusPillText: String? = null,
    val showLiveCaption: Boolean? = null,
    val showSideActionRail: Boolean? = null,
    val sampleBubbles: List<ChatBubblePayload>? = null
)

internal data class ComposerPayload(
    val style: String? = null,
    val position: String? = null,
    val placeholder: String? = null,
    val showLeadingPlus: Boolean? = null,
    val showMicButton: Boolean? = null,
    val showWaveformIcon: Boolean? = null,
    val sendButtonShape: String? = null,
    val cornerRadiusDp: Int? = null,
    val elevated: Boolean? = null,
    val showBorder: Boolean? = null
)

internal data class BlockItemPayload(
    val title: String? = null,
    val subtitle: String? = null,
    val badge: String? = null,
    val iconName: String? = null,
    val actionCommand: String? = null,
    val accentHex: String? = null
)

internal data class SectionBlockPayload(
    val type: String? = null,
    val layout: String? = null,
    val title: String? = null,
    val subtitle: String? = null,
    val items: List<BlockItemPayload>? = null
)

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
    val inputBgHex: String? = null,
    val inputBorderHex: String? = null,
    val topBarBgHex: String? = null,
    val bottomBarBgHex: String? = null,
    val userBubbleHex: String? = null,
    val assistantBubbleHex: String? = null,
    val backgroundPattern: String? = null,
    val cardStyle: String? = null,
    val showCardBorder: Boolean? = null,
    val sharpCorners: Boolean? = null,
    val cornerRadiusDp: Int? = null,
    val borderWidthDp: Double? = null,
    val cardAlpha: Double? = null,
    val spacingDp: Int? = null,
    val contentPaddingDp: Int? = null,
    val titleScale: Double? = null,
    val uppercaseHeaders: Boolean? = null,
    val letterSpacingSp: Double? = null,
    val fontStyle: String? = null,
    val topBar: TopBarPayload? = null,
    val bottomNav: BottomNavPayload? = null,
    val hero: HeroPayload? = null,
    val composer: ComposerPayload? = null,
    val blocks: List<SectionBlockPayload>? = null,
    val outerFrameBorderHex: String? = null,
    val outerFrameBorderWidthDp: Double? = null,
    val useReferenceBackground: Boolean? = null,
    val referenceBackgroundAlpha: Double? = null
)

data class TopBarBlueprint(
    val style: String = "mars_logo",
    val title: String = "MARS JARVIS",
    val subtitle: String = "AI ASSISTANT // LOCAL CORE",
    val tabs: List<String> = emptyList(),
    val showMenuButton: Boolean = true,
    val showMuteButton: Boolean = true,
    val showDeviceButton: Boolean = true,
    val showSettingsButton: Boolean = true,
    val showBellButton: Boolean = false,
    val showStatusBadge: Boolean = true,
    val compactHeight: Boolean = false,
    val showDivider: Boolean = false
)

data class BottomNavBlueprint(
    val style: String = "mars_center_orb_mic",
    val showLabels: Boolean = true,
    val showCenterActionButton: Boolean = true,
    val centerButtonShape: String = "circle",
    val centerButtonIcon: String = "mic",
    val tabLabels: List<String> = listOf("Home", "Chat", "Triggers", "Settings"),
    val floatingMarginDp: Int = 0,
    val cornerRadiusDp: Int = 0
)

data class BlueprintChatBubble(
    val role: String = "assistant",
    val text: String = "",
    val timestamp: String = ""
)

data class HeroBlueprint(
    val style: String = "mars_orb_center",
    val showOrb: Boolean = true,
    val orbScale: Float = 1.0f,
    val orbPosition: String = "center",
    val orbStyleOverride: String = "particle_face",
    val greetingTitle: String = "Hello!",
    val greetingSubtitle: String = "I am Mars. How may I assist you today?",
    val greetingAlign: String = "center",
    val showStatusPill: Boolean = true,
    val statusPillText: String = "",
    val showLiveCaption: Boolean = true,
    val showSideActionRail: Boolean = false,
    val sampleBubbles: List<BlueprintChatBubble> = emptyList()
)

data class ComposerBlueprint(
    val style: String = "mars_pill_dual_btn",
    val position: String = "inline_middle",
    val placeholder: String = "Type a message...",
    val showLeadingPlus: Boolean = false,
    val showMicButton: Boolean = true,
    val showWaveformIcon: Boolean = false,
    val sendButtonShape: String = "circle",
    val cornerRadiusDp: Int = 26,
    val elevated: Boolean = true,
    val showBorder: Boolean = true
)

data class UiBlockItem(
    val title: String,
    val subtitle: String = "",
    val badge: String = "",
    val iconName: String = "sparkle",
    val actionCommand: String = "",
    val accentHex: String = ""
)

data class UiSectionBlock(
    val type: String,
    val layout: String = "vertical_list",
    val title: String = "",
    val subtitle: String = "",
    val items: List<UiBlockItem> = emptyList()
)

data class CustomUiStyle(
    val id: String = "default",
    val styleName: String = "Mars Gold Default",
    val description: String = "Pure obsidian black with glowing gold HUD accents.",
    val sourceMode: String = "prompt",
    val referenceNote: String = "",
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
    val inputBgHex: String = "#1A1A1A",
    val inputBorderHex: String = "#FFD700",
    val topBarBgHex: String = "#000000",
    val bottomBarBgHex: String = "#0B0B0B",
    val userBubbleHex: String = "#242424",
    val assistantBubbleHex: String = "#141414",
    val backgroundPattern: String = "vertical_gradient",
    val cardStyle: String = "glass_blur",
    val showCardBorder: Boolean = true,
    val sharpCorners: Boolean = false,
    val cornerRadiusDp: Int = 18,
    val borderWidthDp: Float = 1f,
    val cardAlpha: Float = 0.92f,
    val spacingDp: Int = 14,
    val contentPaddingDp: Int = 16,
    val titleScale: Float = 1.0f,
    val uppercaseHeaders: Boolean = false,
    val letterSpacingSp: Float = 0.2f,
    val fontStyle: String = "hud",
    val topBar: TopBarBlueprint = TopBarBlueprint(),
    val bottomNav: BottomNavBlueprint = BottomNavBlueprint(),
    val hero: HeroBlueprint = HeroBlueprint(),
    val composer: ComposerBlueprint = ComposerBlueprint(),
    val blocks: List<UiSectionBlock> = emptyList(),
    val outerFrameBorderHex: String = "",
    val outerFrameBorderWidthDp: Float = 0f,
    val useReferenceBackground: Boolean = false,
    val referenceBackgroundAlpha: Float = 0.52f,
    val isCustomActive: Boolean = false
) {
    val primaryColor: Color get() = parseHexColor(primaryHex, GoldPrimary)
    val onPrimaryColor: Color get() = parseHexColor(onPrimaryHex, ObsidianVoid)
    val secondaryColor: Color get() = parseHexColor(secondaryHex, GoldAmber)
    val accentColor: Color get() = parseHexColor(accentHex, OrbEmerald)
    val backgroundColor: Color get() = parseHexColor(backgroundHex, ObsidianVoid)
    val backdropEndColor: Color get() = parseHexColor(backdropEndHex, DeepSpaceSurface)
    val surfaceColor: Color get() = parseHexColor(surfaceHex, DeepSpaceSurface)
    val cardSurfaceColor: Color get() = parseHexColor(cardSurfaceHex, HudGlassPanel).copy(alpha = cardAlpha.coerceIn(0.45f, 1f))
    val cardElevatedColor: Color get() = parseHexColor(cardElevatedHex, HudGlassPanelElevated).copy(alpha = (cardAlpha + 0.04f).coerceIn(0.55f, 1f))
    val borderColor: Color get() = parseHexColor(borderHex, GoldPrimary).copy(alpha = if (isCustomActive) 0.55f else 0.45f)
    val textPrimaryColor: Color get() = parseHexColor(textPrimaryHex, TextPrimary)
    val textSecondaryColor: Color get() = parseHexColor(textSecondaryHex, TextSecondary)
    val inputBgColor: Color get() = parseHexColor(inputBgHex, cardSurfaceColor)
    val inputBorderColor: Color get() = parseHexColor(inputBorderHex, borderColor)
    val topBarBgColor: Color get() = parseHexColor(topBarBgHex, surfaceColor)
    val bottomBarBgColor: Color get() = parseHexColor(bottomBarBgHex, surfaceColor)
    val userBubbleColor: Color get() = parseHexColor(userBubbleHex, cardElevatedColor)
    val assistantBubbleColor: Color get() = parseHexColor(assistantBubbleHex, cardSurfaceColor)
    val effectiveCardCornerDp: Int get() = if (sharpCorners) 0 else cornerRadiusDp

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

data class UiRebuildPreview(
    val summaryText: String,
    val detectedColorHexes: List<String>,
    val isDark: Boolean,
    val hasOuterBorder: Boolean,
    val borderHex: String,
    val hasCenterImage: Boolean,
    val style: CustomUiStyle,
    val previewBitmap: Bitmap? = null
)

data class UiRebuildState(
    val isUnlocked: Boolean = false,
    val unlockError: String? = null,
    val isTransforming: Boolean = false,
    val transformProgress: Float = 0f,
    val transformStatus: String = "",
    val rebuildError: String? = null,
    val activeCustomStyle: CustomUiStyle? = null,
    val referenceBackgroundBitmap: Bitmap? = null,
    val pendingPreview: UiRebuildPreview? = null,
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

    private val allowedBgPatterns = setOf(
        "solid", "vertical_gradient", "radial_glow", "mesh_aurora", "grid_cyber", "split_header", "starfield", "paper_grain"
    )
    private val allowedCardStyles = setOf(
        "outlined", "filled_flat", "elevated_shadow", "glass_blur", "brutalist_offset", "underline_only", "chat_bubble", "pill_soft"
    )
    private val allowedFontStyles = setOf("hud", "clean", "mono", "editorial", "rounded", "condensed")
    private val allowedTopBarStyles = setOf(
        "mars_logo", "minimal_centered_pill", "left_title_icons", "floating_tabs", "whatsapp_header", "search_bar_header", "editorial_large", "hidden"
    )
    private val allowedBottomNavStyles = setOf(
        "mars_center_orb_mic", "flat_minimal_bar", "floating_pill_dock", "tiktok_black_plus", "whatsapp_pill_indicator", "hidden"
    )
    private val allowedCenterShapes = setOf("circle", "rounded_square", "pill", "diamond", "none")
    private val allowedCenterIcons = setOf("mic", "plus", "sparkle", "waveform", "send")
    private val allowedHeroStyles = setOf(
        "mars_orb_center", "minimal_logo_greeting", "left_gradient_greeting", "chat_starter_screen",
        "tiktok_immersive_stage", "whatsapp_chat_thread", "dashboard_banner", "compact_strip", "ascii_terminal", "hidden"
    )
    private val allowedOrbPositions = setOf("center", "top_left", "top_right", "inline_header", "hidden")
    private val allowedOrbOverrides = setOf(
        "particle_face", "sparkle_emblem", "ring_pulse", "minimal_dot", "waveform_bars", "square_avatar", "diamond_emblem", "hidden"
    )
    private val allowedAlignments = setOf("center", "start", "end")
    private val allowedComposerStyles = setOf(
        "mars_pill_dual_btn", "chatgpt_floating_bar", "gemini_glow_pill", "whatsapp_chat_bar",
        "terminal_prompt", "tiktok_comment_bar", "docked_flat"
    )
    private val allowedComposerPositions = setOf("bottom_pinned", "inline_middle", "top_search")
    private val allowedSendShapes = setOf("circle", "rounded_square", "pill", "text_only")
    private val allowedBlockTypes = setOf(
        "hero", "composer", "prompt_suggestions", "feature_grid", "action_buttons",
        "telemetry_stats", "quick_protocols", "active_triggers", "custom_cards", "chat_feed", "spacer"
    )
    private val allowedBlockLayouts = setOf(
        "grid_2x2", "horizontal_scroll", "vertical_list", "compact_row", "flow_chips", "stacked_cards", "centered_stack", "bento"
    )

    fun parseStyleJson(
        rawText: String,
        fallbackPrompt: String = "",
        sourceMode: String = "prompt",
        referenceNote: String = ""
    ): CustomUiStyle {
        val cleaned = rawText
            .replace(Regex("```json\\s*", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()
        val first = cleaned.indexOf('{')
        val last = cleaned.lastIndexOf('}')
        if (first < 0 || last <= first) {
            throw IllegalStateException("Could not read a valid UI layout definition from AI output.")
        }
        val obj = adapter.fromJson(cleaned.substring(first, last + 1))
            ?: throw IllegalStateException("Could not parse UI layout definition from AI output.")

        val rawName = obj.styleName?.trim().orEmpty()
        val styleName = rawName.ifBlank {
            fallbackPrompt.trim().take(28).ifBlank { "Custom Mars Style" }
        }.take(40)

        val description = (obj.description ?: "Custom rebuilt Mars Jarvis interface.")
            .trim()
            .take(140)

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
        val inputBg = validHex(obj.inputBgHex, cardSurface)
        val inputBorder = validHex(obj.inputBorderHex, border)
        val topBarBg = validHex(obj.topBarBgHex, bg)
        val bottomBarBg = validHex(obj.bottomBarBgHex, surface)
        val userBubble = validHex(obj.userBubbleHex, cardElevated)
        val assistantBubble = validHex(obj.assistantBubbleHex, cardSurface)

        val bgPattern = pickEnum(obj.backgroundPattern, allowedBgPatterns, "vertical_gradient")
        val cardStyle = pickEnum(obj.cardStyle, allowedCardStyles, "filled_flat")
        val showCardBorder = obj.showCardBorder ?: (cardStyle in setOf("outlined", "glass_blur", "brutalist_offset"))
        val sharpCorners = obj.sharpCorners ?: (cardStyle == "brutalist_offset")
        val cornerRadius = (obj.cornerRadiusDp ?: 18).coerceIn(4, 30)
        val borderWidth = (obj.borderWidthDp ?: 1.0).toFloat().coerceIn(0.5f, 2.5f)
        val cardAlpha = (obj.cardAlpha ?: 0.90).toFloat().coerceIn(0.65f, 0.98f)
        val spacingDp = (obj.spacingDp ?: 14).coerceIn(6, 24)
        val contentPaddingDp = (obj.contentPaddingDp ?: 16).coerceIn(8, 24)
        val titleScale = (obj.titleScale ?: 1.0).toFloat().coerceIn(0.85f, 1.45f)
        val uppercaseHeaders = obj.uppercaseHeaders ?: false
        val letterSpacingSp = (obj.letterSpacingSp ?: 0.2).toFloat().coerceIn(0f, 3f)
        val fontStyle = pickEnum(obj.fontStyle, allowedFontStyles, "hud")

        val tb = obj.topBar
        val topBar = TopBarBlueprint(
            style = pickEnum(tb?.style, allowedTopBarStyles, "left_title_icons"),
            title = tb?.title?.trim()?.take(32).orEmpty().ifBlank { styleName },
            subtitle = tb?.subtitle?.trim()?.take(44).orEmpty(),
            tabs = tb?.tabs.orEmpty().map { it.trim().take(18) }.filter { it.isNotBlank() }.take(4),
            showMenuButton = tb?.showMenuButton ?: true,
            showMuteButton = tb?.showMuteButton ?: false,
            showDeviceButton = tb?.showDeviceButton ?: false,
            showSettingsButton = tb?.showSettingsButton ?: true,
            showBellButton = tb?.showBellButton ?: false,
            showStatusBadge = tb?.showStatusBadge ?: false,
            compactHeight = tb?.compactHeight ?: false,
            showDivider = tb?.showDivider ?: false
        )

        val bn = obj.bottomNav
        val rawLabels = bn?.tabLabels.orEmpty().map { it.trim().take(12) }.filter { it.isNotBlank() }
        val resolvedLabels = List(4) { i ->
            rawLabels.getOrNull(i) ?: listOf("Home", "Chat", "Triggers", "Settings")[i]
        }
        val bottomNav = BottomNavBlueprint(
            style = pickEnum(bn?.style, allowedBottomNavStyles, "flat_minimal_bar"),
            showLabels = bn?.showLabels ?: true,
            showCenterActionButton = bn?.showCenterActionButton ?: false,
            centerButtonShape = pickEnum(bn?.centerButtonShape, allowedCenterShapes, "circle"),
            centerButtonIcon = pickEnum(bn?.centerButtonIcon, allowedCenterIcons, "mic"),
            tabLabels = resolvedLabels,
            floatingMarginDp = (bn?.floatingMarginDp ?: 0).coerceIn(0, 20),
            cornerRadiusDp = (bn?.cornerRadiusDp ?: if ((bn?.floatingMarginDp ?: 0) > 0) 28 else 0).coerceIn(0, 36)
        )

        val h = obj.hero
        val sampleBubbles = h?.sampleBubbles.orEmpty()
            .mapNotNull { b ->
                val txt = b.text?.trim().orEmpty()
                if (txt.isBlank()) null
                else BlueprintChatBubble(
                    role = if (b.role?.trim()?.lowercase(Locale.US) == "user") "user" else "assistant",
                    text = txt.take(180),
                    timestamp = b.timestamp?.trim().orEmpty().take(16)
                )
            }
            .take(6)

        val hero = HeroBlueprint(
            style = pickEnum(h?.style, allowedHeroStyles, "minimal_logo_greeting"),
            showOrb = h?.showOrb ?: true,
            orbScale = (h?.orbScale ?: 0.72).toFloat().coerceIn(0.25f, 1.3f),
            orbPosition = pickEnum(h?.orbPosition, allowedOrbPositions, "center"),
            orbStyleOverride = pickEnum(h?.orbStyleOverride, allowedOrbOverrides, "particle_face"),
            greetingTitle = h?.greetingTitle?.trim()?.take(60).orEmpty().ifBlank { styleName },
            greetingSubtitle = h?.greetingSubtitle?.trim()?.take(110).orEmpty(),
            greetingAlign = pickEnum(h?.greetingAlign, allowedAlignments, "center"),
            showStatusPill = h?.showStatusPill ?: false,
            statusPillText = h?.statusPillText?.trim()?.take(36).orEmpty(),
            showLiveCaption = h?.showLiveCaption ?: true,
            showSideActionRail = h?.showSideActionRail ?: false,
            sampleBubbles = sampleBubbles
        )

        val c = obj.composer
        val composer = ComposerBlueprint(
            style = pickEnum(c?.style, allowedComposerStyles, "chatgpt_floating_bar"),
            position = pickEnum(c?.position, allowedComposerPositions, "bottom_pinned"),
            placeholder = c?.placeholder?.trim()?.take(48).orEmpty().ifBlank { "Message Mars" },
            showLeadingPlus = c?.showLeadingPlus ?: true,
            showMicButton = c?.showMicButton ?: true,
            showWaveformIcon = c?.showWaveformIcon ?: false,
            sendButtonShape = pickEnum(c?.sendButtonShape, allowedSendShapes, "circle"),
            cornerRadiusDp = (c?.cornerRadiusDp ?: 26).coerceIn(0, 36),
            elevated = c?.elevated ?: true,
            showBorder = c?.showBorder ?: true
        )

        val parsedBlocks = obj.blocks.orEmpty()
            .mapNotNull { blk ->
                val t = pickEnum(blk.type, allowedBlockTypes, "")
                if (t.isBlank()) return@mapNotNull null
                val items = blk.items.orEmpty()
                    .mapNotNull { item ->
                        val title = item.title?.trim().orEmpty()
                        if (title.isBlank()) null
                        else UiBlockItem(
                            title = title.take(56),
                            subtitle = item.subtitle?.trim().orEmpty().take(90),
                            badge = item.badge?.trim().orEmpty().take(20),
                            iconName = item.iconName?.trim()?.lowercase(Locale.US).orEmpty().ifBlank { "sparkle" },
                            actionCommand = item.actionCommand?.trim().orEmpty().take(120),
                            accentHex = item.accentHex?.trim().orEmpty().takeIf { hexRegex.matches(if (it.startsWith("#")) it else "#$it") }
                                ?.let { if (it.startsWith("#")) it.uppercase(Locale.US) else "#${it.uppercase(Locale.US)}" }
                                .orEmpty()
                        )
                    }
                    .take(10)
                UiSectionBlock(
                    type = t,
                    layout = pickEnum(blk.layout, allowedBlockLayouts, "vertical_list"),
                    title = blk.title?.trim().orEmpty().take(48),
                    subtitle = blk.subtitle?.trim().orEmpty().take(80),
                    items = items
                )
            }
            .take(12)

        val effectiveBlocks = if (parsedBlocks.isNotEmpty()) {
            parsedBlocks
        } else {
            listOf(
                UiSectionBlock(type = "hero", layout = "centered_stack"),
                UiSectionBlock(type = "feature_grid", layout = "grid_2x2", title = "Tools"),
                UiSectionBlock(type = "telemetry_stats", layout = "compact_row"),
                UiSectionBlock(type = "quick_protocols", layout = "flow_chips", title = "Quick Prompts"),
                UiSectionBlock(type = "active_triggers", layout = "vertical_list", title = "Active Triggers")
            )
        }

        return CustomUiStyle(
            id = "custom_${System.currentTimeMillis()}",
            styleName = styleName,
            description = description,
            sourceMode = sourceMode,
            referenceNote = referenceNote.trim().take(120),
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
            inputBgHex = inputBg,
            inputBorderHex = inputBorder,
            topBarBgHex = topBarBg,
            bottomBarBgHex = bottomBarBg,
            userBubbleHex = userBubble,
            assistantBubbleHex = assistantBubble,
            backgroundPattern = bgPattern,
            cardStyle = cardStyle,
            showCardBorder = showCardBorder,
            sharpCorners = sharpCorners,
            cornerRadiusDp = cornerRadius,
            borderWidthDp = borderWidth,
            cardAlpha = cardAlpha,
            spacingDp = spacingDp,
            contentPaddingDp = contentPaddingDp,
            titleScale = titleScale,
            uppercaseHeaders = uppercaseHeaders,
            letterSpacingSp = letterSpacingSp,
            fontStyle = fontStyle,
            topBar = topBar,
            bottomNav = bottomNav,
            hero = hero,
            composer = composer,
            blocks = effectiveBlocks,
            outerFrameBorderHex = obj.outerFrameBorderHex?.trim().orEmpty()
                .takeIf { it.isNotBlank() }
                ?.let { validHex(it, "") }
                .orEmpty(),
            outerFrameBorderWidthDp = (obj.outerFrameBorderWidthDp ?: 0.0).toFloat().coerceIn(0f, 8f),
            useReferenceBackground = obj.useReferenceBackground ?: (sourceMode == "reference_photo"),
            referenceBackgroundAlpha = (obj.referenceBackgroundAlpha ?: 0.56).toFloat().coerceIn(0.25f, 0.90f),
            isCustomActive = true
        )
    }

    private fun pickEnum(raw: String?, allowed: Set<String>, fallback: String): String {
        val candidate = raw?.trim()?.lowercase(Locale.US)?.replace('-', '_')?.replace(' ', '_').orEmpty()
        return if (candidate in allowed) candidate else fallback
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
