package com.example.jarvis.data

enum class OrbMode {
    IDLE,
    WAKE_STANDBY,
    LISTENING,
    THINKING,
    SPEAKING,
    CONFIRM,
    ERROR,
}

enum class ChatRole {
    USER,
    JARVIS,
    SYSTEM,
}

enum class MainTab {
    COMMAND,
    SYSTEMS,
    SETTINGS,
}

enum class SystemsSubTab {
    NOTES,
    TIMERS,
    TOOLS,
}

enum class PendingActionStatus {
    PENDING,
    APPROVED,
    CANCELLED,
}

data class PendingAction(
    val id: String,
    val toolName: String,
    val summary: String,
    val detail: String,
    val phoneNumber: String = "",
    val message: String = "",
    val url: String = "",
    val query: String = "",
    val appName: String = "",
    val noteId: String = "",
    val status: PendingActionStatus = PendingActionStatus.PENDING,
)

data class ProposedCustomTool(
    val id: String,
    val name: String,
    val description: String,
    val parametersHint: String,
    val code: String,
    val sampleInputJson: String = "{}",
    val status: PendingActionStatus = PendingActionStatus.PENDING,
)

data class ChatMessage(
    val id: String,
    val role: ChatRole,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val toolBadge: String? = null,
    val pendingAction: PendingAction? = null,
    val proposedTool: ProposedCustomTool? = null,
    val isError: Boolean = false,
)

data class CustomTool(
    val id: String,
    val name: String,
    val description: String,
    val parametersHint: String,
    val code: String,
    val enabled: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class JarvisNote(
    val id: String,
    val content: String,
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class JarvisTimer(
    val id: String,
    val label: String,
    val totalSeconds: Int,
    val endTimeMs: Long,
    val isCompleted: Boolean = false,
)

data class JarvisReminder(
    val id: String,
    val label: String,
    val triggerAtMs: Long,
    val isFired: Boolean = false,
)

data class JarvisSettings(
    val wakeWordEnabled: Boolean = false,
    val backgroundListeningEnabled: Boolean = false,
    val screenControlEnabled: Boolean = true,
    val autoSpeakEnabled: Boolean = true,
    val confirmSensitiveActions: Boolean = true,
    val preferBritishVoice: Boolean = true,
    val speechRate: Float = 1.02f,
    val speechPitch: Float = 0.92f,
    val onboardingCompleted: Boolean = false,
)

data class BatteryTelemetry(
    val percentage: Int = -1,
    val isCharging: Boolean = false,
    val temperatureC: Float = 0f,
    val statusLabel: String = "Unknown",
    val pluggedLabel: String = "Battery",
)

data class JarvisAiDecision(
    val reply: String,
    val action: String = "none",
    val requiresConfirmation: Boolean = false,
    val phoneNumber: String = "",
    val message: String = "",
    val url: String = "",
    val query: String = "",
    val destination: String = "",
    val appName: String = "",
    val seconds: Int = 0,
    val label: String = "",
    val expression: String = "",
    val noteText: String = "",
    val noteId: String = "",
    val enabled: Boolean = true,
    val vibrationPattern: String = "double",
    val toolName: String = "",
    val toolDescription: String = "",
    val toolParametersHint: String = "",
    val toolCode: String = "",
    val toolInputsJson: String = "{}",
)
