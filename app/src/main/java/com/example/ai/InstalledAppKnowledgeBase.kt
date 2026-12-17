package com.example.ai

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build

/**
 * Inspects every launcher-installed app on the user's phone and builds structured
 * navigation & UI workflow blueprints so Mars Jarvis understands how each app works.
 */
object InstalledAppKnowledgeBase {

    private data class KnownAppBlueprint(
        val packageMatch: String,
        val displayName: String,
        val workflowGuide: String
    )

    private val knownBlueprints = listOf(
        KnownAppBlueprint(
            packageMatch = "com.google.android.youtube",
            displayName = "YouTube",
            workflowGuide = "Tap top Search icon -> type query -> press IME Enter/Search -> wait for video list to load (ignore Sponsored ads & filter chips) -> tap Nth video thumbnail/title card."
        ),
        KnownAppBlueprint(
            packageMatch = "com.google.android.apps.youtube.music",
            displayName = "YouTube Music",
            workflowGuide = "Tap top Search -> type song/artist -> submit IME -> tap Songs/top track card to play."
        ),
        KnownAppBlueprint(
            packageMatch = "com.zhiliaoapp.musically",
            displayName = "TikTok",
            workflowGuide = "Tap top-right Search magnifying glass -> type query -> tap Search -> choose Videos tab or tap Nth video tile; double-tap/Heart to like."
        ),
        KnownAppBlueprint(
            packageMatch = "com.ss.android.ugc.trill",
            displayName = "TikTok",
            workflowGuide = "Tap top-right Search icon -> type query -> tap Search -> choose Videos or Nth clip."
        ),
        KnownAppBlueprint(
            packageMatch = "com.whatsapp",
            displayName = "WhatsApp",
            workflowGuide = "Tap top Search icon -> type contact name -> tap matching chat -> type message into bottom input -> tap Send (or tap Phone/Video icon in header for WhatsApp call)."
        ),
        KnownAppBlueprint(
            packageMatch = "com.instagram.android",
            displayName = "Instagram",
            workflowGuide = "Tap bottom Search magnifying glass -> tap Search bar -> type query -> submit -> select Accounts/Reels/Audio or Nth post."
        ),
        KnownAppBlueprint(
            packageMatch = "org.telegram.messenger",
            displayName = "Telegram",
            workflowGuide = "Tap top-right Search icon -> type contact/channel -> tap chat -> type message -> tap Send."
        ),
        KnownAppBlueprint(
            packageMatch = "com.spotify.music",
            displayName = "Spotify",
            workflowGuide = "Tap bottom Search tab -> tap search box -> type song/artist -> submit -> wait for results -> tap Nth track/Play button."
        ),
        KnownAppBlueprint(
            packageMatch = "com.facebook.katana",
            displayName = "Facebook",
            workflowGuide = "Tap top Search icon -> type query/person -> submit -> browse Posts/Videos/People and tap Nth result."
        ),
        KnownAppBlueprint(
            packageMatch = "com.twitter.android",
            displayName = "X / Twitter",
            workflowGuide = "Tap bottom Search magnifying glass -> tap Search bar -> type query -> submit -> browse Top/Latest/Media."
        ),
        KnownAppBlueprint(
            packageMatch = "com.android.chrome",
            displayName = "Chrome",
            workflowGuide = "Tap address/search bar -> type URL or search query -> press Enter/Go -> wait for page load -> tap Nth link or article."
        ),
        KnownAppBlueprint(
            packageMatch = "com.google.android.apps.maps",
            displayName = "Google Maps",
            workflowGuide = "Tap Search here -> type destination -> tap result -> tap Directions or Start for turn-by-turn navigation."
        ),
        KnownAppBlueprint(
            packageMatch = "com.google.android.dialer",
            displayName = "Phone",
            workflowGuide = "Prefer direct CALL verb with contact name or *number# USSD code; dialer supports direct tel:*number%23 USSD and contacts."
        ),
        KnownAppBlueprint(
            packageMatch = "com.google.android.apps.messaging",
            displayName = "Messages",
            workflowGuide = "Use MESSAGE verb with recipient/contact and message text, or tap Start chat -> type recipient -> type SMS -> tap Send."
        ),
        KnownAppBlueprint(
            packageMatch = "com.google.android.gm",
            displayName = "Gmail",
            workflowGuide = "Tap Search in mail for searching emails, or Compose to draft recipient, subject, and body."
        ),
        KnownAppBlueprint(
            packageMatch = "com.android.vending",
            displayName = "Play Store",
            workflowGuide = "Tap Search bar -> type app name -> press Search -> tap app card -> tap Install or Open."
        ),
        KnownAppBlueprint(
            packageMatch = "com.android.settings",
            displayName = "Settings",
            workflowGuide = "Use Search settings or tap Network & internet / Connected devices / Display / Sound / Apps / Battery."
        ),
        KnownAppBlueprint(
            packageMatch = "com.netflix.mediaclient",
            displayName = "Netflix",
            workflowGuide = "Tap Search icon -> type title -> wait for thumbnails -> tap title card -> tap Play."
        )
    )

    private const val KNOWLEDGE_CACHE_TTL_MS = 5L * 60L * 1000L
    private val cacheLock = Any()
    @Volatile
    private var cachedPrompt: String? = null
    @Volatile
    private var cachedAtMs: Long = 0L

    fun buildInstalledAppsKnowledgePrompt(
        context: Context,
        installedLabels: List<String>,
        forceRefresh: Boolean = false
    ): String {
        val now = System.currentTimeMillis()
        val existing = cachedPrompt
        if (!forceRefresh && existing != null && now - cachedAtMs < KNOWLEDGE_CACHE_TTL_MS) {
            return existing
        }

        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching { pm.queryIntentActivities(intent, 0) }.getOrElse { emptyList() }

        val discovered = resolved.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            if (pkg == context.packageName) return@mapNotNull null
            val label = info.loadLabel(pm).toString().trim()
            if (label.isBlank()) return@mapNotNull null
            val appInfo = info.activityInfo?.applicationInfo
            Triple(label, pkg, appInfo)
        }.distinctBy { it.second }

        val knownInstalledGuides = mutableListOf<String>()
        val categoryBuckets = linkedMapOf<String, MutableList<String>>()

        for ((label, pkg, appInfo) in discovered) {
            val blueprint = knownBlueprints.firstOrNull {
                pkg.startsWith(it.packageMatch, ignoreCase = true) ||
                    label.equals(it.displayName, ignoreCase = true)
            }
            if (blueprint != null) {
                knownInstalledGuides.add("- $label ($pkg): ${blueprint.workflowGuide}")
            } else {
                val category = classifyAppCategory(label, pkg, appInfo)
                categoryBuckets.getOrPut(category) { mutableListOf() }.add(label)
            }
        }

        val sb = StringBuilder()
        if (knownInstalledGuides.isNotEmpty()) {
            sb.appendLine("Installed App Workflows:")
            knownInstalledGuides.take(18).forEach { sb.appendLine(it) }
        }
        if (categoryBuckets.isNotEmpty()) {
            sb.appendLine("Other Installed Apps by Category (all follow standard Android Search/Tabs/Scroll/Tap patterns):")
            categoryBuckets.entries.take(8).forEach { (cat, names) ->
                sb.appendLine("- $cat: ${names.take(10).joinToString(", ")}")
            }
        } else if (installedLabels.isNotEmpty()) {
            sb.appendLine("Installed Apps: ${installedLabels.take(40).joinToString(", ")}")
        }
        val built = sb.toString().trim()
        synchronized(cacheLock) {
            cachedPrompt = built
            cachedAtMs = System.currentTimeMillis()
        }
        return built
    }

    private fun classifyAppCategory(
        label: String,
        pkg: String,
        appInfo: ApplicationInfo?
    ): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && appInfo != null) {
            when (appInfo.category) {
                ApplicationInfo.CATEGORY_VIDEO -> return "Video & Streaming (Search -> select Nth video)"
                ApplicationInfo.CATEGORY_AUDIO -> return "Music & Audio (Search -> Songs/Tracks -> Play)"
                ApplicationInfo.CATEGORY_SOCIAL -> return "Social & Chat (Search user/topic -> Chat/Feed)"
                ApplicationInfo.CATEGORY_MAPS -> return "Maps & Navigation (Search place -> Directions)"
                ApplicationInfo.CATEGORY_NEWS -> return "News & Reading (Search topic -> Open article)"
                ApplicationInfo.CATEGORY_IMAGE -> return "Photos & Media (Albums/Library -> View/Share)"
                ApplicationInfo.CATEGORY_PRODUCTIVITY -> return "Productivity & Files (Search/New -> Edit/Save)"
                ApplicationInfo.CATEGORY_GAME -> return "Games (Launch -> Play)"
            }
        }
        val combined = "${label.lowercase()} ${pkg.lowercase()}"
        return when {
            combined.contains("music") || combined.contains("audio") || combined.contains("radio") || combined.contains("podcast") ->
                "Music & Audio (Search -> Track -> Play)"
            combined.contains("video") || combined.contains("tv") || combined.contains("stream") || combined.contains("movie") ->
                "Video & Streaming (Search -> Nth video)"
            combined.contains("chat") || combined.contains("social") || combined.contains("mail") || combined.contains("messag") ->
                "Messaging & Email (Search recipient -> Compose/Send)"
            combined.contains("bank") || combined.contains("pay") || combined.contains("wallet") ->
                "Finance & Banking"
            combined.contains("browser") || combined.contains("web") ->
                "Web Browser (Address bar -> Enter -> Page)"
            combined.contains("camera") || combined.contains("gallery") || combined.contains("photo") ->
                "Camera & Gallery"
            else -> "General Android Apps"
        }
    }
}
