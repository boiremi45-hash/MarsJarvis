package com.example.system

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.ai.ScreenSuggestionOption
import com.example.ai.SuggestedReplyOption
import com.example.ui.components.ParticleFaceView
import com.example.ui.viewmodel.AiRoutingState
import com.example.ui.viewmodel.IncomingMessageAlert
import com.example.ui.viewmodel.JarvisUiState
import com.example.voice.VoiceActivationState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

class MarsFloatingService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var controller: JarvisEngineController
    private val serviceExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable is CancellationException) return@CoroutineExceptionHandler
        Log.e("MarsFloatingService", "Uncaught overlay coroutine error: ${throwable.message}", throwable)
    }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + serviceExceptionHandler)

    // Window 1: Orb + Typewriter Caption directly below it (shared ParticleFaceView)
    private var rootOrbLayout: LinearLayout? = null
    private var orbFrame: FrameLayout? = null
    private var orbView: ParticleFaceView? = null
    private var minimizeBtn: TextView? = null
    private var menuBtn: TextView? = null
    private var holdMicWrapper: FrameLayout? = null
    private var holdMicIcon: ImageView? = null
    private var captionView: TextView? = null
    private var orbParams: WindowManager.LayoutParams? = null

    // Window 2: Floating Action Cards (Orb Menu, Live Share Pill, Suggestions, Message Alert, Storage Result)
    private var cardContainer: LinearLayout? = null
    private var cardParams: WindowManager.LayoutParams? = null

    // Window 3: Full-screen Green Laser Storage Scan Animation
    private var scanOverlayView: MarsFloatingScanOverlayView? = null

    // Window 4: Full-screen Non-Touchable Mouse Pointer & Explain Mode Drag Highlight
    private var visualGuideView: MarsVisualGuideOverlayView? = null

    private var isMinimized = false
    private var isOrbMenuOpen = false
    private var userRequestedStop = false
    private var receiverRegistered = false
    private var isObservingState = false
    private var lastAppliedLockScreenFlag: Boolean? = null
    private var expandedSizePx = 0
    private var dotSizePx = 0
    private var touchSlop = 12
    private var lastCardSignature = ""

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            when (action) {
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    ensureOrbAttachedAndVisible()
                    serviceScope.launch {
                        delay(250L)
                        ensureOrbAttachedAndVisible()
                    }
                }
                Intent.ACTION_SCREEN_OFF -> {
                    syncOrbLockScreenVisibility()
                }
            }
        }
    }

    // Typewriter & watchdog state
    private var currentCaptionSource = ""
    private var currentTypedLength = 0
    private var cursorVisible = true
    private var typewriterJob: Job? = null
    private var cursorBlinkJob: Job? = null
    private var watchdogJob: Job? = null
    private var rmsCollectJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    private fun readUserRequestedStop(): Boolean {
        if (userRequestedStop) return true
        return getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_USER_REQUESTED_STOP, false)
    }

    private fun writeUserRequestedStop(stopped: Boolean) {
        userRequestedStop = stopped
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_USER_REQUESTED_STOP, stopped)
            .apply()
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        controller = JarvisEngineController.getInstance(applicationContext)

        val density = resources.displayMetrics.density
        val initialOrbDp = controller.uiState.value.orbConfig.orbSizeDp.coerceIn(60, 300).toFloat()
        expandedSizePx = (initialOrbDp * density).toInt()
        dotSizePx = (40f * density).toInt()
        touchSlop = ViewConfiguration.get(this).scaledTouchSlop

        ensureNotificationChannel()
        if (!startForegroundCompat()) {
            stopSelf()
            return
        }

        registerScreenStateReceiver()

        if (Settings.canDrawOverlays(this)) {
            createFloatingOverlay()
            startCursorBlinkLoop()
            observeEngineState()
            startOverlayWatchdog()
        } else {
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                writeUserRequestedStop(true)
                cancelScheduledRestart(applicationContext)
                controller.setFloatingOrbState(active = false, minimized = false)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_MINIMIZE -> minimizeToEdgeDot(stickRight = true)
            ACTION_EXPAND -> expandFromDot()
            ACTION_RESTART, null -> {
                // Sticky OS or 2s alarm restart: respect explicit user stop ("Hide Orb" / "Mars hide")
                if (readUserRequestedStop()) {
                    cancelScheduledRestart(applicationContext)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
            else -> writeUserRequestedStop(false)
        }
        if (intent != null && intent.action != ACTION_STOP && intent.action != ACTION_RESTART) {
            writeUserRequestedStop(false)
        }
        cancelScheduledRestart(applicationContext)

        if (!Settings.canDrawOverlays(this)) {
            controller.setFloatingOrbState(active = false, minimized = false)
            stopSelf()
            return START_NOT_STICKY
        }

        ensureOrbAttachedAndVisible()
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        clampOrbPositionToScreen()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        ensureServiceRestartedIfAllowed()
    }

    private fun registerScreenStateReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            ContextCompat.registerReceiver(
                this,
                screenStateReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
        }
    }

    private fun isKeyguardCurrentlyLocked(): Boolean {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return km?.isKeyguardLocked == true
    }

    private fun syncOrbLockScreenVisibility() {
        val root = rootOrbLayout ?: return
        val allowOnLockScreen = controller.uiState.value.orbConfig.showOrbOnLockScreen
        val locked = isKeyguardCurrentlyLocked()
        val desiredVisibility = if (locked && !allowOnLockScreen) View.GONE else View.VISIBLE
        if (root.visibility != desiredVisibility) {
            root.visibility = desiredVisibility
        }
        if (locked && !allowOnLockScreen) {
            cardContainer?.visibility = View.GONE
        }
    }

    private fun applyLockScreenWindowFlags(showOnLockScreen: Boolean) {
        if (lastAppliedLockScreenFlag == showOnLockScreen) return
        lastAppliedLockScreenFlag = showOnLockScreen
        @Suppress("DEPRECATION")
        val lockFlags = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON

        orbParams?.let { params ->
            params.flags = if (showOnLockScreen) params.flags or lockFlags else params.flags and lockFlags.inv()
            rootOrbLayout?.let { root ->
                if (root.isAttachedToWindow) runCatching { windowManager.updateViewLayout(root, params) }
            }
        }
        cardParams?.let { params ->
            params.flags = if (showOnLockScreen) params.flags or lockFlags else params.flags and lockFlags.inv()
            cardContainer?.let { cards ->
                if (cards.isAttachedToWindow) runCatching { windowManager.updateViewLayout(cards, params) }
            }
        }
        syncOrbLockScreenVisibility()
    }

    private fun ensureOrbAttachedAndVisible() {
        if (readUserRequestedStop() || !Settings.canDrawOverlays(this)) return
        val root = rootOrbLayout
        if (root == null) {
            createFloatingOverlay()
            startCursorBlinkLoop()
            observeEngineState()
            startOverlayWatchdog()
            return
        }
        val params = orbParams
        if (!root.isAttachedToWindow && params != null) {
            runCatching { windowManager.addView(root, params) }
        }
        cardContainer?.let { cards ->
            val cParams = cardParams
            if (!cards.isAttachedToWindow && cParams != null) {
                runCatching { windowManager.addView(cards, cParams) }
            }
        }
        syncOrbLockScreenVisibility()
        clampOrbPositionToScreen()
        controller.setFloatingOrbState(active = true, minimized = isMinimized)
    }

    private fun startOverlayWatchdog() {
        if (watchdogJob?.isActive == true) return
        watchdogJob = serviceScope.launch {
            while (isActive) {
                delay(WATCHDOG_INTERVAL_MS)
                if (readUserRequestedStop()) break
                if (!Settings.canDrawOverlays(this@MarsFloatingService)) continue
                val root = rootOrbLayout
                if (root == null || !root.isAttachedToWindow) {
                    ensureOrbAttachedAndVisible()
                } else {
                    syncOrbLockScreenVisibility()
                }
            }
        }
    }

    private fun clampOrbPositionToScreen() {
        val root = rootOrbLayout ?: return
        val params = orbParams ?: return
        val currentWidth = if (isMinimized) dotSizePx else expandedSizePx
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val density = resources.displayMetrics.density
        val extraBottomPx = if (isMinimized) (24f * density).toInt() else (76f * density).toInt()
        params.x = params.x.coerceIn(0, (screenW - currentWidth).coerceAtLeast(0))
        params.y = params.y.coerceIn(
            (20f * density).toInt(),
            (screenH - currentWidth - extraBottomPx).coerceAtLeast(0)
        )
        if (root.isAttachedToWindow) {
            runCatching { windowManager.updateViewLayout(root, params) }
        }
    }

    private fun ensureServiceRestartedIfAllowed() {
        if (readUserRequestedStop()) return
        if (!Settings.canDrawOverlays(applicationContext)) return
        scheduleRestartInTwoSeconds(applicationContext)
    }

    private fun startForegroundCompat(): Boolean {
        val notification = buildNotification()
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        }.getOrElse { err ->
            Log.e("MarsFloatingService", "startForegroundCompat failed: ${err.message}", err)
            false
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

    private fun createFloatingOverlay() {
        val dm = resources.displayMetrics
        val density = dm.density
        val type = overlayWindowType()

        val showOnLockScreen = controller.uiState.value.orbConfig.showOrbOnLockScreen
        @Suppress("DEPRECATION")
        val initialLockFlags = if (showOnLockScreen) {
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        } else {
            0
        }
        lastAppliedLockScreenFlag = showOnLockScreen

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                initialLockFlags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dm.widthPixels - expandedSizePx - (24f * density).toInt()
            y = (dm.heightPixels * 0.36f).toInt()
        }

        val rootColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }

        val frame = FrameLayout(this)

        val orb = ParticleFaceView(this).apply {
            contentDescription = "Mars Jarvis Floating Orb"
        }
        frame.addView(
            orb,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Small top-left menu button ("⋯") for Scan Phone Storage, Share Screen, Options, etc.
        val badgeSize = (24f * density).toInt()
        val menuBadge = TextView(this).apply {
            text = "⋯"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.rgb(0, 255, 136))
            gravity = Gravity.CENTER
            contentDescription = "Open Mars Orb menu"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(235, 16, 20, 18))
                setStroke((1.2f * density).toInt().coerceAtLeast(1), Color.rgb(0, 255, 136))
            }
            setOnClickListener {
                isOrbMenuOpen = !isOrbMenuOpen
                renderOverlayCards(controller.uiState.value, forceRebuild = true)
            }
        }
        val menuParams = FrameLayout.LayoutParams(badgeSize, badgeSize).apply {
            gravity = Gravity.TOP or Gravity.START
            topMargin = (2f * density).toInt()
            marginStart = (2f * density).toInt()
        }
        frame.addView(menuBadge, menuParams)

        // Small top-right "-" button to minimize to 40dp edge dot
        val minBadge = TextView(this).apply {
            text = "−"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.rgb(255, 215, 0))
            gravity = Gravity.CENTER
            contentDescription = "Minimize floating orb"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(235, 26, 26, 26))
                setStroke((1.2f * density).toInt().coerceAtLeast(1), Color.rgb(255, 215, 0))
            }
            setOnClickListener {
                minimizeToEdgeDot(stickRight = (params.x + expandedSizePx / 2) >= dm.widthPixels / 2)
            }
        }
        val minParams = FrameLayout.LayoutParams(badgeSize, badgeSize).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = (2f * density).toInt()
            marginEnd = (2f * density).toInt()
        }
        frame.addView(minBadge, minParams)

        rootColumn.addView(frame, LinearLayout.LayoutParams(expandedSizePx, expandedSizePx))

        // Manual Hold-to-Talk Mic Button (48dp touch target, sleek 34dp visual pill)
        val holdTouchPx = (48f * density).toInt()
        val holdVisualPx = (34f * density).toInt()
        val holdBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.rgb(255, 215, 0))
            setStroke((1.5f * density).toInt().coerceAtLeast(2), Color.argb(190, 255, 255, 255))
        }
        val holdIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_mic_hold)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            val iconPad = (7f * density).toInt()
            setPadding(iconPad, iconPad, iconPad, iconPad)
            contentDescription = null
        }
        val holdVisual = FrameLayout(this).apply {
            background = holdBg
            addView(
                holdIcon,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
        val holdWrapper = FrameLayout(this).apply {
            contentDescription = "Hold to speak"
            isClickable = true
            addView(
                holdVisual,
                FrameLayout.LayoutParams(holdVisualPx, holdVisualPx).apply {
                    gravity = Gravity.CENTER
                }
            )
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.animate().scaleX(1.08f).scaleY(1.08f).setDuration(80L).start()
                        holdBg.setColor(Color.rgb(0, 255, 136))
                        runCatching { controller.startHoldToTalkFromOverlay() }
                            .onFailure { Log.e("MarsFloatingService", "startHoldToTalkFromOverlay failed: ${it.message}", it) }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(80L).start()
                        holdBg.setColor(Color.rgb(255, 215, 0))
                        runCatching { controller.releaseHoldToTalkFromOverlay() }
                            .onFailure { Log.e("MarsFloatingService", "releaseHoldToTalkFromOverlay failed: ${it.message}", it) }
                        v.performClick()
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(80L).start()
                        holdBg.setColor(Color.rgb(255, 215, 0))
                        runCatching { controller.releaseHoldToTalkFromOverlay() }
                            .onFailure { Log.e("MarsFloatingService", "releaseHoldToTalkFromOverlay failed: ${it.message}", it) }
                        true
                    }
                    else -> false
                }
            }
        }
        val holdWrapperParams = LinearLayout.LayoutParams(holdTouchPx, holdTouchPx).apply {
            topMargin = (2f * density).toInt()
        }
        rootColumn.addView(holdWrapper, holdWrapperParams)

        // Exact Typewriter Caption directly BELOW the Orb:
        // WHITE ONLY (#FFFFFF), TRANSPARENT background (NO box/card), 12.5sp, centered, blinking cursor |
        val caption = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            gravity = Gravity.CENTER_HORIZONTAL
            maxWidth = (180f * density).toInt()
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(1.5f, 0f, 1f, Color.argb(180, 0, 0, 0))
            visibility = View.GONE
        }
        val captionParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = (2f * density).toInt()
        }
        rootColumn.addView(caption, captionParams)

        val gestureDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    if (isMinimized) {
                        expandFromDot()
                    } else {
                        runCatching { controller.activateFromFloatingOrb() }
                            .onFailure { Log.e("MarsFloatingService", "activateFromFloatingOrb failed: ${it.message}", it) }
                    }
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (isMinimized) {
                        expandFromDot()
                    } else {
                        val stickRight = (params.x + expandedSizePx / 2) >= dm.widthPixels / 2
                        minimizeToEdgeDot(stickRight)
                    }
                    return true
                }

                override fun onLongPress(e: MotionEvent) {
                    if (!isMinimized) {
                        isOrbMenuOpen = !isOrbMenuOpen
                        renderOverlayCards(controller.uiState.value, forceRebuild = true)
                    }
                }
            }
        )

        orb.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var touchStartX = 0f
            private var touchStartY = 0f
            private var moved = false

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                gestureDetector.onTouchEvent(event)
                val currentWidth = if (isMinimized) dotSizePx else expandedSizePx
                val screenW = resources.displayMetrics.widthPixels
                val screenH = resources.displayMetrics.heightPixels

                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        touchStartX = event.rawX
                        touchStartY = event.rawY
                        moved = false
                        return true
                    }

                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - touchStartX).toInt()
                        val dy = (event.rawY - touchStartY).toInt()
                        if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                            moved = true
                        }
                        if (moved) {
                            val extraBottomPx = if (isMinimized) (36f * density).toInt() else (76f * density).toInt()
                            params.x = (startX + dx).coerceIn(0, (screenW - currentWidth).coerceAtLeast(0))
                            params.y = (startY + dy).coerceIn(
                                (24f * density).toInt(),
                                (screenH - currentWidth - extraBottomPx).coerceAtLeast(0)
                            )
                            runCatching { windowManager.updateViewLayout(rootColumn, params) }
                        }
                        return true
                    }

                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (moved) {
                            if (isMinimized) {
                                val stickRight = (params.x + dotSizePx / 2) >= screenW / 2
                                params.x = if (stickRight) (screenW - dotSizePx).coerceAtLeast(0) else 0
                                runCatching { windowManager.updateViewLayout(rootColumn, params) }
                            } else {
                                clampOrbPositionToScreen()
                            }
                        }
                        return true
                    }
                }
                return false
            }
        })

        // Secondary Floating Cards Window (Menu, Live Share Pill, Suggestions, Message Alert, Storage Card)
        val cardsLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            setPadding((14f * density).toInt(), 0, (14f * density).toInt(), 0)
        }
        val cParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or initialLockFlags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (36f * density).toInt()
        }

        orbParams = params
        rootOrbLayout = rootColumn
        orbFrame = frame
        orbView = orb
        minimizeBtn = minBadge
        menuBtn = menuBadge
        holdMicWrapper = holdWrapper
        holdMicIcon = holdIcon
        captionView = caption
        cardContainer = cardsLayout
        cardParams = cParams

        runCatching {
            windowManager.addView(rootColumn, params)
            windowManager.addView(cardsLayout, cParams)
            syncOrbLockScreenVisibility()
            controller.setFloatingOrbState(active = true, minimized = false)
        }.onFailure { err ->
            Log.e("MarsFloatingService", "createFloatingOverlay addView failed; retrying shortly: ${err.message}", err)
            if (!readUserRequestedStop()) {
                serviceScope.launch {
                    delay(1_200L)
                    if (!readUserRequestedStop() && Settings.canDrawOverlays(this@MarsFloatingService)) {
                        runCatching {
                            if (rootColumn.isAttachedToWindow.not()) windowManager.addView(rootColumn, params)
                            if (cardsLayout.isAttachedToWindow.not()) windowManager.addView(cardsLayout, cParams)
                            syncOrbLockScreenVisibility()
                            controller.setFloatingOrbState(active = true, minimized = false)
                        }.onFailure { retryErr ->
                            Log.e("MarsFloatingService", "Overlay re-attach retry failed: ${retryErr.message}", retryErr)
                        }
                    }
                }
            }
        }
    }

    private fun minimizeToEdgeDot(stickRight: Boolean) {
        val root = rootOrbLayout ?: return
        val frame = orbFrame ?: return
        val params = orbParams ?: return
        val screenW = resources.displayMetrics.widthPixels

        isMinimized = true
        isOrbMenuOpen = false
        minimizeBtn?.visibility = View.GONE
        menuBtn?.visibility = View.GONE
        holdMicWrapper?.visibility = View.GONE
        captionView?.visibility = View.GONE

        frame.layoutParams = (frame.layoutParams as LinearLayout.LayoutParams).apply {
            width = dotSizePx
            height = dotSizePx
        }
        params.x = if (stickRight) (screenW - dotSizePx).coerceAtLeast(0) else 0
        runCatching { windowManager.updateViewLayout(root, params) }

        controller.pauseFromMinimizedOrb()
        val state = controller.uiState.value
        pushOrbVisualState(state, minimized = true)
        renderOverlayCards(state, forceRebuild = true)
    }

    private fun expandFromDot() {
        val root = rootOrbLayout ?: return
        val frame = orbFrame ?: return
        val params = orbParams ?: return
        val screenW = resources.displayMetrics.widthPixels
        val marginPx = (14f * resources.displayMetrics.density).toInt()

        isMinimized = false
        minimizeBtn?.visibility = View.VISIBLE
        menuBtn?.visibility = View.VISIBLE
        holdMicWrapper?.visibility = View.VISIBLE

        frame.layoutParams = (frame.layoutParams as LinearLayout.LayoutParams).apply {
            width = expandedSizePx
            height = expandedSizePx
        }
        params.x = if (params.x > screenW / 2) {
            (screenW - expandedSizePx - marginPx).coerceAtLeast(0)
        } else {
            marginPx
        }
        if (root.isAttachedToWindow) {
            runCatching { windowManager.updateViewLayout(root, params) }
        }

        controller.setFloatingOrbState(active = true, minimized = false)
        val state = controller.uiState.value
        updateCaptionText(state.liveActionCaption)
        pushOrbVisualState(state, minimized = false)
        renderOverlayCards(state, forceRebuild = true)
    }

    private fun pushOrbVisualState(state: JarvisUiState, minimized: Boolean) {
        val thinkingYellow = state.aiRoutingState == AiRoutingState.Processing
        val listeningYellow = state.voiceActivationState == VoiceActivationState.LISTENING_COMMAND ||
            state.isConversationModeActive ||
            state.isHoldToTalkActive
        val speakingGreen = state.voiceActivationState == VoiceActivationState.SPEAKING &&
            !listeningYellow &&
            !thinkingYellow
        val working = state.isPlanRunning ||
            state.isStorageScanning ||
            state.aiRoutingState != AiRoutingState.Idle
        val autoChatStatic = state.autoChatState.isActive
        orbView?.updateState(
            isListeningYellow = listeningYellow,
            isSpeaking = speakingGreen,
            isWorking = working && !autoChatStatic,
            minimized = minimized,
            rms = if (minimized || autoChatStatic) 0f else controller.rmsLevel.value,
            alertPulse = state.floatingOrbAlertPulse && !autoChatStatic,
            config = state.orbConfig,
            showFaceWhenIdleOrSpeaking = true,
            isThinkingYellow = thinkingYellow,
            isStaticPaused = autoChatStatic
        )
    }

    private fun applyUpdatedOrbSizeIfChanged(newSizeDp: Float) {
        val density = resources.displayMetrics.density
        val targetPx = (newSizeDp.coerceIn(60f, 300f) * density).toInt()
        if (targetPx == expandedSizePx) return
        expandedSizePx = targetPx
        if (!isMinimized) {
            val frame = orbFrame ?: return
            frame.layoutParams = (frame.layoutParams as LinearLayout.LayoutParams).apply {
                width = expandedSizePx
                height = expandedSizePx
            }
            clampOrbPositionToScreen()
        }
    }

    private fun observeEngineState() {
        if (isObservingState) return
        isObservingState = true
        rmsCollectJob?.cancel()
        rmsCollectJob = serviceScope.launch {
            controller.rmsLevel.collect { rms ->
                val pauseOrb = isMinimized || controller.uiState.value.autoChatState.isActive
                orbView?.setRmsLevel(if (pauseOrb) 0f else rms)
            }
        }
        serviceScope.launch {
            controller.uiState
                .distinctUntilChanged { a, b -> a.copy(rmsLevel = 0f) == b.copy(rmsLevel = 0f) }
                .collect { state ->
                    applyUpdatedOrbSizeIfChanged(state.orbConfig.orbSizeDp.toFloat())
                    applyLockScreenWindowFlags(state.orbConfig.showOrbOnLockScreen)
                    pushOrbVisualState(state, minimized = isMinimized)
                    updateCaptionText(state.liveActionCaption)
                    syncStorageScanOverlay(state.isStorageScanning, state.storageScanProgress)
                    renderOverlayCards(state, forceRebuild = false)
                }
        }
        serviceScope.launch {
            JarvisSystemBridge.visualGuideEvents.collect { command ->
                handleVisualGuideCommand(command)
            }
        }
    }

    private fun ensureVisualGuideView(): MarsVisualGuideOverlayView? {
        visualGuideView?.let { if (it.isAttachedToWindow) return it }
        if (!Settings.canDrawOverlays(this)) return null
        val view = MarsVisualGuideOverlayView(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        return runCatching {
            windowManager.addView(view, params)
            visualGuideView = view
            view
        }.getOrNull()
    }

    private fun handleVisualGuideCommand(command: VisualGuideCommand) {
        when (command) {
            is VisualGuideCommand.MoveAndTap -> {
                ensureVisualGuideView()?.moveAndTap(
                    command.x,
                    command.y,
                    showPointer = command.showPointer
                )
            }
            is VisualGuideCommand.DragHighlight -> {
                if (!command.showPointer && !command.showHighlight) return
                ensureVisualGuideView()?.dragHighlight(
                    startX = command.startX,
                    startY = command.startY,
                    endX = command.endX,
                    endY = command.endY,
                    showPointer = command.showPointer,
                    showHighlight = command.showHighlight
                )
            }
            is VisualGuideCommand.Spotlight -> {
                ensureVisualGuideView()?.showSpotlight(
                    left = command.left,
                    top = command.top,
                    right = command.right,
                    bottom = command.bottom,
                    label = command.label,
                    dimOutside = command.dimOutside,
                    pulse = command.pulse,
                    autoHideMs = command.autoHideMs
                )
            }
            is VisualGuideCommand.ShowCopiedPill -> {
                ensureVisualGuideView()?.showCopiedPill(
                    text = command.text,
                    durationMs = command.durationMs
                )
            }
            VisualGuideCommand.HideAll -> {
                visualGuideView?.hideAll()
            }
        }
    }

    private fun updateCaptionText(newCaption: String) {
        val view = captionView ?: return
        if (isMinimized || newCaption.isBlank()) {
            typewriterJob?.cancel()
            currentCaptionSource = ""
            currentTypedLength = 0
            view.visibility = View.GONE
            return
        }
        view.visibility = View.VISIBLE
        if (newCaption == currentCaptionSource) return
        val startIndex = if (currentCaptionSource.isNotEmpty() && newCaption.startsWith(currentCaptionSource)) {
            currentTypedLength.coerceIn(0, newCaption.length)
        } else {
            0
        }
        currentCaptionSource = newCaption
        currentTypedLength = startIndex
        refreshCaptionDisplay()
        typewriterJob?.cancel()
        typewriterJob = serviceScope.launch {
            for (i in (startIndex + 1)..newCaption.length) {
                currentTypedLength = i
                refreshCaptionDisplay()
                delay(24L)
            }
        }
    }

    private fun startCursorBlinkLoop() {
        cursorBlinkJob?.cancel()
        cursorBlinkJob = serviceScope.launch {
            while (true) {
                delay(480L)
                cursorVisible = !cursorVisible
                if (!isMinimized && currentCaptionSource.isNotBlank()) {
                    refreshCaptionDisplay()
                }
            }
        }
    }

    private fun refreshCaptionDisplay() {
        val view = captionView ?: return
        if (currentCaptionSource.isBlank()) {
            view.visibility = View.GONE
            return
        }
        val slice = currentCaptionSource.take(currentTypedLength)
        val cursor = if (cursorVisible) "|" else " "
        view.text = "$slice$cursor"
    }

    private fun syncStorageScanOverlay(scanning: Boolean, progress: Int) {
        if (scanning) {
            if (scanOverlayView == null) {
                val view = MarsFloatingScanOverlayView(this)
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
                    scanOverlayView = view
                }
            }
            scanOverlayView?.setScanPercent(progress)
        } else {
            scanOverlayView?.let { view ->
                runCatching { windowManager.removeView(view) }
            }
            scanOverlayView = null
        }
    }

    private fun renderOverlayCards(state: JarvisUiState, forceRebuild: Boolean) {
        val container = cardContainer ?: return
        val signature = buildString {
            append(isOrbMenuOpen).append("|")
            append(state.autoChatState.isActive).append(":")
            append(state.autoChatState.contactName).append(":")
            append(state.autoChatState.appLabel).append(":")
            append(state.autoChatState.appScope.name).append(":")
            append(state.autoChatState.messagesSent).append(":")
            append(state.autoChatState.isGroupChat).append(":")
            append(state.autoChatState.replyToAllInGroup).append(":")
            append(state.autoChatState.statusSubtitle).append("|")
            append(state.isLiveScreenSharing).append("|")
            append(state.liveScreenObservation).append("|")
            append(state.screenSuggestions.joinToString(",") { "${it.number}:${it.label}" }).append("|")
            append(state.incomingMessageAlert?.key).append("|")
            append(state.isGeneratingReplies).append("|")
            append(state.suggestedReplies.joinToString(",") { it.tone }).append("|")
            append(state.storageScanResult?.scannedAt)
        }
        if (!forceRebuild && signature == lastCardSignature) return
        lastCardSignature = signature

        container.removeAllViews()
        var hasContent = false
        val density = resources.displayMetrics.density

        // 0. Persistent Auto Chat Mode Banner (stays until user stops it)
        if (state.autoChatState.isActive) {
            hasContent = true
            container.addView(buildAutoChatBannerView(state.autoChatState, density))
        }

        // 1. Live Screen Share Indicator Pill
        if (state.isLiveScreenSharing) {
            hasContent = true
            container.addView(buildLiveSharePillView(state.liveScreenObservation, density))
        }

        // 2. Compact Orb Action Menu (when tapped "⋯" or long-pressed)
        if (isOrbMenuOpen && !isMinimized) {
            hasContent = true
            container.addView(buildOrbMenuCard(state, density))
        }

        // 3. Smart Screen Suggestions Card
        if (state.screenSuggestions.isNotEmpty()) {
            hasContent = true
            container.addView(buildSuggestionsCard(state.screenSuggestions, density))
        }

        // 4. Incoming Message Alert Card
        val alert = state.incomingMessageAlert
        if (alert != null) {
            hasContent = true
            container.addView(
                buildMessageAlertCard(
                    alert = alert,
                    suggestedReplies = state.suggestedReplies,
                    isGeneratingReplies = state.isGeneratingReplies,
                    density = density
                )
            )
        }

        // 5. Storage Scan Result Card
        val scanResult = state.storageScanResult
        if (scanResult != null) {
            hasContent = true
            container.addView(buildStorageResultCard(scanResult, density))
        }

        container.visibility = if (hasContent) View.VISIBLE else View.GONE
    }

    private fun buildStyledCard(borderColor: Int, density: Float): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (12f * density).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 16f * density
                setColor(Color.argb(242, 18, 18, 18))
                setStroke((1.5f * density).toInt().coerceAtLeast(2), borderColor)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (8f * density).toInt()
            }
        }
    }

    private fun buildActionButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        borderColor: Int,
        density: Float,
        onClick: () -> Unit
    ): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(textColor)
            val padH = (10f * density).toInt()
            val padV = (6f * density).toInt()
            setPadding(padH, padV, padH, padV)
            minHeight = (36f * density).toInt()
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 12f * density
                setColor(bgColor)
                setStroke((1f * density).toInt().coerceAtLeast(1), borderColor)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun buildAutoChatBannerView(autoChat: AutoChatUiState, density: Float): View {
        val card = buildStyledCard(Color.rgb(255, 215, 0), density)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dot = View(this).apply {
            val size = (10f * density).toInt()
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginEnd = (8f * density).toInt()
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(255, 215, 0))
            }
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(TextView(this).apply {
            text = "MARS AUTO CHAT ON"
            setTextColor(Color.rgb(255, 215, 0))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
        })
        textCol.addView(TextView(this).apply {
            text = autoChat.bannerHeadline
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        textCol.addView(TextView(this).apply {
            text = autoChat.bannerSubtitle
            setTextColor(Color.rgb(200, 200, 200))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        val stopBtn = buildActionButton(
            label = "Stop",
            bgColor = Color.rgb(64, 24, 24),
            textColor = Color.rgb(255, 190, 190),
            borderColor = Color.rgb(255, 100, 100),
            density = density
        ) {
            controller.stopAutoChat()
        }.apply {
            val touchPx = (48f * density).toInt()
            minHeight = touchPx
            minimumHeight = touchPx
            minWidth = touchPx
            minimumWidth = touchPx
        }
        row.addView(dot)
        row.addView(textCol)
        row.addView(stopBtn)
        card.addView(row)
        return card
    }

    private fun buildLiveSharePillView(observation: String, density: Float): View {
        val card = buildStyledCard(Color.rgb(0, 255, 136), density)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dot = View(this).apply {
            val size = (10f * density).toInt()
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginEnd = (8f * density).toInt()
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(0, 255, 136))
            }
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(TextView(this).apply {
            text = "Mars can see your screen"
            setTextColor(Color.rgb(0, 255, 136))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(typeface, Typeface.BOLD)
        })
        if (observation.isNotBlank()) {
            textCol.addView(TextView(this).apply {
                text = observation
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        val stopBtn = buildActionButton(
            label = "Stop Sharing",
            bgColor = Color.rgb(36, 32, 16),
            textColor = Color.rgb(255, 215, 0),
            borderColor = Color.rgb(255, 215, 0),
            density = density
        ) {
            controller.stopLiveScreenSharing(announce = true)
        }
        row.addView(dot)
        row.addView(textCol)
        row.addView(stopBtn)
        card.addView(row)
        return card
    }

    private fun buildOrbMenuCard(state: JarvisUiState, density: Float): View {
        val card = buildStyledCard(Color.rgb(255, 215, 0), density)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "MARS ORB CONTROLS"
            setTextColor(Color.rgb(255, 215, 0))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(buildActionButton(
            label = "Close",
            bgColor = Color.TRANSPARENT,
            textColor = Color.LTGRAY,
            borderColor = Color.DKGRAY,
            density = density
        ) {
            isOrbMenuOpen = false
            renderOverlayCards(controller.uiState.value, forceRebuild = true)
        })
        card.addView(header)

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (8f * density).toInt() }
        }
        val scanBtn = buildActionButton(
            label = "Scan Phone Storage",
            bgColor = Color.rgb(0, 255, 136),
            textColor = Color.BLACK,
            borderColor = Color.rgb(0, 255, 136),
            density = density
        ) {
            isOrbMenuOpen = false
            controller.startStorageScan()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (6f * density).toInt()
            }
        }
        val shareBtn = buildActionButton(
            label = if (state.isLiveScreenSharing) "Stop Sharing" else "Share Screen",
            bgColor = Color.rgb(255, 215, 0),
            textColor = Color.BLACK,
            borderColor = Color.rgb(255, 215, 0),
            density = density
        ) {
            isOrbMenuOpen = false
            controller.toggleLiveScreenSharing()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        row1.addView(scanBtn)
        row1.addView(shareBtn)
        card.addView(row1)

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (6f * density).toInt() }
        }
        val optionsBtn = buildActionButton(
            label = "Scan Options",
            bgColor = Color.rgb(28, 28, 28),
            textColor = Color.WHITE,
            borderColor = Color.rgb(255, 195, 0),
            density = density
        ) {
            isOrbMenuOpen = false
            controller.scanScreenSuggestionsNow()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (6f * density).toInt()
            }
        }
        val openAppBtn = buildActionButton(
            label = "Open Mars App",
            bgColor = Color.rgb(28, 28, 28),
            textColor = Color.rgb(255, 215, 0),
            borderColor = Color.rgb(255, 215, 0),
            density = density
        ) {
            isOrbMenuOpen = false
            val launch = Intent(this@MarsFloatingService, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(launch)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        row2.addView(optionsBtn)
        row2.addView(openAppBtn)
        card.addView(row2)
        return card
    }

    private fun buildSuggestionsCard(options: List<ScreenSuggestionOption>, density: Float): View {
        val card = buildStyledCard(Color.rgb(255, 215, 0), density)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "Did you mean:"
            setTextColor(Color.rgb(255, 215, 0))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(buildActionButton(
            label = "Dismiss",
            bgColor = Color.TRANSPARENT,
            textColor = Color.LTGRAY,
            borderColor = Color.DKGRAY,
            density = density
        ) {
            controller.dismissScreenSuggestions()
        })
        card.addView(header)

        options.forEach { option ->
            val btn = buildActionButton(
                label = "${option.number}. ${option.label}",
                bgColor = Color.rgb(30, 30, 30),
                textColor = Color.WHITE,
                borderColor = Color.rgb(255, 215, 0),
                density = density
            ) {
                controller.selectScreenSuggestion(option)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (5f * density).toInt() }
            }
            card.addView(btn)
        }
        return card
    }

    private fun buildMessageAlertCard(
        alert: IncomingMessageAlert,
        suggestedReplies: List<SuggestedReplyOption>,
        isGeneratingReplies: Boolean,
        density: Float
    ): View {
        val card = buildStyledCard(Color.rgb(0, 255, 136), density)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "${alert.appLabel} - ${alert.senderName} sent a message"
            setTextColor(Color.rgb(0, 255, 136))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(buildActionButton(
            label = "✕",
            bgColor = Color.TRANSPARENT,
            textColor = Color.LTGRAY,
            borderColor = Color.DKGRAY,
            density = density
        ) {
            controller.dismissMessageAlert()
        })
        card.addView(header)

        if (alert.messageText.isNotBlank()) {
            card.addView(TextView(this).apply {
                text = alert.messageText
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (4f * density).toInt() }
            })
        }

        if (isGeneratingReplies) {
            card.addView(TextView(this).apply {
                text = "Generating Short, Funny, and Formal replies..."
                setTextColor(Color.rgb(255, 215, 0))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (8f * density).toInt() }
            })
        } else if (suggestedReplies.isNotEmpty()) {
            suggestedReplies.forEach { reply ->
                val replyBtn = buildActionButton(
                    label = "${reply.tone}: ${reply.text}",
                    bgColor = Color.rgb(30, 30, 30),
                    textColor = Color.WHITE,
                    borderColor = Color.rgb(255, 215, 0),
                    density = density
                ) {
                    controller.sendSuggestedReply(reply)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = (6f * density).toInt() }
                }
                card.addView(replyBtn)
            }
        } else {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (8f * density).toInt() }
            }
            val suggestBtn = buildActionButton(
                label = "Suggest Reply",
                bgColor = Color.rgb(255, 215, 0),
                textColor = Color.BLACK,
                borderColor = Color.rgb(255, 215, 0),
                density = density
            ) {
                controller.suggestRepliesForAlert()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = (6f * density).toInt()
                }
            }
            val typeBtn = buildActionButton(
                label = "I Will Type It",
                bgColor = Color.rgb(24, 34, 28),
                textColor = Color.rgb(0, 255, 136),
                borderColor = Color.rgb(0, 255, 136),
                density = density
            ) {
                controller.openAppForUserReply()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(suggestBtn)
            row.addView(typeBtn)
            card.addView(row)
        }
        return card
    }

    private fun buildStorageResultCard(result: StorageScanResult, density: Float): View {
        val card = buildStyledCard(Color.rgb(0, 255, 136), density)
        card.addView(TextView(this).apply {
            text = "STORAGE SCAN COMPLETE (${result.usedPercent}% FULL)"
            setTextColor(Color.rgb(0, 255, 136))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(typeface, Typeface.BOLD)
        })
        card.addView(TextView(this).apply {
            text = result.summaryCard
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (4f * density).toInt() }
        })
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (8f * density).toInt() }
        }
        val clearBtn = buildActionButton(
            label = "Clear Space",
            bgColor = Color.rgb(0, 255, 136),
            textColor = Color.BLACK,
            borderColor = Color.rgb(0, 255, 136),
            density = density
        ) {
            controller.clearScannedStorageCache()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (6f * density).toInt()
            }
        }
        val leaveBtn = buildActionButton(
            label = "Leave It",
            bgColor = Color.rgb(34, 28, 16),
            textColor = Color.rgb(255, 195, 0),
            borderColor = Color.rgb(255, 195, 0),
            density = density
        ) {
            controller.leaveStorageAsIs()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(clearBtn)
        row.addView(leaveBtn)
        card.addView(row)
        return card
    }

    override fun onDestroy() {
        val shouldRestart = !readUserRequestedStop()
        typewriterJob?.cancel()
        cursorBlinkJob?.cancel()
        watchdogJob?.cancel()
        rmsCollectJob?.cancel()
        serviceScope.cancel()
        if (receiverRegistered) {
            runCatching { unregisterReceiver(screenStateReceiver) }
            receiverRegistered = false
        }
        visualGuideView?.let { view ->
            view.hideAll()
            if (view.isAttachedToWindow) runCatching { windowManager.removeView(view) }
        }
        visualGuideView = null
        scanOverlayView?.let { view ->
            if (view.isAttachedToWindow) runCatching { windowManager.removeView(view) }
        }
        scanOverlayView = null
        cardContainer?.let { view ->
            if (view.isAttachedToWindow) runCatching { windowManager.removeView(view) }
        }
        cardContainer = null
        rootOrbLayout?.let { view ->
            if (view.isAttachedToWindow) runCatching { windowManager.removeView(view) }
        }
        rootOrbLayout = null
        orbFrame = null
        orbView = null
        minimizeBtn = null
        menuBtn = null
        holdMicWrapper = null
        holdMicIcon = null
        captionView = null
        controller.setFloatingOrbState(active = false, minimized = false)
        super.onDestroy()
        if (shouldRestart) {
            ensureServiceRestartedIfAllowed()
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.floating_orb_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, MarsFloatingService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        builder
            .setContentTitle("Mars is active")
            .setContentText("Tap orb to speak • Hold mic • Say \"Hide Orb\"")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(openAppIntent)
            .addAction(
                Notification.Action.Builder(null, "Stop Orb", stopIntent).build()
            )
            .setOngoing(true)
            .setAutoCancel(false)
            .setCategory(Notification.CATEGORY_SERVICE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "mars_floating_orb"
        private const val NOTIFICATION_ID = 4109
        private const val RESTART_REQUEST_CODE = 4110
        private const val WATCHDOG_INTERVAL_MS = 3_000L
        private const val PREFS_NAME = "mars_floating_service_prefs"
        private const val KEY_USER_REQUESTED_STOP = "user_requested_stop"
        const val RESTART_DELAY_MS = 2_000L
        const val ACTION_STOP = "com.example.action.STOP_FLOATING_ORB"
        const val ACTION_MINIMIZE = "com.example.action.MINIMIZE_FLOATING_ORB"
        const val ACTION_EXPAND = "com.example.action.EXPAND_FLOATING_ORB"
        const val ACTION_RESTART = "com.example.action.RESTART_FLOATING_ORB"

        fun isUserRequestedStop(context: Context): Boolean {
            return context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_USER_REQUESTED_STOP, false)
        }

        fun cancelRestartAndMarkStopped(context: Context) {
            val appCtx = context.applicationContext
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_USER_REQUESTED_STOP, true)
                .apply()
            cancelScheduledRestart(appCtx)
        }

        private fun restartPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context.applicationContext, MarsOrbRestartReceiver::class.java).apply {
                action = ACTION_RESTART
            }
            return PendingIntent.getBroadcast(
                context.applicationContext,
                RESTART_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        fun scheduleRestartInTwoSeconds(context: Context) {
            val appCtx = context.applicationContext
            val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val triggerAt = SystemClock.elapsedRealtime() + RESTART_DELAY_MS
            runCatching {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    restartPendingIntent(appCtx)
                )
            }
        }

        fun cancelScheduledRestart(context: Context) {
            val appCtx = context.applicationContext
            val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            runCatching {
                alarmManager.cancel(restartPendingIntent(appCtx))
            }
        }
    }
}
