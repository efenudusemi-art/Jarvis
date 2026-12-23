package com.example.jarvis.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.jarvis.data.CustomToolRepository
import com.example.jarvis.data.JarvisAiDecision
import com.example.jarvis.data.JarvisDatabase
import com.example.jarvis.data.JarvisStorage
import com.example.jarvis.data.SecureKeyStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

class JarvisBackgroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var storage: JarvisStorage? = null
    private var secureKeys: SecureKeyStore? = null
    private var toolRepository: CustomToolRepository? = null
    private var deviceTools: DeviceTools? = null
    private val aiEngine by lazy { JarvisAiEngine() }
    private val restClient by lazy { GeminiRestClient() }

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var isSpeaking = false
    private var isStopping = false
    private var awaitFollowUpCommand = false
    private var consecutiveErrors = 0

    private val restartRunnable = Runnable {
        if (!isStopping && !isSpeaking) {
            startListeningCycle()
        }
    }

    private val recreateRunnable = Runnable {
        if (!isStopping && !isSpeaking) {
            createAndStartRecognizer()
        }
    }

    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
        storage = runCatching { JarvisStorage(this) }.getOrNull()
        secureKeys = runCatching { SecureKeyStore(this) }.getOrNull()
        toolRepository = runCatching {
            CustomToolRepository(JarvisDatabase.getInstance(this).customToolDao())
        }.onFailure { CrashReporter.recordNonFatal(this, "BgService.Room", it) }.getOrNull()
        deviceTools = runCatching { DeviceTools(this) }.getOrNull()
        createChannel()
        initTts()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        val tools = deviceTools
        if (tools == null || !tools.hasRecordAudioPermission()) {
            Log.w(TAG, "Cannot start background listening without RECORD_AUDIO permission.")
            JarvisRuntimeBridge.setBackgroundServiceRunning(false, "Microphone permission required")
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val notification = buildNotification("Listening for \"Hey Jarvis\"…")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    } else {
                        0
                    },
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "startForeground failed; stopping cleanly to prevent crash", t)
            CrashReporter.recordNonFatal(this, "BgService.startForeground", t)
            JarvisRuntimeBridge.setBackgroundServiceRunning(false, "Open Jarvis to start listening")
            stopSelf()
            return START_NOT_STICKY
        }

        isStopping = false
        JarvisRuntimeBridge.setBackgroundServiceRunning(true, "Background standby · \"Hey Jarvis\"")
        scheduleRestart(BASE_RESTART_DELAY_MS)
        return START_NOT_STICKY
    }

    private fun createChannel() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    BG_CHANNEL_ID,
                    getString(R.string.bg_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = getString(R.string.bg_channel_desc)
                    setShowBadge(false)
                }
                (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)
                    ?.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, JarvisBackgroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, BG_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_jarvis)
            .setContentTitle("J.A.R.V.I.S. Active")
            .setContentText(statusText)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun updateNotification(statusText: String) {
        if (isStopping) return
        runCatching {
            (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)
                ?.notify(NOTIFICATION_ID, buildNotification(statusText))
        }
        JarvisRuntimeBridge.updateBackgroundStatus(statusText)
    }

    private fun initTts() {
        runCatching {
            tts = TextToSpeech(this) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    runCatching {
                        val settings = storage?.loadSettings()
                        tts?.language = if (settings?.preferBritishVoice != false) Locale.UK else Locale.US
                        tts?.setSpeechRate(settings?.speechRate ?: 1.02f)
                        tts?.setPitch(settings?.speechPitch ?: 0.92f)
                        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {
                                mainHandler.post {
                                    isSpeaking = true
                                    stopRecognizer()
                                }
                            }

                            override fun onDone(utteranceId: String?) {
                                mainHandler.post {
                                    isSpeaking = false
                                    scheduleRestart(BASE_RESTART_DELAY_MS)
                                }
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                mainHandler.post {
                                    isSpeaking = false
                                    scheduleRestart(BASE_RESTART_DELAY_MS)
                                }
                            }
                        })
                    }
                }
            }
        }
    }

    private fun speak(text: String, followUp: Boolean = false) {
        awaitFollowUpCommand = followUp
        if (!ttsReady) {
            scheduleRestart(400L)
            return
        }
        val clean = text.replace(Regex("[*_`#]+"), "").trim()
        if (clean.isEmpty()) {
            scheduleRestart(350L)
            return
        }
        stopRecognizer()
        runCatching {
            tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
        }.onFailure {
            scheduleRestart(BASE_RESTART_DELAY_MS)
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        if (!isStopping && !isSpeaking && consecutiveErrors < MAX_CONSECUTIVE_ERRORS) {
            mainHandler.postDelayed(restartRunnable, delayMs.coerceAtLeast(BASE_RESTART_DELAY_MS))
        }
    }

    private fun nextBackoffDelayMs(error: Int): Long {
        consecutiveErrors = (consecutiveErrors + 1).coerceAtMost(6)
        val base = if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 2_500L else BASE_RESTART_DELAY_MS
        return (base * (1L shl (consecutiveErrors - 1))).coerceAtMost(MAX_BACKOFF_DELAY_MS)
    }

    private fun isFatalError(error: Int): Boolean {
        return error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ||
            error == SpeechRecognizer.ERROR_AUDIO ||
            error == 11 || error == 12 || error == 13
    }

    private fun startListeningCycle() {
        if (isStopping || isSpeaking) return
        val available = runCatching { SpeechRecognizer.isRecognitionAvailable(this) }.getOrDefault(false)
        if (!available) {
            updateNotification("Speech recognition unavailable")
            return
        }
        mainHandler.removeCallbacks(recreateRunnable)
        val hadExisting = recognizer != null
        stopRecognizer()
        if (hadExisting) {
            mainHandler.postDelayed(recreateRunnable, 250L)
        } else {
            createAndStartRecognizer()
        }
    }

    private fun createAndStartRecognizer() {
        if (isStopping || isSpeaking) return
        try {
            val sr = SpeechRecognizer.createSpeechRecognizer(this)
            sr.setRecognitionListener(listener)
            recognizer = sr
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            }
            sr.startListening(intent)
        } catch (t: Throwable) {
            CrashReporter.recordNonFatal(this, "BgService.startListening", t)
            stopRecognizer()
            consecutiveErrors = MAX_CONSECUTIVE_ERRORS
            updateNotification("Mic error — open Jarvis to restart")
            stopSelfCleanly()
        }
    }

    private fun stopRecognizer() {
        val sr = recognizer
        recognizer = null
        if (sr != null) {
            runCatching { sr.stopListening() }
            runCatching { sr.cancel() }
            runCatching { sr.destroy() }
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            runCatching {
                if (isFatalError(error)) {
                    consecutiveErrors = MAX_CONSECUTIVE_ERRORS
                    updateNotification("Mic paused (error $error) — tap to open")
                    stopSelfCleanly()
                    return@runCatching
                }
                val delay = nextBackoffDelayMs(error)
                if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
                    updateNotification("Paused after repeated errors — open Jarvis")
                    stopSelfCleanly()
                } else {
                    scheduleRestart(delay)
                }
            }.onFailure {
                CrashReporter.recordNonFatal(this@JarvisBackgroundService, "BgService.onError", it)
            }
        }

        override fun onResults(results: Bundle?) {
            runCatching {
                consecutiveErrors = 0
                val spoken = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()

                if (spoken.isEmpty()) {
                    scheduleRestart(BASE_RESTART_DELAY_MS)
                    return@runCatching
                }

                if (awaitFollowUpCommand) {
                    awaitFollowUpCommand = false
                    processCommand(spoken)
                    return@runCatching
                }

                val low = spoken.lowercase(Locale.ROOT)
                val marker = when {
                    low.contains("hey jarvis") -> "hey jarvis"
                    low.startsWith("jarvis") -> "jarvis"
                    else -> null
                }
                if (marker == null) {
                    scheduleRestart(BASE_RESTART_DELAY_MS)
                    return@runCatching
                }

                val idx = low.indexOf(marker)
                val command = spoken.substring(idx + marker.length)
                    .trimStart(',', ' ', '.', '!', ':')
                    .trim()
                if (command.isEmpty()) {
                    speak("At your service, sir.", followUp = true)
                } else {
                    processCommand(command)
                }
            }.onFailure {
                CrashReporter.recordNonFatal(this@JarvisBackgroundService, "BgService.onResults", it)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun processCommand(command: String) {
        val tools = deviceTools ?: return
        updateNotification("Processing: \"$command\"")
        serviceScope.launch {
            try {
                // 1. Check local tools first without calling Gemini.
                val localDecision = LocalCommandMatcher.match(command)
                val decision = if (localDecision != null) {
                    localDecision
                } else {
                    val snapshot = kotlinx.coroutines.withContext(Dispatchers.IO) {
                        val dbTools = runCatching { toolRepository?.getAllOnce() }.getOrNull().orEmpty()
                            .ifEmpty { runCatching { storage?.loadCustomTools() }.getOrNull().orEmpty() }
                        val key = runCatching { secureKeys?.getApiKey() }.getOrNull().orEmpty()
                        val model = runCatching { secureKeys?.getModelId() }.getOrNull()
                            ?: SecureKeyStore.DEFAULT_MODEL
                        val bat = runCatching { tools.getBatteryStatus() }.getOrDefault(com.example.jarvis.data.BatteryTelemetry())
                        val count = runCatching { storage?.loadNotes()?.size ?: 0 }.getOrDefault(0)
                        BackgroundSnapshot(dbTools, key, model, bat, count)
                    }
                    if (snapshot.apiKey.isNotBlank()) {
                        restClient.askJarvis(
                            apiKey = snapshot.apiKey,
                            modelId = snapshot.modelId,
                            userPrompt = command,
                            historyPairs = emptyList(),
                            timeDateNow = tools.getTimeAndDate(),
                            battery = snapshot.battery,
                            torchOn = tools.isTorchOn,
                            noteCount = snapshot.noteCount,
                            customTools = snapshot.tools,
                        )
                    } else {
                        aiEngine.askJarvis(
                            userPrompt = command,
                            chatHistory = emptyList(),
                            timeDateNow = tools.getTimeAndDate(),
                            battery = snapshot.battery,
                            torchOn = tools.isTorchOn,
                            noteCount = snapshot.noteCount,
                            customTools = snapshot.tools,
                        )
                    }
                }
                val outcome = runCatching { executeBackgroundDecision(decision, userExplicit = true) }
                    .getOrElse { "Action error, sir: ${it.localizedMessage ?: "unknown"}" to "BG · ERROR" }
                JarvisRuntimeBridge.emitBackgroundEvent(
                    BackgroundEvent(
                        userText = command,
                        jarvisReply = outcome.first,
                        toolBadge = outcome.second,
                    )
                )
                updateNotification("Listening for \"Hey Jarvis\"…")
                speak(outcome.first)
            } catch (e: Throwable) {
                val err = "Sorry sir, ${e.localizedMessage ?: "command failed."}"
                updateNotification("Listening for \"Hey Jarvis\"…")
                speak(err)
            }
        }
    }

    private data class BackgroundSnapshot(
        val tools: List<com.example.jarvis.data.CustomTool>,
        val apiKey: String,
        val modelId: String,
        val battery: com.example.jarvis.data.BatteryTelemetry,
        val noteCount: Int,
    )

    private fun executeBackgroundDecision(d: JarvisAiDecision, userExplicit: Boolean): Pair<String, String?> {
        val deviceTools = this.deviceTools ?: return "Device tools unavailable." to "BG · ERROR"
        val acc = JarvisAccessibilityService.instance
        val screenResult: Result<String>? = when (d.action) {
            "screen_back" -> acc?.goBack() ?: noAccError()
            "screen_home" -> acc?.goHome() ?: noAccError()
            "screen_recents" -> acc?.openRecents() ?: noAccError()
            "screen_notifications" -> acc?.openNotifications() ?: noAccError()
            "screen_quick_settings" -> acc?.openQuickSettings() ?: noAccError()
            "screen_screenshot" -> acc?.takeScreenShot() ?: noAccError()
            "screen_lock" -> acc?.lockDevice() ?: noAccError()
            "screen_read" -> acc?.readScreenSummary() ?: noAccError()
            "screen_tap_text" -> acc?.tapByText(d.query.ifBlank { d.label }) ?: noAccError()
            "screen_scroll" -> acc?.scrollScreen(d.label.ifBlank { "down" }) ?: noAccError()
            "screen_swipe" -> acc?.swipeScreen(d.label.ifBlank { "up" }) ?: noAccError()
            "screen_type_text" -> acc?.typeText(d.message.ifBlank { d.query }) ?: noAccError()
            else -> null
        }
        if (screenResult != null) {
            return screenResult.fold(
                onSuccess = { "${d.reply}\n$it" to "SCREEN · ${d.action}" },
                onFailure = { "Apologies, sir. ${it.localizedMessage}" to "SCREEN · ERROR" },
            )
        }

        return when (d.action) {
            "get_current_time" -> "${d.reply} ${deviceTools.getCurrentTime()}" to "LOCAL · time"
            "get_date" -> "${d.reply} ${deviceTools.getCurrentDate()}" to "LOCAL · date"
            "get_time_date" -> "${d.reply} ${deviceTools.getTimeAndDate()}" to "LOCAL · time_date"
            "get_battery_status" -> {
                val b = deviceTools.getBatteryStatus()
                "${d.reply} Battery is at ${b.percentage} percent, ${b.statusLabel}." to "LOCAL · battery"
            }
            "toggle_flashlight" -> {
                deviceTools.toggleFlashlight(d.enabled).fold(
                    onSuccess = { d.reply to "LOCAL · flashlight" },
                    onFailure = { "Flashlight error: ${it.localizedMessage}" to "BG · ERROR" },
                )
            }
            "vibrate_device" -> {
                deviceTools.vibrate(d.vibrationPattern)
                d.reply to "BG · vibrate"
            }
            "calculate_math" -> SafeMathEvaluator.evaluate(d.expression).fold(
                onSuccess = { "${d.reply} ${SafeMathEvaluator.format(it)}" to "BG · math" },
                onFailure = { "Calculation failed: ${it.localizedMessage}" to "BG · ERROR" },
            )
            "open_app" -> if (!userExplicit) {
                "Refused opening app automatically." to "BG · BLOCKED"
            } else {
                deviceTools.openApp(d.appName).fold(
                    onSuccess = { d.reply to "BG · open_app" },
                    onFailure = { "Could not open ${d.appName}: ${it.localizedMessage}" to "BG · ERROR" },
                )
            }
            "call_phone" -> if (!userExplicit) {
                "Refused placing call automatically." to "BG · BLOCKED"
            } else {
                deviceTools.dialPhone(d.phoneNumber, allowDirectCall = true).fold(
                    onSuccess = { d.reply to "BG · call" },
                    onFailure = { "Call failed: ${it.localizedMessage}" to "BG · ERROR" },
                )
            }
            "send_sms" -> if (!userExplicit) {
                "Refused sending SMS automatically." to "BG · BLOCKED"
            } else {
                deviceTools.sendSms(d.phoneNumber, d.message, allowDirectSend = true).fold(
                    onSuccess = { d.reply to "BG · sms" },
                    onFailure = { "SMS failed: ${it.localizedMessage}" to "BG · ERROR" },
                )
            }
            "open_whatsapp" -> if (!userExplicit) "Refused automatically." to "BG · BLOCKED" else deviceTools.openWhatsApp(d.phoneNumber, d.message).fold(
                onSuccess = { d.reply to "BG · whatsapp" },
                onFailure = { "WhatsApp failed: ${it.localizedMessage}" to "BG · ERROR" },
            )
            "open_url" -> if (!userExplicit) "Refused automatically." to "BG · BLOCKED" else deviceTools.openUrl(d.url).fold(
                onSuccess = { d.reply to "BG · url" },
                onFailure = { "URL failed: ${it.localizedMessage}" to "BG · ERROR" },
            )
            "open_maps" -> if (!userExplicit) "Refused automatically." to "BG · BLOCKED" else deviceTools.openMaps(d.destination).fold(
                onSuccess = { d.reply to "BG · maps" },
                onFailure = { "Maps failed: ${it.localizedMessage}" to "BG · ERROR" },
            )
            "search_youtube" -> if (!userExplicit) "Refused automatically." to "BG · BLOCKED" else deviceTools.searchYouTube(d.query).fold(
                onSuccess = { d.reply to "BG · youtube" },
                onFailure = { "YouTube failed: ${it.localizedMessage}" to "BG · ERROR" },
            )
            "web_search" -> if (!userExplicit) "Refused automatically." to "BG · BLOCKED" else deviceTools.webSearch(d.query).fold(
                onSuccess = { d.reply to "BG · web" },
                onFailure = { "Search failed: ${it.localizedMessage}" to "BG · ERROR" },
            )
            "read_notifications" -> JarvisRuntimeBridge.formatNotificationsSummary() to "BG · notifications"
            "set_volume" -> deviceTools.setVolume(d.seconds.coerceIn(0, 100)).fold(
                onSuccess = { "$it ${d.reply}" to "LOCAL · volume" },
                onFailure = { "Volume failed: ${it.localizedMessage}" to "BG · ERROR" },
            )
            "adjust_volume" -> deviceTools.adjustVolume(d.seconds).fold(
                onSuccess = { "$it ${d.reply}" to "LOCAL · volume" },
                onFailure = { "Volume failed: ${it.localizedMessage}" to "BG · ERROR" },
            )
            "open_wifi_settings" -> if (!userExplicit) "Refused automatically." to "BG · BLOCKED" else deviceTools.openWifiSettings().fold(
                onSuccess = { d.reply to "BG · wifi" },
                onFailure = { "Wi-Fi settings failed: ${it.localizedMessage}" to "BG · ERROR" },
            )
            "open_bluetooth_settings" -> if (!userExplicit) "Refused automatically." to "BG · BLOCKED" else deviceTools.openBluetoothSettings().fold(
                onSuccess = { d.reply to "BG · bluetooth" },
                onFailure = { "Bluetooth settings failed: ${it.localizedMessage}" to "BG · ERROR" },
            )
            "set_alarm" -> if (!userExplicit) "Refused automatically." to "BG · BLOCKED" else {
                val hour = (d.seconds / 60).coerceIn(0, 23)
                val min = (d.seconds % 60).coerceIn(0, 59)
                deviceTools.setAlarm(hour, min, d.label).fold(
                    onSuccess = { "$it ${d.reply}" to "BG · alarm" },
                    onFailure = { "Alarm failed: ${it.localizedMessage}" to "BG · ERROR" },
                )
            }
            "add_calendar_event" -> if (!userExplicit) "Refused automatically." to "BG · BLOCKED" else deviceTools.addCalendarEvent(d.label, d.seconds, d.message).fold(
                onSuccess = { "$it ${d.reply}" to "BG · calendar" },
                onFailure = { "Calendar failed: ${it.localizedMessage}" to "BG · ERROR" },
            )
            else -> d.reply to "BG · VOICE"
        }
    }

    private fun noAccError(): Result<String> =
        Result.failure(IllegalStateException("Enable Jarvis Screen Control in Android Accessibility Settings first."))

    private fun stopSelfCleanly() {
        isStopping = true
        mainHandler.removeCallbacksAndMessages(null)
        stopRecognizer()
        JarvisRuntimeBridge.setBackgroundServiceRunning(false, "Stopped")
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        runCatching { stopSelf() }
    }

    override fun onDestroy() {
        isStopping = true
        mainHandler.removeCallbacksAndMessages(null)
        stopRecognizer()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        serviceScope.cancel()
        JarvisRuntimeBridge.setBackgroundServiceRunning(false, "Stopped")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "JarvisBgService"
        private const val BG_CHANNEL_ID = "jarvis_bg_listen_channel"
        private const val NOTIFICATION_ID = 7001
        private const val ACTION_STOP = "com.example.jarvis.ACTION_STOP_BG"
        private const val BASE_RESTART_DELAY_MS = 1_500L
        private const val MAX_BACKOFF_DELAY_MS = 15_000L
        private const val MAX_CONSECUTIVE_ERRORS = 4

        fun start(context: Context): Boolean = try {
            val intent = Intent(context, JarvisBackgroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            true
        } catch (t: Throwable) {
            CrashReporter.recordNonFatal(context, "BgService.start", t)
            JarvisRuntimeBridge.setBackgroundServiceRunning(false, "Could not start background service")
            false
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, JarvisBackgroundService::class.java))
            }
        }
    }
}
