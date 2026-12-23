package com.example.jarvis.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.jarvis.data.JarvisSettings
import com.example.jarvis.ui.JarvisUiState
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.HudBorder
import com.example.ui.theme.HudSurface
import com.example.ui.theme.ReactorAmber
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SuccessEmerald

@Composable
fun SettingsScreen(
    state: JarvisUiState,
    initialApiKey: String,
    onSaveApiCredentials: (apiKey: String, modelId: String) -> Unit,
    onUpdateSettings: (JarvisSettings) -> Unit,
    onToggleWakeWord: () -> Unit,
    onToggleBackgroundListening: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenNotificationListenerSettings: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onRequestPermissions: () -> Unit,
    onReplayOnboarding: () -> Unit,
    onClearLastCrash: () -> Unit,
    onClearChat: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var apiKeyDraft by remember(initialApiKey) { mutableStateOf(initialApiKey) }
    var modelDraft by remember(state.customModelId) { mutableStateOf(state.customModelId) }
    var crashCopied by remember { mutableStateOf(false) }
    val s = state.settings
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "CONFIGURATION",
                style = MaterialTheme.typography.headlineSmall,
                color = ArcCyan,
            )

            // AI Engine & Encrypted API Key Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = HudSurface.copy(alpha = 0.9f),
                border = BorderStroke(1.dp, ArcCyan.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = ArcCyan, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (state.hasCustomApiKey) "Neural Core · OkHttp REST API" else "Neural Core · Firebase AI Logic",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Text(
                        text = if (state.hasCustomApiKey) {
                            "Using your encrypted Gemini API key via OkHttp function calling."
                        } else {
                            "Running keyless via Firebase AI Logic. Optionally paste your own Gemini API key below (stored with EncryptedSharedPreferences) for standalone GitHub builds."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = apiKeyDraft,
                        onValueChange = { apiKeyDraft = it },
                        label = { Text("Gemini API Key (Encrypted)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("settings_api_key_input"),
                    )
                    OutlinedTextField(
                        value = modelDraft,
                        onValueChange = { modelDraft = it },
                        label = { Text("Model ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("settings_model_input"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onSaveApiCredentials(apiKeyDraft, modelDraft) },
                            modifier = Modifier.weight(1f).testTag("settings_save_key_button"),
                        ) {
                            Text("Save Key", style = MaterialTheme.typography.labelLarge)
                        }
                        if (state.hasCustomApiKey) {
                            OutlinedButton(
                                onClick = {
                                    apiKeyDraft = ""
                                    onSaveApiCredentials("", modelDraft)
                                },
                                modifier = Modifier.testTag("settings_clear_key_button"),
                            ) {
                                Text("Clear", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }

            // Voice Controls
            SettingsSectionCard("VOICE & BACKGROUND LISTENING") {
                ToggleRow(
                    title = "True Background Listening",
                    subtitle = "Runs a persistent microphone foreground service so \"Hey Jarvis\" works even while using other apps. Status: ${state.backgroundStatusText}",
                    checked = state.isBackgroundServiceRunning,
                    testTag = "setting_bg_listen_switch",
                    onCheckedChange = { onToggleBackgroundListening() },
                )
                ToggleRow(
                    title = "Foreground Wake Word (In-App)",
                    subtitle = "Continuously listens while Jarvis is open (auto-pauses when Background Service is active).",
                    checked = s.wakeWordEnabled,
                    testTag = "setting_wake_word_switch",
                    onCheckedChange = { onToggleWakeWord() },
                )
                ToggleRow(
                    title = "Auto-Speak Replies",
                    subtitle = "Read Jarvis responses aloud via Text-to-Speech.",
                    checked = s.autoSpeakEnabled,
                    testTag = "setting_auto_speak_switch",
                    onCheckedChange = { onUpdateSettings(s.copy(autoSpeakEnabled = it)) },
                )
                ToggleRow(
                    title = "British Voice Cadence",
                    subtitle = "Prefer English (UK) voice when available on device.",
                    checked = s.preferBritishVoice,
                    testTag = "setting_uk_voice_switch",
                    onCheckedChange = { onUpdateSettings(s.copy(preferBritishVoice = it)) },
                )
                Text(
                    text = "Speech Rate: ${String.format(java.util.Locale.US, "%.2fx", s.speechRate)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = s.speechRate,
                    onValueChange = { onUpdateSettings(s.copy(speechRate = it)) },
                    valueRange = 0.7f..1.5f,
                )
                Text(
                    text = "Voice Pitch: ${String.format(java.util.Locale.US, "%.2fx", s.speechPitch)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = s.speechPitch,
                    onValueChange = { onUpdateSettings(s.copy(speechPitch = it)) },
                    valueRange = 0.7f..1.3f,
                )
            }

            // Screen Control Accessibility Card
            SettingsSectionCard("SCREEN CONTROL (ACCESSIBILITY)") {
                ToggleRow(
                    title = "Enable Screen Control",
                    subtitle = "Master on/off toggle for Accessibility tap, scroll, read, swipe, and typing actions.",
                    checked = s.screenControlEnabled,
                    testTag = "setting_screen_control_switch",
                    onCheckedChange = { onUpdateSettings(s.copy(screenControlEnabled = it)) },
                )
                PermissionStatusLine("Jarvis Screen Control Service", state.isAccessibilityEnabled)
                Text(
                    text = "Enables Back, Home, Recents, Notifications, Quick Settings, Screenshot, Lock Screen, reading visible text, tapping buttons by name, scrolling, and typing in other apps.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = onOpenAccessibilitySettings,
                    modifier = Modifier.fillMaxWidth().testTag("open_accessibility_settings_btn"),
                ) {
                    Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (state.isAccessibilityEnabled) "Manage Accessibility Service" else "Enable in Accessibility Settings",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            // Safety & Permissions
            SettingsSectionCard("SAFETY & PERMISSIONS") {
                ToggleRow(
                    title = "Require Action Confirmation",
                    subtitle = "Ask before calling, texting, opening WhatsApp, links, apps, or deleting notes.",
                    checked = s.confirmSensitiveActions,
                    testTag = "setting_confirm_switch",
                    onCheckedChange = { onUpdateSettings(s.copy(confirmSensitiveActions = it)) },
                )
                PermissionStatusLine("Microphone (RECORD_AUDIO)", state.hasMicPermission)
                PermissionStatusLine("Notifications (POST_NOTIFICATIONS)", state.hasNotificationPermission)
                PermissionStatusLine("Direct Calls (CALL_PHONE)", state.hasCallPermission)
                PermissionStatusLine("Direct SMS (SEND_SMS)", state.hasSmsPermission)
                PermissionStatusLine("Notification Reader", state.isNotificationListenerEnabled)
                PermissionStatusLine("Battery Optimization Exempt", state.isIgnoringBatteryOptimizations)
                PermissionStatusLine("Draw Over Apps (Overlay)", state.canDrawOverlays)
                PermissionStatusLine("Full App Launcher (QUERY_ALL_PACKAGES)", true)
                PermissionStatusLine("Flashlight Hardware", state.hasFlashlightHardware)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onOpenNotificationListenerSettings,
                        modifier = Modifier.weight(1f).testTag("settings_notif_reader_btn"),
                    ) {
                        Text("Notif Reader", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onRequestBatteryExemption,
                        modifier = Modifier.weight(1f).testTag("settings_battery_exempt_btn"),
                    ) {
                        Text("Battery Exempt", style = MaterialTheme.typography.labelMedium)
                    }
                }
                OutlinedButton(
                    onClick = onOpenOverlaySettings,
                    modifier = Modifier.fillMaxWidth().testTag("settings_overlay_btn"),
                ) {
                    Text(
                        text = if (state.canDrawOverlays) "Overlay Permission Granted" else "Allow Draw Over Apps",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onRequestPermissions,
                        modifier = Modifier.weight(1f).testTag("settings_grant_perms_btn"),
                    ) {
                        Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Permissions", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onReplayOnboarding,
                        modifier = Modifier.weight(1f).testTag("settings_replay_intro_btn"),
                    ) {
                        Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Setup Screen", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            // Personal Mode Notice
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = HudSurface.copy(alpha = 0.78f),
                border = BorderStroke(1.dp, ReactorAmber.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Default.Policy, contentDescription = null, tint = ReactorAmber, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Personal Mode Active: Background microphone service (with boot restart), Accessibility screen control & autonomous loop, Notification Reader, Room custom tool storage, direct calling/SMS, and full installed-app launching are enabled for personal sideloading. (Not eligible for Google Play Creator Program distribution.)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Last Crash Diagnostic Card
            if (!state.lastCrashReport.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = HudSurface.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, SignalRed.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth().testTag("last_crash_card"),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "LAST CRASH",
                            style = MaterialTheme.typography.labelMedium,
                            color = SignalRed,
                        )
                        Text(
                            text = state.lastCrashReport,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(state.lastCrashReport))
                                    crashCopied = true
                                },
                                modifier = Modifier.weight(1f).testTag("copy_crash_button"),
                            ) {
                                Text(if (crashCopied) "Copied!" else "Copy Crash")
                            }
                            OutlinedButton(
                                onClick = {
                                    crashCopied = false
                                    onClearLastCrash()
                                },
                                modifier = Modifier.weight(1f).testTag("clear_crash_button"),
                            ) {
                                Text("Clear")
                            }
                        }
                    }
                }
            }

            // Reset Conversation
            OutlinedButton(
                onClick = onClearChat,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalRed),
                border = BorderStroke(1.dp, SignalRed.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("clear_chat_button"),
            ) {
                Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Clear Conversation Memory", style = MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SettingsSectionCard(title: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = HudSurface.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, HudBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = ArcCyan)
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun PermissionStatusLine(label: String, granted: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = Icons.Default.CheckCircle,
            contentDescription = null,
            tint = if (granted) SuccessEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(
            text = if (granted) "READY" else "NOT GRANTED",
            style = MaterialTheme.typography.labelSmall,
            color = if (granted) SuccessEmerald else ReactorAmber,
        )
    }
}
