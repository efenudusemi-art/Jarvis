package com.example.jarvis.core

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.jarvis.data.JarvisSettings
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.UUID

class VoiceController(
    private val context: Context,
    private val onPartialTranscript: (String) -> Unit,
    private val onCommandRecognized: (String) -> Unit,
    private val onWakeWordOnly: () -> Unit,
    private val onRmsChanged: (Float) -> Unit,
    private val onListeningStateChanged: (isListening: Boolean, isWakeStandby: Boolean) -> Unit,
    private val onSpeakingStateChanged: (Boolean) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activityRef: WeakReference<Context>? = null
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var isReleased = false

    private var wakeModeActive = false
    private var pushToTalkActive = false
    private var awaitCommandAfterWake = false
    private var isSpeaking = false
    private var isForeground = false
    private var hasMicPermission = false
    private var currentSettings = JarvisSettings()
    private var consecutiveErrors = 0
    private var lastRmsUpdateMs = 0L
    private var lastRmsValue = -1f

    private val restartRunnable = Runnable {
        if (!isReleased && shouldListenInBackground()) {
            startInternalRecognizer()
        }
    }

    private val pendingStartRunnable = Runnable {
        if (!isReleased && isForeground && hasMicPermission && (pushToTalkActive || wakeModeActive)) {
            createAndStartRecognizer()
        }
    }

    init {
        initTts()
    }

    fun attachActivityContext(activity: Context?) {
        activityRef = activity?.let { WeakReference(it) }
    }

    private fun resolveRecognizerContext(): Context {
        return activityRef?.get() ?: context.applicationContext
    }

    private fun initTts() {
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (isReleased) return@TextToSpeech
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    applyVoicePreferences()
                    runCatching {
                        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {
                                mainHandler.post {
                                    if (isReleased) return@post
                                    isSpeaking = true
                                    stopRecognizerSafely()
                                    onSpeakingStateChanged(true)
                                }
                            }

                            override fun onDone(utteranceId: String?) {
                                mainHandler.post {
                                    if (isReleased) return@post
                                    isSpeaking = false
                                    onSpeakingStateChanged(false)
                                    if (awaitCommandAfterWake && isForeground && hasMicPermission) {
                                        awaitCommandAfterWake = false
                                        pushToTalkActive = true
                                        startInternalRecognizer()
                                    } else {
                                        scheduleWakeRestartIfNeeded(BASE_RESTART_DELAY_MS)
                                    }
                                }
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                mainHandler.post {
                                    if (isReleased) return@post
                                    isSpeaking = false
                                    onSpeakingStateChanged(false)
                                    scheduleWakeRestartIfNeeded(BASE_RESTART_DELAY_MS)
                                }
                            }
                        })
                    }
                } else {
                    Log.w(TAG, "TextToSpeech initialization failed with status $status")
                }
            }
        }.onFailure {
            Log.e(TAG, "Unable to initialize TTS", it)
        }
    }

    fun updateSettings(settings: JarvisSettings, micGranted: Boolean, allowAutoStart: Boolean = false) {
        val prevWake = wakeModeActive
        currentSettings = settings
        hasMicPermission = micGranted
        wakeModeActive = settings.wakeWordEnabled
        if (ttsReady) applyVoicePreferences()
        if (wakeModeActive && !prevWake && allowAutoStart && isForeground && hasMicPermission && !isSpeaking && !pushToTalkActive) {
            consecutiveErrors = 0
            startInternalRecognizer()
        } else if (!wakeModeActive && prevWake && !pushToTalkActive) {
            mainHandler.removeCallbacks(restartRunnable)
            mainHandler.removeCallbacks(pendingStartRunnable)
            stopRecognizerSafely()
            onListeningStateChanged(false, false)
        }
    }

    fun pauseAllListening() {
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.removeCallbacks(pendingStartRunnable)
        wakeModeActive = false
        pushToTalkActive = false
        awaitCommandAfterWake = false
        stopRecognizerSafely()
        onListeningStateChanged(false, false)
    }

    fun onForegroundChanged(foreground: Boolean, micGranted: Boolean) {
        isForeground = foreground
        hasMicPermission = micGranted
        if (foreground) {
            // Only resume in-app wake listening if the user actively enabled it this session.
            if (wakeModeActive && hasMicPermission && !isSpeaking && !pushToTalkActive && consecutiveErrors < MAX_CONSECUTIVE_ERRORS) {
                scheduleWakeRestartIfNeeded(BASE_RESTART_DELAY_MS)
            }
        } else {
            mainHandler.removeCallbacks(restartRunnable)
            mainHandler.removeCallbacks(pendingStartRunnable)
            pushToTalkActive = false
            awaitCommandAfterWake = false
            stopRecognizerSafely()
            onListeningStateChanged(false, false)
        }
    }

    fun togglePushToTalk(micGranted: Boolean) {
        hasMicPermission = micGranted
        if (!micGranted) {
            onError("Microphone permission is required for voice commands.")
            return
        }
        if (isSpeaking) {
            stopSpeaking()
        }
        if (pushToTalkActive) {
            pushToTalkActive = false
            mainHandler.removeCallbacks(pendingStartRunnable)
            stopRecognizerSafely()
            onListeningStateChanged(false, wakeModeActive)
            scheduleWakeRestartIfNeeded(BASE_RESTART_DELAY_MS)
        } else {
            consecutiveErrors = 0
            mainHandler.removeCallbacks(restartRunnable)
            pushToTalkActive = true
            startInternalRecognizer()
        }
    }

    fun speak(text: String, followUpListen: Boolean = false) {
        if (!ttsReady || isReleased) return
        val clean = text
            .replace(Regex("[*_`#]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.isEmpty()) return
        awaitCommandAfterWake = followUpListen && hasMicPermission
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.removeCallbacks(pendingStartRunnable)
        stopRecognizerSafely()
        runCatching {
            tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
        }
    }

    fun stopSpeaking() {
        awaitCommandAfterWake = false
        runCatching { tts?.stop() }
        isSpeaking = false
        onSpeakingStateChanged(false)
        scheduleWakeRestartIfNeeded(BASE_RESTART_DELAY_MS)
    }

    private fun applyVoicePreferences() {
        runCatching {
            val engine = tts ?: return
            val desiredLocale = if (currentSettings.preferBritishVoice) Locale.UK else Locale.US
            val result = engine.setLanguage(desiredLocale)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.getDefault())
            }
            if (currentSettings.preferBritishVoice) {
                val ukMale = runCatching {
                    engine.voices?.firstOrNull { voice ->
                        voice.locale.language == "en" &&
                            voice.locale.country == "GB" &&
                            (voice.name.contains("male", true) || voice.name.contains("gbd", true) || voice.name.contains("rjs", true))
                    } ?: engine.voices?.firstOrNull { it.locale.language == "en" && it.locale.country == "GB" }
                }.getOrNull()
                if (ukMale != null) {
                    engine.voice = ukMale
                }
            }
            engine.setSpeechRate(currentSettings.speechRate.coerceIn(0.6f, 1.8f))
            engine.setPitch(currentSettings.speechPitch.coerceIn(0.6f, 1.5f))
        }
    }

    private fun shouldListenInBackground(): Boolean =
        !isReleased && isForeground && hasMicPermission && wakeModeActive && !isSpeaking && !pushToTalkActive &&
            consecutiveErrors < MAX_CONSECUTIVE_ERRORS

    private fun scheduleWakeRestartIfNeeded(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        if (shouldListenInBackground()) {
            val safeDelay = delayMs.coerceAtLeast(BASE_RESTART_DELAY_MS)
            onListeningStateChanged(false, true)
            mainHandler.postDelayed(restartRunnable, safeDelay)
        } else if (!pushToTalkActive) {
            onListeningStateChanged(false, false)
        }
    }

    private fun nextBackoffDelayMs(error: Int): Long {
        consecutiveErrors = (consecutiveErrors + 1).coerceAtMost(6)
        val base = if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 2_500L else BASE_RESTART_DELAY_MS
        return (base * (1L shl (consecutiveErrors - 1))).coerceAtMost(MAX_BACKOFF_DELAY_MS)
    }

    private fun isFatalSpeechError(error: Int): Boolean {
        return error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ||
            error == SpeechRecognizer.ERROR_AUDIO ||
            error == ERROR_SERVER_DISCONNECTED ||
            error == ERROR_LANGUAGE_NOT_SUPPORTED ||
            error == ERROR_LANGUAGE_UNAVAILABLE
    }

    private fun startInternalRecognizer() {
        mainHandler.post {
            if (isReleased) return@post
            val ctx = resolveRecognizerContext()
            val available = runCatching { SpeechRecognizer.isRecognitionAvailable(ctx) }.getOrDefault(false)
            if (!available) {
                pushToTalkActive = false
                wakeModeActive = false
                onListeningStateChanged(false, false)
                onError("Speech recognition service is unavailable on this device. Please use text input.")
                return@post
            }
            // Destroy any prior recognizer and wait briefly so Android's speech service binder resets cleanly.
            mainHandler.removeCallbacks(pendingStartRunnable)
            val hadExisting = recognizer != null
            stopRecognizerSafely()
            if (hadExisting) {
                mainHandler.postDelayed(pendingStartRunnable, RECREATE_DELAY_MS)
            } else {
                createAndStartRecognizer()
            }
        }
    }

    private fun createAndStartRecognizer() {
        if (isReleased || (!pushToTalkActive && !wakeModeActive)) return
        val ctx = resolveRecognizerContext()
        try {
            val sr = SpeechRecognizer.createSpeechRecognizer(ctx)
            sr.setRecognitionListener(listener)
            recognizer = sr

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
            }
            onListeningStateChanged(pushToTalkActive, !pushToTalkActive && wakeModeActive)
            sr.startListening(intent)
        } catch (t: Throwable) {
            CrashReporter.recordNonFatal(context, "VoiceController.startListening", t)
            pushToTalkActive = false
            stopRecognizerSafely()
            consecutiveErrors = MAX_CONSECUTIVE_ERRORS
            wakeModeActive = false
            onListeningStateChanged(false, false)
            onError("Voice listener error: ${t.localizedMessage ?: "Speech service failed"}. Please use text input.")
        }
    }

    private fun stopRecognizerSafely() {
        val sr = recognizer
        recognizer = null
        if (sr != null) {
            runCatching { sr.stopListening() }
            runCatching { sr.cancel() }
            runCatching { sr.destroy() }
        }
        emitRmsThrottled(0f, force = true)
    }

    private fun emitRmsThrottled(value: Float, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (force || (now - lastRmsUpdateMs >= RMS_THROTTLE_MS && kotlin.math.abs(value - lastRmsValue) >= 0.08f)) {
            lastRmsUpdateMs = now
            lastRmsValue = value
            runCatching { onRmsChanged(value) }
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            runCatching {
                onListeningStateChanged(pushToTalkActive, !pushToTalkActive && wakeModeActive)
            }
        }

        override fun onBeginningOfSpeech() {}

        override fun onRmsChanged(rmsdB: Float) {
            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            emitRmsThrottled(normalized)
        }

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            emitRmsThrottled(0f, force = true)
        }

        override fun onError(error: Int) {
            runCatching {
                emitRmsThrottled(0f, force = true)
                val wasPtt = pushToTalkActive
                pushToTalkActive = false
                val fatal = isFatalSpeechError(error)
                val silentErrors = setOf(
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                    SpeechRecognizer.ERROR_CLIENT,
                )
                if (fatal) {
                    consecutiveErrors = MAX_CONSECUTIVE_ERRORS
                    wakeModeActive = false
                    stopRecognizerSafely()
                    onListeningStateChanged(false, false)
                    onError(humanizeError(error))
                    return@runCatching
                }
                if (wasPtt && error !in silentErrors) {
                    onError(humanizeError(error))
                }
                val nextDelay = nextBackoffDelayMs(error)
                if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
                    wakeModeActive = false
                    stopRecognizerSafely()
                    onListeningStateChanged(false, false)
                    onError("Wake word paused after repeated speech errors. Tap the mic to retry.")
                } else {
                    scheduleWakeRestartIfNeeded(nextDelay)
                }
            }.onFailure {
                CrashReporter.recordNonFatal(context, "VoiceController.onError", it)
            }
        }

        override fun onResults(results: Bundle?) {
            runCatching {
                consecutiveErrors = 0
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = matches?.firstOrNull()?.trim().orEmpty()
                val wasPtt = pushToTalkActive
                pushToTalkActive = false
                onPartialTranscript("")
                emitRmsThrottled(0f, force = true)

                if (text.isNotEmpty()) {
                    if (wasPtt) {
                        onCommandRecognized(text)
                    } else if (wakeModeActive) {
                        handleWakeUtterance(text)
                    }
                }
                scheduleWakeRestartIfNeeded(BASE_RESTART_DELAY_MS)
            }.onFailure {
                CrashReporter.recordNonFatal(context, "VoiceController.onResults", it)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            runCatching {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (partial.isNotEmpty()) {
                    if (pushToTalkActive) {
                        onPartialTranscript(partial)
                    } else if (wakeModeActive && containsWakeWord(partial)) {
                        onPartialTranscript(partial)
                    }
                }
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun humanizeError(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error. Check if another app is using the microphone."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Voice network error."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy. Wait a moment and retry."
        ERROR_SERVER_DISCONNECTED -> "Speech service disconnected. Please retry."
        ERROR_LANGUAGE_NOT_SUPPORTED, ERROR_LANGUAGE_UNAVAILABLE -> "Device speech language pack is unavailable."
        else -> "Could not recognize speech (code $error)."
    }

    private fun containsWakeWord(text: String): Boolean {
        val low = text.lowercase(Locale.ROOT)
        return low.contains("hey jarvis") || low.startsWith("jarvis")
    }

    private fun handleWakeUtterance(raw: String) {
        val low = raw.lowercase(Locale.ROOT)
        val marker = when {
            low.contains("hey jarvis") -> "hey jarvis"
            low.startsWith("jarvis") -> "jarvis"
            else -> return
        }
        val idx = low.indexOf(marker)
        val command = raw.substring(idx + marker.length)
            .trimStart(',', ' ', '.', '!', ':')
            .trim()
        if (command.isNotEmpty()) {
            onCommandRecognized(command)
        } else {
            onWakeWordOnly()
        }
    }

    fun release() {
        isReleased = true
        mainHandler.removeCallbacksAndMessages(null)
        wakeModeActive = false
        pushToTalkActive = false
        stopRecognizerSafely()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        activityRef?.clear()
        activityRef = null
    }

    private companion object {
        const val TAG = "VoiceController"
        const val BASE_RESTART_DELAY_MS = 1_500L
        const val MAX_BACKOFF_DELAY_MS = 15_000L
        const val RECREATE_DELAY_MS = 250L
        const val RMS_THROTTLE_MS = 60L
        const val MAX_CONSECUTIVE_ERRORS = 3
        const val ERROR_SERVER_DISCONNECTED = 11
        const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        const val ERROR_LANGUAGE_UNAVAILABLE = 13
    }
}
