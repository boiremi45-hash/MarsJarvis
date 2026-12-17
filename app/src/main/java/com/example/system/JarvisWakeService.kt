package com.example.system

import android.Manifest
import android.annotation.SuppressLint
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
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.sqrt

private const val WAKE_TAG = "JarvisWakeService"

/**
 * Gemini-Style Silent Trigger Foreground Service.
 *
 * Standby Mode ("Passive Trigger"):
 * - Monitors the phone microphone continuously using raw [AudioRecord] PCM Voice Activity Detection (VAD).
 * - NEVER loops [SpeechRecognizer] in standby, eliminating Android's annoying listening beep loop completely.
 * - Keeps a rolling ~1.8s PCM pre-roll buffer. Only when real human speech energy occurs does it verify the
 *   wake word ("tony" or user setting) ONCE (preferring Android 13+ EXTRA_AUDIO_SOURCE pipe replay, with a
 *   single silent fallback check + cooldown if unsupported).
 * - When wake word IS detected: lights up the screen edge ([GeminiEdgeGlowView]), executes an attached inline
 *   command immediately or opens ONE clean Gemini-style command capture session, then returns to silent
 *   [AudioRecord] trigger monitoring — zero beep loops.
 */
class JarvisWakeService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var controller: JarvisEngineController
    private lateinit var windowManager: WindowManager

    private var edgeGlowView: GeminiEdgeGlowView? = null
    private var vadMonitorJob: Job? = null

    @Volatile
    private var isStopped = false

    @Volatile
    private var isPassiveMode = true

    @Volatile
    private var isVerifyingWake = false

    @Volatile
    private var currentWakeWord = "tony"

    @Volatile
    private var cooldownUntilElapsedMs = 0L

    private var activeVerifierRecognizer: SpeechRecognizer? = null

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
        isPassiveMode = initialSettings.continuousListening && hasMicPermission()

        ensureNotificationChannel()
        when (startForegroundCompat(preferMicrophone = isPassiveMode)) {
            FgsStartResult.MICROPHONE_ACTIVE -> Unit
            FgsStartResult.SPECIAL_USE_ONLY -> isPassiveMode = false
            FgsStartResult.FAILED -> {
                isStopped = true
                isPassiveMode = false
                syncBridgeState()
                stopSelf()
                return
            }
        }
        syncBridgeState()

        observePreferencesAndSpeechLocks()
        if (isPassiveMode) {
            ensureSilentMicMonitorRunning()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (isStopped && intent?.action != ACTION_STOP) {
            isStopped = false
        }
        when (intent?.action) {
            ACTION_STOP -> {
                isStopped = true
                isPassiveMode = false
                stopSilentMicMonitor()
                teardownVerifierRecognizer()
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

            ACTION_PULSE_EDGE_GLOW -> {
                showEdgeGlowForDuration(EDGE_GLOW_DURATION_MS)
            }

            ACTION_START_OR_UPDATE -> {
                val requestedWake = intent.getStringExtra(EXTRA_WAKE_WORD)?.trim()?.lowercase()
                if (!requestedWake.isNullOrBlank() && requestedWake != currentWakeWord) {
                    currentWakeWord = requestedWake
                    updateNotification()
                }
                if (intent.hasExtra(EXTRA_PASSIVE_ENABLED)) {
                    val passiveEnabled = intent.getBooleanExtra(EXTRA_PASSIVE_ENABLED, isPassiveMode)
                    applyPassiveModeState(passiveEnabled)
                } else if (isPassiveMode) {
                    ensureSilentMicMonitorRunning()
                }
            }

            null -> {
                // OS restart with null intent: do not attempt background microphone promotion
                applyPassiveModeState(false)
            }
        }
        return START_NOT_STICKY
    }

    private fun applyPassiveModeState(passiveEnabled: Boolean) {
        if (!passiveEnabled || !hasMicPermission()) {
            isPassiveMode = false
            stopSilentMicMonitor()
            teardownVerifierRecognizer()
            SilentSpeechAudioController.ensureUnmutedNow(this)
            if (startForegroundCompat(preferMicrophone = false) == FgsStartResult.FAILED) {
                isStopped = true
                syncBridgeState()
                stopSelf()
                return
            }
        } else {
            val fgResult = startForegroundCompat(preferMicrophone = true)
            if (fgResult == FgsStartResult.MICROPHONE_ACTIVE && !isStopped) {
                isPassiveMode = true
                ensureSilentMicMonitorRunning()
            } else {
                isPassiveMode = false
                stopSilentMicMonitor()
                if (fgResult == FgsStartResult.FAILED) {
                    isStopped = true
                    syncBridgeState()
                    stopSelf()
                    return
                }
            }
        }
        syncBridgeState()
        if (!isStopped) {
            updateNotification()
        }
    }

    private fun syncBridgeState() {
        JarvisSystemBridge.setWakeServiceState(
            running = !isStopped,
            conversationActive = false,
            passiveActive = !isStopped && isPassiveMode && hasMicPermission()
        )
    }

    private fun observePreferencesAndSpeechLocks() {
        serviceScope.launch {
            controller.uiState
                .map { state ->
                    state.memory.settings.wakeWord.trim().lowercase().ifBlank { "tony" } to
                        state.memory.settings.continuousListening
                }
                .distinctUntilChanged()
                .collect { (latestWake, latestPassive) ->
                    var changed = false
                    if (latestWake != currentWakeWord) {
                        currentWakeWord = latestWake
                        changed = true
                    }
                    if (latestPassive != isPassiveMode && !isStopped) {
                        applyPassiveModeState(latestPassive)
                        changed = false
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
                    val ttsCooldown = if (JarvisSystemBridge.autoChatActive.value) 1_600L else 1_200L
                    cooldownUntilElapsedMs = SystemClock.elapsedRealtime() + ttsCooldown
                    stopSilentMicMonitor()
                    teardownVerifierRecognizer()
                    SilentSpeechAudioController.ensureUnmutedNow(this@JarvisWakeService)
                } else if (isPassiveMode && !JarvisSystemBridge.manualListeningActive.value && !isVerifyingWake) {
                    delay(280L)
                    ensureSilentMicMonitorRunning()
                }
            }
        }

        serviceScope.launch {
            JarvisSystemBridge.manualListeningActive.collect { manualActive ->
                if (isStopped) return@collect
                if (manualActive) {
                    stopSilentMicMonitor()
                    teardownVerifierRecognizer()
                } else if (isPassiveMode && !JarvisSystemBridge.ttsSpeaking.value && !isVerifyingWake) {
                    delay(400L)
                    ensureSilentMicMonitorRunning()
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

    private fun ensureSilentMicMonitorRunning() {
        if (isStopped || !isPassiveMode) return
        if (!hasMicPermission()) {
            isPassiveMode = false
            syncBridgeState()
            return
        }
        if (JarvisSystemBridge.ttsSpeaking.value ||
            JarvisSystemBridge.manualListeningActive.value ||
            isVerifyingWake
        ) {
            return
        }
        if (vadMonitorJob?.isActive == true) return
        if (startForegroundCompat(preferMicrophone = true) != FgsStartResult.MICROPHONE_ACTIVE) {
            isPassiveMode = false
            syncBridgeState()
            return
        }

        syncBridgeState()
        vadMonitorJob = serviceScope.launch {
            runSilentVadLoop()
        }
    }

    private fun stopSilentMicMonitor() {
        vadMonitorJob?.cancel()
        vadMonitorJob = null
    }

    @SuppressLint("MissingPermission")
    private suspend fun runSilentVadLoop() {
        while (serviceScope.isActive && !isStopped && isPassiveMode) {
            if (!hasMicPermission() ||
                JarvisSystemBridge.ttsSpeaking.value ||
                JarvisSystemBridge.manualListeningActive.value ||
                isVerifyingWake
            ) {
                delay(350L)
                continue
            }

            val now = SystemClock.elapsedRealtime()
            if (now < cooldownUntilElapsedMs) {
                delay((cooldownUntilElapsedMs - now).coerceAtMost(400L))
                continue
            }

            val capturedPcm = withContext(Dispatchers.IO) {
                waitForSpeechBurstWithAudioRecord()
            }

            if (capturedPcm == null ||
                isStopped ||
                !isPassiveMode ||
                JarvisSystemBridge.ttsSpeaking.value ||
                JarvisSystemBridge.manualListeningActive.value
            ) {
                delay(200L)
                continue
            }

            // Voice activity detected: verify ONCE whether the wake word was spoken
            isVerifyingWake = true
            val transcript = verifyWakeWordOnce(capturedPcm)
            isVerifyingWake = false

            if (isStopped || !isPassiveMode) break

            val wakeWord = currentWakeWord
            if (!transcript.isNullOrBlank() &&
                JarvisCommandProcessor.containsAnyWakeTrigger(transcript, wakeWord)
            ) {
                val remainder = JarvisCommandProcessor.stripAnyWakeTrigger(transcript, wakeWord)
                showEdgeGlowForDuration(EDGE_GLOW_DURATION_MS)
                cooldownUntilElapsedMs = SystemClock.elapsedRealtime() + 1_200L

                if (remainder.isNotBlank()) {
                    // User spoke "tony + command" in one go -> execute immediately!
                    controller.handleWakeServiceCommand(remainder, fromActiveConversation = false)
                } else {
                    // User only said wake word ("tony") -> light edge + open single command listen (like "Hey Google")
                    stopSilentMicMonitor()
                    controller.wakeWithEdgeGlowAndListen(wakeWord)
                    return
                }
            } else {
                // Ordinary speech or ambient noise without wake word -> stay completely silent with cooldown
                val waitCooldown = if (JarvisSystemBridge.autoChatActive.value) {
                    AUTO_CHAT_NON_WAKE_COOLDOWN_MS
                } else {
                    NON_WAKE_COOLDOWN_MS
                }
                cooldownUntilElapsedMs = SystemClock.elapsedRealtime() + waitCooldown
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun waitForSpeechBurstWithAudioRecord(): ByteArray? {
        val sampleRate = SAMPLE_RATE_HZ
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_BYTES * 4)

        val recorder = createBestAudioRecord(sampleRate, minBuf * 2) ?: return null
        val shortFrame = ShortArray(FRAME_SHORTS)
        val byteFrame = ByteArray(FRAME_BYTES)
        val preRollFrames = ArrayDeque<ByteArray>(PRE_ROLL_FRAME_COUNT + 2)
        val activeCapture = ByteArrayOutputStream(FRAME_BYTES * 45)

        var noiseFloorRms = 240.0
        var speechRunFrames = 0
        var silenceRunFrames = 0
        var inSpeechBurst = false

        try {
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                return null
            }

            while (!isStopped &&
                isPassiveMode &&
                !JarvisSystemBridge.ttsSpeaking.value &&
                !JarvisSystemBridge.manualListeningActive.value
            ) {
                val readCount = recorder.read(shortFrame, 0, shortFrame.size)
                if (readCount <= 0) {
                    if (readCount == AudioRecord.ERROR_INVALID_OPERATION || readCount == AudioRecord.ERROR_DEAD_OBJECT) {
                        break
                    }
                    continue
                }

                // Compute RMS energy
                var sumSq = 0.0
                for (i in 0 until readCount) {
                    val s = shortFrame[i].toDouble()
                    sumSq += s * s
                }
                val rms = sqrt(sumSq / readCount)

                // Convert shorts to little-endian PCM16 bytes
                ByteBuffer.wrap(byteFrame, 0, readCount * 2)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .asShortBuffer()
                    .put(shortFrame, 0, readCount)
                val frameCopy = byteFrame.copyOf(readCount * 2)

                val threshold = maxOf(noiseFloorRms * 2.9, MIN_SPEECH_RMS)

                if (!inSpeechBurst) {
                    if (preRollFrames.size >= PRE_ROLL_FRAME_COUNT) {
                        preRollFrames.removeFirst()
                    }
                    preRollFrames.addLast(frameCopy)

                    if (rms > threshold) {
                        speechRunFrames++
                        if (speechRunFrames >= SPEECH_ONSET_CONSECUTIVE_FRAMES) {
                            inSpeechBurst = true
                            silenceRunFrames = 0
                            preRollFrames.forEach { activeCapture.write(it) }
                        }
                    } else {
                        speechRunFrames = 0
                        noiseFloorRms = (noiseFloorRms * 0.96 + rms * 0.04).coerceIn(110.0, 1300.0)
                    }
                } else {
                    activeCapture.write(frameCopy)
                    if (rms > threshold * 0.72) {
                        silenceRunFrames = 0
                    } else {
                        silenceRunFrames++
                    }

                    val totalCaptureFrames = activeCapture.size() / FRAME_BYTES
                    val maxFrames = PRE_ROLL_FRAME_COUNT + MAX_POST_ONSET_FRAMES
                    if (silenceRunFrames >= END_OF_BURST_SILENCE_FRAMES || totalCaptureFrames >= maxFrames) {
                        return activeCapture.toByteArray()
                    }
                }
            }
        } catch (err: Exception) {
            Log.w(WAKE_TAG, "Silent AudioRecord VAD stopped: ${err.message}")
        } finally {
            runCatching {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    recorder.stop()
                }
            }
            runCatching { recorder.release() }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun createBestAudioRecord(sampleRate: Int, bufferBytes: Int): AudioRecord? {
        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (source in sources) {
            val candidate = runCatching {
                AudioRecord(
                    source,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes
                )
            }.getOrNull()
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                return candidate
            }
            runCatching { candidate?.release() }
        }
        return null
    }

    /**
     * Checks the wake phrase ONCE without any continuous loop.
     * On API 33+, first tries feeding the pre-roll PCM via EXTRA_AUDIO_SOURCE so the user
     * doesn't have to repeat the wake word; falls back once to a brief muted mic check if needed.
     */
    private suspend fun verifyWakeWordOnce(capturedPcm: ByteArray): String? {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && capturedPcm.size >= 3200) {
            val pipedResult = recognizeFromPcmPipeOnce(capturedPcm)
            if (!pipedResult.backendFailed) {
                return pipedResult.transcript
            }
        }

        // Single brief silent recognizer check if EXTRA_AUDIO_SOURCE isn't supported on this OEM
        return recognizeLiveBrieflyOnce()
    }

    private data class WakeVerifyOutcome(
        val transcript: String?,
        val backendFailed: Boolean
    )

    private suspend fun recognizeFromPcmPipeOnce(pcmBytes: ByteArray): WakeVerifyOutcome {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return WakeVerifyOutcome(null, backendFailed = true)
        }
        val pipe = runCatching { ParcelFileDescriptor.createPipe() }.getOrNull()
            ?: return WakeVerifyOutcome(null, backendFailed = true)
        val readFd = pipe[0]
        val writeFd = pipe[1]

        serviceScope.launch(Dispatchers.IO) {
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(writeFd).use { out ->
                    out.write(pcmBytes)
                    out.flush()
                }
            }
        }

        return try {
            withTimeoutOrNull(2_400L) {
                suspendCancellableCoroutine { cont ->
                    teardownVerifierRecognizer()
                    val recognizer = SpeechRecognizer.createSpeechRecognizer(applicationContext)
                    activeVerifierRecognizer = recognizer

                    fun finish(outcome: WakeVerifyOutcome) {
                        teardownVerifierRecognizer()
                        if (cont.isActive) cont.resume(outcome)
                    }

                    recognizer.setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {}
                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {}
                        override fun onEvent(eventType: Int, params: Bundle?) {}

                        override fun onPartialResults(partialResults: Bundle?) {
                            val partial = partialResults
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                ?.trim()
                                .orEmpty()
                            if (partial.isNotBlank() &&
                                JarvisCommandProcessor.containsAnyWakeTrigger(partial, currentWakeWord)
                            ) {
                                finish(WakeVerifyOutcome(partial, backendFailed = false))
                            }
                        }

                        override fun onResults(results: Bundle?) {
                            val text = results
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                ?.trim()
                            finish(WakeVerifyOutcome(text, backendFailed = false))
                        }

                        override fun onError(error: Int) {
                            val unsupported = error == SpeechRecognizer.ERROR_AUDIO ||
                                error == SpeechRecognizer.ERROR_CLIENT ||
                                error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ||
                                error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                            finish(WakeVerifyOutcome(null, backendFailed = unsupported))
                        }
                    })

                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(
                            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                        )
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readFd)
                        putExtra(
                            RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING,
                            AudioFormat.ENCODING_PCM_16BIT
                        )
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, SAMPLE_RATE_HZ)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    }
                    recognizer.startListening(intent)
                }
            } ?: WakeVerifyOutcome(null, backendFailed = true)
        } finally {
            teardownVerifierRecognizer()
            runCatching { readFd.close() }
        }
    }

    private suspend fun recognizeLiveBrieflyOnce(): String? {
        if (JarvisSystemBridge.ttsSpeaking.value || JarvisSystemBridge.manualListeningActive.value) {
            return null
        }
        return withTimeoutOrNull(2_600L) {
            suspendCancellableCoroutine { cont ->
                teardownVerifierRecognizer()
                SilentSpeechAudioController.muteBriefly(this@JarvisWakeService, durationMs = 700L)
                val recognizer = SpeechRecognizer.createSpeechRecognizer(applicationContext)
                activeVerifierRecognizer = recognizer

                fun finish(text: String?) {
                    teardownVerifierRecognizer()
                    if (cont.isActive) cont.resume(text)
                }

                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                            .orEmpty()
                        if (partial.isNotBlank() &&
                            JarvisCommandProcessor.containsAnyWakeTrigger(partial, currentWakeWord)
                        ) {
                            finish(partial)
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        val text = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                        finish(text)
                    }

                    override fun onError(error: Int) {
                        finish(null)
                    }
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1_500L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_100L)
                    putExtra(
                        RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                        900L
                    )
                }
                runCatching {
                    recognizer.startListening(intent)
                }.onFailure {
                    finish(null)
                }
            }
        }.also {
            teardownVerifierRecognizer()
        }
    }

    private fun teardownVerifierRecognizer() {
        runCatching {
            activeVerifierRecognizer?.cancel()
            activeVerifierRecognizer?.destroy()
        }
        activeVerifierRecognizer = null
    }

    private fun showEdgeGlowForDuration(durationMs: Long) {
        if (!Settings.canDrawOverlays(this)) return
        mainHandler.removeCallbacks(edgeGlowHideRunnable)

        val existing = edgeGlowView
        if (existing != null) {
            existing.showGlow()
            mainHandler.postDelayed(edgeGlowHideRunnable, durationMs)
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
            mainHandler.postDelayed(edgeGlowHideRunnable, durationMs)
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

    override fun onDestroy() {
        isStopped = true
        isPassiveMode = false
        mainHandler.removeCallbacksAndMessages(null)
        stopSilentMicMonitor()
        teardownVerifierRecognizer()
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

    private enum class FgsStartResult {
        MICROPHONE_ACTIVE,
        SPECIAL_USE_ONLY,
        FAILED
    }

    /**
     * Promotes/starts the foreground service safely across Android 11-16 (targetSDK 36).
     */
    private fun startForegroundCompat(preferMicrophone: Boolean): FgsStartResult {
        val notification = buildNotification()
        val canTryMic = preferMicrophone && hasMicPermission()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (canTryMic) {
                val micOk = runCatching {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    )
                    true
                }.onFailure { err ->
                    Log.w(WAKE_TAG, "Microphone FGS not eligible in current state: ${err.message}")
                }.getOrDefault(false)
                if (micOk) return FgsStartResult.MICROPHONE_ACTIVE
            }
            // Fallback to specialUse (no RECORD_AUDIO while-in-use restriction)
            val specialOk = runCatching {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
                true
            }.onFailure { err ->
                Log.w(WAKE_TAG, "SpecialUse FGS unavailable: ${err.message}")
            }.getOrDefault(false)
            return if (specialOk) FgsStartResult.SPECIAL_USE_ONLY else FgsStartResult.FAILED
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (canTryMic) {
                val micOk = runCatching {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    )
                    true
                }.onFailure { err ->
                    Log.w(WAKE_TAG, "Microphone FGS failed on API 30-33: ${err.message}")
                }.getOrDefault(false)
                if (micOk) return FgsStartResult.MICROPHONE_ACTIVE
            }
            val legacyOk = runCatching {
                startForeground(NOTIFICATION_ID, notification)
                true
            }.getOrDefault(false)
            return if (legacyOk) FgsStartResult.SPECIAL_USE_ONLY else FgsStartResult.FAILED
        }

        val preROk = runCatching {
            startForeground(NOTIFICATION_ID, notification)
            true
        }.getOrDefault(false)
        return when {
            !preROk -> FgsStartResult.FAILED
            canTryMic -> FgsStartResult.MICROPHONE_ACTIVE
            else -> FgsStartResult.SPECIAL_USE_ONLY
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
        val title = if (isPassiveMode) "Mars Jarvis Silent Trigger" else "Mars Jarvis Manual Mode"
        val text = if (isPassiveMode) {
            "Silently listening for 'Mars' / '$displayWake' (no beeps)..."
        } else {
            "Manual Mode — Tap Orb or Mic to wake"
        }
        val actionLabel = if (isPassiveMode) "Manual Mode" else "Enable Trigger"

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
        private const val EDGE_GLOW_DURATION_MS = 1_150L

        private const val SAMPLE_RATE_HZ = 16_000
        private const val FRAME_SHORTS = 640 // 40ms @ 16kHz
        private const val FRAME_BYTES = FRAME_SHORTS * 2
        private const val PRE_ROLL_FRAME_COUNT = 38 // ~1.52s rolling pre-roll
        private const val MAX_POST_ONSET_FRAMES = 28 // ~1.12s after onset
        private const val SPEECH_ONSET_CONSECUTIVE_FRAMES = 3
        private const val END_OF_BURST_SILENCE_FRAMES = 7
        private const val MIN_SPEECH_RMS = 580.0
        private const val NON_WAKE_COOLDOWN_MS = 1_800L
        private const val AUTO_CHAT_NON_WAKE_COOLDOWN_MS = 4_500L

        const val ACTION_START_OR_UPDATE = "com.example.action.START_WAKE_SERVICE"
        const val ACTION_SET_PASSIVE_MODE = "com.example.action.SET_PASSIVE_MODE"
        const val ACTION_PULSE_EDGE_GLOW = "com.example.action.PULSE_EDGE_GLOW"
        const val ACTION_STOP = "com.example.action.STOP_WAKE_SERVICE"
        const val EXTRA_WAKE_WORD = "extra_wake_word"
        const val EXTRA_PASSIVE_ENABLED = "extra_passive_enabled"
    }
}
