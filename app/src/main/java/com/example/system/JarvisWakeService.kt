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
 * Always-On Wake Word Foreground Service.
 * Runs a battery-safe SpeechRecognizer loop for the configured wake word (default "tony"),
 * supports single-shot "Tony + command", activates Gemini-style Gold/Blue Edge Glow,
 * and stays in 2-minute Active Conversation Mode for natural follow-up commands.
 */
class JarvisWakeService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var controller: JarvisEngineController
    private lateinit var windowManager: WindowManager

    private var speechRecognizer: SpeechRecognizer? = null
    private var edgeGlowView: GeminiEdgeGlowView? = null

    private var isStopped = false
    private var isRecognizerActive = false
    private var isConversationMode = false
    private var currentWakeWord = "tony"

    private val restartRunnable = Runnable {
        startListeningCycle()
    }

    private val conversationTimeoutRunnable = Runnable {
        exitConversationModeSilently()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        controller = JarvisEngineController.getInstance(applicationContext)
        currentWakeWord = controller.uiState.value.memory.settings.wakeWord
            .trim().lowercase().ifBlank { "tony" }

        ensureNotificationChannel()
        startForegroundCompat()
        JarvisSystemBridge.setWakeServiceState(running = true, conversationActive = false)

        observePreferencesAndSpeechLocks()
        scheduleRestart(delayMs = 300L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                isStopped = true
                exitConversationModeSilently()
                teardownRecognizer()
                JarvisSystemBridge.setWakeServiceState(running = false, conversationActive = false)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START_OR_UPDATE -> {
                val requestedWake = intent.getStringExtra(EXTRA_WAKE_WORD)?.trim()?.lowercase()
                if (!requestedWake.isNullOrBlank() && requestedWake != currentWakeWord) {
                    currentWakeWord = requestedWake
                    updateNotification()
                }
                if (!isRecognizerActive && !JarvisSystemBridge.ttsSpeaking.value && !JarvisSystemBridge.manualListeningActive.value) {
                    scheduleRestart(delayMs = 250L)
                }
            }
        }
        return START_STICKY
    }

    private fun observePreferencesAndSpeechLocks() {
        serviceScope.launch {
            controller.uiState.collect { state ->
                val latestWake = state.memory.settings.wakeWord.trim().lowercase().ifBlank { "tony" }
                if (latestWake != currentWakeWord) {
                    currentWakeWord = latestWake
                    updateNotification()
                }
            }
        }

        serviceScope.launch {
            JarvisSystemBridge.ttsSpeaking.collect { speaking ->
                if (isStopped) return@collect
                if (speaking) {
                    pauseRecognizerForExternalSpeech()
                } else {
                    if (isConversationMode) {
                        resetConversationSilenceTimer()
                    }
                    if (!JarvisSystemBridge.manualListeningActive.value) {
                        scheduleRestart(delayMs = 220L)
                    }
                }
            }
        }

        serviceScope.launch {
            JarvisSystemBridge.manualListeningActive.collect { manualActive ->
                if (isStopped) return@collect
                if (manualActive) {
                    pauseRecognizerForExternalSpeech()
                } else if (!JarvisSystemBridge.ttsSpeaking.value) {
                    scheduleRestart(delayMs = 320L)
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
        if (isStopped) return
        if (!hasMicPermission()) {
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
            }
            isRecognizerActive = true
            recognizer.startListening(intent)
        }.onFailure { err ->
            Log.w(WAKE_TAG, "Failed to start wake listening cycle: ${err.message}")
            isRecognizerActive = false
            scheduleRestart(delayMs = 1200L)
        }
    }

    private fun pauseRecognizerForExternalSpeech() {
        mainHandler.removeCallbacks(restartRunnable)
        isRecognizerActive = false
        runCatching { speechRecognizer?.cancel() }
    }

    private fun scheduleRestart(delayMs: Long) {
        if (isStopped) return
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
                isRecognizerActive = false
            }

            override fun onError(error: Int) {
                isRecognizerActive = false
                if (isStopped) return
                val backoffMs = when (error) {
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 900L
                    SpeechRecognizer.ERROR_AUDIO -> 1000L
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> 2500L
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 1100L
                    else -> if (isConversationMode) 260L else 450L
                }
                if (!JarvisSystemBridge.ttsSpeaking.value && !JarvisSystemBridge.manualListeningActive.value) {
                    scheduleRestart(backoffMs)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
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
                isRecognizerActive = false
                val transcript = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()

                if (transcript.isNotBlank()) {
                    handleRecognizedTranscript(transcript)
                }

                if (!isStopped && !JarvisSystemBridge.ttsSpeaking.value && !JarvisSystemBridge.manualListeningActive.value) {
                    scheduleRestart(if (isConversationMode) 240L else 420L)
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
        isConversationMode = true
        JarvisSystemBridge.setWakeServiceState(running = true, conversationActive = true)
        showEdgeGlow()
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
        JarvisSystemBridge.setWakeServiceState(running = !isStopped, conversationActive = false)
        hideEdgeGlowWithFade()
    }

    private fun showEdgeGlow() {
        if (!Settings.canDrawOverlays(this)) return
        val existing = edgeGlowView
        if (existing != null) {
            existing.showGlow()
            return
        }
        val view = GeminiEdgeGlowView(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        runCatching {
            windowManager.addView(view, params)
            edgeGlowView = view
            view.showGlow()
        }
    }

    private fun hideEdgeGlowWithFade() {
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
        teardownRecognizer()
        edgeGlowView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        edgeGlowView = null
        serviceScope.cancel()
        JarvisSystemBridge.setWakeServiceState(running = false, conversationActive = false)
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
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
        val stopIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, JarvisWakeService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("Mars Jarvis Always-On")
            .setContentText("Mars Jarvis is listening for '$displayWake'...")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(openIntent)
            .addAction(Notification.Action.Builder(null, "Pause", stopIntent).build())
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "mars_jarvis_wake"
        private const val NOTIFICATION_ID = 4110
        private const val CONVERSATION_TIMEOUT_MS = 120_000L

        const val ACTION_START_OR_UPDATE = "com.example.action.START_WAKE_SERVICE"
        const val ACTION_STOP = "com.example.action.STOP_WAKE_SERVICE"
        const val EXTRA_WAKE_WORD = "extra_wake_word"
    }
}
