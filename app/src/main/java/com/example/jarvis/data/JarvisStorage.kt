package com.example.jarvis.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class JarvisStorage(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSettings(): JarvisSettings {
        return JarvisSettings(
            wakeWordEnabled = prefs.getBoolean(KEY_WAKE_WORD, false),
            backgroundListeningEnabled = prefs.getBoolean(KEY_BG_LISTEN, false),
            screenControlEnabled = prefs.getBoolean(KEY_SCREEN_CONTROL, true),
            autoSpeakEnabled = prefs.getBoolean(KEY_AUTO_SPEAK, true),
            confirmSensitiveActions = prefs.getBoolean(KEY_CONFIRM_SENSITIVE, true),
            preferBritishVoice = prefs.getBoolean(KEY_BRITISH_VOICE, true),
            speechRate = prefs.getFloat(KEY_SPEECH_RATE, 1.02f),
            speechPitch = prefs.getFloat(KEY_SPEECH_PITCH, 0.92f),
            onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING_DONE, false),
        )
    }

    fun saveSettings(settings: JarvisSettings) {
        prefs.edit()
            .putBoolean(KEY_WAKE_WORD, settings.wakeWordEnabled)
            .putBoolean(KEY_BG_LISTEN, settings.backgroundListeningEnabled)
            .putBoolean(KEY_SCREEN_CONTROL, settings.screenControlEnabled)
            .putBoolean(KEY_AUTO_SPEAK, settings.autoSpeakEnabled)
            .putBoolean(KEY_CONFIRM_SENSITIVE, settings.confirmSensitiveActions)
            .putBoolean(KEY_BRITISH_VOICE, settings.preferBritishVoice)
            .putFloat(KEY_SPEECH_RATE, settings.speechRate)
            .putFloat(KEY_SPEECH_PITCH, settings.speechPitch)
            .putBoolean(KEY_ONBOARDING_DONE, settings.onboardingCompleted)
            .apply()
    }

    fun loadNotes(): List<JarvisNote> {
        val raw = prefs.getString(KEY_NOTES, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                JarvisNote(
                    id = obj.getString("id"),
                    content = obj.getString("content"),
                    createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveNotes(notes: List<JarvisNote>) {
        val arr = JSONArray()
        notes.forEach { note ->
            arr.put(
                JSONObject().apply {
                    put("id", note.id)
                    put("content", note.content)
                    put("createdAtMs", note.createdAtMs)
                }
            )
        }
        prefs.edit().putString(KEY_NOTES, arr.toString()).apply()
    }

    fun loadCustomTools(): List<CustomTool> {
        val raw = prefs.getString(KEY_CUSTOM_TOOLS, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                CustomTool(
                    id = obj.getString("id"),
                    name = obj.getString("name"),
                    description = obj.optString("description", ""),
                    parametersHint = obj.optString("parametersHint", ""),
                    code = obj.getString("code"),
                    enabled = obj.optBoolean("enabled", true),
                    createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveCustomTools(tools: List<CustomTool>) {
        val arr = JSONArray()
        tools.forEach { tool ->
            arr.put(
                JSONObject().apply {
                    put("id", tool.id)
                    put("name", tool.name)
                    put("description", tool.description)
                    put("parametersHint", tool.parametersHint)
                    put("code", tool.code)
                    put("enabled", tool.enabled)
                    put("createdAtMs", tool.createdAtMs)
                }
            )
        }
        prefs.edit().putString(KEY_CUSTOM_TOOLS, arr.toString()).apply()
    }

    fun loadReminders(): List<JarvisReminder> {
        val raw = prefs.getString(KEY_REMINDERS, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                JarvisReminder(
                    id = obj.getString("id"),
                    label = obj.getString("label"),
                    triggerAtMs = obj.getLong("triggerAtMs"),
                    isFired = obj.optBoolean("isFired", false),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveReminders(reminders: List<JarvisReminder>) {
        val arr = JSONArray()
        reminders.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("label", r.label)
                    put("triggerAtMs", r.triggerAtMs)
                    put("isFired", r.isFired)
                }
            )
        }
        prefs.edit().putString(KEY_REMINDERS, arr.toString()).apply()
    }

    fun loadChatHistory(): List<ChatMessage> {
        val raw = prefs.getString(KEY_CHAT_HISTORY, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                val role = runCatching {
                    ChatRole.valueOf(obj.optString("role", "JARVIS"))
                }.getOrDefault(ChatRole.JARVIS)
                ChatMessage(
                    id = obj.getString("id"),
                    role = role,
                    text = obj.getString("text"),
                    timestampMs = obj.optLong("timestampMs", System.currentTimeMillis()),
                    toolBadge = obj.optString("toolBadge", "").ifBlank { null },
                    isError = obj.optBoolean("isError", false),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveChatHistory(messages: List<ChatMessage>) {
        val arr = JSONArray()
        messages.takeLast(80).forEach { msg ->
            arr.put(
                JSONObject().apply {
                    put("id", msg.id)
                    put("role", msg.role.name)
                    put("text", msg.text)
                    put("timestampMs", msg.timestampMs)
                    if (!msg.toolBadge.isNullOrBlank()) {
                        put("toolBadge", msg.toolBadge)
                    }
                    put("isError", msg.isError)
                }
            )
        }
        prefs.edit().putString(KEY_CHAT_HISTORY, arr.toString()).apply()
    }

    fun clearChatHistory() {
        prefs.edit().remove(KEY_CHAT_HISTORY).apply()
    }

    private companion object {
        const val PREFS_NAME = "jarvis_local_store"
        const val KEY_WAKE_WORD = "wake_word_enabled"
        const val KEY_BG_LISTEN = "background_listening_enabled"
        const val KEY_SCREEN_CONTROL = "screen_control_enabled"
        const val KEY_AUTO_SPEAK = "auto_speak_enabled"
        const val KEY_CONFIRM_SENSITIVE = "confirm_sensitive_actions"
        const val KEY_BRITISH_VOICE = "prefer_british_voice"
        const val KEY_SPEECH_RATE = "speech_rate"
        const val KEY_SPEECH_PITCH = "speech_pitch"
        const val KEY_ONBOARDING_DONE = "onboarding_completed"
        const val KEY_NOTES = "notes_json"
        const val KEY_CUSTOM_TOOLS = "custom_tools_json"
        const val KEY_REMINDERS = "reminders_json"
        const val KEY_CHAT_HISTORY = "chat_history_json"
    }
}
