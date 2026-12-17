package com.example.system

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Translucent zero-UI handoff activity that triggers the Android system keyguard
 * unlock (fingerprint / face / PIN / pattern) without ever reading or storing
 * any user credential, password, or PIN.
 */
class LockScreenUnlockActivity : ComponentActivity() {

    private val resultDispatched = AtomicBoolean(false)
    private var userPresentReceiver: BroadcastReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguardManager == null || !keyguardManager.isKeyguardLocked) {
            finishWithResult(true)
            return
        }

        registerUnlockFallbackReceiver()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                keyguardManager.requestDismissKeyguard(
                    this,
                    object : KeyguardManager.KeyguardDismissCallback() {
                        override fun onDismissSucceeded() {
                            finishWithResult(true)
                        }

                        override fun onDismissCancelled() {
                            finishWithResult(false)
                        }

                        override fun onDismissError() {
                            finishWithResult(false)
                        }
                    }
                )
            }.onFailure {
                finishWithResult(false)
            }
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD)
        }
    }

    private fun registerUnlockFallbackReceiver() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_USER_PRESENT) {
                    finishWithResult(true)
                }
            }
        }
        userPresentReceiver = receiver
        val filter = IntentFilter(Intent.ACTION_USER_PRESENT)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(receiver, filter)
            }
        }
    }

    private fun finishWithResult(unlocked: Boolean) {
        if (resultDispatched.compareAndSet(false, true)) {
            JarvisSystemBridge.notifyUnlockResult(unlocked)
        }
        if (!isFinishing && !isDestroyed) {
            finish()
        }
    }

    override fun onDestroy() {
        userPresentReceiver?.let { receiver ->
            runCatching { unregisterReceiver(receiver) }
        }
        userPresentReceiver = null
        if (resultDispatched.compareAndSet(false, true)) {
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            JarvisSystemBridge.notifyUnlockResult(km != null && !km.isKeyguardLocked)
        }
        super.onDestroy()
    }
}
