package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Mars Jarvis Gold Premium + Smart Green Orb Color System
val ObsidianVoid = Color(0xFF000000)          // Pure Black background
val DeepSpaceSurface = Color(0xFF0B0B0B)      // Elevated Pure Black
val HudGlassPanel = Color(0xEB1A1A1A)         // Secondary Dark Grey #1A1A1A
val HudGlassPanelElevated = Color(0xF5242424) // Elevated Dark Grey card

val GoldPrimary = Color(0xFFFFD700)           // Primary Glowing Gold #FFD700
val GoldAmber = Color(0xFFFFC300)             // Rich Gold #FFC300
val GoldGlow = Color(0x66FFD700)              // Soft Gold shadow/halo
val GoldContainer = Color(0x2BFFD700)         // Subtle Gold chip/badge fill

val HudBorderCyan = Color(0x73FFD700)         // Gold border accent
val HudBorderMuted = Color(0x33FFD700)        // Muted gold hairline border

// Mapped semantic tokens so all existing & new HUD screens glow Gold on Pure Black
val ArcCyan = GoldPrimary
val ArcCyanSoft = Color(0xFFFFEA75)
val ArcCyanContainer = GoldContainer

val MarsEmber = GoldAmber
val MarsEmberSoft = Color(0xFFFFD95E)
val MarsEmberContainer = Color(0x2EFFC300)

val OrbEmerald = Color(0xFF00FF88)            // Floating Orb Idle Green #00FF88
val SignalEmerald = OrbEmerald
val SignalEmeraldContainer = Color(0x2600FF88)

val AlertAmber = Color(0xFFFFB020)
val AlertAmberContainer = Color(0x2BFFB020)

// Keep alerts warm gold-amber instead of harsh red to honor Gold UI identity
val DangerCrimson = Color(0xFFFFB800)
val DangerCrimsonContainer = Color(0x2EFFB800)

val TextPrimary = Color(0xFFFFFFFF)           // Crisp White
val TextSecondary = Color(0xFFD6C79C)         // Warm Gold-tinted light grey
val TextMuted = Color(0xFF8C8266)             // Muted warm grey

val StatusSuccessGreen = OrbEmerald           // Green for valid/saved API key status
val StatusWarningYellow = Color(0xFFFFEB3B)   // Yellow for built-in key status
val StatusErrorRed = Color(0xFFFF5252)        // Red for exact Google API key errors
