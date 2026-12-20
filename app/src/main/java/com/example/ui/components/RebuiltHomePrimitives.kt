package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CustomUiStyle
import com.example.voice.AppSection
import kotlin.math.cos
import kotlin.math.sin

fun resolveBlueprintIcon(name: String): ImageVector = when (name.lowercase()) {
    "mic" -> Icons.Filled.Mic
    "camera" -> Icons.Filled.PhotoCamera
    "lens" -> Icons.Filled.CenterFocusStrong
    "storage" -> Icons.Filled.CleaningServices
    "share" -> Icons.AutoMirrored.Filled.ScreenShare
    "chat" -> Icons.AutoMirrored.Filled.Chat
    "bolt" -> Icons.Filled.Bolt
    "notes" -> Icons.Filled.Description
    "apps" -> Icons.Filled.Storage
    "settings" -> Icons.Filled.Settings
    "search" -> Icons.Filled.Search
    "play" -> Icons.Filled.PlayArrow
    "heart" -> Icons.Filled.Favorite
    "bookmark" -> Icons.Filled.Bookmark
    "send" -> Icons.AutoMirrored.Filled.Send
    "plus" -> Icons.Filled.Add
    "code" -> Icons.Filled.Code
    "globe" -> Icons.Filled.Language
    "shield" -> Icons.Filled.Shield
    "music" -> Icons.Filled.MusicNote
    "video" -> Icons.Filled.Videocam
    "image" -> Icons.Filled.Image
    "clock" -> Icons.Filled.Schedule
    "waveform" -> Icons.Filled.GraphicEq
    else -> Icons.Filled.AutoAwesome
}

@Composable
fun RebuiltBackdropLayer(
    style: CustomUiStyle,
    referenceBackgroundBitmap: Bitmap? = null,
    modifier: Modifier = Modifier
) {
    val bg = style.backgroundColor
    val bgEnd = style.backdropEndColor
    val primary = style.primaryColor
    val secondary = style.secondaryColor
    val accent = style.accentColor
    val showRefBg = style.useReferenceBackground && referenceBackgroundBitmap != null && !referenceBackgroundBitmap.isRecycled

    Box(modifier = modifier.fillMaxSize()) {
        if (showRefBg && referenceBackgroundBitmap != null) {
            Box(Modifier.fillMaxSize().background(bg))
            Image(
                bitmap = referenceBackgroundBitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = style.referenceBackgroundAlpha.coerceIn(0.25f, 0.90f),
                modifier = Modifier.fillMaxSize()
            )
            // Soft readability scrim over reference art so cloned text & icons stay crisp
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                bg.copy(alpha = 0.28f),
                                bg.copy(alpha = 0.16f),
                                bg.copy(alpha = 0.42f)
                            )
                        )
                    )
            )
        } else when (style.backgroundPattern) {
            "solid" -> Box(Modifier.fillMaxSize().background(bg))
            "radial_glow" -> Box(
                Modifier.fillMaxSize().background(
                    Brush.radialGradient(
                        colors = listOf(primary.copy(alpha = 0.22f), bg, bgEnd)
                    )
                )
            )
            "mesh_aurora" -> {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(bg, bgEnd))))
                Canvas(Modifier.fillMaxSize()) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(primary.copy(alpha = 0.26f), Color.Transparent),
                            center = Offset(size.width * 0.2f, size.height * 0.16f),
                            radius = size.width * 0.72f
                        ),
                        radius = size.width * 0.72f,
                        center = Offset(size.width * 0.2f, size.height * 0.16f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(accent.copy(alpha = 0.20f), Color.Transparent),
                            center = Offset(size.width * 0.85f, size.height * 0.42f),
                            radius = size.width * 0.65f
                        ),
                        radius = size.width * 0.65f,
                        center = Offset(size.width * 0.85f, size.height * 0.42f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(secondary.copy(alpha = 0.16f), Color.Transparent),
                            center = Offset(size.width * 0.45f, size.height * 0.88f),
                            radius = size.width * 0.6f
                        ),
                        radius = size.width * 0.6f,
                        center = Offset(size.width * 0.45f, size.height * 0.88f)
                    )
                }
            }
            "grid_cyber" -> {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(bg, bgEnd))))
                Canvas(Modifier.fillMaxSize()) {
                    val step = 36.dp.toPx()
                    val lineCol = primary.copy(alpha = 0.08f)
                    var x = 0f
                    while (x <= size.width) {
                        drawLine(lineCol, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                        x += step
                    }
                    var y = 0f
                    while (y <= size.height) {
                        drawLine(lineCol, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                        y += step
                    }
                }
            }
            "split_header" -> {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth().height(210.dp).background(style.topBarBgColor))
                    Box(Modifier.fillMaxWidth().weight(1f).background(Brush.verticalGradient(listOf(bg, bgEnd))))
                }
            }
            "starfield" -> {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(bg, bgEnd))))
                Canvas(Modifier.fillMaxSize()) {
                    for (i in 0 until 44) {
                        val px = (((sin(i * 12.9898) * 43758.5453) % 1.0).let { if (it < 0) it + 1.0 else it } * size.width).toFloat()
                        val py = (((cos(i * 78.233) * 24634.6345) % 1.0).let { if (it < 0) it + 1.0 else it } * size.height).toFloat()
                        val r = if (i % 5 == 0) 2.2.dp.toPx() else 1.2.dp.toPx()
                        drawCircle(
                            color = (if (i % 4 == 0) primary else style.textPrimaryColor).copy(alpha = 0.25f + (i % 4) * 0.1f),
                            radius = r,
                            center = Offset(px, py)
                        )
                    }
                }
            }
            "paper_grain" -> {
                Box(Modifier.fillMaxSize().background(bg))
                Canvas(Modifier.fillMaxSize()) {
                    val lineCol = style.textSecondaryColor.copy(alpha = 0.05f)
                    val step = 18.dp.toPx()
                    var y = 0f
                    while (y <= size.height) {
                        drawLine(lineCol, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                        y += step
                    }
                }
            }
            else -> Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(bg, bgEnd))))
        }

        if (style.outerFrameBorderHex.isNotBlank() && style.outerFrameBorderWidthDp > 0f) {
            val frameColor = CustomUiStyle.parseHexColor(style.outerFrameBorderHex, primary)
            val strokeDp = style.outerFrameBorderWidthDp.coerceIn(1.5f, 6f).dp
            Canvas(Modifier.fillMaxSize()) {
                val strokePx = strokeDp.toPx()
                val glowPx = strokePx * 2.8f
                drawRect(
                    color = frameColor.copy(alpha = 0.30f),
                    style = Stroke(width = glowPx)
                )
                drawRect(
                    color = frameColor,
                    style = Stroke(width = strokePx)
                )
            }
        }
    }
}

@Composable
fun RebuiltCard(
    style: CustomUiStyle,
    modifier: Modifier = Modifier,
    accentOverride: Color? = null,
    onClick: (() -> Unit)? = null,
    contentPaddingDp: Int = 14,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape: Shape = when {
        style.sharpCorners -> RectangleShape
        style.cardStyle == "pill_soft" -> RoundedCornerShape(28.dp)
        else -> RoundedCornerShape(style.effectiveCardCornerDp.dp)
    }
    val borderCol = accentOverride?.copy(alpha = 0.65f) ?: style.borderColor
    val bgTop = style.cardElevatedColor
    val bgBot = style.cardSurfaceColor

    when (style.cardStyle) {
        "brutalist_offset" -> {
            Box(modifier = modifier) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .offset(x = 4.dp, y = 4.dp)
                        .background(accentOverride ?: style.primaryColor, shape)
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(bgBot)
                        .border(BorderStroke(2.dp, style.textPrimaryColor.copy(alpha = 0.85f)), shape)
                        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
                        .padding(contentPaddingDp.dp),
                    content = content
                )
            }
        }
        "underline_only" -> {
            Column(
                modifier = modifier
                    .let { if (onClick != null) it.clickable(onClick = onClick) else it }
                    .padding(vertical = 8.dp, horizontal = 2.dp)
            ) {
                content()
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = borderCol.copy(alpha = 0.45f), thickness = 1.dp)
            }
        }
        else -> {
            val elevation = when (style.cardStyle) {
                "elevated_shadow" -> 10.dp
                "glass_blur" -> 6.dp
                else -> 0.dp
            }
            val showStroke = style.showCardBorder || style.cardStyle == "outlined"
            Column(
                modifier = modifier
                    .let { if (elevation > 0.dp) it.shadow(elevation, shape) else it }
                    .clip(shape)
                    .background(
                        if (style.cardStyle == "glass_blur") {
                            Brush.verticalGradient(listOf(bgTop.copy(alpha = (style.cardAlpha * 0.82f).coerceIn(0.45f, 0.92f)), bgBot.copy(alpha = (style.cardAlpha * 0.72f).coerceIn(0.4f, 0.86f))))
                        } else {
                            Brush.verticalGradient(listOf(bgBot, bgBot))
                        }
                    )
                    .let { if (showStroke) it.border(BorderStroke(style.borderWidthDp.dp, borderCol), shape) else it }
                    .let { if (onClick != null) it.clickable(onClick = onClick) else it }
                    .padding(contentPaddingDp.dp),
                content = content
            )
        }
    }
}

@Composable
fun RebuiltTopBar(
    style: CustomUiStyle,
    voiceMuted: Boolean,
    isSilentListening: Boolean,
    activeTopTabIndex: Int,
    onSelectTopTab: (Int) -> Unit,
    onOpenDrawer: (() -> Unit)?,
    onToggleMute: () -> Unit,
    onOpenDevice: () -> Unit,
    onOpenSettings: () -> Unit,
    onStartChat: () -> Unit,
    onOpenNotifications: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val tb = style.topBar
    if (tb.style == "hidden") return

    val vPad = if (tb.compactHeight) 4.dp else 10.dp
    val hPad = style.contentPaddingDp.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(if (tb.style == "floating_tabs") Color.Transparent else style.topBarBgColor)
            .testTag("rebuilt_top_bar")
    ) {
        when (tb.style) {
            "minimal_centered_pill" -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = hPad, vertical = vPad),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (onOpenDrawer != null && tb.showMenuButton) {
                        IconButton(onClick = onOpenDrawer, modifier = Modifier.minimumInteractiveComponentSize()) {
                            Icon(Icons.Filled.Menu, contentDescription = "Menu", tint = style.textPrimaryColor)
                        }
                    } else {
                        Spacer(Modifier.width(48.dp))
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = style.cardSurfaceColor,
                        border = if (style.showCardBorder) BorderStroke(1.dp, style.borderColor.copy(alpha = 0.4f)) else null,
                        onClick = onStartChat,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = tb.title.ifBlank { style.styleName },
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = style.textPrimaryColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = style.textSecondaryColor, modifier = Modifier.size(16.dp))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (tb.showBellButton && onOpenNotifications != null) {
                            IconButton(onClick = onOpenNotifications, modifier = Modifier.minimumInteractiveComponentSize()) {
                                Icon(Icons.Filled.Notifications, contentDescription = "Notifications", tint = style.textPrimaryColor)
                            }
                        }
                        if (tb.showSettingsButton) {
                            IconButton(onClick = onOpenSettings, modifier = Modifier.minimumInteractiveComponentSize()) {
                                Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = style.textPrimaryColor)
                            }
                        } else {
                            IconButton(onClick = onStartChat, modifier = Modifier.minimumInteractiveComponentSize()) {
                                Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "New Chat", tint = style.textPrimaryColor)
                            }
                        }
                    }
                }
            }
            "floating_tabs" -> {
                val tabs = tb.tabs.ifEmpty { listOf("Following", "For You") }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = hPad, vertical = vPad),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (onOpenDrawer != null && tb.showMenuButton) {
                        IconButton(onClick = onOpenDrawer, modifier = Modifier.minimumInteractiveComponentSize()) {
                            Icon(Icons.Filled.Menu, contentDescription = "Menu", tint = style.textPrimaryColor)
                        }
                    } else {
                        Spacer(Modifier.width(40.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        tabs.forEachIndexed { idx, tab ->
                            val selected = idx == activeTopTabIndex.coerceIn(0, tabs.lastIndex)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable { onSelectTopTab(idx) }
                                    .padding(horizontal = 4.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = tab,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (selected) style.textPrimaryColor else style.textSecondaryColor
                                )
                                Spacer(Modifier.height(3.dp))
                                Box(
                                    Modifier
                                        .width(24.dp)
                                        .height(2.5.dp)
                                        .background(if (selected) style.primaryColor else Color.Transparent, RoundedCornerShape(2.dp))
                                )
                            }
                        }
                    }
                    IconButton(onClick = onOpenSettings, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.Filled.Search, contentDescription = "Settings", tint = style.textPrimaryColor)
                    }
                }
            }
            "whatsapp_header" -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = hPad, vertical = vPad),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                        if (onOpenDrawer != null && tb.showMenuButton) {
                            IconButton(onClick = onOpenDrawer, modifier = Modifier.minimumInteractiveComponentSize()) {
                                Icon(Icons.Filled.Menu, contentDescription = "Menu", tint = style.textPrimaryColor)
                            }
                        }
                        Box(
                            modifier = Modifier.size(38.dp).clip(CircleShape).background(style.primaryColor),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = style.onPrimaryColor, modifier = Modifier.size(20.dp))
                        }
                        Column {
                            Text(
                                text = tb.title.ifBlank { "Mars Jarvis" },
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = style.textPrimaryColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = tb.subtitle.ifBlank { if (isSilentListening) "listening..." else "online" },
                                style = MaterialTheme.typography.labelSmall,
                                color = style.accentColor,
                                maxLines = 1
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onToggleMute, modifier = Modifier.minimumInteractiveComponentSize()) {
                            Icon(
                                if (voiceMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "Mute",
                                tint = style.textPrimaryColor
                            )
                        }
                        IconButton(onClick = onOpenSettings, modifier = Modifier.minimumInteractiveComponentSize()) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Settings", tint = style.textPrimaryColor)
                        }
                    }
                }
            }
            "search_bar_header" -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = hPad, vertical = vPad),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = style.inputBgColor,
                        border = BorderStroke(1.dp, style.inputBorderColor.copy(alpha = 0.5f)),
                        onClick = onStartChat,
                        modifier = Modifier.weight(1f).minimumInteractiveComponentSize()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Search, contentDescription = null, tint = style.textSecondaryColor, modifier = Modifier.size(18.dp))
                            Text(tb.title.ifBlank { "Search Mars..." }, color = style.textSecondaryColor, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    IconButton(onClick = onOpenSettings, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = style.primaryColor)
                    }
                }
            }
            "editorial_large" -> {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = hPad, vertical = 12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (style.uppercaseHeaders) tb.subtitle.uppercase() else tb.subtitle.ifBlank { style.styleName },
                            style = MaterialTheme.typography.labelMedium.copy(letterSpacing = style.letterSpacingSp.sp),
                            color = style.primaryColor
                        )
                        Row {
                            if (tb.showMuteButton) {
                                IconButton(onClick = onToggleMute, modifier = Modifier.minimumInteractiveComponentSize()) {
                                    Icon(if (voiceMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Mute", tint = style.textSecondaryColor)
                                }
                            }
                            if (tb.showSettingsButton) {
                                IconButton(onClick = onOpenSettings, modifier = Modifier.minimumInteractiveComponentSize()) {
                                    Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = style.textPrimaryColor)
                                }
                            }
                        }
                    }
                    Text(
                        text = tb.title.ifBlank { "Mars Jarvis" },
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = style.letterSpacingSp.sp
                        ),
                        color = style.textPrimaryColor
                    )
                }
            }
            else -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = hPad, vertical = vPad),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                        if (onOpenDrawer != null && tb.showMenuButton) {
                            IconButton(onClick = onOpenDrawer, modifier = Modifier.minimumInteractiveComponentSize()) {
                                Icon(Icons.Filled.Menu, contentDescription = "Menu", tint = style.textPrimaryColor)
                            }
                        }
                        Column {
                            Text(
                                text = if (style.uppercaseHeaders) tb.title.uppercase() else tb.title,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = style.letterSpacingSp.sp
                                ),
                                color = if (tb.style == "mars_logo") style.primaryColor else style.textPrimaryColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (tb.subtitle.isNotBlank()) {
                                Text(
                                    text = tb.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = style.textSecondaryColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (tb.showMuteButton) {
                            IconButton(onClick = onToggleMute, modifier = Modifier.minimumInteractiveComponentSize()) {
                                Icon(if (voiceMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Mute", tint = style.textPrimaryColor)
                            }
                        }
                        if (tb.showDeviceButton) {
                            IconButton(onClick = onOpenDevice, modifier = Modifier.minimumInteractiveComponentSize()) {
                                Icon(Icons.Filled.Devices, contentDescription = "Device", tint = style.primaryColor)
                            }
                        }
                        if (tb.showBellButton && onOpenNotifications != null) {
                            IconButton(onClick = onOpenNotifications, modifier = Modifier.minimumInteractiveComponentSize()) {
                                Icon(Icons.Filled.Notifications, contentDescription = "Notifications", tint = style.textPrimaryColor)
                            }
                        }
                        if (tb.showSettingsButton) {
                            IconButton(onClick = onOpenSettings, modifier = Modifier.minimumInteractiveComponentSize()) {
                                Box(
                                    Modifier.size(34.dp).clip(CircleShape).background(style.primaryColor.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = style.primaryColor, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (tb.showDivider) {
            HorizontalDivider(color = style.borderColor.copy(alpha = 0.25f), thickness = 1.dp)
        }
    }
}

@Composable
fun RebuiltComposerBar(
    style: CustomUiStyle,
    value: String,
    isListening: Boolean,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onPushToTalk: () -> Unit,
    onOpenLens: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = style.composer
    val radius = if (style.sharpCorners) 0.dp else c.cornerRadiusDp.dp
    val shape = RoundedCornerShape(radius)
    val sendShape = when (c.sendButtonShape) {
        "rounded_square" -> RoundedCornerShape(if (style.sharpCorners) 0.dp else 10.dp)
        "pill" -> RoundedCornerShape(50)
        else -> CircleShape
    }

    if (c.style == "whatsapp_chat_bar") {
        Row(
            modifier = modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(28.dp))
                    .background(style.inputBgColor)
                    .let { if (c.showBorder) it.border(1.dp, style.inputBorderColor.copy(alpha = 0.4f), RoundedCornerShape(28.dp)) else it }
                    .padding(start = 6.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (c.showLeadingPlus) {
                    IconButton(onClick = onOpenLens, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.Filled.Add, contentDescription = "Neural Lens", tint = style.textSecondaryColor, modifier = Modifier.size(20.dp))
                    }
                }
                Box(Modifier.weight(1f).padding(horizontal = 6.dp, vertical = 12.dp)) {
                    if (value.isEmpty()) {
                        Text(c.placeholder, style = MaterialTheme.typography.bodyMedium, color = style.textSecondaryColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = style.textPrimaryColor),
                        cursorBrush = SolidColor(style.primaryColor),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onSend() }),
                        modifier = Modifier.fillMaxWidth().testTag("rebuilt_composer_input")
                    )
                }
            }
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (isListening) style.accentColor else style.primaryColor)
                    .clickable { if (value.isNotBlank()) onSend() else onPushToTalk() }
                    .testTag("rebuilt_composer_action"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (value.isNotBlank()) Icons.AutoMirrored.Filled.Send else Icons.Filled.Mic,
                    contentDescription = if (value.isNotBlank()) "Send" else "Voice",
                    tint = style.onPrimaryColor
                )
            }
        }
        return
    }

    val containerBg = if (c.style == "docked_flat") style.surfaceColor else style.inputBgColor
    val borderStroke = when {
        !c.showBorder -> null
        c.style == "gemini_glow_pill" -> BorderStroke(1.4.dp, Brush.linearGradient(listOf(style.primaryColor, style.accentColor)))
        else -> BorderStroke(style.borderWidthDp.dp, style.inputBorderColor.copy(alpha = 0.55f))
    }

    Surface(
        shape = shape,
        color = containerBg,
        border = borderStroke,
        shadowElevation = if (c.elevated) 8.dp else 0.dp,
        modifier = modifier.fillMaxWidth().testTag("rebuilt_composer_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (c.style == "terminal_prompt") {
                Text(
                    text = ">",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = style.primaryColor,
                    modifier = Modifier.padding(start = 8.dp, end = 4.dp)
                )
            } else if (c.showLeadingPlus) {
                IconButton(onClick = onOpenLens, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Icon(Icons.Filled.Add, contentDescription = "Scan or attach", tint = style.textSecondaryColor, modifier = Modifier.size(20.dp))
                }
            }

            Box(Modifier.weight(1f).padding(horizontal = 6.dp, vertical = 12.dp)) {
                if (value.isEmpty()) {
                    Text(
                        text = c.placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = style.textSecondaryColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = style.textPrimaryColor),
                    cursorBrush = SolidColor(style.primaryColor),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSend() }),
                    modifier = Modifier.fillMaxWidth().testTag("rebuilt_composer_input")
                )
            }

            if (c.showMicButton) {
                IconButton(onClick = onPushToTalk, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Icon(
                        imageVector = if (isListening) Icons.Filled.GraphicEq else Icons.Filled.Mic,
                        contentDescription = "Voice",
                        tint = if (isListening) style.accentColor else style.textSecondaryColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (c.showWaveformIcon && value.isBlank()) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(40.dp)
                        .clip(sendShape)
                        .background(style.primaryColor)
                        .clickable(onClick = onPushToTalk)
                        .testTag("rebuilt_composer_waveform"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.GraphicEq, contentDescription = "Live Voice", tint = style.onPrimaryColor, modifier = Modifier.size(18.dp))
                }
            } else if (c.sendButtonShape == "text_only") {
                Text(
                    text = "SEND",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = style.primaryColor,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = onSend)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(40.dp)
                        .clip(sendShape)
                        .background(if (value.isNotBlank()) style.primaryColor else style.primaryColor.copy(alpha = 0.25f))
                        .clickable(onClick = { if (value.isNotBlank()) onSend() else onPushToTalk() })
                        .testTag("rebuilt_composer_send"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send",
                        tint = if (value.isNotBlank()) style.onPrimaryColor else style.textPrimaryColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun RebuiltBottomNavBar(
    style: CustomUiStyle,
    activeSection: AppSection,
    onSelectSection: (AppSection) -> Unit,
    onCenterActionClick: () -> Unit,
    isListening: Boolean,
    modifier: Modifier = Modifier
) {
    val bn = style.bottomNav
    if (bn.style == "hidden") return

    val sections = listOf(AppSection.HOME, AppSection.VOICE, AppSection.TASKS, AppSection.SETTINGS)
    val labels = bn.tabLabels.takeIf { it.size == 4 } ?: listOf("Home", "Chat", "Triggers", "Settings")
    val isFloating = bn.style == "floating_pill_dock" || bn.floatingMarginDp > 0
    val marginDp = if (isFloating) bn.floatingMarginDp.coerceAtLeast(10).dp else 0.dp
    val cornerDp = if (style.sharpCorners) 0.dp else bn.cornerRadiusDp.dp
    val barShape = RoundedCornerShape(cornerDp)

    val containerColor = when (bn.style) {
        "tiktok_black_plus" -> Color.Black
        else -> style.bottomBarBgColor.copy(alpha = 0.96f)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .let { if (isFloating) it.windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = marginDp, vertical = 8.dp) else it }
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("rebuilt_bottom_nav"),
            shape = barShape,
            color = containerColor,
            shadowElevation = if (isFloating) 12.dp else 0.dp,
            border = if (isFloating || style.showCardBorder) BorderStroke(1.dp, style.borderColor.copy(alpha = 0.25f)) else null
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .let { if (!isFloating) it.windowInsetsPadding(WindowInsets.navigationBars) else it }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                @Composable
                fun tabCell(index: Int) {
                    val section = sections[index]
                    val selected = activeSection == section
                    val tint = if (selected) style.primaryColor else style.textSecondaryColor
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectSection(section) }
                            .padding(vertical = 4.dp)
                            .testTag("nav_${section.name.lowercase()}")
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (selected && bn.style == "whatsapp_pill_indicator") style.primaryColor.copy(alpha = 0.22f)
                                    else Color.Transparent
                                )
                                .padding(horizontal = if (bn.style == "whatsapp_pill_indicator") 14.dp else 4.dp, vertical = 3.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = sectionIcon(section, selected),
                                contentDescription = labels[index],
                                tint = tint,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        if (bn.showLabels) {
                            Text(
                                text = labels[index],
                                style = MaterialTheme.typography.labelSmall,
                                color = tint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                tabCell(0)
                tabCell(1)

                if (bn.showCenterActionButton && bn.centerButtonShape != "none") {
                    val btnShape: Shape = when (bn.centerButtonShape) {
                        "rounded_square" -> RoundedCornerShape(10.dp)
                        "pill" -> RoundedCornerShape(50)
                        else -> CircleShape
                    }
                    val iconVec = when (bn.centerButtonIcon) {
                        "plus" -> Icons.Filled.Add
                        "sparkle" -> Icons.Filled.AutoAwesome
                        "waveform" -> Icons.Filled.GraphicEq
                        "send" -> Icons.AutoMirrored.Filled.Send
                        else -> Icons.Filled.Mic
                    }
                    Box(
                        modifier = Modifier.weight(0.95f),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(width = if (bn.centerButtonShape == "rounded_square") 48.dp else 46.dp, height = if (bn.centerButtonShape == "rounded_square") 32.dp else 46.dp)
                                .clip(btnShape)
                                .background(
                                    when {
                                        isListening -> style.accentColor
                                        bn.style == "tiktok_black_plus" -> Color.White
                                        else -> style.primaryColor
                                    }
                                )
                                .let {
                                    if (bn.style == "tiktok_black_plus") it.border(1.5.dp, style.accentColor, btnShape) else it
                                }
                                .clickable(onClick = onCenterActionClick)
                                .testTag("rebuilt_bottom_center_btn"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = iconVec,
                                contentDescription = "Action",
                                tint = if (bn.style == "tiktok_black_plus") Color.Black else style.onPrimaryColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                tabCell(2)
                tabCell(3)
            }
        }
    }
}
