package com.example

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.jarvis.core.CrashReporter
import com.example.jarvis.data.MainTab
import com.example.jarvis.ui.JarvisViewModel
import com.example.jarvis.ui.components.starkHudBackdrop
import com.example.jarvis.ui.screens.CommandScreen
import com.example.jarvis.ui.screens.PermissionsScreen
import com.example.jarvis.ui.screens.SettingsScreen
import com.example.jarvis.ui.screens.SystemsScreen
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.HudSurface
import com.example.ui.theme.JarvisTheme
import com.example.ui.theme.ObsidianPanel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Install global crash recorder before anything else runs.
        CrashReporter.install(this)

        // STEP 1: Configure Firebase App Check with launch intent before UI or ViewModels.
        configureAppCheck(this, intent)

        runCatching { enableEdgeToEdge() }
        setContent {
            JarvisTheme {
                JarvisAppRoot()
            }
        }
    }
}

@Composable
private fun JarvisAppRoot(viewModel: JarvisViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        viewModel.onPermissionsUpdated()
        if (!state.settings.onboardingCompleted) {
            viewModel.completeOnboarding(enableWakeWord = false)
        }
    }

    val launchPermissionFlow = {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.SEND_SMS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionsLauncher.launch(perms)
    }

    val context = LocalContext.current
    DisposableEffect(lifecycleOwner, context) {
        viewModel.attachActivityContext(context)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onLifecycleForeground(true)
                Lifecycle.Event.ON_PAUSE -> viewModel.onLifecycleForeground(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.attachActivityContext(null)
        }
    }

    LaunchedEffect(state.bannerMessage) {
        state.bannerMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissBanner()
        }
    }

    if (!state.settings.onboardingCompleted) {
        PermissionsScreen(
            micGranted = state.hasMicPermission,
            notificationsGranted = state.hasNotificationPermission,
            accessibilityEnabled = state.isAccessibilityEnabled,
            notificationListenerEnabled = state.isNotificationListenerEnabled,
            batteryOptimizedExempt = state.isIgnoringBatteryOptimizations,
            overlayGranted = state.canDrawOverlays,
            onRequestPermissions = launchPermissionFlow,
            onOpenAccessibilitySettings = viewModel::openAccessibilitySettings,
            onOpenNotificationListenerSettings = viewModel::openNotificationListenerSettings,
            onRequestBatteryExemption = viewModel::requestBatteryOptimizationExemption,
            onOpenOverlaySettings = viewModel::openOverlaySettings,
            onContinueTextMode = { viewModel.completeOnboarding(enableWakeWord = false) },
        )
        return
    }

    BackHandler(enabled = state.activeTab != MainTab.COMMAND) {
        viewModel.selectTab(MainTab.COMMAND)
    }

    val navItems = listOf(
        Triple(MainTab.COMMAND, stringResource(R.string.nav_command), Icons.Filled.GraphicEq to Icons.Outlined.GraphicEq),
        Triple(MainTab.SYSTEMS, stringResource(R.string.nav_memory), Icons.Filled.Memory to Icons.Outlined.Memory),
        Triple(MainTab.SETTINGS, stringResource(R.string.nav_settings), Icons.Filled.Settings to Icons.Outlined.Settings),
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .starkHudBackdrop(),
    ) {
        val useRail = maxWidth >= 600.dp

        if (useRail) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                NavigationRail(containerColor = ObsidianPanel.copy(alpha = 0.92f)) {
                    navItems.forEach { (tab, label, icons) ->
                        val selected = state.activeTab == tab
                        NavigationRailItem(
                            selected = selected,
                            onClick = { viewModel.selectTab(tab) },
                            icon = { Icon(if (selected) icons.first else icons.second, contentDescription = label) },
                            label = { Text(label) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = ArcCyan,
                                selectedTextColor = ArcCyan,
                                indicatorColor = HudSurface,
                            ),
                            modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                        )
                    }
                }
                Scaffold(
                    containerColor = Color.Transparent,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    modifier = Modifier.weight(1f),
                ) { railPadding ->
                    Box(modifier = Modifier.padding(railPadding)) {
                        JarvisTabContent(
                            state = state,
                            viewModel = viewModel,
                            onRequestPermissions = launchPermissionFlow,
                        )
                    }
                }
            }
        } else {
            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    NavigationBar(containerColor = ObsidianPanel.copy(alpha = 0.95f)) {
                        navItems.forEach { (tab, label, icons) ->
                            val selected = state.activeTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { Icon(if (selected) icons.first else icons.second, contentDescription = label) },
                                label = { Text(label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = ArcCyan,
                                    selectedTextColor = ArcCyan,
                                    indicatorColor = HudSurface,
                                ),
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                            )
                        }
                    }
                },
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    JarvisTabContent(
                        state = state,
                        viewModel = viewModel,
                        onRequestPermissions = launchPermissionFlow,
                    )
                }
            }
        }
    }
}

@Composable
private fun JarvisTabContent(
    state: com.example.jarvis.ui.JarvisUiState,
    viewModel: JarvisViewModel,
    onRequestPermissions: () -> Unit,
) {
    when (state.activeTab) {
        MainTab.COMMAND -> CommandScreen(
            state = state,
            onMicClick = {
                if (!state.hasMicPermission) {
                    onRequestPermissions()
                } else {
                    viewModel.toggleMic()
                }
            },
            onToggleWakeWord = {
                if (!state.hasMicPermission) {
                    onRequestPermissions()
                } else {
                    viewModel.toggleWakeWord()
                }
            },
            onStopSpeaking = viewModel::stopSpeaking,
            onStopEverything = viewModel::stopEverything,
            onTorchToggle = viewModel::quickToggleTorch,
            onSendCommand = viewModel::sendUserCommand,
            onSpeakMessage = viewModel::speakMessage,
            onApproveAction = viewModel::approvePendingAction,
            onCancelAction = viewModel::cancelPendingAction,
            onApproveTool = viewModel::approveProposedTool,
            onRejectTool = viewModel::rejectProposedTool,
            onExtendTimer = viewModel::extendTimer,
            onCancelTimer = viewModel::removeTimer,
        )
        MainTab.SYSTEMS -> SystemsScreen(
            state = state,
            onSelectSubTab = viewModel::selectSystemsSubTab,
            onAddNote = viewModel::addNote,
            onDeleteNote = viewModel::deleteNote,
            onAddTimer = viewModel::addTimer,
            onExtendTimer = viewModel::extendTimer,
            onRemoveTimer = viewModel::removeTimer,
            onRemoveReminder = viewModel::removeReminder,
            onToggleTool = viewModel::toggleCustomTool,
            onDeleteTool = viewModel::deleteCustomTool,
            onTestTool = viewModel::testCustomTool,
            onDismissTestOutput = viewModel::dismissToolTestOutput,
        )
        MainTab.SETTINGS -> SettingsScreen(
            state = state,
            initialApiKey = viewModel.getStoredApiKey(),
            onSaveApiCredentials = viewModel::saveApiCredentials,
            onUpdateSettings = { viewModel.updateSettings(it) },
            onToggleWakeWord = {
                if (!state.hasMicPermission) {
                    onRequestPermissions()
                } else {
                    viewModel.toggleWakeWord()
                }
            },
            onToggleBackgroundListening = viewModel::toggleBackgroundListening,
            onOpenAccessibilitySettings = viewModel::openAccessibilitySettings,
            onOpenNotificationListenerSettings = viewModel::openNotificationListenerSettings,
            onRequestBatteryExemption = viewModel::requestBatteryOptimizationExemption,
            onOpenOverlaySettings = viewModel::openOverlaySettings,
            onRequestPermissions = onRequestPermissions,
            onReplayOnboarding = viewModel::replayOnboarding,
            onClearLastCrash = viewModel::clearLastCrash,
            onClearChat = viewModel::clearConversation,
        )
    }
}
