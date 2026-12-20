package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import com.example.ui.theme.CustomUiStyle
import com.example.ui.theme.UiRebuildParser
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

private const val TAG = "UiStyleRebuilder"
private const val PRIMARY_TIMEOUT_MS = 28_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

data class GeneratedUiStyleResult(
    val style: CustomUiStyle,
    val referenceBackgroundBitmap: Bitmap? = null
)

class UiStyleRebuilder(private val context: Context) {

    private val aiManager = AiManager.getInstance(context.applicationContext)

    private val chatBubbleSchema = Schema.obj(
        properties = mapOf(
            "role" to Schema.string(description = "user or assistant"),
            "text" to Schema.string(description = "Visible sample message text matching the target style or uploaded reference."),
            "timestamp" to Schema.string(description = "Optional short time label such as 09:41")
        ),
        optionalProperties = listOf("timestamp")
    )

    private val blockItemSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Exact visible card/row/chip title."),
            "subtitle" to Schema.string(description = "Optional secondary line."),
            "badge" to Schema.string(description = "Optional compact tag or metric badge."),
            "iconName" to Schema.string(description = "One of: mic, sparkle, camera, lens, storage, share, chat, bolt, notes, apps, settings, search, play, heart, bookmark, send, plus, code, globe, shield, music, video, image, clock."),
            "actionCommand" to Schema.string(description = "Optional Mars action: VOICE_MODE, NEURAL_LENS, SCAN_STORAGE, SHARE_SCREEN, OPEN_CHAT, OPEN_TRIGGERS, OPEN_NOTES, OPEN_APPS, OPEN_SETTINGS, TEACH_SKILL, or a natural voice command string."),
            "accentHex" to Schema.string(description = "Optional #RRGGBB accent color for this item.")
        ),
        optionalProperties = listOf("subtitle", "badge", "iconName", "actionCommand", "accentHex")
    )

    private val sectionBlockSchema = Schema.obj(
        properties = mapOf(
            "type" to Schema.string(description = "One of: hero, composer, prompt_suggestions, feature_grid, action_buttons, telemetry_stats, quick_protocols, active_triggers, custom_cards, chat_feed, spacer."),
            "layout" to Schema.string(description = "One of: grid_2x2, horizontal_scroll, vertical_list, compact_row, flow_chips, stacked_cards, centered_stack, bento."),
            "title" to Schema.string(description = "Section heading (empty string to omit heading)."),
            "subtitle" to Schema.string(description = "Optional section subheading."),
            "items" to Schema.array(items = blockItemSchema, description = "Exact items for prompt_suggestions, custom_cards, or overridden quick chips.")
        ),
        optionalProperties = listOf("title", "subtitle", "items")
    )

    private val styleSchema = Schema.obj(
        properties = mapOf(
            "styleName" to Schema.string(description = "Short 2-4 word name for the rebuilt UI."),
            "description" to Schema.string(description = "1-sentence summary of the rebuilt layout, geometry, and palette."),
            "primaryHex" to Schema.string(description = "Primary accent hex #RRGGBB."),
            "onPrimaryHex" to Schema.string(description = "High-contrast text/icon hex on top of primaryHex."),
            "secondaryHex" to Schema.string(description = "Secondary accent hex #RRGGBB."),
            "accentHex" to Schema.string(description = "Highlight/status/glow hex #RRGGBB."),
            "backgroundHex" to Schema.string(description = "Main screen background hex #RRGGBB."),
            "backdropEndHex" to Schema.string(description = "Gradient end background hex #RRGGBB."),
            "surfaceHex" to Schema.string(description = "App bar / surface hex #RRGGBB."),
            "cardSurfaceHex" to Schema.string(description = "Card surface hex #RRGGBB."),
            "cardElevatedHex" to Schema.string(description = "Elevated card surface hex #RRGGBB."),
            "borderHex" to Schema.string(description = "Border hex #RRGGBB."),
            "textPrimaryHex" to Schema.string(description = "Primary readable text hex #RRGGBB."),
            "textSecondaryHex" to Schema.string(description = "Secondary readable text hex #RRGGBB."),
            "inputBgHex" to Schema.string(description = "Composer input background hex #RRGGBB."),
            "inputBorderHex" to Schema.string(description = "Composer input border hex #RRGGBB."),
            "topBarBgHex" to Schema.string(description = "Top bar background hex #RRGGBB."),
            "bottomBarBgHex" to Schema.string(description = "Bottom nav background hex #RRGGBB."),
            "userBubbleHex" to Schema.string(description = "User chat bubble hex #RRGGBB."),
            "assistantBubbleHex" to Schema.string(description = "Assistant chat bubble hex #RRGGBB."),
            "backgroundPattern" to Schema.string(description = "One of: solid, vertical_gradient, radial_glow, mesh_aurora, grid_cyber, split_header, starfield, paper_grain."),
            "cardStyle" to Schema.string(description = "One of: outlined, filled_flat, elevated_shadow, glass_blur, brutalist_offset, underline_only, chat_bubble, pill_soft."),
            "showCardBorder" to Schema.boolean(description = "Whether cards display visible outlines."),
            "sharpCorners" to Schema.boolean(description = "True for sharp 0dp corners (brutalist/terminal/editorial)."),
            "cornerRadiusDp" to Schema.integer(description = "Corner radius dp between 4 and 30."),
            "borderWidthDp" to Schema.double(description = "Border width dp between 0.5 and 2.5."),
            "cardAlpha" to Schema.double(description = "Card opacity between 0.65 and 0.98."),
            "spacingDp" to Schema.integer(description = "Vertical spacing between sections in dp (6 to 24)."),
            "contentPaddingDp" to Schema.integer(description = "Horizontal screen padding in dp (8 to 24)."),
            "titleScale" to Schema.double(description = "Heading scale multiplier (0.85 to 1.45)."),
            "uppercaseHeaders" to Schema.boolean(description = "Uppercase section headers if true."),
            "letterSpacingSp" to Schema.double(description = "Heading letter spacing in sp (0.0 to 3.0)."),
            "fontStyle" to Schema.string(description = "One of: hud, clean, mono, editorial, rounded, condensed."),
            "topBar" to Schema.obj(
                properties = mapOf(
                    "style" to Schema.string(description = "One of: mars_logo, minimal_centered_pill, left_title_icons, floating_tabs, whatsapp_header, search_bar_header, editorial_large, hidden."),
                    "title" to Schema.string(description = "Header title, e.g. Mars 4o, Mars, For You, or exact title from reference."),
                    "subtitle" to Schema.string(description = "Optional header subtitle."),
                    "tabs" to Schema.array(items = Schema.string(), description = "Optional top bar tabs (e.g. Following, For You)."),
                    "showMenuButton" to Schema.boolean(),
                    "showMuteButton" to Schema.boolean(),
                    "showDeviceButton" to Schema.boolean(),
                    "showSettingsButton" to Schema.boolean(),
                    "showBellButton" to Schema.boolean(description = "Show notification bell icon top-right when reference or app style displays one."),
                    "showStatusBadge" to Schema.boolean(),
                    "compactHeight" to Schema.boolean(),
                    "showDivider" to Schema.boolean()
                ),
                optionalProperties = listOf("subtitle", "tabs", "showBellButton")
            ),
            "bottomNav" to Schema.obj(
                properties = mapOf(
                    "style" to Schema.string(description = "One of: mars_center_orb_mic, flat_minimal_bar, floating_pill_dock, tiktok_black_plus, whatsapp_pill_indicator, hidden."),
                    "showLabels" to Schema.boolean(),
                    "showCenterActionButton" to Schema.boolean(),
                    "centerButtonShape" to Schema.string(description = "One of: circle, rounded_square, pill, diamond, none."),
                    "centerButtonIcon" to Schema.string(description = "One of: mic, plus, sparkle, waveform, send."),
                    "tabLabels" to Schema.array(items = Schema.string(), description = "4 custom tab labels mapping to Home, Chat, Triggers, Settings."),
                    "floatingMarginDp" to Schema.integer(description = "0 for docked, 10..20 for floating dock."),
                    "cornerRadiusDp" to Schema.integer(description = "0 for flat bar, 24..36 for floating pill dock.")
                ),
                optionalProperties = listOf("tabLabels")
            ),
            "hero" to Schema.obj(
                properties = mapOf(
                    "style" to Schema.string(description = "One of: mars_orb_center, minimal_logo_greeting, left_gradient_greeting, chat_starter_screen, tiktok_immersive_stage, whatsapp_chat_thread, dashboard_banner, compact_strip, ascii_terminal, hidden."),
                    "showOrb" to Schema.boolean(),
                    "orbScale" to Schema.double(description = "0.25 (tiny emblem) to 1.3 (large centerpiece)."),
                    "orbPosition" to Schema.string(description = "One of: center, top_left, top_right, inline_header, hidden."),
                    "orbStyleOverride" to Schema.string(description = "One of: particle_face, sparkle_emblem, ring_pulse, minimal_dot, waveform_bars, square_avatar, diamond_emblem, hidden."),
                    "greetingTitle" to Schema.string(description = "Main greeting/headline text."),
                    "greetingSubtitle" to Schema.string(description = "Subtitle text below greeting."),
                    "greetingAlign" to Schema.string(description = "One of: center, start, end."),
                    "showStatusPill" to Schema.boolean(),
                    "statusPillText" to Schema.string(description = "Optional custom badge label."),
                    "showLiveCaption" to Schema.boolean(),
                    "showSideActionRail" to Schema.boolean(description = "True for TikTok/Reels style right-side vertical floating action rail."),
                    "sampleBubbles" to Schema.array(items = chatBubbleSchema, description = "Optional chat bubbles for chat-style UIs.")
                ),
                optionalProperties = listOf("greetingSubtitle", "statusPillText", "sampleBubbles")
            ),
            "composer" to Schema.obj(
                properties = mapOf(
                    "style" to Schema.string(description = "One of: mars_pill_dual_btn, chatgpt_floating_bar, gemini_glow_pill, whatsapp_chat_bar, terminal_prompt, tiktok_comment_bar, docked_flat."),
                    "position" to Schema.string(description = "One of: bottom_pinned, inline_middle, top_search."),
                    "placeholder" to Schema.string(description = "Input placeholder text."),
                    "showLeadingPlus" to Schema.boolean(),
                    "showMicButton" to Schema.boolean(),
                    "showWaveformIcon" to Schema.boolean(),
                    "sendButtonShape" to Schema.string(description = "One of: circle, rounded_square, pill, text_only."),
                    "cornerRadiusDp" to Schema.integer(description = "0 to 36."),
                    "elevated" to Schema.boolean(),
                    "showBorder" to Schema.boolean()
                )
            ),
            "blocks" to Schema.array(
                items = sectionBlockSchema,
                description = "Ordered list of Home sections from top to bottom. Reorder, reshape, hide, or add custom_cards to match the prompt or reference exactly."
            ),
            "outerFrameBorderHex" to Schema.string(description = "Optional glowing outer screen frame border hex #RRGGBB (e.g. neon yellow/lime border if shown in reference). Empty string if none."),
            "outerFrameBorderWidthDp" to Schema.double(description = "Outer screen frame border thickness in dp (0 if none, 2..6 for glowing edge border)."),
            "useReferenceBackground" to Schema.boolean(description = "True when an uploaded photo reference should be displayed behind the UI as the full-screen background wallpaper."),
            "referenceBackgroundAlpha" to Schema.double(description = "Opacity of the background reference image (0.35 to 0.85).")
        ),
        optionalProperties = listOf(
            "inputBgHex", "inputBorderHex", "topBarBgHex", "bottomBarBgHex",
            "userBubbleHex", "assistantBubbleHex", "showCardBorder", "sharpCorners",
            "spacingDp", "contentPaddingDp", "titleScale", "uppercaseHeaders", "letterSpacingSp",
            "outerFrameBorderHex", "outerFrameBorderWidthDp", "useReferenceBackground", "referenceBackgroundAlpha"
        )
    )

    private val restStyleSchema: JSONObject by lazy {
        fun strProp() = JSONObject().put("type", "STRING")
        fun boolProp() = JSONObject().put("type", "BOOLEAN")
        fun intProp() = JSONObject().put("type", "INTEGER")
        fun numProp() = JSONObject().put("type", "NUMBER")
        fun strArrProp() = JSONObject().put("type", "ARRAY").put("items", strProp())

        JSONObject().apply {
            put("type", "OBJECT")
            put("properties", JSONObject().apply {
                listOf(
                    "styleName", "description", "primaryHex", "onPrimaryHex", "secondaryHex",
                    "accentHex", "backgroundHex", "backdropEndHex", "surfaceHex", "cardSurfaceHex",
                    "cardElevatedHex", "borderHex", "textPrimaryHex", "textSecondaryHex",
                    "inputBgHex", "inputBorderHex", "topBarBgHex", "bottomBarBgHex",
                    "userBubbleHex", "assistantBubbleHex", "backgroundPattern", "cardStyle", "fontStyle"
                ).forEach { put(it, strProp()) }
                put("showCardBorder", boolProp())
                put("sharpCorners", boolProp())
                put("uppercaseHeaders", boolProp())
                put("cornerRadiusDp", intProp())
                put("spacingDp", intProp())
                put("contentPaddingDp", intProp())
                put("borderWidthDp", numProp())
                put("cardAlpha", numProp())
                put("titleScale", numProp())
                put("letterSpacingSp", numProp())

                put("topBar", JSONObject().put("type", "OBJECT").put("properties", JSONObject().apply {
                    put("style", strProp())
                    put("title", strProp())
                    put("subtitle", strProp())
                    put("tabs", strArrProp())
                    put("showMenuButton", boolProp())
                    put("showMuteButton", boolProp())
                    put("showDeviceButton", boolProp())
                    put("showSettingsButton", boolProp())
                    put("showBellButton", boolProp())
                    put("showStatusBadge", boolProp())
                    put("compactHeight", boolProp())
                    put("showDivider", boolProp())
                }))

                put("bottomNav", JSONObject().put("type", "OBJECT").put("properties", JSONObject().apply {
                    put("style", strProp())
                    put("showLabels", boolProp())
                    put("showCenterActionButton", boolProp())
                    put("centerButtonShape", strProp())
                    put("centerButtonIcon", strProp())
                    put("tabLabels", strArrProp())
                    put("floatingMarginDp", intProp())
                    put("cornerRadiusDp", intProp())
                }))

                put("hero", JSONObject().put("type", "OBJECT").put("properties", JSONObject().apply {
                    put("style", strProp())
                    put("showOrb", boolProp())
                    put("orbScale", numProp())
                    put("orbPosition", strProp())
                    put("orbStyleOverride", strProp())
                    put("greetingTitle", strProp())
                    put("greetingSubtitle", strProp())
                    put("greetingAlign", strProp())
                    put("showStatusPill", boolProp())
                    put("statusPillText", strProp())
                    put("showLiveCaption", boolProp())
                    put("showSideActionRail", boolProp())
                    put("sampleBubbles", JSONObject().put("type", "ARRAY").put("items", JSONObject().put("type", "OBJECT").put("properties", JSONObject().apply {
                        put("role", strProp())
                        put("text", strProp())
                        put("timestamp", strProp())
                    })))
                }))

                put("composer", JSONObject().put("type", "OBJECT").put("properties", JSONObject().apply {
                    put("style", strProp())
                    put("position", strProp())
                    put("placeholder", strProp())
                    put("showLeadingPlus", boolProp())
                    put("showMicButton", boolProp())
                    put("showWaveformIcon", boolProp())
                    put("sendButtonShape", strProp())
                    put("cornerRadiusDp", intProp())
                    put("elevated", boolProp())
                    put("showBorder", boolProp())
                }))

                put("blocks", JSONObject().put("type", "ARRAY").put("items", JSONObject().put("type", "OBJECT").put("properties", JSONObject().apply {
                    put("type", strProp())
                    put("layout", strProp())
                    put("title", strProp())
                    put("subtitle", strProp())
                    put("items", JSONObject().put("type", "ARRAY").put("items", JSONObject().put("type", "OBJECT").put("properties", JSONObject().apply {
                        put("title", strProp())
                        put("subtitle", strProp())
                        put("badge", strProp())
                        put("iconName", strProp())
                        put("actionCommand", strProp())
                        put("accentHex", strProp())
                    })))
                })))
                put("outerFrameBorderHex", strProp())
                put("outerFrameBorderWidthDp", numProp())
                put("useReferenceBackground", boolProp())
                put("referenceBackgroundAlpha", numProp())
            })
        }
    }

    private fun buildModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = styleSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            }
        )

    private val primaryModel by lazy { buildModel("gemini-4-hydrogen", ThinkingLevel.LOW) }
    private val fallbackModel by lazy { buildModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL) }

    suspend fun generateCustomStyle(
        prompt: String,
        referenceUri: Uri? = null,
        isVideoReference: Boolean = false,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): GeneratedUiStyleResult = withContext(Dispatchers.IO) {
        val cleanPrompt = prompt.trim()
        require(cleanPrompt.isNotBlank() || referenceUri != null) {
            "Enter a style prompt or attach a photo/video reference."
        }

        val referenceBitmaps = mutableListOf<Bitmap>()
        var keptBackgroundBitmap: Bitmap? = null
        var sourceMode = "prompt"
        var referenceNote = ""

        try {
            if (referenceUri != null) {
                sourceMode = if (isVideoReference) "reference_video" else "reference_photo"
                onProgress(
                    0.18f,
                    if (isVideoReference) "Scanning video reference frames..." else "Scanning uploaded reference layout..."
                )
                if (isVideoReference) {
                    referenceBitmaps.addAll(extractVideoFrames(referenceUri))
                    referenceNote = "Cloned from uploaded video reference (${referenceBitmaps.size} frames)"
                } else {
                    decodeScaledPhoto(referenceUri)?.let { referenceBitmaps.add(it) }
                    referenceNote = "Cloned from uploaded photo reference"
                }
            } else {
                val appQuery = AppStyleReferenceFetcher.detectAppStyleQuery(cleanPrompt)
                if (!appQuery.isNullOrBlank()) {
                    onProgress(0.20f, "Searching online for $appQuery UI screenshots...")
                    val fetched = AppStyleReferenceFetcher.fetchOnlineScreenshots(appQuery, maxImages = 2)
                    if (fetched.bitmaps.isNotEmpty()) {
                        referenceBitmaps.addAll(fetched.bitmaps)
                        sourceMode = "web_search_scan"
                        referenceNote = fetched.sourceSummary
                        onProgress(0.42f, "Scanning ${fetched.bitmaps.size} $appQuery screenshot(s)...")
                    } else {
                        referenceNote = "Built from prompt structure ($appQuery style)"
                    }
                }
            }

            onProgress(
                0.58f,
                "Rebuilding Home layout, header, composer & navigation..."
            )

            val hasReferenceImages = referenceBitmaps.isNotEmpty()
            val isUploadedExactClone = sourceMode == "reference_photo" || sourceMode == "reference_video"

            val systemPrompt = """
                You are Mars Jarvis FULL UI ARCHITECT — you DO NOT merely change colors!
                You COMPLETELY RESHAPE and REBUILD Mars Jarvis's entire Home screen layout, Top Bar, Hero stage, Orb presence/style, Greeting, Input Composer, Content Sections, Custom Cards, Typography, Geometry, Background pattern, and Bottom Navigation Bar to match the user's request${if (isUploadedExactClone) " and EXACTLY CLONE every visible element, text label, card, tab, icon, alignment, spacing, and layout in the attached reference" else if (hasReferenceImages) " and visually replicate the attached online app UI screenshots" else ""}.

                CRITICAL ARCHITECTURAL RULES:
                1. NEVER keep the default Mars gold HUD layout when the user requests another style! Reshape `topBar`, `hero`, `composer`, `bottomNav`, `backgroundPattern`, `cardStyle`, `fontStyle`, and `blocks` dramatically to authentically feel like the requested app or vision.
                2. Example structural fidelity (apply the SAME level of accuracy to ANY app or impossible prompt):
                   - Facebook style: LIGHT mode by default (`backgroundHex = "#F0F2F5"`, `backdropEndHex = "#F0F2F5"`, `surfaceHex = "#FFFFFF"`, `cardSurfaceHex = "#FFFFFF"`, `primaryHex = "#1877F2"`, `onPrimaryHex = "#FFFFFF"`, `textPrimaryHex = "#050505"`, `textSecondaryHex = "#65676B"`, `borderHex = "#CED0D4"`), `topBar.style = "left_title_icons"` title="facebook" `showBellButton = true` `showDivider = true`, `hero.style = "compact_strip"` `showOrb = false` `greetingTitle = "What's on your mind?"`, `composer.style = "docked_flat"` `position = "top_search"` `placeholder = "What's on your mind?"`, `blocks`: `prompt_suggestions` (`layout = "horizontal_scroll"`, title="Stories" with story items), `custom_cards` (`layout = "vertical_list"`, title="Feed" with realistic feed posts + subtitles + badges like "Like · Comment"), `bottomNav.style = "flat_minimal_bar"` `tabLabels = ["Home", "Video", "Alerts", "Menu"]` `showCenterActionButton = false`. NEVER use `"What can I help with?"` or `"Tools"` or particle face for Facebook!
                   - ChatGPT style: `backgroundHex = "#212121"` (or `#FFFFFF` light if asked), `topBar.style = "minimal_centered_pill"` with title like "Mars 4o ▾", `hero.style = "chat_starter_screen"` with `showOrb = false` or `orbStyleOverride = "minimal_dot"` (`orbScale = 0.28`), `greetingTitle = "What can I help with?"`, `composer.style = "chatgpt_floating_bar"` `position = "bottom_pinned"` `showLeadingPlus = true` `showWaveformIcon = true` `cornerRadiusDp = 28`, `bottomNav.style = "flat_minimal_bar"` (no big center gold mic!), `blocks`: `hero`, `prompt_suggestions` (`layout = "grid_2x2"` with 4 clean prompt cards), `feature_grid` (`layout = "horizontal_scroll"`).
                   - Gemini style: deep blue-black #0E1117 / #131314 (or crisp light #F8FAFD), `backgroundPattern = "mesh_aurora"`, `topBar.style = "left_title_icons"` title="Mars" subtitle="", `hero.style = "left_gradient_greeting"` `greetingAlign = "start"` `orbStyleOverride = "sparkle_emblem"` `orbPosition = "top_left"`, `greetingTitle = "Hello, Tony"`, `greetingSubtitle = "How can I help today?"`, `composer.style = "gemini_glow_pill"` `position = "bottom_pinned"`, `blocks`: `hero`, `prompt_suggestions` (`layout = "horizontal_scroll"`), `feature_grid` (`layout = "compact_row"`), `telemetry_stats` (`layout = "compact_row"`).
                   - TikTok style: pure `#000000`, `primaryHex = "#FE2C55"`, `accentHex = "#25F4EE"`, `topBar.style = "floating_tabs"` `tabs = ["Following", "For You"]`, `hero.style = "tiktok_immersive_stage"` `showSideActionRail = true` `showOrb = false` `greetingAlign = "start"`, `bottomNav.style = "tiktok_black_plus"` `centerButtonShape = "rounded_square"` `centerButtonIcon = "plus"` `showCenterActionButton = true` `tabLabels = ["Home", "Chat", "Inbox", "Profile"]`, `composer.style = "tiktok_comment_bar"` `position = "bottom_pinned"`.
                   - WhatsApp style: deep `#0B141A` dark or `#ECE5DD` light, `primaryHex = "#00A884"`, `topBar.style = "whatsapp_header"` title="Mars Jarvis" subtitle="online", `hero.style = "whatsapp_chat_thread"` with realistic `sampleBubbles`, `composer.style = "whatsapp_chat_bar"` `position = "bottom_pinned"` `showLeadingPlus = true` `showMicButton = true`, `bottomNav.style = "whatsapp_pill_indicator"` `showCenterActionButton = false`, `blocks`: `chat_feed`, `hero`, `feature_grid` (`layout = "vertical_list"`).
                   - Impossible / creative / brutalist / retro / terminal / sci-fi prompts: invent bold `sharpCorners`, `cardStyle = "brutalist_offset"` or `"underline_only"` or `"glass_blur"`, `fontStyle = "mono"` / `"editorial"` / `"condensed"`, `backgroundPattern = "grid_cyber"` / `"starfield"` / `"paper_grain"`, and expressive `custom_cards`!
                ${if (isUploadedExactClone) """
                3. EXACT REFERENCE CLONING MODE (HIGHEST PRIORITY):
                   - Carefully scan EVERY visible region of the attached photo/video from top to bottom.
                   - Copy EVERY exact visible title, greeting (e.g. exact uppercase name/handle text), tab name, button label, placeholder text, stat, and card text into `topBar`, `hero`, `composer`, `bottomNav`, and `blocks` (`custom_cards` + `prompt_suggestions` + `sampleBubbles`).
                   - If the reference has a portrait, anime character, artwork, or wallpaper background, set `useReferenceBackground = true` and `referenceBackgroundAlpha = 0.62` (keep cards slightly translucent so the background art shines through clearly).
                   - If the reference has a glowing neon/colored outer border framing the screen edges, set `outerFrameBorderHex` to that exact color and `outerFrameBorderWidthDp` to `3.0`..`4.5`.
                   - If the reference shows a bell/notification icon top-right, set `topBar.showBellButton = true`.
                   - If the reference shows a glowing diamond/rotated-square emblem or concentric rings, set `hero.orbStyleOverride = "diamond_emblem"` and `hero.showOrb = true`.
                   - Match exact dark vs light polarity, exact colors, border presence/thickness, corner radius, spacing, alignment, and component order.
                   - Every clickable `custom_cards` item should carry a useful `actionCommand` (VOICE_MODE, NEURAL_LENS, SCAN_STORAGE, SHARE_SCREEN, OPEN_CHAT, OPEN_TRIGGERS, OPEN_NOTES, OPEN_APPS, OPEN_SETTINGS, or a short natural prompt matching the card).
                """ else ""}
                4. NEVER leak `"What can I help with?"` into non-ChatGPT styles, and NEVER leak `"Tools"`, `"Quick Prompts"`, `"0 Notes / 0 Triggers"`, or the Mars particle face unless the prompt actually calls for them.
                5. Contrast rule: ALWAYS keep `textPrimaryHex` strongly readable over `backgroundHex` and `cardSurfaceHex`, and `onPrimaryHex` readable over `primaryHex`.
                6. Always output 3..7 meaningful `blocks` matching the target layout order, populated with realistic `items` for every `prompt_suggestions` / `custom_cards` / `feature_grid` / `quick_protocols` block. Output ONLY valid JSON conforming to the schema.
            """.trimIndent()

            val userMessage = buildString {
                if (cleanPrompt.isNotBlank()) {
                    appendLine("User Style Request: $cleanPrompt")
                } else {
                    appendLine("User Style Request: Clone EVERY single exact visible element, text label, card, tab, icon, layout order, shape, outer glowing border, background artwork, and color from the attached reference.")
                }
                if (hasReferenceImages) {
                    appendLine("Reference Source: $sourceMode ($referenceNote, ${referenceBitmaps.size} image(s) attached). Analyze every visible detail in the image(s) before generating the JSON blueprint.")
                }
                appendLine("Remember: Mars Jarvis keeps real actions wired behind every element (Voice, Lens, Storage, Share Screen, Chat, Triggers, Notes, Apps, Settings). Wire item actionCommand cleanly.")
            }

            // Use Firebase AI Logic FIRST (reliable multimodal + strict JSON schema, zero key/safety-screening stalls).
            // Fall back to provider-routed API keys only if Firebase AI itself fails.
            val rawJson = try {
                callFirebaseAiStyle(systemPrompt, userMessage, referenceBitmaps)
            } catch (e: CancellationException) {
                throw e
            } catch (firebaseErr: Exception) {
                Log.w(TAG, "Firebase AI style builder failed (${firebaseErr.message}); falling back to AiManager routing.")
                aiManager.generateWithProviderRouting(
                    systemPrompt = systemPrompt,
                    userMessage = userMessage,
                    imageBitmaps = referenceBitmaps,
                    responseMimeType = "application/json",
                    responseSchemaJson = restStyleSchema,
                    maxTokens = 4096,
                    firebaseBuiltInFallback = null
                )
            }

            onProgress(0.86f, "Reshaping Home, bars & components...")
            val parsedStyle = UiRebuildParser.parseStyleJson(
                rawText = rawJson,
                fallbackPrompt = cleanPrompt,
                sourceMode = sourceMode,
                referenceNote = referenceNote
            )

            // Keep an in-memory copy of the uploaded photo reference as a temporary background wallpaper when appropriate
            if (sourceMode == "reference_photo" && parsedStyle.useReferenceBackground && referenceBitmaps.isNotEmpty()) {
                val src = referenceBitmaps.first()
                keptBackgroundBitmap = runCatching {
                    src.copy(src.config ?: Bitmap.Config.ARGB_8888, false)
                }.getOrNull()
            }

            GeneratedUiStyleResult(
                style = parsedStyle,
                referenceBackgroundBitmap = keptBackgroundBitmap
            )
        } finally {
            referenceBitmaps.forEach { bmp ->
                if (bmp !== keptBackgroundBitmap && !bmp.isRecycled) bmp.recycle()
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
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { streamCollect(primaryModel, promptContent) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary UI architect timed out; trying fallback model", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || Regex("\\b(?:400|401|403)\\b").containsMatchIn(msg)) throw e
            Log.w(TAG, "Primary UI architect hit transient error; trying fallback model", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { streamCollect(fallbackModel, promptContent) }
    }

    private suspend fun streamCollect(
        model: GenerativeModel,
        promptContent: com.google.firebase.ai.type.Content
    ): String {
        val sb = StringBuilder()
        model.generateContentStream(promptContent).collect { chunk ->
            chunk.text?.let { sb.append(it) }
        }
        return sb.toString()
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
