package com.example.jarvis.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import android.telephony.SmsManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.jarvis.data.BatteryTelemetry
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DeviceTools(private val context: Context) {
    private val cameraMgr = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    private val notifMgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    private var torchActive = false

    val isTorchOn: Boolean get() = torchActive

    init {
        ensureAlertChannel()
    }

    private fun ensureAlertChannel() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    ALERT_CHANNEL,
                    context.getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_HIGH,
                )
                ch.description = context.getString(R.string.notification_channel_desc)
                ch.enableVibration(true)
                notifMgr?.createNotificationChannel(ch)
            }
        }
    }

    fun hasRecordAudioPermission(): Boolean = runCatching {
        ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun hasNotificationPermission(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }.getOrDefault(false)

    fun hasCallPhonePermission(): Boolean = runCatching {
        ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun hasSendSmsPermission(): Boolean = runCatching {
        ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun openAccessibilitySettings() {
        startExternal(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    fun isAccessibilityEnabled(): Boolean = runCatching {
        if (JarvisAccessibilityService.isConnected()) return true
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        enabled.contains(context.packageName) && enabled.contains("JarvisAccessibilityService")
    }.getOrDefault(false)

    fun isNotificationListenerEnabled(): Boolean = runCatching {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ).orEmpty()
        enabled.contains(context.packageName) && enabled.contains("JarvisNotificationListenerService")
    }.getOrDefault(false)

    fun openNotificationListenerSettings() {
        startExternal(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    fun isIgnoringBatteryOptimizations(): Boolean = runCatching {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(false)

    fun requestBatteryOptimizationExemption() {
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        )
        runCatching { startExternal(intent) }
            .onFailure { startExternal(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    }

    fun canDrawOverlays(): Boolean = runCatching {
        Settings.canDrawOverlays(context)
    }.getOrDefault(false)

    fun openOverlaySettings() {
        startExternal(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
        )
    }

    fun hasFlashlight(): Boolean = runCatching { resolveTorchId() != null }.getOrDefault(false)

    private fun resolveTorchId(): String? {
        val mgr = cameraMgr ?: return null
        val ids = mgr.cameraIdList
        return ids.firstOrNull { id ->
            val c = mgr.getCameraCharacteristics(id)
            c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: ids.firstOrNull { id ->
            mgr.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    }

    fun toggleFlashlight(targetState: Boolean? = null): Result<Boolean> = runCatching {
        val mgr = cameraMgr ?: error("Camera service unavailable.")
        val id = resolveTorchId() ?: error("Flashlight hardware unavailable.")
        val nextState = targetState ?: !torchActive
        mgr.setTorchMode(id, nextState)
        torchActive = nextState
        nextState
    }

    fun vibrate(pattern: String = "double"): Result<String> = runCatching {
        val vib: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vib == null || !vib.hasVibrator()) error("Haptic hardware unavailable.")
        val wave = when (pattern.lowercase(Locale.ROOT)) {
            "short", "tap" -> longArrayOf(0, 75)
            "long" -> longArrayOf(0, 480)
            "pulse", "sos" -> longArrayOf(0, 110, 80, 110, 80, 110)
            "alert" -> longArrayOf(0, 220, 100, 220, 100, 340)
            else -> longArrayOf(0, 120, 85, 120)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vib.vibrate(VibrationEffect.createWaveform(wave, -1))
        } else {
            @Suppress("DEPRECATION")
            vib.vibrate(wave, -1)
        }
        "Haptic pattern '$pattern' triggered."
    }

    fun getBatteryStatus(): BatteryTelemetry = runCatching {
        val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return BatteryTelemetry()
        val level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val st = sticky.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        val label = when (st) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Idle"
            else -> "Unknown"
        }
        val source = when (sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC Power"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> "Battery"
        }
        val tempC = sticky.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
        BatteryTelemetry(pct, charging, tempC, label, source)
    }.getOrDefault(BatteryTelemetry())

    fun getCurrentTime(): String =
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())

    fun getCurrentDate(): String =
        SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.getDefault()).format(Date())

    fun getTimeAndDate(): String = "${getCurrentTime()} — ${getCurrentDate()}"

    fun dialPhone(number: String, allowDirectCall: Boolean = false): Result<String> = runCatching {
        val sanitized = number.replace(Regex("[^+0-9*#]"), "")
        require(sanitized.isNotBlank()) { "Please provide a valid phone number." }
        if (allowDirectCall && hasCallPhonePermission()) {
            startExternal(Intent(Intent.ACTION_CALL, Uri.parse("tel:$sanitized")))
            "Calling $sanitized directly."
        } else {
            startExternal(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$sanitized")))
            "Dialer opened for $sanitized."
        }
    }

    fun sendSms(number: String, body: String, allowDirectSend: Boolean = false): Result<String> = runCatching {
        val sanitized = number.replace(Regex("[^+0-9]"), "")
        if (allowDirectSend && hasSendSmsPermission() && sanitized.isNotBlank() && body.isNotBlank()) {
            val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
            smsManager.sendTextMessage(sanitized, null, body, null, null)
            "SMS sent directly to $sanitized."
        } else {
            val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$sanitized")).apply {
                putExtra("sms_body", body)
            }
            startExternal(smsIntent)
            "Messaging app opened for ${sanitized.ifBlank { "selected contact" }}."
        }
    }

    fun openWhatsApp(number: String, body: String): Result<String> = runCatching {
        val digits = number.replace(Regex("[^0-9]"), "")
        val msg = URLEncoder.encode(body, "UTF-8")
        val target = if (digits.isNotBlank()) "https://wa.me/$digits?text=$msg" else "https://wa.me/?text=$msg"
        startExternal(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
        "WhatsApp chat opened."
    }

    fun openUrl(raw: String): Result<String> = runCatching {
        var link = raw.trim()
        require(link.isNotEmpty()) { "Web address is empty." }
        if (!link.startsWith("http://", true) && !link.startsWith("https://", true)) {
            require(!link.contains("://")) { "Only standard http/https links are allowed." }
            link = "https://$link"
        }
        startExternal(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
        "Opened $link."
    }

    fun openMaps(destination: String): Result<String> = runCatching {
        val dest = destination.trim()
        require(dest.isNotEmpty()) { "Destination is required." }
        val encoded = URLEncoder.encode(dest, "UTF-8")
        try {
            startExternal(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$encoded")))
        } catch (_: ActivityNotFoundException) {
            startExternal(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")))
        }
        "Maps directions opened for $dest."
    }

    fun searchYouTube(query: String): Result<String> = runCatching {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        startExternal(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded")))
        "YouTube search launched for '$query'."
    }

    fun webSearch(query: String): Result<String> = runCatching {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        startExternal(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$encoded")))
        "Web search opened for '$query'."
    }

    fun setAlarm(hour: Int, minute: Int, label: String): Result<String> = runCatching {
        val safeHour = hour.coerceIn(0, 23)
        val safeMin = minute.coerceIn(0, 59)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, safeHour)
            putExtra(AlarmClock.EXTRA_MINUTES, safeMin)
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Jarvis Alarm" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        }
        startExternal(intent)
        val formatted = String.format(Locale.US, "%02d:%02d", safeHour, safeMin)
        "Alarm requested for $formatted (${label.ifBlank { "Jarvis Alarm" }})."
    }

    fun addCalendarEvent(title: String, startDelaySeconds: Int, description: String = ""): Result<String> = runCatching {
        val startMs = System.currentTimeMillis() + (startDelaySeconds.coerceAtLeast(0) * 1000L)
        val endMs = startMs + 3_600_000L
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title.ifBlank { "Jarvis Event" })
            putExtra(CalendarContract.Events.DESCRIPTION, description)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
        }
        startExternal(intent)
        "Calendar event composer opened for '${title.ifBlank { "Jarvis Event" }}'."
    }

    fun setVolume(percent: Int): Result<String> = runCatching {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: error("Audio service unavailable.")
        val clamped = percent.coerceIn(0, 100)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val target = (max * clamped) / 100
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
        "Media volume set to $clamped%."
    }

    fun adjustVolume(deltaPercent: Int): Result<String> = runCatching {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: error("Audio service unavailable.")
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val currentPct = (current * 100) / max
        val nextPct = (currentPct + deltaPercent).coerceIn(0, 100)
        val target = (max * nextPct) / 100
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
        "Media volume adjusted to $nextPct%."
    }

    fun openWifiSettings(): Result<String> = runCatching {
        startExternal(Intent(Settings.ACTION_WIFI_SETTINGS))
        "Wi-Fi settings opened."
    }

    fun openBluetoothSettings(): Result<String> = runCatching {
        startExternal(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        "Bluetooth settings opened."
    }

    fun openApp(name: String): Result<String> = runCatching {
        val key = name.lowercase(Locale.ROOT).trim()
        val systemIntent: Intent? = when {
            "setting" in key -> Intent(Settings.ACTION_SETTINGS)
            "camera" in key -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            "clock" in key || "alarm" in key -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
            "phone" in key || "dialer" in key -> Intent(Intent.ACTION_DIAL)
            "message" in key || "sms" in key -> Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))
            else -> null
        }
        if (systemIntent != null) {
            startExternal(systemIntent)
            return@runCatching "Opened $name."
        }
        val knownPkg = KNOWN_PACKAGES.entries.firstOrNull { key.contains(it.key) }?.value
        if (knownPkg != null) {
            val launch = context.packageManager.getLaunchIntentForPackage(knownPkg)
            if (launch != null) {
                startExternal(launch)
                return@runCatching "Launched $name."
            }
        }
        // Full installed app search via QUERY_ALL_PACKAGES
        val pm = context.packageManager
        val matchedApp = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            .firstOrNull { appInfo ->
                val label = pm.getApplicationLabel(appInfo).toString().lowercase(Locale.ROOT)
                pm.getLaunchIntentForPackage(appInfo.packageName) != null &&
                    (label == key || label.contains(key) || appInfo.packageName.lowercase(Locale.ROOT).contains(key))
            }
        if (matchedApp != null) {
            val launch = pm.getLaunchIntentForPackage(matchedApp.packageName)
            if (launch != null) {
                val label = pm.getApplicationLabel(matchedApp).toString()
                startExternal(launch)
                return@runCatching "Launched $label."
            }
        }
        error("Could not find '$name' installed on this device.")
    }

    private fun startExternal(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            throw IllegalStateException("Could not open requested app or screen: ${e.localizedMessage ?: "No app available."}", e)
        }
    }

    fun postNotification(title: String, body: String, id: Int) {
        runCatching {
            if (!hasNotificationPermission()) return
            val note = NotificationCompat.Builder(context, ALERT_CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_jarvis)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
            notifMgr?.notify(id, note)
        }
    }

    private companion object {
        const val ALERT_CHANNEL = "jarvis_alerts_channel"
        val KNOWN_PACKAGES = mapOf(
            "whatsapp" to "com.whatsapp",
            "maps" to "com.google.android.apps.maps",
            "youtube" to "com.google.android.youtube",
            "gmail" to "com.google.android.gm",
            "chrome" to "com.android.chrome",
            "browser" to "com.android.chrome",
            "spotify" to "com.spotify.music",
            "instagram" to "com.instagram.android",
            "telegram" to "org.telegram.messenger",
            "calculator" to "com.google.android.calculator",
            "calendar" to "com.google.android.calendar",
        )
    }
}
