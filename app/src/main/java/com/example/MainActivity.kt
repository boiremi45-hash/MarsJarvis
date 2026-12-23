package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.system.JarvisEngineController
import com.example.system.JarvisScreenCaptureService
import com.example.system.JarvisSystemBridge
import com.example.system.MarsFloatingService
import com.example.ui.components.GreenLaserScanOverlay
import com.example.ui.components.HudBottomNavBar
import com.example.ui.components.HudSidebarContent
import com.example.ui.components.OrbitalCoreVisualizer
import com.example.ui.components.RebuiltBackdropLayer
import com.example.ui.components.TypewriterOrbCaption
import com.example.ui.components.UiRebuildTransitionOverlay
import com.example.ui.components.sectionDisplayLabel
import com.example.ui.screens.DeviceScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TasksScreen
import com.example.ui.screens.VoiceConsoleScreen
import com.example.ui.theme.DeepSpaceSurface
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.HudBorderMuted
import com.example.ui.theme.HudGlassPanel
import com.example.ui.theme.LocalMarsUiStyle
import com.example.ui.theme.MarsJarvisTheme
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.OrbEmerald
import com.example.ui.theme.SignalEmeraldContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.AiRoutingState
import com.example.ui.viewmodel.JarvisUiState
import com.example.ui.viewmodel.JarvisViewModel
import com.example.voice.AppSection
import com.example.voice.VoiceActivationState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        JarvisEngineController.getInstance(applicationContext).warmupTtsEngine()

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.BLACK),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.BLACK)
        )
        setContent {
            val vm: JarvisViewModel = viewModel()
            val rootUiState by vm.uiState.collectAsStateWithLifecycle()
            MarsJarvisTheme(customStyle = rootUiState.uiRebuildState.activeCustomStyle) {
                MarsJarvisApp(
                    viewModel = vm,
                    onForceCloseActivity = { finishAndRemoveTask() }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarsJarvisApp(
    viewModel: JarvisViewModel = viewModel(),
    onForceCloseActivity: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    var pendingVoiceAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showFirstOpenOverlayDialog by remember { mutableStateOf(false) }
    var pickedSkillVideoUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var pickedSkillVideoName by rememberSaveable { mutableStateOf("") }
    var isPreparingSkillVideo by remember { mutableStateOf(false) }
    var pickedUiRefUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var pickedUiRefName by rememberSaveable { mutableStateOf("") }
    var pickedUiRefIsVideo by rememberSaveable { mutableStateOf(false) }
    val pickedSkillVideoUri = remember(pickedSkillVideoUriString) {
        pickedSkillVideoUriString?.let { runCatching { Uri.parse(it) }.getOrNull() }
    }
    val pickedUiRefUri = remember(pickedUiRefUriString) {
        pickedUiRefUriString?.let { runCatching { Uri.parse(it) }.getOrNull() }
    }

    val uiRefMediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
            val name = resolveVideoDisplayName(context, uri)
            val isVideo = mime.startsWith("video/") ||
                name.endsWith(".mp4", true) ||
                name.endsWith(".mov", true) ||
                name.endsWith(".mkv", true) ||
                name.endsWith(".webm", true)
            pickedUiRefIsVideo = isVideo
            pickedUiRefName = name
            pickedUiRefUriString = uri.toString()
        }
    }

    val handleSelectedSkillVideo: (Uri?) -> Unit = { uri ->
        if (uri != null) {
            val displayName = resolveVideoDisplayName(context, uri)
            pickedSkillVideoName = displayName
            isPreparingSkillVideo = true
            scope.launch {
                val stagedUri = withContext(Dispatchers.IO) {
                    stagePickedVideoToCache(context, uri)
                }
                isPreparingSkillVideo = false
                if (stagedUri != null) {
                    pickedSkillVideoUriString = stagedUri.toString()
                } else {
                    pickedSkillVideoUriString = null
                    snackbarHostState.showSnackbar("Could not read the selected video file. Try Browse Files or pick another recording.")
                }
            }
        }
    }

    val skillVideoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        handleSelectedSkillVideo(uri)
    }

    val skillVideoBrowseLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        handleSelectedSkillVideo(uri)
    }

    val startFloatingOrbIfPermitted: () -> Unit = {
        if (Settings.canDrawOverlays(context)) {
            val intent = Intent(context, MarsFloatingService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }
    }

    val stopFloatingOrbService: () -> Unit = {
        MarsFloatingService.cancelRestartAndMarkStopped(context)
        val stopIntent = Intent(context, MarsFloatingService::class.java).apply {
            action = MarsFloatingService.ACTION_STOP
        }
        runCatching { context.startService(stopIntent) }
    }

    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshDeviceSystemStatus()
        if (Settings.canDrawOverlays(context)) {
            viewModel.updateSettings { it.copy(floatingOrbEnabled = true, hasPromptedOverlayPermission = true) }
            startFloatingOrbIfPermitted()
            scope.launch {
                snackbarHostState.showSnackbar("Smart Floating Green Orb activated over all apps.")
            }
        } else {
            scope.launch {
                snackbarHostState.showSnackbar("Overlay permission not granted. You can enable it anytime in Device or Voice Mode.")
            }
        }
    }

    val openOverlayPermissionSettings: () -> Unit = {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        overlayPermissionLauncher.launch(intent)
    }

    val toggleFloatingOrb: () -> Unit = {
        if (!Settings.canDrawOverlays(context)) {
            openOverlayPermissionSettings()
        } else if (uiState.floatingOrbActive) {
            stopFloatingOrbService()
            viewModel.updateSettings { it.copy(floatingOrbEnabled = false) }
            scope.launch { snackbarHostState.showSnackbar("Floating Green Orb paused.") }
        } else {
            viewModel.updateSettings { it.copy(floatingOrbEnabled = true) }
            startFloatingOrbIfPermitted()
            scope.launch { snackbarHostState.showSnackbar("Floating Green Orb active on screen.") }
        }
    }

    val neuralLensCameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        if (bitmap != null) {
            viewModel.runNeuralLensScan(bitmap)
        }
    }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshDeviceSystemStatus()
        scope.launch {
            snackbarHostState.showSnackbar(
                if (granted) {
                    "Storage permission granted for deep storage scans."
                } else {
                    "Storage permission declined. App cache scan remains available."
                }
            )
        }
    }

    val phoneContactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        viewModel.refreshDeviceSystemStatus()
        val contactsOk = results[Manifest.permission.READ_CONTACTS] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        val callOk = results[Manifest.permission.CALL_PHONE] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        scope.launch {
            snackbarHostState.showSnackbar(
                when {
                    contactsOk && callOk -> "Contacts and direct calling enabled."
                    contactsOk -> "Contacts enabled. Direct calls will open the dialer."
                    else -> "Contacts permission was not granted."
                }
            )
        }
    }

    val requestPhoneContactsPermission: () -> Unit = {
        phoneContactsPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.CALL_PHONE
            )
        )
    }

    val requestStoragePermission: () -> Unit = {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        storagePermissionLauncher.launch(perm)
    }

    var isActivityResumed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        viewModel.setAudioPermissionGranted(granted)
    }

    LaunchedEffect(uiState.orbConfig.showOrbOnLockScreen) {
        val enabled = uiState.orbConfig.showOrbOnLockScreen
        val activity = context as? ComponentActivity ?: return@LaunchedEffect
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            activity.setShowWhenLocked(enabled)
            activity.setTurnScreenOn(enabled)
        } else {
            @Suppress("DEPRECATION")
            val flags = android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            if (enabled) activity.window.addFlags(flags) else activity.window.clearFlags(flags)
        }
    }

    LaunchedEffect(
        uiState.isLoading,
        uiState.memory.settings.continuousListening,
        uiState.memory.settings.wakeWord,
        uiState.hasAudioPermission,
        isActivityResumed
    ) {
        if (!uiState.isLoading && isActivityResumed) {
            viewModel.syncWakeServiceWithCurrentSettings()
        }
    }

    LaunchedEffect(uiState.isLoading, uiState.memory.settings.hasPromptedOverlayPermission, uiState.memory.settings.floatingOrbEnabled) {
        if (uiState.isLoading) return@LaunchedEffect
        val canDraw = Settings.canDrawOverlays(context)
        if (canDraw) {
            if (uiState.memory.settings.floatingOrbEnabled && !uiState.floatingOrbActive) {
                startFloatingOrbIfPermitted()
            }
        } else if (!uiState.memory.settings.hasPromptedOverlayPermission) {
            showFirstOpenOverlayDialog = true
        }
    }

    val latestIsLoading by rememberUpdatedState(uiState.isLoading)
    val latestOrbEnabled by rememberUpdatedState(uiState.memory.settings.floatingOrbEnabled)
    val latestOrbActive by rememberUpdatedState(uiState.floatingOrbActive)

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isActivityResumed = true
                    JarvisEngineController.getInstance(context.applicationContext).warmupTtsEngine()
                    viewModel.refreshDeviceSystemStatus()
                    if (!latestIsLoading) {
                        viewModel.syncWakeServiceWithCurrentSettings()
                        if (Settings.canDrawOverlays(context) && latestOrbEnabled && !latestOrbActive) {
                            startFloatingOrbIfPermitted()
                        }
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    isActivityResumed = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.setAudioPermissionGranted(granted)
        if (granted) {
            pendingVoiceAction?.invoke()
        }
        pendingVoiceAction = null
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val json = viewModel.getExportJson()
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(json.toByteArray(Charsets.UTF_8))
                    }
                }.onSuccess {
                    snackbarHostState.showSnackbar("Exported jarvis_data.json")
                }.onFailure {
                    snackbarHostState.showSnackbar("Export failed")
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val readResult = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                            ?: throw IllegalStateException("File stream unavailable.")
                    }
                }
                readResult.onSuccess { raw ->
                    if (raw.isNotBlank()) {
                        viewModel.importJson(raw)
                    } else {
                        snackbarHostState.showSnackbar("Selected file is empty.")
                    }
                }.onFailure { err ->
                    snackbarHostState.showSnackbar("Could not read selected file: ${err.localizedMessage ?: "Access denied"}")
                }
            }
        }
    }

    val screenCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(context, JarvisScreenCaptureService::class.java).apply {
                putExtra(JarvisScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(JarvisScreenCaptureService.EXTRA_RESULT_DATA, result.data)
            }
            ContextCompat.startForegroundService(context, serviceIntent)
            viewModel.refreshDeviceSystemStatus()
            scope.launch {
                snackbarHostState.showSnackbar("Screen Vision active (MediaProjection).")
            }
        } else {
            scope.launch {
                snackbarHostState.showSnackbar("Screen Vision permission was not granted.")
            }
        }
    }

    val launchMediaProjectionConsent: () -> Unit = {
        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (manager != null) {
            screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        launchMediaProjectionConsent()
    }

    val requestScreenCapture: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            launchMediaProjectionConsent()
        }
    }

    val stopScreenCapture: () -> Unit = {
        viewModel.stopLiveScreenSharing()
        scope.launch {
            snackbarHostState.showSnackbar("Screen Vision stopped.")
        }
    }

    // Listen to overlay-triggered permission requests (Share Screen / Storage Scan from floating orb)
    LaunchedEffect(Unit) {
        launch {
            JarvisSystemBridge.requestMediaProjectionFlow.collect {
                requestScreenCapture()
            }
        }
        launch {
            JarvisSystemBridge.requestStoragePermissionFlow.collect {
                requestStoragePermission()
            }
        }
        launch {
            JarvisSystemBridge.requestPhoneContactsPermissionFlow.collect {
                requestPhoneContactsPermission()
            }
        }
        launch {
            JarvisSystemBridge.closeAppSignal.collect {
                onForceCloseActivity()
            }
        }
    }

    LaunchedEffect(uiState.statusBannerMessage) {
        val msg = uiState.statusBannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    BackHandler(enabled = uiState.activeSection != AppSection.HOME) {
        viewModel.navigateTo(AppSection.HOME)
    }

    val requestAudioThenRun: (() -> Unit) -> Unit = { action ->
        if (uiState.hasAudioPermission) {
            action()
        } else {
            pendingVoiceAction = action
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val noteCount = uiState.memory.notes.size
    val pendingTaskCount = uiState.memory.tasks.count { !it.completed }
    val isListening = uiState.voiceActivationState == VoiceActivationState.LISTENING_COMMAND ||
        uiState.isConversationModeActive ||
        uiState.isHoldToTalkActive

    val activeUiStyle = LocalMarsUiStyle.current
    val backdropBrush = Brush.verticalGradient(
        colors = listOf(
            activeUiStyle.backgroundColor,
            activeUiStyle.backdropEndColor
        )
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .let { mod -> if (activeUiStyle.isCustomActive) mod else mod.background(backdropBrush) }
    ) {
        if (activeUiStyle.isCustomActive) {
            RebuiltBackdropLayer(
                style = activeUiStyle,
                referenceBackgroundBitmap = uiState.uiRebuildState.referenceBackgroundBitmap
            )
        }
        val isWideScreen = maxWidth >= 720.dp

        if (isWideScreen) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
            ) {
                HudSidebarContent(
                    activeSection = uiState.activeSection,
                    onSelectSection = viewModel::navigateTo,
                    noteCount = noteCount,
                    pendingTaskCount = pendingTaskCount
                )
                Scaffold(
                    containerColor = Color.Transparent,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    modifier = Modifier.weight(1f)
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Column(
                            modifier = Modifier.widthIn(max = 900.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (uiState.activeSection != AppSection.HOME && uiState.liveActionCaption.isNotBlank()) {
                                SecondaryOrbCaptionStrip(
                                    uiState = uiState,
                                    onOrbClick = { requestAudioThenRun { viewModel.triggerPushToTalk() } }
                                )
                            }
                            JarvisSectionContent(
                                uiState = uiState,
                                viewModel = viewModel,
                                onPushToTalk = { requestAudioThenRun { viewModel.triggerPushToTalk() } },
                                onToggleContinuous = { requestAudioThenRun { viewModel.toggleContinuousListening() } },
                                onRequestAudioPermission = {
                                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                                onRequestStoragePermission = requestStoragePermission,
                                onRequestPhoneContactsPermission = requestPhoneContactsPermission,
                                onExportJson = { exportLauncher.launch("jarvis_data.json") },
                                onImportJson = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                                onRequestScreenCapture = requestScreenCapture,
                                onStopScreenCapture = stopScreenCapture,
                                onToggleFloatingOrb = toggleFloatingOrb,
                                onOpenNeuralLensCamera = { neuralLensCameraLauncher.launch(null) },
                                selectedSkillVideoUri = pickedSkillVideoUri,
                                selectedSkillVideoName = pickedSkillVideoName,
                                isPreparingSkillVideo = isPreparingSkillVideo,
                                onPickVideoForSkill = {
                                    skillVideoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                                onBrowseVideoFileForSkill = {
                                    skillVideoBrowseLauncher.launch(arrayOf("video/*"))
                                },
                                selectedUiRefName = pickedUiRefName,
                                selectedUiRefType = if (pickedUiRefIsVideo) "Video" else "Photo",
                                onPickUiReferenceMedia = {
                                    uiRefMediaPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                    )
                                },
                                onClearUiReferenceMedia = {
                                    pickedUiRefUriString = null
                                    pickedUiRefName = ""
                                    pickedUiRefIsVideo = false
                                },
                                onTransformUiStyle = { prompt ->
                                    viewModel.transformUiStyle(
                                        prompt = prompt,
                                        referenceUri = pickedUiRefUri,
                                        isVideoReference = pickedUiRefIsVideo,
                                        referenceLabel = pickedUiRefName
                                    )
                                },
                                onOpenDrawer = null
                            )
                        }
                    }
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(drawerContainerColor = activeUiStyle.backgroundColor) {
                        HudSidebarContent(
                            activeSection = uiState.activeSection,
                            onSelectSection = { section ->
                                viewModel.navigateTo(section)
                                scope.launch { drawerState.close() }
                            },
                            noteCount = noteCount,
                            pendingTaskCount = pendingTaskCount
                        )
                    }
                }
            ) {
                Scaffold(
                    containerColor = Color.Transparent,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        if (uiState.activeSection != AppSection.HOME) {
                            TopAppBar(
                                title = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "MARS JARVIS",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = activeUiStyle.primaryColor
                                        )
                                        Text(
                                            text = " // ${sectionDisplayLabel(uiState.activeSection).uppercase()}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = activeUiStyle.secondaryColor
                                        )
                                    }
                                },
                                navigationIcon = {
                                    IconButton(
                                        onClick = { scope.launch { drawerState.open() } },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("open_drawer_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Menu,
                                            contentDescription = stringResource(id = R.string.cd_open_drawer),
                                            tint = activeUiStyle.primaryColor
                                        )
                                    }
                                },
                                actions = {
                                    val isSilentListening = uiState.isPassiveListeningActive || uiState.isConversationModeActive
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = if (isSilentListening) activeUiStyle.accentColor.copy(alpha = 0.16f) else activeUiStyle.cardSurfaceColor,
                                        border = BorderStroke(
                                            1.dp,
                                            if (isSilentListening) activeUiStyle.accentColor.copy(alpha = 0.7f) else activeUiStyle.borderColor.copy(alpha = 0.45f)
                                        ),
                                        modifier = Modifier
                                            .padding(end = 6.dp)
                                            .testTag("topbar_listening_indicator")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(7.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isSilentListening) activeUiStyle.accentColor else activeUiStyle.secondaryColor)
                                            )
                                            Text(
                                                text = if (isSilentListening) "Listening" else "Manual",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isSilentListening) activeUiStyle.accentColor else activeUiStyle.textSecondaryColor
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = viewModel::toggleMute,
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("topbar_mute_button")
                                    ) {
                                        Icon(
                                            imageVector = if (uiState.memory.settings.voiceMuted) {
                                                Icons.AutoMirrored.Filled.VolumeOff
                                            } else {
                                                Icons.AutoMirrored.Filled.VolumeUp
                                            },
                                            contentDescription = stringResource(id = R.string.cd_toggle_mute),
                                            tint = if (uiState.memory.settings.voiceMuted) activeUiStyle.textSecondaryColor else activeUiStyle.primaryColor
                                        )
                                    }
                                },
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = activeUiStyle.surfaceColor
                                )
                            )
                        }
                    },
                    bottomBar = {
                        HudBottomNavBar(
                            activeSection = uiState.activeSection,
                            onSelectSection = viewModel::navigateTo,
                            onCenterMicClick = { requestAudioThenRun { viewModel.triggerPushToTalk() } },
                            isListening = isListening,
                            onCenterMicHoldStart = {
                                if (uiState.hasAudioPermission) {
                                    viewModel.startHoldToTalk()
                                } else {
                                    requestAudioThenRun { viewModel.triggerPushToTalk() }
                                }
                            },
                            onCenterMicHoldEnd = { viewModel.releaseHoldToTalk() }
                        )
                    }
                ) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .let { mod ->
                                if (uiState.activeSection == AppSection.HOME) {
                                    mod.windowInsetsPadding(WindowInsets.statusBars).padding(bottom = innerPadding.calculateBottomPadding())
                                } else {
                                    mod.padding(innerPadding)
                                }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (uiState.activeSection != AppSection.HOME && uiState.liveActionCaption.isNotBlank()) {
                            SecondaryOrbCaptionStrip(
                                uiState = uiState,
                                onOrbClick = { requestAudioThenRun { viewModel.triggerPushToTalk() } }
                            )
                        }
                        JarvisSectionContent(
                            uiState = uiState,
                            viewModel = viewModel,
                            onPushToTalk = { requestAudioThenRun { viewModel.triggerPushToTalk() } },
                            onToggleContinuous = { requestAudioThenRun { viewModel.toggleContinuousListening() } },
                            onRequestAudioPermission = {
                                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            onRequestStoragePermission = requestStoragePermission,
                            onRequestPhoneContactsPermission = requestPhoneContactsPermission,
                            onExportJson = { exportLauncher.launch("jarvis_data.json") },
                            onImportJson = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                            onRequestScreenCapture = requestScreenCapture,
                            onStopScreenCapture = stopScreenCapture,
                            onToggleFloatingOrb = toggleFloatingOrb,
                            onOpenNeuralLensCamera = { neuralLensCameraLauncher.launch(null) },
                            selectedSkillVideoUri = pickedSkillVideoUri,
                            selectedSkillVideoName = pickedSkillVideoName,
                            isPreparingSkillVideo = isPreparingSkillVideo,
                            onPickVideoForSkill = {
                                skillVideoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                            onBrowseVideoFileForSkill = {
                                skillVideoBrowseLauncher.launch(arrayOf("video/*"))
                            },
                            selectedUiRefName = pickedUiRefName,
                            selectedUiRefType = if (pickedUiRefIsVideo) "Video" else "Photo",
                            onPickUiReferenceMedia = {
                                uiRefMediaPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            },
                            onClearUiReferenceMedia = {
                                pickedUiRefUriString = null
                                pickedUiRefName = ""
                                pickedUiRefIsVideo = false
                            },
                            onTransformUiStyle = { prompt ->
                                viewModel.transformUiStyle(
                                    prompt = prompt,
                                    referenceUri = pickedUiRefUri,
                                    isVideoReference = pickedUiRefIsVideo,
                                    referenceLabel = pickedUiRefName
                                )
                            },
                            onOpenDrawer = { scope.launch { drawerState.open() } }
                        )
                    }
                }
            }
        }

        // Full-Screen Holographic Green Laser Storage Scan Animation
        GreenLaserScanOverlay(
            isScanning = uiState.isStorageScanning,
            progress = uiState.storageScanProgress,
            captionText = uiState.liveActionCaption
        )

        // Full-Screen UI Rebuild Transformation Animation Overlay
        UiRebuildTransitionOverlay(
            isVisible = uiState.uiRebuildState.isTransforming,
            progress = uiState.uiRebuildState.transformProgress,
            statusText = uiState.uiRebuildState.transformStatus
        )
    }

    if (showFirstOpenOverlayDialog) {
        AlertDialog(
            onDismissRequest = {
                showFirstOpenOverlayDialog = false
                viewModel.markOverlayPermissionPrompted()
            },
            containerColor = DeepSpaceSurface,
            titleContentColor = GoldPrimary,
            title = {
                Text("Enable Smart Floating Green Orb?", style = MaterialTheme.typography.titleLarge)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Mars Jarvis uses Display Over Other Apps to float a draggable Neon Green Orb on top of WhatsApp, YouTube, Chrome, and Settings.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = "Tap the orb anywhere to speak (turns Gold while active), or drag to a screen edge, double-tap, or tap '-' to minimize it into a compact 40dp dot.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFirstOpenOverlayDialog = false
                        viewModel.markOverlayPermissionPrompted()
                        openOverlayPermissionSettings()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GoldPrimary,
                        contentColor = ObsidianVoid
                    ),
                    modifier = Modifier.testTag("grant_overlay_first_open_button")
                ) {
                    Text("Allow Overlay")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showFirstOpenOverlayDialog = false
                        viewModel.markOverlayPermissionPrompted()
                    }
                ) {
                    Text("Later", color = GoldAmber)
                }
            }
        )
    }
}

@Composable
private fun SecondaryOrbCaptionStrip(
    uiState: JarvisUiState,
    onOrbClick: () -> Unit
) {
    val effectiveState = if (uiState.isConversationModeActive && uiState.voiceActivationState == VoiceActivationState.IDLE) {
        VoiceActivationState.LISTENING_COMMAND
    } else {
        uiState.voiceActivationState
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val isThinking = uiState.aiRoutingState == AiRoutingState.Processing
        OrbitalCoreVisualizer(
            activationState = effectiveState,
            rmsLevel = uiState.rmsLevel,
            size = 56.dp,
            orbConfig = uiState.orbConfig,
            isWorking = uiState.isPlanRunning || uiState.isStorageScanning || uiState.isLiveScreenSharing || uiState.isConversationModeActive || isThinking,
            isThinkingYellow = isThinking,
            isStaticPaused = uiState.autoChatState.isActive,
            onClick = onOrbClick
        )
        TypewriterOrbCaption(caption = uiState.liveActionCaption)
    }
}

@Composable
private fun JarvisSectionContent(
    uiState: JarvisUiState,
    viewModel: JarvisViewModel,
    onPushToTalk: () -> Unit,
    onToggleContinuous: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    onRequestStoragePermission: () -> Unit,
    onRequestPhoneContactsPermission: () -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
    onRequestScreenCapture: () -> Unit,
    onStopScreenCapture: () -> Unit,
    onToggleFloatingOrb: () -> Unit,
    onOpenNeuralLensCamera: () -> Unit,
    selectedSkillVideoUri: Uri?,
    selectedSkillVideoName: String,
    isPreparingSkillVideo: Boolean,
    onPickVideoForSkill: () -> Unit,
    onBrowseVideoFileForSkill: () -> Unit,
    selectedUiRefName: String,
    selectedUiRefType: String,
    onPickUiReferenceMedia: () -> Unit,
    onClearUiReferenceMedia: () -> Unit,
    onTransformUiStyle: (String) -> Unit,
    onOpenDrawer: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    if (uiState.showAccessibilityRequiredPopup) {
        AlertDialog(
            onDismissRequest = viewModel::dismissAccessibilityPopup,
            title = { Text("Turn ON Mars Accessibility") },
            text = {
                Text("Turn ON Mars Accessibility to use Explain & Do, screen spotlight highlighting, accurate tapping, and paste.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissAccessibilityPopup()
                        viewModel.openSettingsPanel("accessibility")
                    },
                    modifier = Modifier.testTag("open_accessibility_popup_button")
                ) {
                    Text("Open Settings")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissAccessibilityPopup,
                    modifier = Modifier.testTag("dismiss_accessibility_popup_button")
                ) {
                    Text("Not now")
                }
            }
        )
    }

    Crossfade(
        targetState = uiState.activeSection,
        label = "section_crossfade",
        modifier = modifier.fillMaxSize()
    ) { section ->
        when (section) {
            AppSection.HOME -> HomeScreen(
                uiState = uiState,
                onExecuteCommand = viewModel::executeTextCommand,
                onPushToTalk = onPushToTalk,
                onToggleMute = viewModel::toggleMute,
                onNavigate = viewModel::navigateTo,
                onToggleFloatingOrb = onToggleFloatingOrb,
                onOpenNeuralLensCamera = onOpenNeuralLensCamera,
                onScanLiveScreenWithNeuralLens = { viewModel.runNeuralLensScan(null) },
                onClearNeuralLens = viewModel::clearNeuralLens,
                onScanPhoneStorage = viewModel::startStorageScan,
                onClearScannedStorageCache = viewModel::clearScannedStorageCache,
                onLeaveStorageAsIs = viewModel::leaveStorageAsIs,
                onToggleLiveScreenSharing = viewModel::toggleLiveScreenSharing,
                onStopLiveScreenSharing = viewModel::stopLiveScreenSharing,
                onSelectScreenSuggestion = viewModel::selectScreenSuggestion,
                onDismissSuggestions = viewModel::dismissScreenSuggestions,
                onSuggestMessageReply = viewModel::suggestRepliesForAlert,
                onPickSuggestedReply = viewModel::sendSuggestedReply,
                onUserWillTypeReply = viewModel::openAppForUserReply,
                onDismissMessageAlert = viewModel::dismissMessageAlert,
                onOpenLearnedSkills = viewModel::openLearnedSkillsTab,
                onStopAutoChat = viewModel::stopAutoChat,
                onClearAutoChatDebugLog = viewModel::clearAutoChatDebugLog,
                onDismissImageGen = viewModel::dismissImageGenState,
                onCopyText = { text -> viewModel.copyTextToClipboard(text) },
                onOpenDrawer = onOpenDrawer
            )

            AppSection.DEVICE -> DeviceScreen(
                uiState = uiState,
                onRefreshStatus = viewModel::refreshDeviceSystemStatus,
                onToggleFlashlight = viewModel::toggleFlashlight,
                onSetMediaVolumePercent = viewModel::setMediaVolumePercent,
                onSendMediaCommand = viewModel::sendMediaCommand,
                onLaunchApp = viewModel::launchInstalledApp,
                onOpenSettingsPanel = viewModel::openSettingsPanel,
                onReadNotifications = viewModel::readNotificationsNow,
                onDismissNotifications = viewModel::dismissNotificationsNow,
                onRunAccessibilityAction = { action -> viewModel.runAccessibilityQuickAction(action) },
                onExecuteCommand = viewModel::executeTextCommand,
                onRequestScreenCapture = onRequestScreenCapture,
                onStopScreenCapture = onStopScreenCapture,
                onToggleFloatingOrb = onToggleFloatingOrb,
                onRequestStoragePermission = onRequestStoragePermission,
                onRequestPhoneContactsPermission = onRequestPhoneContactsPermission
            )

            AppSection.MEMORY -> MemoryScreen(
                uiState = uiState,
                onSelectTab = viewModel::selectMemoryTab,
                onSearchQueryChange = viewModel::updateNoteSearchQuery,
                onCreateNote = viewModel::createNote,
                onEditNote = viewModel::editNote,
                onDeleteNote = viewModel::deleteNote,
                onAddResearch = viewModel::addResearch,
                onDeleteResearch = viewModel::deleteResearch,
                selectedSkillVideoUri = selectedSkillVideoUri,
                selectedSkillVideoName = selectedSkillVideoName,
                isPreparingSkillVideo = isPreparingSkillVideo,
                onPickVideoForSkill = onPickVideoForSkill,
                onBrowseVideoFileForSkill = onBrowseVideoFileForSkill,
                onLearnFromVideo = viewModel::learnCommandFromVideo,
                onRunLearnedSkill = viewModel::executeLearnedSkill,
                onDeleteLearnedSkill = viewModel::deleteLearnedSkill,
                onClearVideoLearningError = viewModel::clearVideoLearningError,
                onCopyText = { text -> viewModel.copyTextToClipboard(text) }
            )

            AppSection.TASKS -> TasksScreen(
                uiState = uiState,
                onPriorityFilterChange = viewModel::setTaskPriorityFilter,
                onStatusFilterChange = viewModel::setTaskStatusFilter,
                onAddTask = viewModel::addTask,
                onToggleComplete = viewModel::toggleTaskComplete,
                onChangePriority = viewModel::updateTaskPriority,
                onDeleteTask = viewModel::deleteTask,
                onRunMultiCommand = { cmd -> viewModel.runUniversalMultiCommand(cmd, source = "TASKS_UI", switchToTasksTab = false) },
                onPushToTalk = onPushToTalk,
                onConfirmPendingStep = viewModel::confirmPendingStep,
                onSkipPendingStep = viewModel::skipPendingStep,
                onRetryRecoveryStep = viewModel::retryRecoveryStep,
                onSkipRecoveryStep = viewModel::skipRecoveryStep,
                onAbortPlan = viewModel::abortActivePlan,
                onCaptureScreenPreview = viewModel::captureScreenPreviewNow,
                onRequestScreenCapture = onRequestScreenCapture,
                onStopScreenCapture = onStopScreenCapture,
                onOpenAccessibilitySettings = { viewModel.openSettingsPanel("accessibility") },
                onClearUniversalHistory = viewModel::clearUniversalHistory
            )

            AppSection.VOICE -> VoiceConsoleScreen(
                uiState = uiState,
                onPushToTalk = onPushToTalk,
                onStopPushToTalk = viewModel::stopPushToTalk,
                onToggleContinuous = onToggleContinuous,
                onToggleMute = viewModel::toggleMute,
                onExecuteCommand = viewModel::executeTextCommand,
                onClearHistory = viewModel::clearConversations,
                onRequestAudioPermission = onRequestAudioPermission,
                onStopAutoChat = viewModel::stopAutoChat,
                onClearAutoChatDebugLog = viewModel::clearAutoChatDebugLog,
                onCopyText = { text -> viewModel.copyTextToClipboard(text) }
            )

            AppSection.SETTINGS -> SettingsScreen(
                uiState = uiState,
                onUpdateSettings = viewModel::updateSettings,
                onToggleContinuous = onToggleContinuous,
                onToggleMute = viewModel::toggleMute,
                onToggleFloatingOrb = onToggleFloatingOrb,
                onReloadMemory = viewModel::loadMemory,
                onExportJson = onExportJson,
                onImportJson = onImportJson,
                onResetMemory = viewModel::resetAllMemory,
                onSaveApiKey = viewModel::saveUserGeminiApiKey,
                onTestApiKey = viewModel::testUserGeminiApiKey,
                onClearApiKey = viewModel::clearUserGeminiApiKey,
                onSaveOpenRouterApiKey = viewModel::saveUserOpenRouterApiKey,
                onTestOpenRouterApiKey = viewModel::testUserOpenRouterApiKey,
                onClearOpenRouterApiKey = viewModel::clearUserOpenRouterApiKey,
                onSelectPreferredProvider = viewModel::savePreferredAiProvider,
                onSaveOpenRouterModel = viewModel::saveOpenRouterModel,
                onSaveCustomImageApiUrl = viewModel::saveCustomImageApiUrl,
                onUpdateOrbSize = viewModel::updateOrbSize,
                onUpdateOrbShowBorder = viewModel::updateOrbShowBorder,
                onUpdateOrbBorderColor = viewModel::updateOrbBorderColor,
                onUpdateOrbBorderThickness = viewModel::updateOrbBorderThickness,
                onUpdateFloatingOrbBackground = viewModel::updateFloatingOrbBackground,
                onUpdateShowOrbOnLockScreen = viewModel::updateShowOrbOnLockScreen,
                onResetOrbDefaults = viewModel::resetOrbDefaults,
                onTestVoice = viewModel::testVoice,
                onSelectAutoChatScope = viewModel::updateAutoChatAppScope,
                onToggleAutoChatReplyToAll = viewModel::setAutoChatReplyToAllInGroup,
                onStartAutoChat = viewModel::startAutoChatForSelectedScope,
                onStopAutoChat = viewModel::stopAutoChat,
                onOpenAccessibilitySettings = { viewModel.openSettingsPanel("accessibility") },
                onOpenNotificationSettings = { viewModel.openSettingsPanel("notification_access") },
                onClearAutoChatDebugLog = viewModel::clearAutoChatDebugLog,
                selectedUiRefName = selectedUiRefName,
                selectedUiRefType = selectedUiRefType,
                onUnlockUiRebuild = viewModel::unlockUiRebuildStudio,
                onLockUiRebuild = viewModel::lockUiRebuildStudio,
                onPickUiReferenceMedia = onPickUiReferenceMedia,
                onClearUiReferenceMedia = onClearUiReferenceMedia,
                onTransformUiStyle = onTransformUiStyle,
                onConfirmPendingUiPreview = viewModel::confirmPendingUiPreview,
                onCancelPendingUiPreview = viewModel::cancelPendingUiPreview,
                onResetUiToDefault = viewModel::resetUiToDefault,
                onCopyHistoryItem = { text -> viewModel.copyTextToClipboard(text) },
                onClearCopyHistory = viewModel::clearCopyHistory
            )
        }
    }
}

private fun resolveVideoDisplayName(context: Context, uri: Uri): String {
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)?.trim()
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "screen_recording.mp4" }
        ?: "screen_recording.mp4"
}

private fun stagePickedVideoToCache(context: Context, sourceUri: Uri): Uri? {
    val dir = File(context.cacheDir, "skill_videos").apply { mkdirs() }
    val outFile = File(dir, "active_skill_${System.currentTimeMillis()}.mp4")
    dir.listFiles()?.forEach { old ->
        if (old.name != outFile.name) runCatching { old.delete() }
    }

    val streamCopied = runCatching {
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            FileOutputStream(outFile).use { output ->
                input.copyTo(output)
            }
            outFile.length() > 0L
        } ?: false
    }.getOrDefault(false)

    if (streamCopied) {
        return Uri.fromFile(outFile)
    }

    val pfdReadable = runCatching {
        context.contentResolver.openFileDescriptor(sourceUri, "r")?.use { true } ?: false
    }.getOrDefault(false)
    return if (pfdReadable) sourceUri else null
}
