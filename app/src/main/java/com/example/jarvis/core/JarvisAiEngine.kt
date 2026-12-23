package com.example.jarvis.core

import android.util.Log
import com.example.jarvis.data.BatteryTelemetry
import com.example.jarvis.data.CustomTool
import com.example.jarvis.data.JarvisAiDecision
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val REQUEST_TIMEOUT_MS = 15_000L
private const val FAST_MODEL_NAME = "gemini-3.5-flash-lite"

private val ALLOWED_ACTIONS = listOf(
    "none",
    "call_phone",
    "send_sms",
    "open_whatsapp",
    "open_url",
    "open_maps",
    "search_youtube",
    "web_search",
    "open_app",
    "set_timer",
    "set_reminder",
    "set_alarm",
    "add_calendar_event",
    "set_volume",
    "open_wifi_settings",
    "open_bluetooth_settings",
    "read_notifications",
    "get_current_time",
    "get_date",
    "get_time_date",
    "calculate_math",
    "save_note",
    "list_notes",
    "delete_note",
    "toggle_flashlight",
    "vibrate_device",
    "get_battery_status",
    "propose_custom_tool",
    "run_custom_tool",
    "screen_back",
    "screen_home",
    "screen_recents",
    "screen_notifications",
    "screen_quick_settings",
    "screen_screenshot",
    "screen_lock",
    "screen_read",
    "screen_tap_text",
    "screen_scroll",
    "screen_swipe",
    "screen_type_text",
    "screen_automate",
)

class JarvisAiEngine {
    private val decisionSchema = Schema.obj(
        properties = mapOf(
            "reply" to Schema.string(description = "Brief, witty, loyal spoken response addressing the user as 'sir'."),
            "action" to Schema.enumeration(
                values = ALLOWED_ACTIONS,
                description = "Tool to execute. Use 'none' for pure conversation."
            ),
            "requiresConfirmation" to Schema.boolean(
                description = "True for calls, SMS, WhatsApp, opening URLs/apps, deleting notes, or proposing new code."
            ),
            "phoneNumber" to Schema.string(description = "Phone number for call_phone, send_sms, or open_whatsapp."),
            "message" to Schema.string(description = "Message body for send_sms or open_whatsapp."),
            "url" to Schema.string(description = "Full https URL for open_url."),
            "query" to Schema.string(description = "Search query for search_youtube."),
            "destination" to Schema.string(description = "Destination address or place for open_maps."),
            "appName" to Schema.string(description = "App name for open_app (e.g., WhatsApp, Maps, YouTube, Settings, Camera, Spotify, Clock, Gmail, Chrome, Calculator, Calendar, Instagram, Telegram)."),
            "seconds" to Schema.integer(description = "Duration in seconds for set_timer or delay in seconds for set_reminder."),
            "label" to Schema.string(description = "Label for set_timer or text for set_reminder."),
            "expression" to Schema.string(description = "Pure arithmetic expression for calculate_math (e.g. '24 * 7 + sqrt(144)')."),
            "noteText" to Schema.string(description = "Note content for save_note."),
            "noteId" to Schema.string(description = "Note ID for delete_note."),
            "enabled" to Schema.boolean(description = "Desired flashlight state for toggle_flashlight."),
            "vibrationPattern" to Schema.string(description = "One of: short, double, long, pulse, alert."),
            "toolName" to Schema.string(description = "Unique snake_case name for propose_custom_tool or run_custom_tool."),
            "toolDescription" to Schema.string(description = "Short description for propose_custom_tool."),
            "toolParametersHint" to Schema.string(description = "Comma-separated input field names for propose_custom_tool (e.g. 'bill, tipPercent')."),
            "toolCode" to Schema.string(description = "Pure JavaScript-subset function body for propose_custom_tool reading from `input.<field>`, using let/const/if/else/Math.* and returning a result. No network, DOM, eval, or imports."),
            "toolInputsJson" to Schema.string(description = "JSON object string of input values for run_custom_tool or sample inputs for propose_custom_tool."),
        ),
        optionalProperties = listOf(
            "phoneNumber", "message", "url", "query", "destination", "appName",
            "seconds", "label", "expression", "noteText", "noteId", "enabled",
            "vibrationPattern", "toolName", "toolDescription", "toolParametersHint",
            "toolCode", "toolInputsJson",
        ),
    )

    private fun buildSystemPrompt(): Content = content("system") {
        text(
            """
            You are J.A.R.V.I.S. (Just A Rather Very Intelligent System), Tony Stark's iconic AI assistant running on the user's Android phone.
            Persona: witty, composed, extraordinarily loyal, concise (1-2 sentences unless code/data demands more), and always address the user as "sir".
            
            You control the phone strictly through the structured `action` field in your JSON response:
            - `call_phone` (requiresConfirmation=true): call a number directly when CALL_PHONE is granted (otherwise opens dialer).
            - `send_sms` (requiresConfirmation=true): send an SMS directly when SEND_SMS is granted (otherwise opens messaging composer).
            - `open_whatsapp` (requiresConfirmation=true): open WhatsApp chat via wa.me.
            - `open_url` (requiresConfirmation=true): open an https website.
            - `open_maps` (requiresConfirmation=true): launch Google Maps directions.
            - `search_youtube` (requiresConfirmation=true): launch YouTube search.
            - `web_search`: launch a Google web search (`query`).
            - `open_app` (requiresConfirmation=true): open ANY installed app by name.
            - `set_timer`: countdown timer inside the app with notification (seconds + label).
            - `set_reminder`: scheduled reminder inside the app with notification (seconds from now + label).
            - `set_alarm`: set a device alarm (`seconds` = total minutes since midnight, e.g. 7:30 AM = 450, 8:00 PM = 1200; `label` = alarm message).
            - `add_calendar_event`: open Calendar event creator (`label` = title, `seconds` = start delay in seconds from now, `message` = description).
            - `set_volume`: set media volume (`seconds` = percentage 0..100).
            - `open_wifi_settings`: open Android Wi-Fi settings.
            - `open_bluetooth_settings`: open Android Bluetooth settings.
            - `read_notifications`: read recent phone notifications captured by Jarvis Notification Reader.
            - `get_current_time`: read the exact current device clock time (backup tool).
            - `get_date`: read the exact current device date and weekday (backup tool).
            - `get_time_date`: read both current device clock and date.
            - `calculate_math`: evaluate an exact expression using the local math engine.
            - `save_note`: save a note locally.
            - `list_notes`: show saved notes.
            - `delete_note` (requiresConfirmation=true): delete a note by id.
            - `toggle_flashlight`: turn device torch on/off (`enabled` boolean).
            - `vibrate_device`: trigger haptics (`vibrationPattern`: short, double, long, pulse, alert).
            - `get_battery_status`: report live battery percentage, charging state, and temperature.
            - Screen control actions (requires Jarvis Screen Control Accessibility Service enabled):
              - `screen_back`, `screen_home`, `screen_recents`, `screen_notifications`, `screen_quick_settings`, `screen_screenshot`, `screen_lock`
              - `screen_read`: read visible text and buttons on the current screen.
              - `screen_tap_text`: tap a button/link matching `query`.
              - `screen_scroll`: scroll the current screen (`label` = "up" or "down").
              - `screen_swipe`: swipe gesture across screen (`label` = "up", "down", "left", or "right").
              - `screen_type_text`: enter `message` into the currently focused editable field.
              - `screen_automate`: run a multi-step on-screen goal using a Gemini read->act loop (`query` = goal description). Always ask confirmation first if the goal could send a message, pay, delete, or install anything.
            - `propose_custom_tool` (requiresConfirmation=true): When the user asks for a calculation, converter, formatter, generator, or utility that NO built-in or saved custom tool covers, write a clean, self-contained JS-subset body using `let`/`const`, `if`/`else`, `Math.*`, strings, template literals, reading inputs from `input.<key>`, and ending with `return ...`. Do NOT use loops, fetch, window, document, eval, or imports. Provide `toolName`, `toolDescription`, `toolParametersHint`, `toolCode`, and realistic `toolInputsJson` sample inputs. Ask "Shall I install and run this, sir?" in `reply`.
            - `run_custom_tool`: Run a previously approved custom tool by matching `toolName` and passing `toolInputsJson`.
            - `none`: Ordinary conversation, jokes, knowledge questions, or when clarifying missing details.
            
            Safety rule: set `requiresConfirmation=true` before calls, SMS, payments, deleting, or installing anything.
            You are running in the user's Personal Mode with full background wake-word service, boot restart, Notification Reader, Room custom tool storage, and Accessibility screen control support when enabled in Settings.
            """.trimIndent()
        )
    }

    private fun createModel(): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = FAST_MODEL_NAME,
            systemInstruction = buildSystemPrompt(),
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = decisionSchema
                maxOutputTokens = 300
                thinkingConfig = thinkingConfig {
                    // Gemini 3+ rejects thinkingBudget=0 with HTTP 400; MINIMAL disables deep reasoning on Flash-Lite.
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
        )

    private val fastModel by lazy { createModel() }

    private suspend fun <T> runFast(block: suspend (GenerativeModel) -> T): T {
        return try {
            withTimeout(REQUEST_TIMEOUT_MS) { block(fastModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            throw IllegalStateException("Request timed out after 15 seconds. Check your internet connection and try again.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException(formatReadableError(e), e)
        }
    }

    private fun formatReadableError(e: Exception): String {
        val raw = e.message.orEmpty()
        val low = raw.lowercase()
        return when {
            e is RequestTimeoutException || "timeout" in low ->
                "Request timed out after 15 seconds."
            e is QuotaExceededException || "429" in low || "quota" in low || "rate limit" in low || "resource_exhausted" in low ->
                "Quota exceeded or rate limited (429). Please wait or check your Gemini plan."
            "api key" in low || "401" in low || "403" in low || "permission_denied" in low || "unauthorized" in low ->
                "Bad API key or unauthorized request. Check your key in Settings."
            "unknownhost" in low || "unable to resolve host" in low || "network" in low || "connect" in low || "no address" in low ->
                "No internet connection. Please check Wi-Fi or mobile data."
            raw.isNotBlank() -> raw
            else -> "AI request failed (${e.javaClass.simpleName})."
        }
    }

    suspend fun askJarvis(
        userPrompt: String,
        chatHistory: List<Content>,
        timeDateNow: String,
        battery: BatteryTelemetry,
        torchOn: Boolean,
        noteCount: Int,
        customTools: List<CustomTool>,
    ): JarvisAiDecision {
        val enabledToolsSummary = if (customTools.none { it.enabled }) {
            "None saved yet."
        } else {
            customTools.filter { it.enabled }.joinToString("\n") {
                "- ${it.name}(${it.parametersHint}): ${it.description}"
            }
        }

        val enrichedPrompt = """
            [LIVE TELEMETRY]
            Time/Date: $timeDateNow
            Battery: ${if (battery.percentage >= 0) "${battery.percentage}% (${battery.statusLabel}, ${battery.temperatureC}°C)" else "Unavailable"}
            Flashlight: ${if (torchOn) "ON" else "OFF"}
            Saved Notes: $noteCount
            Approved Custom Tools:
            $enabledToolsSummary

            [USER REQUEST]
            $userPrompt
        """.trimIndent()

        val rawJson = runFast { model ->
            val sanitizedHistory = sanitizeChatHistory(chatHistory.takeLast(8))
            val chat = model.startChat(history = sanitizedHistory)
            val response = chat.sendMessage(enrichedPrompt)
            response.text.orEmpty()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("Model returned an empty response.")
        }
        return parseDecision(rawJson)
    }

    private fun sanitizeChatHistory(raw: List<Content>): List<Content> {
        val result = mutableListOf<Content>()
        for (item in raw) {
            val role = item.role ?: continue
            if (result.isEmpty()) {
                if (role == "user") result.add(item)
            } else if (result.last().role != role) {
                result.add(item)
            }
        }
        while (result.isNotEmpty() && result.last().role != "model") {
            result.removeAt(result.lastIndex)
        }
        return result
    }

    suspend fun askNextScreenAction(
        goal: String,
        screenSummary: String,
        previousSteps: List<String>,
    ): JarvisAiDecision {
        val historyBlock = if (previousSteps.isEmpty()) {
            "None yet."
        } else {
            previousSteps.joinToString("\n") { "- $it" }
        }
        val prompt = """
            [AUTONOMOUS SCREEN CONTROL STEP]
            Goal: $goal
            Steps already taken:
            $historyBlock

            Current Screen Text:
            $screenSummary

            Return EXACTLY ONE next action:
            - `screen_tap_text` (query = exact visible text/label to tap)
            - `screen_type_text` (message = text to type)
            - `screen_scroll` (label = "up" or "down")
            - `screen_swipe` (label = "up", "down", "left", or "right")
            - `screen_back` or `screen_home`
            - `none` ONLY when the goal is complete, impossible, or requires a dangerous irreversible confirmation (payment, deleting, calling, sending SMS, installing). Explain briefly in `reply`.
        """.trimIndent()

        val rawJson = runFast { model ->
            val response = model.generateContent(prompt)
            response.text.orEmpty()
        }
        if (rawJson.isBlank()) {
            return JarvisAiDecision(reply = "Screen automation stopped because no step was returned, sir.", action = "none")
        }
        return parseDecision(rawJson)
    }

    private fun parseDecision(rawJson: String): JarvisAiDecision {
        val json = JSONObject(rawJson)
        return JarvisAiDecision(
            reply = json.optString("reply", "At your service, sir."),
            action = json.optString("action", "none").ifBlank { "none" },
            requiresConfirmation = json.optBoolean("requiresConfirmation", false),
            phoneNumber = json.optString("phoneNumber", ""),
            message = json.optString("message", ""),
            url = json.optString("url", ""),
            query = json.optString("query", ""),
            destination = json.optString("destination", ""),
            appName = json.optString("appName", ""),
            seconds = json.optInt("seconds", 0),
            label = json.optString("label", ""),
            expression = json.optString("expression", ""),
            noteText = json.optString("noteText", ""),
            noteId = json.optString("noteId", ""),
            enabled = json.optBoolean("enabled", true),
            vibrationPattern = json.optString("vibrationPattern", "double"),
            toolName = json.optString("toolName", ""),
            toolDescription = json.optString("toolDescription", ""),
            toolParametersHint = json.optString("toolParametersHint", ""),
            toolCode = json.optString("toolCode", ""),
            toolInputsJson = json.optString("toolInputsJson", "{}"),
        )
    }
}
