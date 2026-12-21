package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.ui.theme.BottomNavBlueprint
import com.example.ui.theme.ComposerBlueprint
import com.example.ui.theme.CustomUiStyle
import com.example.ui.theme.HeroBlueprint
import com.example.ui.theme.TopBarBlueprint
import com.example.ui.theme.UiBlockItem
import com.example.ui.theme.UiRebuildPreview
import com.example.ui.theme.UiSectionBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 100% LOCAL on-device photo/video style analyzer.
 * Never calls Gemini, OpenRouter, or any external server — completely eliminates
 * "content safety screening is temporarily unavailable" errors and runs in < 2 seconds.
 */
object LocalReferenceStyleAnalyzer {

    suspend fun analyzeReference(
        context: Context,
        uri: Uri,
        isVideo: Boolean,
        promptHint: String = "",
        referenceLabel: String = ""
    ): UiRebuildPreview = withContext(Dispatchers.IO) {
        val decoded = if (isVideo) {
            extractBestVideoFrame(context, uri)
                ?: throw IllegalStateException("Could not read a clear frame from the selected video.")
        } else {
            decodeScaledPhoto(context, uri, maxDim = 960)
                ?: throw IllegalStateException("Could not open the selected image file.")
        }

        val analysisBmp = scaleCopy(decoded, maxDim = 180)
        try {
            val metrics = analyzeBitmapPixels(analysisBmp)
            val summary = buildSummaryText(metrics)
            val style = buildStyleFromMetrics(
                metrics = metrics,
                promptHint = promptHint,
                referenceLabel = referenceLabel,
                isVideo = isVideo
            )
            UiRebuildPreview(
                summaryText = summary,
                detectedColorHexes = metrics.topColors.take(5),
                isDark = metrics.isDark,
                hasOuterBorder = metrics.hasOuterBorder,
                borderHex = metrics.borderHex,
                hasCenterImage = metrics.hasCenterImage,
                style = style,
                previewBitmap = decoded
            )
        } finally {
            if (analysisBmp !== decoded && !analysisBmp.isRecycled) {
                analysisBmp.recycle()
            }
        }
    }

    internal data class LocalVisualMetrics(
        val isDark: Boolean,
        val bgHex: String,
        val surfaceHex: String,
        val primaryHex: String,
        val accentHex: String,
        val topColors: List<String>,
        val hasOuterBorder: Boolean,
        val borderHex: String,
        val borderColorName: String,
        val hasTopHeaderBand: Boolean,
        val hasCenterImage: Boolean,
        val hasBottomBarBand: Boolean
    )

    private fun analyzeBitmapPixels(bmp: Bitmap): LocalVisualMetrics {
        val w = bmp.width.coerceAtLeast(1)
        val h = bmp.height.coerceAtLeast(1)
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)

        // 1. Background polarity from interior + sampled grid
        var lumSum = 0.0
        var lumCount = 0
        val colorBuckets = HashMap<Int, Int>()
        val satBuckets = HashMap<Int, Int>()
        val hsv = FloatArray(3)

        for (y in 0 until h step 2) {
            for (x in 0 until w step 2) {
                val c = pixels[y * w + x]
                val r = AndroidColor.red(c)
                val g = AndroidColor.green(c)
                val b = AndroidColor.blue(c)
                val lum = 0.2126 * r + 0.7152 * g + 0.0722 * b
                lumSum += lum
                lumCount++

                // Quantize to 24-step buckets for crisp dominant color extraction
                val qr = ((r / 24) * 24).coerceIn(0, 255)
                val qg = ((g / 24) * 24).coerceIn(0, 255)
                val qb = ((b / 24) * 24).coerceIn(0, 255)
                val key = (qr shl 16) or (qg shl 8) or qb
                colorBuckets[key] = (colorBuckets[key] ?: 0) + 1

                AndroidColor.colorToHSV(c, hsv)
                if (hsv[1] > 0.38f && hsv[2] > 0.28f) {
                    satBuckets[key] = (satBuckets[key] ?: 0) + 1
                }
            }
        }

        val avgLum = if (lumCount > 0) lumSum / lumCount else 40.0
        val isDark = avgLum < 128.0

        val sortedColors = colorBuckets.entries.sortedByDescending { it.value }.map { it.key }
        val distinctTop = pickDistinctColors(sortedColors, maxCount = 5, minDistance = 42.0)

        val sortedVibrant = satBuckets.entries.sortedByDescending { it.value }.map { it.key }
        val primaryInt = sortedVibrant.firstOrNull()
            ?: distinctTop.firstOrNull { !isNearGray(it, avgLum) }
            ?: if (isDark) 0x00FF88 else 0x1877F2
        val accentInt = sortedVibrant.firstOrNull { colorDistance(it, primaryInt) > 55.0 }
            ?: distinctTop.firstOrNull { colorDistance(it, primaryInt) > 55.0 }
            ?: if (isDark) 0xFFD700 else 0x00A884

        // 2. Outer neon/colored border detection along 5% perimeter vs 15..25% interior ring
        val strip = (minOf(w, h) * 0.05f).roundToInt().coerceIn(2, 10)
        var borderSatSum = 0.0
        var borderCount = 0
        var borderR = 0L
        var borderG = 0L
        var borderB = 0L
        var borderVividCount = 0

        for (y in 0 until h) {
            for (x in 0 until w) {
                val onEdge = x < strip || x >= w - strip || y < strip || y >= h - strip
                if (!onEdge) continue
                val c = pixels[y * w + x]
                AndroidColor.colorToHSV(c, hsv)
                borderSatSum += hsv[1]
                borderCount++
                if (hsv[1] > 0.48f && hsv[2] > 0.45f) {
                    borderVividCount++
                    borderR += AndroidColor.red(c)
                    borderG += AndroidColor.green(c)
                    borderB += AndroidColor.blue(c)
                }
            }
        }
        val borderVividRatio = if (borderCount > 0) borderVividCount.toDouble() / borderCount else 0.0
        val avgBorderSat = if (borderCount > 0) borderSatSum / borderCount else 0.0

        var innerSatSum = 0.0
        var innerCount = 0
        val innerMinX = (w * 0.16f).toInt()
        val innerMaxX = (w * 0.84f).toInt()
        val innerMinY = (h * 0.16f).toInt()
        val innerMaxY = (h * 0.84f).toInt()
        for (y in innerMinY until innerMaxY step 3) {
            for (x in innerMinX until innerMaxX step 3) {
                AndroidColor.colorToHSV(pixels[y * w + x], hsv)
                innerSatSum += hsv[1]
                innerCount++
            }
        }
        val avgInnerSat = if (innerCount > 0) innerSatSum / innerCount else 0.0

        val hasOuterBorder = borderVividRatio > 0.22 && (avgBorderSat > avgInnerSat + 0.08 || borderVividRatio > 0.45)
        val detectedBorderInt = if (hasOuterBorder && borderVividCount > 0) {
            AndroidColor.rgb(
                (borderR / borderVividCount).toInt().coerceIn(0, 255),
                (borderG / borderVividCount).toInt().coerceIn(0, 255),
                (borderB / borderVividCount).toInt().coerceIn(0, 255)
            )
        } else 0
        val borderHex = if (hasOuterBorder) toHex(detectedBorderInt) else ""
        val borderColorName = if (hasOuterBorder) describeHueName(detectedBorderInt) else ""

        // 3. Layout zone detection (top text/header, center artwork/image, bottom bar/button)
        val topVariance = regionEdgeVariance(pixels, w, h, 0, (h * 0.18f).toInt())
        val centerVariance = regionEdgeVariance(pixels, w, h, (h * 0.20f).toInt(), (h * 0.78f).toInt())
        val bottomVariance = regionEdgeVariance(pixels, w, h, (h * 0.80f).toInt(), h)

        val bgInt = if (isDark) darken(distinctTop.firstOrNull() ?: 0x0D0F14, 0.28f) else lighten(distinctTop.firstOrNull() ?: 0xF5F6F8, 0.85f)
        val surfaceInt = if (isDark) mixColors(bgInt, 0x1E222A, 0.55f) else mixColors(bgInt, 0xFFFFFF, 0.7f)

        val swatches = (listOf(bgInt, primaryInt, accentInt) + distinctTop)
            .map { toHex(it) }
            .distinct()
            .take(5)

        return LocalVisualMetrics(
            isDark = isDark,
            bgHex = toHex(bgInt),
            surfaceHex = toHex(surfaceInt),
            primaryHex = toHex(if (hasOuterBorder) detectedBorderInt else primaryInt),
            accentHex = toHex(accentInt),
            topColors = swatches,
            hasOuterBorder = hasOuterBorder,
            borderHex = borderHex,
            borderColorName = borderColorName,
            hasTopHeaderBand = topVariance > 18.0,
            hasCenterImage = centerVariance > 22.0,
            hasBottomBarBand = bottomVariance > 15.0
        )
    }

    private fun buildSummaryText(m: LocalVisualMetrics): String {
        val parts = mutableListOf<String>()
        parts += if (m.isDark) "dark background" else "light background"
        if (m.hasOuterBorder) {
            parts += "${m.borderColorName} glowing border"
        } else {
            parts += "${describeHueName(parseRgb(m.primaryHex))} accent"
        }
        if (m.hasTopHeaderBand) parts += "top header"
        if (m.hasCenterImage) parts += "center image"
        if (m.hasBottomBarBand) parts += "bottom action bar"
        return "I see ${parts.joinToString(" + ")}. Apply this?"
    }

    private fun buildStyleFromMetrics(
        metrics: LocalVisualMetrics,
        promptHint: String,
        referenceLabel: String,
        isVideo: Boolean
    ): CustomUiStyle {
        val isDark = metrics.isDark
        val primaryRgb = parseRgb(metrics.primaryHex)
        val primaryLum = 0.2126 * AndroidColor.red(primaryRgb) +
            0.7152 * AndroidColor.green(primaryRgb) +
            0.0722 * AndroidColor.blue(primaryRgb)
        val onPrimaryHex = if (primaryLum > 140) "#0A0A0A" else "#FFFFFF"
        val textPriHex = if (isDark) "#FFFFFF" else "#111318"
        val textSecHex = if (isDark) "#CBD5E1" else "#5A6270"
        val cardSurface = if (isDark) "#161B22" else "#FFFFFF"
        val cardElevated = if (isDark) "#212731" else "#F1F3F6"
        val titleText = promptHint.trim().take(28).ifBlank {
            referenceLabel.substringBeforeLast('.').take(28).ifBlank {
                if (isVideo) "Cloned Video UI" else "Cloned Photo UI"
            }
        }

        return CustomUiStyle(
            id = "local_ref_${System.currentTimeMillis()}",
            styleName = titleText,
            description = buildSummaryText(metrics).removeSuffix(" Apply this?"),
            sourceMode = if (isVideo) "reference_video" else "reference_photo",
            referenceNote = if (isVideo) "Local frame scan • Video" else "Local pixel scan • Photo",
            primaryHex = metrics.primaryHex,
            onPrimaryHex = onPrimaryHex,
            secondaryHex = metrics.accentHex,
            accentHex = if (metrics.hasOuterBorder) metrics.borderHex else metrics.accentHex,
            backgroundHex = metrics.bgHex,
            backdropEndHex = metrics.surfaceHex,
            surfaceHex = metrics.surfaceHex,
            cardSurfaceHex = cardSurface,
            cardElevatedHex = cardElevated,
            borderHex = if (metrics.hasOuterBorder) metrics.borderHex else metrics.primaryHex,
            textPrimaryHex = textPriHex,
            textSecondaryHex = textSecHex,
            inputBgHex = cardElevated,
            inputBorderHex = if (metrics.hasOuterBorder) metrics.borderHex else metrics.primaryHex,
            topBarBgHex = metrics.surfaceHex,
            bottomBarBgHex = metrics.surfaceHex,
            userBubbleHex = metrics.primaryHex,
            assistantBubbleHex = cardSurface,
            backgroundPattern = "vertical_gradient",
            cardStyle = "glass_blur",
            showCardBorder = true,
            sharpCorners = false,
            cornerRadiusDp = 18,
            borderWidthDp = if (metrics.hasOuterBorder) 1.5f else 1f,
            cardAlpha = if (metrics.hasCenterImage) 0.78f else 0.90f,
            spacingDp = 14,
            contentPaddingDp = 16,
            titleScale = 1.05f,
            uppercaseHeaders = false,
            letterSpacingSp = 0.2f,
            fontStyle = "clean",
            topBar = TopBarBlueprint(
                style = "left_title_icons",
                title = titleText,
                subtitle = "Mars Jarvis Active",
                showMenuButton = true,
                showMuteButton = true,
                showDeviceButton = false,
                showSettingsButton = true,
                showBellButton = metrics.hasTopHeaderBand,
                showStatusBadge = false,
                compactHeight = false,
                showDivider = false
            ),
            bottomNav = BottomNavBlueprint(
                style = if (metrics.hasBottomBarBand) "floating_pill_dock" else "flat_minimal_bar",
                showLabels = true,
                showCenterActionButton = false,
                centerButtonShape = "none",
                centerButtonIcon = "mic",
                tabLabels = listOf("Home", "Chat", "Triggers", "Settings"),
                floatingMarginDp = if (metrics.hasBottomBarBand) 12 else 0,
                cornerRadiusDp = if (metrics.hasBottomBarBand) 28 else 0
            ),
            hero = HeroBlueprint(
                style = "minimal_logo_greeting",
                showOrb = true,
                orbScale = if (metrics.hasCenterImage) 0.56f else 0.85f,
                orbPosition = "center",
                orbStyleOverride = if (metrics.hasOuterBorder) "diamond_emblem" else "ring_pulse",
                greetingTitle = titleText,
                greetingSubtitle = "Cloned locally from your reference",
                greetingAlign = "center",
                showStatusPill = true,
                statusPillText = "Mars Active",
                showLiveCaption = true,
                showSideActionRail = false
            ),
            composer = ComposerBlueprint(
                style = "chatgpt_floating_bar",
                position = "bottom_pinned",
                placeholder = "Message Mars...",
                showLeadingPlus = true,
                showMicButton = true,
                showWaveformIcon = false,
                sendButtonShape = "circle",
                cornerRadiusDp = 26,
                elevated = true,
                showBorder = true
            ),
            blocks = listOf(
                UiSectionBlock(type = "hero", layout = "centered_stack"),
                UiSectionBlock(
                    type = "feature_grid",
                    layout = "grid_2x2",
                    title = "Mars Tools",
                    items = listOf(
                        UiBlockItem("Voice Talk", "Speak to Mars", "", "mic", "VOICE_MODE"),
                        UiBlockItem("Neural Lens", "Inspect screen", "", "lens", "NEURAL_LENS"),
                        UiBlockItem("Auto Chat", "Notifications", "", "chat", "OPEN_CHAT"),
                        UiBlockItem("Scan Storage", "Cleanup", "", "storage", "SCAN_STORAGE")
                    )
                ),
                UiSectionBlock(
                    type = "quick_protocols",
                    layout = "flow_chips",
                    title = "Quick Actions",
                    items = listOf(
                        UiBlockItem("Triggers", "", "", "bolt", "OPEN_TRIGGERS"),
                        UiBlockItem("Memory", "", "", "notes", "OPEN_NOTES"),
                        UiBlockItem("Apps", "", "", "apps", "OPEN_APPS"),
                        UiBlockItem("Reset UI", "", "", "settings", "OPEN_SETTINGS")
                    )
                )
            ),
            outerFrameBorderHex = metrics.borderHex,
            outerFrameBorderWidthDp = if (metrics.hasOuterBorder) 3.5f else 0f,
            useReferenceBackground = metrics.hasCenterImage,
            referenceBackgroundAlpha = if (metrics.hasCenterImage) 0.58f else 0.35f,
            isCustomActive = true
        )
    }

    private fun regionEdgeVariance(pixels: IntArray, w: Int, h: Int, yStart: Int, yEnd: Int): Double {
        val safeStart = yStart.coerceIn(0, h - 1)
        val safeEnd = yEnd.coerceIn(safeStart + 1, h)
        var diffSum = 0.0
        var count = 0
        for (y in safeStart until safeEnd step 2) {
            for (x in 0 until w - 2 step 2) {
                val c1 = pixels[y * w + x]
                val c2 = pixels[y * w + x + 2]
                val l1 = 0.2126 * AndroidColor.red(c1) + 0.7152 * AndroidColor.green(c1) + 0.0722 * AndroidColor.blue(c1)
                val l2 = 0.2126 * AndroidColor.red(c2) + 0.7152 * AndroidColor.green(c2) + 0.0722 * AndroidColor.blue(c2)
                diffSum += abs(l1 - l2)
                count++
            }
        }
        return if (count > 0) diffSum / count else 0.0
    }

    private fun pickDistinctColors(sorted: List<Int>, maxCount: Int, minDistance: Double): List<Int> {
        val out = mutableListOf<Int>()
        for (c in sorted) {
            if (out.none { colorDistance(it, c) < minDistance }) {
                out.add(c)
                if (out.size >= maxCount) break
            }
        }
        return out
    }

    private fun isNearGray(rgb: Int, avgLum: Double): Boolean {
        val r = AndroidColor.red(rgb)
        val g = AndroidColor.green(rgb)
        val b = AndroidColor.blue(rgb)
        val spread = maxOf(r, g, b) - minOf(r, g, b)
        val lum = 0.2126 * r + 0.7152 * g + 0.0722 * b
        return spread < 20 || abs(lum - avgLum) < 12
    }

    private fun colorDistance(c1: Int, c2: Int): Double {
        val dr = AndroidColor.red(c1) - AndroidColor.red(c2)
        val dg = AndroidColor.green(c1) - AndroidColor.green(c2)
        val db = AndroidColor.blue(c1) - AndroidColor.blue(c2)
        return sqrt((dr * dr + dg * dg + db * db).toDouble())
    }

    private fun darken(rgb: Int, factor: Float): Int = AndroidColor.rgb(
        (AndroidColor.red(rgb) * factor).toInt().coerceIn(0, 255),
        (AndroidColor.green(rgb) * factor).toInt().coerceIn(0, 255),
        (AndroidColor.blue(rgb) * factor).toInt().coerceIn(0, 255)
    )

    private fun lighten(rgb: Int, blendWhite: Float): Int = mixColors(rgb, 0xFFFFFF, blendWhite)

    private fun mixColors(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        return AndroidColor.rgb(
            (AndroidColor.red(c1) * inv + AndroidColor.red(c2) * ratio).toInt().coerceIn(0, 255),
            (AndroidColor.green(c1) * inv + AndroidColor.green(c2) * ratio).toInt().coerceIn(0, 255),
            (AndroidColor.blue(c1) * inv + AndroidColor.blue(c2) * ratio).toInt().coerceIn(0, 255)
        )
    }

    private fun toHex(rgb: Int): String = String.format(
        Locale.US, "#%02X%02X%02X",
        AndroidColor.red(rgb), AndroidColor.green(rgb), AndroidColor.blue(rgb)
    )

    private fun parseRgb(hex: String): Int = runCatching { AndroidColor.parseColor(hex) }.getOrDefault(0x1877F2)

    private fun describeHueName(rgb: Int): String {
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(rgb, hsv)
        val h = hsv[0]
        val s = hsv[1]
        val v = hsv[2]
        if (v < 0.2f) return "black"
        if (s < 0.18f) return if (v > 0.78f) "white" else "gray"
        val neon = if (s > 0.7f && v > 0.7f) "neon " else ""
        val hueName = when {
            h < 18f || h >= 340f -> "red"
            h < 45f -> "orange"
            h < 68f -> "yellow"
            h < 165f -> "green"
            h < 200f -> "cyan"
            h < 258f -> "blue"
            h < 298f -> "purple"
            else -> "pink"
        }
        return "$neon$hueName"
    }

    private fun decodeScaledPhoto(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDim * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val raw = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null
            val scaled = scaleCopy(raw, maxDim)
            if (scaled !== raw && !raw.isRecycled) raw.recycle()
            scaled
        }.getOrNull()
    }

    private fun extractBestVideoFrame(context: Context, uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        var tempFile: File? = null
        return try {
            val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
            if (pfd != null) {
                pfd.use { retriever.setDataSource(it.fileDescriptor) }
            } else {
                val out = File(context.cacheDir, "ui_ref_vid_${System.currentTimeMillis()}.mp4")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(out).use { output -> input.copyTo(output) }
                }
                tempFile = out
                retriever.setDataSource(out.absolutePath)
            }
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(300L) ?: 1_000L
            val timestampsMs = listOf(0L, minOf(300L, durationMs), minOf(800L, durationMs)).distinct()
            var bestFrame: Bitmap? = null
            var bestScore = -1.0
            for (tMs in timestampsMs) {
                val raw = runCatching {
                    retriever.getFrameAtTime(tMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull() ?: continue
                val tiny = scaleCopy(raw, maxDim = 96)
                val px = IntArray(tiny.width * tiny.height)
                tiny.getPixels(px, 0, tiny.width, 0, 0, tiny.width, tiny.height)
                val score = regionEdgeVariance(px, tiny.width, tiny.height, 0, tiny.height)
                if (tiny !== raw && !tiny.isRecycled) tiny.recycle()
                if (score > bestScore) {
                    bestFrame?.takeIf { !it.isRecycled }?.recycle()
                    bestFrame = scaleCopy(raw, maxDim = 960)
                    bestScore = score
                }
                if (raw !== bestFrame && !raw.isRecycled) raw.recycle()
            }
            bestFrame
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
            tempFile?.delete()
        }
    }

    private fun scaleCopy(src: Bitmap, maxDim: Int): Bitmap {
        val largest = maxOf(src.width, src.height)
        if (largest <= maxDim || largest <= 0) {
            return src.copy(Bitmap.Config.ARGB_8888, false)
        }
        val ratio = maxDim.toFloat() / largest.toFloat()
        val newW = (src.width * ratio).toInt().coerceAtLeast(1)
        val newH = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, newW, newH, true)
    }
}
