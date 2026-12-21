package com.example.ai

import com.example.ui.theme.BlueprintChatBubble
import com.example.ui.theme.BottomNavBlueprint
import com.example.ui.theme.ComposerBlueprint
import com.example.ui.theme.CustomUiStyle
import com.example.ui.theme.HeroBlueprint
import com.example.ui.theme.TopBarBlueprint
import com.example.ui.theme.UiBlockItem
import com.example.ui.theme.UiSectionBlock
import java.util.Locale

/**
 * Offline built-in full structural app style library.
 * Zero network calls, zero fake rebuilds: every template completely reshapes
 * Top Bar, Hero, Orb presence, Composer, Feed Blocks, Colors, Fonts & Bottom Nav.
 */
object AppStyleLibrary {

    data class TemplateMatch(
        val key: String,
        val style: CustomUiStyle
    )

    fun supportedAppNames(): List<String> = listOf(
        "ChatGPT", "Gemini", "TikTok", "WhatsApp", "WhatsApp Dark", "Spotify", "Facebook", "Instagram"
    )

    fun findTemplate(prompt: String): TemplateMatch? {
        val raw = prompt.trim()
        if (raw.isBlank()) return null
        val lower = raw.lowercase(Locale.US)
        val wantsDark = Regex("\\b(dark|night|black|oled|amoled)\\b").containsMatchIn(lower)
        val wantsLight = Regex("\\b(light|white|day|bright)\\b").containsMatchIn(lower)

        return when {
            lower.contains("chatgpt") || lower.contains("chat gpt") || lower.contains("openai") -> {
                if (wantsDark) TemplateMatch("chatgpt_dark", buildChatGptStyle(isDark = true))
                else TemplateMatch("chatgpt_light", buildChatGptStyle(isDark = false))
            }
            lower.contains("gemini") || lower.contains("bard") -> {
                TemplateMatch("gemini", buildGeminiStyle(isLight = wantsLight))
            }
            lower.contains("tiktok") || lower.contains("tik tok") || lower.contains("reels") -> {
                TemplateMatch("tiktok", buildTikTokStyle())
            }
            lower.contains("whatsapp") || lower.contains("whats app") -> {
                TemplateMatch(
                    if (wantsDark) "whatsapp_dark" else "whatsapp_light",
                    buildWhatsAppStyle(isDark = wantsDark)
                )
            }
            lower.contains("spotify") -> {
                TemplateMatch("spotify", buildSpotifyStyle())
            }
            lower.contains("facebook") || Regex("\\bfb\\b").containsMatchIn(lower) -> {
                TemplateMatch("facebook", buildFacebookStyle(isDark = wantsDark))
            }
            lower.contains("instagram") || Regex("\\big\\b").containsMatchIn(lower) -> {
                TemplateMatch("instagram", buildInstagramStyle(isLight = wantsLight))
            }
            else -> null
        }
    }

    private fun buildChatGptStyle(isDark: Boolean): CustomUiStyle {
        val bg = if (isDark) "#212121" else "#FFFFFF"
        val surface = if (isDark) "#171717" else "#F7F7F8"
        val card = if (isDark) "#2F2F2F" else "#F4F4F4"
        val cardElev = if (isDark) "#3A3A3A" else "#EBEBEB"
        val primary = if (isDark) "#FFFFFF" else "#0D0D0D"
        val onPrimary = if (isDark) "#0D0D0D" else "#FFFFFF"
        val secondary = if (isDark) "#B4B4B4" else "#5D5D5D"
        val border = if (isDark) "#424242" else "#E5E5E5"
        val textPri = if (isDark) "#ECECEC" else "#0D0D0D"
        val textSec = if (isDark) "#B4B4B4" else "#666666"
        return CustomUiStyle(
            id = "tpl_chatgpt_${if (isDark) "dark" else "light"}",
            styleName = if (isDark) "ChatGPT Dark" else "ChatGPT Clean Light",
            description = "Minimalist centered header, starter prompt cards, floating pill composer with + and waveform, flat minimal bottom bar.",
            sourceMode = "offline_template",
            referenceNote = "Offline Template • ChatGPT (${if (isDark) "Dark" else "Light"})",
            primaryHex = primary,
            onPrimaryHex = onPrimary,
            secondaryHex = secondary,
            accentHex = "#10A37F",
            backgroundHex = bg,
            backdropEndHex = bg,
            surfaceHex = surface,
            cardSurfaceHex = card,
            cardElevatedHex = cardElev,
            borderHex = border,
            textPrimaryHex = textPri,
            textSecondaryHex = textSec,
            inputBgHex = card,
            inputBorderHex = border,
            topBarBgHex = bg,
            bottomBarBgHex = surface,
            userBubbleHex = cardElev,
            assistantBubbleHex = bg,
            backgroundPattern = "solid",
            cardStyle = "pill_soft",
            showCardBorder = true,
            sharpCorners = false,
            cornerRadiusDp = 22,
            borderWidthDp = 1f,
            cardAlpha = 1f,
            spacingDp = 14,
            contentPaddingDp = 16,
            titleScale = 1.0f,
            uppercaseHeaders = false,
            letterSpacingSp = 0f,
            fontStyle = "clean",
            topBar = TopBarBlueprint(
                style = "minimal_centered_pill",
                title = "Mars 4o",
                subtitle = "",
                showMenuButton = true,
                showMuteButton = false,
                showDeviceButton = false,
                showSettingsButton = true,
                showBellButton = false,
                showStatusBadge = false,
                compactHeight = true,
                showDivider = false
            ),
            bottomNav = BottomNavBlueprint(
                style = "flat_minimal_bar",
                showLabels = true,
                showCenterActionButton = false,
                centerButtonShape = "none",
                centerButtonIcon = "mic",
                tabLabels = listOf("Home", "Chat", "Tasks", "Settings"),
                floatingMarginDp = 0,
                cornerRadiusDp = 0
            ),
            hero = HeroBlueprint(
                style = "chat_starter_screen",
                showOrb = false,
                orbScale = 0.28f,
                orbPosition = "hidden",
                orbStyleOverride = "minimal_dot",
                greetingTitle = "What can I help with?",
                greetingSubtitle = "",
                greetingAlign = "center",
                showStatusPill = false,
                showLiveCaption = true,
                showSideActionRail = false
            ),
            composer = ComposerBlueprint(
                style = "chatgpt_floating_bar",
                position = "bottom_pinned",
                placeholder = "Message Mars",
                showLeadingPlus = true,
                showMicButton = true,
                showWaveformIcon = true,
                sendButtonShape = "circle",
                cornerRadiusDp = 28,
                elevated = true,
                showBorder = true
            ),
            blocks = listOf(
                UiSectionBlock(type = "hero", layout = "centered_stack"),
                UiSectionBlock(
                    type = "prompt_suggestions",
                    layout = "grid_2x2",
                    title = "",
                    items = listOf(
                        UiBlockItem("Check my screen", "Inspect what's open", "", "lens", "NEURAL_LENS"),
                        UiBlockItem("Voice mode", "Talk hands-free", "", "mic", "VOICE_MODE"),
                        UiBlockItem("Scan storage", "Find junk files", "", "storage", "SCAN_STORAGE"),
                        UiBlockItem("Open triggers", "Manage automations", "", "bolt", "OPEN_TRIGGERS")
                    )
                ),
                UiSectionBlock(
                    type = "custom_cards",
                    layout = "vertical_list",
                    title = "Recent Mars Tools",
                    items = listOf(
                        UiBlockItem("Chat Console", "Full conversation history", "", "chat", "OPEN_CHAT"),
                        UiBlockItem("Memory & Notes", "Saved notes and skills", "", "notes", "OPEN_NOTES"),
                        UiBlockItem("Device Control", "Apps, volume & permissions", "", "apps", "OPEN_APPS")
                    )
                )
            ),
            isCustomActive = true
        )
    }

    private fun buildGeminiStyle(isLight: Boolean): CustomUiStyle {
        val bg = if (isLight) "#F8FAFD" else "#131314"
        val bgEnd = if (isLight) "#E8F0FE" else "#191C26"
        val surface = if (isLight) "#FFFFFF" else "#1E1F20"
        val card = if (isLight) "#FFFFFF" else "#1E1F20"
        val cardElev = if (isLight) "#F0F4F9" else "#282A2C"
        val border = if (isLight) "#D3DBE5" else "#3C4043"
        val textPri = if (isLight) "#1F1F1F" else "#E3E3E3"
        val textSec = if (isLight) "#5F6368" else "#9AA0A6"
        return CustomUiStyle(
            id = "tpl_gemini_${if (isLight) "light" else "dark"}",
            styleName = if (isLight) "Gemini Light" else "Gemini Dark Aurora",
            description = "Aurora gradient background, left-aligned greeting with sparkle emblem, glowing pill composer, horizontal suggestion cards.",
            sourceMode = "offline_template",
            referenceNote = "Offline Template • Gemini (${if (isLight) "Light" else "Dark"})",
            primaryHex = "#4C8DF6",
            onPrimaryHex = "#FFFFFF",
            secondaryHex = "#9B72CB",
            accentHex = "#D96570",
            backgroundHex = bg,
            backdropEndHex = bgEnd,
            surfaceHex = surface,
            cardSurfaceHex = card,
            cardElevatedHex = cardElev,
            borderHex = border,
            textPrimaryHex = textPri,
            textSecondaryHex = textSec,
            inputBgHex = cardElev,
            inputBorderHex = "#4C8DF6",
            topBarBgHex = bg,
            bottomBarBgHex = surface,
            userBubbleHex = cardElev,
            assistantBubbleHex = card,
            backgroundPattern = "mesh_aurora",
            cardStyle = "filled_flat",
            showCardBorder = false,
            sharpCorners = false,
            cornerRadiusDp = 24,
            borderWidthDp = 1f,
            cardAlpha = 0.94f,
            spacingDp = 16,
            contentPaddingDp = 16,
            titleScale = 1.15f,
            uppercaseHeaders = false,
            letterSpacingSp = 0f,
            fontStyle = "clean",
            topBar = TopBarBlueprint(
                style = "left_title_icons",
                title = "Mars",
                subtitle = "Gemini Layout",
                showMenuButton = true,
                showMuteButton = false,
                showDeviceButton = false,
                showSettingsButton = true,
                showBellButton = false,
                showStatusBadge = false,
                compactHeight = false,
                showDivider = false
            ),
            bottomNav = BottomNavBlueprint(
                style = "flat_minimal_bar",
                showLabels = true,
                showCenterActionButton = false,
                centerButtonShape = "none",
                centerButtonIcon = "sparkle",
                tabLabels = listOf("Home", "Chat", "Tasks", "Settings"),
                floatingMarginDp = 0,
                cornerRadiusDp = 0
            ),
            hero = HeroBlueprint(
                style = "left_gradient_greeting",
                showOrb = true,
                orbScale = 0.56f,
                orbPosition = "top_left",
                orbStyleOverride = "sparkle_emblem",
                greetingTitle = "Hello, Tony",
                greetingSubtitle = "How can I help today?",
                greetingAlign = "start",
                showStatusPill = false,
                showLiveCaption = true,
                showSideActionRail = false
            ),
            composer = ComposerBlueprint(
                style = "gemini_glow_pill",
                position = "bottom_pinned",
                placeholder = "Ask Mars",
                showLeadingPlus = true,
                showMicButton = true,
                showWaveformIcon = false,
                sendButtonShape = "circle",
                cornerRadiusDp = 30,
                elevated = true,
                showBorder = true
            ),
            blocks = listOf(
                UiSectionBlock(type = "hero", layout = "centered_stack"),
                UiSectionBlock(
                    type = "prompt_suggestions",
                    layout = "horizontal_scroll",
                    title = "Try with Mars",
                    items = listOf(
                        UiBlockItem("Explain screen", "Read what's on screen", "", "sparkle", "NEURAL_LENS"),
                        UiBlockItem("Share screen", "Live screen assistant", "", "share", "SHARE_SCREEN"),
                        UiBlockItem("Scan storage", "Clean temporary cache", "", "storage", "SCAN_STORAGE"),
                        UiBlockItem("Auto Chat", "Reply from notifications", "", "chat", "OPEN_CHAT")
                    )
                ),
                UiSectionBlock(
                    type = "feature_grid",
                    layout = "grid_2x2",
                    title = "Quick Tools",
                    items = listOf(
                        UiBlockItem("Voice Console", "Talk to Mars", "", "mic", "VOICE_MODE"),
                        UiBlockItem("Triggers", "Scheduled & active", "", "bolt", "OPEN_TRIGGERS"),
                        UiBlockItem("Memory", "Notes & learned skills", "", "notes", "OPEN_NOTES"),
                        UiBlockItem("Settings", "Orb & UI Studio", "", "settings", "OPEN_SETTINGS")
                    )
                )
            ),
            isCustomActive = true
        )
    }

    private fun buildTikTokStyle(): CustomUiStyle {
        return CustomUiStyle(
            id = "tpl_tiktok",
            styleName = "TikTok Feed",
            description = "Pure black immersive feed, floating Following | For You tabs, right-side vertical action rail, bottom + dock.",
            sourceMode = "offline_template",
            referenceNote = "Offline Template • TikTok",
            primaryHex = "#FE2C55",
            onPrimaryHex = "#FFFFFF",
            secondaryHex = "#25F4EE",
            accentHex = "#25F4EE",
            backgroundHex = "#000000",
            backdropEndHex = "#0B0B0D",
            surfaceHex = "#000000",
            cardSurfaceHex = "#161823",
            cardElevatedHex = "#222431",
            borderHex = "#2F3242",
            textPrimaryHex = "#FFFFFF",
            textSecondaryHex = "#C2C3CC",
            inputBgHex = "#1F212C",
            inputBorderHex = "#3A3C4A",
            topBarBgHex = "#000000",
            bottomBarBgHex = "#000000",
            userBubbleHex = "#FE2C55",
            assistantBubbleHex = "#161823",
            backgroundPattern = "solid",
            cardStyle = "filled_flat",
            showCardBorder = false,
            sharpCorners = false,
            cornerRadiusDp = 12,
            borderWidthDp = 1f,
            cardAlpha = 0.96f,
            spacingDp = 12,
            contentPaddingDp = 12,
            titleScale = 1.05f,
            uppercaseHeaders = false,
            letterSpacingSp = 0f,
            fontStyle = "clean",
            topBar = TopBarBlueprint(
                style = "floating_tabs",
                title = "Mars",
                subtitle = "",
                tabs = listOf("Following", "For You"),
                showMenuButton = false,
                showMuteButton = false,
                showDeviceButton = false,
                showSettingsButton = true,
                showBellButton = false,
                showStatusBadge = false,
                compactHeight = true,
                showDivider = false
            ),
            bottomNav = BottomNavBlueprint(
                style = "tiktok_black_plus",
                showLabels = true,
                showCenterActionButton = true,
                centerButtonShape = "rounded_square",
                centerButtonIcon = "plus",
                tabLabels = listOf("Home", "Chat", "Inbox", "Profile"),
                floatingMarginDp = 0,
                cornerRadiusDp = 0
            ),
            hero = HeroBlueprint(
                style = "tiktok_immersive_stage",
                showOrb = true,
                orbScale = 0.92f,
                orbPosition = "center",
                orbStyleOverride = "ring_pulse",
                greetingTitle = "@marsjarvis",
                greetingSubtitle = "Tap actions on the right or send a command below.",
                greetingAlign = "start",
                showStatusPill = false,
                showLiveCaption = true,
                showSideActionRail = true
            ),
            composer = ComposerBlueprint(
                style = "tiktok_comment_bar",
                position = "bottom_pinned",
                placeholder = "Add command...",
                showLeadingPlus = false,
                showMicButton = true,
                showWaveformIcon = false,
                sendButtonShape = "pill",
                cornerRadiusDp = 24,
                elevated = false,
                showBorder = true
            ),
            blocks = listOf(
                UiSectionBlock(type = "hero", layout = "centered_stack"),
                UiSectionBlock(
                    type = "quick_protocols",
                    layout = "flow_chips",
                    title = "",
                    items = listOf(
                        UiBlockItem("Lens", "", "", "lens", "NEURAL_LENS", "#25F4EE"),
                        UiBlockItem("Scan", "", "", "storage", "SCAN_STORAGE", "#FE2C55"),
                        UiBlockItem("Share", "", "", "share", "SHARE_SCREEN", "#25F4EE"),
                        UiBlockItem("Settings", "", "", "settings", "OPEN_SETTINGS", "#FFFFFF")
                    )
                )
            ),
            isCustomActive = true
        )
    }

    private fun buildWhatsAppStyle(isDark: Boolean): CustomUiStyle {
        val bg = if (isDark) "#0B141A" else "#ECE5DD"
        val surface = if (isDark) "#1F2C34" else "#008069"
        val topBarBg = if (isDark) "#1F2C34" else "#008069"
        val bottomBarBg = if (isDark) "#1F2C34" else "#FFFFFF"
        val card = if (isDark) "#1F2C34" else "#FFFFFF"
        val cardElev = if (isDark) "#2A3942" else "#F7F8FA"
        val userBubble = if (isDark) "#005C4B" else "#D9FDD3"
        val assistantBubble = if (isDark) "#1F2C34" else "#FFFFFF"
        val border = if (isDark) "#2A3942" else "#D6D0C8"
        val textPri = if (isDark) "#E9EDEF" else "#111B21"
        val textSec = if (isDark) "#8696A0" else "#667781"
        return CustomUiStyle(
            id = "tpl_whatsapp_${if (isDark) "dark" else "light"}",
            styleName = if (isDark) "WhatsApp Dark" else "WhatsApp Chat",
            description = "Authentic green chat header, online status, incoming/outgoing chat bubbles, rounded WhatsApp message bar, pill nav.",
            sourceMode = "offline_template",
            referenceNote = "Offline Template • WhatsApp (${if (isDark) "Dark" else "Light"})",
            primaryHex = "#00A884",
            onPrimaryHex = "#FFFFFF",
            secondaryHex = "#25D366",
            accentHex = "#25D366",
            backgroundHex = bg,
            backdropEndHex = bg,
            surfaceHex = surface,
            cardSurfaceHex = card,
            cardElevatedHex = cardElev,
            borderHex = border,
            textPrimaryHex = textPri,
            textSecondaryHex = textSec,
            inputBgHex = if (isDark) "#2A3942" else "#FFFFFF",
            inputBorderHex = border,
            topBarBgHex = topBarBg,
            bottomBarBgHex = bottomBarBg,
            userBubbleHex = userBubble,
            assistantBubbleHex = assistantBubble,
            backgroundPattern = "paper_grain",
            cardStyle = "chat_bubble",
            showCardBorder = false,
            sharpCorners = false,
            cornerRadiusDp = 16,
            borderWidthDp = 0.8f,
            cardAlpha = 0.98f,
            spacingDp = 10,
            contentPaddingDp = 12,
            titleScale = 1.0f,
            uppercaseHeaders = false,
            letterSpacingSp = 0f,
            fontStyle = "clean",
            topBar = TopBarBlueprint(
                style = "whatsapp_header",
                title = "Mars Jarvis",
                subtitle = "online",
                showMenuButton = true,
                showMuteButton = true,
                showDeviceButton = false,
                showSettingsButton = true,
                showBellButton = false,
                showStatusBadge = true,
                compactHeight = false,
                showDivider = false
            ),
            bottomNav = BottomNavBlueprint(
                style = "whatsapp_pill_indicator",
                showLabels = true,
                showCenterActionButton = false,
                centerButtonShape = "none",
                centerButtonIcon = "mic",
                tabLabels = listOf("Chats", "Voice", "Triggers", "Settings"),
                floatingMarginDp = 0,
                cornerRadiusDp = 0
            ),
            hero = HeroBlueprint(
                style = "whatsapp_chat_thread",
                showOrb = false,
                orbScale = 0.35f,
                orbPosition = "inline_header",
                orbStyleOverride = "minimal_dot",
                greetingTitle = "Mars Jarvis",
                greetingSubtitle = "online",
                greetingAlign = "start",
                showStatusPill = false,
                showLiveCaption = true,
                showSideActionRail = false,
                sampleBubbles = listOf(
                    BlueprintChatBubble("assistant", "Hey Tony! Mars Jarvis is online and ready.", "Now"),
                    BlueprintChatBubble("user", "What can you do here?", "Now"),
                    BlueprintChatBubble("assistant", "Send commands, generate images, run Auto Chat, or inspect your screen.", "Now")
                )
            ),
            composer = ComposerBlueprint(
                style = "whatsapp_chat_bar",
                position = "bottom_pinned",
                placeholder = "Message",
                showLeadingPlus = true,
                showMicButton = true,
                showWaveformIcon = false,
                sendButtonShape = "circle",
                cornerRadiusDp = 28,
                elevated = true,
                showBorder = true
            ),
            blocks = listOf(
                UiSectionBlock(type = "hero", layout = "vertical_list"),
                UiSectionBlock(
                    type = "quick_protocols",
                    layout = "flow_chips",
                    title = "Quick Actions",
                    items = listOf(
                        UiBlockItem("Scan Screen", "", "", "lens", "NEURAL_LENS"),
                        UiBlockItem("Voice Talk", "", "", "mic", "VOICE_MODE"),
                        UiBlockItem("Storage", "", "", "storage", "SCAN_STORAGE"),
                        UiBlockItem("Settings", "", "", "settings", "OPEN_SETTINGS")
                    )
                )
            ),
            isCustomActive = true
        )
    }

    private fun buildSpotifyStyle(): CustomUiStyle {
        return CustomUiStyle(
            id = "tpl_spotify",
            styleName = "Spotify Dark",
            description = "Deep charcoal canvas, signature Spotify green accents, horizontal tool cards, and vertical track-style command rows.",
            sourceMode = "offline_template",
            referenceNote = "Offline Template • Spotify",
            primaryHex = "#1DB954",
            onPrimaryHex = "#000000",
            secondaryHex = "#1ED760",
            accentHex = "#1DB954",
            backgroundHex = "#121212",
            backdropEndHex = "#000000",
            surfaceHex = "#121212",
            cardSurfaceHex = "#181818",
            cardElevatedHex = "#282828",
            borderHex = "#2E2E2E",
            textPrimaryHex = "#FFFFFF",
            textSecondaryHex = "#B3B3B3",
            inputBgHex = "#242424",
            inputBorderHex = "#3E3E3E",
            topBarBgHex = "#121212",
            bottomBarBgHex = "#121212",
            userBubbleHex = "#1DB954",
            assistantBubbleHex = "#181818",
            backgroundPattern = "vertical_gradient",
            cardStyle = "filled_flat",
            showCardBorder = false,
            sharpCorners = false,
            cornerRadiusDp = 10,
            borderWidthDp = 0.8f,
            cardAlpha = 0.96f,
            spacingDp = 14,
            contentPaddingDp = 14,
            titleScale = 1.15f,
            uppercaseHeaders = false,
            letterSpacingSp = 0f,
            fontStyle = "clean",
            topBar = TopBarBlueprint(
                style = "left_title_icons",
                title = "Good day",
                subtitle = "Mars Jarvis",
                showMenuButton = true,
                showMuteButton = true,
                showDeviceButton = false,
                showSettingsButton = true,
                showBellButton = true,
                showStatusBadge = false,
                compactHeight = false,
                showDivider = false
            ),
            bottomNav = BottomNavBlueprint(
                style = "flat_minimal_bar",
                showLabels = true,
                showCenterActionButton = false,
                centerButtonShape = "none",
                centerButtonIcon = "mic",
                tabLabels = listOf("Home", "Chat", "Library", "Settings"),
                floatingMarginDp = 0,
                cornerRadiusDp = 0
            ),
            hero = HeroBlueprint(
                style = "compact_strip",
                showOrb = true,
                orbScale = 0.48f,
                orbPosition = "top_right",
                orbStyleOverride = "waveform_bars",
                greetingTitle = "Mars Deck",
                greetingSubtitle = "Tap any tile to launch instantly",
                greetingAlign = "start",
                showStatusPill = false,
                showLiveCaption = true,
                showSideActionRail = false
            ),
            composer = ComposerBlueprint(
                style = "docked_flat",
                position = "bottom_pinned",
                placeholder = "What do you want Mars to do?",
                showLeadingPlus = false,
                showMicButton = true,
                showWaveformIcon = false,
                sendButtonShape = "circle",
                cornerRadiusDp = 24,
                elevated = false,
                showBorder = false
            ),
            blocks = listOf(
                UiSectionBlock(type = "hero", layout = "compact_row"),
                UiSectionBlock(
                    type = "feature_grid",
                    layout = "grid_2x2",
                    title = "Pinned",
                    items = listOf(
                        UiBlockItem("Voice Talk", "Hands-free", "", "mic", "VOICE_MODE", "#1DB954"),
                        UiBlockItem("Neural Lens", "Screen scan", "", "lens", "NEURAL_LENS", "#1ED760"),
                        UiBlockItem("Auto Chat", "Notifications", "", "chat", "OPEN_CHAT", "#1DB954"),
                        UiBlockItem("Storage Scan", "Cleanup", "", "storage", "SCAN_STORAGE", "#1ED760")
                    )
                ),
                UiSectionBlock(
                    type = "custom_cards",
                    layout = "vertical_list",
                    title = "Queue & Controls",
                    items = listOf(
                        UiBlockItem("Triggers & Tasks", "Active automations", "PLAY", "bolt", "OPEN_TRIGGERS"),
                        UiBlockItem("Memory & Notes", "30-turn log & skills", "OPEN", "notes", "OPEN_NOTES"),
                        UiBlockItem("Device Settings", "Apps, volume & orb", "CTRL", "apps", "OPEN_APPS"),
                        UiBlockItem("UI Rebuild Studio", "Change theme or reset", "MOD", "settings", "OPEN_SETTINGS")
                    )
                )
            ),
            isCustomActive = true
        )
    }

    private fun buildFacebookStyle(isDark: Boolean): CustomUiStyle {
        val bg = if (isDark) "#18191A" else "#F0F2F5"
        val surface = if (isDark) "#242526" else "#FFFFFF"
        val card = if (isDark) "#242526" else "#FFFFFF"
        val cardElev = if (isDark) "#3A3B3C" else "#E4E6EB"
        val border = if (isDark) "#3E4042" else "#CED0D4"
        val textPri = if (isDark) "#E4E6EB" else "#050505"
        val textSec = if (isDark) "#B0B3B8" else "#65676B"
        return CustomUiStyle(
            id = "tpl_facebook_${if (isDark) "dark" else "light"}",
            styleName = if (isDark) "Facebook Dark" else "Facebook Classic",
            description = "Facebook blue header with bell icon, top 'What's on your mind?' composer, horizontal Stories strip, vertical feed cards.",
            sourceMode = "offline_template",
            referenceNote = "Offline Template • Facebook (${if (isDark) "Dark" else "Light"})",
            primaryHex = "#1877F2",
            onPrimaryHex = "#FFFFFF",
            secondaryHex = "#42B72A",
            accentHex = "#1877F2",
            backgroundHex = bg,
            backdropEndHex = bg,
            surfaceHex = surface,
            cardSurfaceHex = card,
            cardElevatedHex = cardElev,
            borderHex = border,
            textPrimaryHex = textPri,
            textSecondaryHex = textSec,
            inputBgHex = cardElev,
            inputBorderHex = border,
            topBarBgHex = surface,
            bottomBarBgHex = surface,
            userBubbleHex = "#1877F2",
            assistantBubbleHex = cardElev,
            backgroundPattern = "solid",
            cardStyle = "elevated_shadow",
            showCardBorder = true,
            sharpCorners = false,
            cornerRadiusDp = 12,
            borderWidthDp = 0.8f,
            cardAlpha = 1f,
            spacingDp = 10,
            contentPaddingDp = 12,
            titleScale = 1.1f,
            uppercaseHeaders = false,
            letterSpacingSp = 0f,
            fontStyle = "clean",
            topBar = TopBarBlueprint(
                style = "left_title_icons",
                title = "facebook",
                subtitle = "",
                showMenuButton = true,
                showMuteButton = false,
                showDeviceButton = false,
                showSettingsButton = true,
                showBellButton = true,
                showStatusBadge = false,
                compactHeight = false,
                showDivider = true
            ),
            bottomNav = BottomNavBlueprint(
                style = "flat_minimal_bar",
                showLabels = true,
                showCenterActionButton = false,
                centerButtonShape = "none",
                centerButtonIcon = "mic",
                tabLabels = listOf("Home", "Chat", "Alerts", "Menu"),
                floatingMarginDp = 0,
                cornerRadiusDp = 0
            ),
            hero = HeroBlueprint(
                style = "hidden",
                showOrb = false,
                orbScale = 0.3f,
                orbPosition = "hidden",
                orbStyleOverride = "hidden",
                greetingTitle = "What's on your mind?",
                greetingSubtitle = "",
                greetingAlign = "start",
                showStatusPill = false,
                showLiveCaption = true,
                showSideActionRail = false
            ),
            composer = ComposerBlueprint(
                style = "docked_flat",
                position = "top_search",
                placeholder = "What's on your mind?",
                showLeadingPlus = false,
                showMicButton = true,
                showWaveformIcon = false,
                sendButtonShape = "pill",
                cornerRadiusDp = 24,
                elevated = false,
                showBorder = true
            ),
            blocks = listOf(
                UiSectionBlock(
                    type = "prompt_suggestions",
                    layout = "horizontal_scroll",
                    title = "Stories",
                    items = listOf(
                        UiBlockItem("Voice Talk", "Speak now", "", "mic", "VOICE_MODE"),
                        UiBlockItem("Lens Scan", "Check screen", "", "lens", "NEURAL_LENS"),
                        UiBlockItem("Share Live", "Screen assist", "", "share", "SHARE_SCREEN"),
                        UiBlockItem("Clean Space", "Scan cache", "", "storage", "SCAN_STORAGE")
                    )
                ),
                UiSectionBlock(
                    type = "custom_cards",
                    layout = "vertical_list",
                    title = "Feed",
                    items = listOf(
                        UiBlockItem(
                            "Mars Jarvis Status",
                            "Online and running under the Facebook layout. All Mars tools stay active.",
                            "Like · Comment",
                            "sparkle",
                            "OPEN_CHAT"
                        ),
                        UiBlockItem(
                            "Auto Chat Engine",
                            "Replies via Notification Listener only — fast, lightweight, and works across apps.",
                            "Open Chat",
                            "chat",
                            "OPEN_CHAT"
                        ),
                        UiBlockItem(
                            "Triggers & Device",
                            "Tap here to manage active triggers, notes, and system permissions.",
                            "Manage",
                            "bolt",
                            "OPEN_TRIGGERS"
                        )
                    )
                )
            ),
            isCustomActive = true
        )
    }

    private fun buildInstagramStyle(isLight: Boolean): CustomUiStyle {
        val bg = if (isLight) "#FFFFFF" else "#000000"
        val surface = if (isLight) "#FFFFFF" else "#000000"
        val card = if (isLight) "#FAFAFA" else "#121212"
        val border = if (isLight) "#DBDBDB" else "#262626"
        val textPri = if (isLight) "#000000" else "#FFFFFF"
        val textSec = if (isLight) "#737373" else "#A8A8A8"
        return CustomUiStyle(
            id = "tpl_instagram_${if (isLight) "light" else "dark"}",
            styleName = if (isLight) "Instagram Light" else "Instagram Dark",
            description = "Minimal top bar with heart/bell icon, horizontal Stories bar, clean feed cards, and flat bottom tab bar.",
            sourceMode = "offline_template",
            referenceNote = "Offline Template • Instagram",
            primaryHex = "#E1306C",
            onPrimaryHex = "#FFFFFF",
            secondaryHex = "#F77737",
            accentHex = "#C13584",
            backgroundHex = bg,
            backdropEndHex = bg,
            surfaceHex = surface,
            cardSurfaceHex = card,
            cardElevatedHex = card,
            borderHex = border,
            textPrimaryHex = textPri,
            textSecondaryHex = textSec,
            inputBgHex = card,
            inputBorderHex = border,
            topBarBgHex = surface,
            bottomBarBgHex = surface,
            userBubbleHex = "#E1306C",
            assistantBubbleHex = card,
            backgroundPattern = "solid",
            cardStyle = "outlined",
            showCardBorder = true,
            sharpCorners = false,
            cornerRadiusDp = 12,
            borderWidthDp = 0.8f,
            cardAlpha = 1f,
            spacingDp = 12,
            contentPaddingDp = 12,
            titleScale = 1.05f,
            uppercaseHeaders = false,
            letterSpacingSp = 0f,
            fontStyle = "clean",
            topBar = TopBarBlueprint(
                style = "left_title_icons",
                title = "Marsgram",
                subtitle = "",
                showMenuButton = false,
                showMuteButton = false,
                showDeviceButton = false,
                showSettingsButton = true,
                showBellButton = true,
                showStatusBadge = false,
                compactHeight = true,
                showDivider = true
            ),
            bottomNav = BottomNavBlueprint(
                style = "flat_minimal_bar",
                showLabels = false,
                showCenterActionButton = false,
                centerButtonShape = "none",
                centerButtonIcon = "plus",
                tabLabels = listOf("Home", "Chat", "Tasks", "Profile"),
                floatingMarginDp = 0,
                cornerRadiusDp = 0
            ),
            hero = HeroBlueprint(
                style = "hidden",
                showOrb = false,
                orbScale = 0.4f,
                orbPosition = "hidden",
                orbStyleOverride = "hidden",
                greetingTitle = "Mars",
                greetingSubtitle = "",
                greetingAlign = "start",
                showStatusPill = false,
                showLiveCaption = true,
                showSideActionRail = false
            ),
            composer = ComposerBlueprint(
                style = "tiktok_comment_bar",
                position = "bottom_pinned",
                placeholder = "Ask Mars anything...",
                showLeadingPlus = false,
                showMicButton = true,
                showWaveformIcon = false,
                sendButtonShape = "pill",
                cornerRadiusDp = 24,
                elevated = false,
                showBorder = true
            ),
            blocks = listOf(
                UiSectionBlock(
                    type = "prompt_suggestions",
                    layout = "horizontal_scroll",
                    title = "Stories",
                    items = listOf(
                        UiBlockItem("Voice", "", "", "mic", "VOICE_MODE", "#E1306C"),
                        UiBlockItem("Lens", "", "", "lens", "NEURAL_LENS", "#F77737"),
                        UiBlockItem("Share", "", "", "share", "SHARE_SCREEN", "#C13584"),
                        UiBlockItem("Storage", "", "", "storage", "SCAN_STORAGE", "#E1306C")
                    )
                ),
                UiSectionBlock(
                    type = "custom_cards",
                    layout = "vertical_list",
                    title = "Posts",
                    items = listOf(
                        UiBlockItem("marsjarvis", "All Mars voice, orb & auto-chat controls stay live under this layout.", "Open Chat", "chat", "OPEN_CHAT"),
                        UiBlockItem("triggers", "Tap to view or run active automations and reminders.", "View", "bolt", "OPEN_TRIGGERS")
                    )
                )
            ),
            isCustomActive = true
        )
    }
}
