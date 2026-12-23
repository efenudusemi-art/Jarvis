package com.example.jarvis.ui

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.jarvis.core.CrashReporter
import com.example.jarvis.core.DeviceTools
import com.example.jarvis.core.GeminiRestClient
import com.example.jarvis.core.JarvisAccessibilityService
import com.example.jarvis.core.JarvisAiEngine
import com.example.jarvis.core.JarvisBackgroundService
import com.example.jarvis.core.JarvisRuntimeBridge
import com.example.jarvis.core.LocalCommandMatcher
import com.example.jarvis.core.SafeMathEvaluator
import com.example.jarvis.core.SafeScriptSandbox
import com.example.jarvis.core.VoiceController
import com.example.jarvis.data.BatteryTelemetry
import com.example.jarvis.data.ChatMessage
import com.example.jarvis.data.ChatRole
import com.example.jarvis.data.CustomTool
import com.example.jarvis.data.CustomToolRepository
import com.example.jarvis.data.JarvisAiDecision
import com.example.jarvis.data.JarvisDatabase
import com.example.jarvis.data.JarvisNote
import com.example.jarvis.data.JarvisReminder
import com.example.jarvis.data.JarvisSettings
import com.example.jarvis.data.JarvisStorage
import com.example.jarvis.data.JarvisTimer
import com.example.jarvis.data.MainTab
import com.example.jarvis.data.OrbMode
import com.example.jarvis.data.PendingAction
import com.example.jarvis.data.PendingActionStatus
import com.example.jarvis.data.ProposedCustomTool
import com.example.jarvis.data.SecureKeyStore
import com.example.jarvis.data.SystemsSubTab
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class JarvisUiState(
    val settings: JarvisSettings = JarvisSettings(),
    val activeTab: MainTab = MainTab.COMMAND,
    val systemsSubTab: SystemsSubTab = SystemsSubTab.NOTES,
    val orbMode: OrbMode = OrbMode.IDLE,
    val audioLevel: Float = 0f,
    val partialTranscript: String = "",
    val messages: List<ChatMessage> = emptyList(),
    val notes: List<JarvisNote> = emptyList(),
    val timers: List<JarvisTimer> = emptyList(),
    val reminders: List<JarvisReminder> = emptyList(),
    val customTools: List<CustomTool> = emptyList(),
    val battery: BatteryTelemetry = BatteryTelemetry(),
    val torchOn: Boolean = false,
    val hasMicPermission: Boolean = false,
    val hasNotificationPermission: Boolean = false,
    val hasCallPermission: Boolean = false,
    val hasSmsPermission: Boolean = false,
    val isAccessibilityEnabled: Boolean = false,
    val isNotificationListenerEnabled: Boolean = false,
    val isIgnoringBatteryOptimizations: Boolean = false,
    val canDrawOverlays: Boolean = false,
    val isBackgroundServiceRunning: Boolean = false,
    val isScreenAutomationRunning: Boolean = false,
    val backgroundStatusText: String = "Idle",
    val hasFlashlightHardware: Boolean = false,
    val hasCustomApiKey: Boolean = false,
    val customModelId: String = SecureKeyStore.DEFAULT_MODEL,
    val isBusy: Boolean = false,
    val isSpeaking: Boolean = false,
    val currentTimeMs: Long = System.currentTimeMillis(),
    val bannerMessage: String? = null,
    val lastCrashReport: String? = null,
    val customToolTestOutput: Pair<String, String>? = null, // toolName to output
)

class JarvisViewModel(application: Application) : AndroidViewModel(application) {
    private val storage = JarvisStorage(application)
    private val secureKeys = SecureKeyStore(application)
    @Volatile
    private var toolRepository: CustomToolRepository? = null
    val deviceTools = DeviceTools(application)
    private val aiEngine by lazy { JarvisAiEngine() }
    private val restClient by lazy { GeminiRestClient() }

    private val _uiState = MutableStateFlow(JarvisUiState())
    val uiState: StateFlow<JarvisUiState> = _uiState.asStateFlow()

    private val geminiHistory = mutableListOf<Content>()
    private val restHistory = mutableListOf<Pair<String, String>>()
    private var notificationCounter = 1000
    private var isListeningActive = false
    private var isWakeStandbyActive = false
    private var isSpeakingActive = false
    private var screenLoopJob: Job? = null

    val voiceController: VoiceController = VoiceController(
        context = application,
        onPartialTranscript = { partial ->
            _uiState.update { it.copy(partialTranscript = partial) }
        },
        onCommandRecognized = { text ->
            sendUserCommand(text)
        },
        onWakeWordOnly = {
            val greeting = "At your service, sir. What do you need?"
            appendMessage(ChatRole.JARVIS, greeting, toolBadge = "WAKE · HEY JARVIS")
            voiceController.speak(greeting, followUpListen = true)
        },
        onRmsChanged = { level ->
            _uiState.update { it.copy(audioLevel = level) }
        },
        onListeningStateChanged = { listening, standby ->
            isListeningActive = listening
            isWakeStandbyActive = standby
            refreshOrbMode()
        },
        onSpeakingStateChanged = { speaking ->
            isSpeakingActive = speaking
            _uiState.update { it.copy(isSpeaking = speaking) }
            refreshOrbMode()
        },
        onError = { err ->
            _uiState.update { it.copy(bannerMessage = err) }
        },
    )

    init {
        val rawSettings = runCatching { storage.loadSettings() }.getOrDefault(JarvisSettings())
        // Never auto-activate the microphone on cold app entry; user taps Mic or toggles Wake Word explicitly.
        val loadedSettings = rawSettings.copy(wakeWordEnabled = false)
        if (rawSettings.wakeWordEnabled) {
            viewModelScope.launch(Dispatchers.IO) { runCatching { storage.saveSettings(loadedSettings) } }
        }
        val loadedNotes = runCatching { storage.loadNotes() }.getOrDefault(emptyList())
        val loadedTools = runCatching { storage.loadCustomTools() }.getOrDefault(emptyList())
        val loadedReminders = runCatching { storage.loadReminders() }.getOrDefault(emptyList())
        val loadedMessages = runCatching { storage.loadChatHistory() }.getOrDefault(emptyList()).ifEmpty {
            listOf(
                ChatMessage(
                    id = UUID.randomUUID().toString(),
                    role = ChatRole.JARVIS,
                    text = "Good day, sir. All primary systems are online and awaiting your command. Say \"Hey Jarvis\", tap the arc reactor, or type below.",
                    toolBadge = "SYSTEM BOOT",
                )
            )
        }
        // Only seed strictly alternating user -> model history so Gemini never rejects an opening model turn.
        var expectUser = true
        loadedMessages.takeLast(12).forEach { msg ->
            if (expectUser && msg.role == ChatRole.USER) {
                runCatching { geminiHistory.add(content("user") { text(msg.text) }) }
                restHistory.add("user" to msg.text)
                expectUser = false
            } else if (!expectUser && msg.role == ChatRole.JARVIS && !msg.isError) {
                runCatching { geminiHistory.add(content("model") { text(msg.text) }) }
                restHistory.add("model" to msg.text)
                expectUser = true
            }
        }

        _uiState.update {
            it.copy(
                settings = loadedSettings,
                notes = loadedNotes,
                customTools = loadedTools,
                reminders = loadedReminders,
                messages = loadedMessages,
                battery = deviceTools.getBatteryStatus(),
                torchOn = deviceTools.isTorchOn,
                hasMicPermission = deviceTools.hasRecordAudioPermission(),
                hasNotificationPermission = deviceTools.hasNotificationPermission(),
                hasCallPermission = deviceTools.hasCallPhonePermission(),
                hasSmsPermission = deviceTools.hasSendSmsPermission(),
                isAccessibilityEnabled = deviceTools.isAccessibilityEnabled(),
                isNotificationListenerEnabled = deviceTools.isNotificationListenerEnabled(),
                isIgnoringBatteryOptimizations = deviceTools.isIgnoringBatteryOptimizations(),
                canDrawOverlays = deviceTools.canDrawOverlays(),
                hasFlashlightHardware = deviceTools.hasFlashlight(),
                isBackgroundServiceRunning = JarvisRuntimeBridge.backgroundServiceRunning.value,
                lastCrashReport = CrashReporter.getLastCrash(application),
            )
        }

        // Load encrypted credentials and Room database off the main thread so startup never blocks or crashes.
        viewModelScope.launch(Dispatchers.IO) {
            val hasKey = runCatching { secureKeys.getApiKey().isNotBlank() }.getOrDefault(false)
            val modelId = runCatching { secureKeys.getModelId() }.getOrDefault(SecureKeyStore.DEFAULT_MODEL)
            _uiState.update { it.copy(hasCustomApiKey = hasKey, customModelId = modelId) }

            val repo = runCatching {
                CustomToolRepository(JarvisDatabase.getInstance(application).customToolDao())
            }.onFailure { err ->
                CrashReporter.recordNonFatal(application, "ViewModel.RoomInit", err)
                _uiState.update { it.copy(lastCrashReport = CrashReporter.getLastCrash(application)) }
            }.getOrNull() ?: return@launch

            toolRepository = repo
            runCatching { repo.migrateIfEmpty(loadedTools) }
            repo.allTools
                .catch { err ->
                    CrashReporter.recordNonFatal(application, "ViewModel.RoomFlow", err)
                }
                .collect { dbTools ->
                    _uiState.update { it.copy(customTools = dbTools) }
                }
        }
        runCatching {
            voiceController.updateSettings(loadedSettings, deviceTools.hasRecordAudioPermission(), allowAutoStart = false)
        }
        observeRuntimeBridge()
        startTickerLoop()
    }

    fun attachActivityContext(activity: Context?) {
        runCatching { voiceController.attachActivityContext(activity) }
    }

    private fun observeRuntimeBridge() {
        viewModelScope.launch {
            JarvisRuntimeBridge.accessibilityActive.collect { active ->
                _uiState.update { it.copy(isAccessibilityEnabled = active || deviceTools.isAccessibilityEnabled()) }
            }
        }
        viewModelScope.launch {
            JarvisRuntimeBridge.notificationListenerActive.collect { active ->
                _uiState.update {
                    it.copy(isNotificationListenerEnabled = active || deviceTools.isNotificationListenerEnabled())
                }
            }
        }
        viewModelScope.launch {
            JarvisRuntimeBridge.backgroundServiceRunning.collect { running ->
                _uiState.update { it.copy(isBackgroundServiceRunning = running) }
            }
        }
        viewModelScope.launch {
            JarvisRuntimeBridge.backgroundStatusText.collect { status ->
                _uiState.update { it.copy(backgroundStatusText = status) }
            }
        }
        viewModelScope.launch {
            JarvisRuntimeBridge.backgroundEvents.collect { event ->
                appendMessage(ChatRole.USER, event.userText, toolBadge = "BG · HEARD")
                appendMessage(ChatRole.JARVIS, event.jarvisReply, toolBadge = event.toolBadge)
            }
        }
    }

    private fun startTickerLoop() {
        viewModelScope.launch {
            var tick = 0
            while (true) {
                delay(1_000L)
                val now = System.currentTimeMillis()
                tick++
                val state = _uiState.value
                val hasActiveTimers = state.timers.any { !it.isCompleted }
                val hasDueReminders = state.reminders.any { !it.isFired && now >= it.triggerAtMs }
                if (hasActiveTimers || hasDueReminders) {
                    checkTimersAndReminders(now)
                    if (hasActiveTimers) {
                        _uiState.update { it.copy(currentTimeMs = now) }
                    }
                }
                if (tick % 30 == 0) {
                    val freshBattery = withContext(Dispatchers.IO) {
                        runCatching { deviceTools.getBatteryStatus() }.getOrDefault(state.battery)
                    }
                    if (freshBattery != state.battery) {
                        _uiState.update { it.copy(battery = freshBattery) }
                    }
                }
            }
        }
    }

    private fun checkTimersAndReminders(now: Long) {
        val state = _uiState.value
        var timerChanged = false
        val updatedTimers = state.timers.map { timer ->
            if (!timer.isCompleted && now >= timer.endTimeMs) {
                timerChanged = true
                val alertText = "Timer complete, sir: ${timer.label}."
                deviceTools.postNotification("Jarvis Timer Complete", timer.label, ++notificationCounter)
                deviceTools.vibrate("alert")
                appendMessage(ChatRole.JARVIS, alertText, toolBadge = "TIMER ALERT")
                if (state.settings.autoSpeakEnabled) voiceController.speak(alertText)
                timer.copy(isCompleted = true)
            } else {
                timer
            }
        }

        var reminderChanged = false
        val updatedReminders = state.reminders.map { r ->
            if (!r.isFired && now >= r.triggerAtMs) {
                reminderChanged = true
                val alertText = "Reminder, sir: ${r.label}."
                deviceTools.postNotification("Jarvis Reminder", r.label, ++notificationCounter)
                deviceTools.vibrate("double")
                appendMessage(ChatRole.JARVIS, alertText, toolBadge = "REMINDER")
                if (state.settings.autoSpeakEnabled) voiceController.speak(alertText)
                r.copy(isFired = true)
            } else {
                r
            }
        }

        if (timerChanged || reminderChanged) {
            _uiState.update {
                it.copy(
                    timers = if (timerChanged) updatedTimers else it.timers,
                    reminders = if (reminderChanged) updatedReminders else it.reminders,
                )
            }
            if (reminderChanged) storage.saveReminders(updatedReminders)
        }
    }

    private fun refreshOrbMode() {
        val state = _uiState.value
        val hasPending = state.messages.any {
            it.pendingAction?.status == PendingActionStatus.PENDING ||
                it.proposedTool?.status == PendingActionStatus.PENDING
        }
        val next = when {
            isSpeakingActive -> OrbMode.SPEAKING
            isListeningActive -> OrbMode.LISTENING
            state.isBusy -> OrbMode.THINKING
            hasPending -> OrbMode.CONFIRM
            isWakeStandbyActive -> OrbMode.WAKE_STANDBY
            else -> OrbMode.IDLE
        }
        _uiState.update { it.copy(orbMode = next) }
    }

    fun onPermissionsUpdated() {
        val mic = deviceTools.hasRecordAudioPermission()
        val notif = deviceTools.hasNotificationPermission()
        _uiState.update {
            it.copy(
                hasMicPermission = mic,
                hasNotificationPermission = notif,
                hasCallPermission = deviceTools.hasCallPhonePermission(),
                hasSmsPermission = deviceTools.hasSendSmsPermission(),
                isAccessibilityEnabled = deviceTools.isAccessibilityEnabled(),
                isNotificationListenerEnabled = deviceTools.isNotificationListenerEnabled(),
                isIgnoringBatteryOptimizations = deviceTools.isIgnoringBatteryOptimizations(),
                canDrawOverlays = deviceTools.canDrawOverlays(),
                hasFlashlightHardware = deviceTools.hasFlashlight(),
            )
        }
        voiceController.updateSettings(_uiState.value.settings, mic)
    }

    fun toggleBackgroundListening() {
        val app = getApplication<Application>()
        val currentlyRunning = _uiState.value.isBackgroundServiceRunning
        if (currentlyRunning) {
            JarvisBackgroundService.stop(app)
            updateSettings(_uiState.value.settings.copy(backgroundListeningEnabled = false))
        } else {
            if (!deviceTools.hasRecordAudioPermission()) {
                _uiState.update { it.copy(bannerMessage = "Grant Microphone permission first for background listening.") }
                return
            }
            // Pause in-app continuous wake loop BEFORE starting foreground service so they never collide on the mic.
            voiceController.pauseAllListening()
            val nextSettings = _uiState.value.settings.copy(
                backgroundListeningEnabled = true,
                wakeWordEnabled = false,
            )
            updateSettings(nextSettings)
            val started = JarvisBackgroundService.start(app)
            if (!started) {
                updateSettings(nextSettings.copy(backgroundListeningEnabled = false))
                _uiState.update {
                    it.copy(
                        bannerMessage = "Could not start background listening on this device.",
                        lastCrashReport = CrashReporter.getLastCrash(app),
                    )
                }
            }
        }
    }

    fun saveApiCredentials(apiKey: String, modelId: String) {
        if (apiKey.isBlank()) {
            secureKeys.clearApiKey()
        } else {
            secureKeys.setApiKey(apiKey)
        }
        secureKeys.setModelId(modelId)
        _uiState.update {
            it.copy(
                hasCustomApiKey = secureKeys.getApiKey().isNotBlank(),
                customModelId = secureKeys.getModelId(),
                bannerMessage = if (apiKey.isBlank()) {
                    "Cleared custom key. Using Firebase AI Logic."
                } else {
                    "Gemini API key saved securely (EncryptedSharedPreferences)."
                },
            )
        }
    }

    fun getStoredApiKey(): String = secureKeys.getApiKey()

    fun stopEverything() {
        screenLoopJob?.cancel()
        screenLoopJob = null
        voiceController.stopSpeaking()
        if (_uiState.value.isBackgroundServiceRunning) {
            JarvisBackgroundService.stop(getApplication())
        }
        updateSettings(
            _uiState.value.settings.copy(
                wakeWordEnabled = false,
                backgroundListeningEnabled = false,
            )
        )
        _uiState.update { state ->
            state.copy(
                isBusy = false,
                isScreenAutomationRunning = false,
                partialTranscript = "",
                orbMode = OrbMode.IDLE,
                messages = state.messages.map { msg ->
                    val updatedAction = msg.pendingAction?.takeIf { it.status == PendingActionStatus.PENDING }
                        ?.copy(status = PendingActionStatus.CANCELLED) ?: msg.pendingAction
                    val updatedTool = msg.proposedTool?.takeIf { it.status == PendingActionStatus.PENDING }
                        ?.copy(status = PendingActionStatus.CANCELLED) ?: msg.proposedTool
                    msg.copy(pendingAction = updatedAction, proposedTool = updatedTool)
                },
                bannerMessage = "Emergency stop engaged — listening, screen loop, speech, and pending actions halted.",
            )
        }
        appendMessage(ChatRole.SYSTEM, "STOP EVERYTHING executed. All active voice, automation loops & pending actions halted.", toolBadge = "EMERGENCY STOP")
    }

    fun openAccessibilitySettings() {
        runCatching { deviceTools.openAccessibilitySettings() }
            .onFailure { _uiState.update { s -> s.copy(bannerMessage = "Could not open Accessibility Settings.") } }
    }

    fun openNotificationListenerSettings() {
        runCatching { deviceTools.openNotificationListenerSettings() }
            .onFailure { _uiState.update { s -> s.copy(bannerMessage = "Could not open Notification Access settings.") } }
    }

    fun requestBatteryOptimizationExemption() {
        runCatching { deviceTools.requestBatteryOptimizationExemption() }
            .onFailure { _uiState.update { s -> s.copy(bannerMessage = "Could not open Battery Optimization settings.") } }
    }

    fun clearLastCrash() {
        CrashReporter.clearLastCrash(getApplication())
        _uiState.update { it.copy(lastCrashReport = null) }
    }

    fun openOverlaySettings() {
        runCatching { deviceTools.openOverlaySettings() }
            .onFailure { _uiState.update { s -> s.copy(bannerMessage = "Could not open Overlay settings.") } }
    }

    fun completeOnboarding(enableWakeWord: Boolean = false) {
        val updated = _uiState.value.settings.copy(
            onboardingCompleted = true,
            wakeWordEnabled = enableWakeWord && deviceTools.hasRecordAudioPermission(),
        )
        updateSettings(updated)
    }

    fun replayOnboarding() {
        updateSettings(_uiState.value.settings.copy(onboardingCompleted = false))
    }

    fun selectTab(tab: MainTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun selectSystemsSubTab(subTab: SystemsSubTab) {
        _uiState.update { it.copy(systemsSubTab = subTab) }
    }

    fun updateSettings(newSettings: JarvisSettings, allowMicAutoStart: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) { runCatching { storage.saveSettings(newSettings) } }
        _uiState.update { it.copy(settings = newSettings) }
        runCatching {
            voiceController.updateSettings(
                newSettings,
                deviceTools.hasRecordAudioPermission(),
                allowAutoStart = allowMicAutoStart,
            )
        }
    }

    fun onLifecycleForeground(foreground: Boolean) {
        runCatching {
            val mic = deviceTools.hasRecordAudioPermission()
            val bgRunning = JarvisRuntimeBridge.backgroundServiceRunning.value || _uiState.value.isBackgroundServiceRunning
            _uiState.update {
                it.copy(
                    hasMicPermission = mic,
                    hasNotificationPermission = deviceTools.hasNotificationPermission(),
                    hasCallPermission = deviceTools.hasCallPhonePermission(),
                    hasSmsPermission = deviceTools.hasSendSmsPermission(),
                    isAccessibilityEnabled = deviceTools.isAccessibilityEnabled(),
                    isNotificationListenerEnabled = deviceTools.isNotificationListenerEnabled(),
                    isIgnoringBatteryOptimizations = deviceTools.isIgnoringBatteryOptimizations(),
                    canDrawOverlays = deviceTools.canDrawOverlays(),
                    isBackgroundServiceRunning = bgRunning,
                    lastCrashReport = CrashReporter.getLastCrash(getApplication()),
                )
            }
            if (foreground && bgRunning) {
                voiceController.onForegroundChanged(false, mic)
            } else {
                voiceController.onForegroundChanged(foreground, mic)
            }
        }
    }

    fun toggleMic() {
        if (_uiState.value.isBackgroundServiceRunning || JarvisRuntimeBridge.backgroundServiceRunning.value) {
            JarvisBackgroundService.stop(getApplication())
            updateSettings(_uiState.value.settings.copy(backgroundListeningEnabled = false))
        }
        runCatching {
            voiceController.togglePushToTalk(deviceTools.hasRecordAudioPermission())
        }
    }

    fun toggleWakeWord() {
        val current = _uiState.value.settings
        val enabling = !current.wakeWordEnabled
        if (enabling && !deviceTools.hasRecordAudioPermission()) {
            _uiState.update { it.copy(bannerMessage = "Grant microphone permission first to enable wake word standby.") }
            return
        }
        if (enabling && (_uiState.value.isBackgroundServiceRunning || JarvisRuntimeBridge.backgroundServiceRunning.value)) {
            JarvisBackgroundService.stop(getApplication())
        }
        updateSettings(
            current.copy(
                wakeWordEnabled = enabling,
                backgroundListeningEnabled = if (enabling) false else current.backgroundListeningEnabled,
            ),
            allowMicAutoStart = enabling,
        )
    }

    fun stopSpeaking() = voiceController.stopSpeaking()

    fun speakMessage(text: String) = voiceController.speak(text)

    fun dismissBanner() = _uiState.update { it.copy(bannerMessage = null) }

    fun dismissToolTestOutput() = _uiState.update { it.copy(customToolTestOutput = null) }

    fun quickToggleTorch() {
        val result = deviceTools.toggleFlashlight()
        result.onSuccess { on ->
            _uiState.update { it.copy(torchOn = on) }
            appendMessage(
                ChatRole.JARVIS,
                if (on) "Flashlight engaged, sir." else "Flashlight disengaged, sir.",
                toolBadge = "TOOL · flashlight",
            )
        }.onFailure { err ->
            _uiState.update { it.copy(bannerMessage = err.localizedMessage ?: "Flashlight unavailable.") }
        }
    }

    fun sendUserCommand(rawText: String) {
        val prompt = rawText.trim()
        if (prompt.isEmpty() || _uiState.value.isBusy) return
        appendMessage(ChatRole.USER, prompt)

        // 1. Local tools first — instant execution without calling Gemini.
        val localMatch = runCatching { LocalCommandMatcher.match(prompt) }.getOrNull()
        if (localMatch != null) {
            runCatching { handleAiDecision(localMatch) }
                .onFailure { err -> showAiError("Local action error: ${err.localizedMessage ?: "unknown"}") }
            refreshOrbMode()
            return
        }

        _uiState.update { it.copy(isBusy = true, partialTranscript = "", orbMode = OrbMode.THINKING) }

        viewModelScope.launch {
            try {
                val state = _uiState.value
                val (customKey, modelId, battery, timeNow) = withContext(Dispatchers.IO) {
                    CommandSnapshot(
                        apiKey = secureKeys.getApiKey(),
                        modelId = secureKeys.getModelId(),
                        battery = runCatching { deviceTools.getBatteryStatus() }.getOrDefault(state.battery),
                        timeNow = deviceTools.getTimeAndDate(),
                    )
                }
                val decision = withContext(Dispatchers.IO) {
                    if (customKey.isNotBlank()) {
                        restClient.askJarvis(
                            apiKey = customKey,
                            modelId = modelId,
                            userPrompt = prompt,
                            historyPairs = restHistory.toList(),
                            timeDateNow = timeNow,
                            battery = battery,
                            torchOn = deviceTools.isTorchOn,
                            noteCount = state.notes.size,
                            customTools = state.customTools,
                        )
                    } else {
                        aiEngine.askJarvis(
                            userPrompt = prompt,
                            chatHistory = geminiHistory.toList(),
                            timeDateNow = timeNow,
                            battery = battery,
                            torchOn = deviceTools.isTorchOn,
                            noteCount = state.notes.size,
                            customTools = state.customTools,
                        )
                    }
                }
                runCatching { geminiHistory.add(content("user") { text(prompt) }) }
                runCatching { geminiHistory.add(content("model") { text(decision.reply) }) }
                restHistory.add("user" to prompt)
                restHistory.add("model" to decision.reply)
                runCatching { handleAiDecision(decision) }
                    .onFailure { err -> showAiError("Action error: ${err.localizedMessage ?: "unknown"}") }
            } catch (e: TimeoutCancellationException) {
                showAiError("Request timed out after 15 seconds. Please check your internet connection.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                showAiError(e.localizedMessage ?: "Unable to reach Jarvis AI. Check your API key or internet connection.")
            } finally {
                _uiState.update { it.copy(isBusy = false) }
                refreshOrbMode()
            }
        }
    }

    private data class CommandSnapshot(
        val apiKey: String,
        val modelId: String,
        val battery: BatteryTelemetry,
        val timeNow: String,
    )

    private fun showAiError(message: String) {
        appendMessage(ChatRole.JARVIS, message, toolBadge = "ERROR", isError = true)
        _uiState.update { it.copy(orbMode = OrbMode.ERROR, bannerMessage = message) }
    }

    private fun handleAiDecision(d: JarvisAiDecision) {
        val alwaysConfirm = _uiState.value.settings.confirmSensitiveActions
        when (d.action) {
            "none" -> {
                respondAndSpeak(d.reply, null)
            }
            "get_current_time" -> {
                val now = deviceTools.getCurrentTime()
                respondAndSpeak("The time is $now, sir.", "LOCAL · time")
            }
            "get_date" -> {
                val day = deviceTools.getCurrentDate()
                respondAndSpeak("Today is $day, sir.", "LOCAL · date")
            }
            "get_time_date" -> {
                val stamp = deviceTools.getTimeAndDate()
                respondAndSpeak("${d.reply}\n$stamp", "LOCAL · time_date")
            }
            "get_battery_status" -> {
                val b = deviceTools.getBatteryStatus()
                _uiState.update { it.copy(battery = b) }
                val telemetry = if (b.percentage >= 0) {
                    "Battery: ${b.percentage}% · ${b.statusLabel} (${b.pluggedLabel}) · ${b.temperatureC}°C"
                } else {
                    "Battery telemetry unavailable on this hardware."
                }
                respondAndSpeak("${d.reply}\n$telemetry", "TOOL · battery")
            }
            "calculate_math" -> {
                val result = SafeMathEvaluator.evaluate(d.expression)
                val body = result.fold(
                    onSuccess = { "${d.reply}\n${d.expression} = ${SafeMathEvaluator.format(it)}" },
                    onFailure = { "${d.reply}\nCalculation error: ${it.localizedMessage}" },
                )
                respondAndSpeak(body, "TOOL · math")
            }
            "toggle_flashlight" -> {
                val res = deviceTools.toggleFlashlight(d.enabled)
                res.onSuccess { on ->
                    _uiState.update { it.copy(torchOn = on) }
                    respondAndSpeak(d.reply.ifBlank { if (on) "Torch on, sir." else "Torch off, sir." }, "TOOL · flashlight")
                }.onFailure { err ->
                    respondAndSpeak("Apologies, sir. ${err.localizedMessage}", "TOOL · flashlight", isError = true)
                }
            }
            "vibrate_device" -> {
                val res = deviceTools.vibrate(d.vibrationPattern.ifBlank { "double" })
                val msg = res.fold(
                    onSuccess = { d.reply },
                    onFailure = { "Apologies, sir. ${it.localizedMessage}" },
                )
                respondAndSpeak(msg, "TOOL · vibrate", isError = res.isFailure)
            }
            "save_note" -> {
                val text = d.noteText.ifBlank { d.label }.trim()
                if (text.isNotEmpty()) {
                    addNote(text)
                    respondAndSpeak(d.reply, "TOOL · save_note")
                } else {
                    respondAndSpeak("I'm afraid there was no note content to store, sir.", "TOOL · save_note")
                }
            }
            "list_notes" -> {
                val notes = _uiState.value.notes
                val summary = if (notes.isEmpty()) {
                    "You have no saved notes at the moment, sir."
                } else {
                    notes.take(8).joinToString("\n") { "• ${it.content} [id:${it.id.take(4)}]" }
                }
                respondAndSpeak("${d.reply}\n$summary", "TOOL · list_notes")
            }
            "set_timer" -> {
                val secs = d.seconds.coerceIn(1, 86_400)
                val label = d.label.ifBlank { "${secs}s Timer" }
                addTimer(label, secs)
                respondAndSpeak(d.reply, "TIMER · ${formatDuration(secs)}")
            }
            "set_reminder" -> {
                val secs = d.seconds.coerceAtLeast(10)
                val label = d.label.ifBlank { "Scheduled reminder" }
                addReminder(label, System.currentTimeMillis() + secs * 1000L)
                respondAndSpeak(d.reply, "REMINDER · ${formatDuration(secs)}")
            }
            "call_phone", "send_sms", "open_whatsapp", "open_url", "open_maps", "search_youtube", "open_app", "delete_note" -> {
                val pending = buildPendingAction(d)
                if (alwaysConfirm || d.requiresConfirmation || d.action in ALWAYS_CONFIRM_ACTIONS) {
                    appendMessage(
                        role = ChatRole.JARVIS,
                        text = d.reply,
                        toolBadge = "APPROVAL · ${d.action}",
                        pendingAction = pending,
                    )
                    if (_uiState.value.settings.autoSpeakEnabled) voiceController.speak(d.reply)
                    refreshOrbMode()
                } else {
                    executeConfirmedAction(pending)
                }
            }
            "propose_custom_tool" -> {
                if (d.toolName.isBlank() || d.toolCode.isBlank()) {
                    respondAndSpeak("I could not formulate a valid tool script, sir.", "SELF-PROGRAM", isError = true)
                    return
                }
                val proposed = ProposedCustomTool(
                    id = UUID.randomUUID().toString(),
                    name = d.toolName.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9_]"), "_"),
                    description = d.toolDescription.ifBlank { "Custom Jarvis utility" },
                    parametersHint = d.toolParametersHint,
                    code = d.toolCode.trim(),
                    sampleInputJson = d.toolInputsJson.ifBlank { "{}" },
                )
                appendMessage(
                    role = ChatRole.JARVIS,
                    text = d.reply.ifBlank { "I've drafted a custom function, sir. Shall I approve and save it?" },
                    toolBadge = "CODE PROPOSAL",
                    proposedTool = proposed,
                )
                if (_uiState.value.settings.autoSpeakEnabled) voiceController.speak(d.reply)
                refreshOrbMode()
            }
            "run_custom_tool" -> {
                val tool = _uiState.value.customTools.firstOrNull {
                    it.enabled && it.name.equals(d.toolName, ignoreCase = true)
                }
                if (tool == null) {
                    respondAndSpeak("No approved custom tool named '${d.toolName}' is currently active, sir.", "CUSTOM TOOL", isError = true)
                    return
                }
                val res = SafeScriptSandbox.execute(tool.code, d.toolInputsJson)
                res.onSuccess { output ->
                    respondAndSpeak("${d.reply}\nResult: $output", "CUSTOM · ${tool.name}")
                }.onFailure { err ->
                    respondAndSpeak("Sandbox error in '${tool.name}': ${err.localizedMessage}", "CUSTOM · ERROR", isError = true)
                }
            }
            "web_search" -> {
                deviceTools.webSearch(d.query).fold(
                    onSuccess = { respondAndSpeak("${d.reply}\n$it", "TOOL · web_search") },
                    onFailure = { respondAndSpeak("Search error: ${it.localizedMessage}", "TOOL · ERROR", isError = true) },
                )
            }
            "set_alarm" -> {
                val hour = (d.seconds / 60).coerceIn(0, 23)
                val min = (d.seconds % 60).coerceIn(0, 59)
                deviceTools.setAlarm(hour, min, d.label).fold(
                    onSuccess = { respondAndSpeak("${d.reply}\n$it", "TOOL · alarm") },
                    onFailure = { respondAndSpeak("Alarm error: ${it.localizedMessage}", "TOOL · ERROR", isError = true) },
                )
            }
            "add_calendar_event" -> {
                deviceTools.addCalendarEvent(d.label, d.seconds, d.message).fold(
                    onSuccess = { respondAndSpeak("${d.reply}\n$it", "TOOL · calendar") },
                    onFailure = { respondAndSpeak("Calendar error: ${it.localizedMessage}", "TOOL · ERROR", isError = true) },
                )
            }
            "set_volume" -> {
                deviceTools.setVolume(d.seconds.coerceIn(0, 100)).fold(
                    onSuccess = { respondAndSpeak("${d.reply}\n$it", "LOCAL · volume") },
                    onFailure = { respondAndSpeak("Volume error: ${it.localizedMessage}", "TOOL · ERROR", isError = true) },
                )
            }
            "adjust_volume" -> {
                deviceTools.adjustVolume(d.seconds).fold(
                    onSuccess = { respondAndSpeak("${d.reply}\n$it", "LOCAL · volume") },
                    onFailure = { respondAndSpeak("Volume error: ${it.localizedMessage}", "TOOL · ERROR", isError = true) },
                )
            }
            "open_wifi_settings" -> {
                deviceTools.openWifiSettings().fold(
                    onSuccess = { respondAndSpeak(d.reply, "TOOL · wifi") },
                    onFailure = { respondAndSpeak("Wi-Fi settings error: ${it.localizedMessage}", "TOOL · ERROR", isError = true) },
                )
            }
            "open_bluetooth_settings" -> {
                deviceTools.openBluetoothSettings().fold(
                    onSuccess = { respondAndSpeak(d.reply, "TOOL · bluetooth") },
                    onFailure = { respondAndSpeak("Bluetooth settings error: ${it.localizedMessage}", "TOOL · ERROR", isError = true) },
                )
            }
            "read_notifications" -> {
                val summary = JarvisRuntimeBridge.formatNotificationsSummary()
                respondAndSpeak("${d.reply}\n$summary", "TOOL · notifications")
            }
            "screen_back", "screen_home", "screen_recents", "screen_notifications",
            "screen_quick_settings", "screen_screenshot", "screen_lock",
            "screen_read", "screen_tap_text", "screen_scroll", "screen_swipe", "screen_type_text" -> {
                if (!_uiState.value.settings.screenControlEnabled) {
                    respondAndSpeak(
                        "Screen control is currently toggled off in Settings, sir.",
                        "SCREEN · PAUSED",
                    )
                    return
                }
                val acc = JarvisAccessibilityService.instance
                if (acc == null) {
                    respondAndSpeak(
                        "Sir, please enable Jarvis Screen Control in Settings → Accessibility first.",
                        "SCREEN · DISABLED",
                        isError = true,
                    )
                    return
                }
                val res = when (d.action) {
                    "screen_back" -> acc.goBack()
                    "screen_home" -> acc.goHome()
                    "screen_recents" -> acc.openRecents()
                    "screen_notifications" -> acc.openNotifications()
                    "screen_quick_settings" -> acc.openQuickSettings()
                    "screen_screenshot" -> acc.takeScreenShot()
                    "screen_lock" -> acc.lockDevice()
                    "screen_read" -> acc.readScreenSummary()
                    "screen_tap_text" -> acc.tapByText(d.query.ifBlank { d.label })
                    "screen_scroll" -> acc.scrollScreen(d.label.ifBlank { "down" })
                    "screen_swipe" -> acc.swipeScreen(d.label.ifBlank { "up" })
                    else -> acc.typeText(d.message.ifBlank { d.query })
                }
                res.onSuccess { msg ->
                    respondAndSpeak("${d.reply}\n$msg", "SCREEN · ${d.action}")
                }.onFailure { err ->
                    respondAndSpeak("Screen control error: ${err.localizedMessage}", "SCREEN · ERROR", isError = true)
                }
            }
            "screen_automate" -> {
                val goal = d.query.ifBlank { d.label }.trim()
                if (goal.isEmpty()) {
                    respondAndSpeak("Please specify a screen goal to automate, sir.", "SCREEN LOOP", isError = true)
                    return
                }
                if (!_uiState.value.settings.screenControlEnabled) {
                    respondAndSpeak("Screen control is toggled off in Settings, sir.", "SCREEN · PAUSED")
                    return
                }
                if (JarvisAccessibilityService.instance == null) {
                    respondAndSpeak("Enable Jarvis Screen Control in Android Accessibility Settings first, sir.", "SCREEN · DISABLED", isError = true)
                    return
                }
                respondAndSpeak(d.reply.ifBlank { "Starting autonomous screen loop for: $goal" }, "SCREEN LOOP · START")
                startScreenAutomationLoop(goal)
            }
            else -> respondAndSpeak(d.reply, null)
        }
    }

    private fun startScreenAutomationLoop(goal: String, maxSteps: Int = 8) {
        screenLoopJob?.cancel()
        screenLoopJob = viewModelScope.launch {
            _uiState.update { it.copy(isScreenAutomationRunning = true) }
            val steps = mutableListOf<String>()
            try {
                for (step in 1..maxSteps) {
                    if (!_uiState.value.settings.screenControlEnabled) {
                        appendMessage(ChatRole.SYSTEM, "Screen loop paused: Screen Control toggled off.", toolBadge = "SCREEN LOOP")
                        break
                    }
                    val acc = JarvisAccessibilityService.instance
                    if (acc == null) {
                        appendMessage(ChatRole.JARVIS, "Screen Control service disconnected, sir.", toolBadge = "SCREEN LOOP", isError = true)
                        break
                    }
                    val summary = acc.readScreenSummary(maxItems = 35).getOrElse { "Screen unreadable: ${it.localizedMessage}" }
                    val customKey = secureKeys.getApiKey()
                    val next = if (customKey.isNotBlank()) {
                        restClient.askNextScreenAction(
                            apiKey = customKey,
                            modelId = secureKeys.getModelId(),
                            goal = goal,
                            screenSummary = summary,
                            previousSteps = steps.toList(),
                        )
                    } else {
                        aiEngine.askNextScreenAction(
                            goal = goal,
                            screenSummary = summary,
                            previousSteps = steps.toList(),
                        )
                    }

                    if (next.action == "none") {
                        respondAndSpeak(next.reply.ifBlank { "Screen task complete, sir." }, "SCREEN LOOP · DONE")
                        break
                    }

                    val actionRes = when (next.action) {
                        "screen_tap_text" -> acc.tapByText(next.query.ifBlank { next.label })
                        "screen_type_text" -> acc.typeText(next.message.ifBlank { next.query })
                        "screen_scroll" -> acc.scrollScreen(next.label.ifBlank { "down" })
                        "screen_swipe" -> acc.swipeScreen(next.label.ifBlank { "up" })
                        "screen_back" -> acc.goBack()
                        "screen_home" -> acc.goHome()
                        else -> Result.failure(IllegalStateException("Stopped before unapproved action '${next.action}'."))
                    }
                    val note = actionRes.fold(
                        onSuccess = { "Step $step/${maxSteps}: $it" },
                        onFailure = { "Step $step/${maxSteps} failed: ${it.localizedMessage}" },
                    )
                    steps.add(note)
                    appendMessage(ChatRole.SYSTEM, note, toolBadge = "SCREEN · ${next.action}")
                    if (actionRes.isFailure) break
                    delay(1_000L)
                }
            } catch (_: CancellationException) {
                appendMessage(ChatRole.SYSTEM, "Screen automation stopped by user.", toolBadge = "SCREEN LOOP · STOPPED")
            } catch (e: Throwable) {
                appendMessage(
                    ChatRole.JARVIS,
                    "Screen automation error, sir: ${e.localizedMessage ?: "stopped safely."}",
                    toolBadge = "SCREEN LOOP · ERROR",
                    isError = true,
                )
            } finally {
                _uiState.update { it.copy(isScreenAutomationRunning = false) }
            }
        }
    }

    private fun buildPendingAction(d: JarvisAiDecision): PendingAction {
        val id = UUID.randomUUID().toString()
        return when (d.action) {
            "call_phone" -> PendingAction(
                id = id,
                toolName = d.action,
                summary = "Open Phone Dialer",
                detail = "Number: ${d.phoneNumber}",
                phoneNumber = d.phoneNumber,
            )
            "send_sms" -> PendingAction(
                id = id,
                toolName = d.action,
                summary = "Compose SMS Message",
                detail = "To: ${d.phoneNumber.ifBlank { "Choose contact" }}\nMessage: ${d.message}",
                phoneNumber = d.phoneNumber,
                message = d.message,
            )
            "open_whatsapp" -> PendingAction(
                id = id,
                toolName = d.action,
                summary = "Open WhatsApp Chat",
                detail = "To: ${d.phoneNumber.ifBlank { "Choose chat" }}\nMessage: ${d.message}",
                phoneNumber = d.phoneNumber,
                message = d.message,
            )
            "open_url" -> PendingAction(
                id = id,
                toolName = d.action,
                summary = "Open Website",
                detail = d.url,
                url = d.url,
            )
            "open_maps" -> PendingAction(
                id = id,
                toolName = d.action,
                summary = "Open Google Maps Directions",
                detail = "Destination: ${d.destination}",
                query = d.destination,
            )
            "search_youtube" -> PendingAction(
                id = id,
                toolName = d.action,
                summary = "Search YouTube",
                detail = "Query: ${d.query}",
                query = d.query,
            )
            "open_app" -> PendingAction(
                id = id,
                toolName = d.action,
                summary = "Launch App",
                detail = d.appName,
                appName = d.appName,
            )
            else -> PendingAction(
                id = id,
                toolName = "delete_note",
                summary = "Delete Saved Note",
                detail = "Note ID: ${d.noteId}",
                noteId = d.noteId,
            )
        }
    }

    fun approvePendingAction(messageId: String) {
        val msg = _uiState.value.messages.firstOrNull { it.id == messageId } ?: return
        val action = msg.pendingAction ?: return
        if (action.status != PendingActionStatus.PENDING) return
        updatePendingActionStatus(messageId, PendingActionStatus.APPROVED)
        executeConfirmedAction(action)
        refreshOrbMode()
    }

    fun cancelPendingAction(messageId: String) {
        updatePendingActionStatus(messageId, PendingActionStatus.CANCELLED)
        appendMessage(ChatRole.SYSTEM, "Action cancelled by user.", toolBadge = "CANCELLED")
        refreshOrbMode()
    }

    private fun updatePendingActionStatus(messageId: String, status: PendingActionStatus) {
        _uiState.update { state ->
            state.copy(
                messages = state.messages.map {
                    if (it.id == messageId && it.pendingAction != null) {
                        it.copy(pendingAction = it.pendingAction.copy(status = status))
                    } else {
                        it
                    }
                }
            )
        }
    }

    private fun executeConfirmedAction(action: PendingAction) {
        val result: Result<String> = when (action.toolName) {
            "call_phone" -> deviceTools.dialPhone(action.phoneNumber, allowDirectCall = true)
            "send_sms" -> deviceTools.sendSms(action.phoneNumber, action.message, allowDirectSend = true)
            "open_whatsapp" -> deviceTools.openWhatsApp(action.phoneNumber, action.message)
            "open_url" -> deviceTools.openUrl(action.url)
            "open_maps" -> deviceTools.openMaps(action.query)
            "search_youtube" -> deviceTools.searchYouTube(action.query)
            "open_app" -> deviceTools.openApp(action.appName)
            "delete_note" -> {
                val target = _uiState.value.notes.firstOrNull {
                    it.id == action.noteId || it.id.startsWith(action.noteId, ignoreCase = true)
                }
                if (target != null) {
                    deleteNote(target.id)
                    Result.success("Deleted note '${target.content.take(40)}'.")
                } else {
                    Result.failure(IllegalArgumentException("Note not found."))
                }
            }
            else -> Result.failure(IllegalArgumentException("Unsupported action."))
        }
        result.onSuccess { ok ->
            appendMessage(ChatRole.SYSTEM, ok, toolBadge = "EXECUTED · ${action.toolName}")
        }.onFailure { err ->
            appendMessage(ChatRole.JARVIS, "Execution failed, sir: ${err.localizedMessage}", toolBadge = "ERROR", isError = true)
        }
    }

    fun approveProposedTool(messageId: String) {
        val msg = _uiState.value.messages.firstOrNull { it.id == messageId } ?: return
        val proposed = msg.proposedTool ?: return
        if (proposed.status != PendingActionStatus.PENDING) return

        val savedTool = CustomTool(
            id = UUID.randomUUID().toString(),
            name = proposed.name,
            description = proposed.description,
            parametersHint = proposed.parametersHint,
            code = proposed.code,
            enabled = true,
        )
        val updatedTools = _uiState.value.customTools
            .filterNot { it.name.equals(savedTool.name, ignoreCase = true) } + savedTool
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { storage.saveCustomTools(updatedTools) }
            runCatching { toolRepository?.saveTool(savedTool) }
        }

        val testRun = SafeScriptSandbox.execute(savedTool.code, proposed.sampleInputJson)
        val outcome = testRun.fold(
            onSuccess = { "Tool '${savedTool.name}' approved & saved to Room DB. Sample run result: $it" },
            onFailure = { "Tool '${savedTool.name}' saved to Room DB, though sample run reported: ${it.localizedMessage}" },
        )

        _uiState.update { state ->
            state.copy(
                customTools = updatedTools,
                messages = state.messages.map {
                    if (it.id == messageId && it.proposedTool != null) {
                        it.copy(proposedTool = it.proposedTool.copy(status = PendingActionStatus.APPROVED))
                    } else {
                        it
                    }
                },
            )
        }
        respondAndSpeak(outcome, "INSTALLED · ${savedTool.name}")
        refreshOrbMode()
    }

    fun rejectProposedTool(messageId: String) {
        _uiState.update { state ->
            state.copy(
                messages = state.messages.map {
                    if (it.id == messageId && it.proposedTool != null) {
                        it.copy(proposedTool = it.proposedTool.copy(status = PendingActionStatus.CANCELLED))
                    } else {
                        it
                    }
                }
            )
        }
        appendMessage(ChatRole.SYSTEM, "Proposed tool declined. Code was not executed.", toolBadge = "DECLINED")
        refreshOrbMode()
    }

    fun addNote(content: String) {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return
        val updated = listOf(JarvisNote(UUID.randomUUID().toString(), trimmed)) + _uiState.value.notes
        _uiState.update { it.copy(notes = updated) }
        viewModelScope.launch(Dispatchers.IO) { runCatching { storage.saveNotes(updated) } }
    }

    fun deleteNote(noteId: String) {
        val updated = _uiState.value.notes.filterNot { it.id == noteId }
        _uiState.update { it.copy(notes = updated) }
        viewModelScope.launch(Dispatchers.IO) { runCatching { storage.saveNotes(updated) } }
    }

    fun addTimer(label: String, seconds: Int) {
        val safeSec = seconds.coerceIn(1, 86_400)
        val timer = JarvisTimer(
            id = UUID.randomUUID().toString(),
            label = label.trim().ifBlank { "Timer" },
            totalSeconds = safeSec,
            endTimeMs = System.currentTimeMillis() + safeSec * 1000L,
        )
        _uiState.update { it.copy(timers = listOf(timer) + it.timers) }
    }

    fun extendTimer(timerId: String, extraSeconds: Int = 60) {
        _uiState.update { state ->
            state.copy(
                timers = state.timers.map { t ->
                    if (t.id == timerId) {
                        t.copy(
                            endTimeMs = maxOf(t.endTimeMs, System.currentTimeMillis()) + extraSeconds * 1000L,
                            totalSeconds = t.totalSeconds + extraSeconds,
                            isCompleted = false,
                        )
                    } else t
                }
            )
        }
    }

    fun removeTimer(timerId: String) {
        _uiState.update { state -> state.copy(timers = state.timers.filterNot { it.id == timerId }) }
    }

    fun addReminder(label: String, triggerAtMs: Long) {
        val reminder = JarvisReminder(UUID.randomUUID().toString(), label.trim().ifBlank { "Reminder" }, triggerAtMs)
        val updated = (listOf(reminder) + _uiState.value.reminders).sortedBy { it.triggerAtMs }
        _uiState.update { it.copy(reminders = updated) }
        viewModelScope.launch(Dispatchers.IO) { runCatching { storage.saveReminders(updated) } }
    }

    fun removeReminder(id: String) {
        val updated = _uiState.value.reminders.filterNot { it.id == id }
        _uiState.update { it.copy(reminders = updated) }
        viewModelScope.launch(Dispatchers.IO) { runCatching { storage.saveReminders(updated) } }
    }

    fun toggleCustomTool(toolId: String) {
        val target = _uiState.value.customTools.firstOrNull { it.id == toolId } ?: return
        val nextEnabled = !target.enabled
        val updated = _uiState.value.customTools.map {
            if (it.id == toolId) it.copy(enabled = nextEnabled) else it
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { storage.saveCustomTools(updated) }
            runCatching { toolRepository?.setEnabled(toolId, nextEnabled) }
        }
        _uiState.update { it.copy(customTools = updated) }
    }

    fun deleteCustomTool(toolId: String) {
        val updated = _uiState.value.customTools.filterNot { it.id == toolId }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { storage.saveCustomTools(updated) }
            runCatching { toolRepository?.delete(toolId) }
        }
        _uiState.update { it.copy(customTools = updated) }
    }

    fun testCustomTool(tool: CustomTool, inputsJson: String) {
        val res = SafeScriptSandbox.execute(tool.code, inputsJson)
        val out = res.fold(onSuccess = { it }, onFailure = { "Error: ${it.localizedMessage}" })
        _uiState.update { it.copy(customToolTestOutput = tool.name to out) }
    }

    fun clearConversation() {
        viewModelScope.launch(Dispatchers.IO) { runCatching { storage.clearChatHistory() } }
        geminiHistory.clear()
        restHistory.clear()
        val resetMsg = ChatMessage(
            id = UUID.randomUUID().toString(),
            role = ChatRole.JARVIS,
            text = "Memory log wiped clean, sir. Ready for new orders.",
            toolBadge = "RESET",
        )
        _uiState.update { it.copy(messages = listOf(resetMsg)) }
        refreshOrbMode()
    }

    private fun respondAndSpeak(text: String, badge: String?, isError: Boolean = false) {
        appendMessage(ChatRole.JARVIS, text, toolBadge = badge, isError = isError)
        if (_uiState.value.settings.autoSpeakEnabled && !isError) {
            voiceController.speak(text)
        }
    }

    private fun appendMessage(
        role: ChatRole,
        text: String,
        toolBadge: String? = null,
        pendingAction: PendingAction? = null,
        proposedTool: ProposedCustomTool? = null,
        isError: Boolean = false,
    ) {
        val msg = ChatMessage(
            id = UUID.randomUUID().toString(),
            role = role,
            text = text,
            toolBadge = toolBadge,
            pendingAction = pendingAction,
            proposedTool = proposedTool,
            isError = isError,
        )
        val nextList = (_uiState.value.messages + msg).takeLast(80)
        _uiState.update { it.copy(messages = nextList) }
        viewModelScope.launch(Dispatchers.IO) { runCatching { storage.saveChatHistory(nextList) } }
    }

    override fun onCleared() {
        runCatching { voiceController.release() }
        super.onCleared()
    }

    companion object {
        private const val TAG = "JarvisViewModel"
        private val ALWAYS_CONFIRM_ACTIONS = setOf(
            "call_phone", "send_sms", "open_whatsapp", "open_url", "open_maps",
            "search_youtube", "open_app", "delete_note",
        )

        fun formatDuration(totalSeconds: Int): String {
            val s = totalSeconds.coerceAtLeast(0)
            val h = s / 3600
            val m = (s % 3600) / 60
            val sec = s % 60
            return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
            else String.format(Locale.US, "%02d:%02d", m, sec)
        }

        fun formatTimestamp(ms: Long): String =
            SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(ms))
    }
}
