package com.example.system

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper

/**
 * Coordinates silent SpeechRecognizer starts/restarts so Android does not play
 * repetitive microphone chime loops, and plays a single clean confirmation tone
 * strictly after an action or AI answer completes.
 */
object SilentSpeechAudioController {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()

    private var mutedMusicByUs = false
    private var mutedSystemByUs = false
    private var mutedNotificationByUs = false
    private var toneGenerator: ToneGenerator? = null

    private val unmuteRunnable = Runnable {
        // Handler posts on main looper; context is held only via appContext captured on call
        cachedAppContext?.let { ensureUnmutedNow(it) }
    }

    @Volatile
    private var cachedAppContext: Context? = null

    /**
     * Briefly mutes recognition beep streams around SpeechRecognizer.cancel() / startListening(),
     * then automatically restores them after startup finishes.
     */
    fun muteBriefly(context: Context, durationMs: Long = 500L) {
        val appCtx = context.applicationContext
        cachedAppContext = appCtx
        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return

        synchronized(lock) {
            mainHandler.removeCallbacks(unmuteRunnable)
            muteStreamIfNeeded(am, AudioManager.STREAM_MUSIC)?.let { mutedByUs ->
                if (mutedByUs) mutedMusicByUs = true
            }
            muteStreamIfNeeded(am, AudioManager.STREAM_SYSTEM)?.let { mutedByUs ->
                if (mutedByUs) mutedSystemByUs = true
            }
            muteStreamIfNeeded(am, AudioManager.STREAM_NOTIFICATION)?.let { mutedByUs ->
                if (mutedByUs) mutedNotificationByUs = true
            }
            mainHandler.postDelayed(unmuteRunnable, durationMs.coerceIn(250L, 1200L))
        }
    }

    /**
     * Immediately restores any streams muted by this controller (called before TTS,
     * confirmation tones, or service teardown).
     */
    fun ensureUnmutedNow(context: Context) {
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return

        synchronized(lock) {
            mainHandler.removeCallbacks(unmuteRunnable)
            if (mutedMusicByUs) {
                runCatching {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
                }
                mutedMusicByUs = false
            }
            if (mutedSystemByUs) {
                runCatching {
                    am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_UNMUTE, 0)
                }
                mutedSystemByUs = false
            }
            if (mutedNotificationByUs) {
                runCatching {
                    am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_UNMUTE, 0)
                }
                mutedNotificationByUs = false
            }
        }
    }

    /**
     * Plays ONE short confirmation chime strictly after an action or AI response succeeds.
     */
    fun playSingleConfirmationTone(context: Context, voiceMuted: Boolean) {
        if (voiceMuted) return
        ensureUnmutedNow(context)
        runCatching {
            val tg = synchronized(lock) {
                toneGenerator ?: ToneGenerator(AudioManager.STREAM_MUSIC, 65).also {
                    toneGenerator = it
                }
            }
            tg.startTone(ToneGenerator.TONE_PROP_ACK, 120)
        }
    }

    /**
     * Plays ONE brief soft chime ONCE when wake word is detected or user taps the orb,
     * signaling transition from Green standby to Yellow listening mode.
     */
    fun playWakeChimeOnce(context: Context, voiceMuted: Boolean) {
        if (voiceMuted) return
        ensureUnmutedNow(context)
        runCatching {
            val tg = synchronized(lock) {
                toneGenerator ?: ToneGenerator(AudioManager.STREAM_MUSIC, 55).also {
                    toneGenerator = it
                }
            }
            tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 85)
        }
    }

    fun release() {
        cachedAppContext?.let { ensureUnmutedNow(it) }
        synchronized(lock) {
            mainHandler.removeCallbacks(unmuteRunnable)
            runCatching { toneGenerator?.release() }
            toneGenerator = null
        }
    }

    private fun muteStreamIfNeeded(am: AudioManager, streamType: Int): Boolean? {
        return runCatching {
            if (am.isVolumeFixed) return@runCatching false
            val alreadyMuted = am.isStreamMute(streamType)
            if (alreadyMuted) {
                false
            } else {
                am.adjustStreamVolume(streamType, AudioManager.ADJUST_MUTE, 0)
                true
            }
        }.getOrNull()
    }
}
