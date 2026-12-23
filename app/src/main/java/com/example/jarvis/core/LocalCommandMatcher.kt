package com.example.jarvis.core

import com.example.jarvis.data.JarvisAiDecision
import java.util.Locale

object LocalCommandMatcher {
    private val VOLUME_PERCENT_REGEX = Regex("\\b(?:set\\s+)?(?:media\\s+)?volume(?:\\s+to)?\\s+(\\d{1,3})\\s*%?\\b")
    private val TIMER_REGEX = Regex(
        "\\b(?:set\\s+(?:a\\s+)?timer(?:\\s+for)?|timer(?:\\s+for)?)\\s+(?:(\\d+)\\s*(?:h|hr|hrs|hour|hours))?\\s*(?:(\\d+)\\s*(?:m|min|mins|minute|minutes))?\\s*(?:(\\d+)\\s*(?:s|sec|secs|second|seconds))?(?:\\s+(?:for|called|named)\\s+(.+))?",
        RegexOption.IGNORE_CASE,
    )
    private val ALARM_REGEX = Regex(
        "\\b(?:set\\s+(?:an\\s+)?alarm(?:\\s+for)?|wake\\s+me\\s+(?:up\\s+)?at|alarm(?:\\s+for)?)\\s+(\\d{1,2})(?::(\\d{2}))?\\s*(a\\.?m\\.?|p\\.?m\\.?)?(?:\\s+(?:called|named|for)\\s+(.+))?",
        RegexOption.IGNORE_CASE,
    )
    private val OPEN_APP_REGEX = Regex(
        "^(?:please\\s+)?(?:open|launch|start)\\s+(?:the\\s+)?([a-zA-Z0-9 ._+\\-]{2,40}?)(?:\\s+app)?$",
        RegexOption.IGNORE_CASE,
    )
    private val CALL_REGEX = Regex(
        "^(?:please\\s+)?(?:call|dial|phone)\\s+([+0-9][0-9\\s\\-*#()]{2,24})$",
        RegexOption.IGNORE_CASE,
    )
    private val SMS_REGEX = Regex(
        "^(?:please\\s+)?(?:send\\s+(?:an?\\s+)?(?:sms|text|message)(?:\\s+to)?|(?:sms|text))\\s+([+0-9][0-9\\s\\-()]{2,20})\\s+(?:saying\\s+|message\\s+)?(.+)$",
        RegexOption.IGNORE_CASE,
    )

    fun match(rawInput: String): JarvisAiDecision? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase(Locale.ROOT)
            .replace(Regex("[?.!,]+$"), "")
            .trim()

        // 1. Time
        if (lower == "time" ||
            lower == "clock" ||
            Regex("^(?:what(?:'s| is)\\s+the\\s+(?:current\\s+)?time|what\\s+time\\s+is\\s+it|tell\\s+me\\s+the\\s+time|current\\s+time|time\\s+please|time\\s+now)$").matches(lower)
        ) {
            return JarvisAiDecision(
                reply = "The current time is",
                action = "get_current_time",
            )
        }

        // 2. Date
        if (lower == "date" ||
            lower == "today" ||
            Regex("^(?:what(?:'s| is)\\s+(?:the\\s+|today'?s\\s+)?date|what\\s+day\\s+is\\s+(?:it|today)|tell\\s+me\\s+the\\s+date|today'?s\\s+date|current\\s+date)$").matches(lower)
        ) {
            return JarvisAiDecision(
                reply = "Today is",
                action = "get_date",
            )
        }

        // 3. Battery level
        if (lower == "battery" ||
            Regex("^(?:what(?:'s| is)\\s+(?:my\\s+|the\\s+)?battery(?:\\s+(?:level|percentage|status))?|battery\\s+(?:level|percentage|status)|how\\s+much\\s+battery(?:\\s+do\\s+i\\s+have)?|check\\s+battery)$").matches(lower)
        ) {
            return JarvisAiDecision(
                reply = "Here is your battery status, sir.",
                action = "get_battery_status",
            )
        }

        // 4. Flashlight on / off
        if (Regex("^(?:please\\s+)?(?:turn|switch)\\s+(?:the\\s+)?(?:flashlight|torch|light)\\s+on$|^(?:flashlight|torch)\\s+on$").matches(lower)) {
            return JarvisAiDecision(
                reply = "Flashlight engaged, sir.",
                action = "toggle_flashlight",
                enabled = true,
            )
        }
        if (Regex("^(?:please\\s+)?(?:turn|switch)\\s+(?:the\\s+)?(?:flashlight|torch|light)\\s+off$|^(?:flashlight|torch)\\s+off$").matches(lower)) {
            return JarvisAiDecision(
                reply = "Flashlight disengaged, sir.",
                action = "toggle_flashlight",
                enabled = false,
            )
        }

        // 5. Volume
        VOLUME_PERCENT_REGEX.find(lower)?.let { m ->
            val pct = m.groupValues[1].toIntOrNull()?.coerceIn(0, 100) ?: return@let
            return JarvisAiDecision(
                reply = "Setting media volume to $pct percent, sir.",
                action = "set_volume",
                seconds = pct,
            )
        }
        if (Regex("^(?:mute|silence|volume\\s+zero|volume\\s+off)$").matches(lower)) {
            return JarvisAiDecision(
                reply = "Muting media volume, sir.",
                action = "set_volume",
                seconds = 0,
            )
        }
        if (Regex("^(?:max\\s+volume|full\\s+volume|volume\\s+max|volume\\s+100)$").matches(lower)) {
            return JarvisAiDecision(
                reply = "Raising media volume to 100 percent, sir.",
                action = "set_volume",
                seconds = 100,
            )
        }
        if (Regex("^(?:volume\\s+up|turn\\s+(?:up\\s+)?(?:the\\s+)?volume(?:\\s+up)?|louder)$").matches(lower)) {
            return JarvisAiDecision(
                reply = "Increasing volume, sir.",
                action = "adjust_volume",
                seconds = 15,
            )
        }
        if (Regex("^(?:volume\\s+down|turn\\s+(?:down\\s+)?(?:the\\s+)?volume(?:\\s+down)?|quieter|softer)$").matches(lower)) {
            return JarvisAiDecision(
                reply = "Lowering volume, sir.",
                action = "adjust_volume",
                seconds = -15,
            )
        }

        // 6. Set timer
        TIMER_REGEX.find(lower)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: 0
            val min = m.groupValues[2].toIntOrNull() ?: 0
            val sec = m.groupValues[3].toIntOrNull() ?: 0
            val total = h * 3600 + min * 60 + sec
            if (total > 0) {
                val label = m.groupValues[4].trim().ifBlank { "Jarvis Timer" }
                return JarvisAiDecision(
                    reply = "Timer set for ${formatCompact(total)}, sir.",
                    action = "set_timer",
                    seconds = total.coerceIn(1, 86_400),
                    label = label,
                )
            }
        }

        // 7. Set alarm
        ALARM_REGEX.find(lower)?.let { m ->
            var hour = m.groupValues[1].toIntOrNull() ?: return@let
            val minute = (m.groupValues[2].toIntOrNull() ?: 0).coerceIn(0, 59)
            val ampm = m.groupValues[3].replace(".", "").lowercase(Locale.ROOT)
            if (ampm == "pm" && hour in 1..11) hour += 12
            if (ampm == "am" && hour == 12) hour = 0
            if (hour in 0..23) {
                val totalMinutes = hour * 60 + minute
                val label = m.groupValues[4].trim().ifBlank { "Jarvis Alarm" }
                val pretty = String.format(Locale.US, "%02d:%02d", hour, minute)
                return JarvisAiDecision(
                    reply = "Setting an alarm for $pretty, sir.",
                    action = "set_alarm",
                    seconds = totalMinutes,
                    label = label,
                )
            }
        }

        // 8. Phone call (routed through confirmation gate in ViewModel)
        CALL_REGEX.find(trimmed)?.let { m ->
            val number = m.groupValues[1].replace(Regex("[^+0-9*#]"), "")
            if (number.length >= 3) {
                return JarvisAiDecision(
                    reply = "Shall I place a call to $number, sir?",
                    action = "call_phone",
                    requiresConfirmation = true,
                    phoneNumber = number,
                )
            }
        }

        // 9. SMS (routed through confirmation gate in ViewModel)
        SMS_REGEX.find(trimmed)?.let { m ->
            val number = m.groupValues[1].replace(Regex("[^+0-9]"), "")
            val body = m.groupValues[2].trim()
            if (number.length >= 3 && body.isNotEmpty()) {
                return JarvisAiDecision(
                    reply = "Ready to send SMS to $number, sir. Please confirm.",
                    action = "send_sms",
                    requiresConfirmation = true,
                    phoneNumber = number,
                    message = body,
                )
            }
        }

        // 10. Open app by name (excluding complex sentences)
        OPEN_APP_REGEX.find(lower)?.let { m ->
            val target = m.groupValues[1].trim()
            val excluded = setOf("a", "the", "my", "this", "that", "it", "up", "down", "link", "website", "url")
            if (target.isNotEmpty() && target !in excluded && !target.contains(" and ") && !target.contains(" to ")) {
                return JarvisAiDecision(
                    reply = "Opening $target, sir.",
                    action = "open_app",
                    requiresConfirmation = false,
                    appName = target,
                )
            }
        }

        return null
    }

    private fun formatCompact(totalSeconds: Int): String {
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return buildList {
            if (h > 0) add("$h hour" + if (h > 1) "s" else "")
            if (m > 0) add("$m minute" + if (m > 1) "s" else "")
            if (s > 0) add("$s second" + if (s > 1) "s" else "")
        }.joinToString(" ").ifBlank { "$totalSeconds seconds" }
    }
}
