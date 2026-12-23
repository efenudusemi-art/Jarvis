package com.example.jarvis.core

import com.example.jarvis.data.BatteryTelemetry
import com.example.jarvis.data.CustomTool
import com.example.jarvis.data.JarvisAiDecision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

class GeminiRestClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun askJarvis(
        apiKey: String,
        modelId: String,
        userPrompt: String,
        historyPairs: List<Pair<String, String>>,
        timeDateNow: String,
        battery: BatteryTelemetry,
        torchOn: Boolean,
        noteCount: Int,
        customTools: List<CustomTool>,
    ): JarvisAiDecision = withContext(Dispatchers.IO) {
        val resolvedModel = modelId.trim().ifBlank { "gemini-3.5-flash-lite" }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/${resolvedModel}:generateContent?key=$apiKey"
        val contents = JSONArray()
        var expectUser = true
        historyPairs.takeLast(12).forEach { (role, text) ->
            val cleanRole = if (role == "model") "model" else "user"
            if ((expectUser && cleanRole == "user") || (!expectUser && cleanRole == "model")) {
                if (text.isNotBlank()) {
                    contents.put(
                        JSONObject().apply {
                            put("role", cleanRole)
                            put("parts", JSONArray().put(JSONObject().put("text", text)))
                        }
                    )
                    expectUser = !expectUser
                }
            }
        }
        // Must end with model turn before appending the new user turn.
        if (!expectUser && contents.length() > 0) {
            contents.remove(contents.length() - 1)
        }
        val telemetry = """
            [LIVE TELEMETRY]
            Time/Date: $timeDateNow
            Battery: ${if (battery.percentage >= 0) "${battery.percentage}% (${battery.statusLabel})" else "Unavailable"}
            Flashlight: ${if (torchOn) "ON" else "OFF"}
            Saved Notes: $noteCount
            [USER]
            $userPrompt
        """.trimIndent()
        contents.put(
            JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", telemetry)))
            }
        )

        val thinkingLevel = if (resolvedModel.contains("flash-lite", ignoreCase = true)) "MINIMAL" else "LOW"
        val payload = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put(
                    "text",
                    "You are J.A.R.V.I.S., Tony Stark's witty, brief, loyal AI phone assistant. Always address the user as 'sir'. Reply in 1-2 short sentences. Use function calling whenever a phone action or tool applies."
                )))
            })
            put("generationConfig", JSONObject().apply {
                put("maxOutputTokens", 300)
                // Gemini 3+ models reject thinkingBudget=0 with HTTP 400; use MINIMAL/LOW thinkingLevel.
                put("thinkingConfig", JSONObject().put("thinkingLevel", thinkingLevel))
            })
            put("tools", JSONArray().put(JSONObject().put("functionDeclarations", buildDeclarations(customTools))))
            put("contents", contents)
        }

        val req = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()

        try {
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val apiMsg = runCatching {
                        JSONObject(raw).optJSONObject("error")?.optString("message")
                    }.getOrNull().orEmpty()
                    val friendly = when (resp.code) {
                        400 -> if ("key" in apiMsg.lowercase()) "Bad API key (400): $apiMsg" else "Bad request (400): ${apiMsg.ifBlank { "Check model ID and parameters." }}"
                        401, 403 -> "Bad API key or unauthorized (${resp.code}): ${apiMsg.ifBlank { "Verify your Gemini key in Settings." }}"
                        404 -> "Model '$resolvedModel' not found (404). Try gemini-3.5-flash-lite."
                        429 -> "Quota exceeded / rate limit (429): ${apiMsg.ifBlank { "Wait a moment or check your billing quota." }}"
                        else -> "Gemini error (${resp.code}): ${apiMsg.ifBlank { resp.message }}"
                    }
                    throw IllegalStateException(friendly)
                }
                parseResponse(raw)
            }
        } catch (e: UnknownHostException) {
            throw IllegalStateException("No internet connection. Unable to reach Gemini API.", e)
        } catch (e: SocketTimeoutException) {
            throw IllegalStateException("Request timed out after 15 seconds. Check your internet connection.", e)
        }
    }

    private fun buildDeclarations(customTools: List<CustomTool>): JSONArray {
        val arr = JSONArray()
        fun addDecl(name: String, description: String, props: Map<String, Pair<String, String>> = emptyMap(), required: List<String> = emptyList()) {
            arr.put(JSONObject().apply {
                put("name", name)
                put("description", description)
                if (props.isNotEmpty()) {
                    put("parameters", JSONObject().apply {
                        put("type", "OBJECT")
                        put("properties", JSONObject().apply {
                            props.forEach { (k, v) ->
                                put(k, JSONObject().put("type", v.first).put("description", v.second))
                            }
                        })
                        if (required.isNotEmpty()) put("required", JSONArray(required))
                    })
                }
            })
        }

        addDecl("call_phone", "Call a phone number.", mapOf("phoneNumber" to ("STRING" to "Number to dial")), listOf("phoneNumber"))
        addDecl("send_sms", "Send an SMS message.", mapOf("phoneNumber" to ("STRING" to "Recipient number"), "message" to ("STRING" to "Text body")), listOf("phoneNumber", "message"))
        addDecl("open_whatsapp", "Open a WhatsApp chat.", mapOf("phoneNumber" to ("STRING" to "Phone number"), "message" to ("STRING" to "Message text")), listOf("message"))
        addDecl("open_url", "Open a website URL.", mapOf("url" to ("STRING" to "Full https URL")), listOf("url"))
        addDecl("open_maps", "Open Google Maps directions.", mapOf("destination" to ("STRING" to "Place or address")), listOf("destination"))
        addDecl("search_youtube", "Search YouTube.", mapOf("query" to ("STRING" to "Search query")), listOf("query"))
        addDecl("web_search", "Search Google in the browser.", mapOf("query" to ("STRING" to "Search query")), listOf("query"))
        addDecl("open_app", "Launch any installed app by name.", mapOf("appName" to ("STRING" to "App display name")), listOf("appName"))
        addDecl("set_timer", "Start a countdown timer.", mapOf("seconds" to ("INTEGER" to "Seconds"), "label" to ("STRING" to "Label")), listOf("seconds"))
        addDecl("set_reminder", "Schedule a reminder.", mapOf("seconds" to ("INTEGER" to "Delay in seconds"), "label" to ("STRING" to "Reminder text")), listOf("seconds", "label"))
        addDecl("set_alarm", "Set a device alarm. Pass seconds = total minutes since midnight (e.g. 7:30 AM = 450).", mapOf("seconds" to ("INTEGER" to "Minutes since midnight"), "label" to ("STRING" to "Alarm label")), listOf("seconds"))
        addDecl("add_calendar_event", "Create a calendar event.", mapOf("label" to ("STRING" to "Event title"), "seconds" to ("INTEGER" to "Start delay in seconds from now"), "message" to ("STRING" to "Description")), listOf("label"))
        addDecl("set_volume", "Set media volume percentage 0 to 100.", mapOf("seconds" to ("INTEGER" to "Volume percent 0-100")), listOf("seconds"))
        addDecl("open_wifi_settings", "Open Wi-Fi settings.")
        addDecl("open_bluetooth_settings", "Open Bluetooth settings.")
        addDecl("read_notifications", "Read recent phone notifications.")
        addDecl("get_current_time", "Get the current device clock time.")
        addDecl("get_date", "Get the current device date and weekday.")
        addDecl("get_time_date", "Get current time and date.")
        addDecl("calculate_math", "Evaluate a math expression.", mapOf("expression" to ("STRING" to "Math expression")), listOf("expression"))
        addDecl("save_note", "Save a note.", mapOf("noteText" to ("STRING" to "Note body")), listOf("noteText"))
        addDecl("list_notes", "List saved notes.")
        addDecl("delete_note", "Delete a note by id.", mapOf("noteId" to ("STRING" to "Note ID")), listOf("noteId"))
        addDecl("toggle_flashlight", "Turn flashlight on or off.", mapOf("enabled" to ("BOOLEAN" to "True for on")), listOf("enabled"))
        addDecl("vibrate_device", "Vibrate phone.", mapOf("vibrationPattern" to ("STRING" to "short, double, pulse, or alert")))
        addDecl("get_battery_status", "Read battery percentage and charging status.")
        addDecl("screen_back", "Press system Back button via Accessibility.")
        addDecl("screen_home", "Press system Home button via Accessibility.")
        addDecl("screen_recents", "Open Recents app switcher.")
        addDecl("screen_notifications", "Pull down notification shade.")
        addDecl("screen_quick_settings", "Open Quick Settings panel.")
        addDecl("screen_screenshot", "Capture a screenshot.")
        addDecl("screen_lock", "Lock the screen.")
        addDecl("screen_read", "Read visible text on current screen.")
        addDecl("screen_tap_text", "Tap a button or text on screen.", mapOf("query" to ("STRING" to "Visible label to tap")), listOf("query"))
        addDecl("screen_scroll", "Scroll screen up or down.", mapOf("label" to ("STRING" to "up or down")), listOf("label"))
        addDecl("screen_swipe", "Swipe screen up, down, left, or right.", mapOf("label" to ("STRING" to "up, down, left, or right")), listOf("label"))
        addDecl("screen_type_text", "Type text into the focused input field.", mapOf("message" to ("STRING" to "Text to type")), listOf("message"))
        addDecl("screen_automate", "Run a step-by-step Accessibility loop to complete a screen goal.", mapOf("query" to ("STRING" to "Goal to accomplish on screen")), listOf("query"))
        addDecl(
            "propose_custom_tool",
            "Draft a new sandboxed JS-subset tool when no built-in tool fits.",
            mapOf(
                "toolName" to ("STRING" to "snake_case name"),
                "toolDescription" to ("STRING" to "Short description"),
                "toolParametersHint" to ("STRING" to "Input parameter names"),
                "toolCode" to ("STRING" to "JS body reading input.<field> and returning result"),
                "toolInputsJson" to ("STRING" to "Sample input JSON"),
            ),
            listOf("toolName", "toolDescription", "toolCode"),
        )
        customTools.filter { it.enabled }.forEach { tool ->
            addDecl(
                "custom_${tool.name}",
                "${tool.description} (inputs: ${tool.parametersHint})",
                mapOf("toolInputsJson" to ("STRING" to "JSON object of input values")),
            )
        }
        return arr
    }

    private fun parseResponse(raw: String): JarvisAiDecision {
        val root = JSONObject(raw)
        val parts = root.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?: return JarvisAiDecision(reply = "I'm afraid I received an empty reply, sir.")

        var textReply = ""
        var fnCall: JSONObject? = null
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.has("functionCall")) fnCall = part.optJSONObject("functionCall")
            if (part.has("text")) textReply += part.optString("text")
        }

        if (fnCall == null) {
            return JarvisAiDecision(reply = textReply.trim().ifBlank { "At your service, sir." }, action = "none")
        }

        val name = fnCall.optString("name", "none")
        val args = fnCall.optJSONObject("args") ?: JSONObject()
        val isCustom = name.startsWith("custom_")
        val resolvedAction = if (isCustom) "run_custom_tool" else name
        val resolvedToolName = if (isCustom) name.removePrefix("custom_") else args.optString("toolName", "")
        val spoken = textReply.trim().ifBlank {
            when (resolvedAction) {
                "propose_custom_tool" -> "I've drafted a custom function, sir. Shall I approve and save it?"
                else -> "Executing ${resolvedAction.replace('_', ' ')}, sir."
            }
        }
        return JarvisAiDecision(
            reply = spoken,
            action = resolvedAction,
            requiresConfirmation = resolvedAction in setOf("call_phone", "send_sms", "open_whatsapp", "open_url", "open_maps", "search_youtube", "open_app", "delete_note", "propose_custom_tool"),
            phoneNumber = args.optString("phoneNumber", ""),
            message = args.optString("message", ""),
            url = args.optString("url", ""),
            query = args.optString("query", ""),
            destination = args.optString("destination", ""),
            appName = args.optString("appName", ""),
            seconds = args.optInt("seconds", 0),
            label = args.optString("label", ""),
            expression = args.optString("expression", ""),
            noteText = args.optString("noteText", ""),
            noteId = args.optString("noteId", ""),
            enabled = args.optBoolean("enabled", true),
            vibrationPattern = args.optString("vibrationPattern", "double"),
            toolName = resolvedToolName,
            toolDescription = args.optString("toolDescription", ""),
            toolParametersHint = args.optString("toolParametersHint", ""),
            toolCode = args.optString("toolCode", ""),
            toolInputsJson = args.optString("toolInputsJson", "{}"),
        )
    }

    suspend fun askNextScreenAction(
        apiKey: String,
        modelId: String,
        goal: String,
        screenSummary: String,
        previousSteps: List<String>,
    ): JarvisAiDecision = askJarvis(
        apiKey = apiKey,
        modelId = modelId,
        userPrompt = buildString {
            appendLine("[AUTONOMOUS SCREEN CONTROL STEP]")
            appendLine("Goal: $goal")
            appendLine("Previous steps: ${previousSteps.ifEmpty { listOf("None") }.joinToString(" | ")}")
            appendLine("Screen text:\n$screenSummary")
            appendLine("Call EXACTLY ONE screen tool (screen_tap_text, screen_type_text, screen_scroll, screen_swipe, screen_back, screen_home), OR respond with plain text only when done or blocked by an irreversible action.")
        },
        historyPairs = emptyList(),
        timeDateNow = "",
        battery = BatteryTelemetry(),
        torchOn = false,
        noteCount = 0,
        customTools = emptyList(),
    )
}
