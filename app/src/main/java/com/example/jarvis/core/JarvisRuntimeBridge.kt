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

data class CapturedNotification(
    val key: String,
    val appLabel: String,
    val packageName: String,
    val title: String,
    val text: String,
    val timestampMs: Long,
)

object JarvisRuntimeBridge {
    private val _accessibilityActive = MutableStateFlow(false)
    val accessibilityActive: StateFlow<Boolean> = _accessibilityActive.asStateFlow()

    private val _notificationListenerActive = MutableStateFlow(false)
    val notificationListenerActive: StateFlow<Boolean> = _notificationListenerActive.asStateFlow()

    private val _recentNotifications = MutableStateFlow<List<CapturedNotification>>(emptyList())
    val recentNotifications: StateFlow<List<CapturedNotification>> = _recentNotifications.asStateFlow()

    private val _backgroundServiceRunning = MutableStateFlow(false)
    val backgroundServiceRunning: StateFlow<Boolean> = _backgroundServiceRunning.asStateFlow()

    private val _backgroundStatusText = MutableStateFlow("Idle")
    val backgroundStatusText: StateFlow<String> = _backgroundStatusText.asStateFlow()

    private val _backgroundEvents = MutableSharedFlow<BackgroundEvent>(extraBufferCapacity = 8)
    val backgroundEvents: SharedFlow<BackgroundEvent> = _backgroundEvents.asSharedFlow()

    fun setAccessibilityActive(active: Boolean) {
        _accessibilityActive.value = active
    }

    fun setNotificationListenerActive(active: Boolean) {
        _notificationListenerActive.value = active
    }

    fun addNotification(item: CapturedNotification) {
        val current = _recentNotifications.value.filterNot { it.key == item.key }
        _recentNotifications.value = (listOf(item) + current).take(20)
    }

    fun removeNotification(key: String) {
        _recentNotifications.value = _recentNotifications.value.filterNot { it.key == key }
    }

    fun formatNotificationsSummary(maxItems: Int = 8): String {
        val items = _recentNotifications.value.take(maxItems)
        if (items.isEmpty()) {
            return if (_notificationListenerActive.value) {
                "You have no recent notifications right now, sir."
            } else {
                "Notification Reader access is not enabled yet. Enable Jarvis Notification Reader in Android Settings."
            }
        }
        return items.joinToString("\n") { n ->
            val body = n.text.ifBlank { "(no text)" }
            "• ${n.appLabel}: ${n.title} — $body"
        }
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
