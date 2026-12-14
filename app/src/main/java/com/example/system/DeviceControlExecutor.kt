package com.example.system

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import kotlin.math.roundToInt

data class InstalledAppInfo(
    val label: String,
    val packageName: String
)

data class DeviceActionOutcome(
    val success: Boolean,
    val message: String,
    val needsAccessibilityPermission: Boolean = false,
    val needsNotificationPermission: Boolean = false
)

class DeviceControlExecutor(private val context: Context) {

    fun getInstalledLauncherApps(): List<InstalledAppInfo> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(intent, 0)
        return resolved.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            if (pkg == context.packageName) return@mapNotNull null
            val label = info.loadLabel(pm).toString().trim()
            if (label.isBlank()) null else InstalledAppInfo(label = label, packageName = pkg)
        }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun openAppByName(query: String): DeviceActionOutcome {
        val clean = query.trim()
        if (clean.isBlank()) {
            return DeviceActionOutcome(false, "Please tell me which app to open.")
        }
        val apps = getInstalledLauncherApps()
        val exact = apps.firstOrNull { it.label.equals(clean, ignoreCase = true) }
        val startsWith = apps.firstOrNull { it.label.startsWith(clean, ignoreCase = true) }
        val contains = apps.firstOrNull {
            it.label.contains(clean, ignoreCase = true) ||
                it.packageName.contains(clean, ignoreCase = true)
        }
        val match = exact ?: startsWith ?: contains
            ?: return DeviceActionOutcome(false, "I could not find an installed app matching \"$clean\".")

        val launchIntent = context.packageManager.getLaunchIntentForPackage(match.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return DeviceActionOutcome(false, "${match.label} cannot be launched directly.")

        return runCatching {
            context.startActivity(launchIntent)
            DeviceActionOutcome(true, "Opening ${match.label}.")
        }.getOrElse {
            DeviceActionOutcome(false, "Unable to launch ${match.label}: ${it.localizedMessage}")
        }
    }

    fun openAppByPackage(packageName: String): Boolean {
        if (packageName.isBlank() || packageName == context.packageName) return false
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return false
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun uninstallApp(query: String): DeviceActionOutcome {
        val clean = query.trim()
            .replace(Regex("(?i)\\b(uninstall|remove|delete|app|application|the|please)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.isBlank()) {
            return DeviceActionOutcome(false, "Please specify which app to uninstall.")
        }

        val apps = getInstalledLauncherApps()
        val exact = apps.firstOrNull { it.label.equals(clean, ignoreCase = true) }
        val startsWith = apps.firstOrNull { it.label.startsWith(clean, ignoreCase = true) }
        val contains = apps.firstOrNull {
            it.label.contains(clean, ignoreCase = true) ||
                it.packageName.contains(clean, ignoreCase = true)
        }
        var match = exact ?: startsWith ?: contains

        if (match == null) {
            val pm = context.packageManager
            val allApps = runCatching { pm.getInstalledApplications(0) }.getOrElse { emptyList() }
            val fallbackInfo = allApps.firstOrNull { appInfo ->
                if (appInfo.packageName == context.packageName) return@firstOrNull false
                val label = appInfo.loadLabel(pm).toString().trim()
                label.equals(clean, ignoreCase = true) ||
                    label.contains(clean, ignoreCase = true) ||
                    appInfo.packageName.contains(clean, ignoreCase = true)
            }
            if (fallbackInfo != null) {
                match = InstalledAppInfo(
                    label = fallbackInfo.loadLabel(pm).toString().trim().ifBlank { clean },
                    packageName = fallbackInfo.packageName
                )
            }
        }

        if (match == null) {
            return DeviceActionOutcome(false, "I could not find an installed app matching \"$clean\".")
        }

        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:${match.packageName}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startSafeActivity(
            intent = intent,
            successMsg = "Opening uninstall confirmation for ${match.label}.",
            failMsg = "Unable to launch uninstall for ${match.label}."
        )
    }

    fun setFlashlight(mode: String): DeviceActionOutcome {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return DeviceActionOutcome(false, "Camera hardware service unavailable.")

        val torchCameraId = runCatching {
            cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val lensFacing = chars.get(CameraCharacteristics.LENS_FACING)
                hasFlash && lensFacing == CameraCharacteristics.LENS_FACING_BACK
            } ?: cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()

        if (torchCameraId == null) {
            return DeviceActionOutcome(false, "No flashlight hardware detected on this device.")
        }

        val current = JarvisSystemBridge.flashlightOn.value
        val targetOn = when (mode.lowercase()) {
            "on", "enable", "true" -> true
            "off", "disable", "false" -> false
            else -> !current
        }

        return runCatching {
            cameraManager.setTorchMode(torchCameraId, targetOn)
            JarvisSystemBridge.setFlashlightState(targetOn)
            DeviceActionOutcome(true, if (targetOn) "Flashlight activated." else "Flashlight turned off.")
        }.getOrElse {
            DeviceActionOutcome(false, "Flashlight control unavailable: ${it.localizedMessage}")
        }
    }

    fun adjustVolume(streamName: String, levelPercent: Int?, direction: String?): DeviceActionOutcome {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return DeviceActionOutcome(false, "Audio service unavailable.")

        val (streamType, label) = when (streamName.lowercase()) {
            "ring", "ringtone" -> AudioManager.STREAM_RING to "Ringtone"
            "alarm" -> AudioManager.STREAM_ALARM to "Alarm"
            else -> AudioManager.STREAM_MUSIC to "Media"
        }

        val maxVol = audioManager.getStreamMaxVolume(streamType).coerceAtLeast(1)
        val currentVol = audioManager.getStreamVolume(streamType)

        val targetVol = when {
            levelPercent != null -> {
                val clamped = levelPercent.coerceIn(0, 100)
                ((clamped / 100f) * maxVol).roundToInt().coerceIn(0, maxVol)
            }
            direction.equals("up", true) || direction.equals("increase", true) -> {
                (currentVol + (maxVol / 5).coerceAtLeast(1)).coerceAtMost(maxVol)
            }
            direction.equals("down", true) || direction.equals("decrease", true) -> {
                (currentVol - (maxVol / 5).coerceAtLeast(1)).coerceAtLeast(0)
            }
            direction.equals("mute", true) -> 0
            direction.equals("max", true) -> maxVol
            else -> currentVol
        }

        return runCatching {
            audioManager.setStreamVolume(streamType, targetVol, AudioManager.FLAG_SHOW_UI)
            val pct = ((targetVol.toFloat() / maxVol) * 100f).roundToInt()
            DeviceActionOutcome(true, "$label volume set to $pct%.")
        }.getOrElse {
            DeviceActionOutcome(false, "Cannot modify $label volume: ${it.localizedMessage}")
        }
    }

    fun getVolumeSummary(): String {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return "N/A"
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val pct = ((cur.toFloat() / max) * 100f).roundToInt()
        return "$pct%"
    }

    fun controlMedia(command: String): DeviceActionOutcome {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return DeviceActionOutcome(false, "Audio service unavailable.")

        val keyCode = when (command.lowercase()) {
            "next", "skip" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev", "back" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }

        val eventTime = SystemClock.uptimeMillis()
        audioManager.dispatchMediaKeyEvent(KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, 0))
        audioManager.dispatchMediaKeyEvent(KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0))
        return DeviceActionOutcome(true, "Sent media command: ${command.lowercase()}.")
    }

    fun setAlarm(hour: Int, minute: Int, message: String): DeviceActionOutcome {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            putExtra(AlarmClock.EXTRA_MESSAGE, message.ifBlank { "Mars Jarvis Alarm" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startSafeActivity(
            intent = intent,
            successMsg = String.format("Setting alarm for %02d:%02d.", hour.coerceIn(0, 23), minute.coerceIn(0, 59)),
            failMsg = "No clock app available to set an alarm."
        )
    }

    fun setTimer(seconds: Int, message: String): DeviceActionOutcome {
        val safeSeconds = seconds.coerceAtLeast(1)
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, safeSeconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, message.ifBlank { "Mars Jarvis Timer" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startSafeActivity(
            intent = intent,
            successMsg = "Starting ${formatDuration(safeSeconds)} timer.",
            failMsg = "No timer app available on this device."
        )
    }

    fun createCalendarEvent(title: String, description: String): DeviceActionOutcome {
        val startMillis = System.currentTimeMillis() + 3_600_000L
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title.ifBlank { "Jarvis Scheduled Event" })
            if (description.isNotBlank()) {
                putExtra(CalendarContract.Events.DESCRIPTION, description)
            }
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, startMillis + 3_600_000L)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startSafeActivity(
            intent = intent,
            successMsg = "Opening calendar to save \"$title\".",
            failMsg = "No calendar app available."
        )
    }

    fun dialPhoneNumber(phoneNumber: String): DeviceActionOutcome {
        val clean = phoneNumber.trim()
        if (clean.isBlank()) {
            return DeviceActionOutcome(false, "Specify a phone number to dial.")
        }
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(clean)}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startSafeActivity(
            intent = intent,
            successMsg = "Opening dialer for $clean.",
            failMsg = "No phone dialer app available."
        )
    }

    fun composeSms(recipient: String, body: String): DeviceActionOutcome {
        val uri = if (recipient.isNotBlank()) {
            Uri.parse("smsto:${Uri.encode(recipient.trim())}")
        } else {
            Uri.parse("smsto:")
        }
        val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
            if (body.isNotBlank()) {
                putExtra("sms_body", body)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startSafeActivity(
            intent = intent,
            successMsg = "Opening messaging composer.",
            failMsg = "No SMS messaging app available."
        )
    }

    fun composeEmail(recipient: String, subject: String, body: String): DeviceActionOutcome {
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:${Uri.encode(recipient.trim())}")
            if (subject.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, subject)
            if (body.isNotBlank()) putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startSafeActivity(
            intent = intent,
            successMsg = "Opening email composer.",
            failMsg = "No email app available."
        )
    }

    fun webSearch(query: String): DeviceActionOutcome {
        val clean = query.trim()
        if (clean.isBlank()) return DeviceActionOutcome(false, "Specify what to search for.")
        val url = "https://www.google.com/search?q=${Uri.encode(clean)}"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startSafeActivity(
            intent = intent,
            successMsg = "Searching the web for \"$clean\".",
            failMsg = "No browser available for web search."
        )
    }

    fun openUrl(rawUrl: String): DeviceActionOutcome {
        val normalized = if (rawUrl.startsWith("http://", true) || rawUrl.startsWith("https://", true)) {
            rawUrl.trim()
        } else {
            "https://${rawUrl.trim()}"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startSafeActivity(
            intent = intent,
            successMsg = "Opening $normalized.",
            failMsg = "Unable to open URL $normalized."
        )
    }

    fun openMaps(destination: String, navigate: Boolean): DeviceActionOutcome {
        val clean = destination.trim()
        if (clean.isBlank()) return DeviceActionOutcome(false, "Specify a destination or place.")
        val uri = if (navigate) {
            Uri.parse("google.navigation:q=${Uri.encode(clean)}")
        } else {
            Uri.parse("geo:0,0?q=${Uri.encode(clean)}")
        }
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val direct = startSafeActivity(
            intent = intent,
            successMsg = if (navigate) "Starting navigation to $clean." else "Opening Maps for $clean.",
            failMsg = ""
        )
        if (direct.success) return direct
        return openUrl("https://maps.google.com/?q=${Uri.encode(clean)}")
    }

    fun openCamera(videoMode: Boolean): DeviceActionOutcome {
        val action = if (videoMode) {
            MediaStore.INTENT_ACTION_VIDEO_CAMERA
        } else {
            MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
        }
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return startSafeActivity(
            intent = intent,
            successMsg = if (videoMode) "Opening video camera." else "Opening camera.",
            failMsg = "No camera app available."
        )
    }

    fun openSystemSettings(panel: String): DeviceActionOutcome {
        val action = when (panel.lowercase()) {
            "wifi", "wi-fi" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Settings.Panel.ACTION_WIFI
            } else {
                Settings.ACTION_WIFI_SETTINGS
            }
            "internet", "network", "data" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Settings.Panel.ACTION_INTERNET_CONNECTIVITY
            } else {
                Settings.ACTION_WIRELESS_SETTINGS
            }
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display", "brightness", "screen" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound", "volume" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Settings.Panel.ACTION_VOLUME
            } else {
                Settings.ACTION_SOUND_SETTINGS
            }
            "battery", "power" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "location", "gps" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "notifications", "notification_access" -> Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
            "assistant", "default_assistant" -> Settings.ACTION_VOICE_INPUT_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return startSafeActivity(
            intent = intent,
            successMsg = "Opening ${panel.lowercase()} settings.",
            failMsg = "Could not open ${panel.lowercase()} settings."
        )
    }

    fun copyToClipboard(text: String): DeviceActionOutcome {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return DeviceActionOutcome(false, "Clipboard service unavailable.")
        cm.setPrimaryClip(ClipData.newPlainText("Mars Jarvis", text))
        return DeviceActionOutcome(true, "Copied to clipboard.")
    }

    fun runAccessibilityAction(action: String, argument: String?): DeviceActionOutcome {
        val service = JarvisSystemBridge.getAccessibilityService()
            ?: return DeviceActionOutcome(
                success = false,
                message = "Accessibility automation is not enabled yet. Enable Mars Jarvis Automation Bridge in Android Settings.",
                needsAccessibilityPermission = true
            )

        return when (action.lowercase()) {
            "read_screen" -> {
                val lines = service.captureScreenSnapshot()
                if (lines.isEmpty()) {
                    DeviceActionOutcome(true, "The active screen has no readable text nodes.")
                } else {
                    val preview = lines.take(8).joinToString(". ")
                    DeviceActionOutcome(true, "On screen: $preview")
                }
            }
            "click_text" -> {
                val target = argument.orEmpty().trim()
                if (target.isBlank()) {
                    DeviceActionOutcome(false, "Specify the button or label text to tap.")
                } else if (service.clickNodeByText(target)) {
                    DeviceActionOutcome(true, "Tapped \"$target\".")
                } else {
                    DeviceActionOutcome(false, "Could not find clickable element matching \"$target\".")
                }
            }
            "scroll_down" -> {
                if (service.scrollScreen(forward = true)) {
                    DeviceActionOutcome(true, "Scrolled down.")
                } else {
                    DeviceActionOutcome(false, "No scrollable view found on screen.")
                }
            }
            "scroll_up" -> {
                if (service.scrollScreen(forward = false)) {
                    DeviceActionOutcome(true, "Scrolled up.")
                } else {
                    DeviceActionOutcome(false, "No scrollable view found on screen.")
                }
            }
            "type_text" -> {
                val text = argument.orEmpty()
                if (text.isBlank()) {
                    DeviceActionOutcome(false, "Specify the text to type.")
                } else if (service.typeIntoFocusedField(text)) {
                    DeviceActionOutcome(true, "Typed \"$text\" into the active field.")
                } else {
                    DeviceActionOutcome(false, "No editable input field is currently focused.")
                }
            }
            "back", "home", "recents", "notifications", "quick_settings", "lock_screen" -> {
                if (service.runGlobalNavigation(action)) {
                    DeviceActionOutcome(true, "Executed system $action.")
                } else {
                    DeviceActionOutcome(false, "System $action could not be performed.")
                }
            }
            else -> DeviceActionOutcome(false, "Unknown screen automation action: $action")
        }
    }

    fun runNotificationAction(action: String): DeviceActionOutcome {
        val service = JarvisSystemBridge.getNotificationService()
            ?: return DeviceActionOutcome(
                success = false,
                message = "Notification access is not enabled yet. Grant Mars Jarvis Notification Relay in Settings.",
                needsNotificationPermission = true
            )

        return when (action.lowercase()) {
            "dismiss_all", "clear" -> {
                val cleared = service.dismissAllNonOngoing()
                DeviceActionOutcome(true, "Cleared $cleared notification${if (cleared == 1) "" else "s"}.")
            }
            else -> {
                val items = service.refreshActiveNotifications()
                if (items.isEmpty()) {
                    DeviceActionOutcome(true, "You have no active notifications.")
                } else {
                    val summary = items.take(4).joinToString(". ") { item ->
                        "${item.appLabel}: ${item.title.ifBlank { item.text }}"
                    }
                    DeviceActionOutcome(true, "You have ${items.size} notifications. $summary")
                }
            }
        }
    }

    private fun startSafeActivity(
        intent: Intent,
        successMsg: String,
        failMsg: String
    ): DeviceActionOutcome {
        return runCatching {
            context.startActivity(intent)
            DeviceActionOutcome(true, successMsg)
        }.getOrElse {
            DeviceActionOutcome(false, failMsg.ifBlank { "Action failed: ${it.localizedMessage}" })
        }
    }

    private fun formatDuration(totalSeconds: Int): String {
        val mins = totalSeconds / 60
        val secs = totalSeconds % 60
        return when {
            mins > 0 && secs > 0 -> "${mins}m ${secs}s"
            mins > 0 -> "${mins} minute${if (mins == 1) "" else "s"}"
            else -> "${secs} second${if (secs == 1) "" else "s"}"
        }
    }
}
