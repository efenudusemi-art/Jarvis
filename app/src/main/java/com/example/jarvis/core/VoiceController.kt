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
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private var wakeModeActive = false
    private var pushToTalkActive = false
    private var awaitCommandAfterWake = false
    private var isSpeaking = false
    private var isForeground = false
    private var hasMicPermission = false
    private var currentSettings = JarvisSettings()
    private var consecutiveErrors = 0

    private val restartRunnable = Runnable {
        if (shouldListenInBackground()) {
            startInternalRecognizer()
        }
    }

    init {
        initTts()
    }

    private fun initTts() {
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    applyVoicePreferences()
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            mainHandler.post {
                                isSpeaking = true
                                stopRecognizerSafely()
                                onSpeakingStateChanged(true)
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            mainHandler.post {
                                isSpeaking = false
                                onSpeakingStateChanged(false)
                                if (awaitCommandAfterWake && isForeground && hasMicPermission) {
                                    awaitCommandAfterWake = false
                                    pushToTalkActive = true
                                    startInternalRecognizer()
                                } else {
                                    scheduleWakeRestartIfNeeded(280L)
                                }
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            mainHandler.post {
                                isSpeaking = false
                                onSpeakingStateChanged(false)
                                scheduleWakeRestartIfNeeded(400L)
                            }
                        }
                    })
                } else {
                    Log.w(TAG, "TextToSpeech initialization failed with status $status")
                }
            }
        }.onFailure {
            Log.e(TAG, "Unable to initialize TTS", it)
        }
    }

    fun updateSettings(settings: JarvisSettings, micGranted: Boolean) {
        val prevWake = wakeModeActive
        currentSettings = settings
        hasMicPermission = micGranted
        wakeModeActive = settings.wakeWordEnabled
        if (ttsReady) applyVoicePreferences()
        if (wakeModeActive && !prevWake && isForeground && hasMicPermission && !isSpeaking && !pushToTalkActive) {
            startInternalRecognizer()
        } else if (!wakeModeActive && prevWake && !pushToTalkActive) {
            stopRecognizerSafely()
            onListeningStateChanged(false, false)
        }
    }

    fun onForegroundChanged(foreground: Boolean, micGranted: Boolean) {
        isForeground = foreground
        hasMicPermission = micGranted
        if (foreground) {
            if (wakeModeActive && hasMicPermission && !isSpeaking && !pushToTalkActive) {
                scheduleWakeRestartIfNeeded(200L)
            }
        } else {
            mainHandler.removeCallbacks(restartRunnable)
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
            stopRecognizerSafely()
            onListeningStateChanged(false, wakeModeActive)
            scheduleWakeRestartIfNeeded(350L)
        } else {
            mainHandler.removeCallbacks(restartRunnable)
            pushToTalkActive = true
            startInternalRecognizer()
        }
    }

    fun speak(text: String, followUpListen: Boolean = false) {
        if (!ttsReady) return
        val clean = text
            .replace(Regex("[*_`#]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.isEmpty()) return
        awaitCommandAfterWake = followUpListen
        mainHandler.removeCallbacks(restartRunnable)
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
        scheduleWakeRestartIfNeeded(300L)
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
        isForeground && hasMicPermission && wakeModeActive && !isSpeaking && !pushToTalkActive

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
        consecutiveErrors = (consecutiveErrors + 1).coerceAtMost(5)
        val base = if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 2_500L else BASE_RESTART_DELAY_MS
        return (base * (1L shl (consecutiveErrors - 1))).coerceAtMost(MAX_BACKOFF_DELAY_MS)
    }

    private fun startInternalRecognizer() {
        mainHandler.post {
            val available = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
            if (!available) {
                pushToTalkActive = false
                onListeningStateChanged(false, false)
                onError("Speech recognition service is unavailable on this device. Please use text input.")
                return@post
            }
            try {
                stopRecognizerSafely()
                recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(listener)
                }
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, !pushToTalkActive && wakeModeActive)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
                }
                onListeningStateChanged(pushToTalkActive, !pushToTalkActive && wakeModeActive)
                recognizer?.startListening(intent)
            } catch (e: Exception) {
                pushToTalkActive = false
                onListeningStateChanged(false, wakeModeActive)
                onError(e.localizedMessage ?: "Unable to start microphone listener.")
                scheduleWakeRestartIfNeeded(nextBackoffDelayMs(SpeechRecognizer.ERROR_CLIENT))
            }
        }
    }

    private fun stopRecognizerSafely() {
        runCatching {
            recognizer?.stopListening()
            recognizer?.cancel()
            recognizer?.destroy()
        }
        recognizer = null
        onRmsChanged(0f)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            onListeningStateChanged(pushToTalkActive, !pushToTalkActive && wakeModeActive)
        }

        override fun onBeginningOfSpeech() {}

        override fun onRmsChanged(rmsdB: Float) {
            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            onRmsChanged(normalized)
        }

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            onRmsChanged(0f)
        }

        override fun onError(error: Int) {
            onRmsChanged(0f)
            val wasPtt = pushToTalkActive
            pushToTalkActive = false
            val silentErrors = setOf(
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                SpeechRecognizer.ERROR_CLIENT,
            )
            if (wasPtt && error !in silentErrors) {
                val msg = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Voice network error."
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy."
                    else -> "Could not recognize speech (code $error)."
                }
                onError(msg)
            }
            scheduleWakeRestartIfNeeded(nextBackoffDelayMs(error))
        }

        override fun onResults(results: Bundle?) {
            consecutiveErrors = 0
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val text = matches?.firstOrNull()?.trim().orEmpty()
            val wasPtt = pushToTalkActive
            pushToTalkActive = false
            onPartialTranscript("")
            onRmsChanged(0f)

            if (text.isNotEmpty()) {
                if (wasPtt) {
                    onCommandRecognized(text)
                } else if (wakeModeActive) {
                    handleWakeUtterance(text)
                }
            }
            scheduleWakeRestartIfNeeded(BASE_RESTART_DELAY_MS)
        }

        override fun onPartialResults(partialResults: Bundle?) {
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

        override fun onEvent(eventType: Int, params: Bundle?) {}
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
        mainHandler.removeCallbacksAndMessages(null)
        wakeModeActive = false
        pushToTalkActive = false
        stopRecognizerSafely()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
    }

    private companion object {
        const val TAG = "VoiceController"
        const val BASE_RESTART_DELAY_MS = 1_500L
        const val MAX_BACKOFF_DELAY_MS = 15_000L
    }
}
