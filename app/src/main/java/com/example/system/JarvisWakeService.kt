package com.example.system

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.voice.JarvisCommandProcessor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

private const val WAKE_TAG = "JarvisWakeService"

/**
 * Passive Always-On / Manual-Ready Foreground Service.
 * - When Passive Always-Listen is ON: silently waits in background for the wake word
 *   (default "tony") with recognition stream chirps muted so there is zero beep loop.
 * - When Passive Always-Listen is OFF (Manual Mode): keeps the service alive and ready,
 *   releases the background SpeechRecognizer mic, and lets the user wake via Orb or Mic tap.
 * - On wake word detection: lights the non-touchable Gold/Blue Edge Glow for 1 second,
 *   fades out and removes the overlay, then listens silently in 2-minute Conversation Mode.
 */
class JarvisWakeService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var controller: JarvisEngineController
    private lateinit var windowManager: WindowManager

    private var speechRecognizer: SpeechRecognizer? = null
    private var edgeGlowView: GeminiEdgeGlowView? = null

    private var isStopped = false
    private var isPassiveMode = true
    private var isRecognizerActive = false
    private var isConversationMode = false
    private var currentWakeWord = "tony"

    private val restartRunnable = Runnable {
        startListeningCycle()
    }

    private val conversationTimeoutRunnable = Runnable {
        exitConversationModeSilently()
    }

    private val edgeGlowHideRunnable = Runnable {
        hideEdgeGlowWithFade()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        controller = JarvisEngineController.getInstance(applicationContext)
        val initialSettings = controller.uiState.value.memory.settings
        currentWakeWord = initialSettings.wakeWord.trim().lowercase().ifBlank { "tony" }
        isPassiveMode = initialSettings.continuousListening

        ensureNotificationChannel()
        startForegroundCompat()
        syncBridgeState()

        observePreferencesAndSpeechLocks()
        if (isPassiveMode) {
            scheduleRestart(delayMs = 350L)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                isStopped = true
                isPassiveMode = false
                exitConversationModeSilently()
                teardownRecognizer()
                SilentSpeechAudioController.ensureUnmutedNow(this)
                JarvisSystemBridge.setWakeServiceState(
                    running = false,
                    conversationActive = false,
                    passiveActive = false
                )
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_SET_PASSIVE_MODE -> {
                val requestedWake = intent.getStringExtra(EXTRA_WAKE_WORD)?.trim()?.lowercase()
                if (!requestedWake.isNullOrBlank()) {
                    currentWakeWord = requestedWake
                }
                val passiveEnabled = intent.getBooleanExtra(EXTRA_PASSIVE_ENABLED, isPassiveMode)
                applyPassiveModeState(passiveEnabled)
            }

            ACTION_START_OR_UPDATE, null -> {
                val requestedWake = intent?.getStringExtra(EXTRA_WAKE_WORD)?.trim()?.lowercase()
                if (!requestedWake.isNullOrBlank() && requestedWake != currentWakeWord) {
                    currentWakeWord = requestedWake
                    updateNotification()
                }
                if (intent?.hasExtra(EXTRA_PASSIVE_ENABLED) == true) {
                    val passiveEnabled = intent.getBooleanExtra(EXTRA_PASSIVE_ENABLED, isPassiveMode)
                    applyPassiveModeState(passiveEnabled)
                } else if (
                    isPassiveMode &&
                    !isRecognizerActive &&
                    !JarvisSystemBridge.ttsSpeaking.value &&
                    !JarvisSystemBridge.manualListeningActive.value
                ) {
                    scheduleRestart(delayMs = 280L)
                }
            }
        }
        return START_STICKY
    }

    private fun applyPassiveModeState(passiveEnabled: Boolean) {
        isPassiveMode = passiveEnabled
        if (!passiveEnabled) {
            // MANUAL MODE: keep service alive, release mic cleanly without killing service
            exitConversationModeSilently()
            pauseRecognizerForExternalSpeech(releaseRecognizer = true)
            SilentSpeechAudioController.ensureUnmutedNow(this)
            syncBridgeState()
            updateNotification()
        } else {
            syncBridgeState()
            updateNotification()
            if (!isRecognizerActive &&
                !JarvisSystemBridge.ttsSpeaking.value &&
                !JarvisSystemBridge.manualListeningActive.value
            ) {
                scheduleRestart(delayMs = 280L)
            }
        }
    }

    private fun syncBridgeState() {
        JarvisSystemBridge.setWakeServiceState(
            running = !isStopped,
            conversationActive = isConversationMode,
            passiveActive = !isStopped && isPassiveMode && hasMicPermission()
        )
    }

    private fun observePreferencesAndSpeechLocks() {
        serviceScope.launch {
            controller.uiState.collect { state ->
                val latestWake = state.memory.settings.wakeWord.trim().lowercase().ifBlank { "tony" }
                val latestPassive = state.memory.settings.continuousListening
                var changed = false
                if (latestWake != currentWakeWord) {
                    currentWakeWord = latestWake
                    changed = true
                }
                if (latestPassive != isPassiveMode && !isStopped) {
                    applyPassiveModeState(latestPassive)
                    changed = false // already updated notification
                }
                if (changed) {
                    updateNotification()
                }
            }
        }

        serviceScope.launch {
            JarvisSystemBridge.ttsSpeaking.collect { speaking ->
                if (isStopped) return@collect
                if (speaking) {
                    pauseRecognizerForExternalSpeech(releaseRecognizer = false)
                    SilentSpeechAudioController.ensureUnmutedNow(this@JarvisWakeService)
                } else {
                    if (isConversationMode) {
                        resetConversationSilenceTimer()
                    }
                    if (isPassiveMode && !JarvisSystemBridge.manualListeningActive.value) {
                        scheduleRestart(delayMs = 260L)
                    }
                }
            }
        }

        serviceScope.launch {
            JarvisSystemBridge.manualListeningActive.collect { manualActive ->
                if (isStopped) return@collect
                if (manualActive) {
                    // Completely release wake recognizer so Orb tap-to-talk gets a clean SpeechRecognizer
                    pauseRecognizerForExternalSpeech(releaseRecognizer = true)
                } else if (isPassiveMode && !JarvisSystemBridge.ttsSpeaking.value) {
                    scheduleRestart(delayMs = 500L)
                }
            }
        }
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun startListeningCycle() {
        if (isStopped || !isPassiveMode) return
        if (!hasMicPermission()) {
            syncBridgeState()
            scheduleRestart(delayMs = 3000L)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Log.w(WAKE_TAG, "SpeechRecognizer unavailable on device")
            return
        }
        if (JarvisSystemBridge.ttsSpeaking.value || JarvisSystemBridge.manualListeningActive.value) {
            return
        }

        runCatching {
            // Mute recognition beep streams briefly right around cancel() + startListening()
            SilentSpeechAudioController.muteBriefly(this, durationMs = 520L)
            val recognizer = ensureRecognizer()
            recognizer.cancel()
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 20_000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 8_000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 6_000L)
            }
            isRecognizerActive = true
            recognizer.startListening(intent)
            syncBridgeState()
        }.onFailure { err ->
            Log.w(WAKE_TAG, "Failed to start wake listening cycle: ${err.message}")
            isRecognizerActive = false
            if (isPassiveMode) {
                scheduleRestart(delayMs = 1400L)
            }
        }
    }

    private fun pauseRecognizerForExternalSpeech(releaseRecognizer: Boolean) {
        mainHandler.removeCallbacks(restartRunnable)
        isRecognizerActive = false
        runCatching {
            speechRecognizer?.cancel()
            if (releaseRecognizer) {
                speechRecognizer?.destroy()
                speechRecognizer = null
            }
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        if (isStopped || !isPassiveMode) return
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun ensureRecognizer(): SpeechRecognizer {
        val existing = speechRecognizer
        if (existing != null) return existing
        val created = SpeechRecognizer.createSpeechRecognizer(applicationContext)
        created.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                // Silent transition — no beep or vibration
                isRecognizerActive = false
            }

            override fun onError(error: Int) {
                // Silent error recovery — never play tones or vibrate in listening loop
                isRecognizerActive = false
                if (isStopped || !isPassiveMode) return
                val backoffMs = when (error) {
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 950L
                    SpeechRecognizer.ERROR_AUDIO -> 1100L
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> 2500L
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 1200L
                    else -> if (isConversationMode) 300L else 620L
                }
                if (!JarvisSystemBridge.ttsSpeaking.value && !JarvisSystemBridge.manualListeningActive.value) {
                    scheduleRestart(backoffMs)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (isStopped || !isPassiveMode) return
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (partial.isBlank()) return

                if (!isConversationMode && JarvisCommandProcessor.containsWakeWord(partial, currentWakeWord)) {
                    enterConversationMode()
                }
            }

            override fun onResults(results: Bundle?) {
                // Silent results handling — no tone/beep inside listening loop
                isRecognizerActive = false
                if (isStopped || !isPassiveMode) return
                val transcript = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()

                if (transcript.isNotBlank()) {
                    handleRecognizedTranscript(transcript)
                }

                if (!isStopped && isPassiveMode &&
                    !JarvisSystemBridge.ttsSpeaking.value &&
                    !JarvisSystemBridge.manualListeningActive.value
                ) {
                    scheduleRestart(if (isConversationMode) 280L else 550L)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        speechRecognizer = created
        return created
    }

    private fun handleRecognizedTranscript(transcript: String) {
        val wakeWord = currentWakeWord
        val hasWake = JarvisCommandProcessor.containsWakeWord(transcript, wakeWord)

        if (!isConversationMode) {
            // In passive always-listen mode, stay silent and ignore speech unless wake word is spoken
            if (!hasWake) return
            enterConversationMode()
            val remainder = JarvisCommandProcessor.stripWakeWord(transcript, wakeWord)
            if (remainder.isBlank()) {
                controller.handleWakeServicePromptOnly(wakeWord)
            } else {
                controller.handleWakeServiceCommand(remainder, fromActiveConversation = false)
            }
            return
        }

        // Active Conversation Mode (2 minutes): respond naturally without repeating wake word
        resetConversationSilenceTimer()
        val clean = if (hasWake) {
            JarvisCommandProcessor.stripWakeWord(transcript, wakeWord)
        } else {
            transcript.trim()
        }
        if (clean.isBlank()) return

        val lower = clean.lowercase()
        if (lower in listOf("go to sleep", "sleep mode", "stop listening", "bye", "goodbye", "dismiss")) {
            exitConversationModeSilently()
            return
        }

        controller.handleWakeServiceCommand(clean, fromActiveConversation = true)
    }

    private fun enterConversationMode() {
        val wasAlreadyActive = isConversationMode
        isConversationMode = true
        syncBridgeState()
        if (!wasAlreadyActive) {
            showEdgeGlowForOneSecond()
        }
        resetConversationSilenceTimer()
    }

    private fun resetConversationSilenceTimer() {
        mainHandler.removeCallbacks(conversationTimeoutRunnable)
        mainHandler.postDelayed(conversationTimeoutRunnable, CONVERSATION_TIMEOUT_MS)
    }

    private fun exitConversationModeSilently() {
        mainHandler.removeCallbacks(conversationTimeoutRunnable)
        if (!isConversationMode && edgeGlowView == null) return
        isConversationMode = false
        syncBridgeState()
        hideEdgeGlowWithFade()
    }

    /**
     * Shows the Gold/Blue Edge Glow for EXACTLY 1 second on wake word detection,
     * then smoothly fades alpha to 0 and removes the overlay so touches are never blocked
     * while silent 2-minute conversation listening continues in the background.
     */
    private fun showEdgeGlowForOneSecond() {
        if (!Settings.canDrawOverlays(this)) return
        mainHandler.removeCallbacks(edgeGlowHideRunnable)

        val existing = edgeGlowView
        if (existing != null) {
            existing.showGlow()
            mainHandler.postDelayed(edgeGlowHideRunnable, EDGE_GLOW_DURATION_MS)
            return
        }

        val view = GeminiEdgeGlowView(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        runCatching {
            windowManager.addView(view, params)
            edgeGlowView = view
            view.showGlow()
            mainHandler.postDelayed(edgeGlowHideRunnable, EDGE_GLOW_DURATION_MS)
        }
    }

    private fun hideEdgeGlowWithFade() {
        mainHandler.removeCallbacks(edgeGlowHideRunnable)
        val view = edgeGlowView ?: return
        view.fadeOut {
            if (edgeGlowView === view) {
                runCatching { windowManager.removeView(view) }
                edgeGlowView = null
            }
        }
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun teardownRecognizer() {
        mainHandler.removeCallbacksAndMessages(null)
        isRecognizerActive = false
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    override fun onDestroy() {
        isStopped = true
        isPassiveMode = false
        teardownRecognizer()
        SilentSpeechAudioController.ensureUnmutedNow(this)
        edgeGlowView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        edgeGlowView = null
        serviceScope.cancel()
        JarvisSystemBridge.setWakeServiceState(
            running = false,
            conversationActive = false,
            passiveActive = false
        )
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasMicPermission()) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.wake_service_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
    }

    private fun updateNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val displayWake = currentWakeWord.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
        }
        val openIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val toggleIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, JarvisWakeService::class.java).apply {
                action = ACTION_SET_PASSIVE_MODE
                putExtra(EXTRA_PASSIVE_ENABLED, !isPassiveMode)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = if (isPassiveMode) "Mars Jarvis Always-On" else "Mars Jarvis Ready"
        val text = if (isPassiveMode) {
            "Silently listening for '$displayWake'..."
        } else {
            "Manual Mode — Tap Orb or Mic to wake"
        }
        val actionLabel = if (isPassiveMode) "Manual Mode" else "Passive Listen"

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(openIntent)
            .addAction(Notification.Action.Builder(null, actionLabel, toggleIntent).build())
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "mars_jarvis_wake"
        private const val NOTIFICATION_ID = 4110
        private const val CONVERSATION_TIMEOUT_MS = 120_000L
        private const val EDGE_GLOW_DURATION_MS = 1_000L

        const val ACTION_START_OR_UPDATE = "com.example.action.START_WAKE_SERVICE"
        const val ACTION_SET_PASSIVE_MODE = "com.example.action.SET_PASSIVE_MODE"
        const val ACTION_STOP = "com.example.action.STOP_WAKE_SERVICE"
        const val EXTRA_WAKE_WORD = "extra_wake_word"
        const val EXTRA_PASSIVE_ENABLED = "extra_passive_enabled"
    }
}
