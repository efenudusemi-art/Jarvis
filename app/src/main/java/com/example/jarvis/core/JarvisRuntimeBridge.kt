package com.example.jarvis.core

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

data class BackgroundEvent(
    val userText: String,
    val jarvisReply: String,
    val toolBadge: String? = null,
)

object JarvisRuntimeBridge {
    private val _accessibilityActive = MutableStateFlow(false)
    val accessibilityActive: StateFlow<Boolean> = _accessibilityActive.asStateFlow()

    private val _backgroundServiceRunning = MutableStateFlow(false)
    val backgroundServiceRunning: StateFlow<Boolean> = _backgroundServiceRunning.asStateFlow()

    private val _backgroundStatusText = MutableStateFlow("Idle")
    val backgroundStatusText: StateFlow<String> = _backgroundStatusText.asStateFlow()

    private val _backgroundEvents = MutableSharedFlow<BackgroundEvent>(extraBufferCapacity = 8)
    val backgroundEvents: SharedFlow<BackgroundEvent> = _backgroundEvents.asSharedFlow()

    fun setAccessibilityActive(active: Boolean) {
        _accessibilityActive.value = active
    }

    fun setBackgroundServiceRunning(running: Boolean, status: String = if (running) "Listening in background" else "Idle") {
        _backgroundServiceRunning.value = running
        _backgroundStatusText.value = status
    }

    fun updateBackgroundStatus(status: String) {
        _backgroundStatusText.value = status
    }

    fun emitBackgroundEvent(event: BackgroundEvent) {
        _backgroundEvents.tryEmit(event)
    }
}
