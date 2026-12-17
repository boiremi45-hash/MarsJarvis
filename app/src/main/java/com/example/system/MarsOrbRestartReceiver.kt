package com.example.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Restarts [MarsFloatingService] 2 seconds after the OS terminates it or removes the app task,
 * unless the user explicitly requested to hide/stop the orb ("Hide Orb" / "Mars hide" / toggle).
 */
class MarsOrbRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val appContext = context.applicationContext
        if (MarsFloatingService.isUserRequestedStop(appContext)) return
        if (!Settings.canDrawOverlays(appContext)) return

        runCatching {
            val restartIntent = Intent(appContext, MarsFloatingService::class.java).apply {
                action = MarsFloatingService.ACTION_RESTART
            }
            ContextCompat.startForegroundService(appContext, restartIntent)
        }.onFailure { err ->
            Log.w(TAG, "Deferred floating orb restart skipped by OS policy: ${err.message}")
        }
    }

    companion object {
        private const val TAG = "MarsOrbRestartReceiver"
    }
}
